package ro.cartierrp.crppackoptimizer.client.shader;

import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import net.minecraft.SharedConstants;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VK12;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkPipelineCacheCreateInfo;
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.MountedServerPackTracker;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HexFormat;

/**
 * Persistent encrypted Vulkan {@code VkPipelineCache} manager.
 *
 * <p>Replaces RenderPearl's {@code VK_NULL_HANDLE} ({@code 0L}) argument in
 * {@code vkCreateGraphicsPipelines} with a persistent cache loaded at startup and
 * saved on device close or post-reload. The cache is invalidated automatically
 * whenever the GPU, driver, Minecraft version, or resource pack hash changes.</p>
 */
public final class VulkanPipelineCacheManager {
	public static final int SCHEMA_VERSION = 1;
	static final int MAGIC = 0x43525631; // "CRV1"
	static final int MAX_CACHE_BYTES = 64 * 1024 * 1024;
	private static final int VK_PIPELINE_CACHE_HEADER_MIN_BYTES = 32;
	private static final HexFormat HEX = HexFormat.of();

	private static final Object LOCK = new Object();
	private static volatile VulkanDevice activeDevice;
	private static volatile long activeHandle;
	private static volatile boolean dirty;
	private static volatile String overridePackFingerprint;
	private static volatile String activeHwKey;
	private static volatile String activeFingerprint;

	private VulkanPipelineCacheManager() {}

	/** Updates the active resource-pack fingerprint used to validate the persisted cache. */
	public static void setActivePackFingerprint(String packHash) {
		String normalized = (packHash == null || packHash.isBlank()) ? null : packHash.trim();
		overridePackFingerprint = normalized;
		VulkanDevice dev = activeDevice;
		if (dev != null && activeHwKey != null) {
			activeFingerprint = buildFullFingerprint(activeHwKey, activePackFingerprint());
		}
	}

	public static String activePackFingerprint() {
		String override = overridePackFingerprint;
		if (override != null) {
			return override;
		}
		var mounted = MountedServerPackTracker.snapshot();
		if (mounted.isEmpty()) {
			return "default";
		}
		StringBuilder sb = new StringBuilder(mounted.size() * 44);
		for (var pack : mounted) {
			sb.append(pack.hashHex()).append(',');
		}
		return ShaderDiskCache.sha256Hex(sb.toString());
	}

	/** Builds the hardware/driver/MC component of the cache invalidation fingerprint. */
	public static String buildHardwareFingerprint(
		String mcVersion,
		int vendorId,
		int deviceId,
		int driverVersion,
		byte[] pipelineCacheUuid,
		String driverInfo
	) {
		String uuidHex = pipelineCacheUuid == null ? "" : HEX.formatHex(pipelineCacheUuid);
		return ShaderDiskCache.sha256Hex(
			"vkpc-v" + SCHEMA_VERSION,
			mcVersion == null ? "unknown" : mcVersion,
			Integer.toHexString(vendorId),
			Integer.toHexString(deviceId),
			Integer.toHexString(driverVersion),
			uuidHex,
			driverInfo == null ? "" : driverInfo
		);
	}

	public static String buildFullFingerprint(String hwFingerprint, String packFingerprint) {
		String pack = (packFingerprint == null || packFingerprint.isBlank()) ? "default" : packFingerprint.trim();
		return ShaderDiskCache.sha256Hex(hwFingerprint == null ? "" : hwFingerprint, pack);
	}

	public static Path cacheFileForHwKey(String hwFingerprint) {
		String shortKey = hwFingerprint.length() >= 16 ? hwFingerprint.substring(0, 16) : hwFingerprint;
		return ShaderDiskCache.cacheRoot().resolve("vk").resolve(shortKey + ".vkpc");
	}

	/** Basic sanity check against the Vulkan {@code VkPipelineCacheHeaderVersionOne} prefix. */
	public static boolean isValidVkPipelineCacheHeader(byte[] data) {
		if (data == null || data.length < VK_PIPELINE_CACHE_HEADER_MIN_BYTES || data.length > MAX_CACHE_BYTES) {
			return false;
		}
		ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
		int headerSize = buf.getInt(0);
		int headerVersion = buf.getInt(4);
		return headerSize >= VK_PIPELINE_CACHE_HEADER_MIN_BYTES && headerVersion == VK12.VK_PIPELINE_CACHE_HEADER_VERSION_ONE;
	}

	/** Packs fingerprint metadata + raw Vulkan pipeline cache bytes into a versioned envelope. */
	public static byte[] packEntry(String expectedFingerprint, byte[] vkData) {
		if (expectedFingerprint == null || expectedFingerprint.isEmpty() || !isValidVkPipelineCacheHeader(vkData)) {
			return null;
		}
		byte[] fpBytes = expectedFingerprint.getBytes(StandardCharsets.UTF_8);
		ByteBuffer buf = ByteBuffer.allocate(4 + fpBytes.length + vkData.length).order(ByteOrder.LITTLE_ENDIAN);
		buf.putInt(fpBytes.length);
		buf.put(fpBytes);
		buf.put(vkData);
		return buf.array();
	}

	/** Unpacks and validates the envelope; returns null if the fingerprint or header does not match. */
	public static byte[] unpackEntry(String expectedFingerprint, byte[] envelope) {
		if (expectedFingerprint == null || envelope == null || envelope.length < 4 + VK_PIPELINE_CACHE_HEADER_MIN_BYTES) {
			return null;
		}
		ByteBuffer buf = ByteBuffer.wrap(envelope).order(ByteOrder.LITTLE_ENDIAN);
		int fpLen = buf.getInt();
		if (fpLen <= 0 || fpLen > 256 || 4 + fpLen + VK_PIPELINE_CACHE_HEADER_MIN_BYTES > envelope.length) {
			return null;
		}
		byte[] fpBytes = new byte[fpLen];
		buf.get(fpBytes);
		String storedFp = new String(fpBytes, StandardCharsets.UTF_8);
		if (!expectedFingerprint.equals(storedFp)) {
			return null;
		}
		byte[] vkData = new byte[envelope.length - 4 - fpLen];
		buf.get(vkData);
		if (!isValidVkPipelineCacheHeader(vkData)) {
			return null;
		}
		return vkData;
	}

	public static byte[] loadCachedData(String hwFingerprint, String packFingerprint) {
		String expectedFp = buildFullFingerprint(hwFingerprint, packFingerprint);
		Path file = cacheFileForHwKey(hwFingerprint);
		byte[] envelope = ShaderDiskCache.loadEncryptedBlob(file, MAGIC);
		if (envelope == null) {
			return null;
		}
		byte[] data = unpackEntry(expectedFp, envelope);
		if (data == null) {
			ShaderDiskCache.deleteFileQuietly(file);
		}
		return data;
	}

	public static boolean saveCachedData(String hwFingerprint, String packFingerprint, byte[] vkData) {
		String expectedFp = buildFullFingerprint(hwFingerprint, packFingerprint);
		byte[] envelope = packEntry(expectedFp, vkData);
		if (envelope == null) {
			return false;
		}
		Path file = cacheFileForHwKey(hwFingerprint);
		ShaderDiskCache.saveEncryptedBlob(file, MAGIC, envelope);
		return true;
	}

	/** Initializes a persistent Vulkan {@code VkPipelineCache} for the newly created {@link VulkanDevice}. */
	public static void init(VulkanDevice device, VulkanPhysicalDevice physicalDevice, DeviceInfo deviceInfo) {
		if (!FeatureFlags.reloadOptimizerEnabled() || device == null || physicalDevice == null) {
			return;
		}
		synchronized (LOCK) {
			try {
				VkDevice vkDevice = device.vkDevice();
				VkPhysicalDeviceProperties props = physicalDevice.vkPhysicalDeviceProperties();
				byte[] uuid = new byte[16];
				props.pipelineCacheUUID().get(0, uuid);
				String mcVersion = safeMcVersion();
				String hwFp = buildHardwareFingerprint(
					mcVersion,
					props.vendorID(),
					props.deviceID(),
					props.driverVersion(),
					uuid,
					deviceInfo == null ? "" : deviceInfo.driverInfo()
				);
				String packFp = activePackFingerprint();
				String fullFp = buildFullFingerprint(hwFp, packFp);
				byte[] initialData = loadCachedData(hwFp, packFp);

				long handle = createPipelineCache(vkDevice, initialData);
				if (handle == 0L && initialData != null) {
					PackForge.LOGGER.warn("CRPPackOptimizer: Corrupt Vulkan pipeline cache rejected by driver; recreating empty cache");
					ShaderDiskCache.deleteFileQuietly(cacheFileForHwKey(hwFp));
					handle = createPipelineCache(vkDevice, null);
				}

				activeDevice = device;
				activeHandle = handle;
				activeHwKey = hwFp;
				activeFingerprint = fullFp;
				dirty = false;

				if (handle != 0L) {
					if (initialData != null) {
						PackForge.LOGGER.info("CRPPackOptimizer: Vulkan pipeline cache loaded ({} KiB)", initialData.length / 1024);
					} else {
						PackForge.LOGGER.info("CRPPackOptimizer: Vulkan pipeline cache initialized (cold start)");
					}
				}
			} catch (Throwable t) {
				PackForge.LOGGER.warn("CRPPackOptimizer: Vulkan pipeline cache unavailable; falling back to VK_NULL_HANDLE", t);
				activeDevice = null;
				activeHandle = 0L;
				activeHwKey = null;
				activeFingerprint = null;
				dirty = false;
			}
		}
	}

	/** Returns the active {@code VkPipelineCache} handle, or {@code 0L} ({@code VK_NULL_HANDLE}) if unavailable. */
	public static long handleForActive() {
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return 0L;
		}
		return activeHandle;
	}

	public static long handleFor(VulkanDevice device) {
		if (!FeatureFlags.reloadOptimizerEnabled() || device == null || device != activeDevice) {
			return 0L;
		}
		return activeHandle;
	}

	public static void markDirty() {
		if (activeHandle != 0L) {
			dirty = true;
		}
	}

	/** Flushes the active pipeline cache to disk if new pipelines were compiled. */
	public static void saveIfDirty() {
		synchronized (LOCK) {
			if (!dirty || activeDevice == null || activeHandle == 0L || activeHwKey == null) {
				return;
			}
			saveActiveLocked();
		}
	}

	/** Persists any newly compiled pipelines and destroys the {@code VkPipelineCache} before {@code vkDestroyDevice}. */
	public static void saveAndDestroy(VulkanDevice device) {
		synchronized (LOCK) {
			if (device == null || device != activeDevice) {
				return;
			}
			long handle = activeHandle;
			VulkanDevice dev = activeDevice;
			try {
				if (handle != 0L && dirty) {
					saveActiveLocked();
				}
			} finally {
				if (handle != 0L) {
					try {
						VK12.vkDestroyPipelineCache(dev.vkDevice(), handle, null);
					} catch (Throwable ignored) {
					}
				}
				activeDevice = null;
				activeHandle = 0L;
				activeHwKey = null;
				activeFingerprint = null;
				dirty = false;
			}
		}
	}

	/** Queries device-local VRAM in MiB from Vulkan memory properties, or -1 if unavailable. */
	public static long queryDeviceLocalVramMiB(VulkanPhysicalDevice physicalDevice) {
		if (physicalDevice == null) {
			return -1L;
		}
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkPhysicalDeviceMemoryProperties memProps = VkPhysicalDeviceMemoryProperties.malloc(stack);
			VK12.vkGetPhysicalDeviceMemoryProperties(physicalDevice.vkPhysicalDevice(), memProps);
			long totalBytes = 0L;
			int heapCount = memProps.memoryHeapCount();
			for (int i = 0; i < heapCount; i++) {
				var heap = memProps.memoryHeaps(i);
				if ((heap.flags() & VK12.VK_MEMORY_HEAP_DEVICE_LOCAL_BIT) != 0) {
					totalBytes += heap.size();
				}
			}
			return totalBytes > 0L ? (totalBytes / (1024L * 1024L)) : -1L;
		} catch (Throwable ignored) {
			return -1L;
		}
	}

	private static long createPipelineCache(VkDevice vkDevice, byte[] initialData) {
		ByteBuffer nativeData = null;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			VkPipelineCacheCreateInfo info = VkPipelineCacheCreateInfo.calloc(stack)
				.sType(VK12.VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO);
			if (initialData != null && initialData.length > 0) {
				nativeData = MemoryUtil.memAlloc(initialData.length);
				nativeData.put(initialData).flip();
				info.pInitialData(nativeData);
			}
			LongBuffer outHandle = stack.mallocLong(1);
			int res = VK12.vkCreatePipelineCache(vkDevice, info, null, outHandle);
			return res == VK12.VK_SUCCESS ? outHandle.get(0) : 0L;
		} finally {
			if (nativeData != null) {
				MemoryUtil.memFree(nativeData);
			}
		}
	}

	private static void saveActiveLocked() {
		VkDevice vkDevice = activeDevice.vkDevice();
		long handle = activeHandle;
		ByteBuffer dataBuf = null;
		try (MemoryStack stack = MemoryStack.stackPush()) {
			var sizeBuf = stack.mallocPointer(1);
			int queryRes = VK12.vkGetPipelineCacheData(vkDevice, handle, sizeBuf, null);
			if (queryRes != VK12.VK_SUCCESS) {
				return;
			}
			long size = sizeBuf.get(0);
			if (size < VK_PIPELINE_CACHE_HEADER_MIN_BYTES || size > MAX_CACHE_BYTES) {
				return;
			}
			dataBuf = MemoryUtil.memAlloc((int) size);
			int readRes = VK12.vkGetPipelineCacheData(vkDevice, handle, sizeBuf, dataBuf);
			if (readRes != VK12.VK_SUCCESS) {
				return;
			}
			int actualSize = (int) Math.min(sizeBuf.get(0), dataBuf.capacity());
			byte[] bytes = new byte[actualSize];
			dataBuf.position(0).limit(actualSize);
			dataBuf.get(bytes);
			if (saveCachedData(activeHwKey, activePackFingerprint(), bytes)) {
				dirty = false;
				PackForge.LOGGER.info("CRPPackOptimizer: Vulkan pipeline cache saved ({} KiB)", actualSize / 1024);
			}
		} catch (Throwable t) {
			PackForge.LOGGER.debug("CRPPackOptimizer: Failed saving Vulkan pipeline cache", t);
		} finally {
			if (dataBuf != null) {
				MemoryUtil.memFree(dataBuf);
			}
		}
	}

	private static String safeMcVersion() {
		try {
			var ver = SharedConstants.getCurrentVersion();
			return ver != null ? ver.name() : "26.3";
		} catch (Throwable ignored) {
			return "26.3";
		}
	}
}

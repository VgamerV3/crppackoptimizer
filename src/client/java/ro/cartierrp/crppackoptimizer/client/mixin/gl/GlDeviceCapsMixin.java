package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.backend.opengl.GlBackend;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GLCapabilities;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

/**
 * Captures OpenGL device limits, features, vendor, renderer, and VRAM diagnostics on
 * startup so logs instantly reveal hybrid Optimus iGPU routing bugs and
 * {@link CrpHandshakeState} picks the right hardware tier.
 */
@Mixin(GlDevice.class)
public abstract class GlDeviceCapsMixin {
	@Unique private static final int CRPPACKOPTIMIZER$GL_GPU_MEMORY_INFO_DEDICATED_VIDMEM_NVX = 0x9047;
	@Unique private static final int CRPPACKOPTIMIZER$GL_TEXTURE_FREE_MEMORY_ATI = 0x87FC;

	@Shadow @Final private DeviceInfo deviceInfo;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$captureDeviceCapabilities(
		GlBackend backend,
		GpuDebugOptions debugOptions,
		CallbackInfo ci
	) {
		String glVendor = crppackoptimizer$safeGlString(GL11C.GL_VENDOR);
		String glRenderer = crppackoptimizer$safeGlString(GL11C.GL_RENDERER);
		String glVersion = crppackoptimizer$safeGlString(GL11C.GL_VERSION);
		long vramMiB = crppackoptimizer$queryDedicatedVramMiB();

		if (this.deviceInfo != null) {
			String renderer = (glRenderer != null && !glRenderer.isBlank()) ? glRenderer : this.deviceInfo.name();
			String vendor = (glVendor != null && !glVendor.isBlank()) ? glVendor : this.deviceInfo.vendorName();
			DeviceType type = this.deviceInfo.type();
			int maxTex = this.deviceInfo.limits() != null ? this.deviceInfo.limits().maxTextureSize() : 8192;
			boolean persistentMap = this.deviceInfo.features() != null && this.deviceInfo.features().persistentMapping();

			String vramLabel = vramMiB > 0L ? (vramMiB + " MiB") : "unknown";
			PackForge.LOGGER.info(
				"CRPPackOptimizer GPU [OpenGL]: vendor='{}' renderer='{}' version='{}' type={} vram={} maxTex={} persistentMap={}",
				vendor, renderer, glVersion, type, vramLabel, maxTex, persistentMap
			);
			if (type == DeviceType.INTEGRATED || crppackoptimizer$looksLikeIntegrated(renderer)) {
				PackForge.LOGGER.warn(
					"CRPPackOptimizer: Running on integrated GPU ('{}'). On laptops with a dedicated GPU, set javaw.exe to High Performance in Windows Graphics Settings.",
					renderer
				);
			}

			String capRenderer = renderer;
			if (type == DeviceType.INTEGRATED || type == DeviceType.CPU || type == DeviceType.VIRTUAL) {
				capRenderer = "integrated " + (renderer == null ? "" : renderer);
			}
			CrpHandshakeState.updateGpuCapabilities(maxTex, capRenderer, persistentMap, vramMiB);
		}
	}

	@Unique
	private static String crppackoptimizer$safeGlString(int name) {
		try {
			return GlStateManager._getString(name);
		} catch (Throwable ignored) {
			return null;
		}
	}

	@Unique
	private static boolean crppackoptimizer$looksLikeIntegrated(String renderer) {
		if (renderer == null || renderer.isBlank()) {
			return false;
		}
		String lower = renderer.toLowerCase(java.util.Locale.ROOT);
		return lower.contains("intel")
			|| lower.contains("uhd")
			|| lower.contains("hd graphics")
			|| lower.contains("iris")
			|| lower.contains("vega")
			|| lower.contains("radeon(tm) graphics");
	}

	@Unique
	private static long crppackoptimizer$queryDedicatedVramMiB() {
		try {
			GLCapabilities caps = GL.getCapabilities();
			if (caps == null) {
				return -1L;
			}
			if (caps.GL_NVX_gpu_memory_info) {
				int kb = GL11C.glGetInteger(CRPPACKOPTIMIZER$GL_GPU_MEMORY_INFO_DEDICATED_VIDMEM_NVX);
				if (kb > 0) {
					return kb / 1024L;
				}
			}
			if (caps.GL_ATI_meminfo) {
				int[] buf = new int[4];
				GL11C.glGetIntegerv(CRPPACKOPTIMIZER$GL_TEXTURE_FREE_MEMORY_ATI, buf);
				if (buf[0] > 0) {
					return buf[0] / 1024L;
				}
			}
		} catch (Throwable ignored) {
		}
		return -1L;
	}
}

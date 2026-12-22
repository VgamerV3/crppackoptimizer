package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanInstance;
import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import com.mojang.renderpearl.backend.vulkan.checkpoints.CheckpointExtension;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import org.lwjgl.vulkan.VkDevice;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.client.shader.VulkanPipelineCacheManager;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

/**
 * Initializes persistent Vulkan {@code VkPipelineCache}, logs GPU/driver/VRAM diagnostics,
 * captures hardware capabilities into {@link CrpHandshakeState}, and saves+destroys the
 * pipeline cache cleanly before {@code vkDestroyDevice}.
 */
@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceCacheMixin {
	@Shadow @Final private DeviceInfo deviceInfo;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$initVulkanPipelineCache(
		VulkanInstance instance,
		VulkanPhysicalDevice physicalDevice,
		FeatureSet enabledFeatures,
		VkDevice vkDevice,
		long vma,
		CheckpointExtension checkpointExtension,
		CallbackInfo ci
	) {
		long vramMiB = VulkanPipelineCacheManager.queryDeviceLocalVramMiB(physicalDevice);
		if (this.deviceInfo != null) {
			String name = this.deviceInfo.name();
			String vendor = this.deviceInfo.vendorName();
			String driver = this.deviceInfo.driverInfo();
			DeviceType type = this.deviceInfo.type();
			int maxTex = this.deviceInfo.limits() != null ? this.deviceInfo.limits().maxTextureSize() : 8192;
			boolean persistentMap = this.deviceInfo.features() != null && this.deviceInfo.features().persistentMapping();

			String vramLabel = vramMiB > 0L ? (vramMiB + " MiB") : "unknown";
			PackForge.LOGGER.info(
				"CRPPackOptimizer GPU [Vulkan]: vendor='{}' renderer='{}' driver='{}' type={} vram={} maxTex={} persistentMap={}",
				vendor, name, driver, type, vramLabel, maxTex, persistentMap
			);
			if (type == DeviceType.INTEGRATED) {
				PackForge.LOGGER.warn(
					"CRPPackOptimizer: Running on integrated GPU ('{}'). On laptops with a dedicated GPU, set javaw.exe to High Performance in Windows Graphics Settings.",
					name
				);
			}

			String capName = (type == DeviceType.INTEGRATED || type == DeviceType.CPU || type == DeviceType.VIRTUAL)
				? "integrated " + (name == null ? "" : name)
				: name;
			CrpHandshakeState.updateGpuCapabilities(maxTex, capName, persistentMap, vramMiB);
		}
		VulkanPipelineCacheManager.init((VulkanDevice) (Object) this, physicalDevice, this.deviceInfo);
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void crppackoptimizer$saveAndDestroyPipelineCache(CallbackInfo ci) {
		VulkanPipelineCacheManager.saveAndDestroy((VulkanDevice) (Object) this);
	}
}

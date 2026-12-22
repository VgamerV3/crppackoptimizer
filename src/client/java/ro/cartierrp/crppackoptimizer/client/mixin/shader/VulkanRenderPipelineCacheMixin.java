package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.shader.VulkanPipelineCacheManager;

/**
 * Feeds the persistent {@code VkPipelineCache} handle to both {@code vkCreateGraphicsPipelines}
 * calls in {@link VulkanRenderPipeline#compile} instead of {@code VK_NULL_HANDLE} ({@code 0L}).
 */
@Mixin(VulkanRenderPipeline.class)
public abstract class VulkanRenderPipelineCacheMixin {
	@ModifyArg(
		method = "compile",
		at = @At(
			value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VK12;vkCreateGraphicsPipelines(Lorg/lwjgl/vulkan/VkDevice;JLorg/lwjgl/vulkan/VkGraphicsPipelineCreateInfo$Buffer;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"
		),
		index = 1
	)
	private static long crppackoptimizer$usePersistentPipelineCache(long originalHandle) {
		long persistent = VulkanPipelineCacheManager.handleForActive();
		return persistent != 0L ? persistent : originalHandle;
	}

	@Inject(method = "compile", at = @At("RETURN"))
	private static void crppackoptimizer$markPipelineCacheDirty(CallbackInfoReturnable<VulkanRenderPipeline> cir) {
		if (cir.getReturnValue() != null) {
			VulkanPipelineCacheManager.markDirty();
		}
	}
}

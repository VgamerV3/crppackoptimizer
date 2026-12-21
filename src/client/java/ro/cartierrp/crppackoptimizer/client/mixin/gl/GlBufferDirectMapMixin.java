package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Skips clearGlErrors() during buffer mapping unless debugging is enabled.
 */
@Mixin(GlBuffer.Direct.class)
public abstract class GlBufferDirectMapMixin extends GlBuffer {
	protected GlBufferDirectMapMixin(int handle, long size, int usage, boolean canPersistentMap) {
		super(handle, size, usage, canPersistentMap);
	}

	@WrapOperation(
		method = "map",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;clearGlErrors()V"
		)
	)
	private void crppackoptimizer$skipClearErrorsUnlessDebug(Operation<Void> original) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()) {
			original.call();
			return;
		}
		GpuDevice device = RenderSystem.tryGetDevice();
		if (device != null && device.isDebuggingEnabled()) {
			original.call();
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlRenderPass;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.backend.opengl.GlTextureView;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.gl.DynamicMirrorRegistry;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;
import ro.cartierrp.crppackoptimizer.client.gl.GlTextureMipAccess;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Optimizes GlCommandEncoder hot paths on GL 4.0:
 * - Flushes dirty DynamicGpuDataStorageMapped CPU mirrors at setupDraw HEAD.
 * - Shadows UBO range binds, sampler unit binds, and texture base/max mip parameters.
 * - Passes wait flags 0 when awaitSubmit timeoutNS == 0L.
 * - Gates copyTextureToTexture error clearing/polling behind device.isDebuggingEnabled().
 */
@Mixin(GlCommandEncoder.class)
public abstract class GlCommandEncoderMixin {
	@Shadow @Final private GlDevice device;
	@Unique private GlTexture crppackoptimizer$lastSetupTexture;

	@Inject(method = "setupDraw", at = @At("HEAD"))
	private void crppackoptimizer$flushDynamicMirrorsBeforeDraw(GlRenderPass pass, CallbackInfo ci) {
		this.crppackoptimizer$lastSetupTexture = null;
		DynamicMirrorRegistry.flushAllDirty();
	}

	@WrapOperation(
		method = "setupDraw",
		at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL33C;glBindBufferRange(IIIJJ)V")
	)
	private void crppackoptimizer$shadowBindBufferRange(
		int target,
		int index,
		int buffer,
		long offset,
		long size,
		Operation<Void> original
	) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled() || !GlStateShadow.shadowingAllowed()) {
			original.call(target, index, buffer, offset, size);
			return;
		}
		GlStateShadow.bindUboRange(target, index, buffer, offset, size);
	}

	@WrapOperation(
		method = "setupDraw",
		at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL33C;glBindSampler(II)V")
	)
	private void crppackoptimizer$shadowBindSampler(int unit, int sampler, Operation<Void> original) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled() || !GlStateShadow.shadowingAllowed()) {
			original.call(unit, sampler);
			return;
		}
		GlStateShadow.bindSampler(unit, sampler);
	}

	@WrapOperation(
		method = "setupDraw",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlTextureView;texture()Lcom/mojang/renderpearl/backend/opengl/GlTexture;"
		)
	)
	private GlTexture crppackoptimizer$captureSetupTexture(GlTextureView view, Operation<GlTexture> original) {
		GlTexture tex = original.call(view);
		this.crppackoptimizer$lastSetupTexture = tex;
		return tex;
	}

	@WrapOperation(
		method = "setupDraw",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_texParameter(III)V"
		)
	)
	private void crppackoptimizer$skipRedundantMipTexParameter(int target, int pname, int param, Operation<Void> original) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& this.crppackoptimizer$lastSetupTexture instanceof GlTextureMipAccess mipCache) {
			if (pname == 33084) { // GL_TEXTURE_BASE_LEVEL
				if (mipCache.crppackoptimizer$getBaseMip() == param) {
					return;
				}
				mipCache.crppackoptimizer$setBaseMip(param);
			} else if (pname == 33085) { // GL_TEXTURE_MAX_LEVEL
				if (mipCache.crppackoptimizer$getMaxMip() == param) {
					return;
				}
				mipCache.crppackoptimizer$setMaxMip(param);
			}
		}
		original.call(target, pname, param);
	}

	@WrapOperation(
		method = "awaitSubmit",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glClientWaitSync(JIJ)I"
		)
	)
	private int crppackoptimizer$avoidFlushOnZeroTimeoutWait(
		long sync,
		int flags,
		long timeout,
		Operation<Integer> original
	) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled() && timeout == 0L) {
			return original.call(sync, 0, 0L);
		}
		return original.call(sync, flags, timeout);
	}

	@WrapOperation(
		method = "copyTextureToTexture",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;clearGlErrors()V"
		)
	)
	private void crppackoptimizer$gateCopyClearErrors(Operation<Void> original) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled() || this.device.isDebuggingEnabled()) {
			original.call();
		}
	}

	@WrapOperation(
		method = "copyTextureToTexture",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_getError()I"
		)
	)
	private int crppackoptimizer$gateCopyGetError(Operation<Integer> original) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled() || this.device.isDebuggingEnabled()) {
			return original.call();
		}
		return 0;
	}
}

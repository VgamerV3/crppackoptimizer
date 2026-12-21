package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.DirectStateAccess;
import com.mojang.renderpearl.backend.opengl.GlUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Mixin 4b for DirectStateAccess$Emulated:
 * - Binds GL_COPY_WRITE_BUFFER (36663) instead of GL_ELEMENT_ARRAY_BUFFER to prevent
 *   corrupting the currently bound VAO's element buffer binding.
 * - Drops redundant trailing unbind (_glBindBuffer(target, 0)) on scratch copy targets.
 */
@Mixin(DirectStateAccess.Emulated.class)
public abstract class DirectStateAccessEmulatedMixin {
	@Redirect(
		method = {
			"bufferData(IJI)V",
			"bufferData(ILjava/nio/ByteBuffer;I)V",
			"bufferSubData",
			"bufferStorage(IJI)V",
			"bufferStorage(ILjava/nio/ByteBuffer;I)V",
			"mapBufferRange",
			"unmapBuffer",
			"flushMappedBufferRange"
		},
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlUtil;selectBufferBindTarget(I)I"
		)
	)
	private int crppackoptimizer$useCopyWriteBuffer(int usage) {
		return FeatureFlags.renderPearlGl4OptimizationsEnabled()
			? GlStateShadow.GL_COPY_WRITE_BUFFER
			: GlUtil.selectBufferBindTarget(usage);
	}

	@WrapOperation(
		method = {
			"bufferData(IJI)V",
			"bufferData(ILjava/nio/ByteBuffer;I)V",
			"bufferSubData",
			"bufferStorage(IJI)V",
			"bufferStorage(ILjava/nio/ByteBuffer;I)V",
			"mapBufferRange",
			"unmapBuffer",
			"flushMappedBufferRange",
			"copyBufferSubData"
		},
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;_glBindBuffer(II)V"
		)
	)
	private void crppackoptimizer$dropTrailingScratchUnbind(int target, int buffer, Operation<Void> original) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& buffer == 0
			&& (target == GlStateShadow.GL_COPY_WRITE_BUFFER || target == GlStateShadow.GL_COPY_READ_BUFFER)) {
			return;
		}
		original.call(target, buffer);
	}
}

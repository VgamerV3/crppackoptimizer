package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.GlProgram;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL41C;
import org.lwjgl.opengl.GLCapabilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.client.shader.ShaderDiskCache;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Sets {@code GL_PROGRAM_BINARY_RETRIEVABLE_HINT} right before {@code glLinkProgram}
 * when OpenGL 4.1+ program binary caching has passed its startup canary, enabling
 * Mesa, Intel, AMD, and NVIDIA drivers to export retrievable program binaries.
 */
@Mixin(GlProgram.class)
public abstract class GlProgramBinaryHintMixin {
	@WrapOperation(
		method = "link",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;glLinkProgram(I)V"
		)
	)
	private static void crppackoptimizer$enableProgramBinaryHint(int programId, Operation<Void> original) {
		if (FeatureFlags.reloadOptimizerEnabled() && ShaderDiskCache.isTier2Ready()) {
			try {
				GLCapabilities caps = GL.getCapabilities();
				if (caps != null && caps.OpenGL41) {
					GL41C.glProgramParameteri(programId, GL41C.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GL11C.GL_TRUE);
				}
			} catch (Throwable ignored) {
				// Best-effort hint; never interfere with shader linking.
			}
		}
		original.call(programId);
	}
}

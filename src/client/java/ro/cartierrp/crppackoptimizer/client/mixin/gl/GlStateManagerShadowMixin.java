package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import org.joml.Vector4fc;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.FloatBuffer;

/**
 * Mixin 6a for GlStateManager:
 * - Shadows _glUseProgram, _glBindVertexArray, _glBindBuffer (excluding GL_ELEMENT_ARRAY_BUFFER),
 *   _polygonMode, and _scissorBox.
 * - Replaces per-clear float[4] heap allocation in _clearBuffer with stack-allocated nglClearBufferfv.
 * - Never touches _viewport (zero conflict with Sodium).
 */
@Mixin(GlStateManager.class)
public abstract class GlStateManagerShadowMixin {
	@Inject(method = "_glUseProgram", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$shadowUseProgram(int program, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& GlStateShadow.shadowingAllowed()
			&& GlStateShadow.tryShadowUseProgram(program)) {
			ci.cancel();
		}
	}

	@Inject(method = "glDeleteProgram", at = @At("TAIL"))
	private static void crppackoptimizer$onDeleteProgram(int program, CallbackInfo ci) {
		GlStateShadow.onProgramDeleted(program);
	}

	@Inject(method = "_glBindVertexArray", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$shadowBindVertexArray(int vao, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& GlStateShadow.shadowingAllowed()
			&& GlStateShadow.tryShadowBindVertexArray(vao)) {
			ci.cancel();
		}
	}

	@Inject(method = "_glBindBuffer", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$shadowBindBuffer(int target, int buffer, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& GlStateShadow.shadowingAllowed()
			&& GlStateShadow.tryShadowBindBuffer(target, buffer)) {
			ci.cancel();
		}
	}

	@Inject(method = "_glDeleteBuffers", at = @At("TAIL"))
	private static void crppackoptimizer$onDeleteBuffer(int buffer, CallbackInfo ci) {
		GlStateShadow.onBufferDeleted(buffer);
	}

	@Inject(method = "_polygonMode", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$shadowPolygonMode(int face, int mode, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& GlStateShadow.shadowingAllowed()
			&& GlStateShadow.tryShadowPolygonMode(face, mode)) {
			ci.cancel();
		}
	}

	@Inject(method = "_scissorBox", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$shadowScissorBox(int x, int y, int w, int h, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& GlStateShadow.shadowingAllowed()
			&& GlStateShadow.tryShadowScissorBox(x, y, w, h)) {
			ci.cancel();
		}
	}

	@Inject(method = "_clearBuffer(ILorg/joml/Vector4fc;)V", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$stackClearBuffer(int drawBuffer, Vector4fc color, CallbackInfo ci) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()) {
			return;
		}
		RenderSystem.assertOnRenderThread();
		try (MemoryStack stack = MemoryStack.stackPush()) {
			FloatBuffer buf = stack.floats(color.x(), color.y(), color.z(), color.w());
			GL33C.nglClearBufferfv(6144, drawBuffer, org.lwjgl.system.MemoryUtil.memAddress(buf));
		}
		ci.cancel();
	}
}

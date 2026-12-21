package ro.cartierrp.crppackoptimizer.client.mixin.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.backend.opengl.DirectStateAccess;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.GameRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.font.FontBitmapLruCache;
import ro.cartierrp.crppackoptimizer.client.render.ChunkUploadBudgeter;
import ro.cartierrp.crppackoptimizer.client.render.GuiCacheFbo;
import ro.cartierrp.crppackoptimizer.client.render.WorldResolutionScaler;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

import java.util.Optional;

/**
 * Scales the 3D world render target during renderLevel -> blitEntityOutline -> applyPostEffects,
 * then upscales back to native resolution before HUD/GUI rendering while respecting CartierRP
 * minimum resolution floors and UI post-effect native snap rules.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererResolutionMixin {
	@Shadow @Final private Minecraft minecraft;
	@Shadow @Final private GameRenderState gameRenderState;
	@Shadow @Final private GlobalSettingsUniform globalSettingsUniform;
	@Shadow @Final @Mutable private RenderTarget mainRenderTarget;
	@Shadow @Final @Mutable private RenderTarget hud3DTarget;

	@Unique private TextureTarget crppackoptimizer$scaledWorldTarget;
	@Unique private RenderTarget crppackoptimizer$savedNativeTarget;
	@Unique private TextureTarget crppackoptimizer$scaledHud3dTarget;
	@Unique private RenderTarget crppackoptimizer$savedNativeHud3dTarget;
	@Unique private TextureTarget crppackoptimizer$scaledEntityOutlineTarget;
	@Unique private RenderTarget crppackoptimizer$savedNativeEntityOutlineTarget;
	@Unique private boolean crppackoptimizer$worldScaledThisFrame;

	@Inject(method = "render", at = @At("HEAD"))
	private void crppackoptimizer$beginFrameBudgets(CallbackInfo ci) {
		ChunkUploadBudgeter.beginFrame();
		FontBitmapLruCache.drainDeferredCloses();
		String scaleCfg = FeatureFlags.worldResolutionScale();
		if (WorldResolutionScaler.parseConfiguredScale(scaleCfg) < 0.0f) {
			WorldResolutionScaler.recordFrameAndUpdateAuto(System.nanoTime(), FeatureFlags.worldResolutionTargetFps());
		}
	}

	@Inject(
		method = "render",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel()V"
		)
	)
	private void crppackoptimizer$swapToScaledWorldTarget(CallbackInfo ci) {
		this.crppackoptimizer$worldScaledThisFrame = false;
		this.crppackoptimizer$savedNativeTarget = null;
		this.crppackoptimizer$savedNativeHud3dTarget = null;
		this.crppackoptimizer$savedNativeEntityOutlineTarget = null;
		int winW = this.gameRenderState.windowRenderState.width;
		int winH = this.gameRenderState.windowRenderState.height;
		long gameTime = this.gameRenderState.shouldRenderLevel ? this.gameRenderState.levelRenderState.gameTime : 0L;
		WorldResolutionScaler.ScaledSize target = WorldResolutionScaler.resolveTargetSize(
			FeatureFlags.worldResolutionScale(),
			gameTime,
			this.gameRenderState.requestedPostEffects,
			CrpHandshakeState.isRealismActive(),
			winW,
			winH
		);
		if (!target.scaled()) {
			return;
		}
		if (this.crppackoptimizer$scaledWorldTarget == null
			|| this.crppackoptimizer$scaledWorldTarget.width != target.width()
			|| this.crppackoptimizer$scaledWorldTarget.height != target.height()) {
			if (this.crppackoptimizer$scaledWorldTarget != null) {
				this.crppackoptimizer$scaledWorldTarget.destroyBuffers();
			}
			this.crppackoptimizer$scaledWorldTarget = new TextureTarget(
				"CRP Scaled World",
				target.width(),
				target.height(),
				GpuFormat.RGBA8_UNORM,
				GpuFormat.D32_FLOAT
			);
			if (this.crppackoptimizer$scaledHud3dTarget != null) {
				this.crppackoptimizer$scaledHud3dTarget.destroyBuffers();
			}
			this.crppackoptimizer$scaledHud3dTarget = new TextureTarget(
				"CRP Scaled 3D HUD",
				target.width(),
				target.height(),
				null,
				GpuFormat.D32_FLOAT
			);
			if (this.crppackoptimizer$scaledEntityOutlineTarget != null) {
				this.crppackoptimizer$scaledEntityOutlineTarget.destroyBuffers();
			}
			this.crppackoptimizer$scaledEntityOutlineTarget = new TextureTarget(
				"CRP Scaled Entity Outline",
				target.width(),
				target.height(),
				GpuFormat.RGBA8_UNORM,
				null
			);
		} else if (this.crppackoptimizer$scaledEntityOutlineTarget == null
			|| this.crppackoptimizer$scaledEntityOutlineTarget.width != target.width()
			|| this.crppackoptimizer$scaledEntityOutlineTarget.height != target.height()) {
			if (this.crppackoptimizer$scaledEntityOutlineTarget != null) {
				this.crppackoptimizer$scaledEntityOutlineTarget.destroyBuffers();
			}
			this.crppackoptimizer$scaledEntityOutlineTarget = new TextureTarget(
				"CRP Scaled Entity Outline",
				target.width(),
				target.height(),
				GpuFormat.RGBA8_UNORM,
				null
			);
		}
		RenderSystem.getDevice().createCommandEncoder().clearColorAndDepthTextures(
			this.crppackoptimizer$scaledWorldTarget.getColorTexture(),
			this.gameRenderState.guiRenderState.clearColorOverride,
			this.crppackoptimizer$scaledWorldTarget.getDepthTexture(),
			0.0
		);
		this.crppackoptimizer$savedNativeTarget = this.mainRenderTarget;
		this.crppackoptimizer$savedNativeHud3dTarget = this.hud3DTarget;
		this.mainRenderTarget = this.crppackoptimizer$scaledWorldTarget;
		this.hud3DTarget = this.crppackoptimizer$scaledHud3dTarget;
		if (this.minecraft != null && this.minecraft.levelRenderer != null) {
			this.crppackoptimizer$savedNativeEntityOutlineTarget = this.minecraft.levelRenderer.entityOutlineTarget;
			this.minecraft.levelRenderer.entityOutlineTarget = this.crppackoptimizer$scaledEntityOutlineTarget;
		}
		this.crppackoptimizer$worldScaledThisFrame = true;
		this.crppackoptimizer$updateGlobalSettingsSize(target.width(), target.height());
	}

	@Inject(
		method = "render",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/GameRenderer;applyPostEffects()V",
			shift = At.Shift.AFTER
		)
	)
	private void crppackoptimizer$restoreAndUpscaleWorldTarget(CallbackInfo ci) {
		if (!this.crppackoptimizer$worldScaledThisFrame || this.crppackoptimizer$savedNativeTarget == null) {
			return;
		}
		RenderTarget nativeTarget = this.crppackoptimizer$savedNativeTarget;
		RenderTarget nativeHud3d = this.crppackoptimizer$savedNativeHud3dTarget;
		TextureTarget scaledTarget = this.crppackoptimizer$scaledWorldTarget;
		this.mainRenderTarget = nativeTarget;
		if (nativeHud3d != null) {
			this.hud3DTarget = nativeHud3d;
		}
		if (this.crppackoptimizer$savedNativeEntityOutlineTarget != null
			&& this.minecraft != null && this.minecraft.levelRenderer != null) {
			this.minecraft.levelRenderer.entityOutlineTarget = this.crppackoptimizer$savedNativeEntityOutlineTarget;
		}
		this.crppackoptimizer$savedNativeTarget = null;
		this.crppackoptimizer$savedNativeHud3dTarget = null;
		this.crppackoptimizer$savedNativeEntityOutlineTarget = null;
		this.crppackoptimizer$worldScaledThisFrame = false;

		int winW = this.gameRenderState.windowRenderState.width;
		int winH = this.gameRenderState.windowRenderState.height;
		if (scaledTarget != null) {
			crppackoptimizer$upscaleWorldTarget(scaledTarget, nativeTarget, FeatureFlags.worldResolutionLinearFilter());
		}
		this.crppackoptimizer$updateGlobalSettingsSize(winW, winH);
	}

	@Inject(method = "render", at = @At("RETURN"))
	private void crppackoptimizer$ensureNativeTargetRestored(CallbackInfo ci) {
		if (this.crppackoptimizer$worldScaledThisFrame && this.crppackoptimizer$savedNativeTarget != null) {
			this.mainRenderTarget = this.crppackoptimizer$savedNativeTarget;
			if (this.crppackoptimizer$savedNativeHud3dTarget != null) {
				this.hud3DTarget = this.crppackoptimizer$savedNativeHud3dTarget;
			}
			if (this.crppackoptimizer$savedNativeEntityOutlineTarget != null
				&& this.minecraft != null && this.minecraft.levelRenderer != null) {
				this.minecraft.levelRenderer.entityOutlineTarget = this.crppackoptimizer$savedNativeEntityOutlineTarget;
			}
			this.crppackoptimizer$savedNativeTarget = null;
			this.crppackoptimizer$savedNativeHud3dTarget = null;
			this.crppackoptimizer$savedNativeEntityOutlineTarget = null;
			this.crppackoptimizer$worldScaledThisFrame = false;
		}
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void crppackoptimizer$closeScaledTarget(CallbackInfo ci) {
		if (this.crppackoptimizer$scaledWorldTarget != null) {
			this.crppackoptimizer$scaledWorldTarget.destroyBuffers();
			this.crppackoptimizer$scaledWorldTarget = null;
		}
		if (this.crppackoptimizer$scaledHud3dTarget != null) {
			this.crppackoptimizer$scaledHud3dTarget.destroyBuffers();
			this.crppackoptimizer$scaledHud3dTarget = null;
		}
		if (this.crppackoptimizer$scaledEntityOutlineTarget != null) {
			this.crppackoptimizer$scaledEntityOutlineTarget.destroyBuffers();
			this.crppackoptimizer$scaledEntityOutlineTarget = null;
		}
		GuiCacheFbo.destroy();
		FontBitmapLruCache.flushAllDeferredCloses();
	}

	@Unique
	private void crppackoptimizer$updateGlobalSettingsSize(int width, int height) {
		this.globalSettingsUniform.update(
			width,
			height,
			this.gameRenderState.optionsRenderState.glintStrength,
			this.gameRenderState.shouldRenderLevel ? this.gameRenderState.levelRenderState.gameTime : 0L,
			this.gameRenderState.shouldRenderLevel ? this.gameRenderState.levelRenderState.worldPartialTicks : 0.0f,
			this.gameRenderState.optionsRenderState.menuBackgroundBlurriness,
			this.gameRenderState.levelRenderState.cameraRenderState.pos,
			this.gameRenderState.optionsRenderState.textureFiltering == TextureFilteringMethod.RGSS
		);
	}

	@Unique
	private static void crppackoptimizer$upscaleWorldTarget(TextureTarget src, RenderTarget dst, boolean linear) {
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		if (encoder instanceof FrontendCommandEncoder frontend
			&& frontend.backend() instanceof GlCommandEncoder glEncoder
			&& src.getColorTexture() instanceof GlTexture srcTex
			&& dst.getColorTexture() instanceof GlTexture dstTex) {
			DirectStateAccess dsa = glEncoder.device.directStateAccess();
			dsa.bindFrameBufferTextures(glEncoder.readFbo, srcTex.glId(), 0, 0, 0);
			dsa.bindFrameBufferTextures(glEncoder.drawFbo, dstTex.glId(), 0, 0, 0);
			GlStateManager._disableScissorTest();
			int filter = linear ? 9729 : 9728; // GL_LINEAR : GL_NEAREST
			dsa.blitFrameBuffers(
				glEncoder.readFbo, glEncoder.drawFbo,
				0, 0, src.width, src.height,
				0, 0, dst.width, dst.height,
				16384, // GL_COLOR_BUFFER_BIT
				filter
			);
			return;
		}
		// Backend-agnostic depthless opaque blit pass for non-OpenGL backends (Vulkan).
		try (RenderPass pass = encoder.createRenderPass(
			() -> "CRP World Upscale",
			dst.getColorTextureView(),
			Optional.empty()
		)) {
			RenderSystem.bindDefaultUniforms(pass);
			pass.setPipeline(RenderSystem.getCompiledPipeline(RenderPipelines.TRACY_BLIT));
			pass.setUniform(
				"InSampler",
				src.getColorTextureView(),
				RenderSystem.getSamplerCache().getClampToEdge(linear ? FilterMode.LINEAR : FilterMode.NEAREST)
			);
			pass.draw(3, 1, 0, 0);
		}
	}
}

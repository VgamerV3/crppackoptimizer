package ro.cartierrp.crppackoptimizer.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.render.GuiCacheFbo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Optional 12-15 Hz HUD framebuffer cache. On static HUD frames (no open screen
 * or overlay), skips full HUD vertex building and composites the cached HUD FBO
 * in a single fullscreen blended blit.
 */
@Mixin(GuiRenderer.class)
public abstract class GuiCacheRendererMixin {
	@Shadow @Final private GuiRenderState renderState;

	@WrapMethod(method = "render")
	private void crppackoptimizer$renderWithHudCache(Operation<Void> original) {
		if (!FeatureFlags.hudFrameCacheEnabled()) {
			original.call();
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (!GuiCacheFbo.isCacheEligible(mc)) {
			GuiCacheFbo.markDirty();
			original.call();
			return;
		}
		RenderTarget mainTarget = mc.gameRenderer.mainRenderTarget();
		if (mainTarget == null) {
			original.call();
			return;
		}
		int width = mainTarget.width;
		int height = mainTarget.height;
		if (!GuiCacheFbo.needsRefresh(mc, width, height, FeatureFlags.hudFrameCacheInterval())) {
			GuiCacheFbo.recordCachedFrame();
			GuiCacheFbo.compositeTo(mainTarget);
			this.renderState.reset();
			return;
		}
		RenderTarget cacheTarget = GuiCacheFbo.prepareForRefresh(mc, width, height);
		mc.gameRenderer.mainRenderTarget = cacheTarget;
		try {
			original.call();
		} finally {
			mc.gameRenderer.mainRenderTarget = mainTarget;
		}
		GuiCacheFbo.compositeTo(mainTarget);
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void crppackoptimizer$closeHudCache(CallbackInfo ci) {
		GuiCacheFbo.destroy();
	}
}

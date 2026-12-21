package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.backend.opengl.GlSurface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;

/**
 * Mixin 6c for GlSurface:
 * Resets volatile GL state shadows after swap-buffers at TAIL so third-party overlays
 * (Discord, Steam, OBS) cannot desynchronize cached bindings.
 * Uses TAIL (zero conflict with Sodium's present RETURN hook).
 */
@Mixin(GlSurface.class)
public abstract class GlSurfacePresentMixin {
	@Inject(method = "present", at = @At("TAIL"))
	private void crppackoptimizer$resetShadowsAfterPresent(CallbackInfo ci) {
		GlStateShadow.resetVolatileBindings();
	}
}

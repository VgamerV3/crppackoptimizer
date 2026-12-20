package ro.cartierrp.crppackoptimizer.client.mixin.compat;

import ro.cartierrp.crppackoptimizer.client.compat.ImmediatelyFastFontAtlasCompat;
import net.minecraft.client.renderer.ShaderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShaderManager.class)
public abstract class ShaderManagerCompatMixin {
	@Inject(method = "apply", at = @At("HEAD"))
	private void crppackoptimizer$beforeShaderApply(CallbackInfo ci) {
		ImmediatelyFastFontAtlasCompat.disableReenableForPackRemoval();
	}
}

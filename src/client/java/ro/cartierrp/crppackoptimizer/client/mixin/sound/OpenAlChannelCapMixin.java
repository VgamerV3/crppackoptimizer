package ro.cartierrp.crppackoptimizer.client.mixin.sound;

import com.mojang.blaze3d.audio.Library;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

/**
 * Caps OpenAL mixer channel count on low-tier hardware to reduce software DSP overhead.
 */
@Mixin(Library.class)
public abstract class OpenAlChannelCapMixin {
	@Inject(method = "getChannelCount", at = @At("RETURN"), cancellable = true)
	private void crppackoptimizer$capOpenAlChannels(CallbackInfoReturnable<Integer> cir) {
		if (!FeatureFlags.audioChannelCapEnabled() || !CrpHandshakeState.isLowTier()) {
			return;
		}
		int cap = Math.max(24, Math.min(32, FeatureFlags.audioChannelCap()));
		int reported = cir.getReturnValueI();
		if (reported > cap) {
			cir.setReturnValue(cap);
		}
	}
}

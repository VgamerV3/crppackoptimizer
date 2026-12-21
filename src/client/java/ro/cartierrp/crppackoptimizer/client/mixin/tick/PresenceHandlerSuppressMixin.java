package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.client.gui.screens.social.PresenceHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/** Suppresses periodic social presence HTTP posting during client ticks. */
@Mixin(PresenceHandler.class)
public abstract class PresenceHandlerSuppressMixin {
	@Inject(method = "tick", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$suppressPresenceTick(CallbackInfo ci) {
		if (FeatureFlags.clientTickOptimizationsEnabled()) {
			ci.cancel();
		}
	}
}

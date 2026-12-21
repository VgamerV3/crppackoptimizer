package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.client.gui.screens.social.RemoteFriendListUpdateHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/** Suppresses periodic background friend-list polling threads. */
@Mixin(RemoteFriendListUpdateHandler.class)
public abstract class RemoteFriendListSuppressMixin {
	@Inject(method = "start", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$suppressFriendListPolling(CallbackInfo ci) {
		if (FeatureFlags.clientTickOptimizationsEnabled()) {
			ci.cancel();
		}
	}
}

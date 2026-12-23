package ro.cartierrp.crppackoptimizer.client.mixin.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Prevents automatic {@code PauseScreen} opening on window focus loss when Streamer Mode is enabled.
 * Manual ESC presses call {@code pauseGame(false)} directly and remain unaffected.
 */
@Mixin(Minecraft.class)
public abstract class StreamerFocusMixin {
	@Shadow private long lastActiveTime;

	@Inject(method = "pauseIfInactive", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipFocusLossAutoPause(CallbackInfo ci) {
		if (FeatureFlags.streamerModeEnabled()) {
			this.lastActiveTime = Util.getMillis();
			ci.cancel();
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.ui;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Disables vanilla inactivity/iconified/AFK framerate throttling when Streamer Mode is enabled.
 * Priority 1100 ensures this runs outer to Dynamic FPS's default-priority injection on
 * {@code getFramerateLimit()}.
 */
@Mixin(value = FramerateLimitTracker.class, priority = 1100)
public abstract class FramerateLimitTrackerMixin {
	@Shadow private int framerateLimit;

	@Inject(method = "getFramerateLimit", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$uncapFramerateLimit(CallbackInfoReturnable<Integer> cir) {
		if (FeatureFlags.streamerModeEnabled()) {
			cir.setReturnValue(this.framerateLimit);
		}
	}

	@Inject(method = "getThrottleReason", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$clearThrottleReason(
		CallbackInfoReturnable<FramerateLimitTracker.FramerateThrottleReason> cir
	) {
		if (FeatureFlags.streamerModeEnabled()) {
			cir.setReturnValue(FramerateLimitTracker.FramerateThrottleReason.NONE);
		}
	}

	@Inject(method = "isHeavilyThrottled", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$clearHeavyThrottle(CallbackInfoReturnable<Boolean> cir) {
		if (FeatureFlags.streamerModeEnabled()) {
			cir.setReturnValue(Boolean.FALSE);
		}
	}
}

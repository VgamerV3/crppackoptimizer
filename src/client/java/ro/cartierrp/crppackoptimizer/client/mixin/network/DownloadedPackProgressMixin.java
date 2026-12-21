package ro.cartierrp.crppackoptimizer.client.mixin.network;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.network.DownloadProgressThrottler;

import java.util.OptionalLong;

/**
 * Throttles per-chunk download toast updates in {@code DownloadedPackSource$3}
 * so large pack downloads queue at most ~100 main-thread UI updates.
 */
@Mixin(targets = "net.minecraft.client.resources.server.DownloadedPackSource$3")
public abstract class DownloadedPackProgressMixin {
	@Shadow private OptionalLong totalBytes;

	@Unique
	private final DownloadProgressThrottler crppackoptimizer$throttler = new DownloadProgressThrottler();

	@Inject(method = "downloadStart", at = @At("HEAD"))
	private void crppackoptimizer$resetThrottler(OptionalLong total, CallbackInfo ci) {
		this.crppackoptimizer$throttler.reset();
	}

	@Inject(method = "downloadedBytes", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$throttleProgress(long downloaded, CallbackInfo ci) {
		if (!this.crppackoptimizer$throttler.shouldUpdate(downloaded, this.totalBytes, System.nanoTime())) {
			ci.cancel();
		}
	}
}

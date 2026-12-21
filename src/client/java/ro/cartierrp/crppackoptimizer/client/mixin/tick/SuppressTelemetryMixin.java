package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.client.telemetry.ClientTelemetryManager;
import net.minecraft.client.telemetry.TelemetryEventSender;
import net.minecraft.client.telemetry.TelemetryLogManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Suppresses the background ClientTelemetryManager log writer and sender thread.
 */
@Mixin(ClientTelemetryManager.class)
public abstract class SuppressTelemetryMixin {
	@Redirect(
		method = "<init>",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/telemetry/TelemetryLogManager;open(Ljava/nio/file/Path;)Ljava/util/concurrent/CompletableFuture;"
		)
	)
	private CompletableFuture<Optional<TelemetryLogManager>> crppackoptimizer$skipTelemetryLogOpen(Path directory) {
		if (FeatureFlags.clientTickOptimizationsEnabled()) {
			return CompletableFuture.completedFuture(Optional.empty());
		}
		return TelemetryLogManager.open(directory);
	}

	@Inject(method = "createEventSender", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$disableTelemetrySenderThread(CallbackInfoReturnable<TelemetryEventSender> cir) {
		if (FeatureFlags.clientTickOptimizationsEnabled()) {
			cir.setReturnValue(TelemetryEventSender.DISABLED);
		}
	}
}

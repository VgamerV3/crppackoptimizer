package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import com.mojang.realmsclient.gui.RealmsDataFetcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.time.Duration;

/**
 * Stretches background RealmsDataFetcher polling intervals so background Realms
 * tasks stay quiet while playing multiplayer servers.
 */
@Mixin(RealmsDataFetcher.class)
public abstract class LazyRealmsDataFetcherMixin {
	@ModifyArg(
		method = "<init>",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/realmsclient/gui/task/DataFetcher;createTask(Ljava/lang/String;Ljava/util/concurrent/Callable;Ljava/time/Duration;Lcom/mojang/realmsclient/gui/task/RepeatedDelayStrategy;)Lcom/mojang/realmsclient/gui/task/DataFetcher$Task;"
		),
		index = 2
	)
	private Duration crppackoptimizer$stretchRealmsPollInterval(Duration original) {
		if (!FeatureFlags.clientTickOptimizationsEnabled()) {
			return original;
		}
		Duration floor = Duration.ofMinutes(30);
		return original.compareTo(floor) < 0 ? floor : original;
	}
}

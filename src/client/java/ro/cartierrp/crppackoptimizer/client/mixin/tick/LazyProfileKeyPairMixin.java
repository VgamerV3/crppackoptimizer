package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.AccountProfileKeyPairManager;
import net.minecraft.world.entity.player.ProfileKeyPair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Defers eager startup profile key-pair network fetches until the client actually
 * enters a multiplayer connection.
 */
@Mixin(AccountProfileKeyPairManager.class)
public abstract class LazyProfileKeyPairMixin {
	@Inject(method = "prepareKeyPair", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$deferKeyPairUntilConnected(CallbackInfoReturnable<CompletableFuture<Optional<ProfileKeyPair>>> cir) {
		if (!FeatureFlags.clientTickOptimizationsEnabled()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.getConnection() == null) {
			cir.setReturnValue(CompletableFuture.completedFuture(Optional.empty()));
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/** Cancels client-side ArmorStand.pushEntities() queries (server-authoritative only). */
@Mixin(ArmorStand.class)
public abstract class ArmorStandPushMixin {
	@Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipClientArmorStandPush(CallbackInfo ci) {
		ArmorStand self = (ArmorStand) (Object) this;
		if (self.level().isClientSide() && FeatureFlags.clientTickOptimizationsEnabled()) {
			ci.cancel();
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Cancels client-side LivingEntity.pushEntities() for distant (> 4m) non-LocalPlayer
 * entities. LocalPlayer push physics remain 100% untouched.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityPushMixin {
	@Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipDistantClientLivingPush(CallbackInfo ci) {
		LivingEntity self = (LivingEntity) (Object) this;
		if (!self.level().isClientSide() || self instanceof LocalPlayer || !FeatureFlags.clientTickOptimizationsEnabled()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc != null ? mc.player : null;
		if (player == null || self.distanceToSqr(player) > 16.0) {
			ci.cancel();
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/** Skips client-side fluid interaction block scans for marker ArmorStands. */
@Mixin(Entity.class)
public abstract class EntityMarkerFluidMixin {
	@Inject(method = "updateFluidInteraction", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipMarkerArmorStandFluidScan(CallbackInfoReturnable<Boolean> cir) {
		Entity self = (Entity) (Object) this;
		if (self instanceof ArmorStand stand
			&& stand.isMarker()
			&& self.level().isClientSide()
			&& FeatureFlags.clientTickOptimizationsEnabled()) {
			cir.setReturnValue(false);
		}
	}
}

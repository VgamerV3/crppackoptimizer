package ro.cartierrp.crppackoptimizer.client.mixin.render;

import com.mojang.math.Transformation;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Short-circuits quaternion slerp when previous and current transformations are
 * identical, and snaps to the nearest endpoint for distant displays.
 */
@Mixin(targets = "net.minecraft.world.entity.Display$TransformationInterpolator")
public abstract class DisplayTransformThrottleMixin {
	@Shadow @Final private Transformation previous;
	@Shadow @Final private Transformation current;

	@Inject(method = "get(F)Lcom/mojang/math/Transformation;", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipRedundantSlerp(float progress, CallbackInfoReturnable<Transformation> cir) {
		if (!FeatureFlags.displayEntityCullingEnabled()) {
			return;
		}
		if (this.previous == this.current || (this.previous != null && this.previous.equals(this.current))) {
			cir.setReturnValue(this.current);
			return;
		}
		if (progress <= 0.0f) {
			cir.setReturnValue(this.previous);
		}
	}
}

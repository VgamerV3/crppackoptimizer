package ro.cartierrp.crppackoptimizer.client.mixin.render;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

import java.util.Queue;

/**
 * Caps active particles per ParticleGroup on low-tier hardware (default 512 vs vanilla 16384).
 */
@Mixin(ParticleGroup.class)
public abstract class ParticleGroupCapMixin<P extends Particle> {
	@Shadow @Final protected Queue<P> particles;

	@Inject(method = "add", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$capParticlesOnLowTier(Particle particle, CallbackInfoReturnable<Boolean> cir) {
		if (!FeatureFlags.particleCapEnabled() || !CrpHandshakeState.isLowTier()) {
			return;
		}
		int cap = FeatureFlags.lowTierParticleCap();
		if (this.particles.size() >= cap) {
			cir.setReturnValue(false);
		}
	}
}

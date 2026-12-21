package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Short-circuits FrontendRenderPass.setPipeline when the requested pipeline is
 * already bound, skipping attachment validation and backend calls.
 */
@Mixin(FrontendRenderPass.class)
public abstract class FrontendRenderPassMixin {
	@Shadow private boolean isClosed;
	@Shadow private FrontendRenderPipeline boundPipeline;

	@Inject(method = "setPipeline", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$shortCircuitSamePipeline(CompiledRenderPipeline pipeline, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& !this.isClosed
			&& pipeline != null
			&& pipeline == this.boundPipeline) {
			ci.cancel();
		}
	}
}

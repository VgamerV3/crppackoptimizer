package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.opengl.GlConst;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Maps USAGE_MAP_WRITE buffers to GL_STREAM_DRAW (35040) so GL 4.0 drivers
 * place dynamically written ring/transient buffers in host-visible streaming memory.
 */
@Mixin(GlConst.class)
public abstract class GlConstUsageMixin {
	@Inject(method = "bufferUsageToGlEnum", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$streamDrawForMapWrite(int usage, CallbackInfoReturnable<Integer> cir) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& (usage & GpuBuffer.USAGE_MAP_WRITE) != 0) {
			cir.setReturnValue(GlConst.GL_STREAM_DRAW);
		}
	}
}

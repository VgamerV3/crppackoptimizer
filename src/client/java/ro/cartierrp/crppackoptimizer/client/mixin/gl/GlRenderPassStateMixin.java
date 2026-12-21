package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlRenderPass;
import com.mojang.renderpearl.backend.opengl.GlRenderPipeline;
import it.unimi.dsi.fastutil.objects.ReferenceList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.gl.GlTransientFastUpload;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Eliminates redundant dirty flags in GlRenderPass.setPipeline and setUniform,
 * and uses a zero-List.of fast path in pushConstants on Fallback transient memory.
 */
@Mixin(GlRenderPass.class)
public abstract class GlRenderPassStateMixin {
	@Shadow @Final private GlCommandEncoder encoder;
	@Shadow @Final private GlDevice device;
	@Shadow protected GlRenderPipeline pipeline;
	@Shadow protected ReferenceList<Object> uniforms;
	@Shadow protected GpuBufferSlice pushConstants;
	@Shadow protected boolean pushConstantsDirty;

	@Inject(method = "setPipeline", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipIdenticalPipeline(BackendRenderPipeline nextPipeline, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& this.pipeline != null
			&& this.pipeline == nextPipeline) {
			ci.cancel();
		}
	}

	@Inject(method = "setUniform", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$skipIdenticalUniform(int slot, Object value, CallbackInfo ci) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& value != null
			&& slot >= 0
			&& slot < this.uniforms.size()
			&& Objects.equals(this.uniforms.get(slot), value)) {
			ci.cancel();
		}
	}

	@Inject(method = "pushConstants", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$fastPushConstants(ByteBuffer data, CallbackInfo ci) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()) {
			return;
		}
		TransientMemory transientMemory = this.encoder.transientMemory();
		if (transientMemory instanceof GlTransientFastUpload fast) {
			long alignment = this.device.getDeviceInfo().limits().minUniformOffsetAlignment();
			this.pushConstants = fast.crppackoptimizer$uploadSingleGpu(data, alignment, GpuBuffer.USAGE_UNIFORM);
			this.pushConstantsDirty = true;
			ci.cancel();
		}
	}
}

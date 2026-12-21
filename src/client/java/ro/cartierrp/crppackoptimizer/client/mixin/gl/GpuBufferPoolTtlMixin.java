package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.device.GpuDevice;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.Iterator;
import java.util.List;

/**
 * Mixin 5b for StagedVertexBuffer$GpuBufferPool:
 * - Calls tryRecycleBuffers() at the start of acquire() for immediate reuse.
 * - Replaces 1-frame available buffer eviction with a 120-frame idle TTL to prevent
 *   WDDM allocation thrashing (especially under GuiCacheFbo).
 */
@Mixin(StagedVertexBuffer.GpuBufferPool.class)
public abstract class GpuBufferPoolTtlMixin {
	@Unique private static final int CRPPACKOPTIMIZER$IDLE_TTL_FRAMES = 120;

	@Shadow @Final private List<GpuBuffer> available;
	@Shadow @Final private List<GpuBuffer> usedThisFrame;
	@Shadow @Final private List<StagedVertexBuffer.GpuBufferPool.PendingRecycle> pendingRecycle;
	@Shadow protected abstract void tryRecycleBuffers();

	@Unique
	private final Reference2IntOpenHashMap<GpuBuffer> crppackoptimizer$idleFrames = new Reference2IntOpenHashMap<>();

	@Inject(method = "acquire", at = @At("HEAD"))
	private void crppackoptimizer$recycleBeforeAcquire(GpuDevice device, int minSize, CallbackInfoReturnable<GpuBuffer> cir) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled() && !this.pendingRecycle.isEmpty()) {
			this.tryRecycleBuffers();
		}
	}

	@Inject(method = "acquire", at = @At("RETURN"))
	private void crppackoptimizer$clearIdleCounterOnAcquire(GpuDevice device, int minSize, CallbackInfoReturnable<GpuBuffer> cir) {
		GpuBuffer acquired = cir.getReturnValue();
		if (acquired != null) {
			this.crppackoptimizer$idleFrames.removeInt(acquired);
		}
	}

	@Inject(method = "endFrame", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$endFrameWithIdleTtl(GpuDevice device, CallbackInfo ci) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()) {
			return;
		}
		if (!this.usedThisFrame.isEmpty()) {
			GpuFence fence = device.createCommandEncoder().createFence();
			this.pendingRecycle.add(new StagedVertexBuffer.GpuBufferPool.PendingRecycle(List.copyOf(this.usedThisFrame), fence));
			this.usedThisFrame.clear();
		}
		if (!this.available.isEmpty()) {
			Iterator<GpuBuffer> it = this.available.iterator();
			while (it.hasNext()) {
				GpuBuffer buf = it.next();
				int idle = this.crppackoptimizer$idleFrames.getInt(buf) + 1;
				if (idle >= CRPPACKOPTIMIZER$IDLE_TTL_FRAMES) {
					this.crppackoptimizer$idleFrames.removeInt(buf);
					buf.close();
					it.remove();
				} else {
					this.crppackoptimizer$idleFrames.put(buf, idle);
				}
			}
		}
		this.tryRecycleBuffers();
		ci.cancel();
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void crppackoptimizer$clearIdleMapOnClose(CallbackInfo ci) {
		this.crppackoptimizer$idleFrames.clear();
	}
}

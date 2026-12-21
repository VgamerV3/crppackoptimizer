package ro.cartierrp.crppackoptimizer.client.mixin.render;

import com.mojang.blaze3d.vertex.StagingBuffer;
import com.mojang.blaze3d.vertex.UberGpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.render.ChunkUploadBudgeter;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.Map;

/**
 * Paces chunk VBO upload bursts on GL 4.0 GPUs and during join-settle ticks by
 * deferring excess staged allocations to the next frame without losing geometry.
 */
@Mixin(UberGpuBuffer.class)
public abstract class UberGpuBufferBudgetMixin<T> {
	@Shadow @Final private Object2ObjectOpenHashMap<T, UberGpuBuffer.StagedAllocationEntry<? extends T>> stagedAllocations;
	@Shadow @Final private ObjectOpenHashSet<T> skippedStagedAllocations;

	@Unique
	private Object2ObjectOpenHashMap<T, UberGpuBuffer.StagedAllocationEntry<? extends T>> crppackoptimizer$deferred;

	@Inject(method = "uploadStagedAllocations", at = @At("HEAD"))
	private void crppackoptimizer$deferExcessAllocations(
		GpuDevice device,
		StagingBuffer.Uploader uploader,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (!FeatureFlags.chunkUploadBudgetEnabled()
			|| !ChunkUploadBudgeter.isPacingActive()
			|| this.stagedAllocations.size() <= 1) {
			return;
		}
		ObjectIterator<Object2ObjectMap.Entry<T, UberGpuBuffer.StagedAllocationEntry<? extends T>>> it =
			this.stagedAllocations.object2ObjectEntrySet().fastIterator();
		while (it.hasNext()) {
			Object2ObjectMap.Entry<T, UberGpuBuffer.StagedAllocationEntry<? extends T>> entry = it.next();
			T key = entry.getKey();
			if (this.skippedStagedAllocations.contains(key)) {
				continue;
			}
			UberGpuBuffer.StagedAllocationEntry<? extends T> val = entry.getValue();
			long bytes = val != null && val.buffer != null ? val.buffer.size() : 0L;
			if (ChunkUploadBudgeter.canAcceptUpload(bytes)) {
				ChunkUploadBudgeter.recordUpload(bytes);
			} else {
				if (this.crppackoptimizer$deferred == null) {
					this.crppackoptimizer$deferred = new Object2ObjectOpenHashMap<>();
				}
				this.crppackoptimizer$deferred.put(key, val);
				it.remove();
			}
		}
	}

	@Inject(method = "uploadStagedAllocations", at = @At("RETURN"))
	private void crppackoptimizer$restoreDeferredAllocations(
		GpuDevice device,
		StagingBuffer.Uploader uploader,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (this.crppackoptimizer$deferred != null && !this.crppackoptimizer$deferred.isEmpty()) {
			this.stagedAllocations.putAll(this.crppackoptimizer$deferred);
			this.crppackoptimizer$deferred.clear();
		}
	}
}

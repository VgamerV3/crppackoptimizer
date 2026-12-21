package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import net.minecraft.client.renderer.DynamicGpuDataStorage;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.client.renderer.MappableRingBuffer;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.gl.DynamicMirrorRegistry;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Adds a direct CPU mirror with dirty-range batch flushing for DynamicGpuDataStorageMapped
 * on GL 4.0 GPUs without persistent mapping, turning hundreds of per-draw map/unmap pairs
 * into a single bufferSubData flush per dirty range before draw setup.
 */
@Mixin(DynamicGpuDataStorageMapped.class)
public abstract class DynamicGpuDataStorageMappedMixin<T extends DynamicGpuDataStorage.DynamicGpuData>
	implements DynamicMirrorRegistry.FlushableMirror {

	@Shadow @Final private int blockSize;
	@Shadow private MappableRingBuffer ringBuffer;
	@Shadow private int nextBlock;
	@Shadow private int capacity;
	@Shadow private T lastData;
	@Shadow protected abstract void resizeBuffers(int newCapacity);

	@Unique private boolean crppackoptimizer$mirrorActive;
	@Unique private boolean crppackoptimizer$registeredDirty;
	@Unique private ByteBuffer crppackoptimizer$cpuMirror;
	@Unique private int crppackoptimizer$dirtyStart = -1;
	@Unique private int crppackoptimizer$dirtyEnd = 0;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$initMirror(String label, int blockSize, int usage, int initialCapacity, CallbackInfo ci) {
		GpuDevice device = RenderSystem.tryGetDevice();
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled()
			&& device != null
			&& !device.getDeviceInfo().features().persistentMapping()
			&& device.createCommandEncoder() instanceof FrontendCommandEncoder fe
			&& fe.backend() instanceof GlCommandEncoder) {
			this.crppackoptimizer$mirrorActive = true;
			this.crppackoptimizer$cpuMirror = MemoryUtil.memAlloc(this.blockSize * this.capacity);
		}
	}

	@Inject(method = "resizeBuffers", at = @At("HEAD"))
	private void crppackoptimizer$flushBeforeResize(int newCapacity, CallbackInfo ci) {
		if (this.crppackoptimizer$mirrorActive) {
			this.crppackoptimizer$flushDirtyMirror();
		}
	}

	@Inject(method = "resizeBuffers", at = @At("TAIL"))
	private void crppackoptimizer$resizeMirror(int newCapacity, CallbackInfo ci) {
		if (!this.crppackoptimizer$mirrorActive) {
			return;
		}
		if (this.crppackoptimizer$cpuMirror != null) {
			MemoryUtil.memFree(this.crppackoptimizer$cpuMirror);
		}
		this.crppackoptimizer$cpuMirror = MemoryUtil.memAlloc(this.blockSize * this.capacity);
		this.crppackoptimizer$dirtyStart = -1;
		this.crppackoptimizer$dirtyEnd = 0;
	}

	@Inject(method = "endFrame", at = @At("HEAD"))
	private void crppackoptimizer$flushAtEndFrame(CallbackInfo ci) {
		if (this.crppackoptimizer$mirrorActive) {
			this.crppackoptimizer$flushDirtyMirror();
		}
	}

	@Inject(method = "writeData(Lnet/minecraft/client/renderer/DynamicGpuDataStorage$DynamicGpuData;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$writeSingleToMirror(T data, CallbackInfoReturnable<GpuBufferSlice> cir) {
		if (!this.crppackoptimizer$mirrorActive || this.crppackoptimizer$cpuMirror == null) {
			return;
		}
		if (this.lastData != null && this.nextBlock > 0 && this.lastData.equals(data)) {
			long prevOffset = (long) (this.nextBlock - 1) * this.blockSize;
			cir.setReturnValue(this.ringBuffer.currentBuffer().slice(prevOffset, this.blockSize));
			return;
		}
		if (this.nextBlock >= this.capacity) {
			this.resizeBuffers(this.capacity * 2);
		}
		int byteOffset = this.nextBlock * this.blockSize;
		ByteBuffer view = MemoryUtil.memSlice(this.crppackoptimizer$cpuMirror, byteOffset, this.blockSize);
		data.write(view);
		this.crppackoptimizer$markDirtyRange(byteOffset, byteOffset + this.blockSize);
		this.nextBlock++;
		this.lastData = data;
		cir.setReturnValue(this.ringBuffer.currentBuffer().slice(byteOffset, this.blockSize));
	}

	@Inject(method = "writeData([Lnet/minecraft/client/renderer/DynamicGpuDataStorage$DynamicGpuData;)[Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$writeArrayToMirror(T[] values, CallbackInfoReturnable<GpuBufferSlice[]> cir) {
		if (!this.crppackoptimizer$mirrorActive || this.crppackoptimizer$cpuMirror == null) {
			return;
		}
		if (values.length == 0) {
			cir.setReturnValue(new GpuBufferSlice[0]);
			return;
		}
		if (this.nextBlock + values.length > this.capacity) {
			int newCap = net.minecraft.util.Mth.smallestEncompassingPowerOfTwo(Math.max(this.capacity + 1, values.length));
			this.resizeBuffers(newCap);
		}
		int baseOffset = this.nextBlock * this.blockSize;
		int totalBytes = values.length * this.blockSize;
		GpuBuffer current = this.ringBuffer.currentBuffer();
		GpuBufferSlice[] slices = new GpuBufferSlice[values.length];
		ByteBuffer mirror = this.crppackoptimizer$cpuMirror;
		for (int i = 0; i < values.length; i++) {
			int off = baseOffset + i * this.blockSize;
			slices[i] = current.slice(off, this.blockSize);
			mirror.position(off);
			values[i].write(mirror);
		}
		mirror.clear();
		this.crppackoptimizer$markDirtyRange(baseOffset, baseOffset + totalBytes);
		this.nextBlock += values.length;
		this.lastData = values[values.length - 1];
		cir.setReturnValue(slices);
	}

	@Inject(method = "writeDataBatched", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$writeBatchedToMirror(List<T> values, CallbackInfoReturnable<GpuBufferSlice> cir) {
		if (!this.crppackoptimizer$mirrorActive || this.crppackoptimizer$cpuMirror == null) {
			return;
		}
		if (values.isEmpty()) {
			cir.setReturnValue(new GpuBufferSlice(null, 0L, 0L));
			return;
		}
		int count = values.size();
		if (this.nextBlock + count > this.capacity) {
			int newCap = net.minecraft.util.Mth.smallestEncompassingPowerOfTwo(Math.max(this.capacity + 1, count));
			this.resizeBuffers(newCap);
		}
		int baseOffset = this.nextBlock * this.blockSize;
		int totalBytes = count * this.blockSize;
		ByteBuffer mirror = this.crppackoptimizer$cpuMirror;
		for (int i = 0; i < count; i++) {
			mirror.position(baseOffset + i * this.blockSize);
			values.get(i).write(mirror);
		}
		mirror.clear();
		this.crppackoptimizer$markDirtyRange(baseOffset, baseOffset + totalBytes);
		this.nextBlock += count;
		this.lastData = values.get(count - 1);
		cir.setReturnValue(this.ringBuffer.currentBuffer().slice(baseOffset, totalBytes));
	}

	@Inject(method = "writeDataBatchedMultiple", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$writeBatchedMultipleToMirror(List<List<T>> batches, CallbackInfoReturnable<GpuBufferSlice[]> cir) {
		if (!this.crppackoptimizer$mirrorActive || this.crppackoptimizer$cpuMirror == null) {
			return;
		}
		if (batches.isEmpty()) {
			cir.setReturnValue(new GpuBufferSlice[0]);
			return;
		}
		int totalCount = 0;
		for (int i = 0; i < batches.size(); i++) {
			totalCount += batches.get(i).size();
		}
		if (this.nextBlock + totalCount > this.capacity) {
			int newCap = net.minecraft.util.Mth.smallestEncompassingPowerOfTwo(Math.max(this.capacity + 1, totalCount));
			this.resizeBuffers(newCap);
		}
		int baseOffset = this.nextBlock * this.blockSize;
		int cursor = baseOffset;
		GpuBuffer current = this.ringBuffer.currentBuffer();
		GpuBufferSlice[] result = new GpuBufferSlice[batches.size()];
		ByteBuffer mirror = this.crppackoptimizer$cpuMirror;
		T last = this.lastData;
		for (int i = 0; i < batches.size(); i++) {
			List<T> batch = batches.get(i);
			int batchBytes = batch.size() * this.blockSize;
			result[i] = current.slice(cursor, batchBytes);
			for (int j = 0; j < batch.size(); j++) {
				T item = batch.get(j);
				mirror.position(cursor + j * this.blockSize);
				item.write(mirror);
				last = item;
			}
			cursor += batchBytes;
		}
		mirror.clear();
		if (totalCount > 0) {
			this.crppackoptimizer$markDirtyRange(baseOffset, cursor);
		}
		this.nextBlock += totalCount;
		this.lastData = last;
		cir.setReturnValue(result);
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void crppackoptimizer$freeMirror(CallbackInfo ci) {
		if (this.crppackoptimizer$cpuMirror != null) {
			MemoryUtil.memFree(this.crppackoptimizer$cpuMirror);
			this.crppackoptimizer$cpuMirror = null;
		}
		this.crppackoptimizer$dirtyStart = -1;
		this.crppackoptimizer$dirtyEnd = 0;
		this.crppackoptimizer$registeredDirty = false;
		this.crppackoptimizer$mirrorActive = false;
	}

	@Unique
	private void crppackoptimizer$markDirtyRange(int start, int end) {
		boolean wasClean = this.crppackoptimizer$dirtyStart < 0;
		if (wasClean || start < this.crppackoptimizer$dirtyStart) {
			this.crppackoptimizer$dirtyStart = start;
		}
		if (end > this.crppackoptimizer$dirtyEnd) {
			this.crppackoptimizer$dirtyEnd = end;
		}
		if (!this.crppackoptimizer$registeredDirty) {
			this.crppackoptimizer$registeredDirty = true;
			DynamicMirrorRegistry.markDirty(this);
		}
	}

	@Override
	public void crppackoptimizer$flushDirtyMirror() {
		int start = this.crppackoptimizer$dirtyStart;
		int end = this.crppackoptimizer$dirtyEnd;
		this.crppackoptimizer$dirtyStart = -1;
		this.crppackoptimizer$dirtyEnd = 0;
		this.crppackoptimizer$registeredDirty = false;
		if (start < 0 || end <= start || this.crppackoptimizer$cpuMirror == null || this.ringBuffer == null) {
			return;
		}
		GpuBuffer current = this.ringBuffer.currentBuffer();
		if (current == null || current.isClosed()) {
			return;
		}
		ByteBuffer slice = MemoryUtil.memSlice(this.crppackoptimizer$cpuMirror, start, end - start);
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		if (encoder instanceof FrontendCommandEncoder fe
			&& fe.backend() instanceof GlCommandEncoder glEncoder
			&& current instanceof GlBuffer) {
			glEncoder.writeToBuffer(current.slice(start, end - start), slice);
		}
	}
}

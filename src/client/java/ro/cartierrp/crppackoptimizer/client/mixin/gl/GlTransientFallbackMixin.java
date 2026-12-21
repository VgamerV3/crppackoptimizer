package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTransientMemory;
import net.minecraft.util.Mth;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;
import ro.cartierrp.crppackoptimizer.client.gl.GlTransientFastUpload;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Mixin 2 for GlTransientMemory$Fallback:
 * - Fixes the 512 KB/frame CPU transient block leak by calling super.rotate() at TAIL
 *   (zero conflict with Sodium's GlFallbackAllocatorMixin).
 * - Allocates GL transient blocks with GL_STREAM_DRAW usage and lazy host memory.
 * - Drops GL_MAP_INVALIDATE_RANGE_BIT (38 -> 34) and binds GL_COPY_WRITE_BUFFER (36663).
 * - Provides a zero-List.of single-buffer upload fast path for pushConstants.
 */
@Mixin(GlTransientMemory.Fallback.class)
public abstract class GlTransientFallbackMixin extends GlTransientMemory implements GlTransientFastUpload {
	@Unique
	private final IdentityHashMap<GlTransientMemory.Fallback.GlAllocation, Long> crppackoptimizer$lazyHostPtrs =
		new IdentityHashMap<>();

	protected GlTransientFallbackMixin(GlDevice device, GlCommandEncoder encoder) {
		super(device, encoder);
	}

	@Inject(method = "rotate", at = @At("TAIL"))
	private void crppackoptimizer$rotateSuperCpuBlocks(CallbackInfo ci) {
		super.rotate();
	}

	@ModifyArg(
		method = "allocateGlBlock",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/BufferStorage;createBuffer(Lcom/mojang/renderpearl/backend/opengl/GlHeuristics;Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;IJ)Lcom/mojang/renderpearl/backend/opengl/GlBuffer;"
		),
		index = 2,
		require = 0
	)
	private int crppackoptimizer$useStreamDrawUsage(int originalUsage) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()) {
			return originalUsage;
		}
		return originalUsage | GpuBuffer.USAGE_MAP_WRITE | GpuBuffer.USAGE_HINT_CLIENT_STORAGE;
	}

	@WrapOperation(
		method = "allocateGlBlock",
		at = @At(value = "INVOKE", target = "Lorg/lwjgl/system/MemoryUtil;nmemAlloc(J)J"),
		require = 0
	)
	private long crppackoptimizer$deferHostAlloc(long size, Operation<Long> original) {
		return FeatureFlags.renderPearlGl4OptimizationsEnabled() ? 0L : original.call(size);
	}

	@WrapOperation(
		method = "freeGlBlock",
		at = @At(value = "INVOKE", target = "Lorg/lwjgl/system/MemoryUtil;nmemFree(J)V"),
		require = 0
	)
	private void crppackoptimizer$freeLazyHostBlock(
		long ptr,
		Operation<Void> original,
		@Local(argsOnly = true) GlTransientMemory.Fallback.GlAllocation allocation
	) {
		Long lazy = this.crppackoptimizer$lazyHostPtrs.remove(allocation);
		long toFree = lazy != null ? lazy : ptr;
		if (toFree != 0L) {
			original.call(toFree);
		}
	}

	@WrapOperation(
		method = "allocateStaging",
		at = @At(
			value = "FIELD",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlTransientMemory$Fallback$GlAllocation;hostBuffer:J"
		),
		require = 0
	)
	private long crppackoptimizer$getOrAllocHostBuffer(
		GlTransientMemory.Fallback.GlAllocation allocation,
		Operation<Long> original
	) {
		return this.crppackoptimizer$resolveHostPtr(allocation, original.call(allocation));
	}

	@WrapOperation(
		method = "lambda$allocateStaging$0",
		at = @At(
			value = "FIELD",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlTransientMemory$Fallback$GlAllocation;hostBuffer:J"
		),
		require = 0
	)
	private long crppackoptimizer$getOrAllocHostBufferOnFlush(
		GlTransientMemory.Fallback.GlAllocation allocation,
		Operation<Long> original
	) {
		return this.crppackoptimizer$resolveHostPtr(allocation, original.call(allocation));
	}

	@WrapOperation(
		method = {"uploadGpu", "multiUploadGpu"},
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlUtil;selectBufferBindTarget(I)I"
		),
		require = 0
	)
	private int crppackoptimizer$bindCopyWriteBuffer(int usage, Operation<Integer> original) {
		return FeatureFlags.renderPearlGl4OptimizationsEnabled()
			? GlStateShadow.GL_COPY_WRITE_BUFFER
			: original.call(usage);
	}

	@ModifyConstant(method = {"uploadGpu", "multiUploadGpu"}, constant = @Constant(intValue = 38), require = 0)
	private int crppackoptimizer$dropInvalidateRangeBit(int originalFlags) {
		return FeatureFlags.renderPearlGl4OptimizationsEnabled() ? 34 : originalFlags;
	}

	@Unique
	private long crppackoptimizer$resolveHostPtr(GlTransientMemory.Fallback.GlAllocation allocation, long existingFieldPtr) {
		if (existingFieldPtr != 0L) {
			return existingFieldPtr;
		}
		Long existing = this.crppackoptimizer$lazyHostPtrs.get(allocation);
		if (existing != null) {
			return existing;
		}
		long allocated = MemoryUtil.nmemAlloc(allocation.glBuffer.size());
		this.crppackoptimizer$lazyHostPtrs.put(allocation, allocated);
		return allocated;
	}

	@Override
	public GpuBufferSlice crppackoptimizer$uploadSingleGpu(ByteBuffer data, long alignment, int usage) {
		if (data == null || !data.isDirect() || !data.hasRemaining()) {
			return this.uploadGpu(data == null ? List.of() : List.of(data), alignment, usage);
		}
		long len = Mth.roundToward(data.remaining(), alignment);
		GpuBufferSlice slice = this.allocateGpu(len, alignment, usage);
		int target = GlStateShadow.GL_COPY_WRITE_BUFFER;
		GlStateManager._glBindBuffer(target, ((GlBuffer) slice.buffer()).handle());
		long mapped = GL33C.nglMapBufferRange(target, slice.offset(), len, 34);
		if (mapped != 0L) {
			MemoryUtil.memCopy(MemoryUtil.memAddress(data), mapped, data.remaining());
			GL33C.glUnmapBuffer(target);
			return slice;
		}
		return this.uploadGpu(List.of(data), alignment, usage);
	}
}

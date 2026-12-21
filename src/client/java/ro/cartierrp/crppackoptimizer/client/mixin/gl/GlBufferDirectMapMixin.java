package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.backend.opengl.DirectStateAccess;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;

/**
 * Skips clearGlErrors() during buffer mapping unless debugging is enabled, and
 * maps the exact requested [offset, length) range instead of (0, size) on
 * non-persistent-mapping GL 4.0 GPUs.
 */
@Mixin(GlBuffer.Direct.class)
public abstract class GlBufferDirectMapMixin extends GlBuffer {
	@Unique private long crppackoptimizer$mappedBaseOffset = 0L;

	protected GlBufferDirectMapMixin(int handle, long size, int usage, boolean canPersistentMap) {
		super(handle, size, usage, canPersistentMap);
	}

	@WrapOperation(
		method = "map",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;clearGlErrors()V"
		)
	)
	private void crppackoptimizer$skipClearErrorsUnlessDebug(Operation<Void> original) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()) {
			original.call();
			return;
		}
		GpuDevice device = RenderSystem.tryGetDevice();
		if (device != null && device.isDebuggingEnabled()) {
			original.call();
		}
	}

	@WrapOperation(
		method = "map",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;mapBufferRange(IJJII)Ljava/nio/ByteBuffer;"
		)
	)
	private ByteBuffer crppackoptimizer$mapExactSubRange(
		DirectStateAccess dsa,
		int handle,
		long fullOffset,
		long fullLength,
		int flags,
		int usage,
		Operation<ByteBuffer> original,
		long requestedOffset,
		long requestedLength,
		boolean read,
		boolean write
	) {
		if (FeatureFlags.renderPearlGl4OptimizationsEnabled() && !this.canPersistentMap && requestedLength > 0L) {
			this.crppackoptimizer$mappedBaseOffset = requestedOffset;
			return original.call(dsa, handle, requestedOffset, requestedLength, flags, usage);
		}
		this.crppackoptimizer$mappedBaseOffset = 0L;
		return original.call(dsa, handle, fullOffset, fullLength, flags, usage);
	}

	@WrapOperation(
		method = "map",
		at = @At(
			value = "INVOKE",
			target = "Lorg/lwjgl/system/MemoryUtil;memSlice(Ljava/nio/ByteBuffer;II)Ljava/nio/ByteBuffer;"
		)
	)
	private ByteBuffer crppackoptimizer$adjustSliceForSubRange(
		ByteBuffer buffer,
		int byteOffset,
		int capacity,
		Operation<ByteBuffer> original
	) {
		long base = this.crppackoptimizer$mappedBaseOffset;
		if (base > 0L && !this.canPersistentMap) {
			int relative = (int) (byteOffset - base);
			if (relative >= 0 && relative + capacity <= buffer.capacity()) {
				return original.call(buffer, relative, capacity);
			}
		}
		return original.call(buffer, byteOffset, capacity);
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlProgram;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.VertexArray;
import org.lwjgl.opengl.GL33C;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.Arrays;

/**
 * Mixin 4a for VertexArray$Emulated:
 * - Builds a compact active-attrib list at init time.
 * - Sets VAO-static glVertexAttribDivisor once in constructor instead of every bind().
 * - Caches per-slot (handle, offset, bufferGeneration) bindings to skip redundant pointer calls.
 */
@Mixin(VertexArray.Emulated.class)
public abstract class VertexArrayEmulatedMixin {
	@Shadow @Final private int[] bufferStride;
	@Shadow @Final private int[] bufferDivisor;
	@Shadow @Final private int[] bufferIndex;
	@Shadow @Final private int[] channelCount;
	@Shadow @Final private int[] glType;
	@Shadow @Final private boolean[] isInteger;
	@Shadow @Final private boolean[] isNormalized;
	@Shadow @Final private int[] elementOffset;

	@Unique private int[] crppackoptimizer$activeAttribs;
	@Unique private int[] crppackoptimizer$activeSlots;
	@Unique private final int[] crppackoptimizer$boundHandle = new int[16];
	@Unique private final long[] crppackoptimizer$boundOffset = new long[16];
	@Unique private final int[] crppackoptimizer$boundGen = new int[16];

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$initActiveAttribsAndDivisors(
		GlProgram program,
		BackendRenderPipeline.CreateInfo createInfo,
		CallbackInfo ci
	) {
		Arrays.fill(this.crppackoptimizer$boundHandle, -1);
		Arrays.fill(this.crppackoptimizer$boundOffset, -1L);
		Arrays.fill(this.crppackoptimizer$boundGen, -1);

		int attribCount = 0;
		boolean[] slotUsed = new boolean[16];
		int slotCount = 0;
		for (int i = 0; i < 16; i++) {
			int slot = this.bufferIndex[i];
			if (slot != -1) {
				attribCount++;
				if (!slotUsed[slot]) {
					slotUsed[slot] = true;
					slotCount++;
				}
			}
		}
		int[] attribs = new int[attribCount];
		int aIdx = 0;
		for (int i = 0; i < 16; i++) {
			if (this.bufferIndex[i] != -1) {
				attribs[aIdx++] = i;
			}
		}
		int[] slots = new int[slotCount];
		int sIdx = 0;
		for (int i = 0; i < 16; i++) {
			if (slotUsed[i]) {
				slots[sIdx++] = i;
			}
		}
		this.crppackoptimizer$activeAttribs = attribs;
		this.crppackoptimizer$activeSlots = slots;

		// Set VAO-static vertex attribute divisors once.
		if (attribCount > 0) {
			GlStateManager._glBindVertexArray(((VertexArray) (Object) this).vertexArrayId);
			for (int i = 0; i < attribCount; i++) {
				int loc = attribs[i];
				GL33C.glVertexAttribDivisor(loc, this.bufferDivisor[this.bufferIndex[loc]]);
			}
			GlStateManager._glBindVertexArray(0);
		}
	}

	@WrapMethod(method = "bind")
	private void crppackoptimizer$bindCachedAttribs(GpuBufferSlice[] vertexBuffers, Operation<Void> original) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled() || this.crppackoptimizer$activeAttribs == null) {
			original.call((Object) vertexBuffers);
			return;
		}
		GlStateManager._glBindVertexArray(((VertexArray) (Object) this).vertexArrayId);
		int gen = GlStateShadow.bufferGeneration();
		int[] slots = this.crppackoptimizer$activeSlots;
		boolean anySlotChanged = false;
		for (int i = 0; i < slots.length; i++) {
			int slot = slots[i];
			GpuBufferSlice slice = vertexBuffers[slot];
			if (slice == null) {
				throw new IllegalStateException("Vertex buffer slot " + slot + " is not bound");
			}
			int handle = ((GlBuffer) slice.buffer()).handle();
			long offset = slice.offset();
			if (this.crppackoptimizer$boundHandle[slot] != handle
				|| this.crppackoptimizer$boundOffset[slot] != offset
				|| this.crppackoptimizer$boundGen[slot] != gen) {
				anySlotChanged = true;
			}
		}
		if (!anySlotChanged) {
			return;
		}

		int[] attribs = this.crppackoptimizer$activeAttribs;
		int lastBoundHandle = -1;
		for (int i = 0; i < attribs.length; i++) {
			int loc = attribs[i];
			int slot = this.bufferIndex[loc];
			GpuBufferSlice slice = vertexBuffers[slot];
			int handle = ((GlBuffer) slice.buffer()).handle();
			long offset = slice.offset();
			if (this.crppackoptimizer$boundHandle[slot] == handle
				&& this.crppackoptimizer$boundOffset[slot] == offset
				&& this.crppackoptimizer$boundGen[slot] == gen) {
				continue;
			}
			if (lastBoundHandle != handle) {
				GlStateManager._glBindBuffer(GlStateShadow.GL_ARRAY_BUFFER, handle);
				lastBoundHandle = handle;
			}
			long pointer = offset + this.elementOffset[loc];
			if (this.isInteger[loc]) {
				GL33C.glVertexAttribIPointer(loc, this.channelCount[loc], this.glType[loc], this.bufferStride[slot], pointer);
			} else {
				GL33C.glVertexAttribPointer(loc, this.channelCount[loc], this.glType[loc], this.isNormalized[loc], this.bufferStride[slot], pointer);
			}
		}
		for (int i = 0; i < slots.length; i++) {
			int slot = slots[i];
			GpuBufferSlice slice = vertexBuffers[slot];
			this.crppackoptimizer$boundHandle[slot] = ((GlBuffer) slice.buffer()).handle();
			this.crppackoptimizer$boundOffset[slot] = slice.offset();
			this.crppackoptimizer$boundGen[slot] = gen;
		}
	}
}

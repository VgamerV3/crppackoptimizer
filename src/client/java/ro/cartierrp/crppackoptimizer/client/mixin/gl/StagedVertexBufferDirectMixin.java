package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.device.GpuDevice;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Mixin 5a for StagedVertexBuffer:
 * Bypasses the staging buffer + glCopyBufferSubData double-copy on GL 4.0 GPUs
 * without persistent mapping by directly mapping vertex/index buffers.
 * Never modifies decodeSortingPoints (zero conflict with Sodium).
 */
@Mixin(StagedVertexBuffer.class)
public abstract class StagedVertexBufferDirectMixin {
	@Shadow
	private static CompactVectorArray decodeSortingPoints(StagedVertexBuffer.Draw draw) {
		throw new AssertionError();
	}

	@ModifyArg(
		method = "<init>",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/StagedVertexBuffer$GpuBufferPool;<init>(Ljava/util/function/Supplier;I)V"
		),
		index = 1
	)
	private int crppackoptimizer$allowDirectMapOnNonPersistentGl(int usage) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()) {
			return usage;
		}
		GpuDevice device = RenderSystem.tryGetDevice();
		if (device != null && !device.getDeviceInfo().features().persistentMapping()) {
			if ((usage & (GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_INDEX)) != 0) {
				return usage | GpuBuffer.USAGE_MAP_WRITE;
			}
		}
		return usage;
	}

	@Inject(method = "uploadDrawsToBuffers", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$directMapUpload(
		GpuDevice device,
		List<StagedVertexBuffer.Draw> draws,
		GpuBuffer vertexBuffer,
		GpuBuffer indexBuffer,
		int vertexBytes,
		int indexBytes,
		CallbackInfo ci
	) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled()
			|| device == null
			|| device.getDeviceInfo().features().persistentMapping()) {
			return;
		}
		if ((vertexBuffer.usage() & GpuBuffer.USAGE_MAP_WRITE) == 0) {
			return;
		}
		if (indexBuffer != null && (indexBuffer.usage() & GpuBuffer.USAGE_MAP_WRITE) == 0) {
			return;
		}

		try (GpuBufferSlice.MappedView vView = vertexBuffer.slice(0L, vertexBytes).map(false, true)) {
			ByteBuffer vData = vView.data();
			for (int i = 0; i < draws.size(); i++) {
				StagedVertexBuffer.Draw draw = draws.get(i);
				if (draw.isEmpty()) {
					continue;
				}
				vData.position(draw.vertexOffset);
				List<ByteBufferBuilder.Result> slices = draw.vertexBufferSlices;
				for (int j = 0; j < slices.size(); j++) {
					vData.put(slices.get(j).byteBuffer());
				}
			}
		}

		if (indexBuffer != null && indexBytes > 0) {
			try (GpuBufferSlice.MappedView iView = indexBuffer.slice(0L, indexBytes).map(false, true)) {
				ByteBuffer iData = iView.data();
				for (int i = 0; i < draws.size(); i++) {
					StagedVertexBuffer.Draw draw = draws.get(i);
					if (draw.isEmpty()) {
						continue;
					}
					if (draw.quadSorting != null) {
						MeshData.SortState sortState = new MeshData.SortState(decodeSortingPoints(draw), draw.indexType());
						iData.position(draw.indexOffset);
						sortState.writeSortedIndexBuffer(iData, draw.quadSorting);
					}
					draw.freeVertexData();
				}
			}
		} else {
			for (int i = 0; i < draws.size(); i++) {
				StagedVertexBuffer.Draw draw = draws.get(i);
				if (!draw.isEmpty()) {
					draw.freeVertexData();
				}
			}
		}
		ci.cancel();
	}
}

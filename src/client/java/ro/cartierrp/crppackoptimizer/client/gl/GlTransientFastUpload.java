package ro.cartierrp.crppackoptimizer.client.gl;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;

import java.nio.ByteBuffer;

/**
 * Duck interface on GlTransientMemory$Fallback providing a zero-List.of
 * single-buffer upload fast path for GlRenderPass.pushConstants.
 */
public interface GlTransientFastUpload {
	GpuBufferSlice crppackoptimizer$uploadSingleGpu(ByteBuffer data, long alignment, int usage);
}

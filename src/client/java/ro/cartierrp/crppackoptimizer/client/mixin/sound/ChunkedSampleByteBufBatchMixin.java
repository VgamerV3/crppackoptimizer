package ro.cartierrp.crppackoptimizer.client.mixin.sound;

import net.minecraft.client.sounds.ChunkedSampleByteBuf;
import org.lwjgl.BufferUtils;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import ro.cartierrp.crppackoptimizer.client.sound.ChunkedSampleBatchAccess;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Implements batched PCM short writes directly into ChunkedSampleByteBuf.
 */
@Mixin(ChunkedSampleByteBuf.class)
public abstract class ChunkedSampleByteBufBatchMixin implements ChunkedSampleBatchAccess {
	@Shadow @Final private List<ByteBuffer> buffers;
	@Shadow @Final private int bufferSize;
	@Shadow private ByteBuffer currentBuffer;
	@Shadow private int byteCount;

	@Override
	public void crppackoptimizer$acceptMonoBatch(float[] samples, int offset, int count) {
		int idx = offset;
		int end = offset + count;
		while (idx < end) {
			ByteBuffer buf = this.currentBuffer;
			int availShorts = buf.remaining() >> 1;
			if (availShorts == 0) {
				buf.flip();
				this.buffers.add(buf);
				buf = BufferUtils.createByteBuffer(this.bufferSize);
				this.currentBuffer = buf;
				availShorts = this.bufferSize >> 1;
			}
			int run = Math.min(availShorts, end - idx);
			for (int i = 0; i < run; i++) {
				buf.putShort(crppackoptimizer$floatToPcm16(samples[idx + i]));
			}
			idx += run;
			this.byteCount += run << 1;
		}
	}

	@Override
	public void crppackoptimizer$acceptStereoBatch(float[] left, int leftOffset, float[] right, int rightOffset, int count) {
		int idx = 0;
		while (idx < count) {
			ByteBuffer buf = this.currentBuffer;
			int availFrames = buf.remaining() >> 2;
			if (availFrames == 0) {
				if (buf.remaining() >= 2) {
					buf.putShort(crppackoptimizer$floatToPcm16(left[leftOffset + idx]));
					this.byteCount += 2;
					buf.flip();
					this.buffers.add(buf);
					buf = BufferUtils.createByteBuffer(this.bufferSize);
					this.currentBuffer = buf;
					buf.putShort(crppackoptimizer$floatToPcm16(right[rightOffset + idx]));
					this.byteCount += 2;
					idx++;
					continue;
				}
				buf.flip();
				this.buffers.add(buf);
				buf = BufferUtils.createByteBuffer(this.bufferSize);
				this.currentBuffer = buf;
				availFrames = this.bufferSize >> 2;
			}
			int run = Math.min(availFrames, count - idx);
			for (int i = 0; i < run; i++) {
				buf.putShort(crppackoptimizer$floatToPcm16(left[leftOffset + idx + i]));
				buf.putShort(crppackoptimizer$floatToPcm16(right[rightOffset + idx + i]));
			}
			idx += run;
			this.byteCount += run << 2;
		}
	}

	@Unique
	private static short crppackoptimizer$floatToPcm16(float sample) {
		int v = (int) (sample * 32767.5f - 0.5f);
		if (v < -32768) return -32768;
		if (v > 32767) return 32767;
		return (short) v;
	}
}

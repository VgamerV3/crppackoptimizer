package ro.cartierrp.crppackoptimizer.client.sound;

/**
 * Duck interface on ChunkedSampleByteBuf enabling batched PCM sample writes
 * from JOrbisAudioStream without per-sample FloatConsumer virtual dispatch.
 */
public interface ChunkedSampleBatchAccess {
	void crppackoptimizer$acceptMonoBatch(float[] samples, int offset, int count);
	void crppackoptimizer$acceptStereoBatch(float[] left, int leftOffset, float[] right, int rightOffset, int count);
}

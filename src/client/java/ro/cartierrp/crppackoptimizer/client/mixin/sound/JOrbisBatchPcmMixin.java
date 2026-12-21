package ro.cartierrp.crppackoptimizer.client.mixin.sound;

import it.unimi.dsi.fastutil.floats.FloatConsumer;
import net.minecraft.client.sounds.JOrbisAudioStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.sound.ChunkedSampleBatchAccess;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Routes JOrbisAudioStream mono/stereo PCM decoding through batched writes
 * when targeting ChunkedSampleByteBuf.
 */
@Mixin(JOrbisAudioStream.class)
public abstract class JOrbisBatchPcmMixin {
	@Inject(method = "copyMono", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$batchCopyMono(
		float[] samples,
		int offset,
		long count,
		FloatConsumer consumer,
		CallbackInfo ci
	) {
		if (FeatureFlags.clientTickOptimizationsEnabled()
			&& consumer instanceof ChunkedSampleBatchAccess batch
			&& count > 0L
			&& count <= Integer.MAX_VALUE) {
			batch.crppackoptimizer$acceptMonoBatch(samples, offset, (int) count);
			ci.cancel();
		}
	}

	@Inject(method = "copyStereo", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$batchCopyStereo(
		float[] left,
		int leftOffset,
		float[] right,
		int rightOffset,
		long count,
		FloatConsumer consumer,
		CallbackInfo ci
	) {
		if (FeatureFlags.clientTickOptimizationsEnabled()
			&& consumer instanceof ChunkedSampleBatchAccess batch
			&& count > 0L
			&& count <= Integer.MAX_VALUE) {
			batch.crppackoptimizer$acceptStereoBatch(left, leftOffset, right, rightOffset, (int) count);
			ci.cancel();
		}
	}
}

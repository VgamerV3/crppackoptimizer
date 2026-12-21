package ro.cartierrp.crppackoptimizer.client.mixin.sound;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.audio.SoundBuffer;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.memory.ByteBudgetLru;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Bounds {@link SoundBufferLibrary}'s in-memory decoded PCM/OpenAL buffer cache
 * to a 24 MiB LRU budget, draining completed sizes and discarding evicted OpenAL
 * buffers strictly on the SoundBufferLibrary owner thread so the non-thread-safe
 * {@code cache} HashMap and OpenAL context are never touched from IO worker threads.
 */
@Mixin(SoundBufferLibrary.class)
public abstract class SoundBufferLibraryMixin {
	@Unique
	private static final long CRPPACKOPTIMIZER$SOUND_LRU_BYTES = 24L * 1024L * 1024L;

	@Shadow @Final private Map<Identifier, CompletableFuture<SoundBuffer>> cache;

	@Unique
	private final ByteBudgetLru<Identifier> crppackoptimizer$lru = new ByteBudgetLru<>(CRPPACKOPTIMIZER$SOUND_LRU_BYTES);

	@Unique
	private final ConcurrentLinkedQueue<PendingBufferMetric> crppackoptimizer$pendingMetrics = new ConcurrentLinkedQueue<>();

	@WrapMethod(method = "getCompleteBuffer")
	private CompletableFuture<SoundBuffer> crppackoptimizer$getBoundedBuffer(
		Identifier location,
		Operation<CompletableFuture<SoundBuffer>> original
	) {
		this.crppackoptimizer$drainPendingMetrics();
		boolean alreadyCached = this.cache.containsKey(location);
		CompletableFuture<SoundBuffer> future = original.call(location);
		if (alreadyCached) {
			this.crppackoptimizer$lru.touch(location);
			return future;
		}
		if (future != null) {
			future.whenComplete((buffer, error) -> {
				long bytes = (error != null || buffer == null) ? -1L : Math.max(4096L, buffer.size());
				this.crppackoptimizer$pendingMetrics.add(new PendingBufferMetric(location, bytes));
			});
		}
		return future;
	}

	@Inject(method = "clear", at = @At("TAIL"))
	private void crppackoptimizer$clearLru(CallbackInfo ci) {
		this.crppackoptimizer$pendingMetrics.clear();
		this.crppackoptimizer$lru.clear();
	}

	@Unique
	private void crppackoptimizer$drainPendingMetrics() {
		PendingBufferMetric metric;
		while ((metric = this.crppackoptimizer$pendingMetrics.poll()) != null) {
			if (metric.bytes() < 0L) {
				this.crppackoptimizer$lru.remove(metric.location());
				continue;
			}
			List<ByteBudgetLru.Eviction<Identifier>> evicted =
				this.crppackoptimizer$lru.putAndEvict(metric.location(), metric.bytes());
			for (ByteBudgetLru.Eviction<Identifier> entry : evicted) {
				CompletableFuture<SoundBuffer> oldFuture = this.cache.remove(entry.key());
				if (oldFuture != null && oldFuture.isDone() && !oldFuture.isCompletedExceptionally()) {
					SoundBuffer oldBuf = oldFuture.getNow(null);
					if (oldBuf != null) {
						oldBuf.discardAlBuffer();
					}
				}
			}
		}
	}

	@Unique
	private record PendingBufferMetric(Identifier location, long bytes) {}
}

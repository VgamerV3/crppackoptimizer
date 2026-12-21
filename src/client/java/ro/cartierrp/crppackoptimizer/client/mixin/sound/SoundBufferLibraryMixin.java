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

/**
 * Bounds {@link SoundBufferLibrary}'s in-memory decoded PCM/OpenAL buffer cache
 * to a 24 MiB LRU budget, discarding the eldest buffers when the budget is exceeded.
 */
@Mixin(SoundBufferLibrary.class)
public abstract class SoundBufferLibraryMixin {
	@Unique
	private static final long CRPPACKOPTIMIZER$SOUND_LRU_BYTES = 24L * 1024L * 1024L;

	@Shadow @Final private Map<Identifier, CompletableFuture<SoundBuffer>> cache;

	@Unique
	private final ByteBudgetLru<Identifier> crppackoptimizer$lru = new ByteBudgetLru<>(CRPPACKOPTIMIZER$SOUND_LRU_BYTES);

	@WrapMethod(method = "getCompleteBuffer")
	private CompletableFuture<SoundBuffer> crppackoptimizer$getBoundedBuffer(
		Identifier location,
		Operation<CompletableFuture<SoundBuffer>> original
	) {
		boolean alreadyCached = this.cache.containsKey(location);
		CompletableFuture<SoundBuffer> future = original.call(location);
		if (alreadyCached) {
			this.crppackoptimizer$lru.touch(location);
			return future;
		}
		if (future != null) {
			future.whenComplete((buffer, error) -> {
				if (error != null || buffer == null) {
					this.crppackoptimizer$lru.remove(location);
					return;
				}
				long sizeBytes = Math.max(4096L, buffer.size());
				List<ByteBudgetLru.Eviction<Identifier>> evicted = this.crppackoptimizer$lru.putAndEvict(location, sizeBytes);
				for (ByteBudgetLru.Eviction<Identifier> entry : evicted) {
					CompletableFuture<SoundBuffer> oldFuture = this.cache.remove(entry.key());
					if (oldFuture != null && oldFuture.isDone() && !oldFuture.isCompletedExceptionally()) {
						SoundBuffer oldBuf = oldFuture.getNow(null);
						if (oldBuf != null) {
							oldBuf.discardAlBuffer();
						}
					}
				}
			});
		}
		return future;
	}

	@Inject(method = "clear", at = @At("TAIL"))
	private void crppackoptimizer$clearLru(CallbackInfo ci) {
		this.crppackoptimizer$lru.clear();
	}
}

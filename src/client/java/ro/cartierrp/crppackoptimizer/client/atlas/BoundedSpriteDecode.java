package ro.cartierrp.crppackoptimizer.client.atlas;

import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.concurrent.OrderedAsync;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.config.ReloadFeatureSnapshot;
import ro.cartierrp.crppackoptimizer.loader.ReloadExecutionContext;
import net.minecraft.client.renderer.texture.SpriteContents;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/** Bounded, ordered sprite decoding for the 26.x SpriteLoader adapter. */
public final class BoundedSpriteDecode {
	private BoundedSpriteDecode() {
	}

	public static Plan capturePlan() {
		ReloadExecutionContext context = ReloadExecutionContext.current();
		if (context != null) {
			ReloadFeatureSnapshot features = context.features();
			return new Plan(
				features.atlasDecodeBatchingEnabled(),
				features.atlasPhaseTimingsEnabled(),
				features.atlasCapEnabled(),
				features.atlasCapPx(),
				features.atlasRetryEnabled(),
				features.atlasRetryMaxAttempts(),
				features.workerBudget(),
				features.atlasDecodeBatchSize(),
				features.atlasExclusionIds()
			);
		}

		return new Plan(
			FeatureFlags.atlasDecodeBatchingEnabled(),
			FeatureFlags.atlasPhaseTimingsEnabled(),
			FeatureFlags.atlasCapEnabled(),
			FeatureFlags.atlasCapPx(),
			FeatureFlags.atlasRetryEnabled(),
			FeatureFlags.atlasRetryMaxAttempts(),
			ReloadFeatureSnapshot.boundedWorkerBudget(0, Runtime.getRuntime().availableProcessors()),
			FeatureFlags.atlasDecodeBatchSize(),
			Set.copyOf(FeatureFlags.atlasExclusionIds())
		);
	}

	public static <I> CompletableFuture<List<SpriteContents>> decode(
		List<? extends I> inputs,
		Executor executor,
		Plan plan,
		Function<? super I, ? extends SpriteContents> decoder
	) {
		return decode(inputs, executor, plan, decoder, SpriteContents::close);
	}

	private static final long LOW_HEAP_BYTES = 3L * 1024 * 1024 * 1024;
	private static final long MID_HEAP_BYTES = 6L * 1024 * 1024 * 1024;

	static <I, O> CompletableFuture<List<O>> decode(
		List<? extends I> inputs,
		Executor executor,
		Plan plan,
		Function<? super I, ? extends O> decoder,
		Consumer<? super O> disposer
	) {
		// Claim one sprite per step and cap concurrent decodes by heap budget so large packs
		// do not spike off-heap NativeImage and stb_image buffers on 4-8 GB laptops.
		int budget = effectiveDecodeBudget(plan.workerBudget(), Runtime.getRuntime().maxMemory());
		CompletableFuture<List<O>> mapped = OrderedAsync.map(
			inputs,
			executor,
			budget,
			1,
			decoder,
			disposer
		);
		return filterAndPropagateCancellation(mapped, disposer);
	}

	/**
	 * OrderedAsync spawns up to {@code budget * 2} worker tasks. Cap high CPU worker counts
	 * based on available JVM heap to keep simultaneous off-heap PNG decode buffers bounded.
	 */
	static int effectiveDecodeBudget(int workerBudget, long maxHeapBytes) {
		int clamped = Math.max(1, workerBudget);
		if (clamped <= 2) return clamped;
		int heapCap;
		if (maxHeapBytes > 0 && maxHeapBytes <= LOW_HEAP_BYTES) {
			heapCap = 2;
		} else if (maxHeapBytes > 0 && maxHeapBytes <= MID_HEAP_BYTES) {
			heapCap = 3;
		} else {
			heapCap = 4;
		}
		return Math.min(clamped, heapCap);
	}

	private static <O> CompletableFuture<List<O>> filterAndPropagateCancellation(
		CompletableFuture<List<O>> mapped,
		Consumer<? super O> disposer
	) {
		CompletableFuture<List<O>> filtered = new CompletableFuture<>();
		mapped.whenComplete((decoded, error) -> {
			if (error != null) {
				filtered.completeExceptionally(error);
				return;
			}

			List<O> nonNull;
			try {
				nonNull = decoded.stream().filter(Objects::nonNull).toList();
			} catch (Throwable throwable) {
				closeAll(decoded, disposer);
				filtered.completeExceptionally(throwable);
				return;
			}

			if (!filtered.complete(nonNull)) {
				closeAll(decoded, disposer);
			}
		});
		filtered.whenComplete((ignored, error) -> {
			if (filtered.isCancelled()) {
				mapped.cancel(false);
			}
		});
		return filtered;
	}

	private static <O> void closeAll(List<O> sprites, Consumer<? super O> disposer) {
		for (O sprite : sprites) {
			if (sprite == null) {
				continue;
			}
			try {
				disposer.accept(sprite);
			} catch (Throwable throwable) {
				PackForge.LOGGER.error("Failed to close a decoded sprite after cancellation", throwable);
			}
		}
	}

	public record Plan(
		boolean decodeEnabled,
		boolean phaseTimingsEnabled,
		boolean atlasCapEnabled,
		int atlasCapPx,
		boolean atlasRetryEnabled,
		int atlasRetryMaxAttempts,
		int workerBudget,
		int chunkSize,
		Set<String> atlasExclusionIds
	) {
		public Plan {
			atlasCapPx = Math.max(1, atlasCapPx);
			atlasRetryMaxAttempts = Math.max(1, atlasRetryMaxAttempts);
			workerBudget = Math.max(1, workerBudget);
			chunkSize = Math.max(1, chunkSize);
			atlasExclusionIds = atlasExclusionIds == null ? Set.of() : Set.copyOf(atlasExclusionIds);
		}

		public boolean atlasCapApplies(String atlasId) {
			return atlasCapEnabled && !atlasExclusionIds.contains(atlasId);
		}

		public boolean atlasRetryApplies(String atlasId) {
			return atlasRetryEnabled && !atlasExclusionIds.contains(atlasId);
		}
	}
}

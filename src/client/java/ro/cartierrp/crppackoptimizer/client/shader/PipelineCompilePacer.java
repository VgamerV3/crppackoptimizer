package ro.cartierrp.crppackoptimizer.client.shader;

import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * Compiles render pipelines in small sequential batches so integrated AMD/Intel
 * GPUs do not hit Windows WDDM driver timeouts (TDR) or starve window event polling
 * during heavy resource-pack shader reloads.
 */
public final class PipelineCompilePacer {
	static final int CONSERVATIVE_BATCH_SIZE = 4;
	static final int DEFAULT_BATCH_SIZE = 8;

	private PipelineCompilePacer() {}

	public static int batchSizeFor(DeviceInfo info) {
		if (info == null) return CONSERVATIVE_BATCH_SIZE;
		return batchSizeFor(info.type(), info.vendorName(), info.name());
	}

	static int batchSizeFor(DeviceType type, String vendorName, String deviceName) {
		if (type == DeviceType.INTEGRATED || type == DeviceType.CPU || type == DeviceType.VIRTUAL) {
			return CONSERVATIVE_BATCH_SIZE;
		}
		if (isConservativeGpuString(vendorName) || isConservativeGpuString(deviceName)) {
			return CONSERVATIVE_BATCH_SIZE;
		}
		return DEFAULT_BATCH_SIZE;
	}

	private static boolean isConservativeGpuString(String text) {
		if (text == null || text.isEmpty()) return false;
		String lower = text.toLowerCase(Locale.ROOT);
		return lower.contains("intel")
			|| lower.contains("amd")
			|| lower.contains("ati ")
			|| lower.equals("ati")
			|| lower.contains("radeon")
			|| lower.contains("llvmpipe")
			|| lower.contains("lavapipe")
			|| lower.contains("swiftshader");
	}

	/**
	 * Compiles {@code pipelines} in batches of {@code batchSize}, preserving exact order
	 * and exception propagation. Between batches, control hops back through
	 * {@code backgroundExecutor} so the render thread can flush GPU work and pump window events.
	 */
	public static <P, Pending, R> CompletableFuture<List<R>> compileBatched(
		List<P> pipelines,
		int batchSize,
		Function<P, CompletableFuture<Pending>> startCompile,
		Function<Pending, R> finishCompile,
		Executor backgroundExecutor,
		Executor renderExecutor
	) {
		Objects.requireNonNull(pipelines, "pipelines");
		Objects.requireNonNull(startCompile, "startCompile");
		Objects.requireNonNull(finishCompile, "finishCompile");
		Objects.requireNonNull(backgroundExecutor, "backgroundExecutor");
		Objects.requireNonNull(renderExecutor, "renderExecutor");
		if (pipelines.isEmpty()) {
			return CompletableFuture.completedFuture(List.of());
		}

		int size = Math.max(1, batchSize);
		List<P> snapshot = List.copyOf(pipelines);
		Object[] results = new Object[snapshot.size()];
		CompletableFuture<List<R>> overall = new CompletableFuture<>();
		runBatch(snapshot, 0, size, startCompile, finishCompile, backgroundExecutor, renderExecutor, results, overall);
		return overall;
	}

	private static <P, Pending, R> void runBatch(
		List<P> pipelines,
		int offset,
		int batchSize,
		Function<P, CompletableFuture<Pending>> startCompile,
		Function<Pending, R> finishCompile,
		Executor backgroundExecutor,
		Executor renderExecutor,
		Object[] results,
		CompletableFuture<List<R>> overall
	) {
		if (overall.isDone()) return;
		if (offset >= pipelines.size()) {
			overall.complete(toImmutableList(results));
			return;
		}
		int end = Math.min(pipelines.size(), offset + batchSize);
		CompletableFuture<?>[] batchFutures = new CompletableFuture<?>[end - offset];
		try {
			for (int i = offset; i < end; i++) {
				final int index = i;
				CompletableFuture<Pending> pending = Objects.requireNonNull(
					startCompile.apply(pipelines.get(i)),
					"startCompile returned null"
				);
				batchFutures[i - offset] = pending
					.thenApplyAsync(finishCompile, renderExecutor)
					.thenAccept(compiled -> results[index] = compiled);
			}
		} catch (Throwable failure) {
			overall.completeExceptionally(failure);
			return;
		}

		CompletableFuture.allOf(batchFutures).whenComplete((ignored, error) -> {
			if (error != null) {
				overall.completeExceptionally(error);
				return;
			}
			if (end >= pipelines.size()) {
				overall.complete(toImmutableList(results));
				return;
			}
			try {
				backgroundExecutor.execute(() ->
					runBatch(pipelines, end, batchSize, startCompile, finishCompile,
						backgroundExecutor, renderExecutor, results, overall));
			} catch (Throwable rejection) {
				overall.completeExceptionally(rejection);
			}
		});
	}

	@SuppressWarnings("unchecked")
	private static <R> List<R> toImmutableList(Object[] results) {
		List<R> out = new ArrayList<>(results.length);
		for (Object item : results) {
			out.add((R) item);
		}
		return Collections.unmodifiableList(out);
	}
}

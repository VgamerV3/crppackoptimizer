package ro.cartierrp.crppackoptimizer.client.shader;

import com.mojang.renderpearl.api.device.DeviceType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class PipelineCompilePacerTest {
	@Test
	void integratedAndAmdIntelDriversUseConservativeBatchSize() {
		assertEquals(PipelineCompilePacer.CONSERVATIVE_BATCH_SIZE,
			PipelineCompilePacer.batchSizeFor(DeviceType.INTEGRATED, "NVIDIA", "GPU"));
		assertEquals(PipelineCompilePacer.CONSERVATIVE_BATCH_SIZE,
			PipelineCompilePacer.batchSizeFor(DeviceType.CPU, "Mesa", "llvmpipe"));
		assertEquals(PipelineCompilePacer.CONSERVATIVE_BATCH_SIZE,
			PipelineCompilePacer.batchSizeFor(DeviceType.DISCRETE, "AMD", "Radeon RX 7600"));
		assertEquals(PipelineCompilePacer.CONSERVATIVE_BATCH_SIZE,
			PipelineCompilePacer.batchSizeFor(DeviceType.DISCRETE, "Intel", "Arc A770"));
		assertEquals(PipelineCompilePacer.DEFAULT_BATCH_SIZE,
			PipelineCompilePacer.batchSizeFor(DeviceType.DISCRETE, "NVIDIA Corporation", "GeForce RTX 4060"));
	}

	@Test
	void compilesInStrictBatchesPreservingOrderAndNullOptionalResults() throws Exception {
		ExecutorService bg = Executors.newFixedThreadPool(4);
		ExecutorService render = Executors.newSingleThreadExecutor();
		AtomicInteger inFlight = new AtomicInteger();
		AtomicInteger maxInFlight = new AtomicInteger();
		AtomicInteger bgHops = new AtomicInteger();
		List<Integer> pipelines = IntStream.range(0, 15).boxed().toList();
		try {
			List<String> compiled = PipelineCompilePacer.<Integer, String, String>compileBatched(
				pipelines,
				4,
				id -> {
					int active = inFlight.incrementAndGet();
					maxInFlight.accumulateAndGet(active, Math::max);
					return CompletableFuture.supplyAsync(() -> "pending-" + id, bg);
				},
				pending -> {
					inFlight.decrementAndGet();
					return pending.endsWith("-5") ? null : "done-" + pending;
				},
				task -> {
					bgHops.incrementAndGet();
					bg.execute(task);
				},
				render
			).get(5, TimeUnit.SECONDS);

			assertEquals(15, compiled.size());
			assertTrue(maxInFlight.get() <= 4, "Peak in-flight pipelines must not exceed batch size");
			assertEquals(3, bgHops.get(), "15 items in batches of 4 requires 3 background handoffs");
			for (int i = 0; i < 15; i++) {
				assertEquals(i == 5 ? null : "done-pending-" + i, compiled.get(i));
			}
		} finally {
			bg.shutdownNow();
			render.shutdownNow();
			assertTrue(bg.awaitTermination(5, TimeUnit.SECONDS));
			assertTrue(render.awaitTermination(5, TimeUnit.SECONDS));
		}
	}

	@Test
	void stopsSubmittingRemainingBatchesWhenOnePipelineFails() throws Exception {
		ExecutorService bg = Executors.newFixedThreadPool(2);
		ExecutorService render = Executors.newSingleThreadExecutor();
		AtomicInteger started = new AtomicInteger();
		RuntimeException boom = new IllegalStateException("shader link failed");
		try {
			CompletableFuture<List<String>> future = PipelineCompilePacer.<Integer, Integer, String>compileBatched(
				List.of(0, 1, 2, 3, 4, 5, 6, 7),
				2,
				id -> {
					started.incrementAndGet();
					if (id == 1) return CompletableFuture.failedFuture(boom);
					return CompletableFuture.completedFuture(id);
				},
				id -> "ok-" + id,
				bg,
				render
			);
			CompletionException ex = assertThrows(CompletionException.class, future::join);
			assertSame(boom, ex.getCause());
			assertEquals(2, started.get(), "Later batches must not start after an earlier batch fails");
		} finally {
			bg.shutdownNow();
			render.shutdownNow();
			assertTrue(bg.awaitTermination(5, TimeUnit.SECONDS));
			assertTrue(render.awaitTermination(5, TimeUnit.SECONDS));
		}
	}
}

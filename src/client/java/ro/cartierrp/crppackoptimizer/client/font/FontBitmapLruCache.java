package ro.cartierrp.crppackoptimizer.client.font;

import ro.cartierrp.crppackoptimizer.client.memory.ByteBudgetLru;

import java.util.ArrayDeque;
import java.util.List;

/**
 * Bounded 12 MiB LRU cache governing lazily uploaded bitmap font GPU buffers.
 *
 * <p>Evicted GPU buffers are deferred for several frames before closing so
 * in-flight GPU copy commands (e.g. Vulkan {@code vkCmdCopyBufferToImage})
 * never encounter a use-after-free.</p>
 */
public final class FontBitmapLruCache {
	public static final long DEFAULT_BUDGET_BYTES = 12L * 1024L * 1024L;
	public static final int DEFER_CLOSE_FRAMES = 4;

	public interface EvictableHolder {
		void crppackoptimizer$evictGpuBuffer();
	}

	private record DeferredClose(AutoCloseable resource, long readyAtFrame) {}

	private static final ByteBudgetLru<EvictableHolder> LRU = new ByteBudgetLru<>(DEFAULT_BUDGET_BYTES);
	private static final ArrayDeque<DeferredClose> DEFERRED_CLOSES = new ArrayDeque<>();
	private static long frameCounter = 0L;

	private FontBitmapLruCache() {}

	public static void touch(EvictableHolder holder) {
		LRU.touch(holder);
	}

	public static void registerAndEvict(EvictableHolder holder, long gpuBytes) {
		List<ByteBudgetLru.Eviction<EvictableHolder>> evicted = LRU.putAndEvict(holder, gpuBytes);
		for (ByteBudgetLru.Eviction<EvictableHolder> entry : evicted) {
			entry.key().crppackoptimizer$evictGpuBuffer();
		}
	}

	public static void unregister(EvictableHolder holder) {
		LRU.remove(holder);
	}

	public static void deferClose(AutoCloseable resource) {
		if (resource == null) {
			return;
		}
		synchronized (DEFERRED_CLOSES) {
			DEFERRED_CLOSES.addLast(new DeferredClose(resource, frameCounter + DEFER_CLOSE_FRAMES));
		}
	}

	public static void drainDeferredCloses() {
		long now;
		synchronized (DEFERRED_CLOSES) {
			frameCounter++;
			now = frameCounter;
		}
		while (true) {
			DeferredClose next;
			synchronized (DEFERRED_CLOSES) {
				next = DEFERRED_CLOSES.peekFirst();
				if (next == null || next.readyAtFrame() > now) {
					return;
				}
				DEFERRED_CLOSES.pollFirst();
			}
			closeQuietly(next.resource());
		}
	}

	public static void flushAllDeferredCloses() {
		while (true) {
			DeferredClose next;
			synchronized (DEFERRED_CLOSES) {
				next = DEFERRED_CLOSES.pollFirst();
				if (next == null) {
					return;
				}
			}
			closeQuietly(next.resource());
		}
	}

	public static int pendingDeferredCloseCount() {
		synchronized (DEFERRED_CLOSES) {
			return DEFERRED_CLOSES.size();
		}
	}

	public static void clear() {
		LRU.clear();
		flushAllDeferredCloses();
	}

	public static void resetForTests() {
		LRU.clear();
		synchronized (DEFERRED_CLOSES) {
			DEFERRED_CLOSES.clear();
			frameCounter = 0L;
		}
	}

	private static void closeQuietly(AutoCloseable resource) {
		try {
			resource.close();
		} catch (Exception ignored) {
			// Best-effort deferred GPU resource release.
		}
	}
}

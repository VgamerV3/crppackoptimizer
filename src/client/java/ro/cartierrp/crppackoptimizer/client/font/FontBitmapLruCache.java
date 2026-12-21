package ro.cartierrp.crppackoptimizer.client.font;

import ro.cartierrp.crppackoptimizer.client.memory.ByteBudgetLru;

import java.util.List;

/**
 * Bounded 12 MiB LRU cache governing lazily uploaded bitmap font GPU buffers.
 *
 * <p>Bitmap font sheets are measured at reload and immediately closed off-heap;
 * only sheets whose glyphs are actively rendered are decoded on demand and
 * retained within this LRU budget.</p>
 */
public final class FontBitmapLruCache {
	public static final long DEFAULT_BUDGET_BYTES = 12L * 1024L * 1024L;

	public interface EvictableHolder {
		void crppackoptimizer$evictGpuBuffer();
	}

	private static final ByteBudgetLru<EvictableHolder> LRU = new ByteBudgetLru<>(DEFAULT_BUDGET_BYTES);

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

	public static void clear() {
		LRU.clear();
	}
}

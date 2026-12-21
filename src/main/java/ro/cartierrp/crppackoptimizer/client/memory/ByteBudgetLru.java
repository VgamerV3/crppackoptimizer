package ro.cartierrp.crppackoptimizer.client.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Thread-safe byte-budgeted LRU eviction tracker used by lazy font bitmap
 * GPU buffers (12 MiB) and the OpenAL sound buffer cache (24 MiB).
 */
public final class ByteBudgetLru<K> {
	public record Eviction<K>(K key, long bytes) {}

	private final long maxBytes;
	private final LinkedHashMap<K, Long> entries = new LinkedHashMap<>(32, 0.75f, true);
	private long totalBytes;

	public ByteBudgetLru(long maxBytes) {
		if (maxBytes <= 0L) {
			throw new IllegalArgumentException("maxBytes must be positive");
		}
		this.maxBytes = maxBytes;
	}

	public synchronized long maxBytes() {
		return maxBytes;
	}

	public synchronized long totalBytes() {
		return totalBytes;
	}

	public synchronized int size() {
		return entries.size();
	}

	public synchronized void touch(K key) {
		if (key != null) {
			entries.get(key);
		}
	}

	/**
	 * Records or updates {@code key} with {@code bytes} and returns any eldest entries
	 * evicted to stay within {@link #maxBytes}. Never evicts {@code key} itself.
	 */
	public synchronized List<Eviction<K>> putAndEvict(K key, long bytes) {
		Objects.requireNonNull(key, "key");
		long clampedBytes = Math.max(0L, bytes);
		Long previous = entries.put(key, clampedBytes);
		if (previous != null) {
			totalBytes -= previous;
		}
		totalBytes += clampedBytes;

		List<Eviction<K>> evicted = null;
		if (totalBytes > maxBytes && entries.size() > 1) {
			evicted = new ArrayList<>();
			var it = entries.entrySet().iterator();
			while (totalBytes > maxBytes && entries.size() > 1 && it.hasNext()) {
				Map.Entry<K, Long> eldest = it.next();
				if (eldest.getKey().equals(key)) {
					continue;
				}
				it.remove();
				long freed = eldest.getValue();
				totalBytes -= freed;
				evicted.add(new Eviction<>(eldest.getKey(), freed));
			}
		}
		return evicted == null ? List.of() : evicted;
	}

	public synchronized boolean remove(K key) {
		if (key == null) {
			return false;
		}
		Long removed = entries.remove(key);
		if (removed == null) {
			return false;
		}
		totalBytes -= removed;
		return true;
	}

	public synchronized void clear() {
		entries.clear();
		totalBytes = 0L;
	}
}

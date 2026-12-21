package ro.cartierrp.crppackoptimizer.chunk;

import java.util.AbstractMap;
import java.util.Collections;
import java.util.Set;

/**
 * Shared zero-allocation empty map that safely ignores remove/clear calls
 * for server-only chunk maps on client-side LevelChunks.
 */
public final class EmptyNoOpMap<K, V> extends AbstractMap<K, V> {
	@SuppressWarnings("rawtypes")
	private static final EmptyNoOpMap INSTANCE = new EmptyNoOpMap<>();

	@SuppressWarnings("unchecked")
	public static <K, V> EmptyNoOpMap<K, V> instance() {
		return INSTANCE;
	}

	private EmptyNoOpMap() {}

	@Override
	public int size() {
		return 0;
	}

	@Override
	public boolean isEmpty() {
		return true;
	}

	@Override
	public boolean containsKey(Object key) {
		return false;
	}

	@Override
	public boolean containsValue(Object value) {
		return false;
	}

	@Override
	public V get(Object key) {
		return null;
	}

	@Override
	public V remove(Object key) {
		return null;
	}

	@Override
	public void clear() {
	}

	@Override
	public Set<Entry<K, V>> entrySet() {
		return Collections.emptySet();
	}

	@Override
	public Set<K> keySet() {
		return Collections.emptySet();
	}
}

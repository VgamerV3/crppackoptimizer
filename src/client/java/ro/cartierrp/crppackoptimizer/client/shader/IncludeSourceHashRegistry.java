package ro.cartierrp.crppackoptimizer.client.shader;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks SHA-256 hashes and Java-side content of shader include sources keyed
 * by their native {@code ShadercIncludeResult} address so neither pipeline
 * fingerprinting nor shader disk cache key hashing reads non-null-terminated
 * LWJGL buffers back across JNI.
 */
public final class IncludeSourceHashRegistry {
	private record IncludeEntry(String hash, String content) {}

	private static final ConcurrentHashMap<Long, IncludeEntry> ENTRIES = new ConcurrentHashMap<>();

	private IncludeSourceHashRegistry() {}

	public static void register(long ptr, String content) {
		if (ptr != 0L) {
			String normalized = content == null ? "" : content;
			ENTRIES.put(ptr, new IncludeEntry(ShaderDiskCache.sha256Hex(normalized), normalized));
		}
	}

	public static String hashFor(long ptr) {
		if (ptr == 0L) {
			return null;
		}
		IncludeEntry entry = ENTRIES.get(ptr);
		return entry == null ? null : entry.hash();
	}

	public static String contentFor(long ptr) {
		if (ptr == 0L) {
			return null;
		}
		IncludeEntry entry = ENTRIES.get(ptr);
		return entry == null ? null : entry.content();
	}

	public static void unregister(long ptr) {
		if (ptr != 0L) {
			ENTRIES.remove(ptr);
		}
	}

	public static void clearForTests() {
		ENTRIES.clear();
	}
}

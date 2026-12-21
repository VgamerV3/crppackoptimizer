package ro.cartierrp.crppackoptimizer.client.shader;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks SHA-256 hashes of shader include sources keyed by their native
 * {@code ShadercIncludeResult} address so pipeline fingerprinting never reads
 * non-null-terminated LWJGL buffers back across JNI.
 */
public final class IncludeSourceHashRegistry {
	private static final ConcurrentHashMap<Long, String> HASHES = new ConcurrentHashMap<>();

	private IncludeSourceHashRegistry() {}

	public static void register(long ptr, String content) {
		if (ptr != 0L) {
			HASHES.put(ptr, ShaderDiskCache.sha256Hex(content == null ? "" : content));
		}
	}

	public static String hashFor(long ptr) {
		return ptr == 0L ? null : HASHES.get(ptr);
	}

	public static void unregister(long ptr) {
		if (ptr != 0L) {
			HASHES.remove(ptr);
		}
	}

	public static void clearForTests() {
		HASHES.clear();
	}
}

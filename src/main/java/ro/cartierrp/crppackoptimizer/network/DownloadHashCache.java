package ro.cartierrp.crppackoptimizer.network;

import com.google.common.hash.HashCode;
import com.google.common.hash.HashFunction;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * In-JVM session-scoped file hash cache keyed by canonical path, filesystem key,
 * file size, modification timestamp, and hash bit width.
 *
 * <p>Avoids re-reading and re-hashing large cached server resource packs when
 * switching between servers sharing the same pack.</p>
 */
public final class DownloadHashCache {
	private static final int MAX_ENTRIES = 256;

	private static final Map<CacheKey, HashCode> CACHE = Collections.synchronizedMap(
		new LinkedHashMap<>(32, 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<CacheKey, HashCode> eldest) {
				return size() > MAX_ENTRIES;
			}
		}
	);

	@FunctionalInterface
	public interface HashComputer {
		HashCode compute() throws IOException;
	}

	private DownloadHashCache() {}

	public static HashCode getOrCompute(Path path, HashFunction hashFunction, HashComputer computer) throws IOException {
		Objects.requireNonNull(path, "path");
		Objects.requireNonNull(hashFunction, "hashFunction");
		Objects.requireNonNull(computer, "computer");

		CacheKey key = keyFor(path, hashFunction);
		if (key != null) {
			HashCode cached = CACHE.get(key);
			if (cached != null) {
				return cached;
			}
		}
		HashCode computed = computer.compute();
		if (computed != null) {
			CacheKey postKey = keyFor(path, hashFunction);
			if (postKey != null) {
				CACHE.put(postKey, computed);
			}
		}
		return computed;
	}

	public static void record(Path path, HashFunction hashFunction, HashCode hash) {
		if (path == null || hashFunction == null || hash == null) {
			return;
		}
		try {
			CacheKey key = keyFor(path, hashFunction);
			if (key != null) {
				CACHE.put(key, hash);
			}
		} catch (IOException ignored) {
			// Best-effort cache population; never fail download on stat errors.
		}
	}

	public static void clear() {
		CACHE.clear();
	}

	public static int size() {
		return CACHE.size();
	}

	private static CacheKey keyFor(Path path, HashFunction hashFunction) throws IOException {
		if (!Files.isRegularFile(path)) {
			return null;
		}
		Path canonical = path.toRealPath();
		BasicFileAttributes attrs = Files.readAttributes(canonical, BasicFileAttributes.class);
		return new CacheKey(
			canonical.toString(),
			attrs.fileKey(),
			attrs.size(),
			attrs.lastModifiedTime().toMillis(),
			hashFunction.bits()
		);
	}

	private record CacheKey(
		String canonicalPath,
		Object fileKey,
		long size,
		long lastModifiedMillis,
		int hashBits
	) {}
}

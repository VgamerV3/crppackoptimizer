package ro.cartierrp.crppackoptimizer.network;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Tracks the currently mounted server resource pack stack across server switches
 * so identical pack stacks skip redundant downloads and full resource reloads.
 */
public final class MountedServerPackTracker {
	public record MountedPack(String hashHex, Path path) {
		public MountedPack {
			Objects.requireNonNull(hashHex, "hashHex");
			Objects.requireNonNull(path, "path");
			hashHex = hashHex.toLowerCase(Locale.ROOT);
		}
	}

	private static final Object LOCK = new Object();
	private static List<MountedPack> mounted = List.of();
	private static boolean deferredDisconnectUnload;

	private MountedServerPackTracker() {}

	public static void recordMounted(List<MountedPack> packs) {
		synchronized (LOCK) {
			mounted = packs == null || packs.isEmpty() ? List.of() : List.copyOf(packs);
			deferredDisconnectUnload = false;
		}
	}

	public static void clearMounted() {
		synchronized (LOCK) {
			mounted = List.of();
			deferredDisconnectUnload = false;
		}
	}

	public static boolean hasMountedPacks() {
		synchronized (LOCK) {
			return !mounted.isEmpty();
		}
	}

	public static List<MountedPack> snapshot() {
		synchronized (LOCK) {
			return mounted;
		}
	}

	public static Path findMountedPath(String hashHex) {
		if (hashHex == null || hashHex.isEmpty()) {
			return null;
		}
		String normalized = hashHex.toLowerCase(Locale.ROOT);
		synchronized (LOCK) {
			for (MountedPack pack : mounted) {
				if (pack.hashHex().equals(normalized) && Files.isRegularFile(pack.path())) {
					return pack.path();
				}
			}
		}
		return null;
	}

	/**
	 * Returns true when {@code desiredHashes} is non-empty and matches the currently
	 * mounted pack stack in exact order with all backing files still present.
	 */
	public static boolean matchesMountedOrder(List<String> desiredHashes) {
		if (desiredHashes == null || desiredHashes.isEmpty()) {
			return false;
		}
		synchronized (LOCK) {
			if (mounted.size() != desiredHashes.size()) {
				return false;
			}
			for (int i = 0; i < mounted.size(); i++) {
				String desired = desiredHashes.get(i);
				if (desired == null) {
					return false;
				}
				MountedPack current = mounted.get(i);
				if (!current.hashHex().equals(desired.toLowerCase(Locale.ROOT))) {
					return false;
				}
				if (!Files.isRegularFile(current.path())) {
					return false;
				}
			}
			return true;
		}
	}

	public static void markDeferredDisconnectUnload() {
		synchronized (LOCK) {
			if (!mounted.isEmpty()) {
				deferredDisconnectUnload = true;
			}
		}
	}

	public static boolean hasDeferredDisconnectUnload() {
		synchronized (LOCK) {
			return deferredDisconnectUnload;
		}
	}

	public static boolean consumeDeferredDisconnectUnload() {
		synchronized (LOCK) {
			boolean was = deferredDisconnectUnload;
			deferredDisconnectUnload = false;
			return was;
		}
	}

	/** Helper for tests and pack reload hooks. */
	public static List<MountedPack> copyOf(List<MountedPack> source) {
		return new ArrayList<>(source);
	}
}

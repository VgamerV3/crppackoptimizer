package ro.cartierrp.crppackoptimizer.client.atlas;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.jemalloc.JEmalloc;
import ro.cartierrp.crppackoptimizer.PackForge;

import java.nio.ByteBuffer;

/**
 * Releases idle thread-local native decode buffers and asks jemalloc to return
 * purged dirty pages back to the operating system after a resource pack reload.
 */
public final class NativeMemoryPurge {
	private static volatile boolean jemallocUnavailable;

	private NativeMemoryPurge() {}

	public static void purgePostReload() {
		ResourceByteBufferReader.releasePooledBuffers();
		purgeJemallocArenas();
	}

	public static boolean purgeJemallocArenas() {
		if (jemallocUnavailable) {
			return false;
		}
		try {
			int rc = JEmalloc.je_mallctl("arena.all.purge", (ByteBuffer) null, (PointerBuffer) null, (ByteBuffer) null);
			return rc == 0;
		} catch (Throwable ignored) {
			jemallocUnavailable = true;
			PackForge.LOGGER.debug("jemalloc arena purge unavailable on this platform");
			return false;
		}
	}
}

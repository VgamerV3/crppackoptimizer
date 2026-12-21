package ro.cartierrp.crppackoptimizer.network;

import com.google.common.hash.HashCode;
import com.google.common.hash.Hashing;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class Wave3NetworkTest {
	@TempDir
	Path tempDir;

	@AfterEach
	void reset() {
		DownloadHashCache.clear();
		MountedServerPackTracker.clearMounted();
	}

	@Test
	@SuppressWarnings("deprecation")
	void downloadHashCacheSkipsRehashForUnchangedFileAndInvalidatesOnModify() throws Exception {
		Path pack = tempDir.resolve("server-pack.zip");
		Files.writeString(pack, "pack-contents-v1", StandardCharsets.UTF_8);

		AtomicInteger computations = new AtomicInteger();
		HashCode first = DownloadHashCache.getOrCompute(pack, Hashing.sha1(), () -> {
			computations.incrementAndGet();
			return Hashing.sha1().hashBytes(Files.readAllBytes(pack));
		});
		HashCode second = DownloadHashCache.getOrCompute(pack, Hashing.sha1(), () -> {
			computations.incrementAndGet();
			return Hashing.sha1().hashBytes(Files.readAllBytes(pack));
		});
		assertEquals(first, second);
		assertEquals(1, computations.get());

		// Modifying file size/content invalidates cache key immediately.
		Files.writeString(pack, "pack-contents-v2-longer", StandardCharsets.UTF_8);
		HashCode third = DownloadHashCache.getOrCompute(pack, Hashing.sha1(), () -> {
			computations.incrementAndGet();
			return Hashing.sha1().hashBytes(Files.readAllBytes(pack));
		});
		assertNotEquals(first, third);
		assertEquals(2, computations.get());
	}

	@Test
	void downloadProgressThrottlerCapsMainThreadUpdates() {
		DownloadProgressThrottler throttler = new DownloadProgressThrottler();
		long total = 79L * 1024L * 1024L;
		OptionalLong totalOpt = OptionalLong.of(total);

		int updates = 0;
		long now = 1_000_000_000L;
		for (long downloaded = 16384; downloaded <= total; downloaded += 8192) {
			now += 100_000L; // 0.1 ms per chunk
			if (throttler.shouldUpdate(downloaded, totalOpt, now)) {
				updates++;
			}
		}
		if (throttler.shouldUpdate(total, totalOpt, now + 100_000L)) {
			updates++;
		}
		assertTrue(updates >= 90 && updates <= 115, "Expected ~100 throttled updates, got " + updates);
	}

	@Test
	void mountedServerPackTrackerMatchesOrderAndHandlesDeferredDisconnect() throws Exception {
		Path p1 = tempDir.resolve("base.zip");
		Path p2 = tempDir.resolve("overlay.zip");
		Files.writeString(p1, "base");
		Files.writeString(p2, "overlay");

		String h1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
		String h2 = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

		MountedServerPackTracker.recordMounted(List.of(
			new MountedServerPackTracker.MountedPack(h1, p1),
			new MountedServerPackTracker.MountedPack(h2, p2)
		));

		assertTrue(MountedServerPackTracker.hasMountedPacks());
		assertEquals(p1, MountedServerPackTracker.findMountedPath(h1.toUpperCase()));
		assertTrue(MountedServerPackTracker.matchesMountedOrder(List.of(h1, h2)));
		assertFalse(MountedServerPackTracker.matchesMountedOrder(List.of(h2, h1)), "Order mismatch must force reload");
		assertFalse(MountedServerPackTracker.matchesMountedOrder(List.of(h1)), "Count mismatch must force reload");

		MountedServerPackTracker.markDeferredDisconnectUnload();
		assertTrue(MountedServerPackTracker.hasDeferredDisconnectUnload());
		assertTrue(MountedServerPackTracker.consumeDeferredDisconnectUnload());
		assertFalse(MountedServerPackTracker.hasDeferredDisconnectUnload());

		Files.delete(p2);
		assertFalse(MountedServerPackTracker.matchesMountedOrder(List.of(h1, h2)), "Deleted backing file must not match");
	}
}

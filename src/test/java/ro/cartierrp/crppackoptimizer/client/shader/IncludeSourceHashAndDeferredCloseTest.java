package ro.cartierrp.crppackoptimizer.client.shader;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import ro.cartierrp.crppackoptimizer.client.font.FontBitmapLruCache;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class IncludeSourceHashAndDeferredCloseTest {
	@AfterEach
	void cleanup() {
		IncludeSourceHashRegistry.clearForTests();
		FontBitmapLruCache.resetForTests();
	}

	@Test
	void includeSourceHashRegistryLifecycle() {
		IncludeSourceHashRegistry.register(0L, "ignored");
		assertNull(IncludeSourceHashRegistry.hashFor(0L));
		assertNull(IncludeSourceHashRegistry.contentFor(0L));

		long ptr = 0x12345678L;
		IncludeSourceHashRegistry.register(ptr, "uniform float Time;");
		assertEquals(ShaderDiskCache.sha256Hex("uniform float Time;"), IncludeSourceHashRegistry.hashFor(ptr));
		assertEquals("uniform float Time;", IncludeSourceHashRegistry.contentFor(ptr));

		IncludeSourceHashRegistry.register(ptr, null);
		assertEquals(ShaderDiskCache.sha256Hex(""), IncludeSourceHashRegistry.hashFor(ptr));
		assertEquals("", IncludeSourceHashRegistry.contentFor(ptr));

		IncludeSourceHashRegistry.unregister(ptr);
		assertNull(IncludeSourceHashRegistry.hashFor(ptr));
		assertNull(IncludeSourceHashRegistry.contentFor(ptr));
	}

	@Test
	void fontBitmapLruCacheDefersCloseUntilFramesAdvance() {
		AtomicInteger closedCount = new AtomicInteger();
		FontBitmapLruCache.deferClose(closedCount::incrementAndGet);
		assertEquals(1, FontBitmapLruCache.pendingDeferredCloseCount());
		assertEquals(0, closedCount.get());

		for (int i = 0; i < FontBitmapLruCache.DEFER_CLOSE_FRAMES - 1; i++) {
			FontBitmapLruCache.drainDeferredCloses();
			assertEquals(0, closedCount.get());
		}

		FontBitmapLruCache.drainDeferredCloses();
		assertEquals(1, closedCount.get());
		assertEquals(0, FontBitmapLruCache.pendingDeferredCloseCount());
	}

	@Test
	void flushAllDeferredClosesImmediatelyReleasesPendingResources() {
		AtomicInteger closedCount = new AtomicInteger();
		FontBitmapLruCache.deferClose(closedCount::incrementAndGet);
		FontBitmapLruCache.deferClose(closedCount::incrementAndGet);
		FontBitmapLruCache.flushAllDeferredCloses();
		assertEquals(2, closedCount.get());
		assertEquals(0, FontBitmapLruCache.pendingDeferredCloseCount());
	}
}

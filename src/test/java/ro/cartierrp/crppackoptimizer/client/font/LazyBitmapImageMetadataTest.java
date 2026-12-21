package ro.cartierrp.crppackoptimizer.client.font;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LazyBitmapImageMetadataTest {
	@Test
	void isColoredMatchesNativeImageComponentRule() {
		assertFalse(LazyBitmapImageMetadata.isColoredComponents(0));
		assertFalse(LazyBitmapImageMetadata.isColoredComponents(1));
		assertTrue(LazyBitmapImageMetadata.isColoredComponents(2));
		assertTrue(LazyBitmapImageMetadata.isColoredComponents(3));
		assertTrue(LazyBitmapImageMetadata.isColoredComponents(4));
	}

	@Test
	void retainsSmallAndMediumBuiltinMinecraftSheets() {
		// Standard 128x128 RGBA ascii.png = 65536 bytes -> retained
		assertTrue(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("minecraft", 128, 128, 4));
		// Built-in accented.png = 144x900 RGBA = 518400 bytes -> retained under 1 MiB cap
		assertTrue(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("minecraft", 144, 900, 4));
		// Built-in nonlatin_european.png = 128x536 RGBA = 274432 bytes -> retained
		assertTrue(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("minecraft", 128, 536, 4));
		// Oversized > 1 MiB minecraft sheet = 1024x1024 RGBA = 4 MiB -> evicted
		assertFalse(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("minecraft", 1024, 1024, 4));
		// Any custom pack namespace is always evicted lazily regardless of size
		assertFalse(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("crpuis", 64, 64, 4));
		assertFalse(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("cartierrp", 16, 16, 4));
		// Invalid dimensions are never retained
		assertFalse(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("minecraft", 0, 128, 4));
		assertFalse(LazyBitmapImageMetadata.shouldRetainSmallBuiltin(null, 128, 128, 4));
	}

	@Test
	void fallbackBufferBytesHandlesValidAndZeroDimensionsSafely() {
		assertEquals(65536L, LazyBitmapImageMetadata.fallbackBufferBytes(128, 128, 4));
		assertEquals(16384L, LazyBitmapImageMetadata.fallbackBufferBytes(128, 128, 1));
		assertEquals(4L, LazyBitmapImageMetadata.fallbackBufferBytes(0, 0, 0));
		assertEquals(4L, LazyBitmapImageMetadata.fallbackBufferBytes(-10, -10, -1));
	}
}

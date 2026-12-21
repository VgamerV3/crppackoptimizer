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
	void retainsOnlySmallBuiltinMinecraftSheets() {
		// Standard 128x128 RGBA ascii.png = 65536 bytes -> retained
		assertTrue(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("minecraft", 128, 128, 4));
		// Large minecraft unicode sheet = 256x256 RGBA = 262144 bytes -> evicted
		assertFalse(LazyBitmapImageMetadata.shouldRetainSmallBuiltin("minecraft", 256, 256, 4));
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

package ro.cartierrp.crppackoptimizer.client.atlas;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AtlasRetryHalvingTest {
	@Test
	void onlyEvenSpritesAreHalvable() {
		assertEquals(256, AtlasRetry.halvableSide(256, 128, 256, 128));
		assertEquals(64, AtlasRetry.halvableSide(64, 256, 64, 64)); // animated sheet: frame size counts
		assertEquals(0, AtlasRetry.halvableSide(33, 32, 33, 32));
		assertEquals(0, AtlasRetry.halvableSide(64, 64, 63, 64));
	}

	@Test
	void shaderAlphaMarkers252To254AndAlpha4KeepExactTexels() {
		try (NativeImage source = new NativeImage(4, 4, false)) {
			for (int y = 0; y < 4; y++) {
				for (int x = 0; x < 4; x++) {
					source.setPixel(x, y, 0xFF000000 | (x * 40) << 8);
				}
			}
			source.setPixel(1, 0, 0xFE123457); // alpha 254 shader flag not at (0,0)
			source.setPixel(3, 3, 0x04ABCDEF); // crpuis alpha == 4 marker not at (2,2)
			assertTrue(AtlasRetry.hasShaderAlphaFlags(source));
			try (NativeImage half = AtlasRetry.halveImage(source)) {
				assertEquals(2, half.getWidth());
				assertEquals(2, half.getHeight());
				assertEquals(0xFE123457, half.getPixel(0, 0));
				assertEquals(0x04ABCDEF, half.getPixel(1, 1));
			}
		}
	}

	@Test
	void vehicleBlueLsbPaintMaskNeverSmearsOnOpaqueTextures() {
		try (NativeImage source = new NativeImage(4, 4, false)) {
			// Four opaque body-paint texels whose blue values are all odd (101, 103, 105, 107).
			// Box filtering would average them to 104 (LSB == 0), breaking vehicle paint!
			source.setPixel(0, 0, 0xFF808065); // b = 101 (LSB 1)
			source.setPixel(1, 0, 0xFF808067); // b = 103 (LSB 1)
			source.setPixel(0, 1, 0xFF808069); // b = 105 (LSB 1)
			source.setPixel(1, 1, 0xFF80806B); // b = 107 (LSB 1)
			// Trim region where 3 of 4 opaque texels have LSB == 0 and 1 has LSB == 1.
			source.setPixel(2, 0, 0xFF202020); // b = 32 (LSB 0)
			source.setPixel(3, 0, 0xFF202022); // b = 34 (LSB 0)
			source.setPixel(2, 1, 0xFF202024); // b = 36 (LSB 0)
			source.setPixel(3, 1, 0xFF808065); // b = 101 (LSB 1)
			// Remaining blocks uniform opaque.
			for (int y = 2; y < 4; y++) {
				for (int x = 0; x < 4; x++) {
					source.setPixel(x, y, 0xFFFFFFFF);
				}
			}
			assertFalse(AtlasRetry.hasShaderAlphaFlags(source));
			try (NativeImage half = AtlasRetry.halveImage(source)) {
				int painted = half.getPixel(0, 0);
				assertEquals(1, painted & 1, "Painted body block must keep blue & 1 == 1");
				assertTrue(
					painted == 0xFF808065 || painted == 0xFF808067 || painted == 0xFF808069 || painted == 0xFF80806B,
					"Output pixel must be an exact untouched source texel"
				);
				int trim = half.getPixel(1, 0);
				assertEquals(0, trim & 1, "Majority trim block must keep blue & 1 == 0");
				assertEquals(0xFF202022, trim);
			}
		}
	}

	@Test
	void thinVisibleEdgesStayVisibleInsteadOfDroppingToTransparent() {
		try (NativeImage source = new NativeImage(2, 2, false)) {
			source.setPixel(0, 0, 0x00000000);
			source.setPixel(1, 0, 0x00000000);
			source.setPixel(0, 1, 0x00000000);
			source.setPixel(1, 1, 0xFFC04021); // single opaque texel in bottom-right
			try (NativeImage half = AtlasRetry.halveImage(source)) {
				assertEquals(1, half.getWidth());
				assertEquals(1, half.getHeight());
				assertEquals(0xFFC04021, half.getPixel(0, 0));
			}
		}
	}

	@Test
	void alpha4FlagDetectedByHasShaderAlphaFlags() {
		try (NativeImage source = new NativeImage(2, 2, false)) {
			source.setPixel(0, 0, 0x04010203);
			assertTrue(AtlasRetry.hasShaderAlphaFlags(source));
		}
	}
}

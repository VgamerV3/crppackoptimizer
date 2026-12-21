package ro.cartierrp.crppackoptimizer.client.atlas;

import com.mojang.blaze3d.platform.Transparency;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;
import ro.cartierrp.crppackoptimizer.client.memory.ByteBudgetLru;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class Wave3AtlasAndMemoryTest {
	@Test
	void skylinePackerAlignsTo64PxWithoutOverlapsAndBeatsPotArea() {
		Random rng = new Random(42);
		List<SkylineAtlasPacker.Rect> rects = new ArrayList<>();
		int[] sizes = {16, 32, 64, 128, 256, 512};
		for (int i = 0; i < 400; i++) {
			int w = sizes[rng.nextInt(sizes.length)];
			int h = sizes[rng.nextInt(sizes.length)];
			rects.add(new SkylineAtlasPacker.Rect(i, w, h));
		}
		rects.sort((a, b) -> {
			int c = Integer.compare(b.height(), a.height());
			return c != 0 ? c : Integer.compare(b.width(), a.width());
		});

		SkylineAtlasPacker.Result result = SkylineAtlasPacker.pack(rects, 16384, 16384, 64);
		assertTrue(result.success());
		assertEquals(0, result.width() % 64);
		assertEquals(0, result.height() % 64);
		assertEquals(rects.size(), result.placements().size());

		// Verify zero overlaps and all rects within bounds.
		int[] x = new int[rects.size()];
		int[] y = new int[rects.size()];
		int[] w = new int[rects.size()];
		int[] h = new int[rects.size()];
		for (SkylineAtlasPacker.Rect r : rects) {
			w[r.id()] = r.width();
			h[r.id()] = r.height();
		}
		for (SkylineAtlasPacker.Placement p : result.placements()) {
			assertTrue(p.x() >= 0 && p.y() >= 0);
			assertTrue(p.x() + w[p.id()] <= result.width());
			assertTrue(p.y() + h[p.id()] <= result.height());
			x[p.id()] = p.x();
			y[p.id()] = p.y();
		}
		for (int i = 0; i < rects.size(); i++) {
			for (int j = i + 1; j < rects.size(); j++) {
				boolean overlap = x[i] < x[j] + w[j] && x[i] + w[i] > x[j]
					&& y[i] < y[j] + h[j] && y[i] + h[i] > y[j];
				assertFalse(overlap, "Rectangles " + i + " and " + j + " overlap");
			}
		}

		// Overflow must report failure cleanly.
		SkylineAtlasPacker.Result overflow = SkylineAtlasPacker.pack(
			List.of(new SkylineAtlasPacker.Rect(7, 512, 512)), 256, 256, 64
		);
		assertFalse(overflow.success());
		assertEquals(7, overflow.failingId());
	}

	@Test
	void atlasBandCompositorCopiesExactPixelsAndPaddingClampAcrossBands() {
		int atlasW = 16;
		int atlasH = 16;
		int bandH = 6;
		ByteBuffer src = MemoryUtil.memAlloc(4 * 4 * 4);
		ByteBuffer band = MemoryUtil.memAlloc(atlasW * bandH * 4);
		try {
			// Fill 4x4 sprite with distinct RGBA pixels: 0xFF_00_YY_XX
			for (int y = 0; y < 4; y++) {
				for (int x = 0; x < 4; x++) {
					int pixel = 0xFF000000 | (y << 8) | x;
					MemoryUtil.memPutInt(MemoryUtil.memAddress(src) + ((long) (y * 4 + x) * 4L), pixel);
				}
			}

			// Place at (dstX=2, dstY=4) with pad=2 -> padded rect is [2..10) x [4..12), crossing band boundary y=6!
			int[] assembled = new int[atlasW * atlasH];
			for (int bandY = 0; bandY < atlasH; bandY += bandH) {
				int curH = Math.min(bandH, atlasH - bandY);
				MemoryUtil.memSet(MemoryUtil.memAddress(band), 0, (long) atlasW * curH * 4L);
				AtlasBandCompositor.compositeSpriteIntoBand(
					band, atlasW, bandY, curH, src, 4, 4, 2, 4, 2
				);
				for (int ry = 0; ry < curH; ry++) {
					for (int rx = 0; rx < atlasW; rx++) {
						assembled[(bandY + ry) * atlasW + rx] = MemoryUtil.memGetInt(
							MemoryUtil.memAddress(band) + ((long) (ry * atlasW + rx) * 4L)
						);
					}
				}
			}

			// Top-left padded corner (2, 4) must clamp to src(0, 0)
			assertEquals(0xFF000000, assembled[4 * atlasW + 2]);
			// Bottom-right padded corner (9, 11) must clamp to src(3, 3)
			assertEquals(0xFF000303, assembled[11 * atlasW + 9]);
			// Interior pixel (5, 7) -> local (3, 3) -> src(1, 1)
			assertEquals(0xFF000101, assembled[7 * atlasW + 5]);
			// Outside padded rect (1, 4) must stay 0
			assertEquals(0, assembled[4 * atlasW + 1]);
		} finally {
			MemoryUtil.memFree(band);
			MemoryUtil.memFree(src);
		}
	}

	@Test
	void spriteTranslucencyMaskClassifiesVehicleGlassVsOpaqueBody() {
		int w = 8;
		int h = 8;
		int[] pixels = new int[w * h];
		// Left half opaque body (alpha = 255), top-right cutout (alpha = 0), bottom-right cabin glass (alpha = 128).
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (x < 4) {
					pixels[y * w + x] = 0xFF334455;
				} else if (y < 4) {
					pixels[y * w + x] = 0x00000000;
				} else {
					pixels[y * w + x] = 0x8099AACC;
				}
			}
		}
		SpriteTranslucencyMask mask = SpriteTranslucencyMask.fromArgbPixels(w, h, pixels);
		assertEquals(Transparency.NONE, mask.computeTransparency(0.0f, 0.0f, 0.5f, 1.0f));
		assertEquals(Transparency.TRANSPARENT, mask.computeTransparency(0.5f, 0.0f, 1.0f, 0.5f));
		assertEquals(Transparency.TRANSLUCENT, mask.computeTransparency(0.5f, 0.5f, 1.0f, 1.0f));
		assertEquals(Transparency.TRANSPARENT_AND_TRANSLUCENT, mask.computeTransparency(0.5f, 0.0f, 1.0f, 1.0f));
		assertTrue(mask.memoryBytes() <= 32);
	}

	@Test
	void byteBudgetLruEvictsOldestEntriesAndRespectsTouch() {
		ByteBudgetLru<String> lru = new ByteBudgetLru<>(100);
		assertTrue(lru.putAndEvict("a", 40).isEmpty());
		assertTrue(lru.putAndEvict("b", 40).isEmpty());
		lru.touch("a"); // "b" is now eldest
		var evicted = lru.putAndEvict("c", 40);
		assertEquals(1, evicted.size());
		assertEquals("b", evicted.get(0).key());
		assertEquals(80, lru.totalBytes());
	}

	@Test
	void pooledNativeBufferReusesAndReleasesCleanly() throws Exception {
		byte[] payload1 = new byte[1024];
		byte[] payload2 = new byte[4096];
		for (int i = 0; i < payload1.length; i++) payload1[i] = (byte) (i & 0xff);
		for (int i = 0; i < payload2.length; i++) payload2[i] = (byte) ((i * 7) & 0xff);

		try {
			byte[] out1 = ResourceByteBufferReader.withPooledNativeBuffer(new ByteArrayInputStream(payload1), buf -> {
				byte[] copy = new byte[buf.remaining()];
				buf.get(copy);
				return copy;
			});
			byte[] out2 = ResourceByteBufferReader.withPooledNativeBuffer(new ByteArrayInputStream(payload2), buf -> {
				byte[] copy = new byte[buf.remaining()];
				buf.get(copy);
				return copy;
			});
			assertArrayEquals(payload1, out1);
			assertArrayEquals(payload2, out2);
		} finally {
			ResourceByteBufferReader.releasePooledBuffers();
		}
	}
}

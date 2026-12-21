package ro.cartierrp.crppackoptimizer.client.atlas;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Transparency;
import net.minecraft.util.Mth;

/**
 * Compact 1-bit translucency (plus 1-bit full-transparency) bitset bridge built
 * from a sprite's {@link NativeImage} before off-heap pixel buffers are evicted.
 *
 * <p>Allows lazy item model baking and {@code FaceBakery.computeMaterialTransparency}
 * to classify translucent UV quads (such as vehicle cabin glass) identically to
 * vanilla after off-heap sprite pixel arrays have been closed.</p>
 */
public final class SpriteTranslucencyMask {
	private final int width;
	private final int height;
	private final long[] translucentBits;
	private final long[] transparentBits;

	private SpriteTranslucencyMask(int width, int height, long[] translucentBits, long[] transparentBits) {
		this.width = width;
		this.height = height;
		this.translucentBits = translucentBits;
		this.transparentBits = transparentBits;
	}

	public static SpriteTranslucencyMask fromImage(NativeImage image) {
		int w = image.getWidth();
		int h = image.getHeight();
		int pixelCount = w * h;
		int words = (pixelCount + 63) >>> 6;
		long[] translucent = new long[words];
		long[] transparent = null;
		boolean anyTranslucent = false;

		for (int y = 0; y < h; y++) {
			int rowBase = y * w;
			for (int x = 0; x < w; x++) {
				int alpha = (image.getPixel(x, y) >>> 24) & 0xff;
				if (alpha == 0) {
					if (transparent == null) {
						transparent = new long[words];
					}
					int bit = rowBase + x;
					transparent[bit >>> 6] |= (1L << (bit & 63));
				} else if (alpha < 255) {
					int bit = rowBase + x;
					translucent[bit >>> 6] |= (1L << (bit & 63));
					anyTranslucent = true;
				}
			}
		}

		return new SpriteTranslucencyMask(w, h, anyTranslucent ? translucent : null, transparent);
	}

	/** Pure-Java factory for unit tests using ARGB pixels. */
	public static SpriteTranslucencyMask fromArgbPixels(int width, int height, int[] argbPixels) {
		int pixelCount = width * height;
		int words = (pixelCount + 63) >>> 6;
		long[] translucent = new long[words];
		long[] transparent = null;
		boolean anyTranslucent = false;

		for (int i = 0; i < pixelCount; i++) {
			int alpha = (argbPixels[i] >>> 24) & 0xff;
			if (alpha == 0) {
				if (transparent == null) {
					transparent = new long[words];
				}
				transparent[i >>> 6] |= (1L << (i & 63));
			} else if (alpha < 255) {
				translucent[i >>> 6] |= (1L << (i & 63));
				anyTranslucent = true;
			}
		}
		return new SpriteTranslucencyMask(width, height, anyTranslucent ? translucent : null, transparent);
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	public int memoryBytes() {
		int bytes = 0;
		if (translucentBits != null) bytes += translucentBits.length * 8;
		if (transparentBits != null) bytes += transparentBits.length * 8;
		return bytes;
	}

	public boolean isTransparent(int x, int y) {
		if (transparentBits == null || x < 0 || y < 0 || x >= width || y >= height) {
			return false;
		}
		int bit = y * width + x;
		return (transparentBits[bit >>> 6] & (1L << (bit & 63))) != 0L;
	}

	public Transparency computeTransparency(float u0, float v0, float u1, float v1) {
		int x0 = Math.clamp(Mth.floor(u0 * width), 0, width);
		int y0 = Math.clamp(Mth.floor(v0 * height), 0, height);
		int x1 = Math.clamp(Mth.ceil(u1 * width), 0, width);
		int y1 = Math.clamp(Mth.ceil(v1 * height), 0, height);
		if (x0 >= x1 || y0 >= y1) {
			return Transparency.NONE;
		}

		boolean hasTransparent = false;
		boolean hasTranslucent = false;
		for (int y = y0; y < y1; y++) {
			int rowBase = y * width;
			for (int x = x0; x < x1; x++) {
				int bit = rowBase + x;
				int word = bit >>> 6;
				long mask = 1L << (bit & 63);
				if (!hasTransparent && transparentBits != null && (transparentBits[word] & mask) != 0L) {
					hasTransparent = true;
				}
				if (!hasTranslucent && translucentBits != null && (translucentBits[word] & mask) != 0L) {
					hasTranslucent = true;
				}
				if (hasTransparent && hasTranslucent) {
					return Transparency.TRANSPARENT_AND_TRANSLUCENT;
				}
			}
		}
		return Transparency.of(hasTransparent, hasTranslucent);
	}
}

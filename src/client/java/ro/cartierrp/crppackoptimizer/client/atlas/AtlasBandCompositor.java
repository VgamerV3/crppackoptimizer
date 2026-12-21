package ro.cartierrp.crppackoptimizer.client.atlas;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Composites non-animated atlas sprites into a reusable horizontal band-strip
 * RGBA8 buffer with bit-exact NEAREST sampling and clamp-to-edge padding copy.
 *
 * <p>Eliminates per-sprite temporary GL textures, FBO blit passes, and driver
 * error-check stalls during {@code TextureAtlas.uploadInitialContents()}.</p>
 */
public final class AtlasBandCompositor {
	public static final int DEFAULT_BAND_BYTES = 8 * 1024 * 1024;
	public static final int BYTES_PER_PIXEL = 4;

	private AtlasBandCompositor() {}

	/** Computes how many atlas rows fit in {@code maxBandBytes} for a given mip width. */
	public static int bandHeightFor(int mipWidth, int mipHeight, int maxBandBytes) {
		if (mipWidth <= 0 || mipHeight <= 0) {
			return 0;
		}
		long rowBytes = (long) mipWidth * BYTES_PER_PIXEL;
		int rows = (int) Math.max(1L, maxBandBytes / rowBytes);
		return Math.min(mipHeight, rows);
	}

	/**
	 * Copies one sprite's visible slice overlapping {@code [bandY, bandY + bandH)}
	 * into {@code bandAddr}, including clamp-to-edge border replication when
	 * {@code pad > 0}.
	 *
	 * @param bandAddr  destination RGBA8 band address (row stride = {@code atlasWidth * 4})
	 * @param atlasWidth width of the atlas at this mip level
	 * @param bandY     starting Y row of the band in the atlas
	 * @param bandH     number of rows in the band
	 * @param srcAddr   source sprite RGBA8 address (row stride = {@code srcWidth * 4})
	 * @param srcWidth  source sprite width at this mip level
	 * @param srcHeight source sprite height at this mip level
	 * @param dstX      padded sprite top-left X in the atlas at this mip level
	 * @param dstY      padded sprite top-left Y in the atlas at this mip level
	 * @param pad       border padding in texels at this mip level (>= 0)
	 */
	public static void compositeSpriteIntoBand(
		long bandAddr,
		int atlasWidth,
		int bandY,
		int bandH,
		long srcAddr,
		int srcWidth,
		int srcHeight,
		int dstX,
		int dstY,
		int pad
	) {
		if (srcWidth <= 0 || srcHeight <= 0 || atlasWidth <= 0 || bandH <= 0) {
			return;
		}
		int paddedW = srcWidth + (pad << 1);
		int paddedH = srcHeight + (pad << 1);

		int overlapY0 = Math.max(dstY, bandY);
		int overlapY1 = Math.min(dstY + paddedH, bandY + bandH);
		if (overlapY0 >= overlapY1) {
			return;
		}

		int overlapX0 = Math.max(dstX, 0);
		int overlapX1 = Math.min(dstX + paddedW, atlasWidth);
		if (overlapX0 >= overlapX1) {
			return;
		}

		long atlasRowStride = (long) atlasWidth * BYTES_PER_PIXEL;
		long srcRowStride = (long) srcWidth * BYTES_PER_PIXEL;

		// Fast path: no clipping on X and no padding.
		if (pad == 0 && overlapX0 == dstX && overlapX1 == dstX + srcWidth) {
			long copyBytes = (long) srcWidth * BYTES_PER_PIXEL;
			long dstBaseX = (long) dstX * BYTES_PER_PIXEL;
			for (int ay = overlapY0; ay < overlapY1; ay++) {
				int sy = ay - dstY;
				long srcRow = srcAddr + (long) sy * srcRowStride;
				long dstRow = bandAddr + (long) (ay - bandY) * atlasRowStride + dstBaseX;
				MemoryUtil.memCopy(srcRow, dstRow, copyBytes);
			}
			return;
		}

		// General path with clamp-to-edge padding and safe bounds clipping.
		int coreStartX = Math.max(overlapX0, dstX + pad);
		int coreEndX = Math.min(overlapX1, dstX + pad + srcWidth);
		int coreCount = Math.max(0, coreEndX - coreStartX);
		int coreSrcStartX = coreStartX - (dstX + pad);

		for (int ay = overlapY0; ay < overlapY1; ay++) {
			int localY = ay - dstY;
			int sy = Math.clamp(localY - pad, 0, srcHeight - 1);
			long srcRow = srcAddr + (long) sy * srcRowStride;
			long dstRow = bandAddr + (long) (ay - bandY) * atlasRowStride;

			// Left clamped border
			if (overlapX0 < coreStartX) {
				int leftPixel = MemoryUtil.memGetInt(srcRow);
				for (int ax = overlapX0; ax < coreStartX; ax++) {
					MemoryUtil.memPutInt(dstRow + (long) ax * BYTES_PER_PIXEL, leftPixel);
				}
			}

			// Interior exact row copy
			if (coreCount > 0) {
				MemoryUtil.memCopy(
					srcRow + (long) coreSrcStartX * BYTES_PER_PIXEL,
					dstRow + (long) coreStartX * BYTES_PER_PIXEL,
					(long) coreCount * BYTES_PER_PIXEL
				);
			}

			// Right clamped border
			if (coreEndX < overlapX1) {
				int rightPixel = MemoryUtil.memGetInt(srcRow + (long) (srcWidth - 1) * BYTES_PER_PIXEL);
				for (int ax = coreEndX; ax < overlapX1; ax++) {
					MemoryUtil.memPutInt(dstRow + (long) ax * BYTES_PER_PIXEL, rightPixel);
				}
			}
		}
	}

	/** ByteBuffer overload convenient for unit tests and heap-free callers. */
	public static void compositeSpriteIntoBand(
		ByteBuffer bandBuffer,
		int atlasWidth,
		int bandY,
		int bandH,
		ByteBuffer srcBuffer,
		int srcWidth,
		int srcHeight,
		int dstX,
		int dstY,
		int pad
	) {
		compositeSpriteIntoBand(
			MemoryUtil.memAddress(bandBuffer),
			atlasWidth,
			bandY,
			bandH,
			MemoryUtil.memAddress(srcBuffer),
			srcWidth,
			srcHeight,
			dstX,
			dstY,
			pad
		);
	}
}

package ro.cartierrp.crppackoptimizer.client.atlas;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.ReportedException;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.StitcherException;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/** Original-stitch atlas recovery with bounded, identity-owned replacements. */
public final class AtlasRetry {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final AtomicBoolean CAP_UNAVAILABLE_LOGGED = new AtomicBoolean();
	private static final AtomicBoolean RETRY_UNAVAILABLE_LOGGED = new AtomicBoolean();

	@FunctionalInterface
	public interface OriginalStitch {
		SpriteLoader.Preparations stitch(List<SpriteContents> sprites, int mipLevel, Executor executor);
	}

	public static SpriteLoader.Preparations stitch(
		Identifier atlas,
		List<SpriteContents> initial,
		int mipLevel,
		Executor executor,
		OriginalStitch original,
		SpriteMetadataCache.AtlasState state
	) {
		List<SpriteContents> current = initial;
		int recoveryAttempts = 0;
		try {
			while (true) {
				state.recordAttempt();
				try {
					SpriteLoader.Preparations result = original.stitch(current, mipLevel, executor);
					return result;
				} catch (RuntimeException failure) {
					if (!isExactStitchFailure(failure)) {
						throw failure;
					}
					if (recoveryAttempts >= state.plan().atlasRetryMaxAttempts()) {
						throw failure;
					}
					List<SpriteContents> recovered = halveLargestTier(current, state);
					if (recovered == null) {
						throw failure;
					}
					recoveryAttempts++;
					current = recovered;
				}
			}
		} catch (RuntimeException | Error failure) {
			SpriteMetadataCache.fail(state, current);
			throw failure;
		}
	}

	public static boolean isExactStitchFailure(Throwable failure) {
		if (failure instanceof StitcherException) {
			return failure.getClass() == StitcherException.class;
		}
		if (!(failure instanceof ReportedException reported)) {
			return false;
		}
		Throwable cause = reported.getCause();
		return cause != null && cause.getClass() == StitcherException.class;
	}

	static boolean mayAttemptRecovery(int recoveryAttempts, int maxAttempts, boolean replacementCreated) {
		return replacementCreated && recoveryAttempts < Math.max(1, maxAttempts);
	}

	/** CRP: sprites whose longest side is below this are never halved (HUD, icons, small UI). */
	static final int MIN_HALVED_SIDE = 32;

	private static List<SpriteContents> halveLargestTier(
		List<SpriteContents> input,
		SpriteMetadataCache.AtlasState state
	) {
		// CRP: one size tier per attempt, largest first, instead of halving every sprite at once.
		int tier = 0;
		for (SpriteContents contents : input) {
			int side = halvableSide(SpriteMetadataCache.recordFor(state, contents));
			if (side > tier) tier = side;
		}
		tier = Integer.highestOneBit(tier); // power-of-two tiers: 1024+, 512+, 256+ ... (odd sizes join their tier)
		if (tier < MIN_HALVED_SIDE) {
			return null;
		}
		List<SpriteContents> out = new ArrayList<>(input.size());
		IdentityHashMap<SpriteContents, SpriteContents> replacements = new IdentityHashMap<>();
		int changed = 0;
		for (SpriteContents original : input) {
			SpriteContents replacement = replacements.get(original);
			if (replacement == null) {
				replacement = halvableSide(SpriteMetadataCache.recordFor(state, original)) >= tier
					? halveOne(original, state) : original;
				if (replacement != original) {
					replacements.put(original, replacement);
					// Release the replaced off-heap NativeImage immediately so peak memory stays bounded.
					closeReplaced(state, original);
					changed++;
				}
			}
			out.add(replacement);
		}
		if (changed == 0) {
			return null;
		}

		LOGGER.warn("CRPPackOptimizer atlas {} too big for this GPU: halved {}/{} sprites of {} px and more", state.atlas(), changed, input.size(), tier);
		return out;
	}

	private static SpriteContents halveOne(SpriteContents original, SpriteMetadataCache.AtlasState state) {
		SpriteMetadataCache.SpriteRecord record = SpriteMetadataCache.recordFor(state, original);
		if (record == null) {
			return original;
		}
		NativeImage source = record.image();
		FrameSize frame = record.frameSize();
		int width;
		int height;
		try {
			width = source.getWidth();
			height = source.getHeight();
		} catch (Throwable failure) {
			return original;
		}
		if (width < 2 || height < 2 || (width & 1) != 0 || (height & 1) != 0
			|| frame.width() < 2 || frame.height() < 2
			|| (frame.width() & 1) != 0 || (frame.height() & 1) != 0) {
			return original;
		}

		NativeImage scaled;
		try {
			scaled = halveImage(source);
		} catch (Throwable failure) {
			LOGGER.warn("CRPPackOptimizer atlas {} retry resize failed", state.atlas(), failure);
			return original;
		}

		FrameSize newFrame = new FrameSize(frame.width() / 2, frame.height() / 2);
		SpriteContents replacement;
		try {
			replacement = new SpriteContents(
				record.sprite(),
				newFrame,
				scaled,
				record.animation(),
				record.additional(),
				record.texture()
			);
		} catch (RuntimeException | Error failure) {
			try {
				scaled.close();
			} catch (Throwable ignored) {
				// Preserve the constructor failure.
			}
			LOGGER.warn("CRPPackOptimizer atlas {} retry construction failed", state.atlas(), failure);
			return original;
		}

		SpriteMetadataCache.SpriteRecord replacementRecord = new SpriteMetadataCache.SpriteRecord(
			record.sprite(),
			scaled,
			newFrame,
			record.animation(),
			record.additional(),
			record.texture()
		);
		if (!SpriteMetadataCache.replace(state, original, replacement, replacementRecord)) {
			try {
				replacement.close();
			} catch (Throwable ignored) {
				// Preserve the original ownership decision.
			}
			return original;
		}
		return replacement;
	}

	/** Longest side of a sprite the retry may halve, or 0 when it must stay as is. */
	static int halvableSide(SpriteMetadataCache.SpriteRecord record) {
		if (record == null) return 0;
		FrameSize frame = record.frameSize();
		int width;
		int height;
		try {
			width = record.image().getWidth();
			height = record.image().getHeight();
		} catch (Throwable failure) {
			return 0;
		}
		return halvableSide(width, height, frame.width(), frame.height());
	}

	static int halvableSide(int width, int height, int frameWidth, int frameHeight) {
		boolean even = width >= 2 && height >= 2 && (width & 1) == 0 && (height & 1) == 0
			&& frameWidth >= 2 && frameHeight >= 2 && (frameWidth & 1) == 0 && (frameHeight & 1) == 0;
		return even ? Math.max(frameWidth, frameHeight) : 0;
	}

	/**
	 * Half-size copy preserving exact source texels for every RGBA sprite.
	 * Never averages channels, so vehicle blue-LSB paint masks, crpuis alpha == 4 markers,
	 * and alpha 252..254 shader flags never smear, while thin opaque/translucent UV edges stay visible.
	 */
	static NativeImage halveImage(NativeImage source) {
		int width = source.getWidth() / 2;
		int height = source.getHeight() / 2;
		if (source.format() != NativeImage.Format.RGBA) {
			return SpriteResize.resize(source, width, height);
		}
		NativeImage scaled = new NativeImage(width, height, false);
		try {
			for (int y = 0; y < height; y++) {
				int sy = y * 2;
				for (int x = 0; x < width; x++) {
					int sx = x * 2;
					int p00 = source.getPixel(sx, sy);
					int p10 = source.getPixel(sx + 1, sy);
					int p01 = source.getPixel(sx, sy + 1);
					int p11 = source.getPixel(sx + 1, sy + 1);
					scaled.setPixel(x, y, selectExactTexel(p00, p10, p01, p11));
				}
			}
			return scaled;
		} catch (Throwable failure) {
			scaled.close();
			throw failure;
		}
	}

	/**
	 * Picks one untouched ARGB texel from a 2x2 block:
	 * 1. Shader marker alpha (alpha == 4 or 252..254) wins over non-marker texels.
	 * 2. Otherwise highest alpha wins so thin visible edges never drop to transparent.
	 * 3. Among tied top-alpha texels, majority blue LSB (vehicle paint mask) wins,
	 *    breaking ties by closest RGB to the candidate mean.
	 */
	static int selectExactTexel(int p00, int p10, int p01, int p11) {
		if (p00 == p10 && p00 == p01 && p00 == p11) {
			return p00;
		}
		int[] block = {p00, p10, p01, p11};

		// Priority 1: preserve exact shader alpha markers (crpuis alpha == 4, alpha 252..254).
		int markerMask = 0;
		for (int i = 0; i < 4; i++) {
			if (isShaderAlphaFlag(block[i] >>> 24)) {
				markerMask |= 1 << i;
			}
		}
		if (markerMask != 0) {
			return pickRepresentative(block, markerMask);
		}

		// Priority 2: preserve visibility by keeping highest-alpha texels in the 2x2 block.
		int maxAlpha = 0;
		for (int i = 0; i < 4; i++) {
			int alpha = block[i] >>> 24;
			if (alpha > maxAlpha) maxAlpha = alpha;
		}
		if (maxAlpha == 0) {
			return p00;
		}
		int visibleMask = 0;
		int oddBlueMask = 0;
		int evenBlueMask = 0;
		int oddCount = 0;
		int evenCount = 0;
		for (int i = 0; i < 4; i++) {
			if ((block[i] >>> 24) == maxAlpha) {
				int bit = 1 << i;
				visibleMask |= bit;
				if ((block[i] & 1) != 0) {
					oddBlueMask |= bit;
					oddCount++;
				} else {
					evenBlueMask |= bit;
					evenCount++;
				}
			}
		}

		// Priority 3: keep majority blue-LSB parity among tied top-alpha texels.
		int candidateMask = visibleMask;
		if (oddCount > evenCount) {
			candidateMask = oddBlueMask;
		} else if (evenCount > oddCount) {
			candidateMask = evenBlueMask;
		}
		return pickRepresentative(block, candidateMask);
	}

	private static int pickRepresentative(int[] block, int mask) {
		if (Integer.bitCount(mask) == 1) {
			return block[Integer.numberOfTrailingZeros(mask)];
		}
		int sumR = 0, sumG = 0, sumB = 0, count = 0;
		for (int i = 0; i < 4; i++) {
			if ((mask & (1 << i)) == 0) continue;
			int px = block[i];
			sumR += (px >>> 16) & 0xFF;
			sumG += (px >>> 8) & 0xFF;
			sumB += px & 0xFF;
			count++;
		}
		int best = 0;
		long bestDist = Long.MAX_VALUE;
		for (int i = 0; i < 4; i++) {
			if ((mask & (1 << i)) == 0) continue;
			int px = block[i];
			long dr = ((long) ((px >>> 16) & 0xFF) * count) - sumR;
			long dg = ((long) ((px >>> 8) & 0xFF) * count) - sumG;
			long db = ((long) (px & 0xFF) * count) - sumB;
			long dist = dr * dr + dg * dg + db * db;
			if (dist < bestDist) {
				bestDist = dist;
				best = px;
			}
		}
		return best;
	}

	static boolean isShaderAlphaFlag(int alpha) {
		return alpha == 4 || (alpha >= 252 && alpha <= 254);
	}

	static boolean hasShaderAlphaFlags(NativeImage image) {
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				if (isShaderAlphaFlag(image.getPixel(x, y) >>> 24)) return true;
			}
		}
		return false;
	}

	private static void closeReplaced(SpriteMetadataCache.AtlasState state, SpriteContents original) {
		state.closeReplaced(original);
	}

	public static void logCapUnavailable(Identifier atlas) {
		if (CAP_UNAVAILABLE_LOGGED.compareAndSet(false, true)) {
			LOGGER.warn(
				"CRPPackOptimizer mc26 atlas cap remains on the ORIGINAL path for {}; "
					+ "the loader and third-party sprite hooks stay authoritative. "
					+ "Stitch retry is available only when explicitly enabled and uses original contents",
				atlas
			);
		}
	}

	public static void logRetryUnavailable(Identifier atlas) {
		if (RETRY_UNAVAILABLE_LOGGED.compareAndSet(false, true)) {
			LOGGER.warn(
				"CRPPackOptimizer mc26 atlas retry remains on the ORIGINAL path for {}; "
					+ "the call-scoped state association was unavailable, so no cap or retry wrapper was installed",
				atlas
			);
		}
	}

	private AtlasRetry() {}
}

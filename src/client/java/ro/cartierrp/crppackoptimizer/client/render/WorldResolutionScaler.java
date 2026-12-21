package ro.cartierrp.crppackoptimizer.client.render;

import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Locale;

/**
 * Manages 3D internal resolution scaling with dynamic EMA auto-scaling,
 * CartierRP resolution floors, and automatic native snap for UI/menu passes.
 */
public final class WorldResolutionScaler {
	public static final float MIN_SCALE = 0.50f;
	public static final float MAX_SCALE = 1.00f;
	public static final float AUTO_MODE_SENTINEL = -1.0f;

	public static final int MIN_WIDTH_BASE = 256;
	public static final int MIN_HEIGHT_BASE = 272;
	public static final int MIN_WIDTH_REALISM = 544;

	private static final float STEP = 0.05f;
	private static final double EMA_ALPHA = 0.10;
	private static final int DOWN_HYSTERESIS_FRAMES = 20;
	private static final int UP_HYSTERESIS_FRAMES = 60;

	private static float autoScale = MAX_SCALE;
	private static double emaFrameMs = 16.67;
	private static int slowFrameStreak = 0;
	private static int fastFrameStreak = 0;
	private static long lastFrameNs = 0L;

	public record ScaledSize(int width, int height, boolean scaled) {}

	public static float parseConfiguredScale(String raw) {
		if (raw == null || raw.isBlank()) {
			return MAX_SCALE;
		}
		String trimmed = raw.trim().toLowerCase(Locale.ROOT);
		if ("auto".equals(trimmed) || "dynamic".equals(trimmed)) {
			return AUTO_MODE_SENTINEL;
		}
		try {
			float parsed = Float.parseFloat(trimmed);
			if (!Float.isFinite(parsed)) {
				return MAX_SCALE;
			}
			if (parsed > 1.0f && parsed <= 100.0f) {
				parsed = parsed / 100.0f;
			}
			return Math.max(MIN_SCALE, Math.min(MAX_SCALE, parsed));
		} catch (NumberFormatException ignored) {
			return MAX_SCALE;
		}
	}

	public static float recordFrameAndUpdateAuto(long nowNs, int targetFps) {
		long prev = lastFrameNs;
		lastFrameNs = nowNs;
		if (prev == 0L || nowNs <= prev) {
			return autoScale;
		}
		double frameMs = (nowNs - prev) / 1_000_000.0;
		return updateAutoScaleWithFrameMs(frameMs, targetFps);
	}

	public static float updateAutoScaleWithFrameMs(double frameMs, int targetFps) {
		double clampedMs = Math.max(1.0, Math.min(250.0, frameMs));
		emaFrameMs = emaFrameMs * (1.0 - EMA_ALPHA) + clampedMs * EMA_ALPHA;
		double targetMs = 1000.0 / Math.max(15, targetFps);

		if (emaFrameMs > targetMs * 1.15) {
			slowFrameStreak++;
			fastFrameStreak = 0;
			if (slowFrameStreak >= DOWN_HYSTERESIS_FRAMES && autoScale > MIN_SCALE) {
				autoScale = roundStep(Math.max(MIN_SCALE, autoScale - STEP));
				slowFrameStreak = 0;
			}
		} else if (emaFrameMs < targetMs * 0.78) {
			fastFrameStreak++;
			slowFrameStreak = 0;
			if (fastFrameStreak >= UP_HYSTERESIS_FRAMES && autoScale < MAX_SCALE) {
				autoScale = roundStep(Math.min(MAX_SCALE, autoScale + STEP));
				fastFrameStreak = 0;
			}
		} else {
			slowFrameStreak = Math.max(0, slowFrameStreak - 1);
			fastFrameStreak = Math.max(0, fastFrameStreak - 1);
		}
		return autoScale;
	}

	public static ScaledSize resolveTargetSize(
		String configMode,
		long gameTime,
		List<Identifier> requestedPostEffects,
		boolean realismActive,
		int winW,
		int winH
	) {
		if (winW <= 0 || winH <= 0) {
			return new ScaledSize(Math.max(1, winW), Math.max(1, winH), false);
		}
		float configured = parseConfiguredScale(configMode);
		float scale = configured < 0.0f ? autoScale : configured;
		if (scale >= 0.995f) {
			return new ScaledSize(winW, winH, false);
		}
		if (mustSnapToNative(gameTime, requestedPostEffects)) {
			return new ScaledSize(winW, winH, false);
		}
		int minW = realismActive ? MIN_WIDTH_REALISM : MIN_WIDTH_BASE;
		int minH = MIN_HEIGHT_BASE;
		if (winW <= minW || winH <= minH) {
			return new ScaledSize(winW, winH, false);
		}
		int scaledW = Math.max(minW, Math.min(winW, Math.round(winW * scale)));
		int scaledH = Math.max(minH, Math.min(winH, Math.round(winH * scale)));
		// Keep even dimensions for clean hardware blits.
		if (scaledW < winW && (scaledW & 1) != 0) scaledW = Math.min(winW, scaledW + 1);
		if (scaledH < winH && (scaledH & 1) != 0) scaledH = Math.min(winH, scaledH + 1);
		boolean isScaled = scaledW < winW || scaledH < winH;
		return new ScaledSize(scaledW, scaledH, isScaled);
	}

	public static boolean mustSnapToNative(long gameTime, List<Identifier> requestedPostEffects) {
		if (gameTime < 0L) {
			return true;
		}
		if (requestedPostEffects != null) {
			for (int i = 0; i < requestedPostEffects.size(); i++) {
				Identifier id = requestedPostEffects.get(i);
				if (id != null && "crpuis".equals(id.getNamespace())) {
					return true;
				}
			}
		}
		return false;
	}

	public static boolean isDeadAnimationPostPass(Identifier chainId, String passName, boolean realismActive) {
		if (realismActive || passName == null) {
			return false;
		}
		boolean isAnimChain = chainId != null && "crpanimations".equals(chainId.getNamespace());
		boolean isAnimPass = passName.contains("crpanimations");
		if (!isAnimChain && !isAnimPass) {
			return false;
		}
		return passName.contains("body_mark") || passName.contains("state_copy");
	}

	public static float currentAutoScale() {
		return autoScale;
	}

	public static void resetForTests() {
		autoScale = MAX_SCALE;
		emaFrameMs = 16.67;
		slowFrameStreak = 0;
		fastFrameStreak = 0;
		lastFrameNs = 0L;
	}

	private static float roundStep(float value) {
		return Math.round(value * 20.0f) / 20.0f;
	}

	private WorldResolutionScaler() {}
}

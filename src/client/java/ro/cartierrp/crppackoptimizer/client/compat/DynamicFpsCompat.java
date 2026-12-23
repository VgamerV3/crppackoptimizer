package ro.cartierrp.crppackoptimizer.client.compat;

import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Suppresses Dynamic FPS background throttling and graphics-state downgrades
 * in-memory while Streamer Mode is enabled, without modifying {@code dynamic_fps.json}.
 *
 * <p>Verified against Dynamic FPS 3.11.11+minecraft-26.3.0:
 * setting {@code dynamic_fps.impl.DynamicFPSMod#isKeybindDisabled = true} and calling
 * {@code onStatusChanged(true)} forces {@code PowerState.FOCUSED} and
 * {@code Config.ACTIVE}, preventing unfocused/hovered/invisible/abandoned FPS caps,
 * vsync overrides, and {@code GraphicsState.MINIMAL} hiding.</p>
 */
public final class DynamicFpsCompat {
	private static final String DEFAULT_TARGET_CLASS = "dynamic_fps.impl.DynamicFPSMod";

	private static volatile boolean initialized;
	private static volatile boolean available;
	private static volatile Field disabledField;
	private static volatile Method statusChangedMethod;

	private static volatile boolean suppressing;
	private static volatile boolean savedPreviousDisabled;

	private DynamicFpsCompat() {}

	public static synchronized void apply(boolean streamerModeEnabled) {
		ensureResolved(DEFAULT_TARGET_CLASS);
		if (!available) {
			return;
		}
		applyResolved(streamerModeEnabled);
	}

	public static void ensureSuppressedIfEnabled() {
		if (!FeatureFlags.streamerModeEnabled()) {
			return;
		}
		if (!initialized) {
			apply(true);
			return;
		}
		if (!available) {
			return;
		}
		try {
			if (!disabledField.getBoolean(null)) {
				apply(true);
			}
		} catch (ReflectiveOperationException | LinkageError ignored) {
			// Best-effort runtime check; leave dynamic-fps untouched if it changed shape.
		}
	}

	static synchronized void applyForTest(String className, boolean streamerModeEnabled) {
		resetForTest();
		ensureResolved(className);
		if (available) {
			applyResolved(streamerModeEnabled);
		}
	}

	static synchronized void applySameTargetForTest(boolean streamerModeEnabled) {
		if (available) {
			applyResolved(streamerModeEnabled);
		}
	}

	static synchronized void resetForTest() {
		initialized = false;
		available = false;
		disabledField = null;
		statusChangedMethod = null;
		suppressing = false;
		savedPreviousDisabled = false;
	}

	static boolean isSuppressing() {
		return suppressing;
	}

	static boolean isAvailable() {
		return available;
	}

	private static void ensureResolved(String className) {
		if (initialized) {
			return;
		}
		initialized = true;
		try {
			Class<?> modClass = Class.forName(className, false, DynamicFpsCompat.class.getClassLoader());
			Field field = modClass.getDeclaredField("isKeybindDisabled");
			field.setAccessible(true);
			Method method = modClass.getDeclaredMethod("onStatusChanged", boolean.class);
			method.setAccessible(true);
			disabledField = field;
			statusChangedMethod = method;
			available = true;
		} catch (ClassNotFoundException ignored) {
			available = false;
		} catch (ReflectiveOperationException | LinkageError error) {
			available = false;
			PackForge.LOGGER.warn("CRPPackOptimizer Streamer Mode: Dynamic FPS API incompatible; skipping suppression", error);
		}
	}

	private static void applyResolved(boolean streamerModeEnabled) {
		try {
			if (streamerModeEnabled) {
				boolean current = disabledField.getBoolean(null);
				if (!suppressing) {
					savedPreviousDisabled = current;
					suppressing = true;
				}
				if (!current) {
					disabledField.setBoolean(null, true);
					statusChangedMethod.invoke(null, Boolean.TRUE);
					PackForge.LOGGER.info("CRPPackOptimizer Streamer Mode: suppressed Dynamic FPS throttling in-memory");
				}
			} else if (suppressing) {
				boolean restore = savedPreviousDisabled;
				suppressing = false;
				savedPreviousDisabled = false;
				if (disabledField.getBoolean(null) != restore) {
					disabledField.setBoolean(null, restore);
					statusChangedMethod.invoke(null, Boolean.TRUE);
					PackForge.LOGGER.info("CRPPackOptimizer Streamer Mode: restored Dynamic FPS throttling state (disabled={})", restore);
				}
			}
		} catch (ReflectiveOperationException | LinkageError error) {
			PackForge.LOGGER.warn("CRPPackOptimizer Streamer Mode: failed to sync Dynamic FPS state", error);
		}
	}
}

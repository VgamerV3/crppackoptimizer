package ro.cartierrp.crppackoptimizer.client.compat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.config.PackForgeConfig;
import ro.cartierrp.crppackoptimizer.platform.PackForgePlatform;
import ro.cartierrp.crppackoptimizer.platform.PackForgeServices;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class StreamerModeConfigAndCompatTest {
	public static final class FakeDynamicFpsMod {
		private static boolean isKeybindDisabled = false;
		private static int statusChangedCalls = 0;

		public static void onStatusChanged(boolean userActivity) {
			if (userActivity) {
				statusChangedCalls++;
			}
		}

		static void reset(boolean disabled) {
			isKeybindDisabled = disabled;
			statusChangedCalls = 0;
		}
	}

	@TempDir
	Path tempDir;

	@AfterEach
	void tearDown() {
		DynamicFpsCompat.resetForTest();
		PackForgeConfig.registerStreamerModeListener(null);
	}

	@Test
	void streamerModeDefaultsOffPreservesExistingConfigAndPersistsAtomically() throws Exception {
		PackForgeServices.init(new TestPlatform(tempDir));
		Path configFile = tempDir.resolve("crppackoptimizer.json");
		Files.writeString(configFile, """
			{
			  "configVersion": 15,
			  "reloadOptimizerEnabled": true
			}
			""");

		PackForgeConfig.load();
		assertFalse(PackForgeConfig.get().streamerMode);
		assertFalse(FeatureFlags.streamerModeEnabled());

		AtomicInteger notified = new AtomicInteger();
		PackForgeConfig.registerStreamerModeListener(enabled -> notified.set(enabled ? 1 : 2));

		PackForgeConfig.SaveResult result = PackForgeConfig.setStreamerMode(true);
		assertTrue(result.successful(), result.errorMessage());
		assertTrue(FeatureFlags.streamerModeEnabled());
		assertEquals(1, notified.get());
		assertTrue(Files.readString(configFile).contains("\"streamerMode\": true"));

		PackForgeConfig.Cfg copied = PackForgeConfig.copyOf(PackForgeConfig.get());
		assertTrue(copied.streamerMode);

		// Reloading from disk preserves streamerMode=true.
		PackForgeConfig.load();
		assertTrue(FeatureFlags.streamerModeEnabled());

		assertTrue(PackForgeConfig.setStreamerMode(false).successful());
		assertFalse(FeatureFlags.streamerModeEnabled());
		assertEquals(2, notified.get());
		assertTrue(Files.readString(configFile).contains("\"streamerMode\": false"));
	}

	@Test
	void dynamicFpsCompatSuppressesAndRestoresPreviousStateWithoutClobberingUserToggle() {
		FakeDynamicFpsMod.reset(false);
		DynamicFpsCompat.applyForTest(FakeDynamicFpsMod.class.getName(), true);
		assertTrue(DynamicFpsCompat.isAvailable());
		assertTrue(DynamicFpsCompat.isSuppressing());
		assertTrue(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(1, FakeDynamicFpsMod.statusChangedCalls);

		// Turning Streamer Mode OFF restores original false state.
		DynamicFpsCompat.applySameTargetForTest(false);
		assertFalse(DynamicFpsCompat.isSuppressing());
		assertFalse(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(2, FakeDynamicFpsMod.statusChangedCalls);

		// If the user had manually disabled Dynamic FPS beforehand, turning Streamer Mode OFF preserves true.
		FakeDynamicFpsMod.reset(true);
		DynamicFpsCompat.applyForTest(FakeDynamicFpsMod.class.getName(), true);
		assertTrue(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(0, FakeDynamicFpsMod.statusChangedCalls);

		DynamicFpsCompat.applySameTargetForTest(false);
		assertTrue(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(0, FakeDynamicFpsMod.statusChangedCalls);
	}

	private record TestPlatform(Path configDirectory) implements PackForgePlatform {
		@Override public String loaderName() { return "test"; }
		@Override public boolean isModLoaded(String modId) { return false; }
		@Override public Path gameDirectory() { return configDirectory; }
		@Override public boolean isDevelopmentEnvironment() { return true; }
		@Override public Executor backgroundExecutor() { return Runnable::run; }
		@Override public void logPlatformInfo() {}
	}
}

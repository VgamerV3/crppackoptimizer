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

		static void reset() {
			isKeybindDisabled = false;
			statusChangedCalls = 0;
		}
	}

	public static final class FakeDynamicFpsConfig {
		public static final FakeDynamicFpsConfig INSTANCE = new FakeDynamicFpsConfig();
		private boolean enabled = true;
		private int saveCalls = 0;

		public boolean enabled() {
			return enabled;
		}

		public void setEnabled(boolean value) {
			enabled = value;
		}

		public void save() {
			saveCalls++;
		}

		void reset(boolean value) {
			enabled = value;
			saveCalls = 0;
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
	void dynamicFpsCompatSuppressesSilentlyViaConfigWithoutSettingKeybindDisabledOrSaving() {
		FakeDynamicFpsMod.reset();
		FakeDynamicFpsConfig.INSTANCE.reset(true);
		DynamicFpsCompat.applyForTest(FakeDynamicFpsMod.class.getName(), FakeDynamicFpsConfig.class.getName(), true);
		assertTrue(DynamicFpsCompat.isAvailable());
		assertTrue(DynamicFpsCompat.isSuppressing());
		assertFalse(FakeDynamicFpsConfig.INSTANCE.enabled());
		assertFalse(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(0, FakeDynamicFpsConfig.INSTANCE.saveCalls);
		assertEquals(1, FakeDynamicFpsMod.statusChangedCalls);

		// Calling again while already disabled is a no-op.
		DynamicFpsCompat.applySameTargetForTest(true);
		assertEquals(1, FakeDynamicFpsMod.statusChangedCalls);

		// Turning Streamer Mode OFF restores original enabled=true state.
		DynamicFpsCompat.applySameTargetForTest(false);
		assertFalse(DynamicFpsCompat.isSuppressing());
		assertTrue(FakeDynamicFpsConfig.INSTANCE.enabled());
		assertFalse(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(0, FakeDynamicFpsConfig.INSTANCE.saveCalls);
		assertEquals(2, FakeDynamicFpsMod.statusChangedCalls);

		// If the user had manually disabled Dynamic FPS in config beforehand, turning Streamer Mode OFF preserves false.
		FakeDynamicFpsMod.reset();
		FakeDynamicFpsConfig.INSTANCE.reset(false);
		DynamicFpsCompat.applyForTest(FakeDynamicFpsMod.class.getName(), FakeDynamicFpsConfig.class.getName(), true);
		assertFalse(FakeDynamicFpsConfig.INSTANCE.enabled());
		assertFalse(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(0, FakeDynamicFpsMod.statusChangedCalls);

		DynamicFpsCompat.applySameTargetForTest(false);
		assertFalse(FakeDynamicFpsConfig.INSTANCE.enabled());
		assertFalse(FakeDynamicFpsMod.isKeybindDisabled);
		assertEquals(0, FakeDynamicFpsConfig.INSTANCE.saveCalls);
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

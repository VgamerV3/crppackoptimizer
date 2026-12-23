package ro.cartierrp.crppackoptimizer.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.platform.PackForgeServices;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

public final class PackForgeConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	// Version 15 changes only the missing atlas-cap default; explicit saved choices remain intact.
	private static final int CURRENT_VERSION = 15;
	private static volatile Cfg INSTANCE;
	private static volatile Consumer<Boolean> STREAMER_MODE_LISTENER = ignored -> {};

	public static final class Cfg {
		public int configVersion = CURRENT_VERSION;
		public boolean reloadOptimizerEnabled = true;
		public boolean resourceReadReuseEnabled = false;
		public int optimizationMemoryMiB = 128;
		public boolean largeAtlasFixerEnabled = true;
		public boolean loaderIndexEnabled = true;
		public boolean loaderZipPoolEnabled = false;
		public boolean loaderTimingsEnabled = false;
		public boolean reloadListenerTimingsEnabled = false;
		public boolean shaderApplyStallDiagnosticsEnabled = false;
		public boolean immediatelyFastFontAtlasCompatEnabled = true;
		public boolean loadingStatusOverlayEnabled = true;
		public boolean loadingScreenFadeOutDisabled = false;
		public boolean reloadSummaryToastEnabled = false;
		public boolean modelUvTransparencyClampEnabled = true;
		public boolean fontReloadDiagnosticsEnabled = false;
		public boolean fontPrepareProviderSelectionEnabled = true;
		public boolean fontBitmapProviderCacheEnabled = false;
		public boolean atlasPhaseTimingsEnabled = false;
		public boolean cpuMipPreparationEnabled = true;
		/** Legacy migration alias. Runtime CPU preparation uses cpuMipPreparationEnabled. */
		public boolean atlasMipParallelEnabled = false;
		public int atlasMipBatchSize = 128;
		public boolean atlasDecodeBatchingEnabled = true;
		public int atlasDecodeBatchSize = 128;
		public boolean modelParseBatchingEnabled = true;
		public int modelParseBatchSize = 64;
		public boolean modelParseTimingEnabled = false;
		public boolean modelAdaptiveBatchingEnabled = false;
		public boolean modelDuplicateParseCacheEnabled = false;
		/** Reserved until a validated atlas-cap implementation is admitted; original sprite dimensions stay preserved. */
		public boolean atlasCapEnabled = false;
		public int atlasCapPx = 256;
		public List<String> atlasExcludeIds = new ArrayList<>(List.of("minecraft:gui"));
		public boolean atlasRetryEnabled = true; // CRP: a too-big atlas falls back instead of failing the reload
		public int atlasRetryMaxAttempts = 10; // CRP: largest sprites first, one size tier per attempt
		public boolean forceDisablePartIIIWithIris = false; // CRP: retry only runs where the reload would fail anyway
		public boolean experimentalAtlasSplit = false;
		public List<String> atlasSplitTargets = new ArrayList<>(List.of("minecraft:items", "minecraft:particles"));
		public int atlasSplitMaxTiers = 1;
		public boolean atlasSplitFallbackToDownscale = true;
		public boolean atlasSplitDisableWithIris = true;
		public boolean atlasSplitDisableWithSodium = false;
		public boolean atlasSplitModelCoherence = true;
		public boolean atlasSplitDiagnostics = false;
		public boolean startupOptimizerEnabled = false;
		public boolean startupTimingsEnabled = false;
		public boolean startupStatusOverlayEnabled = true;
		public boolean startupExecutorTuningEnabled = false;
		public int startupWorkerThreads = 0;
		public int startupThreadPriority = 4;
		public boolean startupSkipWithSmoothBoot = true;
		public boolean startupAsyncDataParsingEnabled = false;
		public boolean startupAsyncClassScanEnabled = false;
		public boolean startupAsyncFontAtlasEnabled = false;
		// Runtime FPS engine and GL 4.0 suite (v1.4.0)
		public String worldResolutionScale = "1.0";
		public boolean worldResolutionLinearFilter = true;
		public int worldResolutionTargetFps = 30;
		public boolean skipDeadPostPassesEnabled = true;
		public boolean renderPearlGl4OptimizationsEnabled = true;
		public boolean hudFrameCacheEnabled = false;
		public int hudFrameCacheInterval = 4;
		public boolean displayEntityCullingEnabled = true;
		public int displayEntityMaxDistance = 48;
		public int displaySlerpThrottleDistance = 24;
		public boolean blockEntityFrustumCullingEnabled = true;
		public boolean particleCapEnabled = true;
		public int lowTierParticleCap = 512;
		public boolean audioChannelCapEnabled = true;
		public int audioChannelCap = 32;
		public boolean chunkUploadBudgetEnabled = true;
		public boolean clientTickOptimizationsEnabled = true;
		public boolean clientChunkSlimmingEnabled = true;
		public boolean nettyFlushCoalescingEnabled = true;
		public boolean crpHandshakeEnabled = true;
		public boolean lowTierChatCapEnabled = true;
		public int lowTierChatHistoryLimit = 50;
		public boolean streamerMode = false;
	}

	public record SaveResult(boolean successful, String errorMessage) {
		private static SaveResult success() {
			return new SaveResult(true, "");
		}

		private static SaveResult failure(IOException exception) {
			String message = exception.getMessage();
			return new SaveResult(false, message == null || message.isBlank() ? exception.getClass().getSimpleName() : message);
		}
	}

	public static Cfg get() {
		Cfg c = INSTANCE;
		return c != null ? c : new Cfg();
	}

	public static boolean isLoaded() {
		return INSTANCE != null;
	}

	public static synchronized void load() {
		Path file = configFile();
		Cfg cfg = new Cfg();
		boolean shouldSave = false;
		boolean writable = true;
		try {
			if (Files.exists(file)) {
				JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
				validateKnownFields(root);
				cfg = GSON.fromJson(root, Cfg.class);
				writable = cfg.configVersion <= CURRENT_VERSION;
				if (writable) {
					shouldSave = applyMissingDefaults(cfg, root);
				} else {
					PackForge.LOGGER.warn("CRPPackOptimizer config version {} is newer than supported {}; preserving file", cfg.configVersion, CURRENT_VERSION);
				}
			} else {
				shouldSave = true;
			}
		} catch (IOException | RuntimeException e) {
			PackForge.LOGGER.error("Failed to load crppackoptimizer config; preserving file and using defaults", e);
			cfg = new Cfg();
			writable = false;
		}
		shouldSave |= sanitize(cfg);
		INSTANCE = cfg;
		if (writable && shouldSave) {
			save();
		}
	}

	public static synchronized void save() {
		Cfg cfg = get();
		sanitize(cfg);
		write(cfg);
	}

	/**
	 * Atomically persists a detached configuration and installs it as the live
	 * configuration only after the write succeeds.
	 */
	public static synchronized SaveResult applyAndSave(Cfg replacement) {
		Cfg candidate = copyOf(replacement);
		sanitize(candidate);
		SaveResult result = write(candidate);
		if (result.successful()) {
			INSTANCE = candidate;
		}
		return result;
	}

	public static void registerStreamerModeListener(Consumer<Boolean> listener) {
		STREAMER_MODE_LISTENER = listener != null ? listener : ignored -> {};
	}

	public static synchronized SaveResult setStreamerMode(boolean enabled) {
		Cfg candidate = copyOf(get());
		candidate.streamerMode = enabled;
		SaveResult result = applyAndSave(candidate);
		if (result.successful()) {
			STREAMER_MODE_LISTENER.accept(enabled);
		}
		return result;
	}

	public static Cfg copyOf(Cfg source) {
		Cfg copy = new Cfg();
		copy.configVersion = source.configVersion;
		copy.reloadOptimizerEnabled = source.reloadOptimizerEnabled;
		copy.resourceReadReuseEnabled = source.resourceReadReuseEnabled;
		copy.optimizationMemoryMiB = source.optimizationMemoryMiB;
		copy.largeAtlasFixerEnabled = source.largeAtlasFixerEnabled;
		copy.loaderIndexEnabled = source.loaderIndexEnabled;
		copy.loaderZipPoolEnabled = source.loaderZipPoolEnabled;
		copy.loaderTimingsEnabled = source.loaderTimingsEnabled;
		copy.reloadListenerTimingsEnabled = source.reloadListenerTimingsEnabled;
		copy.shaderApplyStallDiagnosticsEnabled = source.shaderApplyStallDiagnosticsEnabled;
		copy.immediatelyFastFontAtlasCompatEnabled = source.immediatelyFastFontAtlasCompatEnabled;
		copy.loadingStatusOverlayEnabled = source.loadingStatusOverlayEnabled;
		copy.loadingScreenFadeOutDisabled = source.loadingScreenFadeOutDisabled;
		copy.reloadSummaryToastEnabled = source.reloadSummaryToastEnabled;
		copy.modelUvTransparencyClampEnabled = source.modelUvTransparencyClampEnabled;
		copy.fontReloadDiagnosticsEnabled = source.fontReloadDiagnosticsEnabled;
		copy.fontPrepareProviderSelectionEnabled = source.fontPrepareProviderSelectionEnabled;
		copy.fontBitmapProviderCacheEnabled = source.fontBitmapProviderCacheEnabled;
		copy.atlasPhaseTimingsEnabled = source.atlasPhaseTimingsEnabled;
		copy.cpuMipPreparationEnabled = source.cpuMipPreparationEnabled;
		copy.atlasMipParallelEnabled = source.atlasMipParallelEnabled;
		copy.atlasMipBatchSize = source.atlasMipBatchSize;
		copy.atlasDecodeBatchingEnabled = source.atlasDecodeBatchingEnabled;
		copy.atlasDecodeBatchSize = source.atlasDecodeBatchSize;
		copy.modelParseBatchingEnabled = source.modelParseBatchingEnabled;
		copy.modelParseBatchSize = source.modelParseBatchSize;
		copy.modelParseTimingEnabled = source.modelParseTimingEnabled;
		copy.modelAdaptiveBatchingEnabled = source.modelAdaptiveBatchingEnabled;
		copy.modelDuplicateParseCacheEnabled = source.modelDuplicateParseCacheEnabled;
		copy.atlasCapEnabled = source.atlasCapEnabled;
		copy.atlasCapPx = source.atlasCapPx;
		copy.atlasExcludeIds = new ArrayList<>(source.atlasExcludeIds == null ? List.of() : source.atlasExcludeIds);
		copy.atlasRetryEnabled = source.atlasRetryEnabled;
		copy.atlasRetryMaxAttempts = source.atlasRetryMaxAttempts;
		copy.forceDisablePartIIIWithIris = source.forceDisablePartIIIWithIris;
		copy.experimentalAtlasSplit = source.experimentalAtlasSplit;
		copy.atlasSplitTargets = new ArrayList<>(source.atlasSplitTargets == null ? List.of() : source.atlasSplitTargets);
		copy.atlasSplitMaxTiers = source.atlasSplitMaxTiers;
		copy.atlasSplitFallbackToDownscale = source.atlasSplitFallbackToDownscale;
		copy.atlasSplitDisableWithIris = source.atlasSplitDisableWithIris;
		copy.atlasSplitDisableWithSodium = source.atlasSplitDisableWithSodium;
		copy.atlasSplitModelCoherence = source.atlasSplitModelCoherence;
		copy.atlasSplitDiagnostics = source.atlasSplitDiagnostics;
		copy.startupOptimizerEnabled = source.startupOptimizerEnabled;
		copy.startupTimingsEnabled = source.startupTimingsEnabled;
		copy.startupStatusOverlayEnabled = source.startupStatusOverlayEnabled;
		copy.startupExecutorTuningEnabled = source.startupExecutorTuningEnabled;
		copy.startupWorkerThreads = source.startupWorkerThreads;
		copy.startupThreadPriority = source.startupThreadPriority;
		copy.startupSkipWithSmoothBoot = source.startupSkipWithSmoothBoot;
		copy.startupAsyncDataParsingEnabled = source.startupAsyncDataParsingEnabled;
		copy.startupAsyncClassScanEnabled = source.startupAsyncClassScanEnabled;
		copy.startupAsyncFontAtlasEnabled = source.startupAsyncFontAtlasEnabled;
		copy.worldResolutionScale = source.worldResolutionScale;
		copy.worldResolutionLinearFilter = source.worldResolutionLinearFilter;
		copy.worldResolutionTargetFps = source.worldResolutionTargetFps;
		copy.skipDeadPostPassesEnabled = source.skipDeadPostPassesEnabled;
		copy.renderPearlGl4OptimizationsEnabled = source.renderPearlGl4OptimizationsEnabled;
		copy.hudFrameCacheEnabled = source.hudFrameCacheEnabled;
		copy.hudFrameCacheInterval = source.hudFrameCacheInterval;
		copy.displayEntityCullingEnabled = source.displayEntityCullingEnabled;
		copy.displayEntityMaxDistance = source.displayEntityMaxDistance;
		copy.displaySlerpThrottleDistance = source.displaySlerpThrottleDistance;
		copy.blockEntityFrustumCullingEnabled = source.blockEntityFrustumCullingEnabled;
		copy.particleCapEnabled = source.particleCapEnabled;
		copy.lowTierParticleCap = source.lowTierParticleCap;
		copy.audioChannelCapEnabled = source.audioChannelCapEnabled;
		copy.audioChannelCap = source.audioChannelCap;
		copy.chunkUploadBudgetEnabled = source.chunkUploadBudgetEnabled;
		copy.clientTickOptimizationsEnabled = source.clientTickOptimizationsEnabled;
		copy.clientChunkSlimmingEnabled = source.clientChunkSlimmingEnabled;
		copy.nettyFlushCoalescingEnabled = source.nettyFlushCoalescingEnabled;
		copy.crpHandshakeEnabled = source.crpHandshakeEnabled;
		copy.lowTierChatCapEnabled = source.lowTierChatCapEnabled;
		copy.lowTierChatHistoryLimit = source.lowTierChatHistoryLimit;
		copy.streamerMode = source.streamerMode;
		return copy;
	}

	private static SaveResult write(Cfg cfg) {
		Path file = configFile();
		Path temporaryFile = null;
		try {
			Files.createDirectories(file.getParent());
			JsonObject output = new JsonObject();
			if (cfg.configVersion > CURRENT_VERSION) {
				throw new IOException("Cannot save a config from a newer CRPPackOptimizer version");
			}
			if (Files.exists(file)) {
				byte[] original = Files.readAllBytes(file);
				output = JsonParser.parseString(new String(original, StandardCharsets.UTF_8)).getAsJsonObject();
				int version = output.has("configVersion") ? output.get("configVersion").getAsInt() : 0;
				if (version > CURRENT_VERSION) {
					throw new IOException("Cannot overwrite a config from a newer CRPPackOptimizer version");
				}
				validateKnownFields(output);
				if (version < CURRENT_VERSION) {
					Path backup = Files.createTempFile(file.getParent(), "crppackoptimizer-v" + version + "-", ".json.bak");
					Files.write(backup, original);
				}
			}
			cfg.configVersion = CURRENT_VERSION;
			JsonObject known = GSON.toJsonTree(cfg).getAsJsonObject();
			for (String key : known.keySet()) {
				output.add(key, known.get(key));
			}
			temporaryFile = Files.createTempFile(file.getParent(), "crppackoptimizer-", ".json.tmp");
			try (Writer w = Files.newBufferedWriter(temporaryFile, StandardCharsets.UTF_8)) {
				GSON.toJson(output, w);
			}
			try {
				Files.move(temporaryFile, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(temporaryFile, file, StandardCopyOption.REPLACE_EXISTING);
			}
			return SaveResult.success();
		} catch (IOException | RuntimeException e) {
			PackForge.LOGGER.error("Failed to save crppackoptimizer config", e);
			if (temporaryFile != null) {
				try {
					Files.deleteIfExists(temporaryFile);
				} catch (IOException cleanupException) {
					PackForge.LOGGER.debug("Failed to remove temporary CRPPackOptimizer config {}", temporaryFile, cleanupException);
				}
			}
			return SaveResult.failure(e instanceof IOException io ? io : new IOException("Invalid existing config; preserving file", e));
		}
	}

	private static Path configFile() {
		return PackForgeServices.platform().configDirectory().resolve("crppackoptimizer.json");
	}

	private static void validateKnownFields(JsonObject root) {
		JsonObject schema = GSON.toJsonTree(new Cfg()).getAsJsonObject();
		for (String name : schema.keySet()) {
			if (!root.has(name)) continue;
			var value = root.get(name);
			var expected = schema.get(name);
			if (expected.isJsonArray()) {
				if (!value.isJsonArray()) throw new IllegalArgumentException("Expected string list for " + name);
				for (var entry : value.getAsJsonArray()) {
					if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) {
						throw new IllegalArgumentException("Expected string entries for " + name);
					}
				}
			} else if (expected.getAsJsonPrimitive().isBoolean()) {
				if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
					throw new IllegalArgumentException("Expected boolean for " + name);
				}
			} else if (expected.getAsJsonPrimitive().isString()) {
				if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
					throw new IllegalArgumentException("Expected string for " + name);
				}
			} else {
				if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
					throw new IllegalArgumentException("Expected integer for " + name);
				}
				try {
					value.getAsBigDecimal().intValueExact();
				} catch (ArithmeticException exception) {
					throw new IllegalArgumentException("Expected integer for " + name, exception);
				}
			}
		}
	}

	private static boolean applyMissingDefaults(Cfg cfg, JsonObject root) {
		Cfg defaults = new Cfg();
		boolean changed = false;
		if (!root.has("cpuMipPreparationEnabled")) {
			// Preserve the old effective request, including its master switches. A
			// saved true mip alias behind a disabled atlas fixer must remain off.
			cfg.cpuMipPreparationEnabled = legacyCpuMipPreparation(cfg, PackForgeCapabilities.available(), PackForgeCapabilities.target());
			changed = true;
		}

		if (!root.has("configVersion") || cfg.configVersion != CURRENT_VERSION) {
			cfg.configVersion = CURRENT_VERSION;
			changed = true;
		}
		if (!root.has("resourceReadReuseEnabled")) { cfg.resourceReadReuseEnabled = defaults.resourceReadReuseEnabled; changed = true; }
		if (!root.has("optimizationMemoryMiB")) { cfg.optimizationMemoryMiB = defaults.optimizationMemoryMiB; changed = true; }
		if (!root.has("loaderIndexEnabled")) { cfg.loaderIndexEnabled = defaults.loaderIndexEnabled; changed = true; }
		if (!root.has("reloadOptimizerEnabled")) { cfg.reloadOptimizerEnabled = defaults.reloadOptimizerEnabled; changed = true; }
		if (!root.has("largeAtlasFixerEnabled")) { cfg.largeAtlasFixerEnabled = defaults.largeAtlasFixerEnabled; changed = true; }
		if (!root.has("loaderZipPoolEnabled")) { cfg.loaderZipPoolEnabled = defaults.loaderZipPoolEnabled; changed = true; }
		if (!root.has("loaderTimingsEnabled")) { cfg.loaderTimingsEnabled = defaults.loaderTimingsEnabled; changed = true; }
		if (!root.has("reloadListenerTimingsEnabled")) { cfg.reloadListenerTimingsEnabled = defaults.reloadListenerTimingsEnabled; changed = true; }
		if (!root.has("shaderApplyStallDiagnosticsEnabled")) { cfg.shaderApplyStallDiagnosticsEnabled = defaults.shaderApplyStallDiagnosticsEnabled; changed = true; }
		if (!root.has("immediatelyFastFontAtlasCompatEnabled")) { cfg.immediatelyFastFontAtlasCompatEnabled = defaults.immediatelyFastFontAtlasCompatEnabled; changed = true; }
		if (!root.has("loadingStatusOverlayEnabled")) { cfg.loadingStatusOverlayEnabled = defaults.loadingStatusOverlayEnabled; changed = true; }
		if (!root.has("loadingScreenFadeOutDisabled")) { cfg.loadingScreenFadeOutDisabled = defaults.loadingScreenFadeOutDisabled; changed = true; }
		if (!root.has("reloadSummaryToastEnabled")) { cfg.reloadSummaryToastEnabled = defaults.reloadSummaryToastEnabled; changed = true; }
		if (!root.has("modelUvTransparencyClampEnabled")) { cfg.modelUvTransparencyClampEnabled = defaults.modelUvTransparencyClampEnabled; changed = true; }
		if (!root.has("fontReloadDiagnosticsEnabled")) { cfg.fontReloadDiagnosticsEnabled = defaults.fontReloadDiagnosticsEnabled; changed = true; }
		if (!root.has("fontPrepareProviderSelectionEnabled")) { cfg.fontPrepareProviderSelectionEnabled = defaults.fontPrepareProviderSelectionEnabled; changed = true; }
		if (!root.has("fontBitmapProviderCacheEnabled")) { cfg.fontBitmapProviderCacheEnabled = defaults.fontBitmapProviderCacheEnabled; changed = true; }
		if (!root.has("atlasPhaseTimingsEnabled")) { cfg.atlasPhaseTimingsEnabled = defaults.atlasPhaseTimingsEnabled; changed = true; }
		if (!root.has("atlasMipParallelEnabled")) { cfg.atlasMipParallelEnabled = defaults.atlasMipParallelEnabled; changed = true; }
		if (!root.has("atlasMipBatchSize")) { cfg.atlasMipBatchSize = defaults.atlasMipBatchSize; changed = true; }
		if (!root.has("atlasDecodeBatchingEnabled")) { cfg.atlasDecodeBatchingEnabled = defaults.atlasDecodeBatchingEnabled; changed = true; }
		if (!root.has("atlasDecodeBatchSize")) { cfg.atlasDecodeBatchSize = defaults.atlasDecodeBatchSize; changed = true; }
		if (!root.has("modelParseBatchingEnabled")) { cfg.modelParseBatchingEnabled = defaults.modelParseBatchingEnabled; changed = true; }
		if (!root.has("modelParseBatchSize")) { cfg.modelParseBatchSize = defaults.modelParseBatchSize; changed = true; }
		if (!root.has("modelParseTimingEnabled")) { cfg.modelParseTimingEnabled = defaults.modelParseTimingEnabled; changed = true; }
		if (!root.has("modelAdaptiveBatchingEnabled")) { cfg.modelAdaptiveBatchingEnabled = defaults.modelAdaptiveBatchingEnabled; changed = true; }
		if (!root.has("modelDuplicateParseCacheEnabled")) { cfg.modelDuplicateParseCacheEnabled = defaults.modelDuplicateParseCacheEnabled; changed = true; }
		if (!root.has("atlasCapEnabled")) { cfg.atlasCapEnabled = defaults.atlasCapEnabled; changed = true; }
		if (!root.has("atlasCapPx")) { cfg.atlasCapPx = defaults.atlasCapPx; changed = true; }
		if (!root.has("atlasExcludeIds") || cfg.atlasExcludeIds == null) { cfg.atlasExcludeIds = defaults.atlasExcludeIds; changed = true; }
		if (!root.has("atlasRetryEnabled")) { cfg.atlasRetryEnabled = defaults.atlasRetryEnabled; changed = true; }
		if (!root.has("atlasRetryMaxAttempts")) { cfg.atlasRetryMaxAttempts = defaults.atlasRetryMaxAttempts; changed = true; }
		if (!root.has("forceDisablePartIIIWithIris")) { cfg.forceDisablePartIIIWithIris = defaults.forceDisablePartIIIWithIris; changed = true; }
		if (!root.has("experimentalAtlasSplit")) { cfg.experimentalAtlasSplit = defaults.experimentalAtlasSplit; changed = true; }
		if (!root.has("atlasSplitTargets") || cfg.atlasSplitTargets == null) { cfg.atlasSplitTargets = defaults.atlasSplitTargets; changed = true; }
		if (!root.has("atlasSplitMaxTiers")) { cfg.atlasSplitMaxTiers = defaults.atlasSplitMaxTiers; changed = true; }
		if (!root.has("atlasSplitFallbackToDownscale")) { cfg.atlasSplitFallbackToDownscale = defaults.atlasSplitFallbackToDownscale; changed = true; }
		if (!root.has("atlasSplitDisableWithIris")) { cfg.atlasSplitDisableWithIris = defaults.atlasSplitDisableWithIris; changed = true; }
		if (!root.has("atlasSplitDisableWithSodium")) { cfg.atlasSplitDisableWithSodium = defaults.atlasSplitDisableWithSodium; changed = true; }
		if (!root.has("atlasSplitModelCoherence")) { cfg.atlasSplitModelCoherence = defaults.atlasSplitModelCoherence; changed = true; }
		if (!root.has("atlasSplitDiagnostics")) { cfg.atlasSplitDiagnostics = defaults.atlasSplitDiagnostics; changed = true; }
		if (!root.has("startupOptimizerEnabled")) { cfg.startupOptimizerEnabled = defaults.startupOptimizerEnabled; changed = true; }
		if (!root.has("startupTimingsEnabled")) { cfg.startupTimingsEnabled = defaults.startupTimingsEnabled; changed = true; }
		if (!root.has("startupStatusOverlayEnabled")) { cfg.startupStatusOverlayEnabled = defaults.startupStatusOverlayEnabled; changed = true; }
		if (!root.has("startupExecutorTuningEnabled")) { cfg.startupExecutorTuningEnabled = defaults.startupExecutorTuningEnabled; changed = true; }
		if (!root.has("startupWorkerThreads")) { cfg.startupWorkerThreads = defaults.startupWorkerThreads; changed = true; }
		if (!root.has("startupThreadPriority")) { cfg.startupThreadPriority = defaults.startupThreadPriority; changed = true; }
		if (!root.has("startupSkipWithSmoothBoot")) { cfg.startupSkipWithSmoothBoot = defaults.startupSkipWithSmoothBoot; changed = true; }
		if (!root.has("startupAsyncDataParsingEnabled")) { cfg.startupAsyncDataParsingEnabled = defaults.startupAsyncDataParsingEnabled; changed = true; }
		if (!root.has("startupAsyncClassScanEnabled")) { cfg.startupAsyncClassScanEnabled = defaults.startupAsyncClassScanEnabled; changed = true; }
		if (!root.has("startupAsyncFontAtlasEnabled")) { cfg.startupAsyncFontAtlasEnabled = defaults.startupAsyncFontAtlasEnabled; changed = true; }
		if (!root.has("worldResolutionScale") || cfg.worldResolutionScale == null) { cfg.worldResolutionScale = defaults.worldResolutionScale; changed = true; }
		if (!root.has("worldResolutionLinearFilter")) { cfg.worldResolutionLinearFilter = defaults.worldResolutionLinearFilter; changed = true; }
		if (!root.has("worldResolutionTargetFps")) { cfg.worldResolutionTargetFps = defaults.worldResolutionTargetFps; changed = true; }
		if (!root.has("skipDeadPostPassesEnabled")) { cfg.skipDeadPostPassesEnabled = defaults.skipDeadPostPassesEnabled; changed = true; }
		if (!root.has("renderPearlGl4OptimizationsEnabled")) { cfg.renderPearlGl4OptimizationsEnabled = defaults.renderPearlGl4OptimizationsEnabled; changed = true; }
		if (!root.has("hudFrameCacheEnabled")) { cfg.hudFrameCacheEnabled = defaults.hudFrameCacheEnabled; changed = true; }
		if (!root.has("hudFrameCacheInterval")) { cfg.hudFrameCacheInterval = defaults.hudFrameCacheInterval; changed = true; }
		if (!root.has("displayEntityCullingEnabled")) { cfg.displayEntityCullingEnabled = defaults.displayEntityCullingEnabled; changed = true; }
		if (!root.has("displayEntityMaxDistance")) { cfg.displayEntityMaxDistance = defaults.displayEntityMaxDistance; changed = true; }
		if (!root.has("displaySlerpThrottleDistance")) { cfg.displaySlerpThrottleDistance = defaults.displaySlerpThrottleDistance; changed = true; }
		if (!root.has("blockEntityFrustumCullingEnabled")) { cfg.blockEntityFrustumCullingEnabled = defaults.blockEntityFrustumCullingEnabled; changed = true; }
		if (!root.has("particleCapEnabled")) { cfg.particleCapEnabled = defaults.particleCapEnabled; changed = true; }
		if (!root.has("lowTierParticleCap")) { cfg.lowTierParticleCap = defaults.lowTierParticleCap; changed = true; }
		if (!root.has("audioChannelCapEnabled")) { cfg.audioChannelCapEnabled = defaults.audioChannelCapEnabled; changed = true; }
		if (!root.has("audioChannelCap")) { cfg.audioChannelCap = defaults.audioChannelCap; changed = true; }
		if (!root.has("chunkUploadBudgetEnabled")) { cfg.chunkUploadBudgetEnabled = defaults.chunkUploadBudgetEnabled; changed = true; }
		if (!root.has("clientTickOptimizationsEnabled")) { cfg.clientTickOptimizationsEnabled = defaults.clientTickOptimizationsEnabled; changed = true; }
		if (!root.has("clientChunkSlimmingEnabled")) { cfg.clientChunkSlimmingEnabled = defaults.clientChunkSlimmingEnabled; changed = true; }
		if (!root.has("nettyFlushCoalescingEnabled")) { cfg.nettyFlushCoalescingEnabled = defaults.nettyFlushCoalescingEnabled; changed = true; }
		if (!root.has("crpHandshakeEnabled")) { cfg.crpHandshakeEnabled = defaults.crpHandshakeEnabled; changed = true; }
		if (!root.has("lowTierChatCapEnabled")) { cfg.lowTierChatCapEnabled = defaults.lowTierChatCapEnabled; changed = true; }
		if (!root.has("lowTierChatHistoryLimit")) { cfg.lowTierChatHistoryLimit = defaults.lowTierChatHistoryLimit; changed = true; }
		if (!root.has("streamerMode")) { cfg.streamerMode = defaults.streamerMode; changed = true; }

		cfg.atlasCapPx = clamp(cfg.atlasCapPx, 16, 8192);
		cfg.atlasRetryMaxAttempts = clamp(cfg.atlasRetryMaxAttempts, 1, 10);
		cfg.atlasMipBatchSize = clamp(cfg.atlasMipBatchSize, 16, 4096);
		cfg.atlasDecodeBatchSize = clamp(cfg.atlasDecodeBatchSize, 16, 4096);
		cfg.modelParseBatchSize = clamp(cfg.modelParseBatchSize, 8, 1024);
		cfg.atlasSplitMaxTiers = clamp(cfg.atlasSplitMaxTiers, 1, 4);
		cfg.startupWorkerThreads = clamp(cfg.startupWorkerThreads, 0, Runtime.getRuntime().availableProcessors());
		cfg.startupThreadPriority = clamp(cfg.startupThreadPriority, Thread.MIN_PRIORITY, Thread.MAX_PRIORITY);
		return changed;
	}

	static boolean legacyCpuMipPreparation(Cfg cfg, Set<PackForgeCapability> capabilities, String target) {
		// Only mc26 implemented this setting before the canonical CPU preparation key.
		// Adding a backport must not activate an older target's previously inert alias.
		return target.startsWith("mc26") && legacyCpuMipPreparation(cfg, capabilities);
	}

	static boolean legacyCpuMipPreparation(Cfg cfg, Set<PackForgeCapability> capabilities) {
		return capabilities.contains(PackForgeCapability.ATLAS_MIP_PARALLEL)
			&& ((cfg.largeAtlasFixerEnabled && cfg.atlasMipParallelEnabled)
				|| (capabilities.contains(PackForgeCapability.STARTUP_OPTIMIZER)
					&& capabilities.contains(PackForgeCapability.STARTUP_ASYNC_FONT_ATLAS)
					&& cfg.startupOptimizerEnabled && cfg.startupAsyncFontAtlasEnabled));
	}

	private static boolean sanitize(Cfg cfg) {
		boolean changed = false;
		if (cfg.atlasExcludeIds == null) {
			cfg.atlasExcludeIds = new ArrayList<>(new Cfg().atlasExcludeIds);
			changed = true;
		}
		if (cfg.atlasSplitTargets == null) {
			cfg.atlasSplitTargets = new ArrayList<>(new Cfg().atlasSplitTargets);
			changed = true;
		}
		ArrayList<String> safeTargets = new ArrayList<>();
		for (String target : cfg.atlasSplitTargets) {
			if (target == null) {
				changed = true;
				continue;
			}
			String normalized = target.trim().toLowerCase();
			if (normalized.isEmpty() || normalized.equals("minecraft:blocks")) {
				changed = true;
				continue;
			}
			if ((normalized.equals("minecraft:items") || normalized.equals("minecraft:particles")) && !safeTargets.contains(normalized)) {
				safeTargets.add(normalized);
			} else {
				changed = true;
			}
		}
		if (!cfg.atlasSplitTargets.equals(safeTargets)) {
			cfg.atlasSplitTargets = safeTargets;
			changed = true;
		}
		// CRP: diagnostics stay off (they write CSV files and name pack assets in logs).
		changed |= cfg.loaderTimingsEnabled || cfg.reloadListenerTimingsEnabled || cfg.shaderApplyStallDiagnosticsEnabled
			|| cfg.fontReloadDiagnosticsEnabled || cfg.atlasPhaseTimingsEnabled || cfg.modelParseTimingEnabled
			|| cfg.startupTimingsEnabled || cfg.atlasSplitDiagnostics;
		cfg.loaderTimingsEnabled = cfg.reloadListenerTimingsEnabled = cfg.shaderApplyStallDiagnosticsEnabled = false;
		cfg.fontReloadDiagnosticsEnabled = cfg.atlasPhaseTimingsEnabled = cfg.modelParseTimingEnabled = false;
		cfg.startupTimingsEnabled = cfg.atlasSplitDiagnostics = false;
		int oldMemory = cfg.optimizationMemoryMiB;
		cfg.optimizationMemoryMiB = clamp(cfg.optimizationMemoryMiB, 1, 128);
		changed |= oldMemory != cfg.optimizationMemoryMiB;
		int oldTiers = cfg.atlasSplitMaxTiers;
		cfg.atlasSplitMaxTiers = clamp(cfg.atlasSplitMaxTiers, 1, 4);
		int oldThreads = cfg.startupWorkerThreads;
		int oldPriority = cfg.startupThreadPriority;
		int oldAtlasDecodeBatch = cfg.atlasDecodeBatchSize;
		cfg.startupWorkerThreads = clamp(cfg.startupWorkerThreads, 0, Runtime.getRuntime().availableProcessors());
		cfg.startupThreadPriority = clamp(cfg.startupThreadPriority, Thread.MIN_PRIORITY, Thread.MAX_PRIORITY);
		cfg.atlasDecodeBatchSize = clamp(cfg.atlasDecodeBatchSize, 16, 4096);
		if (cfg.worldResolutionScale == null || cfg.worldResolutionScale.isBlank()) {
			cfg.worldResolutionScale = "1.0";
			changed = true;
		}
		int oldTargetFps = cfg.worldResolutionTargetFps;
		cfg.worldResolutionTargetFps = clamp(cfg.worldResolutionTargetFps, 15, 240);
		int oldHudInterval = cfg.hudFrameCacheInterval;
		cfg.hudFrameCacheInterval = clamp(cfg.hudFrameCacheInterval, 2, 8);
		int oldDisplayMax = cfg.displayEntityMaxDistance;
		cfg.displayEntityMaxDistance = clamp(cfg.displayEntityMaxDistance, 12, 256);
		int oldSlerpDist = cfg.displaySlerpThrottleDistance;
		cfg.displaySlerpThrottleDistance = clamp(cfg.displaySlerpThrottleDistance, 8, 128);
		int oldParticleCap = cfg.lowTierParticleCap;
		cfg.lowTierParticleCap = clamp(cfg.lowTierParticleCap, 64, 16384);
		int oldAudioCap = cfg.audioChannelCap;
		cfg.audioChannelCap = clamp(cfg.audioChannelCap, 16, 255);
		int oldChatCap = cfg.lowTierChatHistoryLimit;
		cfg.lowTierChatHistoryLimit = clamp(cfg.lowTierChatHistoryLimit, 20, 100);
		return changed || oldTiers != cfg.atlasSplitMaxTiers || oldThreads != cfg.startupWorkerThreads
			|| oldPriority != cfg.startupThreadPriority || oldAtlasDecodeBatch != cfg.atlasDecodeBatchSize
			|| oldTargetFps != cfg.worldResolutionTargetFps || oldHudInterval != cfg.hudFrameCacheInterval
			|| oldDisplayMax != cfg.displayEntityMaxDistance || oldSlerpDist != cfg.displaySlerpThrottleDistance
			|| oldParticleCap != cfg.lowTierParticleCap || oldAudioCap != cfg.audioChannelCap
			|| oldChatCap != cfg.lowTierChatHistoryLimit;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private PackForgeConfig() {}
}

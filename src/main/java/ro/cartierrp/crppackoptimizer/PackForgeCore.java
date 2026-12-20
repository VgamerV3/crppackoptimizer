package ro.cartierrp.crppackoptimizer;

import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.config.OptimizationPlan;
import ro.cartierrp.crppackoptimizer.config.PackForgeCapabilities;
import ro.cartierrp.crppackoptimizer.config.PackForgeConfig;
import ro.cartierrp.crppackoptimizer.platform.PackForgeServices;
import ro.cartierrp.crppackoptimizer.startup.StartupAsyncFeatures;
import ro.cartierrp.crppackoptimizer.startup.StartupExecutorTuner;
import ro.cartierrp.crppackoptimizer.startup.StartupStatus;
import ro.cartierrp.crppackoptimizer.startup.StartupTimings;

public final class PackForgeCore {
	public static void init() {
		if (StartupTimings.hasRecordedWork()) {
			StartupTimings.markBoundary("crppackoptimizer_core_start", "bootstrap_before_crppackoptimizer");
		} else {
			StartupTimings.resetIfUnused();
		}
		StartupStatus.start();
		StartupStatus.update("Initializing", "platform services");
		PackForgeServices.platform().logPlatformInfo();
		var codeSource = PackForgeCore.class.getProtectionDomain().getCodeSource();
		PackForge.LOGGER.info("CRPPackOptimizer runtime source: {}", codeSource == null ? "unknown" : codeSource.getLocation());
		StartupStatus.update("Loading", "CRPPackOptimizer config");
		long configStartNs = System.nanoTime();
		PackForgeConfig.load();
		OptimizationPlan plan = OptimizationPlan.capture(PackForgeConfig.get());
		plan.decisions().forEach((stage, decision) -> {
			if (decision.requested() && !decision.effective()) {
				PackForge.LOGGER.info("CRPPackOptimizer stage {}: requested=true effective=false owner={} reason={}",
					stage, decision.owner(), decision.reason());
			}
		});
		StartupTimings.recordDuration("crppackoptimizer_config_load", System.nanoTime() - configStartNs);
		StartupTimings.event("crppackoptimizer_config_loaded");
		PackForge.LOGGER.info("CRPPackOptimizer capabilities: target={} available={} unavailable={}",
			PackForgeCapabilities.target(), PackForgeCapabilities.available(), PackForgeCapabilities.unavailable());
		if (!PackForgeCapabilities.unknownIdentifiers().isEmpty()) {
			PackForge.LOGGER.warn("CRPPackOptimizer capability profile contains unknown identifiers: {}", PackForgeCapabilities.unknownIdentifiers());
		}
		StartupStatus.update("Configuring", "startup optimizer");
		PackForge.LOGGER.info("CRPPackOptimizer initialized (loader={}, loaderIndex={}, atlasCap={}, atlasRetry={}, startupOptimizer={}, startupExecutorTuning={})",
			PackForgeServices.platform().loaderName(),
			FeatureFlags.loaderIndexEnabled(),
			FeatureFlags.atlasCapEnabled(),
			FeatureFlags.atlasRetryEnabled(),
			FeatureFlags.startupOptimizerEnabled(),
			FeatureFlags.startupExecutorTuningEnabled());
		if (FeatureFlags.startupExecutorTuningEnabled()) {
			PackForge.LOGGER.info("CRPPackOptimizer startup: executor tuning is applied during early client bootstrap; changes require a restart to affect the next run");
		}
		StartupAsyncFeatures.startConfiguredWork();
		StartupTimings.mark("core_init");
		StartupStatus.update("Waiting for", "Minecraft bootstrap");
	}

	private PackForgeCore() {}
}

package ro.cartierrp.crppackoptimizer.startup;

import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.config.PackForgeConfig;
import ro.cartierrp.crppackoptimizer.platform.PackForgeCompat;
import ro.cartierrp.crppackoptimizer.platform.OptimizationCompatibility;
import ro.cartierrp.crppackoptimizer.platform.PackForgeServices;

public final class StartupExecutorTuner {
	public static int tuneMaxThreads(String executorName, int vanillaThreads) {
		if (!startupExecutorTuningEnabled()) {
			StartupStatus.update("Skipping", "executor tuning disabled");
			return vanillaThreads;
		}
		if (skipForSmoothBoot()) {
			StartupStatus.update("Skipping", "executor tuning because Smooth Boot is installed");
			StartupTimings.executorTuning(executorName, vanillaThreads, vanillaThreads, StartupWorkerConfig.configuredThreadPriority(), "skipped_smoothboot");
			return vanillaThreads;
		}
		int configuredThreads = StartupWorkerConfig.configuredWorkerThreads();
		StartupStatus.update("Tuning", executorName + " executor to " + configuredThreads + " threads");
		StartupTimings.executorTuning(executorName, vanillaThreads, configuredThreads, StartupWorkerConfig.configuredThreadPriority(), "applied");
		return configuredThreads;
	}

	public static void applyThreadSettings(Thread thread, String name) {
		thread.setName(name);
		if (!startupExecutorTuningEnabled()) {
			return;
		}
		if (skipForSmoothBoot()) {
			return;
		}
		int priority = StartupWorkerConfig.configuredThreadPriority();
		if (thread.getPriority() != priority) {
			thread.setPriority(priority);
		}
	}

	private static boolean startupExecutorTuningEnabled() {
		if (OptimizationCompatibility.current().quickPackPresent()) return false;
		if (PackForgeConfig.isLoaded()) {
			return FeatureFlags.startupExecutorTuningEnabled();
		}
		StartupEarlyConfig.Settings settings = StartupEarlyConfig.get();
		return settings.startupOptimizerEnabled() && settings.startupExecutorTuningEnabled();
	}

	private static boolean skipForSmoothBoot() {
		boolean skip = PackForgeConfig.isLoaded()
			? FeatureFlags.startupSkipWithSmoothBoot()
			: StartupEarlyConfig.get().startupSkipWithSmoothBoot();
		if (!skip) {
			return false;
		}
		if (PackForgeServices.isInitialized()) {
			return PackForgeCompat.isSmoothBootPresent();
		}
		return StartupEarlyConfig.isLikelySmoothBootPresent();
	}

	private StartupExecutorTuner() {}
}

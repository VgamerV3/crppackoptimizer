package ro.cartierrp.crppackoptimizer.mixin.startup;

import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.startup.StartupExecutorTuner;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Mixin(Util.class)
public abstract class UtilExecutorMixin {
	@Redirect(
		method = "makeExecutor",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/util/Util;maxAllowedExecutorThreads()I"
		)
	)
	private static int crppackoptimizer$tuneMaxThreads(String name) {
		return StartupExecutorTuner.tuneMaxThreads(name, Util.maxAllowedExecutorThreads());
	}

	@Redirect(
		method = "lambda$makeExecutor$0",
		at = @At(
			value = "INVOKE",
			target = "Ljava/util/concurrent/ForkJoinWorkerThread;setName(Ljava/lang/String;)V"
		)
	)
	private static void crppackoptimizer$tuneThreadPriority(ForkJoinWorkerThread thread, String name) {
		StartupExecutorTuner.applyThreadSettings(thread, name);
	}

	@Redirect(
		method = "makeIoExecutor",
		at = @At(
			value = "INVOKE",
			target = "Ljava/util/concurrent/Executors;newCachedThreadPool(Ljava/util/concurrent/ThreadFactory;)Ljava/util/concurrent/ExecutorService;"
		),
		require = 0
	)
	private static ExecutorService crppackoptimizer$boundIoExecutor(ThreadFactory factory, String namePrefix, boolean daemon) {
		int cores = Runtime.getRuntime().availableProcessors();
		if (cores > 4 || !FeatureFlags.clientTickOptimizationsEnabled()) {
			return java.util.concurrent.Executors.newCachedThreadPool(factory);
		}
		int maxThreads = crppackoptimizer$ioPoolBound(namePrefix, cores);
		ThreadPoolExecutor executor = new ThreadPoolExecutor(
			maxThreads,
			maxThreads,
			60L,
			TimeUnit.SECONDS,
			new LinkedBlockingQueue<>(),
			factory
		);
		executor.allowCoreThreadTimeOut(true);
		return executor;
	}

	@Unique
	private static int crppackoptimizer$ioPoolBound(String namePrefix, int cores) {
		if (namePrefix != null && namePrefix.startsWith("Download")) {
			return cores <= 2 ? 1 : 2;
		}
		return cores <= 2 ? 2 : 3;
	}
}

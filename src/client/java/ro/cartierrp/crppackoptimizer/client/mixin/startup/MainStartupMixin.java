package ro.cartierrp.crppackoptimizer.client.mixin.startup;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.datafixers.DSL;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.startup.StartupStatus;
import ro.cartierrp.crppackoptimizer.startup.StartupTimings;
import net.minecraft.client.main.Main;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Mixin(Main.class)
public abstract class MainStartupMixin {
	@Inject(method = "main", at = @At("HEAD"))
	private static void crppackoptimizer$mainStart(String[] args, CallbackInfo ci) {
		StartupTimings.reset();
		StartupStatus.start();
		StartupStatus.update("Starting", "Minecraft client entrypoint");
		StartupTimings.event("client_main_start");
	}

	@WrapOperation(
		method = "main",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/util/datafix/DataFixers;optimize(Ljava/util/Set;)Ljava/util/concurrent/CompletableFuture;"
		),
		require = 0
	)
	private static CompletableFuture<?> crppackoptimizer$skipEagerDfuOptimize(
		Set<DSL.TypeReference> references,
		Operation<CompletableFuture<?>> original
	) {
		if (FeatureFlags.clientTickOptimizationsEnabled()) {
			return CompletableFuture.completedFuture(null);
		}
		return original.call(references);
	}
}

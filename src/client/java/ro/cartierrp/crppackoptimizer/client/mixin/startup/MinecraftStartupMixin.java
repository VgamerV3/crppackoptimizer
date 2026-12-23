package ro.cartierrp.crppackoptimizer.client.mixin.startup;

import ro.cartierrp.crppackoptimizer.startup.StartupStatus;
import ro.cartierrp.crppackoptimizer.startup.StartupTimings;
import ro.cartierrp.crppackoptimizer.network.CrpUiState;
import ro.cartierrp.crppackoptimizer.client.compat.DynamicFpsCompat;
import ro.cartierrp.crppackoptimizer.client.ui.ReloadSummaryToast;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftStartupMixin {
	@Unique private long crppackoptimizer$tickStartNs;
	@Unique private long crppackoptimizer$renderStartNs;
	@Unique private int crppackoptimizer$sampledTicks;
	@Unique private int crppackoptimizer$sampledFrames;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$constructorEnd(GameConfig config, CallbackInfo ci) {
		// Constructor HEAD injections execute before the mandatory super call and are
		// rejected by production Mixin runtimes. TAIL is the first portable boundary.
		StartupTimings.markBoundary("minecraft_constructor_complete", "pre_ui_bootstrap");
		StartupStatus.update("Waiting for", "loading overlay");
	}

	@Inject(method = "run", at = @At("HEAD"))
	private void crppackoptimizer$runStart(CallbackInfo ci) {
		StartupStatus.update("Starting", "game loop");
		StartupTimings.markBoundary("game_loop_start", "window_to_loading_overlay");
	}

	@Inject(method = "buildInitialScreens", at = @At("HEAD"), require = 0)
	private void crppackoptimizer$initialScreensStart(@Coerce Object cookie, CallbackInfoReturnable<Runnable> cir) {
		StartupStatus.update("Building", "initial screens");
		StartupTimings.event("initial_screen_build_start");
	}

	@Inject(method = "buildInitialScreens", at = @At("RETURN"), require = 0)
	private void crppackoptimizer$initialScreensEnd(@Coerce Object cookie, CallbackInfoReturnable<Runnable> cir) {
		StartupTimings.markBoundary("initial_screen_build_complete", "initial_screen_build");
	}

	@Inject(method = "onResourceLoadFinished", at = @At("HEAD"))
	private void crppackoptimizer$resourceLoadFinished(@Coerce Object cookie, CallbackInfo ci) {
		StartupStatus.update("Resource load", "finished");
		StartupTimings.event("resource_load_finished");
	}

	@Inject(method = "onGameLoadFinished", at = @At("HEAD"))
	private void crppackoptimizer$gameLoadFinished(@Coerce Object cookie, CallbackInfo ci) {
		StartupStatus.update("Game load", "finished");
		StartupTimings.event("game_load_finished");
		StartupTimings.complete();
		StartupStatus.finish();
	}

	@Inject(method = "runTick", at = @At("HEAD"))
	private void crppackoptimizer$tickStart(boolean renderLevel, CallbackInfo ci) {
		ReloadSummaryToast.pump();
		CrpUiState.tick();
		DynamicFpsCompat.ensureSuppressedIfEnabled();
		this.crppackoptimizer$sampleStart("tick");
	}

	@Inject(method = "runTick", at = @At("TAIL"))
	private void crppackoptimizer$tickEnd(boolean renderLevel, CallbackInfo ci) {
		this.crppackoptimizer$sampleEnd("tick");
	}

	@Inject(method = "renderFrame", at = @At("HEAD"))
	private void crppackoptimizer$renderStart(boolean tick, CallbackInfo ci) {
		this.crppackoptimizer$sampleStart("renderFrame");
	}

	@Inject(method = "renderFrame", at = @At("TAIL"))
	private void crppackoptimizer$renderEnd(boolean tick, CallbackInfo ci) {
		this.crppackoptimizer$sampleEnd("renderFrame");
	}

	@Unique
	private void crppackoptimizer$sampleStart(String source) {
		if (source.equals("tick")) {
			if (this.crppackoptimizer$sampledTicks >= 120) return;
			this.crppackoptimizer$tickStartNs = System.nanoTime();
			return;
		}
		if (this.crppackoptimizer$sampledFrames >= 120) return;
		this.crppackoptimizer$renderStartNs = System.nanoTime();
	}

	@Unique
	private void crppackoptimizer$sampleEnd(String source) {
		long startNs = source.equals("tick") ? this.crppackoptimizer$tickStartNs : this.crppackoptimizer$renderStartNs;
		if (startNs == 0L) return;
		if (source.equals("tick")) {
			this.crppackoptimizer$sampledTicks++;
			this.crppackoptimizer$tickStartNs = 0L;
		} else {
			this.crppackoptimizer$sampledFrames++;
			this.crppackoptimizer$renderStartNs = 0L;
		}
		StartupTimings.recordStall(source, System.nanoTime() - startNs);
	}
}

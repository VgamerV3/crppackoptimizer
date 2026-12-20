package ro.cartierrp.crppackoptimizer.client.mixin.startup;

import ro.cartierrp.crppackoptimizer.startup.StartupStatus;
import ro.cartierrp.crppackoptimizer.startup.StartupTimings;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Gui.class)
public abstract class GuiStartupMixin {
	@Inject(method = "buildInitialScreens", at = @At("HEAD"), require = 0)
	private void crppackoptimizer$initialScreensStart(@Coerce Object cookie, CallbackInfoReturnable<Runnable> cir) {
		StartupStatus.update("Building", "initial screens");
		StartupTimings.event("initial_screen_build_start");
	}

	@Inject(method = "buildInitialScreens", at = @At("RETURN"), require = 0)
	private void crppackoptimizer$initialScreensEnd(@Coerce Object cookie, CallbackInfoReturnable<Runnable> cir) {
		StartupTimings.markBoundary("initial_screen_build_complete", "initial_screen_build");
	}
}

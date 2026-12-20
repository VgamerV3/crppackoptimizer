package ro.cartierrp.crppackoptimizer.client.mixin.compat;

import ro.cartierrp.crppackoptimizer.client.compat.MinecraftGuiBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Minecraft.class)
public abstract class MinecraftGui26_1Mixin implements MinecraftGuiBridge {
	@Shadow public Screen screen;

	@Shadow public abstract void setScreen(Screen screen);

	@Shadow public abstract void setOverlay(Overlay overlay);

	@Shadow public abstract ToastManager getToastManager();

	@Override
	@Unique
	public void crppackoptimizer$setScreen(Screen screen) {
		this.setScreen(screen);
	}

	@Override
	@Unique
	public Screen crppackoptimizer$screen() {
		return this.screen;
	}

	@Override
	@Unique
	public void crppackoptimizer$setOverlay(Overlay overlay) {
		this.setOverlay(overlay);
	}

	@Override
	@Unique
	public ToastManager crppackoptimizer$toastManager() {
		return this.getToastManager();
	}
}

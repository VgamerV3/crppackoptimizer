package ro.cartierrp.crppackoptimizer.client.compat;

import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;

public interface MinecraftGuiBridge {
	void crppackoptimizer$setScreen(Screen screen);

	Screen crppackoptimizer$screen();

	void crppackoptimizer$setOverlay(Overlay overlay);

	ToastManager crppackoptimizer$toastManager();
}

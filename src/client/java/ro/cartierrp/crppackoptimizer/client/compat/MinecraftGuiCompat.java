package ro.cartierrp.crppackoptimizer.client.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.screens.Overlay;
import net.minecraft.client.gui.screens.Screen;

/** Crosses the Minecraft 26.1 to 26.2 GUI ownership move through typed mixins. */
public final class MinecraftGuiCompat {
	public static void setScreen(Minecraft minecraft, Screen screen) {
		bridge(minecraft).crppackoptimizer$setScreen(screen);
	}

	public static Screen screen(Minecraft minecraft) {
		return bridge(minecraft).crppackoptimizer$screen();
	}

	public static void setOverlay(Minecraft minecraft, Overlay overlay) {
		bridge(minecraft).crppackoptimizer$setOverlay(overlay);
	}

	public static ToastManager toastManager(Minecraft minecraft) {
		return bridge(minecraft).crppackoptimizer$toastManager();
	}

	private static MinecraftGuiBridge bridge(Minecraft minecraft) {
		if (minecraft instanceof MinecraftGuiBridge minecraftBridge) {
			return minecraftBridge;
		}
		if (minecraft.gui instanceof MinecraftGuiBridge guiBridge) {
			return guiBridge;
		}
		throw new IllegalStateException("CRPPackOptimizer GUI compatibility mixin is unavailable");
	}

	private MinecraftGuiCompat() {}
}

package ro.cartierrp.crppackoptimizer.fabric;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import ro.cartierrp.crppackoptimizer.client.PackForgeClient;
import ro.cartierrp.crppackoptimizer.loader.FrameBudgetedApplyExecutor;

public final class PackForgeFabricClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		PackForgeClient.initClient();
		FrameBudgetedApplyExecutor.setEventPumpCallback(() -> {
			Minecraft mc = Minecraft.getInstance();
			if (mc != null && mc.sdlEventHandler != null && RenderSystem.isOnRenderThread()) {
				RenderSystem.pumpEvents(mc.sdlEventHandler);
			}
		});
	}
}

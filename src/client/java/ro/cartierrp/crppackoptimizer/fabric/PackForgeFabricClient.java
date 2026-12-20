package ro.cartierrp.crppackoptimizer.fabric;

import ro.cartierrp.crppackoptimizer.client.PackForgeClient;
import net.fabricmc.api.ClientModInitializer;

public final class PackForgeFabricClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		PackForgeClient.initClient();
	}
}

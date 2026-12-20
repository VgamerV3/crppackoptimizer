package ro.cartierrp.crppackoptimizer.fabric;

import ro.cartierrp.crppackoptimizer.PackForgeCore;
import ro.cartierrp.crppackoptimizer.platform.PackForgeServices;
import net.fabricmc.api.ModInitializer;

public final class PackForgeFabric implements ModInitializer {
	@Override
	public void onInitialize() {
		PackForgeServices.init(new FabricPackForgePlatform());
		PackForgeCore.init();
	}
}

package ro.cartierrp.crppackoptimizer.client;

import ro.cartierrp.crppackoptimizer.client.atlas.AtlasSplitGuards;
import ro.cartierrp.crppackoptimizer.client.atlas.SpriteMetadataCache;
import ro.cartierrp.crppackoptimizer.client.atlas.AtlasTimings;
import ro.cartierrp.crppackoptimizer.client.font.FontSelectionRegistry;
import ro.cartierrp.crppackoptimizer.client.compat.DynamicFpsCompat;
import ro.cartierrp.crppackoptimizer.client.compat.ResourcePackUnboundedBridge;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.config.PackForgeConfig;
import ro.cartierrp.crppackoptimizer.loader.ReloadHooks;

public final class PackForgeClient {
	public static void initClient() {
		AtlasSplitGuards.applyStartupGuards();
		ReloadHooks.registerStartHook(SpriteMetadataCache::resetForReload);
		ReloadHooks.registerStartHook(AtlasTimings::resetForReload);
		ReloadHooks.registerStartHook(FontSelectionRegistry::resetForReload);
		ResourcePackUnboundedBridge.registerFallbackProviderIfAvailable();
		PackForgeConfig.registerStreamerModeListener(DynamicFpsCompat::apply);
		DynamicFpsCompat.apply(FeatureFlags.streamerModeEnabled());
	}

	private PackForgeClient() {}
}

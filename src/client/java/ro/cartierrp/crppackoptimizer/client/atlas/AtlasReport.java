package ro.cartierrp.crppackoptimizer.client.atlas;

import ro.cartierrp.crppackoptimizer.PackForge;
import net.minecraft.resources.Identifier;

public final class AtlasReport {
	public static void logAtlas(Identifier atlasId, SpriteMetadataCache.AtlasState state) {
		if (state == null) {
			return;
		}
		int sprites = state.spriteCount();
		int replaced = state.replacementCount();
		if (sprites == 0 && replaced == 0) {
			return;
		}
		PackForge.LOGGER.info(
			"CRPPackOptimizer atlas {}: sprites={} replacements={} stitchAttempts={}",
			atlasId,
			sprites,
			replaced,
			state.stitchAttempts()
		);
	}

	private AtlasReport() {}
}

package ro.cartierrp.crppackoptimizer.client.mixin.font;

import com.mojang.blaze3d.font.GlyphProvider;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.font.providers.BitmapProvider;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.font.LazyBitmapImageMetadata;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Releases the off-heap {@link NativeImage} held by {@link BitmapProvider.ImageDataHolder}
 * immediately after glyph widths are measured during font loading. Glyphs decode their
 * source PNG lazily on demand through {@link LazyBitmapImageDataMixin}.
 */
@Mixin(BitmapProvider.Definition.class)
public abstract class LazyBitmapProviderMixin {
	@Inject(method = "load", at = @At("RETURN"))
	private void crppackoptimizer$closeBitmapImageAfterMeasure(
		ResourceManager resourceManager,
		CallbackInfoReturnable<GlyphProvider> cir
	) {
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return;
		}
		GlyphProvider provider = cir.getReturnValue();
		if (provider instanceof BitmapProvider bitmapProvider) {
			BitmapProvider.ImageDataHolder holder = bitmapProvider.imageData;
			if (holder != null && holder.image != null && !holder.image.isClosed()) {
				NativeImage image = holder.image;
				String namespace = holder.identifier != null ? holder.identifier.getNamespace() : "";
				if (LazyBitmapImageMetadata.shouldRetainSmallBuiltin(
					namespace,
					image.getWidth(),
					image.getHeight(),
					image.format().components()
				)) {
					return;
				}
				holder.image = null;
				image.close();
			}
		}
	}
}

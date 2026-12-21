package ro.cartierrp.crppackoptimizer.client.mixin.font;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.gui.font.providers.BitmapProvider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.client.font.LazyBitmapImageMetadata;

/**
 * Prevents {@code NullPointerException} in {@code BitmapProvider$Glyph$1#isColored()}
 * and {@code BitmapProvider$Glyph$1#upload(int, int, GpuTexture)} after
 * {@link LazyBitmapProviderMixin} releases the off-heap {@link NativeImage}.
 */
@Mixin(targets = "net.minecraft.client.gui.font.providers.BitmapProvider$Glyph$1")
public abstract class LazyBitmapGlyphBitmapMixin {
	@Shadow @Final BitmapProvider.Glyph this$0;

	@WrapMethod(method = "isColored")
	private boolean crppackoptimizer$cachedIsColored(Operation<Boolean> original) {
		BitmapProvider.ImageDataHolder holder = this.this$0.imageData();
		if (holder != null && holder.image != null && !holder.image.isClosed()) {
			return original.call();
		}
		if (holder instanceof LazyBitmapImageMetadata metadata) {
			return metadata.crppackoptimizer$isColored();
		}
		return true;
	}

	@WrapOperation(
		method = "upload",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/platform/NativeImage;getWidth()I"
		)
	)
	private int crppackoptimizer$cachedImageWidth(NativeImage image, Operation<Integer> original) {
		if (image != null && !image.isClosed()) {
			return original.call(image);
		}
		BitmapProvider.ImageDataHolder holder = this.this$0.imageData();
		if (holder instanceof LazyBitmapImageMetadata metadata) {
			return metadata.crppackoptimizer$imageWidth();
		}
		return Math.max(1, this.this$0.width());
	}

	@WrapOperation(
		method = "upload",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/platform/NativeImage;getHeight()I"
		)
	)
	private int crppackoptimizer$cachedImageHeight(NativeImage image, Operation<Integer> original) {
		if (image != null && !image.isClosed()) {
			return original.call(image);
		}
		BitmapProvider.ImageDataHolder holder = this.this$0.imageData();
		if (holder instanceof LazyBitmapImageMetadata metadata) {
			return metadata.crppackoptimizer$imageHeight();
		}
		return Math.max(1, this.this$0.height());
	}
}

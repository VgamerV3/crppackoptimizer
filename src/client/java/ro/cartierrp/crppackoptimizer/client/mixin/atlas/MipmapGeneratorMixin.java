package ro.cartierrp.crppackoptimizer.client.mixin.atlas;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.MipmapGenerator;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.platform.Transparency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Skips redundant BFS {@code solidify()} work when mipmapping is disabled
 * ({@code mipLevel == 0}) and only the base level image is present.
 */
@Mixin(MipmapGenerator.class)
public abstract class MipmapGeneratorMixin {
	@Inject(method = "generateMipLevels", at = @At("HEAD"), cancellable = true)
	private static void crppackoptimizer$skipZeroMipSolidify(
		Identifier name,
		NativeImage[] images,
		int mipLevel,
		MipmapStrategy strategy,
		float alphaCutoffBias,
		Transparency transparency,
		CallbackInfoReturnable<NativeImage[]> cir
	) {
		if (mipLevel == 0 && images != null && images.length == 1) {
			cir.setReturnValue(images);
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.model;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Transparency;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.model.cuboid.FaceBakery;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FaceBakery.class)
public abstract class FaceBakeryMixin {
	@WrapOperation(
		method = "computeMaterialTransparency",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/texture/SpriteContents;computeTransparency(FFFF)Lcom/mojang/blaze3d/platform/Transparency;"
		)
	)
	private static Transparency crppackoptimizer$clampTransparencyProbe(
		SpriteContents contents,
		float u0,
		float v0,
		float u1,
		float v1,
		Operation<Transparency> original
	) {
		if (!FeatureFlags.modelUvTransparencyClampEnabled()) {
			return original.call(contents, u0, v0, u1, v1);
		}
		float minU = Math.clamp(Math.min(u0, u1), 0.0f, 1.0f);
		float minV = Math.clamp(Math.min(v0, v1), 0.0f, 1.0f);
		float maxU = Math.clamp(Math.max(u0, u1), 0.0f, 1.0f);
		float maxV = Math.clamp(Math.max(v0, v1), 0.0f, 1.0f);
		return original.call(contents, minU, minV, maxU, maxV);
	}
}

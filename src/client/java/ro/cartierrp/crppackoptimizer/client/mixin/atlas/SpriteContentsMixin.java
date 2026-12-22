package ro.cartierrp.crppackoptimizer.client.mixin.atlas;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Transparency;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.atlas.MipSpriteAccess;
import ro.cartierrp.crppackoptimizer.client.atlas.SpriteEvictionBridge;
import ro.cartierrp.crppackoptimizer.client.atlas.SpriteMetadataCache;
import ro.cartierrp.crppackoptimizer.client.atlas.SpriteTranslucencyMask;
import ro.cartierrp.crppackoptimizer.platform.PackForgeCompat;

import java.util.List;
import java.util.Optional;

/**
 * Records retry-owned images, exposes mip image ownership for bounded preparation,
 * and supports post-apply eviction of dead off-heap {@link NativeImage}s with a
 * compact 1-bit translucency bitset bridge for translucent sprites.
 */
@Mixin(SpriteContents.class)
public abstract class SpriteContentsMixin implements MipSpriteAccess, SpriteEvictionBridge {
	@Shadow @Final @Mutable private NativeImage originalImage;
	@Shadow private NativeImage[] byMipLevel;
	@Shadow @Final private Transparency transparency;

	@Shadow public abstract boolean isAnimated();

	@Unique private boolean crppackoptimizer$evicted;
	@Unique private SpriteTranslucencyMask crppackoptimizer$translucencyMask;

	@Override
	public NativeImage[] crppackoptimizer$mipImages() {
		return byMipLevel;
	}

	@Override
	public boolean crppackoptimizer$isEvicted() {
		return crppackoptimizer$evicted;
	}

	@Override
	public long crppackoptimizer$evictDownsampledMipLevels() {
		if (crppackoptimizer$evicted) {
			return 0L;
		}
		NativeImage orig = this.originalImage;
		NativeImage[] mips = this.byMipLevel;
		if (mips == null || mips.length <= 1) {
			return 0L;
		}
		long freedMips = 0L;
		for (int i = 1; i < mips.length; i++) {
			NativeImage mip = mips[i];
			if (mip != null && mip != orig && !mip.isClosed()) {
				freedMips += (long) mip.getWidth() * (long) mip.getHeight() * 4L;
				mip.close();
			}
			mips[i] = null;
		}
		this.byMipLevel = (orig != null && !orig.isClosed()) ? new NativeImage[] { orig } : new NativeImage[0];
		return freedMips;
	}

	@Override
	public long crppackoptimizer$evictNativeImages() {
		if (crppackoptimizer$evicted || this.isAnimated()) {
			return 0L;
		}
		NativeImage orig = this.originalImage;
		NativeImage[] mips = this.byMipLevel;

		// MoreCulling reads SpriteContents.originalImage both during CacheUtils.resetAllCache()
		// and lazily at runtime for quad translucency and item-frame culling. Retain originalImage
		// while still reclaiming downsampled mip levels (byMipLevel[1..N]).
		if (PackForgeCompat.isMoreCullingPresent()) {
			return this.crppackoptimizer$evictDownsampledMipLevels();
		}

		// Build compact translucency bitset ONLY for sprites that contain translucent pixels
		// (e.g. TRANSPARENT_AND_TRANSLUCENT vehicle glass) so lazy baking classifies quads accurately.
		if (orig != null && !orig.isClosed() && this.transparency != null && this.transparency.hasTranslucent()) {
			this.crppackoptimizer$translucencyMask = SpriteTranslucencyMask.fromImage(orig);
		}

		long freedBytes = 0L;
		if (mips != null) {
			for (int i = 0; i < mips.length; i++) {
				NativeImage mip = mips[i];
				if (mip != null && !mip.isClosed()) {
					freedBytes += (long) mip.getWidth() * (long) mip.getHeight() * 4L;
					mip.close();
				}
				mips[i] = null;
			}
			this.byMipLevel = null;
		}
		if (orig != null && !orig.isClosed()) {
			freedBytes += (long) orig.getWidth() * (long) orig.getHeight() * 4L;
			orig.close();
		}
		this.originalImage = null;
		this.crppackoptimizer$evicted = true;
		return freedBytes;
	}

	@WrapMethod(method = "computeTransparency(FFFF)Lcom/mojang/blaze3d/platform/Transparency;")
	private Transparency crppackoptimizer$computeTransparencyFromMask(
		float u0,
		float v0,
		float u1,
		float v1,
		Operation<Transparency> original
	) {
		if (!this.crppackoptimizer$evicted) {
			return original.call(u0, v0, u1, v1);
		}
		SpriteTranslucencyMask mask = this.crppackoptimizer$translucencyMask;
		if (mask != null) {
			return mask.computeTransparency(u0, v0, u1, v1);
		}
		return this.transparency != null ? this.transparency : Transparency.NONE;
	}

	@WrapMethod(method = "isTransparent(III)Z")
	private boolean crppackoptimizer$isTransparentFromMask(
		int frame,
		int x,
		int y,
		Operation<Boolean> original
	) {
		if (!this.crppackoptimizer$evicted) {
			return original.call(frame, x, y);
		}
		SpriteTranslucencyMask mask = this.crppackoptimizer$translucencyMask;
		if (mask != null) {
			return mask.isTransparent(x, y);
		}
		return this.transparency != null && this.transparency.hasTransparent();
	}

	@WrapMethod(method = "close")
	private void crppackoptimizer$safeCloseEvicted(Operation<Void> original) {
		if (this.crppackoptimizer$evicted) {
			this.crppackoptimizer$translucencyMask = null;
			return;
		}
		original.call();
	}

	@Inject(
		method = "<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/resources/metadata/animation/FrameSize;Lcom/mojang/blaze3d/platform/NativeImage;Ljava/util/Optional;Ljava/util/List;Ljava/util/Optional;)V",
		at = @At("TAIL")
	)
	private void crppackoptimizer$recordContents(
		Identifier sprite,
		FrameSize frameSize,
		NativeImage image,
		Optional<AnimationMetadataSection> animation,
		List<MetadataSectionType.WithValue<?>> additional,
		Optional<TextureMetadataSection> texture,
		CallbackInfo ci
	) {
		SpriteMetadataCache.recordConstructed(
			(SpriteContents) (Object) this,
			sprite,
			frameSize,
			image,
			animation,
			additional,
			texture
		);
	}

	@Inject(
		method = "<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/resources/metadata/animation/FrameSize;Lcom/mojang/blaze3d/platform/NativeImage;)V",
		at = @At("TAIL")
	)
	private void crppackoptimizer$recordSimpleContents(
		Identifier sprite,
		FrameSize frameSize,
		NativeImage image,
		CallbackInfo ci
	) {
		SpriteMetadataCache.recordConstructed(
			(SpriteContents) (Object) this,
			sprite,
			frameSize,
			image,
			Optional.empty(),
			List.of(),
			Optional.empty()
		);
	}
}

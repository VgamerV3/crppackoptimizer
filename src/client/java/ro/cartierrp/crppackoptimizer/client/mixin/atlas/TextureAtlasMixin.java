package ro.cartierrp.crppackoptimizer.client.mixin.atlas;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.client.atlas.AtlasBandCompositor;
import ro.cartierrp.crppackoptimizer.client.atlas.AtlasDiagnostics;
import ro.cartierrp.crppackoptimizer.client.atlas.AtlasReuseCache;
import ro.cartierrp.crppackoptimizer.client.atlas.SpriteEvictionBridge;
import ro.cartierrp.crppackoptimizer.client.gl.GlStateShadow;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Replaces vanilla's per-sprite temporary texture + FBO blit storm in
 * {@code uploadInitialContents()} with a reusable 8 MiB horizontal band-strip
 * {@code glTexSubImage2D} upload path with periodic flush and SDL event pumping.
 */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin extends AbstractTexture {
	@Shadow @Final private Identifier location;
	@Shadow private List<TextureAtlasSprite> sprites;
	@Shadow private int width;
	@Shadow private int height;
	@Shadow private int maxMipLevel;

	@Shadow protected abstract void uploadAnimationFrames();

	/** Test hook: -Dcrppackoptimizer.debugMaxTextureSize=N makes this GPU look like one with a smaller limit. */
	@ModifyReturnValue(method = "maxSupportedTextureSize", at = @At("RETURN"))
	private int crppackoptimizer$debugMaxTextureSize(int size) {
		return Math.min(size, Integer.getInteger("crppackoptimizer.debugMaxTextureSize", Integer.MAX_VALUE));
	}

	@WrapMethod(method = "upload")
	private void crppackoptimizer$timeUpload(SpriteLoader.Preparations preparations, Operation<Void> original) {
		if (AtlasReuseCache.consumeReusedPreparation(preparations)
			&& this.texture != null
			&& this.sprites != null
			&& !this.sprites.isEmpty()) {
			return;
		}
		AtlasDiagnostics diagnostics = AtlasDiagnostics.capture(this.location.toString());
		AtlasDiagnostics.Sample sample = diagnostics == null ? null : AtlasDiagnostics.start();
		Throwable failure = null;
		try {
			original.call(preparations);
		} catch (RuntimeException | Error error) {
			failure = error;
			throw error;
		} finally {
			if (diagnostics != null) {
				try { diagnostics.stage("upload", sample, failure); }
				finally { diagnostics.close(); }
			}
		}
	}

	@WrapMethod(method = "uploadInitialContents")
	private void crppackoptimizer$uploadViaBandStrips(Operation<Void> original) {
		if (!FeatureFlags.reloadOptimizerEnabled()
			|| !(this.texture instanceof GlTexture glTexture)
			|| this.width <= 0
			|| this.height <= 0
			|| this.sprites == null) {
			original.call();
			crppackoptimizer$releaseMipLevelsAfterUpload();
			return;
		}

		List<TextureAtlasSprite> staticSprites = new ArrayList<>(this.sprites.size());
		for (TextureAtlasSprite sprite : this.sprites) {
			if (!sprite.isAnimated()) {
				SpriteContents contents = sprite.contents();
				NativeImage[] mips = contents.byMipLevel;
				if (mips == null || mips.length <= this.maxMipLevel) {
					original.call();
					crppackoptimizer$releaseMipLevelsAfterUpload();
					return;
				}
				for (int m = 0; m <= this.maxMipLevel; m++) {
					if (mips[m] == null || mips[m].isClosed() || mips[m].format() != NativeImage.Format.RGBA) {
						original.call();
						crppackoptimizer$releaseMipLevelsAfterUpload();
						return;
					}
				}
				staticSprites.add(sprite);
			}
		}

		if (staticSprites.isEmpty()) {
			this.uploadAnimationFrames();
			crppackoptimizer$releaseMipLevelsAfterUpload();
			return;
		}

		int mip0BandH = AtlasBandCompositor.bandHeightFor(this.width, this.height, AtlasBandCompositor.DEFAULT_BAND_BYTES);
		long allocBytes = (long) this.width * (long) mip0BandH * AtlasBandCompositor.BYTES_PER_PIXEL;
		if (allocBytes <= 0 || allocBytes > Integer.MAX_VALUE) {
			original.call();
			crppackoptimizer$releaseMipLevelsAfterUpload();
			return;
		}

		ByteBuffer bandBuffer = MemoryUtil.memAlloc((int) allocBytes);
		long bandAddr = MemoryUtil.memAddress(bandBuffer);
		try {
			GlStateManager._glBindBuffer(GlStateShadow.GL_PIXEL_UNPACK_BUFFER, 0);
			GlStateManager._bindTexture(glTexture.glId());
			GlStateManager._pixelStore(GL11C.GL_UNPACK_ALIGNMENT, 4);
			GlStateManager._pixelStore(GL11C.GL_UNPACK_ROW_LENGTH, 0);
			GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_ROWS, 0);
			GlStateManager._pixelStore(GL11C.GL_UNPACK_SKIP_PIXELS, 0);

			int uploadedBands = 0;
			for (int mip = 0; mip <= this.maxMipLevel; mip++) {
				int mipW = Math.max(1, this.width >> mip);
				int mipH = Math.max(1, this.height >> mip);
				int bandH = AtlasBandCompositor.bandHeightFor(mipW, mipH, (int) allocBytes);
				int mipRowBytes = mipW * AtlasBandCompositor.BYTES_PER_PIXEL;

				for (int bandY = 0; bandY < mipH; bandY += bandH) {
					int curBandH = Math.min(bandH, mipH - bandY);
					long clearBytes = (long) mipRowBytes * (long) curBandH;
					MemoryUtil.memSet(bandAddr, 0, clearBytes);

					for (int i = 0; i < staticSprites.size(); i++) {
						TextureAtlasSprite sprite = staticSprites.get(i);
						NativeImage srcImg = sprite.contents().byMipLevel[mip];
						int sx = sprite.getX() >> mip;
						int sy = sprite.getY() >> mip;
						int pad = sprite.padding >> mip;
						AtlasBandCompositor.compositeSpriteIntoBand(
							bandAddr,
							mipW,
							bandY,
							curBandH,
							srcImg.getPointer(),
							srcImg.getWidth(),
							srcImg.getHeight(),
							sx,
							sy,
							pad
						);
					}

					bandBuffer.limit((int) clearBytes).position(0);
					GL11C.glTexSubImage2D(
						GL11C.GL_TEXTURE_2D,
						mip,
						0,
						bandY,
						mipW,
						curBandH,
						GL11C.GL_RGBA,
						GL11C.GL_UNSIGNED_BYTE,
						bandBuffer
					);

					uploadedBands++;
					if ((uploadedBands & 3) == 0) {
						GL11C.glFlush();
						crppackoptimizer$pumpWindowEvents();
					}
				}
			}

			GL11C.glFlush();
		} finally {
			MemoryUtil.memFree(bandBuffer);
		}

		this.uploadAnimationFrames();
		crppackoptimizer$releaseMipLevelsAfterUpload();
	}

	@Unique
	private void crppackoptimizer$releaseMipLevelsAfterUpload() {
		if (!FeatureFlags.reloadOptimizerEnabled() || SharedConstants.DEBUG_DUMP_TEXTURE_ATLAS || this.sprites == null) {
			return;
		}
		for (TextureAtlasSprite sprite : this.sprites) {
			if (sprite != null && sprite.contents() instanceof SpriteEvictionBridge bridge) {
				bridge.crppackoptimizer$evictDownsampledMipLevels();
			}
		}
	}

	@Unique
	private static void crppackoptimizer$pumpWindowEvents() {
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.sdlEventHandler != null && RenderSystem.isOnRenderThread()) {
			RenderSystem.pumpEvents(mc.sdlEventHandler);
		}
	}
}

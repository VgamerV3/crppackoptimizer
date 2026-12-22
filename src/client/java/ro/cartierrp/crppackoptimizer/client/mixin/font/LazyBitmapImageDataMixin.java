package ro.cartierrp.crppackoptimizer.client.mixin.font;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.providers.BitmapProvider;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.client.font.FontBitmapLruCache;
import ro.cartierrp.crppackoptimizer.client.font.LazyBitmapImageMetadata;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Optional;

/**
 * Lazily decodes bitmap font PNGs on first glyph upload, caches image dimensions
 * and color-channel metadata before off-heap eviction, and governs GPU staging
 * buffers under a 12 MiB LRU budget ({@link FontBitmapLruCache}).
 */
@Mixin(BitmapProvider.ImageDataHolder.class)
public abstract class LazyBitmapImageDataMixin
	implements FontBitmapLruCache.EvictableHolder, LazyBitmapImageMetadata {
	@Shadow @Final private Identifier identifier;
	@Shadow @Final @Mutable private NativeImage image;
	@Shadow private GpuBuffer gpuBuffer;

	@Unique private int crppackoptimizer$width;
	@Unique private int crppackoptimizer$height;
	@Unique private int crppackoptimizer$components = 4;
	@Unique private boolean crppackoptimizer$colored = true;
	@Unique private GpuBuffer crppackoptimizer$transientFallback;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void crppackoptimizer$captureImageMetadata(Identifier identifier, NativeImage image, CallbackInfo ci) {
		this.crppackoptimizer$recordMetadata(image);
	}

	@Unique
	private void crppackoptimizer$recordMetadata(NativeImage source) {
		if (source != null && !source.isClosed()) {
			this.crppackoptimizer$width = source.getWidth();
			this.crppackoptimizer$height = source.getHeight();
			int components = source.format().components();
			this.crppackoptimizer$components = components;
			this.crppackoptimizer$colored = LazyBitmapImageMetadata.isColoredComponents(components);
		}
	}

	@Override
	public int crppackoptimizer$imageWidth() {
		NativeImage img = this.image;
		if (img != null && !img.isClosed()) {
			return img.getWidth();
		}
		return Math.max(1, this.crppackoptimizer$width);
	}

	@Override
	public int crppackoptimizer$imageHeight() {
		NativeImage img = this.image;
		if (img != null && !img.isClosed()) {
			return img.getHeight();
		}
		return Math.max(1, this.crppackoptimizer$height);
	}

	@Override
	public int crppackoptimizer$imageComponents() {
		NativeImage img = this.image;
		if (img != null && !img.isClosed()) {
			return img.format().components();
		}
		return Math.max(1, this.crppackoptimizer$components);
	}

	@Override
	public boolean crppackoptimizer$isColored() {
		NativeImage img = this.image;
		if (img != null && !img.isClosed()) {
			return LazyBitmapImageMetadata.isColoredComponents(img.format().components());
		}
		return this.crppackoptimizer$colored;
	}

	@Override
	public void crppackoptimizer$evictGpuBuffer() {
		GpuBuffer buffer = this.gpuBuffer;
		this.gpuBuffer = null;
		if (buffer != null && !buffer.isClosed()) {
			FontBitmapLruCache.deferClose(buffer);
		}
	}

	@WrapMethod(method = "gpuData")
	private GpuBuffer crppackoptimizer$lazyGpuData(Operation<GpuBuffer> original) {
		if (this.gpuBuffer != null && !this.gpuBuffer.isClosed()) {
			FontBitmapLruCache.touch(this);
			return this.gpuBuffer;
		}
		this.gpuBuffer = null;
		if (this.image != null && !this.image.isClosed()) {
			this.crppackoptimizer$recordMetadata(this.image);
			GpuBuffer created = original.call();
			if (created != null && !created.isClosed() && FeatureFlags.reloadOptimizerEnabled()) {
				// Free the CPU NativeImage copy immediately after GPU upload; metadata is cached
				// above and LRU evictions lazily re-decode from ResourceManager if needed.
				NativeImage uploaded = this.image;
				this.image = null;
				if (uploaded != null && !uploaded.isClosed()) {
					uploaded.close();
				}
			}
			long bytes = created != null
				? Math.max(4L, created.size())
				: LazyBitmapImageMetadata.fallbackBufferBytes(
					this.crppackoptimizer$width,
					this.crppackoptimizer$height,
					this.crppackoptimizer$components
				);
			FontBitmapLruCache.registerAndEvict(this, bytes);
			return created;
		}

		// Decode lazily on demand from the active ResourceManager, upload to GPU buffer, and immediately close off-heap image.
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.getResourceManager() == null) {
			return this.crppackoptimizer$allocateFallbackBuffer();
		}
		Optional<Resource> resourceOpt = mc.getResourceManager().getResource(this.identifier);
		if (resourceOpt.isEmpty()) {
			// Can happen transiently while LoadingOverlay draws glyphs from an outgoing pack mid-reload.
			return this.crppackoptimizer$allocateFallbackBuffer();
		}
		try (InputStream stream = resourceOpt.get().open(); NativeImage decoded = NativeImage.read(stream)) {
			this.crppackoptimizer$recordMetadata(decoded);
			ByteBuffer pixels = decoded.getPixelBytes();
			int byteSize = pixels.remaining();
			GpuBuffer buffer = RenderSystem.getDevice().createBuffer(
				() -> "Font bitmap",
				22,
				byteSize
			);
			try (GpuBufferSlice.MappedView mapped = buffer.map(false, true)) {
				MemoryUtil.memCopy(pixels, mapped.data());
			}
			this.gpuBuffer = buffer;
			if (this.crppackoptimizer$transientFallback != null) {
				GpuBuffer oldFallback = this.crppackoptimizer$transientFallback;
				this.crppackoptimizer$transientFallback = null;
				if (!oldFallback.isClosed()) {
					FontBitmapLruCache.deferClose(oldFallback);
				}
			}
			FontBitmapLruCache.registerAndEvict(this, byteSize);
			return buffer;
		} catch (IOException exception) {
			PackForge.LOGGER.warn("Failed lazy decode of bitmap font texture; using blank fallback", exception);
			return this.crppackoptimizer$allocateFallbackBuffer();
		}
	}

	@Unique
	private GpuBuffer crppackoptimizer$allocateFallbackBuffer() {
		// Never cache the blank fallback into this.gpuBuffer so subsequent calls retry real decoding.
		GpuBuffer existing = this.crppackoptimizer$transientFallback;
		if (existing != null && !existing.isClosed()) {
			return existing;
		}
		long bytes = LazyBitmapImageMetadata.fallbackBufferBytes(
			this.crppackoptimizer$width,
			this.crppackoptimizer$height,
			this.crppackoptimizer$components
		);
		GpuBuffer buffer = RenderSystem.getDevice().createBuffer(
			() -> "Font bitmap fallback",
			22,
			bytes
		);
		try (GpuBufferSlice.MappedView mapped = buffer.map(false, true)) {
			MemoryUtil.memSet(mapped.data(), 0);
		}
		this.crppackoptimizer$transientFallback = buffer;
		return buffer;
	}

	@WrapMethod(method = "close")
	private void crppackoptimizer$safeCloseLazyHolder(Operation<Void> original) {
		FontBitmapLruCache.unregister(this);
		if (this.image != null) {
			if (!this.image.isClosed()) {
				this.image.close();
			}
			this.image = null;
		}
		if (this.gpuBuffer != null) {
			GpuBuffer buffer = this.gpuBuffer;
			this.gpuBuffer = null;
			if (!buffer.isClosed()) {
				FontBitmapLruCache.deferClose(buffer);
			}
		}
		if (this.crppackoptimizer$transientFallback != null) {
			GpuBuffer fallback = this.crppackoptimizer$transientFallback;
			this.crppackoptimizer$transientFallback = null;
			if (!fallback.isClosed()) {
				FontBitmapLruCache.deferClose(fallback);
			}
		}
	}
}

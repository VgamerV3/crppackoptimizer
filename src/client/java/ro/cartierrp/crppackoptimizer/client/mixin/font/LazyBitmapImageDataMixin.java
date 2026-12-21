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
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.client.font.FontBitmapLruCache;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Optional;

/**
 * Lazily decodes bitmap font PNGs on first glyph upload and governs their GPU
 * staging buffers under a 12 MiB LRU budget ({@link FontBitmapLruCache}).
 */
@Mixin(BitmapProvider.ImageDataHolder.class)
public abstract class LazyBitmapImageDataMixin implements FontBitmapLruCache.EvictableHolder {
	@Shadow @Final private Identifier identifier;
	@Shadow @Final @Mutable private NativeImage image;
	@Shadow private GpuBuffer gpuBuffer;

	@Override
	public void crppackoptimizer$evictGpuBuffer() {
		GpuBuffer buffer = this.gpuBuffer;
		this.gpuBuffer = null;
		if (buffer != null) {
			buffer.close();
		}
	}

	@WrapMethod(method = "gpuData")
	private GpuBuffer crppackoptimizer$lazyGpuData(Operation<GpuBuffer> original) {
		if (this.gpuBuffer != null) {
			FontBitmapLruCache.touch(this);
			return this.gpuBuffer;
		}
		if (this.image != null && !this.image.isClosed()) {
			GpuBuffer created = original.call();
			long bytes = (long) this.image.getWidth() * (long) this.image.getHeight() * 4L;
			FontBitmapLruCache.registerAndEvict(this, bytes);
			return created;
		}

		// Decode lazily on demand from the active ResourceManager, upload to GPU buffer, and immediately close off-heap image.
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.getResourceManager() == null) {
			throw new IllegalStateException("Cannot lazily decode bitmap font without active ResourceManager");
		}
		Optional<Resource> resourceOpt = mc.getResourceManager().getResource(this.identifier);
		if (resourceOpt.isEmpty()) {
			throw new IllegalStateException("Bitmap font texture missing during lazy decode");
		}
		try (InputStream stream = resourceOpt.get().open(); NativeImage decoded = NativeImage.read(stream)) {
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
			FontBitmapLruCache.registerAndEvict(this, byteSize);
			return buffer;
		} catch (IOException exception) {
			PackForge.LOGGER.warn("Failed lazy decode of bitmap font texture", exception);
			throw new IllegalStateException("Failed lazy decode of bitmap font texture", exception);
		}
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
			this.gpuBuffer.close();
			this.gpuBuffer = null;
		}
	}
}

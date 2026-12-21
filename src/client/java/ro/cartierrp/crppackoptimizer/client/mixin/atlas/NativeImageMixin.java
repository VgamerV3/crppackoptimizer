package ro.cartierrp.crppackoptimizer.client.mixin.atlas;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.platform.NativeImage;
import org.apache.commons.io.IOUtils;
import org.spongepowered.asm.mixin.Mixin;
import ro.cartierrp.crppackoptimizer.client.atlas.ResourceByteBufferReader;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reuses a thread-local off-heap {@link java.nio.ByteBuffer} across
 * {@link NativeImage#read(InputStream)} calls instead of calling
 * {@code memAlloc}/{@code memFree} for every decoded PNG sprite.
 */
@Mixin(NativeImage.class)
public abstract class NativeImageMixin {
	@WrapMethod(method = "read(Ljava/io/InputStream;)Lcom/mojang/blaze3d/platform/NativeImage;")
	private static NativeImage crppackoptimizer$readWithPooledBuffer(
		InputStream input,
		Operation<NativeImage> original
	) throws IOException {
		if (input == null || input instanceof FileInputStream) {
			return original.call(input);
		}
		try {
			return ResourceByteBufferReader.withPooledNativeBuffer(input, NativeImage::read);
		} finally {
			IOUtils.closeQuietly(input);
		}
	}
}

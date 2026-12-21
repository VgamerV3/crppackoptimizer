package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.backend.opengl.DirectStateAccess;
import com.mojang.renderpearl.backend.opengl.FrameBufferAttachment;
import com.mojang.renderpearl.backend.opengl.FrameBufferCache;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.List;

/**
 * Mixin 6b for FrameBufferCache:
 * Zero-allocation primitive-key fast lookup for the common single color + optional depth FBO case.
 */
@Mixin(FrameBufferCache.class)
public abstract class FrameBufferCacheFastKeyMixin {
	@Unique
	private final Long2IntOpenHashMap crppackoptimizer$fastSingleFbo = crppackoptimizer$createFastMap();

	@Unique
	private static Long2IntOpenHashMap crppackoptimizer$createFastMap() {
		Long2IntOpenHashMap map = new Long2IntOpenHashMap(32);
		map.defaultReturnValue(-1);
		return map;
	}

	@Unique
	private static long crppackoptimizer$packKey(int colorId, int colorMip, int depthId, int depthMip) {
		long c = ((long) (colorId & 0xFFFFFF)) | (((long) (colorMip & 0xFF)) << 24);
		long d = ((long) (depthId & 0xFFFFFF)) | (((long) (depthMip & 0xFF)) << 24);
		return c | (d << 32);
	}

	@Inject(
		method = "getFbo(Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;Ljava/util/List;Lcom/mojang/renderpearl/backend/opengl/FrameBufferAttachment;I)I",
		at = @At("HEAD"),
		cancellable = true
	)
	private void crppackoptimizer$fastLookup(
		DirectStateAccess dsa,
		List<FrameBufferAttachment> colorAttachments,
		FrameBufferAttachment depthAttachment,
		int mipOffset,
		CallbackInfoReturnable<Integer> cir
	) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled() || colorAttachments.size() != 1) {
			return;
		}
		FrameBufferAttachment color = colorAttachments.get(0);
		int colorId = color != null ? color.glId() : 0;
		int colorMip = color != null ? color.fboMipLevel() + mipOffset : 0;
		int depthId = depthAttachment != null ? depthAttachment.glId() : 0;
		int depthMip = depthAttachment != null ? depthAttachment.fboMipLevel() : 0;
		long key = crppackoptimizer$packKey(colorId, colorMip, depthId, depthMip);
		int hit = this.crppackoptimizer$fastSingleFbo.get(key);
		if (hit != -1) {
			cir.setReturnValue(hit);
		}
	}

	@Inject(
		method = "getFbo(Lcom/mojang/renderpearl/backend/opengl/DirectStateAccess;Ljava/util/List;Lcom/mojang/renderpearl/backend/opengl/FrameBufferAttachment;I)I",
		at = @At("RETURN")
	)
	private void crppackoptimizer$fastPopulate(
		DirectStateAccess dsa,
		List<FrameBufferAttachment> colorAttachments,
		FrameBufferAttachment depthAttachment,
		int mipOffset,
		CallbackInfoReturnable<Integer> cir
	) {
		if (!FeatureFlags.renderPearlGl4OptimizationsEnabled() || colorAttachments.size() != 1) {
			return;
		}
		FrameBufferAttachment color = colorAttachments.get(0);
		int colorId = color != null ? color.glId() : 0;
		int colorMip = color != null ? color.fboMipLevel() + mipOffset : 0;
		int depthId = depthAttachment != null ? depthAttachment.glId() : 0;
		int depthMip = depthAttachment != null ? depthAttachment.fboMipLevel() : 0;
		long key = crppackoptimizer$packKey(colorId, colorMip, depthId, depthMip);
		this.crppackoptimizer$fastSingleFbo.put(key, cir.getReturnValueI());
	}

	@Inject(method = "destroyFbo", at = @At("HEAD"))
	private void crppackoptimizer$invalidateFastCacheOnDestroy(FrameBufferCache.CacheKey key, CallbackInfo ci) {
		if (!this.crppackoptimizer$fastSingleFbo.isEmpty()) {
			this.crppackoptimizer$fastSingleFbo.clear();
		}
	}
}

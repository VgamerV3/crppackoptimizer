package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.backend.opengl.GlTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import ro.cartierrp.crppackoptimizer.client.gl.GlTextureMipAccess;

/**
 * Caches GL_TEXTURE_BASE_LEVEL and GL_TEXTURE_MAX_LEVEL per GlTexture.
 */
@Mixin(GlTexture.class)
public abstract class GlTextureMipCacheMixin implements GlTextureMipAccess {
	@Unique private int crppackoptimizer$baseMip = 0;
	@Unique private int crppackoptimizer$maxMip = 1000;

	@Override
	public int crppackoptimizer$getBaseMip() {
		return this.crppackoptimizer$baseMip;
	}

	@Override
	public void crppackoptimizer$setBaseMip(int level) {
		this.crppackoptimizer$baseMip = level;
	}

	@Override
	public int crppackoptimizer$getMaxMip() {
		return this.crppackoptimizer$maxMip;
	}

	@Override
	public void crppackoptimizer$setMaxMip(int level) {
		this.crppackoptimizer$maxMip = level;
	}
}

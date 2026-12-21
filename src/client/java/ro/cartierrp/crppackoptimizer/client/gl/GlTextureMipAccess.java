package ro.cartierrp.crppackoptimizer.client.gl;

/**
 * Mixin duck interface for caching GL_TEXTURE_BASE_LEVEL and GL_TEXTURE_MAX_LEVEL
 * per GlTexture to avoid redundant glTexParameteri calls during draw setup.
 */
public interface GlTextureMipAccess {
	int crppackoptimizer$getBaseMip();
	void crppackoptimizer$setBaseMip(int level);
	int crppackoptimizer$getMaxMip();
	void crppackoptimizer$setMaxMip(int level);
}

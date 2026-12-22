package ro.cartierrp.crppackoptimizer.client.atlas;

/**
 * Implemented by {@code SpriteContentsMixin} to allow post-apply eviction of
 * dead off-heap {@code NativeImage} mip chains while retaining a compact
 * translucency bitset for translucent sprites.
 */
public interface SpriteEvictionBridge {
	/**
	 * Closes off-heap {@code originalImage} and {@code byMipLevel[]} for non-animated
	 * sprites, building a compact translucency bitset beforehand if needed.
	 *
	 * @return estimated off-heap bytes freed
	 */
	long crppackoptimizer$evictNativeImages();

	/**
	 * Closes downsampled off-heap mip levels ({@code byMipLevel[1..N]}) immediately after
	 * atlas upload while keeping {@code originalImage} intact for model baking and culling.
	 *
	 * @return estimated off-heap bytes freed
	 */
	long crppackoptimizer$evictDownsampledMipLevels();

	boolean crppackoptimizer$isEvicted();
}

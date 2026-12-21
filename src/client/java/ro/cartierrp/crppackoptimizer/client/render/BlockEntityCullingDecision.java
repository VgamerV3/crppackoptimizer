package ro.cartierrp.crppackoptimizer.client.render;

/**
 * Interprets JOML {@code FrustumIntersection.intersectAab} results returned by
 * {@code Frustum.cubeInFrustum(double, double, double, double, double, double)}:
 * {@code -2} ({@code INSIDE}) and {@code -1} ({@code INTERSECT}) are visible;
 * non-negative plane indices ({@code 0..5}) are strictly outside the frustum.
 */
public final class BlockEntityCullingDecision {
	public static final int INSIDE = -2;
	public static final int INTERSECT = -1;

	private BlockEntityCullingDecision() {}

	public static boolean isOutsideFrustum(int cubeInFrustumResult) {
		return cubeInFrustumResult != INSIDE && cubeInFrustumResult != INTERSECT;
	}
}

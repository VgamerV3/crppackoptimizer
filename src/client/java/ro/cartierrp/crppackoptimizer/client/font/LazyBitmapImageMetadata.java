package ro.cartierrp.crppackoptimizer.client.font;

/**
 * Exposes cached bitmap font sheet metadata on {@code BitmapProvider.ImageDataHolder}
 * so {@code BitmapProvider$Glyph$1#isColored()} and {@code upload(...)} never dereference
 * a lazily released {@code NativeImage}.
 */
public interface LazyBitmapImageMetadata {
	int crppackoptimizer$imageWidth();

	int crppackoptimizer$imageHeight();

	int crppackoptimizer$imageComponents();

	boolean crppackoptimizer$isColored();

	/**
	 * Determines whether a bitmap font sheet should retain its off-heap {@code NativeImage}
	 * instead of evicting immediately after measurement (e.g. tiny vanilla ASCII sheets used
	 * immediately by {@code LoadingOverlay} and title UI).
	 */
	static boolean shouldRetainSmallBuiltin(String namespace, int width, int height, int components) {
		if (!"minecraft".equals(namespace) || width <= 0 || height <= 0 || components <= 0) {
			return false;
		}
		long bytes = (long) width * (long) height * (long) components;
		return bytes <= 1024L * 1024L;
	}

	/** Computes {@code isColored} from PNG channel count, matching vanilla {@code format().components() > 1}. */
	static boolean isColoredComponents(int components) {
		return components > 1;
	}

	/** Computes a safe fallback buffer size in bytes when a texture disappears mid-reload. */
	static long fallbackBufferBytes(int width, int height, int components) {
		int w = Math.max(1, width);
		int h = Math.max(1, height);
		int c = Math.max(1, Math.min(4, components));
		return Math.max(4L, (long) w * (long) h * (long) c);
	}
}

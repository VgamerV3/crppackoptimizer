package ro.cartierrp.crppackoptimizer.client.atlas;

import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.resources.Identifier;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks unchanged vanilla-only texture atlases across reloads so atlases whose
 * contributing pack stack and texture settings did not change skip decoding,
 * stitching, and GPU re-upload.
 */
public final class AtlasReuseCache {
	public record AtlasSignature(
		Identifier atlasLocation,
		Identifier definitionLocation,
		int mipLevel,
		int maxTextureSize,
		String filteringMode,
		String resourceFingerprint
	) {}

	private record CachedAtlas(AtlasSignature signature, SpriteLoader.Preparations preparations) {}

	private static final Map<Identifier, CachedAtlas> CACHED = new ConcurrentHashMap<>();
	private static final Set<SpriteLoader.Preparations> REUSED_PREPARATIONS =
		Collections.newSetFromMap(new ConcurrentHashMap<>());

	private AtlasReuseCache() {}

	public static SpriteLoader.Preparations findReusable(AtlasSignature signature) {
		if (signature == null) {
			return null;
		}
		CachedAtlas cached = CACHED.get(signature.atlasLocation());
		if (cached != null && cached.signature().equals(signature)) {
			REUSED_PREPARATIONS.add(cached.preparations());
			return cached.preparations();
		}
		return null;
	}

	public static void record(AtlasSignature signature, SpriteLoader.Preparations preparations) {
		if (signature == null || preparations == null) {
			return;
		}
		CACHED.put(signature.atlasLocation(), new CachedAtlas(signature, preparations));
	}

	public static boolean consumeReusedPreparation(SpriteLoader.Preparations preparations) {
		return preparations != null && REUSED_PREPARATIONS.remove(preparations);
	}

	public static void invalidate(Identifier atlasLocation) {
		if (atlasLocation != null) {
			CACHED.remove(atlasLocation);
		}
	}

	public static void clear() {
		CACHED.clear();
		REUSED_PREPARATIONS.clear();
	}
}

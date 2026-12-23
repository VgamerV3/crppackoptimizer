package ro.cartierrp.crppackoptimizer.client.mixin.font;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.font.GlyphProvider;
import net.minecraft.client.gui.font.providers.UnihexProvider;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import ro.cartierrp.crppackoptimizer.client.font.NonClosingGlyphProvider;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reuses the parsed {@link UnihexProvider} across resource reloads when the
 * backing {@code hexFile}, {@code sizeOverrides}, and source pack ID are unchanged.
 *
 * <p>Cached instances are wrapped in {@link NonClosingGlyphProvider} so
 * {@code FontManager.apply()} reload cleanup or outer lazy wrappers cannot close
 * the shared provider across reloads.</p>
 */
@Mixin(UnihexProvider.Definition.class)
public abstract class UnihexProviderMixin {
	@Shadow @Final private Identifier hexFile;
	@Shadow @Final private List<?> sizeOverrides;

	@Unique
	private static final ConcurrentHashMap<UnihexCacheKey, GlyphProvider> CRPPACKOPTIMIZER$UNIHEX_CACHE =
		new ConcurrentHashMap<>(2);

	@WrapMethod(method = "load")
	private GlyphProvider crppackoptimizer$reuseUnchangedUnihex(
		ResourceManager resourceManager,
		Operation<GlyphProvider> original
	) throws IOException {
		if (!FeatureFlags.reloadOptimizerEnabled() || resourceManager == null) {
			return original.call(resourceManager);
		}
		Optional<Resource> resOpt = resourceManager.getResource(this.hexFile);
		if (resOpt.isEmpty()) {
			return original.call(resourceManager);
		}
		String packId = resOpt.get().sourcePackId();
		// Only reuse immutable built-in vanilla/mod Unihex archives (never custom pack files that could change on disk).
		if (!"vanilla".equals(packId)) {
			return original.call(resourceManager);
		}
		UnihexCacheKey key = new UnihexCacheKey(this.hexFile, packId, List.copyOf(this.sizeOverrides));
		GlyphProvider cached = CRPPACKOPTIMIZER$UNIHEX_CACHE.get(key);
		if (cached != null) {
			return NonClosingGlyphProvider.wrap(cached);
		}
		GlyphProvider loaded = original.call(resourceManager);
		// Never cache a wrapper (e.g. fastboot26 LazyUnihexGlyphProvider) that can be permanently closed on reload.
		if (loaded != null && loaded.getClass() == UnihexProvider.class) {
			GlyphProvider existing = CRPPACKOPTIMIZER$UNIHEX_CACHE.putIfAbsent(key, loaded);
			return NonClosingGlyphProvider.wrap(existing != null ? existing : loaded);
		}
		return loaded;
	}

	@Unique
	private record UnihexCacheKey(Identifier hexFile, String packId, List<?> sizeOverrides) {}
}

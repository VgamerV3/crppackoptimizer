package ro.cartierrp.crppackoptimizer.client.mixin.atlas;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import ro.cartierrp.crppackoptimizer.client.atlas.AtlasReuseCache;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Skips re-decoding, re-stitching, and re-uploading auxiliary vanilla texture
 * atlases (such as beds, chests, signs, banner_patterns, paintings, shulker_boxes)
 * when no active resource pack overrides any of their sprites or definitions.
 */
@Mixin(targets = "net.minecraft.client.resources.model.sprite.AtlasManager$AtlasEntry")
public abstract class AtlasEntryReuseMixin {
	@Shadow @Final private TextureAtlas atlas;

	@Unique
	private static final Map<String, String> CRPPACKOPTIMIZER$AUXILIARY_PREFIXES = Map.ofEntries(
		Map.entry("minecraft:banner_patterns", "textures/entity/banner"),
		Map.entry("minecraft:beds", "textures/entity/bed"),
		Map.entry("minecraft:chests", "textures/entity/chest"),
		Map.entry("minecraft:decorated_pot", "textures/entity/decorated_pot"),
		Map.entry("minecraft:map_decorations", "textures/map/decorations"),
		Map.entry("minecraft:paintings", "textures/painting"),
		Map.entry("minecraft:shield_patterns", "textures/entity/shield"),
		Map.entry("minecraft:shulker_boxes", "textures/entity/shulker"),
		Map.entry("minecraft:signs", "textures/entity/signs")
	);

	@WrapMethod(method = "scheduleLoad")
	private CompletableFuture<SpriteLoader.Preparations> crppackoptimizer$skipUnchangedVanillaAtlas(
		ResourceManager resourceManager,
		Executor executor,
		int mipLevel,
		Operation<CompletableFuture<SpriteLoader.Preparations>> original
	) {
		if (!FeatureFlags.reloadOptimizerEnabled() || resourceManager == null || this.atlas == null) {
			return original.call(resourceManager, executor, mipLevel);
		}
		Identifier atlasLoc = this.atlas.location();
		String texturePrefix = CRPPACKOPTIMIZER$AUXILIARY_PREFIXES.get(atlasLoc.toString());
		if (texturePrefix == null) {
			return original.call(resourceManager, executor, mipLevel);
		}

		AtlasReuseCache.AtlasSignature signature = crppackoptimizer$buildVanillaOnlySignature(
			resourceManager, atlasLoc, texturePrefix, mipLevel
		);
		if (signature == null) {
			AtlasReuseCache.invalidate(atlasLoc);
			return original.call(resourceManager, executor, mipLevel);
		}

		if (this.atlas.getTexture() != null && this.atlas.sprites != null && !this.atlas.sprites.isEmpty()) {
			SpriteLoader.Preparations reusable = AtlasReuseCache.findReusable(signature);
			if (reusable != null) {
				return CompletableFuture.completedFuture(reusable);
			}
		}

		CompletableFuture<SpriteLoader.Preparations> future = original.call(resourceManager, executor, mipLevel);
		if (future != null) {
			future.whenComplete((prep, error) -> {
				if (error == null && prep != null) {
					AtlasReuseCache.record(signature, prep);
				} else {
					AtlasReuseCache.invalidate(atlasLoc);
				}
			});
		}
		return future;
	}

	@Unique
	private AtlasReuseCache.AtlasSignature crppackoptimizer$buildVanillaOnlySignature(
		ResourceManager resourceManager,
		Identifier atlasLoc,
		String texturePrefix,
		int mipLevel
	) {
		Identifier defFile = Identifier.fromNamespaceAndPath(atlasLoc.getNamespace(), "atlases/" + atlasLoc.getPath() + ".json");
		List<Resource> defs = resourceManager.getResourceStack(defFile);
		if (defs.isEmpty()) {
			return null;
		}
		for (Resource def : defs) {
			if (!"vanilla".equals(def.sourcePackId())) {
				return null;
			}
		}

		Map<Identifier, Resource> textures = resourceManager.listResources(
			texturePrefix,
			id -> id.getPath().endsWith(".png") || id.getPath().endsWith(".mcmeta")
		);
		if (textures.isEmpty()) {
			return null;
		}
		StringBuilder fp = new StringBuilder(256);
		for (var entry : new TreeMap<>(textures).entrySet()) {
			if (!"vanilla".equals(entry.getValue().sourcePackId())) {
				return null;
			}
			fp.append(entry.getKey()).append(';');
		}
		Minecraft mc = Minecraft.getInstance();
		String filtering = mc != null && mc.options != null
			? String.valueOf(mc.options.textureFiltering().get())
			: "NONE";
		return new AtlasReuseCache.AtlasSignature(
			atlasLoc,
			defFile,
			mipLevel,
			this.atlas.maxSupportedTextureSize(),
			filtering,
			Integer.toHexString(fp.toString().hashCode()) + ":" + textures.size()
		);
	}
}

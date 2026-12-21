package ro.cartierrp.crppackoptimizer.client.mixin.model;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BlockStateModelLoader;
import net.minecraft.client.resources.model.ClientItemInfoLoader;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Group;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.atlas.NativeMemoryPurge;
import ro.cartierrp.crppackoptimizer.client.atlas.SpriteEvictionBridge;
import ro.cartierrp.crppackoptimizer.client.model.FastCuboidModelParser;
import ro.cartierrp.crppackoptimizer.client.model.ItemModelBakeDeduplicator;
import ro.cartierrp.crppackoptimizer.client.model.ModelSourceDiagnostics;
import ro.cartierrp.crppackoptimizer.client.render.ItemDisplayRenderCache;
import ro.cartierrp.crppackoptimizer.concurrent.CoalescingExecutor;
import ro.cartierrp.crppackoptimizer.concurrent.ModelSchedulingPlan;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.platform.PackForgeCompat;

import java.io.Reader;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Mixin(ModelManager.class)
public abstract class ModelManagerMixin {
	@Shadow private Map<Identifier, ItemModel> bakedItemStackModels;
	@Shadow private Map<Identifier, ClientItem.Properties> itemProperties;
	@Shadow @Final private AtlasManager atlasManager;

	/**
	 * Pre-reload old-pack eviction: when a loading overlay is visible, drop references
	 * to the previous pack's baked item models before parsing the new pack so old and new
	 * model trees do not coexist at peak heap.
	 */
	@Inject(method = "reload", at = @At("HEAD"))
	private void crppackoptimizer$evictOldPackBeforeReload(
		PreparableReloadListener.SharedState sharedState,
		Executor backgroundExecutor,
		PreparableReloadListener.PreparationBarrier barrier,
		Executor gameExecutor,
		CallbackInfoReturnable<CompletableFuture<Void>> cir
	) {
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return;
		}
		ItemModelBakeDeduplicator.clear();
		ItemDisplayRenderCache.clear();
		Minecraft mc = Minecraft.getInstance();
		if (mc != null && mc.gui != null && mc.gui.overlay() != null) {
			this.bakedItemStackModels = Map.of();
			this.itemProperties = Map.of();
		}
	}

	/**
	 * Releases the unbaked block-model map immediately after dependency discovery so
	 * {@code ModelManager.reload()}'s downstream logging closure does not pin unbaked ASTs
	 * in heap across baking.
	 */
	@Inject(method = "discoverModelDependencies", at = @At("RETURN"))
	private static void crppackoptimizer$releaseUnbakedMapAfterDiscovery(
		Map<Identifier, UnbakedModel> unbakedModels,
		BlockStateModelLoader.LoadedModels blockStates,
		ClientItemInfoLoader.LoadedClientInfos clientInfos,
		CallbackInfoReturnable<?> cir
	) {
		if (FeatureFlags.reloadOptimizerEnabled() && unbakedModels != null) {
			try {
				unbakedModels.clear();
			} catch (UnsupportedOperationException ignored) {
				// Unmodifiable map: leave untouched.
			}
		}
	}

	/**
	 * Strictly after {@code ModelManager.apply()} finishes (and after all eager
	 * {@code BlockStateModel}s and {@code builtin/generated} item models have baked),
	 * evict dead off-heap {@code NativeImage} mip chains on non-animated atlas sprites
	 * (building compact 1-bit translucency bitsets for translucent sprites) and purge
	 * jemalloc arenas.
	 */
	@Inject(method = "apply", at = @At("TAIL"))
	private void crppackoptimizer$evictSpriteImagesPostApply(CallbackInfo ci) {
		ItemModelBakeDeduplicator.clear();
		ItemDisplayRenderCache.clear();
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return;
		}
		if (this.atlasManager != null) {
			this.atlasManager.forEach((id, atlas) -> {
				if (atlas == null || atlas.sprites == null) {
					return;
				}
				for (TextureAtlasSprite sprite : atlas.sprites) {
					if (sprite != null && !sprite.isAnimated()
						&& sprite.contents() instanceof SpriteEvictionBridge bridge) {
						bridge.crppackoptimizer$evictNativeImages();
					}
				}
			});
		}
		NativeMemoryPurge.purgePostReload();
	}

	@WrapOperation(
		method = "reload",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/resources/model/ModelManager;loadBlockModels(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"
		)
	)
	private CompletableFuture<Map<Identifier, UnbakedModel>> crppackoptimizer$loadBlockModelsBatched(
		ResourceManager manager,
		Executor executor,
		Operation<CompletableFuture<Map<Identifier, UnbakedModel>>> original
	) {
		return ModelSourceDiagnostics.observe(executor, observedExecutor -> {
			if (PackForgeCompat.mustPreservePlatformModelLoading()) {
				return original.call(manager, observedExecutor);
			}
			ModelSchedulingPlan plan = ModelSchedulingPlan.current();
			return switch (plan.strategy()) {
				case ORIGINAL -> original.call(manager, observedExecutor);
				case DIRECT_BATCHED -> original.call(manager, observedExecutor);
				case COALESCED_ORIGINAL -> original.call(
					manager, CoalescingExecutor.bounded(observedExecutor, plan.workerBudget()));
			};
		});
	}

	@WrapOperation(method = "*", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/resources/FileToIdConverter;listMatchingResources(Lnet/minecraft/server/packs/resources/ResourceManager;)Ljava/util/Map;"))
	private static Map<Identifier, Resource> crppackoptimizer$observeModelEnumeration(
		FileToIdConverter converter, ResourceManager manager, Operation<Map<Identifier, Resource>> original
	) {
		long start = ModelSourceDiagnostics.start();
		Map<Identifier, Resource> resources = original.call(converter, manager);
		ModelSourceDiagnostics.enumerated(resources.size(), start);
		return resources;
	}

	// 26.1-26.2 call CuboidModel directly; 26.3 routes through CuboidModel or NeoForge's parser.
	// Exactly one stable parser call must remain present rather than silently losing diagnostics.
	@Group(name = "crppackoptimizer$modelParser", min = 1, max = 1)
	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/resources/model/cuboid/CuboidModel;fromStream(Ljava/io/Reader;)Lnet/minecraft/client/resources/model/cuboid/CuboidModel;"))
	private static CuboidModel crppackoptimizer$observeOriginalModelParse(Reader reader, Operation<CuboidModel> original) {
		return ModelSourceDiagnostics.parse(reader, wrapped -> {
			if (FeatureFlags.reloadOptimizerEnabled() && !PackForgeCompat.mustPreservePlatformModelLoading()) {
				return FastCuboidModelParser.parseOrFallback(wrapped);
			}
			return original.call(wrapped);
		});
	}

	@Group(name = "crppackoptimizer$modelParser", min = 1, max = 1)
	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE", target =
		"Lnet/neoforged/neoforge/client/model/UnbakedModelParser;parse(Ljava/io/Reader;)Lnet/minecraft/client/resources/model/UnbakedModel;"))
	private static UnbakedModel crppackoptimizer$observeNeoForgeModelParse(Reader reader, Operation<UnbakedModel> original) {
		return ModelSourceDiagnostics.parse(reader, wrapped -> original.call(wrapped));
	}
}

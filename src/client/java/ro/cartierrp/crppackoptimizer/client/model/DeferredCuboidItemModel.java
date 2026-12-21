package ro.cartierrp.crppackoptimizer.client.model;

import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.dispatch.BlockModelRotation;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelDebugName;
import net.minecraft.client.resources.model.ResolvedModel;
import net.minecraft.client.resources.model.geometry.QuadCollection;
import net.minecraft.client.resources.model.geometry.UnbakedGeometry;
import net.minecraft.client.resources.model.sprite.MaterialBaker;
import net.minecraft.client.resources.model.sprite.TextureSlots;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4fc;

import java.util.List;

/**
 * Lazy-baking {@link ItemModel} wrapper for 3D cuboid item models.
 *
 * <p>Defers {@code QuadCollection} / {@code BakedQuad} / {@code ItemQuads}
 * allocation until the first {@link #update} call actually renders the item,
 * then releases the unbaked recipe references immediately after baking.</p>
 */
public final class DeferredCuboidItemModel implements ItemModel {
	private volatile ItemModel baked;
	private BakeRecipe recipe;

	public DeferredCuboidItemModel(
		UnbakedGeometry geometry,
		TextureSlots textureSlots,
		ModelRenderProperties properties,
		List<ItemTintSource> tints,
		Matrix4fc transformation,
		MaterialBaker materials,
		ModelBaker.Interner interner,
		BlockStateModelPart missingPart,
		ModelDebugName debugName
	) {
		if (geometry instanceof DeferredCuboidGeometry deferred) {
			deferred.retainDeferredUser();
		}
		this.recipe = new BakeRecipe(
			geometry,
			textureSlots,
			properties,
			ItemModelBakeDeduplicator.internTints(tints),
			transformation,
			materials,
			interner,
			missingPart,
			debugName
		);
	}

	@Override
	public void update(
		ItemStackRenderState renderState,
		ItemStack stack,
		ItemModelResolver resolver,
		ItemDisplayContext displayContext,
		ClientLevel level,
		ItemOwner owner,
		int seed
	) {
		ItemModel target = this.baked;
		if (target == null) {
			target = bakeNow();
		}
		target.update(renderState, stack, resolver, displayContext, level, owner, seed);
	}

	private synchronized ItemModel bakeNow() {
		ItemModel existing = this.baked;
		if (existing != null) {
			return existing;
		}
		BakeRecipe r = this.recipe;
		if (r == null) {
			throw new IllegalStateException("DeferredCuboidItemModel missing bake recipe");
		}
		ModelBaker lightweightBaker = new LightweightMaterialBaker(r.materials, r.interner, r.missingPart);
		QuadCollection quads = r.geometry.bake(r.textureSlots, lightweightBaker, BlockModelRotation.IDENTITY, r.debugName);
		if (r.geometry instanceof DeferredCuboidGeometry deferred) {
			deferred.releaseDeferredUser();
		}
		ItemModel created = new CuboidItemModelWrapper(r.tints, quads, r.properties, r.transformation);
		this.baked = created;
		this.recipe = null;
		return created;
	}

	public boolean isBaked() {
		return this.baked != null;
	}

	private record BakeRecipe(
		UnbakedGeometry geometry,
		TextureSlots textureSlots,
		ModelRenderProperties properties,
		List<ItemTintSource> tints,
		Matrix4fc transformation,
		MaterialBaker materials,
		ModelBaker.Interner interner,
		BlockStateModelPart missingPart,
		ModelDebugName debugName
	) {}

	/** Minimal {@link ModelBaker} adapter that avoids retaining the full ModelBakery or ResolvedModel map. */
	private static final class LightweightMaterialBaker implements ModelBaker {
		private final MaterialBaker materials;
		private final Interner interner;
		private final BlockStateModelPart missingPart;

		LightweightMaterialBaker(MaterialBaker materials, Interner interner, BlockStateModelPart missingPart) {
			this.materials = materials;
			this.interner = interner;
			this.missingPart = missingPart;
		}

		@Override
		public ResolvedModel getModel(Identifier id) {
			throw new UnsupportedOperationException("Deferred cuboid baking does not re-resolve models");
		}

		@Override
		public BlockStateModelPart missingBlockModelPart() {
			return missingPart;
		}

		@Override
		public MaterialBaker materials() {
			return materials;
		}

		@Override
		public Interner interner() {
			return interner;
		}

		@Override
		public <T> T compute(SharedOperationKey<T> key) {
			return key.compute(this);
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.model;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.math.Transformation;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ModelRenderProperties;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelDebugName;
import net.minecraft.client.resources.model.ResolvedModel;
import net.minecraft.client.resources.model.cuboid.ItemModelGenerator;
import net.minecraft.client.resources.model.cuboid.UnbakedCuboidGeometry;
import net.minecraft.client.resources.model.geometry.UnbakedGeometry;
import net.minecraft.client.resources.model.sprite.TextureSlots;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import ro.cartierrp.crppackoptimizer.client.model.DeferredCuboidGeometry;
import ro.cartierrp.crppackoptimizer.client.model.DeferredCuboidItemModel;
import ro.cartierrp.crppackoptimizer.client.model.ItemModelBakeDeduplicator;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.List;
import java.util.Optional;

/**
 * Two-tier item model baking + reload-local wrapper deduplication:
 * <ul>
 *   <li>{@code builtin/generated} models bake eagerly (before off-heap sprite eviction).</li>
 *   <li>3D cuboid item models wrap into {@link DeferredCuboidItemModel} and bake lazily on first render.</li>
 *   <li>Identical {@code (model, transform, tints)} combinations share one wrapper instance.</li>
 * </ul>
 */
@Mixin(CuboidItemModelWrapper.Unbaked.class)
public abstract class CuboidItemModelWrapperMixin {
	@Shadow @Final private Identifier model;
	@Shadow @Final private Optional<Transformation> transformation;
	@Shadow @Final private List<ItemTintSource> tints;

	@WrapMethod(method = "bake")
	private ItemModel crppackoptimizer$twoTierLazyAndDeduplicate(
		ItemModel.BakingContext context,
		Matrix4fc parentTransform,
		Operation<ItemModel> original
	) {
		if (!FeatureFlags.reloadOptimizerEnabled()) {
			return original.call(context, parentTransform);
		}
		Matrix4fc composedTransform = Transformation.compose(parentTransform, this.transformation);
		return ItemModelBakeDeduplicator.deduplicateWrapper(this.model, composedTransform, this.tints, () -> {
			ModelBaker baker = context.blockModelBaker();
			ResolvedModel resolved = baker.getModel(this.model);
			if (resolved == null || crppackoptimizer$usesItemModelGenerator(resolved)) {
				return original.call(context, parentTransform);
			}
			UnbakedGeometry geometry = resolved.getTopGeometry();
			if (!(geometry instanceof UnbakedCuboidGeometry || geometry instanceof DeferredCuboidGeometry)) {
				return original.call(context, parentTransform);
			}
			TextureSlots slots = resolved.getTopTextureSlots();
			ModelRenderProperties renderProperties = ModelRenderProperties.fromResolvedModel(baker, resolved, slots);
			String debugLabel = resolved.debugName();
			ModelDebugName lightweightDebugName = () -> debugLabel;
			return new DeferredCuboidItemModel(
				geometry,
				slots,
				renderProperties,
				this.tints,
				composedTransform,
				baker.materials(),
				baker.interner(),
				baker.missingBlockModelPart(),
				lightweightDebugName
			);
		});
	}

	@Unique
	private static boolean crppackoptimizer$usesItemModelGenerator(ResolvedModel resolved) {
		for (ResolvedModel cur = resolved; cur != null; cur = cur.parent()) {
			if (cur.wrapped() instanceof ItemModelGenerator) {
				return true;
			}
		}
		return false;
	}
}

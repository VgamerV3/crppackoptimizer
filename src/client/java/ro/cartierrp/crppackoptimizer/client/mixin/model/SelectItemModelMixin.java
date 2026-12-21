package ro.cartierrp.crppackoptimizer.client.mixin.model;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.SelectItemModel;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperty;
import net.minecraft.client.renderer.item.properties.select.TrimMaterialProperty;
import net.minecraft.util.RegistryContextSwapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import ro.cartierrp.crppackoptimizer.client.model.ItemModelBakeDeduplicator;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Shares one canonical key->slot lookup table across repeated {@link TrimMaterialProperty}
 * switches (e.g. 198 armor trim materials repeated across 168 gear_parts items), replacing
 * 168 redundant hash tables with one shared index + compact {@code ItemModel[]} array.
 */
@Mixin(SelectItemModel.UnbakedSwitch.class)
public abstract class SelectItemModelMixin<P extends SelectItemModelProperty<T>, T> {
	@Shadow @Final private P property;

	@WrapMethod(method = "createModelGetter")
	private SelectItemModel.ModelSelector<T> crppackoptimizer$shareTrimMaterialLookup(
		Object2ObjectMap<T, ItemModel> modelsByValue,
		RegistryContextSwapper swapper,
		Operation<SelectItemModel.ModelSelector<T>> original
	) {
		if (!FeatureFlags.reloadOptimizerEnabled()
			|| swapper != null
			|| !(this.property instanceof TrimMaterialProperty)
			|| modelsByValue == null
			|| modelsByValue.size() < 8) {
			return original.call(modelsByValue, swapper);
		}
		ItemModel fallback = modelsByValue.defaultReturnValue();
		ItemModelBakeDeduplicator.SharedIndexedSelector<T> selector =
			ItemModelBakeDeduplicator.SharedIndexedSelector.build(modelsByValue, fallback);
		return (value, level) -> selector.select(value);
	}
}

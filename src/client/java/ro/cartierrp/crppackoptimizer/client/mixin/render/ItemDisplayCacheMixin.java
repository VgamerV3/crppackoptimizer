package ro.cartierrp.crppackoptimizer.client.mixin.render;

import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.state.ItemDisplayEntityRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.util.WeakHashMap;

/**
 * Caches resolved ItemStackRenderState per static ItemDisplay entity to avoid
 * repeated item model lookups every frame for unchanging display props.
 */
@Mixin(DisplayRenderer.ItemDisplayRenderer.class)
public abstract class ItemDisplayCacheMixin {
	@Shadow @Final private ItemModelResolver itemModelResolver;

	@Unique
	private static final int CRPPACKOPTIMIZER$MAX_CACHE_ENTRIES = 2048;

	@Unique
	private static final WeakHashMap<Display.ItemDisplay, CachedItemEntry> CRPPACKOPTIMIZER$CACHE = new WeakHashMap<>();

	@Unique
	private record CachedItemEntry(int stackHash, ItemDisplayContext context, ItemStackRenderState state) {}

	@Inject(
		method = "extractRenderState(Lnet/minecraft/world/entity/Display$ItemDisplay;Lnet/minecraft/client/renderer/entity/state/ItemDisplayEntityRenderState;F)V",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/item/ItemModelResolver;updateForNonLiving(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/entity/Entity;)V"
		),
		cancellable = true
	)
	private void crppackoptimizer$useCachedItemRenderState(
		Display.ItemDisplay entity,
		ItemDisplayEntityRenderState renderState,
		float partialTick,
		CallbackInfo ci
	) {
		if (!FeatureFlags.displayEntityCullingEnabled()) {
			return;
		}
		Display.ItemDisplay.ItemRenderState itemState = entity.itemRenderState();
		if (itemState == null) {
			return;
		}
		ItemStack stack = itemState.itemStack();
		ItemDisplayContext context = itemState.itemTransform();
		int hash = ItemStack.hashItemAndComponents(stack);
		CachedItemEntry cached = CRPPACKOPTIMIZER$CACHE.get(entity);
		if (cached != null && cached.stackHash == hash && cached.context == context && !cached.state.isAnimated()) {
			renderState.item = cached.state;
			ci.cancel();
			return;
		}
		ItemStackRenderState fresh = new ItemStackRenderState();
		this.itemModelResolver.updateForNonLiving(fresh, stack, context, entity);
		if (!fresh.isAnimated()) {
			if (CRPPACKOPTIMIZER$CACHE.size() >= CRPPACKOPTIMIZER$MAX_CACHE_ENTRIES) {
				CRPPACKOPTIMIZER$CACHE.clear();
			}
			CRPPACKOPTIMIZER$CACHE.put(entity, new CachedItemEntry(hash, context, fresh));
		}
		renderState.item = fresh;
		ci.cancel();
	}
}

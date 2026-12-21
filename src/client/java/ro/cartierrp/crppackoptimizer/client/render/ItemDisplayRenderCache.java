package ro.cartierrp.crppackoptimizer.client.render;

import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemDisplayContext;

import java.util.WeakHashMap;

/**
 * Per-entity render-state cache for unchanging {@link Display.ItemDisplay} props.
 * Cleared automatically on every resource pack reload and server disconnect so
 * cached quads never reference evicted texture atlases.
 */
public final class ItemDisplayRenderCache {
	public static final int MAX_CACHE_ENTRIES = 2048;

	public record Entry(int stackHash, ItemDisplayContext context, ItemStackRenderState state) {}

	private static final WeakHashMap<Display.ItemDisplay, Entry> CACHE = new WeakHashMap<>();

	private ItemDisplayRenderCache() {}

	public static Entry get(Display.ItemDisplay entity) {
		return CACHE.get(entity);
	}

	public static void put(Display.ItemDisplay entity, int stackHash, ItemDisplayContext context, ItemStackRenderState state) {
		if (CACHE.size() >= MAX_CACHE_ENTRIES) {
			CACHE.clear();
		}
		CACHE.put(entity, new Entry(stackHash, context, state));
	}

	public static int size() {
		return CACHE.size();
	}

	public static void clear() {
		if (!CACHE.isEmpty()) {
			CACHE.clear();
		}
	}
}

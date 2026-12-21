package ro.cartierrp.crppackoptimizer.client.model;

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4fc;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Reload-local deduplication and canonicalization cache for item models, tint
 * lists, and shared ArmorTrim switch key tables.
 */
public final class ItemModelBakeDeduplicator {
	private static final ConcurrentHashMap<WrapperKey, ItemModel> WRAPPERS = new ConcurrentHashMap<>(4096);
	private static final ConcurrentHashMap<List<ItemTintSource>, List<ItemTintSource>> TINT_LISTS = new ConcurrentHashMap<>(64);
	private static final ConcurrentHashMap<List<Object>, CanonicalKeyIndex> TRIM_KEY_TABLES = new ConcurrentHashMap<>(8);

	private ItemModelBakeDeduplicator() {}

	public static ItemModel deduplicateWrapper(
		Identifier modelId,
		Matrix4fc transformation,
		List<ItemTintSource> tints,
		Supplier<ItemModel> factory
	) {
		List<ItemTintSource> canonicalTints = internTints(tints);
		WrapperKey key = new WrapperKey(modelId, transformation, canonicalTints);
		return WRAPPERS.computeIfAbsent(key, ignored -> factory.get());
	}

	public static List<ItemTintSource> internTints(List<ItemTintSource> tints) {
		if (tints == null || tints.isEmpty()) {
			return List.of();
		}
		List<ItemTintSource> immutable = List.copyOf(tints);
		return TINT_LISTS.computeIfAbsent(immutable, k -> k);
	}

	/**
	 * Canonicalizes a list of switch keys (such as the 198 ArmorTrim materials
	 * shared across 168 gear_parts switches) into one shared key->slot index table.
	 */
	public static CanonicalKeyIndex canonicalKeyIndex(List<?> keys) {
		List<Object> keyList = List.copyOf(keys);
		return TRIM_KEY_TABLES.computeIfAbsent(keyList, CanonicalKeyIndex::build);
	}

	public static int wrapperCacheSize() {
		return WRAPPERS.size();
	}

	public static int trimKeyTableCount() {
		return TRIM_KEY_TABLES.size();
	}

	public static void clear() {
		WRAPPERS.clear();
		TINT_LISTS.clear();
		TRIM_KEY_TABLES.clear();
	}

	private record WrapperKey(Identifier modelId, Matrix4fc transformation, List<ItemTintSource> tints) {}

	/** Immutable shared key-to-array-slot lookup table backing compact switch selectors. */
	public static final class CanonicalKeyIndex {
		private final Object2IntOpenHashMap<Object> indexByKey;

		private CanonicalKeyIndex(Object2IntOpenHashMap<Object> indexByKey) {
			this.indexByKey = indexByKey;
		}

		private static CanonicalKeyIndex build(List<Object> keys) {
			Object2IntOpenHashMap<Object> map = new Object2IntOpenHashMap<>(keys.size());
			map.defaultReturnValue(-1);
			for (int i = 0; i < keys.size(); i++) {
				map.putIfAbsent(keys.get(i), i);
			}
			map.trim();
			return new CanonicalKeyIndex(map);
		}

		public int slotOf(Object key) {
			return key == null ? -1 : indexByKey.getInt(key);
		}

		public int size() {
			return indexByKey.size();
		}
	}

	/** Compact indexed selector backed by a shared {@link CanonicalKeyIndex} + flat {@code ItemModel[]} array. */
	public static final class SharedIndexedSelector<T> {
		private final CanonicalKeyIndex keyIndex;
		private final ItemModel[] modelsBySlot;
		private final ItemModel fallback;

		public SharedIndexedSelector(CanonicalKeyIndex keyIndex, ItemModel[] modelsBySlot, ItemModel fallback) {
			this.keyIndex = keyIndex;
			this.modelsBySlot = modelsBySlot;
			this.fallback = fallback;
		}

		public ItemModel select(T key) {
			int slot = keyIndex.slotOf(key);
			if (slot < 0 || slot >= modelsBySlot.length) {
				return fallback;
			}
			ItemModel m = modelsBySlot[slot];
			return m != null ? m : fallback;
		}

		public static <T> SharedIndexedSelector<T> build(Map<T, ItemModel> map, ItemModel fallback) {
			List<T> orderedKeys = List.copyOf(map.keySet());
			CanonicalKeyIndex sharedIndex = canonicalKeyIndex(orderedKeys);
			ItemModel[] slots = new ItemModel[sharedIndex.size()];
			for (Map.Entry<T, ItemModel> e : map.entrySet()) {
				int idx = sharedIndex.slotOf(e.getKey());
				if (idx >= 0 && idx < slots.length) {
					slots[idx] = e.getValue();
				}
			}
			return new SharedIndexedSelector<>(sharedIndex, slots, fallback);
		}
	}
}

package ro.cartierrp.crppackoptimizer.client.render;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.maps.MapId;

import java.util.Set;

/**
 * 7-rule CartierRP safety whitelist ensuring interactive UI displays, vehicles,
 * outlined carriers, custom map screens, and close-range props are never culled.
 */
public final class CrpEntitySafety {
	public static final Set<String> PROTECTED_NAMESPACES = Set.of(
		"crpuis",
		"crprealism",
		"crpanimations",
		"crpdroguri",
		"crp_render"
	);
	public static final int PROTECTED_MAP_ID_MIN = 2_000_000_000;
	public static final double CLOSE_RANGE_SQ = 64.0; // 8m

	public static boolean isProtectedNamespace(String namespace) {
		return namespace != null && PROTECTED_NAMESPACES.contains(namespace);
	}

	public static boolean isProtectedMapId(int mapId) {
		return mapId >= PROTECTED_MAP_ID_MIN;
	}

	public static boolean isProtectedItem(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		Identifier modelId = stack.get(DataComponents.ITEM_MODEL);
		if (modelId != null && isProtectedNamespace(modelId.getNamespace())) {
			return true;
		}
		MapId mapId = stack.get(DataComponents.MAP_ID);
		return mapId != null && isProtectedMapId(mapId.id());
	}

	public static boolean isProtectedEntity(Entity entity, Entity cameraEntity, Entity player, double distSq) {
		if (entity == null) {
			return true;
		}
		// Rule 7: Close range (<= 8m) or vehicle
		if (distSq <= CLOSE_RANGE_SQ || entity.isVehicle()) {
			return true;
		}
		// Rule 1: Camera or player passenger / same vehicle
		if (entity == cameraEntity || entity == player) {
			return true;
		}
		if (player != null && (entity.hasPassenger(player) || entity.isPassengerOfSameVehicle(player)
			|| player.hasIndirectPassenger(entity))) {
			return true;
		}
		if (cameraEntity != null && (entity.hasPassenger(cameraEntity) || cameraEntity.hasIndirectPassenger(entity))) {
			return true;
		}
		// Rule 2: Glowing / outline carriers
		if (entity.isCurrentlyGlowing() || entity.hasGlowingTag()) {
			return true;
		}
		// Rule 3: Protected CartierRP namespaces in entity tags
		for (String tag : entity.entityTags()) {
			int colon = tag.indexOf(':');
			if (colon > 0 && isProtectedNamespace(tag.substring(0, colon))) {
				return true;
			}
		}
		// Rule 4 & 3: ItemDisplay GUI transform or protected item namespace
		if (entity instanceof Display.ItemDisplay itemDisplay) {
			Display.ItemDisplay.ItemRenderState state = itemDisplay.itemRenderState();
			if (state != null) {
				if (state.itemTransform() == ItemDisplayContext.GUI) {
					return true;
				}
				if (isProtectedItem(state.itemStack())) {
					return true;
				}
			}
		}
		// Rule 5: seeThrough TextDisplay
		if (entity instanceof Display.TextDisplay textDisplay) {
			Display.TextDisplay.TextRenderState state = textDisplay.textRenderState();
			if (state != null && (state.flags() & Display.TextDisplay.FLAG_SEE_THROUGH) != 0) {
				return true;
			}
		}
		// Rule 6: Custom map ItemFrame (MapId >= 2,000,000,000)
		if (entity instanceof ItemFrame itemFrame) {
			ItemStack held = itemFrame.getItem();
			if (isProtectedItem(held)) {
				return true;
			}
		}
		return false;
	}

	private CrpEntitySafety() {}
}

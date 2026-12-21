package ro.cartierrp.crppackoptimizer.client.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import net.minecraft.client.color.item.Constant;
import net.minecraft.client.color.item.CustomModelDataSource;
import net.minecraft.client.color.item.Dye;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.renderer.item.CompositeModel;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.EmptyModel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModels;
import net.minecraft.client.renderer.item.SelectItemModel;
import net.minecraft.client.renderer.item.properties.select.CustomModelDataProperty;
import net.minecraft.client.renderer.item.properties.select.TrimMaterialProperty;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.equipment.trim.TrimMaterial;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Streaming Gson {@link JsonReader} parser for {@link ClientItem} definitions
 * ({@code assets/<ns>/items/*.json}), bypassing DFU {@code ClientItem.CODEC} and
 * Gson DOM allocation for common model trees while falling back per-sub-object
 * on registry-backed {@code component} or custom nodes.
 */
public final class FastClientItemParser {
	private FastClientItemParser() {}

	/**
	 * Parses a {@link ClientItem} JSON string via streaming {@link JsonReader},
	 * falling back to {@code ClientItem.CODEC} only if the root or a sub-node
	 * requires full DFU/registry decoding.
	 */
	public static ClientItem parseOrFallback(String rawJson, DynamicOps<JsonElement> registryOps) {
		try {
			ClientItem fast = tryParseRoot(rawJson, registryOps);
			if (fast != null) {
				return fast;
			}
		} catch (Exception ignored) {
			// Fall back to full vanilla Codec on any edge case.
		}
		DataResult<ClientItem> res = ClientItem.CODEC.parse(registryOps, JsonParser.parseString(rawJson));
		return res.result().orElse(null);
	}

	static ClientItem tryParseRoot(String rawJson, DynamicOps<JsonElement> registryOps) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(rawJson));
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		jr.beginObject();
		ItemModel.Unbaked model = null;
		boolean handAnim = true;
		boolean oversized = false;
		float swapScale = 1.0f;

		while (jr.hasNext()) {
			String key = jr.nextName();
			switch (key) {
				case "model" -> {
					model = parseModelNode(jr, registryOps);
					if (model == null) return null;
				}
				case "hand_animation_on_swap" -> handAnim = jr.nextBoolean();
				case "oversized_in_gui" -> oversized = jr.nextBoolean();
				case "swap_animation_scale" -> swapScale = (float) jr.nextDouble();
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (model == null) {
			return null;
		}
		ClientItem.Properties props = (handAnim && !oversized && swapScale == 1.0f)
			? ClientItem.Properties.DEFAULT
			: new ClientItem.Properties(handAnim, oversized, swapScale);
		return new ClientItem(model, props);
	}

	private static ItemModel.Unbaked parseModelNode(JsonReader jr, DynamicOps<JsonElement> registryOps) throws IOException {
		// Capture only if needed? First peek type by streaming a small object buffer when needed.
		// Because JSON key order can place "type" anywhere, inspect cleanly via lightweight capture fallback on unknown types.
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		String objJson = FastCuboidModelParser.captureValueJson(jr);
		ItemModel.Unbaked fast = tryParseModelObject(objJson, registryOps);
		if (fast != null) {
			return fast;
		}
		if (registryOps == null) {
			return null;
		}
		return ItemModels.CODEC.parse(registryOps, JsonParser.parseString(objJson)).result().orElse(null);
	}

	private static ItemModel.Unbaked tryParseModelObject(String objJson, DynamicOps<JsonElement> registryOps) throws IOException {
		String type = peekStringField(objJson, "type");
		if (type == null) {
			return null;
		}
		String normalizedType = normalizeMinecraftId(type);
		return switch (normalizedType) {
			case "minecraft:model" -> parseCuboidWrapper(objJson);
			case "minecraft:empty" -> parseEmptyModel(objJson);
			case "minecraft:composite" -> parseCompositeModel(objJson, registryOps);
			case "minecraft:select" -> parseSelectModel(objJson, registryOps);
			default -> null;
		};
	}

	private static ItemModel.Unbaked parseEmptyModel(String objJson) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(objJson));
		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			if ("type".equals(k)) {
				jr.nextString();
			} else {
				return null;
			}
		}
		jr.endObject();
		return new EmptyModel.Unbaked();
	}

	private static ItemModel.Unbaked parseCuboidWrapper(String objJson) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(objJson));
		Identifier modelId = null;
		List<ItemTintSource> tints = List.of();

		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "type" -> jr.nextString();
				case "model" -> modelId = Identifier.parse(jr.nextString());
				case "tints" -> {
					tints = parseTints(jr);
					if (tints == null) return null;
				}
				default -> {
					// e.g. transformation -> delegate cleanly to vanilla Codec.
					return null;
				}
			}
		}
		jr.endObject();
		if (modelId == null) {
			return null;
		}
		return new CuboidItemModelWrapper.Unbaked(modelId, Optional.empty(), ItemModelBakeDeduplicator.internTints(tints));
	}

	private static List<ItemTintSource> parseTints(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_ARRAY) {
			return null;
		}
		List<ItemTintSource> result = new ArrayList<>(2);
		jr.beginArray();
		while (jr.hasNext()) {
			if (jr.peek() != JsonToken.BEGIN_OBJECT) {
				return null;
			}
			String tintJson = FastCuboidModelParser.captureValueJson(jr);
			ItemTintSource tint = parseSingleTint(tintJson);
			if (tint == null) {
				return null;
			}
			result.add(tint);
		}
		jr.endArray();
		return result;
	}

	private static ItemTintSource parseSingleTint(String tintJson) throws IOException {
		String type = peekStringField(tintJson, "type");
		if (type == null) {
			return null;
		}
		String norm = normalizeMinecraftId(type);
		JsonReader jr = new JsonReader(new StringReader(tintJson));
		jr.beginObject();
		return switch (norm) {
			case "minecraft:constant" -> {
				Integer value = null;
				while (jr.hasNext()) {
					String k = jr.nextName();
					if ("type".equals(k)) jr.nextString();
					else if ("value".equals(k)) value = readRgbColor(jr);
					else { yield null; }
				}
				jr.endObject();
				yield value == null ? null : new Constant(value);
			}
			case "minecraft:dye" -> {
				int def = -6265536;
				while (jr.hasNext()) {
					String k = jr.nextName();
					if ("type".equals(k)) jr.nextString();
					else if ("default".equals(k)) {
						Integer c = readRgbColor(jr);
						if (c == null) yield null;
						def = c;
					} else { yield null; }
				}
				jr.endObject();
				yield new Dye(def);
			}
			case "minecraft:custom_model_data" -> {
				int index = 0;
				int def = -1;
				while (jr.hasNext()) {
					String k = jr.nextName();
					if ("type".equals(k)) jr.nextString();
					else if ("index".equals(k)) index = jr.nextInt();
					else if ("default".equals(k)) {
						Integer c = readRgbColor(jr);
						if (c == null) yield null;
						def = c;
					} else { yield null; }
				}
				jr.endObject();
				yield new CustomModelDataSource(index, def);
			}
			default -> null;
		};
	}

	private static Integer readRgbColor(JsonReader jr) throws IOException {
		JsonToken tok = jr.peek();
		if (tok == JsonToken.NUMBER) {
			return jr.nextInt();
		}
		if (tok == JsonToken.BEGIN_ARRAY) {
			jr.beginArray();
			float r = (float) jr.nextDouble();
			float g = (float) jr.nextDouble();
			float b = (float) jr.nextDouble();
			if (jr.hasNext()) return null;
			jr.endArray();
			int ri = Math.clamp(Math.round(r * 255.0f), 0, 255);
			int gi = Math.clamp(Math.round(g * 255.0f), 0, 255);
			int bi = Math.clamp(Math.round(b * 255.0f), 0, 255);
			return (0xff << 24) | (ri << 16) | (gi << 8) | bi;
		}
		return null;
	}

	private static ItemModel.Unbaked parseCompositeModel(String objJson, DynamicOps<JsonElement> registryOps) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(objJson));
		List<ItemModel.Unbaked> models = null;
		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "type" -> jr.nextString();
				case "models" -> {
					models = new ArrayList<>();
					jr.beginArray();
					while (jr.hasNext()) {
						ItemModel.Unbaked child = parseModelNode(jr, registryOps);
						if (child == null) return null;
						models.add(child);
					}
					jr.endArray();
				}
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (models == null) {
			return null;
		}
		return new CompositeModel.Unbaked(models, Optional.empty());
	}

	private static ItemModel.Unbaked parseSelectModel(String objJson, DynamicOps<JsonElement> registryOps) throws IOException {
		String property = peekStringField(objJson, "property");
		if (property == null) {
			return null;
		}
		String normProp = normalizeMinecraftId(property);
		if ("minecraft:custom_model_data".equals(normProp)) {
			return parseCustomModelDataSelect(objJson, registryOps);
		}
		if ("minecraft:trim_material".equals(normProp)) {
			return parseTrimMaterialSelect(objJson, registryOps);
		}
		return null;
	}

	private static ItemModel.Unbaked parseCustomModelDataSelect(String objJson, DynamicOps<JsonElement> registryOps) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(objJson));
		int index = 0;
		List<SelectItemModel.SwitchCase<String>> cases = null;
		ItemModel.Unbaked fallback = null;

		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "type", "property" -> jr.nextString();
				case "index" -> index = jr.nextInt();
				case "fallback" -> {
					fallback = parseModelNode(jr, registryOps);
					if (fallback == null) return null;
				}
				case "cases" -> {
					cases = new ArrayList<>();
					jr.beginArray();
					while (jr.hasNext()) {
						SelectItemModel.SwitchCase<String> sc = parseStringCase(jr, registryOps);
						if (sc == null) return null;
						cases.add(sc);
					}
					jr.endArray();
				}
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (cases == null) {
			return null;
		}
		SelectItemModel.UnbakedSwitch<CustomModelDataProperty, String> sw =
			new SelectItemModel.UnbakedSwitch<>(new CustomModelDataProperty(index), cases);
		return new SelectItemModel.Unbaked(Optional.empty(), sw, Optional.ofNullable(fallback));
	}

	private static ItemModel.Unbaked parseTrimMaterialSelect(String objJson, DynamicOps<JsonElement> registryOps) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(objJson));
		List<SelectItemModel.SwitchCase<ResourceKey<TrimMaterial>>> cases = null;
		ItemModel.Unbaked fallback = null;

		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "type", "property" -> jr.nextString();
				case "fallback" -> {
					fallback = parseModelNode(jr, registryOps);
					if (fallback == null) return null;
				}
				case "cases" -> {
					cases = new ArrayList<>();
					jr.beginArray();
					while (jr.hasNext()) {
						SelectItemModel.SwitchCase<ResourceKey<TrimMaterial>> sc = parseTrimMaterialCase(jr, registryOps);
						if (sc == null) return null;
						cases.add(sc);
					}
					jr.endArray();
				}
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (cases == null) {
			return null;
		}
		SelectItemModel.UnbakedSwitch<TrimMaterialProperty, ResourceKey<TrimMaterial>> sw =
			new SelectItemModel.UnbakedSwitch<>(new TrimMaterialProperty(), cases);
		return new SelectItemModel.Unbaked(Optional.empty(), sw, Optional.ofNullable(fallback));
	}

	private static SelectItemModel.SwitchCase<String> parseStringCase(JsonReader jr, DynamicOps<JsonElement> registryOps) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) return null;
		List<String> when = null;
		ItemModel.Unbaked model = null;
		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "when" -> {
					if (jr.peek() == JsonToken.STRING) {
						when = List.of(jr.nextString());
					} else if (jr.peek() == JsonToken.BEGIN_ARRAY) {
						List<String> list = new ArrayList<>();
						jr.beginArray();
						while (jr.hasNext()) list.add(jr.nextString());
						jr.endArray();
						when = List.copyOf(list);
					} else {
						return null;
					}
				}
				case "model" -> {
					model = parseModelNode(jr, registryOps);
					if (model == null) return null;
				}
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (when == null || when.isEmpty() || model == null) return null;
		return new SelectItemModel.SwitchCase<>(when, model);
	}

	private static SelectItemModel.SwitchCase<ResourceKey<TrimMaterial>> parseTrimMaterialCase(
		JsonReader jr,
		DynamicOps<JsonElement> registryOps
	) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) return null;
		List<ResourceKey<TrimMaterial>> when = null;
		ItemModel.Unbaked model = null;
		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "when" -> {
					if (jr.peek() == JsonToken.STRING) {
						when = List.of(ResourceKey.create(Registries.TRIM_MATERIAL, Identifier.parse(jr.nextString())));
					} else if (jr.peek() == JsonToken.BEGIN_ARRAY) {
						List<ResourceKey<TrimMaterial>> list = new ArrayList<>();
						jr.beginArray();
						while (jr.hasNext()) {
							list.add(ResourceKey.create(Registries.TRIM_MATERIAL, Identifier.parse(jr.nextString())));
						}
						jr.endArray();
						when = List.copyOf(list);
					} else {
						return null;
					}
				}
				case "model" -> {
					model = parseModelNode(jr, registryOps);
					if (model == null) return null;
				}
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (when == null || when.isEmpty() || model == null) return null;
		return new SelectItemModel.SwitchCase<>(when, model);
	}

	private static String peekStringField(String objJson, String fieldName) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(objJson));
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			if (fieldName.equals(k)) {
				if (jr.peek() == JsonToken.STRING) {
					return jr.nextString();
				}
				return null;
			}
			jr.skipValue();
		}
		return null;
	}

	static String normalizeMinecraftId(String id) {
		return id.indexOf(':') < 0 ? "minecraft:" + id : id;
	}
}

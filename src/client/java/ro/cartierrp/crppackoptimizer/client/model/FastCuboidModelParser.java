package ro.cartierrp.crppackoptimizer.client.model;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.mojang.math.Quadrant;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.client.resources.model.cuboid.CuboidFace;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.client.resources.model.cuboid.CuboidModelElement;
import net.minecraft.client.resources.model.cuboid.CuboidRotation;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import net.minecraft.client.resources.model.cuboid.ItemTransforms;
import net.minecraft.client.resources.model.cuboid.UnbakedCuboidGeometry;
import net.minecraft.client.resources.model.geometry.UnbakedGeometry;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.client.resources.model.sprite.TextureSlots;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * Streaming Gson {@link JsonReader} parser for {@link CuboidModel} JSONs.
 *
 * <p>Bypasses Gson's DOM {@code JsonObject}/{@code JsonArray} allocation entirely.
 * For large element arrays (>= 2 KiB), stores compact UTF-8 bytes in
 * {@link DeferredCuboidGeometry} so 3D item models remain header-only until baked.
 * Falls back transparently to vanilla {@link CuboidModel#fromStream(Reader)} on any
 * unsupported field or syntax error.</p>
 */
public final class FastCuboidModelParser {
	private static final int DEFER_ELEMENTS_THRESHOLD_CHARS = 2048;
	private static final float ORIGIN_SCALE = 0.0625f;

	private FastCuboidModelParser() {}

	public static CuboidModel parseOrFallback(Reader reader) {
		String raw;
		try {
			raw = readAll(reader);
		} catch (IOException e) {
			return CuboidModel.fromStream(new StringReader(""));
		}
		try {
			CuboidModel fast = tryParse(raw, true);
			if (fast != null) {
				return fast;
			}
		} catch (Exception ignored) {
			// Fall back to vanilla deserializer for full compatibility on unusual shapes.
		}
		return CuboidModel.fromStream(new StringReader(raw));
	}

	/**
	 * Parses standard cuboid model JSON using the streaming reader and delegates any
	 * custom/platform model shapes (e.g. {@code fabric:type}) or syntax errors to
	 * {@code fallback} with a fresh {@link StringReader} over the full raw JSON.
	 */
	public static UnbakedModel parseOrDelegate(Reader reader, Function<Reader, UnbakedModel> fallback) {
		if (reader == null) {
			return fallback.apply(null);
		}
		String raw;
		try {
			raw = readAll(reader);
		} catch (IOException e) {
			return fallback.apply(new StringReader(""));
		}
		try {
			CuboidModel fast = tryParse(raw, true);
			if (fast != null) {
				return fast;
			}
		} catch (Exception ignored) {
			// Delegate custom loaders or malformed JSON to the platform deserializer.
		}
		return fallback.apply(new StringReader(raw));
	}

	public static CuboidModel tryParse(String raw, boolean allowDeferredElements) throws IOException {
		JsonReader jr = new JsonReader(new StringReader(raw));
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		jr.beginObject();

		UnbakedGeometry geometry = null;
		UnbakedModel.GuiLight guiLight = null;
		Boolean ambientOcclusion = null;
		ItemTransforms transforms = null;
		TextureSlots.Data textureSlots = TextureSlots.Data.EMPTY;
		Identifier parent = null;

		while (jr.hasNext()) {
			String name = jr.nextName();
			switch (name) {
				case "parent" -> {
					String val = jr.nextString();
					parent = val.isEmpty() ? null : Identifier.parse(val);
				}
				case "ambientocclusion" -> ambientOcclusion = jr.nextBoolean();
				case "gui_light" -> guiLight = UnbakedModel.GuiLight.getByName(jr.nextString());
				case "textures" -> textureSlots = readTextureSlots(jr);
				case "display" -> {
					transforms = readDisplayTransforms(jr);
					if (transforms == null) {
						return null;
					}
				}
				case "elements" -> {
					if (allowDeferredElements && raw.length() >= DEFER_ELEMENTS_THRESHOLD_CHARS) {
						String elementsSlice = captureValueJson(jr);
						if (elementsSlice == null) {
							return null;
						}
						geometry = new DeferredCuboidGeometry(elementsSlice.getBytes(StandardCharsets.UTF_8));
					} else {
						List<CuboidModelElement> elements = readElements(jr);
						if (elements == null) {
							return null;
						}
						geometry = new UnbakedCuboidGeometry(elements);
					}
				}
				case "credit", "texture_size", "groups", "__comment", "format_version" -> jr.skipValue();
				default -> {
					// Unknown custom model loader key (e.g. loader/overrides): delegate to vanilla.
					return null;
				}
			}
		}
		jr.endObject();
		return new CuboidModel(geometry, guiLight, ambientOcclusion, transforms, textureSlots, parent);
	}

	static List<CuboidModelElement> parseElementsJson(String elementsJson) {
		try {
			JsonReader jr = new JsonReader(new StringReader(elementsJson));
			List<CuboidModelElement> parsed = readElements(jr);
			if (parsed != null) {
				return parsed;
			}
		} catch (Exception ignored) {
			// Fall back via vanilla CuboidModel wrapper.
		}
		CuboidModel fallback = CuboidModel.fromStream(new StringReader("{\"elements\":" + elementsJson + "}"));
		if (fallback.geometry() instanceof UnbakedCuboidGeometry cuboid) {
			return cuboid.elements();
		}
		return List.of();
	}

	private static TextureSlots.Data readTextureSlots(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return TextureSlots.Data.EMPTY;
		}
		TextureSlots.Data.Builder builder = new TextureSlots.Data.Builder();
		jr.beginObject();
		while (jr.hasNext()) {
			String slot = jr.nextName();
			JsonToken tok = jr.peek();
			if (tok == JsonToken.STRING) {
				String value = jr.nextString();
				if (value.startsWith("#")) {
					builder.addReference(slot, value.substring(1));
				} else {
					builder.addTexture(slot, new Material(Identifier.parse(value)));
				}
			} else if (tok == JsonToken.BEGIN_OBJECT) {
				Identifier sprite = null;
				boolean forceTranslucent = false;
				jr.beginObject();
				while (jr.hasNext()) {
					String k = jr.nextName();
					if ("sprite".equals(k)) {
						sprite = Identifier.parse(jr.nextString());
					} else if ("force_translucent".equals(k)) {
						forceTranslucent = jr.nextBoolean();
					} else {
						jr.skipValue();
					}
				}
				jr.endObject();
				if (sprite != null) {
					builder.addTexture(slot, new Material(sprite, forceTranslucent));
				}
			} else {
				jr.skipValue();
			}
		}
		jr.endObject();
		return builder.build();
	}

	private static ItemTransforms readDisplayTransforms(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		ItemTransform thirdLeft = ItemTransform.NO_TRANSFORM;
		ItemTransform thirdRight = ItemTransform.NO_TRANSFORM;
		ItemTransform firstLeft = ItemTransform.NO_TRANSFORM;
		ItemTransform firstRight = ItemTransform.NO_TRANSFORM;
		ItemTransform head = ItemTransform.NO_TRANSFORM;
		ItemTransform gui = ItemTransform.NO_TRANSFORM;
		ItemTransform ground = ItemTransform.NO_TRANSFORM;
		ItemTransform fixed = ItemTransform.NO_TRANSFORM;
		ItemTransform onShelf = ItemTransform.NO_TRANSFORM;
		boolean hasThirdLeft = false;
		boolean hasFirstLeft = false;

		jr.beginObject();
		while (jr.hasNext()) {
			String key = jr.nextName();
			ItemTransform t = readSingleTransform(jr);
			if (t == null) {
				return null;
			}
			switch (key) {
				case "thirdperson_righthand" -> thirdRight = t;
				case "thirdperson_lefthand" -> { thirdLeft = t; hasThirdLeft = true; }
				case "firstperson_righthand" -> firstRight = t;
				case "firstperson_lefthand" -> { firstLeft = t; hasFirstLeft = true; }
				case "head" -> head = t;
				case "gui" -> gui = t;
				case "ground" -> ground = t;
				case "fixed" -> fixed = t;
				case "on_shelf" -> onShelf = t;
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (!hasThirdLeft) thirdLeft = thirdRight;
		if (!hasFirstLeft) firstLeft = firstRight;
		return new ItemTransforms(thirdLeft, thirdRight, firstLeft, firstRight, head, gui, ground, fixed, onShelf);
	}

	private static ItemTransform readSingleTransform(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		Vector3f rotation = new Vector3f(0.0f, 0.0f, 0.0f);
		Vector3f translation = new Vector3f(0.0f, 0.0f, 0.0f);
		Vector3f scale = new Vector3f(1.0f, 1.0f, 1.0f);

		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "rotation" -> readVec3(jr, rotation);
				case "translation" -> {
					readVec3(jr, translation);
					translation.mul(ORIGIN_SCALE);
					translation.set(
						Mth.clamp(translation.x, -5.0f, 5.0f),
						Mth.clamp(translation.y, -5.0f, 5.0f),
						Mth.clamp(translation.z, -5.0f, 5.0f)
					);
				}
				case "scale" -> {
					readVec3(jr, scale);
					scale.set(
						Mth.clamp(scale.x, -4.0f, 4.0f),
						Mth.clamp(scale.y, -4.0f, 4.0f),
						Mth.clamp(scale.z, -4.0f, 4.0f)
					);
				}
				default -> jr.skipValue();
			}
		}
		jr.endObject();
		return new ItemTransform(rotation, translation, scale);
	}

	private static List<CuboidModelElement> readElements(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_ARRAY) {
			return null;
		}
		List<CuboidModelElement> list = new ArrayList<>();
		jr.beginArray();
		while (jr.hasNext()) {
			CuboidModelElement element = readElement(jr);
			if (element == null) {
				return null;
			}
			list.add(element);
		}
		jr.endArray();
		return list;
	}

	private static CuboidModelElement readElement(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		Vector3f from = null;
		Vector3f to = null;
		CuboidRotation rotation = null;
		Map<Direction, CuboidFace> faces = null;
		Direction shadeOverride = null;
		int lightEmission = 0;

		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "from" -> {
					from = new Vector3f();
					readVec3(jr, from);
					if (!validExtent(from)) return null;
				}
				case "to" -> {
					to = new Vector3f();
					readVec3(jr, to);
					if (!validExtent(to)) return null;
				}
				case "rotation" -> {
					rotation = readRotation(jr);
					if (rotation == null) return null;
				}
				case "faces" -> {
					faces = readFaces(jr);
					if (faces == null) return null;
				}
				case "shade_direction_override" -> {
					shadeOverride = Direction.byName(jr.nextString());
					if (shadeOverride == null) return null;
				}
				case "light_emission" -> {
					lightEmission = jr.nextInt();
					if (lightEmission < 0 || lightEmission > 15) return null;
				}
				case "shade", "name", "color" -> jr.skipValue();
				default -> {
					return null;
				}
			}
		}
		jr.endObject();
		if (from == null || to == null || faces == null || faces.isEmpty()) {
			return null;
		}
		return new CuboidModelElement(from, to, faces, rotation, shadeOverride, lightEmission);
	}

	private static CuboidRotation readRotation(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		Vector3f origin = null;
		Direction.Axis axis = null;
		float angle = 0.0f;
		boolean hasAngle = false;
		float ex = 0.0f;
		float ey = 0.0f;
		float ez = 0.0f;
		boolean hasEuler = false;
		boolean rescale = false;

		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "origin" -> {
					origin = new Vector3f();
					readVec3(jr, origin);
					origin.mul(ORIGIN_SCALE);
				}
				case "axis" -> {
					axis = Direction.Axis.byName(jr.nextString().toLowerCase(Locale.ROOT));
					if (axis == null) return null;
				}
				case "angle" -> {
					angle = (float) jr.nextDouble();
					hasAngle = true;
				}
				case "x" -> { ex = (float) jr.nextDouble(); hasEuler = true; }
				case "y" -> { ey = (float) jr.nextDouble(); hasEuler = true; }
				case "z" -> { ez = (float) jr.nextDouble(); hasEuler = true; }
				case "rescale" -> rescale = jr.nextBoolean();
				default -> jr.skipValue();
			}
		}
		jr.endObject();
		if (origin == null) {
			return null;
		}
		CuboidRotation.RotationValue value;
		if (axis != null && hasAngle && !hasEuler) {
			value = new CuboidRotation.SingleAxisRotation(axis, angle);
		} else if (axis == null && !hasAngle && hasEuler) {
			value = new CuboidRotation.EulerXYZRotation(ex, ey, ez);
		} else {
			return null;
		}
		return new CuboidRotation(origin, value, rescale);
	}

	private static Map<Direction, CuboidFace> readFaces(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		EnumMap<Direction, CuboidFace> faces = new EnumMap<>(Direction.class);
		jr.beginObject();
		while (jr.hasNext()) {
			Direction dir = Direction.byName(jr.nextName());
			if (dir == null) {
				return null;
			}
			CuboidFace face = readFace(jr);
			if (face == null) {
				return null;
			}
			faces.put(dir, face);
		}
		jr.endObject();
		return faces;
	}

	private static CuboidFace readFace(JsonReader jr) throws IOException {
		if (jr.peek() != JsonToken.BEGIN_OBJECT) {
			return null;
		}
		Direction cull = null;
		int tintIndex = CuboidFace.NO_TINT;
		String texture = null;
		CuboidFace.UVs uvs = null;
		Quadrant rotation = Quadrant.R0;

		jr.beginObject();
		while (jr.hasNext()) {
			String k = jr.nextName();
			switch (k) {
				case "cullface" -> cull = Direction.byName(jr.nextString());
				case "tintindex" -> tintIndex = jr.nextInt();
				case "texture" -> texture = jr.nextString();
				case "uv" -> {
					jr.beginArray();
					float u0 = (float) jr.nextDouble();
					float v0 = (float) jr.nextDouble();
					float u1 = (float) jr.nextDouble();
					float v1 = (float) jr.nextDouble();
					if (jr.hasNext()) return null;
					jr.endArray();
					uvs = new CuboidFace.UVs(u0, v0, u1, v1);
				}
				case "rotation" -> rotation = Quadrant.parseJson(jr.nextInt());
				default -> jr.skipValue();
			}
		}
		jr.endObject();
		if (texture == null) {
			return null;
		}
		return new CuboidFace(cull, tintIndex, texture, uvs, rotation);
	}

	private static void readVec3(JsonReader jr, Vector3f out) throws IOException {
		jr.beginArray();
		float x = (float) jr.nextDouble();
		float y = (float) jr.nextDouble();
		float z = (float) jr.nextDouble();
		if (jr.hasNext()) {
			throw new IOException("Expected 3-element vector");
		}
		jr.endArray();
		out.set(x, y, z);
	}

	private static boolean validExtent(Vector3f v) {
		return v.x >= -16.0f && v.y >= -16.0f && v.z >= -16.0f
			&& v.x <= 32.0f && v.y <= 32.0f && v.z <= 32.0f;
	}

	/** Serializes the next JSON value from {@code jr} into a compact JSON string without building a DOM tree. */
	static String captureValueJson(JsonReader jr) throws IOException {
		StringBuilder sb = new StringBuilder(256);
		appendValue(jr, sb);
		return sb.toString();
	}

	private static void appendValue(JsonReader jr, StringBuilder sb) throws IOException {
		JsonToken token = jr.peek();
		switch (token) {
			case BEGIN_OBJECT -> {
				sb.append('{');
				jr.beginObject();
				boolean first = true;
				while (jr.hasNext()) {
					if (!first) sb.append(',');
					first = false;
					appendQuoted(jr.nextName(), sb);
					sb.append(':');
					appendValue(jr, sb);
				}
				jr.endObject();
				sb.append('}');
			}
			case BEGIN_ARRAY -> {
				sb.append('[');
				jr.beginArray();
				boolean first = true;
				while (jr.hasNext()) {
					if (!first) sb.append(',');
					first = false;
					appendValue(jr, sb);
				}
				jr.endArray();
				sb.append(']');
			}
			case STRING -> appendQuoted(jr.nextString(), sb);
			case NUMBER -> sb.append(jr.nextString());
			case BOOLEAN -> sb.append(jr.nextBoolean());
			case NULL -> {
				jr.nextNull();
				sb.append("null");
			}
			default -> throw new IOException("Unexpected JSON token: " + token);
		}
	}

	private static void appendQuoted(String value, StringBuilder sb) {
		sb.append('"');
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
				case '"' -> sb.append("\\\"");
				case '\\' -> sb.append("\\\\");
				case '\b' -> sb.append("\\b");
				case '\f' -> sb.append("\\f");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				default -> {
					if (c < 0x20) {
						sb.append(String.format("\\u%04x", (int) c));
					} else {
						sb.append(c);
					}
				}
			}
		}
		sb.append('"');
	}

	private static String readAll(Reader reader) throws IOException {
		StringBuilder sb = new StringBuilder(1024);
		char[] buf = new char[4096];
		int n;
		while ((n = reader.read(buf)) >= 0) {
			sb.append(buf, 0, n);
		}
		return sb.toString();
	}
}

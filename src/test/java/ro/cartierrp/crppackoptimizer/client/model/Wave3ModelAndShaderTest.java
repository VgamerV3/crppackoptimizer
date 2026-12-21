package ro.cartierrp.crppackoptimizer.client.model;

import net.minecraft.client.color.item.Constant;
import net.minecraft.client.renderer.item.ClientItem;
import net.minecraft.client.renderer.item.CuboidItemModelWrapper;
import net.minecraft.client.renderer.item.EmptyModel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.SelectItemModel;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.client.resources.model.cuboid.CuboidModel;
import net.minecraft.client.resources.model.cuboid.UnbakedCuboidGeometry;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ro.cartierrp.crppackoptimizer.client.shader.ShaderDiskCache;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class Wave3ModelAndShaderTest {
	@TempDir
	Path tempDir;

	@AfterEach
	void cleanup() {
		ItemModelBakeDeduplicator.clear();
		ShaderDiskCache.setRootDirectoryForTesting(null);
	}

	@Test
	void fastCuboidModelParserMatchesVanillaAndDefersLargeElements() throws Exception {
		String smallJson = """
			{
			  "parent": "minecraft:item/generated",
			  "ambientocclusion": false,
			  "gui_light": "front",
			  "textures": {
			    "0": "crp:item/sedan",
			    "particle": "#0"
			  },
			  "display": {
			    "gui": { "rotation": [30, 45, 0], "translation": [0, 1, 0], "scale": [0.5, 0.5, 0.5] }
			  },
			  "elements": [
			    {
			      "from": [0, 0, 0],
			      "to": [16, 8, 16],
			      "rotation": { "origin": [8, 8, 8], "axis": "y", "angle": 22.5, "rescale": true },
			      "light_emission": 12,
			      "faces": {
			        "north": { "uv": [0, 0, 16, 8], "texture": "#0", "rotation": 90, "tintindex": 0 }
			      }
			    }
			  ]
			}
			""";
		CuboidModel fast = FastCuboidModelParser.tryParse(smallJson, false);
		assertNotNull(fast);
		assertEquals(Identifier.parse("minecraft:item/generated"), fast.parent());
		assertEquals(Boolean.FALSE, fast.ambientOcclusion());
		assertEquals(UnbakedModel.GuiLight.FRONT, fast.guiLight());
		assertInstanceOf(UnbakedCuboidGeometry.class, fast.geometry());
		assertEquals(1, ((UnbakedCuboidGeometry) fast.geometry()).elements().size());
		assertEquals(12, ((UnbakedCuboidGeometry) fast.geometry()).elements().get(0).lightEmission());

		// Large model (> 2 KiB) keeps header-only DeferredCuboidGeometry until bake.
		StringBuilder large = new StringBuilder();
		large.append("{\"textures\":{\"0\":\"crp:item/vehicle\"},\"elements\":[");
		for (int i = 0; i < 30; i++) {
			if (i > 0) large.append(',');
			large.append("{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{\"north\":{\"uv\":[0,0,16,16],\"texture\":\"#0\"}}}");
		}
		large.append("]}");
		CuboidModel deferredModel = FastCuboidModelParser.tryParse(large.toString(), true);
		assertNotNull(deferredModel);
		assertInstanceOf(DeferredCuboidGeometry.class, deferredModel.geometry());
		DeferredCuboidGeometry deferred = (DeferredCuboidGeometry) deferredModel.geometry();
		assertTrue(deferred.rawByteLength() > 1000);
		// Shared parent geometry across two deferred child wrappers must stay alive until the last user bakes.
		deferred.retainDeferredUser();
		deferred.retainDeferredUser();
		assertEquals(2, deferred.pendingDeferredUsers());
		deferred.releaseDeferredUser();
		assertEquals(1, deferred.pendingDeferredUsers());
		assertTrue(deferred.rawByteLength() > 1000, "Shared parent geometry must not be freed while another child still needs it");
		deferred.releaseDeferredUser();
		assertEquals(0, deferred.pendingDeferredUsers());
		assertEquals(0, deferred.rawByteLength());
	}

	@Test
	void fastCuboidModelParserDelegatesCustomFabricModelsWithIntactReader() throws Exception {
		String customFabricJson = "{\"fabric:type\":\"example:custom\",\"parent\":\"minecraft:block/cube_all\"}";
		StringBuilder receivedByFallback = new StringBuilder();
		UnbakedModel sentinel = new CuboidModel(null, null, null, null, null, null);

		UnbakedModel delegated = FastCuboidModelParser.parseOrDelegate(
			new StringReader(customFabricJson),
			reader -> {
				try {
					char[] buf = new char[256];
					int n;
					while ((n = reader.read(buf)) >= 0) {
						receivedByFallback.append(buf, 0, n);
					}
				} catch (IOException e) {
					throw new RuntimeException(e);
				}
				return sentinel;
			}
		);
		assertSame(sentinel, delegated);
		assertEquals(customFabricJson, receivedByFallback.toString(),
			"Fallback deserializer must receive the complete unread JSON string");

		// Standard cuboid model parses directly without calling fallback.
		String standardJson = "{\"parent\":\"minecraft:block/button\",\"textures\":{\"texture\":\"minecraft:block/acacia_planks\"}}";
		AtomicInteger fallbackCalls = new AtomicInteger();
		UnbakedModel fast = FastCuboidModelParser.parseOrDelegate(
			new StringReader(standardJson),
			reader -> {
				fallbackCalls.incrementAndGet();
				return sentinel;
			}
		);
		assertInstanceOf(CuboidModel.class, fast);
		assertEquals(0, fallbackCalls.get());
		assertEquals(Identifier.parse("minecraft:block/button"), ((CuboidModel) fast).parent());
	}

	@Test
	void fastClientItemParserHandlesSelectTrimAndModelNodes() throws Exception {
		String itemJson = """
			{
			  "hand_animation_on_swap": false,
			  "model": {
			    "type": "minecraft:select",
			    "property": "minecraft:trim_material",
			    "cases": [
			      {
			        "when": "minecraft:iron",
			        "model": {
			          "type": "minecraft:model",
			          "model": "crp:item/vest_iron",
			          "tints": [{ "type": "minecraft:constant", "value": 16777215 }]
			        }
			      },
			      {
			        "when": ["minecraft:gold", "minecraft:diamond"],
			        "model": { "type": "minecraft:empty" }
			      }
			    ],
			    "fallback": {
			      "type": "minecraft:model",
			      "model": "crp:item/vest_default"
			    }
			  }
			}
			""";
		ClientItem parsed = FastClientItemParser.tryParseRoot(itemJson, null);
		assertNotNull(parsed);
		assertFalse(parsed.properties().handAnimationOnSwap());
		assertInstanceOf(SelectItemModel.Unbaked.class, parsed.model());
		SelectItemModel.Unbaked select = (SelectItemModel.Unbaked) parsed.model();
		assertEquals(2, select.unbakedSwitch().cases().size());
		assertInstanceOf(CuboidItemModelWrapper.Unbaked.class, select.unbakedSwitch().cases().get(0).model());
		assertInstanceOf(EmptyModel.Unbaked.class, select.unbakedSwitch().cases().get(1).model());
	}

	@Test
	void deduplicatorSharesSingleTrimKeyTableAcross168Switches() {
		List<String> trimKeys = new ArrayList<>();
		for (int i = 0; i < 198; i++) {
			trimKeys.add("trim_" + i);
		}
		ItemModel fallback = (state, stack, resolver, ctx, level, owner, seed) -> {};
		ItemModel sample = (state, stack, resolver, ctx, level, owner, seed) -> {};

		List<ItemModelBakeDeduplicator.SharedIndexedSelector<String>> selectors = new ArrayList<>();
		for (int s = 0; s < 168; s++) {
			Map<String, ItemModel> map = new LinkedHashMap<>();
			for (String k : trimKeys) {
				map.put(k, sample);
			}
			selectors.add(ItemModelBakeDeduplicator.SharedIndexedSelector.build(map, fallback));
		}
		assertEquals(1, ItemModelBakeDeduplicator.trimKeyTableCount(), "All 168 switches must share 1 canonical key table");
		assertSame(sample, selectors.get(0).select("trim_42"));
		assertSame(fallback, selectors.get(167).select("unknown_trim"));

		// Wrapper deduplication
		AtomicInteger builds = new AtomicInteger();
		Identifier id = Identifier.parse("crp:item/sedan");
		Matrix4f mat = new Matrix4f().identity();
		ItemModel w1 = ItemModelBakeDeduplicator.deduplicateWrapper(id, mat, List.of(new Constant(-1)), () -> {
			builds.incrementAndGet();
			return sample;
		});
		ItemModel w2 = ItemModelBakeDeduplicator.deduplicateWrapper(id, mat, List.of(new Constant(-1)), () -> {
			builds.incrementAndGet();
			return fallback;
		});
		assertSame(w1, w2);
		assertEquals(1, builds.get());
	}

	@Test
	void shaderDiskCacheTier1AndEncryptedTier2RoundTripAndRejectTampering() throws Exception {
		ShaderDiskCache.setRootDirectoryForTesting(tempDir.resolve("shaders"));

		String spvKey = ShaderDiskCache.sha256Hex("vertex", "void main(){}");
		byte[] fakeSpv = new byte[]{0x03, 0x02, 0x23, 0x07, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
		ShaderDiskCache.saveSpv(spvKey, fakeSpv);
		assertArrayEquals(fakeSpv, ShaderDiskCache.loadSpv(spvKey));
		// Tier 1 SPIR-V on disk must be encrypted and must not start with raw SPIR-V magic.
		Path spvPath = ShaderDiskCache.cacheRoot().resolve("spv").resolve(spvKey + ".spv");
		byte[] spvOnDisk = Files.readAllBytes(spvPath);
		assertFalse(spvOnDisk[0] == 0x03 && spvOnDisk[1] == 0x02 && spvOnDisk[2] == 0x23 && spvOnDisk[3] == 0x07);
		// Legacy unencrypted or tampered Tier 1 SPIR-V must be rejected and deleted.
		spvOnDisk[spvOnDisk.length - 1] ^= 0x33;
		Files.write(spvPath, spvOnDisk);
		assertNull(ShaderDiskCache.loadSpv(spvKey));
		assertFalse(Files.exists(spvPath));

		String glslKey = ShaderDiskCache.sha256Hex("glsl", spvKey);
		String secretGlsl = "#version 330 core\n// CRP_CUSTOM_SHADER_MARKER\nvoid main(){}\n";
		ShaderDiskCache.saveDecompiledGlsl(glslKey, secretGlsl);
		assertEquals(secretGlsl, ShaderDiskCache.loadDecompiledGlsl(glslKey));
		// Tier 1 decompiled GLSL on disk must be encrypted (no plaintext shader source).
		Path glslPath = ShaderDiskCache.cacheRoot().resolve("glsl").resolve(glslKey + ".bin");
		byte[] glslOnDisk = Files.readAllBytes(glslPath);
		assertFalse(new String(glslOnDisk, StandardCharsets.ISO_8859_1).contains("CRP_CUSTOM_SHADER_MARKER"));
		assertFalse(new String(glslOnDisk, StandardCharsets.ISO_8859_1).contains("#version"));
		// Tampering with Tier 1 GLSL must fail AES-GCM auth and delete the file.
		glslOnDisk[glslOnDisk.length - 1] ^= 0x22;
		Files.write(glslPath, glslOnDisk);
		assertNull(ShaderDiskCache.loadDecompiledGlsl(glslKey));
		assertFalse(Files.exists(glslPath));

		String progKey = ShaderDiskCache.sha256Hex("prog", "driver", glslKey);
		byte[] fakeBinary = "GPU-BINARY-BLOB-0123456789".getBytes(StandardCharsets.UTF_8);
		ShaderDiskCache.saveProgramBinary(progKey, 0x8E21, fakeBinary);

		// Encrypted file on disk must not contain plaintext GPU binary.
		Path pbinPath = ShaderDiskCache.cacheRoot().resolve("prog").resolve(progKey + ".pbin");
		byte[] onDisk = Files.readAllBytes(pbinPath);
		assertFalse(new String(onDisk, StandardCharsets.ISO_8859_1).contains("GPU-BINARY-BLOB"));

		ShaderDiskCache.ProgramBinaryEntry loaded = ShaderDiskCache.loadProgramBinary(progKey);
		assertNotNull(loaded);
		assertEquals(0x8E21, loaded.format());
		assertArrayEquals(fakeBinary, loaded.binary());

		// Flipping a single byte must fail AES-GCM auth and delete the corrupted cache file.
		onDisk[onDisk.length - 1] ^= 0x55;
		Files.write(pbinPath, onDisk);
		assertNull(ShaderDiskCache.loadProgramBinary(progKey));
		assertFalse(Files.exists(pbinPath));
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.opengl.GlDebugLabel;
import com.mojang.renderpearl.backend.opengl.GlPipelineRecompiler;
import com.mojang.renderpearl.backend.opengl.GlProgram;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL41C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import ro.cartierrp.crppackoptimizer.PackForge;
import ro.cartierrp.crppackoptimizer.client.shader.ShaderDiskCache;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tier 1 SPIRV-Cross GLSL disk cache + Tier 2 AES-256-GCM encrypted OpenGL
 * program binary cache ({@code GL_ARB_get_program_binary} / {@code GL41C}).
 *
 * <p>Tier 2 is gated by {@code GL_NUM_PROGRAM_BINARY_FORMATS > 0} and a one-time
 * startup canary round-trip test, verifies CRC32, and falls back seamlessly to
 * normal compilation and linking on any driver mismatch or link failure.</p>
 */
@Mixin(GlPipelineRecompiler.class)
public abstract class GlPipelineRecompilerMixin {
	@Shadow @Final private static boolean IS_MACOS;
	@Shadow @Final private GlDebugLabel debugLabels;
	@Shadow @Final private boolean drawParametersSupported;

	@Unique
	private static volatile String crppackoptimizer$glDriverFingerprint;

	@WrapMethod(method = "decompileShaders")
	private Map<BackendRenderPipeline.CreateInfo.Shader, String> crppackoptimizer$cachedDecompileShaders(
		BackendRenderPipeline.CreateInfo createInfo,
		Operation<Map<BackendRenderPipeline.CreateInfo.Shader, String>> original
	) {
		if (!FeatureFlags.reloadOptimizerEnabled() || createInfo == null || createInfo.shaders().isEmpty()) {
			return original.call(createInfo);
		}
		String layoutSig = crppackoptimizer$layoutSignature(createInfo);
		Map<BackendRenderPipeline.CreateInfo.Shader, String> cachedMap = new LinkedHashMap<>(createInfo.shaders().size());
		String[] keys = new String[createInfo.shaders().size()];
		boolean allHit = true;

		for (int i = 0; i < createInfo.shaders().size(); i++) {
			BackendRenderPipeline.CreateInfo.Shader shader = createInfo.shaders().get(i);
			ByteBuffer spv = shader.module().spv();
			if (spv == null) {
				allHit = false;
				break;
			}
			byte[] spvBytes = new byte[spv.remaining()];
			spv.slice().get(spvBytes);
			String key = ShaderDiskCache.sha256Hex(
				"glsl-v" + ShaderDiskCache.SCHEMA_VERSION,
				shader.module().type().name(),
				shader.entryPoint(),
				ShaderDiskCache.sha256Hex(spvBytes),
				layoutSig
			);
			keys[i] = key;
			String glsl = ShaderDiskCache.loadDecompiledGlsl(key);
			if (glsl == null) {
				allHit = false;
			} else {
				cachedMap.put(shader, glsl);
			}
		}

		if (allHit) {
			return cachedMap;
		}

		Map<BackendRenderPipeline.CreateInfo.Shader, String> decompiled = original.call(createInfo);
		if (decompiled != null) {
			for (int i = 0; i < createInfo.shaders().size(); i++) {
				BackendRenderPipeline.CreateInfo.Shader shader = createInfo.shaders().get(i);
				String glsl = decompiled.get(shader);
				if (glsl != null && keys[i] != null) {
					ShaderDiskCache.saveDecompiledGlsl(keys[i], glsl);
				}
			}
		}
		return decompiled;
	}

	@WrapMethod(method = "compileProgram")
	private GlProgram crppackoptimizer$cachedCompileProgram(
		BackendRenderPipeline.CreateInfo createInfo,
		Map<BackendRenderPipeline.CreateInfo.Shader, String> sources,
		Operation<GlProgram> original
	) {
		if (!FeatureFlags.reloadOptimizerEnabled() || createInfo == null || sources == null || sources.isEmpty()) {
			return original.call(createInfo, sources);
		}
		if (!crppackoptimizer$ensureTier2Canary()) {
			return original.call(createInfo, sources);
		}

		String programKey = crppackoptimizer$programBinaryKey(createInfo, sources);
		ShaderDiskCache.ProgramBinaryEntry cached = ShaderDiskCache.loadProgramBinary(programKey);
		if (cached != null) {
			GlProgram loaded = crppackoptimizer$tryLoadProgramBinary(createInfo, cached);
			if (loaded != null) {
				return loaded;
			}
			ShaderDiskCache.deleteProgramBinary(programKey);
		}

		GlProgram linked = original.call(createInfo, sources);
		if (linked != null && linked.getProgramId() > 0) {
			crppackoptimizer$captureProgramBinary(programKey, linked.getProgramId());
		}
		return linked;
	}

	@Unique
	private GlProgram crppackoptimizer$tryLoadProgramBinary(
		BackendRenderPipeline.CreateInfo createInfo,
		ShaderDiskCache.ProgramBinaryEntry entry
	) {
		int programId = GlStateManager.glCreateProgram();
		if (programId <= 0) {
			return null;
		}
		ByteBuffer buf = MemoryUtil.memAlloc(entry.binary().length);
		try {
			buf.put(entry.binary()).flip();
			GL41C.glProgramBinary(programId, entry.format(), buf);
			int status = GlStateManager.glGetProgrami(programId, GL20C.GL_LINK_STATUS);
			if (status != GL11C.GL_TRUE) {
				GlStateManager.glDeleteProgram(programId);
				return null;
			}
			GlProgram program = new GlProgram(programId, createInfo.name());
			program.setupBindGroupLayouts(createInfo.uniforms());
			this.debugLabels.applyLabel(program);
			return program;
		} catch (Throwable ignored) {
			GlStateManager.glDeleteProgram(programId);
			return null;
		} finally {
			MemoryUtil.memFree(buf);
		}
	}

	@Unique
	private static void crppackoptimizer$captureProgramBinary(String programKey, int programId) {
		try {
			int length = GlStateManager.glGetProgrami(programId, GL41C.GL_PROGRAM_BINARY_LENGTH);
			if (length <= 0 || length > 16 * 1024 * 1024) {
				return;
			}
			ByteBuffer buf = MemoryUtil.memAlloc(length);
			try (MemoryStack stack = MemoryStack.stackPush()) {
				IntBuffer actualLen = stack.mallocInt(1);
				IntBuffer binaryFormat = stack.mallocInt(1);
				GL41C.glGetProgramBinary(programId, actualLen, binaryFormat, buf);
				int written = actualLen.get(0);
				if (written > 0 && written <= length) {
					byte[] bytes = new byte[written];
					buf.limit(written).position(0);
					buf.get(bytes);
					ShaderDiskCache.saveProgramBinary(programKey, binaryFormat.get(0), bytes);
				}
			} finally {
				MemoryUtil.memFree(buf);
			}
		} catch (Throwable ignored) {
			// Best-effort binary capture; never fail shader linking.
		}
	}

	@Unique
	private static boolean crppackoptimizer$ensureTier2Canary() {
		Boolean status = ShaderDiskCache.tier2CanaryStatus();
		if (status != null) {
			return status;
		}
		synchronized (GlPipelineRecompilerMixin.class) {
			status = ShaderDiskCache.tier2CanaryStatus();
			if (status != null) {
				return status;
			}
			boolean passed = crppackoptimizer$runProgramBinaryCanary();
			ShaderDiskCache.setTier2CanaryPassed(passed);
			if (passed) {
				PackForge.LOGGER.info("CRPPackOptimizer: OpenGL program binary cache enabled (canary passed)");
			}
			return passed;
		}
	}

	@Unique
	private static boolean crppackoptimizer$runProgramBinaryCanary() {
		int vsh = 0;
		int fsh = 0;
		int p1 = 0;
		int p2 = 0;
		try {
			GLCapabilities caps = GL.getCapabilities();
			if (caps == null || !caps.OpenGL41) {
				return false;
			}
			int numFormats = GL11C.glGetInteger(GL41C.GL_NUM_PROGRAM_BINARY_FORMATS);
			if (numFormats <= 0) {
				return false;
			}
			vsh = GlStateManager.glCreateShader(GL20C.GL_VERTEX_SHADER);
			GlStateManager.glShaderSource(vsh, "#version 330 core\nvoid main(){gl_Position=vec4(0.0);}\n");
			GlStateManager.glCompileShader(vsh);
			if (GlStateManager.glGetShaderi(vsh, GL20C.GL_COMPILE_STATUS) != GL11C.GL_TRUE) return false;

			fsh = GlStateManager.glCreateShader(GL20C.GL_FRAGMENT_SHADER);
			GlStateManager.glShaderSource(fsh, "#version 330 core\nout vec4 c;void main(){c=vec4(1.0);}\n");
			GlStateManager.glCompileShader(fsh);
			if (GlStateManager.glGetShaderi(fsh, GL20C.GL_COMPILE_STATUS) != GL11C.GL_TRUE) return false;

			p1 = GlStateManager.glCreateProgram();
			GlStateManager.glAttachShader(p1, vsh);
			GlStateManager.glAttachShader(p1, fsh);
			GL41C.glProgramParameteri(p1, GL41C.GL_PROGRAM_BINARY_RETRIEVABLE_HINT, GL11C.GL_TRUE);
			GlStateManager.glLinkProgram(p1);
			if (GlStateManager.glGetProgrami(p1, GL20C.GL_LINK_STATUS) != GL11C.GL_TRUE) return false;

			int len = GlStateManager.glGetProgrami(p1, GL41C.GL_PROGRAM_BINARY_LENGTH);
			if (len <= 0) return false;

			ByteBuffer buf = MemoryUtil.memAlloc(len);
			try (MemoryStack stack = MemoryStack.stackPush()) {
				IntBuffer actual = stack.mallocInt(1);
				IntBuffer fmt = stack.mallocInt(1);
				GL41C.glGetProgramBinary(p1, actual, fmt, buf);
				int written = actual.get(0);
				if (written <= 0) return false;
				buf.limit(written).position(0);

				p2 = GlStateManager.glCreateProgram();
				GL41C.glProgramBinary(p2, fmt.get(0), buf);
				return GlStateManager.glGetProgrami(p2, GL20C.GL_LINK_STATUS) == GL11C.GL_TRUE;
			} finally {
				MemoryUtil.memFree(buf);
			}
		} catch (Throwable ignored) {
			return false;
		} finally {
			if (p2 > 0) GlStateManager.glDeleteProgram(p2);
			if (p1 > 0) GlStateManager.glDeleteProgram(p1);
			if (fsh > 0) GlStateManager.glDeleteShader(fsh);
			if (vsh > 0) GlStateManager.glDeleteShader(vsh);
		}
	}

	@Unique
	private String crppackoptimizer$layoutSignature(BackendRenderPipeline.CreateInfo info) {
		StringBuilder sb = new StringBuilder(128);
		sb.append(IS_MACOS).append('|').append(this.drawParametersSupported)
			.append('|').append(info.pushConstantsSize()).append('|');
		for (BindGroupLayout.UniformDescription u : info.uniforms()) {
			sb.append(u.toString()).append(';');
		}
		sb.append('|');
		for (var a : info.attribBindings()) {
			sb.append(a.toString()).append(';');
		}
		return sb.toString();
	}

	@Unique
	private String crppackoptimizer$programBinaryKey(
		BackendRenderPipeline.CreateInfo info,
		Map<BackendRenderPipeline.CreateInfo.Shader, String> sources
	) {
		String driver = crppackoptimizer$glDriverFingerprint;
		if (driver == null) {
			String vendor = GL11C.glGetString(GL11C.GL_VENDOR);
			String renderer = GL11C.glGetString(GL11C.GL_RENDERER);
			String version = GL11C.glGetString(GL11C.GL_VERSION);
			driver = (vendor == null ? "" : vendor) + "|" + (renderer == null ? "" : renderer) + "|" + (version == null ? "" : version);
			crppackoptimizer$glDriverFingerprint = driver;
		}
		StringBuilder srcAcc = new StringBuilder(512);
		for (BackendRenderPipeline.CreateInfo.Shader shader : info.shaders()) {
			srcAcc.append(shader.module().type().name()).append(':').append(sources.get(shader)).append('\n');
		}
		return ShaderDiskCache.sha256Hex("prog-v" + ShaderDiskCache.SCHEMA_VERSION, driver, crppackoptimizer$layoutSignature(info), srcAcc.toString());
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import com.mojang.renderpearl.frontend.shaders.SPIRVModule;
import com.mojang.renderpearl.util.ShaderCompileException;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import ro.cartierrp.crppackoptimizer.client.shader.IncludeSourceHashRegistry;
import ro.cartierrp.crppackoptimizer.client.shader.ShaderDiskCache;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tier 1 persistent disk cache for Shaderc-compiled SPIR-V modules (preserving
 * reflection debug names). Transitive {@code #moj_import} / {@code #include}
 * contents are hashed into the key so any pack shader edit busts the cache.
 */
@Mixin(GlslCompiler.class)
public abstract class GlslCompilerMixin {
	@Unique
	private static final Pattern CRPPACKOPTIMIZER$INCLUDE_PATTERN =
		Pattern.compile("(?m)^\\s*#(?:moj_import|include)\\s+[<\"]([^>\"]+)[>\"]");

	@Shadow @Final private boolean isZeroToOne;
	@Shadow @Final private boolean shaderDrawParameters;

	@WrapMethod(method = "compileToSpv")
	private SpvModule crppackoptimizer$cachedCompileToSpv(
		String name,
		String source,
		ShaderType shaderType,
		ShaderDefines defines,
		ShaderSource includeSource,
		Operation<SpvModule> original
	) throws ShaderCompileException {
		if (!FeatureFlags.reloadOptimizerEnabled() || source == null || shaderType == null) {
			return original.call(name, source, shaderType, defines, includeSource);
		}
		String key = crppackoptimizer$computeSpvCacheKey(name, source, shaderType, defines, includeSource);
		if (key == null) {
			return original.call(name, source, shaderType, defines, includeSource);
		}
		byte[] cached = ShaderDiskCache.loadSpv(key);
		if (cached != null && cached.length >= 20 && (cached.length & 3) == 0) {
			ByteBuffer buf = MemoryUtil.memCalloc(cached.length);
			try {
				buf.put(cached).flip();
				return new SPIRVModule(buf, shaderType);
			} catch (RuntimeException failure) {
				MemoryUtil.memFree(buf);
			}
		}

		SpvModule compiled = original.call(name, source, shaderType, defines, includeSource);
		if (compiled != null) {
			ByteBuffer spv = compiled.spv();
			if (spv != null && spv.remaining() >= 20) {
				byte[] bytes = new byte[spv.remaining()];
				ByteBuffer dup = spv.slice();
				dup.get(bytes);
				ShaderDiskCache.saveSpv(key, bytes);
			}
		}
		return compiled;
	}

	@Unique
	private String crppackoptimizer$computeSpvCacheKey(
		String name,
		String source,
		ShaderType type,
		ShaderDefines defines,
		ShaderSource includeSource
	) {
		StringBuilder sb = new StringBuilder(512);
		sb.append("v").append(ShaderDiskCache.SCHEMA_VERSION)
			.append('|').append(name == null ? "" : name)
			.append('|').append(type.name())
			.append('|').append(this.isZeroToOne)
			.append('|').append(this.shaderDrawParameters)
			.append('|');
		if (defines != null && !defines.isEmpty()) {
			TreeMap<String, String> sortedVals = new TreeMap<>(defines.values());
			for (var e : sortedVals.entrySet()) {
				sb.append(e.getKey()).append('=').append(e.getValue()).append(';');
			}
			TreeSet<String> sortedFlags = new TreeSet<>(defines.flags());
			for (String f : sortedFlags) {
				sb.append(f).append(';');
			}
		}
		String includesFingerprint = crppackoptimizer$hashTransitiveIncludes(source, includeSource);
		if (includesFingerprint == null) {
			return null;
		}
		return ShaderDiskCache.sha256Hex(sb.toString(), source, includesFingerprint);
	}

	@Unique
	private static String crppackoptimizer$hashTransitiveIncludes(String rootSource, ShaderSource includeSource) {
		if (includeSource == null) {
			return "";
		}
		ArrayDeque<String> queue = new ArrayDeque<>();
		Set<String> visited = new HashSet<>();
		StringBuilder acc = new StringBuilder();
		queue.add(rootSource);
		int guard = 0;
		while (!queue.isEmpty() && guard++ < 128) {
			String current = queue.poll();
			Matcher m = CRPPACKOPTIMIZER$INCLUDE_PATTERN.matcher(current);
			while (m.find()) {
				String rawRef = m.group(1).trim();
				if (!visited.add(rawRef)) {
					continue;
				}
				Identifier id = Identifier.tryParse(rawRef);
				if (id == null) {
					return null;
				}
				ShaderSource.CachedIncludeSource inc = includeSource.getInclude(id);
				if (inc == null) {
					return null;
				}
				String content = crppackoptimizer$readIncludeContent(inc);
				String hash = IncludeSourceHashRegistry.hashFor(inc.includeResultPtr());
				if (content == null || hash == null) {
					return null;
				}
				acc.append(rawRef).append('=').append(hash).append('\n');
				queue.add(content);
			}
		}
		return acc.toString();
	}

	@Unique
	private static String crppackoptimizer$readIncludeContent(ShaderSource.CachedIncludeSource inc) {
		return inc == null ? null : IncludeSourceHashRegistry.contentFor(inc.includeResultPtr());
	}
}

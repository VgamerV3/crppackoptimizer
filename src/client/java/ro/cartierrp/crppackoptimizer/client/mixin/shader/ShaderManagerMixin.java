package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.shader.IncludeSourceHashRegistry;
import ro.cartierrp.crppackoptimizer.client.shader.OitPipelines;
import ro.cartierrp.crppackoptimizer.client.shader.PipelineCompilePacer;
import ro.cartierrp.crppackoptimizer.client.shader.ShaderDiskCache;
import ro.cartierrp.crppackoptimizer.client.shader.VulkanPipelineCacheManager;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Skips precompiling unused Improved Transparency (OIT) pipelines when that video option is off,
 * carries over live unchanged {@link CompiledRenderPipeline}s across reloads without recompiling,
 * and paces remaining pipeline compilation in small batches to avoid GPU driver timeouts.
 */
@Mixin(ShaderManager.class)
public abstract class ShaderManagerMixin {
	@Unique
	private static final Logger CRPPACKOPTIMIZER$LOGGER = LogUtils.getLogger();

	@Unique
	private static final Map<RenderPipeline, String> CRPPACKOPTIMIZER$LIVE_FINGERPRINTS = new ConcurrentHashMap<>();

	@Unique
	private static final Map<RenderPipeline, CompiledRenderPipeline> CRPPACKOPTIMIZER$LAST_APPLIED = new ConcurrentHashMap<>();

	@Unique
	private static final Set<CompiledRenderPipeline> CRPPACKOPTIMIZER$CARRIED_OVER =
		Collections.newSetFromMap(new ConcurrentHashMap<>());

	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/RenderPipelines;requiredPipelines()Ljava/util/List;"))
	private static List<RenderPipeline> crppackoptimizer$required(Operation<List<RenderPipeline>> original) {
		return crppackoptimizer$withoutUnusedOit(original.call());
	}

	@WrapOperation(method = "*", require = 0, at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/RenderPipelines;optionalPipelines()Ljava/util/List;"))
	private static List<RenderPipeline> crppackoptimizer$optional(Operation<List<RenderPipeline>> original) {
		return crppackoptimizer$withoutUnusedOit(original.call());
	}

	@WrapOperation(
		method = "apply",
		require = 0,
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/blaze3d/pipeline/PipelineCache;close()V"
		)
	)
	private void crppackoptimizer$preserveCarriedOverPipelines(
		PipelineCache oldCache,
		Operation<Void> original
	) {
		if (oldCache != null && oldCache.cache != null && !CRPPACKOPTIMIZER$CARRIED_OVER.isEmpty()) {
			oldCache.cache.values().removeIf(CRPPACKOPTIMIZER$CARRIED_OVER::remove);
		}
		original.call(oldCache);
	}

	@Inject(method = "apply", at = @At("TAIL"), require = 0)
	private void crppackoptimizer$clearCarriedOverAfterApply(CallbackInfo ci) {
		if (!CRPPACKOPTIMIZER$CARRIED_OVER.isEmpty()) {
			CRPPACKOPTIMIZER$CARRIED_OVER.clear();
		}
		CRPPACKOPTIMIZER$LAST_APPLIED.clear();
		PipelineCache currentCache = RenderSystem.currentPipelineCache;
		if (currentCache != null && currentCache.cache != null) {
			for (var entry : currentCache.cache.entrySet()) {
				RenderPipeline key = entry.getKey();
				CompiledRenderPipeline value = entry.getValue();
				if (key != null && value != null && !value.isClosed()) {
					CRPPACKOPTIMIZER$LAST_APPLIED.put(key, value);
				}
			}
		}
		VulkanPipelineCacheManager.saveIfDirty();
	}

	@WrapMethod(method = "compilePipelines", require = 0)
	private static CompletableFuture<List<CompiledRenderPipeline>> crppackoptimizer$paceAndCarryOverCompilePipelines(
		GpuDevice device,
		ShaderSource source,
		List<RenderPipeline> pipelines,
		Executor backgroundExecutor,
		Executor renderExecutor,
		Operation<CompletableFuture<List<CompiledRenderPipeline>>> original
	) {
		if (pipelines == null || pipelines.isEmpty() || device == null) {
			return original.call(device, source, pipelines, backgroundExecutor, renderExecutor);
		}

		// Carry over live compiled pipelines whose shader sources and defines are unchanged.
		Map<RenderPipeline, CompiledRenderPipeline> reused = new IdentityHashMap<>();
		List<RenderPipeline> toCompile = new ArrayList<>(pipelines.size());
		Map<RenderPipeline, String> newFingerprints = new IdentityHashMap<>(pipelines.size());

		for (RenderPipeline pipeline : pipelines) {
			String fp = crppackoptimizer$pipelineFingerprint(pipeline, source);
			newFingerprints.put(pipeline, fp);
			if (FeatureFlags.reloadOptimizerEnabled()) {
				String prevFp = CRPPACKOPTIMIZER$LIVE_FINGERPRINTS.get(pipeline);
				CompiledRenderPipeline existing = CRPPACKOPTIMIZER$LAST_APPLIED.get(pipeline);
				if (existing != null && !existing.isClosed() && fp.equals(prevFp)) {
					reused.put(pipeline, existing);
					CRPPACKOPTIMIZER$CARRIED_OVER.add(existing);
					continue;
				}
			}
			toCompile.add(pipeline);
		}

		if (toCompile.isEmpty()) {
			List<CompiledRenderPipeline> result = new ArrayList<>(pipelines.size());
			for (RenderPipeline pipeline : pipelines) {
				result.add(reused.get(pipeline));
			}
			return CompletableFuture.completedFuture(result);
		}

		int batchSize = PipelineCompilePacer.batchSizeFor(device.getDeviceInfo());
		CompletableFuture<List<CompiledRenderPipeline>> compiledFuture = toCompile.size() <= batchSize
			? original.call(device, source, toCompile, backgroundExecutor, renderExecutor)
			: PipelineCompilePacer.compileBatched(
				toCompile,
				batchSize,
				pipeline -> device.compilePipeline(pipeline, source, backgroundExecutor),
				CompiledRenderPipeline.Pending::finishCompile,
				backgroundExecutor,
				renderExecutor
			);

		return compiledFuture.thenApply(newlyCompiled -> {
			Map<RenderPipeline, CompiledRenderPipeline> compiledByPipeline = new IdentityHashMap<>(toCompile.size());
			for (int i = 0; i < toCompile.size() && i < newlyCompiled.size(); i++) {
				CompiledRenderPipeline compiled = newlyCompiled.get(i);
				RenderPipeline rp = toCompile.get(i);
				compiledByPipeline.put(rp, compiled);
				if (compiled != null) {
					CRPPACKOPTIMIZER$LIVE_FINGERPRINTS.put(rp, newFingerprints.get(rp));
				}
			}
			List<CompiledRenderPipeline> merged = new ArrayList<>(pipelines.size());
			for (RenderPipeline pipeline : pipelines) {
				CompiledRenderPipeline hit = reused.get(pipeline);
				merged.add(hit != null ? hit : compiledByPipeline.get(pipeline));
			}
			return merged;
		});
	}

	@Unique
	private static String crppackoptimizer$pipelineFingerprint(RenderPipeline pipeline, ShaderSource source) {
		StringBuilder sb = new StringBuilder(256);
		if (pipeline.getShaderDefines() != null && !pipeline.getShaderDefines().isEmpty()) {
			TreeMap<String, String> vals = new TreeMap<>(pipeline.getShaderDefines().values());
			for (var e : vals.entrySet()) {
				sb.append(e.getKey()).append('=').append(e.getValue()).append(';');
			}
			for (String flag : new TreeSet<>(pipeline.getShaderDefines().flags())) {
				sb.append(flag).append(';');
			}
		}
		if (pipeline.getShaders() != null && source != null) {
			for (ShaderType type : ShaderType.values()) {
				Identifier id = pipeline.getShaders().get(type);
				if (id != null) {
					String shaderSrc = source.getShader(id, type);
					sb.append(type.name()).append('=').append(shaderSrc == null ? "" : ShaderDiskCache.sha256Hex(shaderSrc)).append(';');
				}
			}
		}
		if (source instanceof ShaderManager.Configs configs && configs.includeSources() != null) {
			sb.append("inc=").append(configs.includeSources().size()).append('|');
			for (var entry : new TreeMap<>(configs.includeSources()).entrySet()) {
				String incHash = crppackoptimizer$hashInclude(entry.getValue());
				sb.append(entry.getKey()).append(':').append(incHash).append(',');
			}
		} else if (source != null) {
			sb.append("src=").append(System.identityHashCode(source));
		}
		return ShaderDiskCache.sha256Hex(sb.toString());
	}

	@Unique
	private static String crppackoptimizer$hashInclude(ShaderSource.CachedIncludeSource include) {
		if (include == null) {
			return "";
		}
		String cached = IncludeSourceHashRegistry.hashFor(include.includeResultPtr());
		if (cached != null) {
			return cached;
		}
		return Integer.toHexString(System.identityHashCode(include));
	}

	@Unique
	private static List<RenderPipeline> crppackoptimizer$withoutUnusedOit(List<RenderPipeline> pipelines) {
		List<RenderPipeline> result = pipelines;
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft != null && minecraft.options != null && !minecraft.options.improvedTransparency().get()) {
			List<RenderPipeline> kept = OitPipelines.withoutOit(result, pipeline -> pipeline.getLocation().getPath());
			if (kept.size() != result.size()) {
				CRPPACKOPTIMIZER$LOGGER.info("CRPPackOptimizer: {} Improved Transparency pipelines compile on first use (option is off)",
					result.size() - kept.size());
			}
			result = kept;
		}
		if (CrpHandshakeState.isRealismExplicitlyInactive() && result != null && !result.isEmpty()) {
			List<RenderPipeline> filtered = new ArrayList<>(result.size());
			for (RenderPipeline pipeline : result) {
				if (pipeline == null || pipeline.getLocation() == null
					|| !"crprealism".equals(pipeline.getLocation().getNamespace())) {
					filtered.add(pipeline);
				}
			}
			result = filtered;
		}
		return result;
	}
}

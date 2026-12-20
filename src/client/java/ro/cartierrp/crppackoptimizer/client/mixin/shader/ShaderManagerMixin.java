package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.logging.LogUtils;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.ShaderManager;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.client.shader.OitPipelines;
import ro.cartierrp.crppackoptimizer.client.shader.PipelineCompilePacer;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Skips precompiling unused Improved Transparency (OIT) pipelines when that video option is off,
 * and paces pipeline compilation in small batches to avoid GPU driver timeouts on integrated GPUs.
 */
@Mixin(ShaderManager.class)
public abstract class ShaderManagerMixin {
	@Unique
	private static final Logger CRPPACKOPTIMIZER$LOGGER = LogUtils.getLogger();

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

	@WrapMethod(method = "compilePipelines", require = 0)
	private static CompletableFuture<List<CompiledRenderPipeline>> crppackoptimizer$paceCompilePipelines(
		GpuDevice device,
		ShaderSource source,
		List<RenderPipeline> pipelines,
		Executor backgroundExecutor,
		Executor renderExecutor,
		Operation<CompletableFuture<List<CompiledRenderPipeline>>> original
	) {
		int batchSize = PipelineCompilePacer.batchSizeFor(device != null ? device.getDeviceInfo() : null);
		if (pipelines == null || pipelines.size() <= batchSize || device == null) {
			return original.call(device, source, pipelines, backgroundExecutor, renderExecutor);
		}
		return PipelineCompilePacer.compileBatched(
			pipelines,
			batchSize,
			pipeline -> device.compilePipeline(pipeline, source, backgroundExecutor),
			CompiledRenderPipeline.Pending::finishCompile,
			backgroundExecutor,
			renderExecutor
		);
	}

	@Unique
	private static List<RenderPipeline> crppackoptimizer$withoutUnusedOit(List<RenderPipeline> pipelines) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft == null || minecraft.options == null || minecraft.options.improvedTransparency().get()) {
			return pipelines;
		}
		List<RenderPipeline> kept = OitPipelines.withoutOit(pipelines, pipeline -> pipeline.getLocation().getPath());
		if (kept.size() != pipelines.size()) {
			CRPPACKOPTIMIZER$LOGGER.info("CRPPackOptimizer: {} Improved Transparency pipelines compile on first use (option is off)",
				pipelines.size() - kept.size());
		}
		return kept;
	}
}

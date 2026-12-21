package ro.cartierrp.crppackoptimizer.client.mixin.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.frontend.shaders.PipelineBuilder;
import net.minecraft.client.renderer.ShaderDefines;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Injects {@code #define CRP_PIPELINE_TYPED} into every pipeline shader compilation
 * and {@code #define CRP_TRANSLUCENT_PASS} iff the pipeline uses
 * {@link BlendFunction#TRANSLUCENT} so Early-Z shader paths activate cleanly.
 */
@Mixin(PipelineBuilder.class)
public abstract class PipelineBuilderMixin {
	@Unique
	private static final ShaderDefines CRPPACKOPTIMIZER$OPAQUE_DEFINES = ShaderDefines.builder()
		.define("CRP_PIPELINE_TYPED")
		.build();

	@Unique
	private static final ShaderDefines CRPPACKOPTIMIZER$TRANSLUCENT_DEFINES = ShaderDefines.builder()
		.define("CRP_PIPELINE_TYPED")
		.define("CRP_TRANSLUCENT_PASS")
		.build();

	@WrapOperation(
		method = "generateBackendCreateInfo",
		at = @At(
			value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;getShaderDefines()Lnet/minecraft/client/renderer/ShaderDefines;"
		)
	)
	private ShaderDefines crppackoptimizer$injectPipelineTypedDefines(
		RenderPipeline pipeline,
		Operation<ShaderDefines> original
	) {
		ShaderDefines base = original.call(pipeline);
		boolean translucent = crppackoptimizer$hasTranslucentBlend(pipeline);
		ShaderDefines extra = translucent ? CRPPACKOPTIMIZER$TRANSLUCENT_DEFINES : CRPPACKOPTIMIZER$OPAQUE_DEFINES;
		return base == null || base.isEmpty() ? extra : base.withOverrides(extra);
	}

	@Unique
	private static boolean crppackoptimizer$hasTranslucentBlend(RenderPipeline pipeline) {
		if (pipeline == null || pipeline.getColorTargetStates() == null) {
			return false;
		}
		for (ColorTargetState target : pipeline.getColorTargetStates()) {
			if (target != null && target.blendFunction().isPresent()
				&& BlendFunction.TRANSLUCENT.equals(target.blendFunction().get())) {
				return true;
			}
		}
		return false;
	}
}

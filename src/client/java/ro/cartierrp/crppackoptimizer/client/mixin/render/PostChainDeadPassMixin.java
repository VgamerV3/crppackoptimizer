package ro.cartierrp.crppackoptimizer.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import ro.cartierrp.crppackoptimizer.client.render.WorldResolutionScaler;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

import java.util.Map;

/**
 * Skips dead crpanimations body_mark and state_copy post-processing passes when
 * crprealism is inactive.
 */
@Mixin(PostChain.class)
public abstract class PostChainDeadPassMixin {
	@Shadow @Final private Identifier id;

	@WrapOperation(
		method = "addToFrame",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/PostPass;addToFrame(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;Ljava/util/Map;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;)V"
		)
	)
	private void crppackoptimizer$skipDeadAnimationPasses(
		PostPass pass,
		FrameGraphBuilder builder,
		Map<Identifier, ResourceHandle<RenderTarget>> targets,
		GpuBufferSlice projectionSlice,
		Operation<Void> original
	) {
		if (FeatureFlags.skipDeadPostPassesEnabled()
			&& CrpHandshakeState.isRealismExplicitlyInactive()
			&& WorldResolutionScaler.isDeadAnimationPostPass(this.id, pass.name, false)) {
			return;
		}
		original.call(pass, builder, targets, projectionSlice);
	}
}

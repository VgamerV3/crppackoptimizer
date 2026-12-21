package ro.cartierrp.crppackoptimizer.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.render.BlockEntityCullingDecision;
import ro.cartierrp.crppackoptimizer.client.render.CrpEntitySafety;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Applies Display distance caps (guarded by CrpEntitySafety) and per-BlockEntity
 * frustum culling during level render-state extraction.
 */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorCullingMixin {
	@Shadow @Final private Minecraft minecraft;
	@Unique private Frustum crppackoptimizer$currentFrustum;

	@Inject(method = "extractVisibleEntities", at = @At("HEAD"))
	private void crppackoptimizer$captureFrustum(
		Camera camera,
		Frustum frustum,
		DeltaTracker deltaTracker,
		LevelRenderState state,
		CallbackInfo ci
	) {
		this.crppackoptimizer$currentFrustum = frustum;
	}

	@Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$cullDistantDisplayEntity(
		Entity entity,
		Frustum frustum,
		double camX,
		double camY,
		double camZ,
		float partialTick,
		long millis,
		CallbackInfoReturnable<Boolean> cir
	) {
		if (!(entity instanceof Display) || !FeatureFlags.displayEntityCullingEnabled()) {
			return;
		}
		double dx = entity.getX() - camX;
		double dy = entity.getY() - camY;
		double dz = entity.getZ() - camZ;
		double distSq = dx * dx + dy * dy + dz * dz;
		double maxDist = FeatureFlags.displayEntityMaxDistance();
		if (distSq <= maxDist * maxDist) {
			return;
		}
		Entity camEntity = this.minecraft != null ? this.minecraft.getCameraEntity() : null;
		Entity player = this.minecraft != null ? this.minecraft.player : null;
		if (CrpEntitySafety.isProtectedEntity(entity, camEntity, player, distSq)) {
			return;
		}
		cir.setReturnValue(false);
	}

	@WrapOperation(
		method = "extractVisibleBlockEntities",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;Z)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"
		)
	)
	private BlockEntityRenderState crppackoptimizer$frustumCullBlockEntity(
		BlockEntityRenderDispatcher dispatcher,
		BlockEntity blockEntity,
		float partialTick,
		ModelFeatureRenderer.CrumblingOverlay crumblingOverlay,
		boolean isGlobal,
		Operation<BlockEntityRenderState> original
	) {
		if (!isGlobal && FeatureFlags.blockEntityFrustumCullingEnabled()) {
			Frustum frustum = this.crppackoptimizer$currentFrustum;
			if (frustum != null) {
				BlockPos pos = blockEntity.getBlockPos();
				int inside = frustum.cubeInFrustum(
					pos.getX() - 0.5, pos.getY() - 0.5, pos.getZ() - 0.5,
					pos.getX() + 1.5, pos.getY() + 1.5, pos.getZ() + 1.5
				);
				if (BlockEntityCullingDecision.isOutsideFrustum(inside)) {
					BlockEntityRenderer<?, ?> renderer = dispatcher.getRenderer(blockEntity);
					if (renderer == null || !renderer.shouldRenderOffScreen()) {
						return null;
					}
				}
			}
		}
		return original.call(dispatcher, blockEntity, partialTick, crumblingOverlay, isGlobal);
	}
}

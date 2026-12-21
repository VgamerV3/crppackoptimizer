package ro.cartierrp.crppackoptimizer.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Transformation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.client.renderer.entity.state.DisplayEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.client.render.CrpEntitySafety;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Enables synthesized-AABB frustum culling for zero-bounds Display entities
 * (respecting CrpEntitySafety) and eliminates per-submit Quaternionf allocation.
 */
@Mixin(DisplayRenderer.class)
public abstract class DisplayRendererOptimizationMixin<T extends Display, S, ST extends DisplayEntityRenderState> {
	@Unique
	private final Quaternionf crppackoptimizer$reusedOrientation = new Quaternionf();

	@Inject(method = "affectedByCulling(Lnet/minecraft/world/entity/Display;)Z", at = @At("RETURN"), cancellable = true)
	private void crppackoptimizer$enableCullingForZeroBounds(T entity, CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() || !FeatureFlags.displayEntityCullingEnabled()) {
			return;
		}
		if (entity.getWidth() > 0.0f && entity.getHeight() > 0.0f) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		Entity cam = mc != null ? mc.getCameraEntity() : null;
		Entity player = mc != null ? mc.player : null;
		double distSq = cam != null ? entity.distanceToSqr(cam) : 0.0;
		if (CrpEntitySafety.isProtectedEntity(entity, cam, player, distSq)) {
			return;
		}
		cir.setReturnValue(true);
	}

	@Inject(
		method = "getBoundingBoxForCulling(Lnet/minecraft/world/entity/Display;F)Lnet/minecraft/world/phys/AABB;",
		at = @At("HEAD"),
		cancellable = true
	)
	private void crppackoptimizer$synthesizeBoundsWhenUnset(T entity, float partialTick, CallbackInfoReturnable<AABB> cir) {
		if (!FeatureFlags.displayEntityCullingEnabled()) {
			return;
		}
		if (entity.getWidth() > 0.0f && entity.getHeight() > 0.0f) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		Entity cam = mc != null ? mc.getCameraEntity() : null;
		Entity player = mc != null ? mc.player : null;
		double distSq = cam != null ? entity.distanceToSqr(cam) : 0.0;
		if (CrpEntitySafety.isProtectedEntity(entity, cam, player, distSq)) {
			return;
		}
		double radius = 1.25;
		Display.RenderState state = entity.renderState();
		if (state != null) {
			Transformation t = state.transformation().get(1.0f);
			if (t != null) {
				Vector3fc scale = t.scale();
				Vector3fc translation = t.translation();
				double maxScale = Math.max(Math.abs(scale.x()), Math.max(Math.abs(scale.y()), Math.abs(scale.z())));
				double transLen = Math.sqrt(
					translation.x() * translation.x()
						+ translation.y() * translation.y()
						+ translation.z() * translation.z()
				);
				radius = Math.max(0.75, Math.min(16.0, maxScale * 0.875 + transLen + 0.5));
			}
		}
		Vec3 pos = entity.getPosition(partialTick);
		cir.setReturnValue(new AABB(
			pos.x - radius, pos.y - radius, pos.z - radius,
			pos.x + radius, pos.y + radius, pos.z + radius
		));
	}

	@Inject(
		method = "submit(Lnet/minecraft/client/renderer/entity/state/DisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
		at = @At("HEAD")
	)
	private void crppackoptimizer$throttleDistantSlerp(
		ST state,
		PoseStack poseStack,
		SubmitNodeCollector collector,
		CameraRenderState cameraState,
		CallbackInfo ci
	) {
		if (!FeatureFlags.displayEntityCullingEnabled()) {
			return;
		}
		double threshold = FeatureFlags.displaySlerpThrottleDistance();
		if (state.distanceToCameraSq > threshold * threshold && state.interpolationProgress < 1.0f) {
			state.interpolationProgress = 1.0f;
		}
	}

	@WrapOperation(
		method = "submit(Lnet/minecraft/client/renderer/entity/state/DisplayEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
		at = @At(value = "NEW", target = "()Lorg/joml/Quaternionf;")
	)
	private Quaternionf crppackoptimizer$reuseOrientationQuaternion(Operation<Quaternionf> original) {
		return this.crppackoptimizer$reusedOrientation.identity();
	}
}

package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;
import ro.cartierrp.crppackoptimizer.network.NettyFlushCoordinator;

/**
 * - Caches the visual-only pick(partialTick) raycast inside Minecraft.renderFrame()
 *   when the camera pose and world tick are unchanged (NEVER touches Minecraft.tick()'s pick(1.0F)!).
 * - Brackets Minecraft.tick() with NettyFlushCoordinator begin/end and ticks join-settle pacing.
 */
@Mixin(Minecraft.class)
public abstract class VisualPickCacheMixin {
	@Shadow public ClientLevel level;
	@Shadow public HitResult hitResult;
	@Shadow public abstract Entity getCameraEntity();

	@Unique private int crppackoptimizer$lastCamEntityId = Integer.MIN_VALUE;
	@Unique private long crppackoptimizer$lastGameTime = Long.MIN_VALUE;
	@Unique private double crppackoptimizer$lastCamX = Double.NaN;
	@Unique private double crppackoptimizer$lastCamY = Double.NaN;
	@Unique private double crppackoptimizer$lastCamZ = Double.NaN;
	@Unique private float crppackoptimizer$lastYaw = Float.NaN;
	@Unique private float crppackoptimizer$lastPitch = Float.NaN;

	@Inject(method = "tick", at = @At("HEAD"))
	private void crppackoptimizer$beginClientTick(CallbackInfo ci) {
		NettyFlushCoordinator.beginClientTick();
		CrpHandshakeState.tickJoinSettle();
		this.crppackoptimizer$lastGameTime = Long.MIN_VALUE;
	}

	@Inject(method = "tick", at = @At("RETURN"))
	private void crppackoptimizer$endClientTick(CallbackInfo ci) {
		NettyFlushCoordinator.endClientTick();
	}

	@WrapOperation(
		method = "renderFrame",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/Minecraft;pick(F)V"
		)
	)
	private void crppackoptimizer$cacheVisualRenderFramePick(Minecraft mc, float partialTick, Operation<Void> original) {
		if (!FeatureFlags.clientTickOptimizationsEnabled() || this.level == null) {
			original.call(mc, partialTick);
			return;
		}
		Entity cam = this.getCameraEntity();
		if (cam == null || this.hitResult == null) {
			original.call(mc, partialTick);
			return;
		}
		long gameTime = this.level.getGameTime();
		int camId = cam.getId();
		double x = cam.getX(partialTick);
		double y = cam.getY(partialTick);
		double z = cam.getZ(partialTick);
		float yaw = cam.getViewYRot(partialTick);
		float pitch = cam.getViewXRot(partialTick);

		if (camId == this.crppackoptimizer$lastCamEntityId
			&& gameTime == this.crppackoptimizer$lastGameTime
			&& Math.abs(x - this.crppackoptimizer$lastCamX) < 1e-4
			&& Math.abs(y - this.crppackoptimizer$lastCamY) < 1e-4
			&& Math.abs(z - this.crppackoptimizer$lastCamZ) < 1e-4
			&& Math.abs(yaw - this.crppackoptimizer$lastYaw) < 1e-3f
			&& Math.abs(pitch - this.crppackoptimizer$lastPitch) < 1e-3f) {
			return;
		}
		original.call(mc, partialTick);
		this.crppackoptimizer$lastCamEntityId = camId;
		this.crppackoptimizer$lastGameTime = gameTime;
		this.crppackoptimizer$lastCamX = x;
		this.crppackoptimizer$lastCamY = y;
		this.crppackoptimizer$lastCamZ = z;
		this.crppackoptimizer$lastYaw = yaw;
		this.crppackoptimizer$lastPitch = pitch;
	}
}

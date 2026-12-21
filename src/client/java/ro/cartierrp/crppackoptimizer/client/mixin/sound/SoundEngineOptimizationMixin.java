package ro.cartierrp.crppackoptimizer.client.mixin.sound;

import com.mojang.blaze3d.audio.Listener;
import com.mojang.blaze3d.audio.ListenerTransform;
import net.minecraft.client.Camera;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;

/**
 * Culls inaudible LINEAR-attenuated distant sounds BEFORE allocating a channel handle
 * (blocking .join()), never drops relative/UI/distance-0 clicks, and deduplicates
 * updateSource camera transforms when camera movement is negligible.
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineOptimizationMixin {
	@Shadow @Final private Listener listener;

	@Unique private double crppackoptimizer$lastCamX = Double.NaN;
	@Unique private double crppackoptimizer$lastCamY = Double.NaN;
	@Unique private double crppackoptimizer$lastCamZ = Double.NaN;
	@Unique private float crppackoptimizer$lastFwdX = Float.NaN;
	@Unique private float crppackoptimizer$lastFwdY = Float.NaN;
	@Unique private float crppackoptimizer$lastFwdZ = Float.NaN;
	@Unique private float crppackoptimizer$lastUpX = Float.NaN;
	@Unique private float crppackoptimizer$lastUpY = Float.NaN;
	@Unique private float crppackoptimizer$lastUpZ = Float.NaN;

	@Inject(
		method = "play",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/sounds/ChannelAccess;createHandle(Lcom/mojang/blaze3d/audio/Library$Pool;)Ljava/util/concurrent/CompletableFuture;"
		),
		cancellable = true
	)
	private void crppackoptimizer$cullOutOfRangeLinearBeforeHandle(
		SoundInstance soundInstance,
		CallbackInfoReturnable<SoundEngine.PlayResult> cir
	) {
		if (!FeatureFlags.clientTickOptimizationsEnabled() || soundInstance == null) {
			return;
		}
		if (soundInstance.isRelative()
			|| soundInstance.isLooping()
			|| soundInstance.canStartSilent()
			|| soundInstance.getAttenuation() != SoundInstance.Attenuation.LINEAR) {
			return;
		}
		SoundSource source = soundInstance.getSource();
		if (source == SoundSource.UI || source == SoundSource.MUSIC) {
			return;
		}
		Sound sound = soundInstance.getSound();
		if (sound == null) {
			return;
		}
		ListenerTransform transform = this.listener != null ? this.listener.getTransform() : null;
		if (transform == null) {
			return;
		}
		Vec3 listenerPos = transform.position();
		double dx = soundInstance.getX() - listenerPos.x;
		double dy = soundInstance.getY() - listenerPos.y;
		double dz = soundInstance.getZ() - listenerPos.z;
		double distSq = dx * dx + dy * dy + dz * dz;
		// Never cull distance-0 UI/local clicks.
		if (distSq <= 0.0001) {
			return;
		}
		float attenuationDist = sound.getAttenuationDistance(soundInstance.getVolume());
		if (attenuationDist > 0.0f && distSq > (double) attenuationDist * (double) attenuationDist) {
			cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
		}
	}

	@Inject(method = {"loadLibrary", "destroy"}, at = @At("TAIL"))
	private void crppackoptimizer$resetCachedCameraTransform(CallbackInfo ci) {
		this.crppackoptimizer$lastCamX = Double.NaN;
		this.crppackoptimizer$lastCamY = Double.NaN;
		this.crppackoptimizer$lastCamZ = Double.NaN;
		this.crppackoptimizer$lastFwdX = Float.NaN;
		this.crppackoptimizer$lastFwdY = Float.NaN;
		this.crppackoptimizer$lastFwdZ = Float.NaN;
		this.crppackoptimizer$lastUpX = Float.NaN;
		this.crppackoptimizer$lastUpY = Float.NaN;
		this.crppackoptimizer$lastUpZ = Float.NaN;
	}

	@Inject(method = "updateSource", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$dedupCameraTransform(Camera camera, CallbackInfo ci) {
		if (!FeatureFlags.clientTickOptimizationsEnabled() || camera == null || !camera.isInitialized()) {
			return;
		}
		Vec3 pos = camera.position();
		Vector3fc fwd = camera.forwardVector();
		Vector3fc up = camera.upVector();
		if (Math.abs(pos.x - this.crppackoptimizer$lastCamX) < 1e-4
			&& Math.abs(pos.y - this.crppackoptimizer$lastCamY) < 1e-4
			&& Math.abs(pos.z - this.crppackoptimizer$lastCamZ) < 1e-4
			&& Math.abs(fwd.x() - this.crppackoptimizer$lastFwdX) < 1e-4f
			&& Math.abs(fwd.y() - this.crppackoptimizer$lastFwdY) < 1e-4f
			&& Math.abs(fwd.z() - this.crppackoptimizer$lastFwdZ) < 1e-4f
			&& Math.abs(up.x() - this.crppackoptimizer$lastUpX) < 1e-4f
			&& Math.abs(up.y() - this.crppackoptimizer$lastUpY) < 1e-4f
			&& Math.abs(up.z() - this.crppackoptimizer$lastUpZ) < 1e-4f) {
			ci.cancel();
			return;
		}
		this.crppackoptimizer$lastCamX = pos.x;
		this.crppackoptimizer$lastCamY = pos.y;
		this.crppackoptimizer$lastCamZ = pos.z;
		this.crppackoptimizer$lastFwdX = fwd.x();
		this.crppackoptimizer$lastFwdY = fwd.y();
		this.crppackoptimizer$lastFwdZ = fwd.z();
		this.crppackoptimizer$lastUpX = up.x();
		this.crppackoptimizer$lastUpY = up.y();
		this.crppackoptimizer$lastUpZ = up.z();
	}
}

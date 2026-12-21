package ro.cartierrp.crppackoptimizer.client.mixin.gl;

import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.DeviceType;
import com.mojang.renderpearl.backend.opengl.GlBackend;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

/**
 * Captures OpenGL device limits and features on creation so CrpHandshakeState
 * and runtime optimizers know hardware tier and persistentMapping support.
 */
@Mixin(GlDevice.class)
public abstract class GlDeviceCapsMixin {
	@Shadow @Final private DeviceInfo deviceInfo;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$captureDeviceCapabilities(
		GlBackend backend,
		GpuDebugOptions debugOptions,
		CallbackInfo ci
	) {
		if (this.deviceInfo != null) {
			String renderer = this.deviceInfo.name();
			if (this.deviceInfo.type() == DeviceType.INTEGRATED
				|| this.deviceInfo.type() == DeviceType.CPU
				|| this.deviceInfo.type() == DeviceType.VIRTUAL) {
				renderer = "integrated " + (renderer == null ? "" : renderer);
			}
			CrpHandshakeState.updateGpuCapabilities(
				this.deviceInfo.limits().maxTextureSize(),
				renderer,
				this.deviceInfo.features().persistentMapping()
			);
		}
	}
}

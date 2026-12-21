package ro.cartierrp.crppackoptimizer.client.mixin.network;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.resources.server.DownloadedPackSource;
import net.minecraft.client.resources.server.PackLoadFeedback;
import net.minecraft.client.resources.server.ServerPackManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.network.ServerPackManagerBridge;
import ro.cartierrp.crppackoptimizer.network.MountedServerPackTracker;

import java.util.List;

/**
 * Defers server resource pack unload on disconnect until entering a local world,
 * manual pack change, or receiving a different pack hash on a new server.
 */
@Mixin(DownloadedPackSource.class)
public abstract class DownloadedPackSourceMixin {
	@Shadow @Final private static PackLoadFeedback LOG_ONLY_FEEDBACK;
	@Shadow @Final private ServerPackManager manager;
	@Shadow private PackLoadFeedback packFeedback;

	@WrapMethod(method = "cleanupAfterDisconnect")
	private void crppackoptimizer$deferDisconnectUnload(Operation<Void> original) {
		if (MountedServerPackTracker.hasMountedPacks()) {
			MountedServerPackTracker.markDeferredDisconnectUnload();
			this.packFeedback = LOG_ONLY_FEEDBACK;
			this.manager.resetPromptStatus();
			return;
		}
		original.call();
	}

	@Inject(method = "configureForLocalWorld", at = @At("HEAD"))
	private void crppackoptimizer$flushDeferredOnLocalWorld(CallbackInfo ci) {
		if (MountedServerPackTracker.consumeDeferredDisconnectUnload()) {
			MountedServerPackTracker.clearMounted();
			this.manager.popAll();
		}
	}

	@Inject(method = "onReloadSuccess", at = @At("TAIL"))
	private void crppackoptimizer$recordActivePacksOnReloadSuccess(CallbackInfo ci) {
		if (this.manager instanceof ServerPackManagerBridge bridge) {
			List<MountedServerPackTracker.MountedPack> active = bridge.crppackoptimizer$activeMountedPacks();
			if (active.isEmpty()) {
				MountedServerPackTracker.clearMounted();
			} else {
				MountedServerPackTracker.recordMounted(active);
			}
		}
	}

	@Inject(method = "onRecovery", at = @At("TAIL"))
	private void crppackoptimizer$clearMountedOnRecovery(CallbackInfo ci) {
		MountedServerPackTracker.clearMounted();
	}

	@Inject(method = "onRecoveryFailure", at = @At("TAIL"))
	private void crppackoptimizer$clearMountedOnRecoveryFailure(CallbackInfo ci) {
		MountedServerPackTracker.clearMounted();
	}
}

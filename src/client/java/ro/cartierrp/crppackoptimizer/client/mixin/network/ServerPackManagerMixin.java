package ro.cartierrp.crppackoptimizer.client.mixin.network;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.resources.server.PackLoadFeedback;
import net.minecraft.client.resources.server.ServerPackManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.network.ServerPackManagerBridge;
import ro.cartierrp.crppackoptimizer.network.MountedServerPackTracker;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Active-hash idempotent fast path for server-switch resource pack pushes.
 *
 * <p>When incoming pack SHA-1 hashes match the currently mounted pack stack
 * in order, keeps the mounted resources without downloading or triggering a
 * full reload and emits ACCEPTED -> DOWNLOADED -> APPLIED so server-side pack
 * handshakes complete cleanly.</p>
 */
@Mixin(ServerPackManager.class)
public abstract class ServerPackManagerMixin implements ServerPackManagerBridge {
	@Shadow @Final private List<ServerPackManager.ServerPackData> packs;
	@Shadow @Final private PackLoadFeedback packLoadFeedback;
	@Shadow private ServerPackManager.PackPromptStatus packPromptStatus;

	@Inject(method = "pushNewPack", at = @At("HEAD"))
	private void crppackoptimizer$reuseMountedPathOnPush(
		UUID id,
		ServerPackManager.ServerPackData data,
		CallbackInfo ci
	) {
		if (MountedServerPackTracker.consumeDeferredDisconnectUnload()) {
			for (ServerPackManager.ServerPackData existing : this.packs) {
				existing.setRemovalReasonIfNotSet(ServerPackManager.RemovalReason.SERVER_REMOVED);
			}
		}
		if (data == null || data.hash == null || data.downloadStatus == ServerPackManager.PackDownloadStatus.DONE) {
			return;
		}
		Path mountedPath = MountedServerPackTracker.findMountedPath(data.hash.toString());
		if (mountedPath != null) {
			data.path = mountedPath;
			data.downloadStatus = ServerPackManager.PackDownloadStatus.DONE;
		}
	}

	@WrapMethod(method = "triggerReloadIfNeeded")
	private void crppackoptimizer$skipIdenticalReload(Operation<Void> original) {
		if (this.crppackoptimizer$tryFastPathIdenticalStack()) {
			return;
		}
		original.call();
	}

	@Unique
	private boolean crppackoptimizer$tryFastPathIdenticalStack() {
		if (!MountedServerPackTracker.hasMountedPacks()) {
			return false;
		}
		boolean anyPending = false;
		boolean anyNotYetDownloadedOrPrompted = false;
		boolean anyNeedActivation = false;
		List<ServerPackManager.ServerPackData> desired = new ArrayList<>();
		List<String> desiredHashes = new ArrayList<>();
		List<ServerPackManager.ServerPackData> toDeactivate = new ArrayList<>();

		for (ServerPackManager.ServerPackData pack : this.packs) {
			if (pack.activationStatus == ServerPackManager.ActivationStatus.PENDING) {
				anyPending = true;
				break;
			}
			if (pack.isRemoved()) {
				if (pack.activationStatus == ServerPackManager.ActivationStatus.ACTIVE) {
					toDeactivate.add(pack);
				}
				continue;
			}
			if (!pack.promptAccepted || pack.downloadStatus != ServerPackManager.PackDownloadStatus.DONE) {
				anyNotYetDownloadedOrPrompted = true;
				continue;
			}
			if (pack.hash == null || pack.path == null) {
				return false;
			}
			desired.add(pack);
			desiredHashes.add(pack.hash.toString());
			if (pack.activationStatus == ServerPackManager.ActivationStatus.INACTIVE) {
				anyNeedActivation = true;
			}
		}

		if (anyPending || anyNotYetDownloadedOrPrompted || !anyNeedActivation || desired.isEmpty()) {
			return false;
		}
		if (!MountedServerPackTracker.matchesMountedOrder(desiredHashes)) {
			return false;
		}

		// Stack matches the currently mounted resources in exact order: keep mounted packs,
		// retire superseded entries, and emit full feedback lifecycle for newly pushed UUIDs.
		for (ServerPackManager.ServerPackData removed : toDeactivate) {
			removed.activationStatus = ServerPackManager.ActivationStatus.INACTIVE;
		}
		List<MountedServerPackTracker.MountedPack> refreshed = new ArrayList<>(desired.size());
		for (ServerPackManager.ServerPackData pack : desired) {
			boolean newlyActivated = pack.activationStatus != ServerPackManager.ActivationStatus.ACTIVE;
			pack.activationStatus = ServerPackManager.ActivationStatus.ACTIVE;
			refreshed.add(new MountedServerPackTracker.MountedPack(pack.hash.toString(), pack.path));
			if (newlyActivated) {
				if (!pack.promptAccepted) {
					pack.promptAccepted = true;
					this.packLoadFeedback.reportUpdate(pack.id, PackLoadFeedback.Update.ACCEPTED);
				}
				this.packLoadFeedback.reportUpdate(pack.id, PackLoadFeedback.Update.DOWNLOADED);
				this.packLoadFeedback.reportFinalResult(pack.id, PackLoadFeedback.FinalResult.APPLIED);
			}
		}
		this.packs.removeIf(pack -> pack.isRemoved() && pack.activationStatus == ServerPackManager.ActivationStatus.INACTIVE);
		MountedServerPackTracker.recordMounted(refreshed);
		return true;
	}

	@Override
	public List<MountedServerPackTracker.MountedPack> crppackoptimizer$activeMountedPacks() {
		List<MountedServerPackTracker.MountedPack> active = new ArrayList<>();
		for (ServerPackManager.ServerPackData pack : this.packs) {
			if (!pack.isRemoved()
				&& pack.activationStatus == ServerPackManager.ActivationStatus.ACTIVE
				&& pack.hash != null
				&& pack.path != null) {
				active.add(new MountedServerPackTracker.MountedPack(pack.hash.toString(), pack.path));
			}
		}
		return active;
	}
}

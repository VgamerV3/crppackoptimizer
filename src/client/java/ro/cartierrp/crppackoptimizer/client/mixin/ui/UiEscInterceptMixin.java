package ro.cartierrp.crppackoptimizer.client.mixin.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpUiEscPayload;
import ro.cartierrp.crppackoptimizer.network.CrpUiState;

/**
 * Intercepts ESC presses when a server-side {@code crpuis} UI is active so:
 * <ul>
 *   <li>1st ESC while typing exits typing and saves (2-tick debounce) with no {@code PauseScreen} flash.</li>
 *   <li>2nd ESC closes the UI cleanly with no {@code PauseScreen} flash.</li>
 * </ul>
 */
@Mixin(Minecraft.class)
public abstract class UiEscInterceptMixin {
	@Shadow public abstract ClientPacketListener getConnection();

	@Inject(method = "pauseGame", at = @At("HEAD"), cancellable = true)
	private void crppackoptimizer$interceptEscForServerUi(boolean pauseOnly, CallbackInfo ci) {
		if (pauseOnly || !FeatureFlags.crpHandshakeEnabled() || !CrpUiState.isUiOpen()) {
			return;
		}
		CrpUiState.EscDecision decision = CrpUiState.onEscPressed();
		if (decision == CrpUiState.EscDecision.PASS_THROUGH) {
			return;
		}
		if (decision == CrpUiState.EscDecision.SWALLOW_DEBOUNCE) {
			ci.cancel();
			return;
		}
		ClientPacketListener conn = this.getConnection();
		if (conn != null) {
			int action = decision == CrpUiState.EscDecision.EXIT_TYPING
				? CrpUiEscPayload.ACTION_EXIT_TYPING
				: CrpUiEscPayload.ACTION_CLOSE_UI;
			conn.send(new ServerboundCustomPayloadPacket(
				new CrpUiEscPayload(CrpUiEscPayload.PROTOCOL_VERSION, action, CrpUiState.sequence())
			));
		}
		ci.cancel();
	}
}

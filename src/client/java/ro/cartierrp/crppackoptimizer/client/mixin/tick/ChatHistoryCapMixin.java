package ro.cartierrp.crppackoptimizer.client.mixin.tick;

import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.client.render.GuiCacheFbo;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

/**
 * Caps chat history to 50 entries on low-tier hardware and notifies GuiCacheFbo
 * when new chat messages arrive.
 */
@Mixin(ChatComponent.class)
public abstract class ChatHistoryCapMixin {
	@ModifyConstant(
		method = {"addMessageToQueue", "addMessageToDisplayQueue"},
		constant = @Constant(intValue = 100)
	)
	private int crppackoptimizer$capLowTierChatHistory(int originalMax) {
		if (FeatureFlags.lowTierChatCapEnabled() && CrpHandshakeState.isLowTier()) {
			return FeatureFlags.lowTierChatHistoryLimit();
		}
		return originalMax;
	}

	@Inject(method = "addMessageToQueue", at = @At("HEAD"))
	private void crppackoptimizer$dirtyHudCacheOnChat(GuiMessage message, CallbackInfo ci) {
		GuiCacheFbo.markDirty();
	}
}

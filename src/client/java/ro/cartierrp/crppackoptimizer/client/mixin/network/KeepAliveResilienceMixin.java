package ro.cartierrp.crppackoptimizer.client.mixin.network;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ro.cartierrp.crppackoptimizer.loader.ReloadExecutionContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Keeps server keep-alive replies flowing on the Netty event loop while a
 * resource pack reload is active, and guards {@code deferredPackets} against
 * concurrent access between Netty and the render/client tick thread.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class KeepAliveResilienceMixin {
	@Shadow @Final protected Connection connection;
	@Shadow @Final @Mutable private List<?> deferredPackets;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void crppackoptimizer$synchronizeDeferredPackets(CallbackInfo ci) {
		if (this.deferredPackets != null) {
			this.deferredPackets = Collections.synchronizedList(new ArrayList<>(this.deferredPackets));
		}
	}

	@WrapMethod(method = "handleKeepAlive")
	private void crppackoptimizer$replyImmediatelyDuringReload(
		ClientboundKeepAlivePacket packet,
		Operation<Void> original
	) {
		if (ReloadExecutionContext.current() != null && this.connection != null) {
			this.connection.send(new ServerboundKeepAlivePacket(packet.getId()));
			return;
		}
		original.call(packet);
	}
}

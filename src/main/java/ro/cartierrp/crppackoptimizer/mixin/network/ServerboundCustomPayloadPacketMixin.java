package ro.cartierrp.crppackoptimizer.mixin.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import ro.cartierrp.crppackoptimizer.network.CrpClientCapsPayload;
import ro.cartierrp.crppackoptimizer.network.CrpUiEscPayload;

import java.util.ArrayList;
import java.util.List;

/** Registers the optional crp:client_caps payload codec on serverbound custom payloads. */
@Mixin(ServerboundCustomPayloadPacket.class)
public abstract class ServerboundCustomPayloadPacketMixin {
	@ModifyArg(
		method = "<clinit>",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;codec(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$FallbackProvider;Ljava/util/List;)Lnet/minecraft/network/codec/StreamCodec;"
		),
		index = 1
	)
	private static List<CustomPacketPayload.TypeAndCodec<? super FriendlyByteBuf, ?>> crppackoptimizer$registerClientCaps(
		List<CustomPacketPayload.TypeAndCodec<? super FriendlyByteBuf, ?>> original
	) {
		List<CustomPacketPayload.TypeAndCodec<? super FriendlyByteBuf, ?>> updated = new ArrayList<>(original);
		updated.add(new CustomPacketPayload.TypeAndCodec<>(CrpClientCapsPayload.TYPE, CrpClientCapsPayload.STREAM_CODEC));
		updated.add(new CustomPacketPayload.TypeAndCodec<>(CrpUiEscPayload.TYPE, CrpUiEscPayload.STREAM_CODEC));
		return updated;
	}
}

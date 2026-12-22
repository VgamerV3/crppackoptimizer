package ro.cartierrp.crppackoptimizer.mixin.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import ro.cartierrp.crppackoptimizer.network.CrpPerfHintPayload;
import ro.cartierrp.crppackoptimizer.network.CrpUiStatePayload;

import java.util.ArrayList;
import java.util.List;

/** Registers the optional crp:perf_hint payload codec on clientbound custom payloads. */
@Mixin(ClientboundCustomPayloadPacket.class)
public abstract class ClientboundCustomPayloadPacketMixin {
	@ModifyArg(
		method = "<clinit>",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;codec(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload$FallbackProvider;Ljava/util/List;)Lnet/minecraft/network/codec/StreamCodec;"
		),
		index = 1
	)
	private static List<CustomPacketPayload.TypeAndCodec<? super FriendlyByteBuf, ?>> crppackoptimizer$registerPerfHint(
		List<CustomPacketPayload.TypeAndCodec<? super FriendlyByteBuf, ?>> original
	) {
		List<CustomPacketPayload.TypeAndCodec<? super FriendlyByteBuf, ?>> updated = new ArrayList<>(original);
		updated.add(new CustomPacketPayload.TypeAndCodec<>(CrpPerfHintPayload.TYPE, CrpPerfHintPayload.STREAM_CODEC));
		updated.add(new CustomPacketPayload.TypeAndCodec<>(CrpUiStatePayload.TYPE, CrpUiStatePayload.STREAM_CODEC));
		return updated;
	}
}

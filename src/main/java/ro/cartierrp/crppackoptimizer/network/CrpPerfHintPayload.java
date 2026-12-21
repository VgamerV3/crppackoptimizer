package ro.cartierrp.crppackoptimizer.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Optional 4-byte server performance hint driving join-settle chunk pacing
 * and skipping unused realism pipeline pre-compilation.
 */
public record CrpPerfHintPayload(
	int version,
	int tier,
	boolean realismActive,
	int joinSettleTicks
) implements CustomPacketPayload {
	public static final int PROTOCOL_VERSION = 1;
	public static final int WIRE_SIZE = 4;
	public static final Identifier ID = Identifier.fromNamespaceAndPath("crp", "perf_hint");
	public static final Type<CrpPerfHintPayload> TYPE = new Type<>(ID);

	public static final StreamCodec<FriendlyByteBuf, CrpPerfHintPayload> STREAM_CODEC =
		CustomPacketPayload.codec(CrpPerfHintPayload::write, CrpPerfHintPayload::read);

	public void write(FriendlyByteBuf buf) {
		buf.writeBytes(toBytes());
	}

	public byte[] toBytes() {
		return new byte[] {
			(byte) (version & 0xFF),
			(byte) (tier & 0xFF),
			(byte) (realismActive ? 1 : 0),
			(byte) (joinSettleTicks & 0xFF)
		};
	}

	public static CrpPerfHintPayload read(FriendlyByteBuf buf) {
		int readable = buf.readableBytes();
		byte[] raw = new byte[Math.min(readable, WIRE_SIZE)];
		buf.readBytes(raw);
		if (readable > WIRE_SIZE) {
			buf.skipBytes(readable - WIRE_SIZE);
		}
		return fromBytes(raw);
	}

	public static CrpPerfHintPayload fromBytes(byte[] raw) {
		int v = raw.length > 0 ? (raw[0] & 0xFF) : 0;
		int t = raw.length > 1 ? (raw[1] & 0xFF) : 255;
		boolean realism = raw.length <= 2 || raw[2] != 0;
		int settle = raw.length > 3 ? (raw[3] & 0xFF) : 0;
		return new CrpPerfHintPayload(v, t, realism, settle);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}

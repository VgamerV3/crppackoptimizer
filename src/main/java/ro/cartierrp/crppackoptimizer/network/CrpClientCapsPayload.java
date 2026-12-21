package ro.cartierrp.crppackoptimizer.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Coarse, privacy-safe 16-byte client capability summary sent on multiplayer join.
 */
public record CrpClientCapsPayload(
	int version,
	int autoTier,
	int maxTexTier,
	boolean integratedGpu,
	int ramBucket
) implements CustomPacketPayload {
	public static final int PROTOCOL_VERSION = 1;
	public static final int WIRE_SIZE = 16;
	public static final Identifier ID = Identifier.fromNamespaceAndPath("crp", "client_caps");
	public static final Type<CrpClientCapsPayload> TYPE = new Type<>(ID);

	public static final StreamCodec<FriendlyByteBuf, CrpClientCapsPayload> STREAM_CODEC =
		CustomPacketPayload.codec(CrpClientCapsPayload::write, CrpClientCapsPayload::read);

	public void write(FriendlyByteBuf buf) {
		byte[] wire = toBytes();
		buf.writeBytes(wire);
	}

	public byte[] toBytes() {
		byte[] wire = new byte[WIRE_SIZE];
		wire[0] = (byte) (version & 0xFF);
		wire[1] = (byte) (autoTier & 0xFF);
		wire[2] = (byte) (maxTexTier & 0xFF);
		wire[3] = (byte) (integratedGpu ? 1 : 0);
		wire[4] = (byte) (ramBucket & 0xFF);
		return wire;
	}

	public static CrpClientCapsPayload read(FriendlyByteBuf buf) {
		int readable = buf.readableBytes();
		byte[] raw = new byte[Math.min(readable, WIRE_SIZE)];
		buf.readBytes(raw);
		if (readable > WIRE_SIZE) {
			buf.skipBytes(readable - WIRE_SIZE);
		}
		return fromBytes(raw);
	}

	public static CrpClientCapsPayload fromBytes(byte[] raw) {
		int v = raw.length > 0 ? (raw[0] & 0xFF) : 0;
		int tier = raw.length > 1 ? (raw[1] & 0xFF) : 0;
		int tex = raw.length > 2 ? (raw[2] & 0xFF) : 0;
		boolean igpu = raw.length > 3 && raw[3] != 0;
		int ram = raw.length > 4 ? (raw[4] & 0xFF) : 0;
		return new CrpClientCapsPayload(v, tier, tex, igpu, ram);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}

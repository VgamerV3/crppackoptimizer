package ro.cartierrp.crppackoptimizer.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Optional 4-byte client-to-server ESC action payload for crpuis.
 * Wire layout:
 * - byte 0: version (1)
 * - byte 1: action (1 = exit typing and save, 2 = close UI)
 * - bytes 2..3: unsigned 16-bit sequence (big-endian)
 */
public record CrpUiEscPayload(
	int version,
	int action,
	int sequence
) implements CustomPacketPayload {
	public static final int PROTOCOL_VERSION = 1;
	public static final int WIRE_SIZE = 4;
	public static final int ACTION_EXIT_TYPING = 1;
	public static final int ACTION_CLOSE_UI = 2;
	public static final Identifier ID = Identifier.fromNamespaceAndPath("crp", "ui_esc");
	public static final Type<CrpUiEscPayload> TYPE = new Type<>(ID);

	public static final StreamCodec<FriendlyByteBuf, CrpUiEscPayload> STREAM_CODEC =
		CustomPacketPayload.codec(CrpUiEscPayload::write, CrpUiEscPayload::read);

	public void write(FriendlyByteBuf buf) {
		buf.writeBytes(toBytes());
	}

	public byte[] toBytes() {
		return new byte[] {
			(byte) (version & 0xFF),
			(byte) (action & 0xFF),
			(byte) ((sequence >>> 8) & 0xFF),
			(byte) (sequence & 0xFF)
		};
	}

	public static CrpUiEscPayload read(FriendlyByteBuf buf) {
		int readable = buf.readableBytes();
		byte[] raw = new byte[Math.min(readable, WIRE_SIZE)];
		buf.readBytes(raw);
		if (readable > WIRE_SIZE) {
			buf.skipBytes(readable - WIRE_SIZE);
		}
		return fromBytes(raw);
	}

	public static CrpUiEscPayload fromBytes(byte[] raw) {
		if (raw == null || raw.length < 2) {
			return new CrpUiEscPayload(0, 0, 0);
		}
		int v = raw[0] & 0xFF;
		int act = raw[1] & 0xFF;
		int seq = raw.length >= 4 ? (((raw[2] & 0xFF) << 8) | (raw[3] & 0xFF)) : 0;
		return new CrpUiEscPayload(v, act, seq);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}

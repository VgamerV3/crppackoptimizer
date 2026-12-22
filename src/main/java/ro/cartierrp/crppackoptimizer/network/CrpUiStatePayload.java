package ro.cartierrp.crppackoptimizer.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Optional 4-byte server-to-client UI state notification for crpuis ESC handling.
 * Wire layout:
 * - byte 0: version (1)
 * - byte 1: flags (bit 0 = uiOpen, bit 1 = typing)
 * - bytes 2..3: unsigned 16-bit sequence (big-endian)
 */
public record CrpUiStatePayload(
	int version,
	boolean uiOpen,
	boolean typing,
	int sequence
) implements CustomPacketPayload {
	public static final int PROTOCOL_VERSION = 1;
	public static final int WIRE_SIZE = 4;
	public static final int FLAG_UI_OPEN = 1;
	public static final int FLAG_TYPING = 1 << 1;
	public static final Identifier ID = Identifier.fromNamespaceAndPath("crp", "ui_state");
	public static final Type<CrpUiStatePayload> TYPE = new Type<>(ID);

	public static final StreamCodec<FriendlyByteBuf, CrpUiStatePayload> STREAM_CODEC =
		CustomPacketPayload.codec(CrpUiStatePayload::write, CrpUiStatePayload::read);

	public void write(FriendlyByteBuf buf) {
		buf.writeBytes(toBytes());
	}

	public byte[] toBytes() {
		int flags = 0;
		if (uiOpen) {
			flags |= FLAG_UI_OPEN;
		}
		if (uiOpen && typing) {
			flags |= FLAG_TYPING;
		}
		return new byte[] {
			(byte) (version & 0xFF),
			(byte) (flags & 0xFF),
			(byte) ((sequence >>> 8) & 0xFF),
			(byte) (sequence & 0xFF)
		};
	}

	public static CrpUiStatePayload read(FriendlyByteBuf buf) {
		int readable = buf.readableBytes();
		byte[] raw = new byte[Math.min(readable, WIRE_SIZE)];
		buf.readBytes(raw);
		if (readable > WIRE_SIZE) {
			buf.skipBytes(readable - WIRE_SIZE);
		}
		return fromBytes(raw);
	}

	public static CrpUiStatePayload fromBytes(byte[] raw) {
		if (raw == null || raw.length < 2) {
			return new CrpUiStatePayload(0, false, false, 0);
		}
		int v = raw[0] & 0xFF;
		int flags = raw[1] & 0xFF;
		boolean open = (flags & FLAG_UI_OPEN) != 0;
		boolean isTyping = open && (flags & FLAG_TYPING) != 0;
		int seq = raw.length >= 4 ? (((raw[2] & 0xFF) << 8) | (raw[3] & 0xFF)) : 0;
		return new CrpUiStatePayload(v, open, isTyping, seq);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}

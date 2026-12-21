package ro.cartierrp.crppackoptimizer.network;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Coordinates same-tick outbound Netty flush coalescing on the client tick thread.
 * Keep-alive and pong packets always flush immediately.
 */
public final class NettyFlushCoordinator {
	private static final ThreadLocal<Boolean> IN_CLIENT_TICK = ThreadLocal.withInitial(() -> Boolean.FALSE);
	private static final Set<Connection> DIRTY_CONNECTIONS = Collections.newSetFromMap(new WeakHashMap<>());

	public static void beginClientTick() {
		IN_CLIENT_TICK.set(Boolean.TRUE);
	}

	public static void endClientTick() {
		IN_CLIENT_TICK.set(Boolean.FALSE);
		flushAllDirty();
	}

	public static boolean isInClientTick() {
		return Boolean.TRUE.equals(IN_CLIENT_TICK.get());
	}

	public static boolean requiresImmediateFlush(Packet<?> packet) {
		return packet instanceof ServerboundKeepAlivePacket
			|| packet instanceof ServerboundPongPacket;
	}

	public static boolean shouldCoalesceFlush(Connection connection, Packet<?> packet, boolean requestedFlush) {
		if (!requestedFlush || connection == null || packet == null) {
			return false;
		}
		if (requiresImmediateFlush(packet)) {
			return false;
		}
		if (!isInClientTick()) {
			return false;
		}
		synchronized (DIRTY_CONNECTIONS) {
			DIRTY_CONNECTIONS.add(connection);
		}
		return true;
	}

	public static void flushAllDirty() {
		Connection[] snapshot;
		synchronized (DIRTY_CONNECTIONS) {
			if (DIRTY_CONNECTIONS.isEmpty()) {
				return;
			}
			snapshot = DIRTY_CONNECTIONS.toArray(Connection[]::new);
			DIRTY_CONNECTIONS.clear();
		}
		for (Connection connection : snapshot) {
			if (connection != null && connection.isConnected()) {
				connection.flushChannel();
			}
		}
	}

	public static void resetForTests() {
		IN_CLIENT_TICK.set(Boolean.FALSE);
		synchronized (DIRTY_CONNECTIONS) {
			DIRTY_CONNECTIONS.clear();
		}
	}

	private NettyFlushCoordinator() {}
}

package ro.cartierrp.crppackoptimizer.mixin.network;

import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import ro.cartierrp.crppackoptimizer.config.FeatureFlags;
import ro.cartierrp.crppackoptimizer.network.NettyFlushCoordinator;

/**
 * Coalesces outbound Netty flushes during a client tick into a single channel flush
 * at tick end, while keeping keep-alive and pong packets flushing immediately.
 */
@Mixin(Connection.class)
public abstract class NettyFlushCoalescingMixin {
	@ModifyVariable(
		method = "doSendPacket",
		at = @At("HEAD"),
		argsOnly = true,
		index = 3
	)
	private boolean crppackoptimizer$coalesceTickFlush(
		boolean flush,
		Packet<?> packet,
		ChannelFutureListener listener
	) {
		if (!flush || !FeatureFlags.nettyFlushCoalescingEnabled()) {
			return flush;
		}
		Connection self = (Connection) (Object) this;
		if (self.isMemoryConnection()) {
			return flush;
		}
		if (NettyFlushCoordinator.shouldCoalesceFlush(self, packet, flush)) {
			return false;
		}
		return flush;
	}
}

package ro.cartierrp.crppackoptimizer.mixin.network;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Raises the client Netty ReadTimeoutHandler from 30 seconds to 90 seconds so
 * slow low-end hardware does not self-disconnect during heavy pack reloads.
 */
@Mixin(targets = "net.minecraft.network.Connection$1")
public abstract class ConnectionTimeoutMixin {
	@ModifyConstant(method = "initChannel", constant = @Constant(intValue = 30), require = 0)
	private int crppackoptimizer$raiseClientReadTimeout(int originalSeconds) {
		return 90;
	}
}

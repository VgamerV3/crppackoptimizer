package ro.cartierrp.crppackoptimizer.client.network;

import ro.cartierrp.crppackoptimizer.network.MountedServerPackTracker;

import java.util.List;

public interface ServerPackManagerBridge {
	List<MountedServerPackTracker.MountedPack> crppackoptimizer$activeMountedPacks();
}

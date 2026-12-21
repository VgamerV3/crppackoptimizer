package ro.cartierrp.crppackoptimizer.network;

import java.util.Locale;

/**
 * Shared client hardware profile and server performance hint state.
 */
public final class CrpHandshakeState {
	public static final int TIER_LOW = 0;
	public static final int TIER_MEDIUM = 1;
	public static final int TIER_HIGH = 2;
	private static final int DEFAULT_JOIN_SETTLE_TICKS = 60;

	private static volatile int detectedTier = detectCpuRamTier();
	private static volatile int maxTextureSize = 8192;
	private static volatile boolean integratedGpu = false;
	private static volatile boolean persistentMappingSupported = true;
	private static volatile int serverHintTier = -1;
	private static volatile boolean serverHintReceived = false;
	private static volatile boolean realismActive = true;
	private static volatile int remainingJoinSettleTicks = 0;

	public static void updateGpuCapabilities(int maxTexSize, String rendererName, boolean persistentMapping) {
		maxTextureSize = Math.max(2048, maxTexSize);
		persistentMappingSupported = persistentMapping;
		String lower = rendererName == null ? "" : rendererName.toLowerCase(Locale.ROOT);
		integratedGpu = !persistentMapping
			|| lower.contains("integrated")
			|| lower.contains("intel")
			|| lower.contains("uhd")
			|| lower.contains("hd graphics")
			|| lower.contains("iris")
			|| lower.contains("vega")
			|| lower.contains("radeon(tm) graphics")
			|| lower.contains("llvmpipe")
			|| lower.contains("swiftshader");
		detectedTier = computeAutoTier(
			Runtime.getRuntime().availableProcessors(),
			Runtime.getRuntime().maxMemory(),
			maxTextureSize,
			integratedGpu,
			persistentMapping
		);
	}

	public static int computeAutoTier(int cores, long maxHeapBytes, int maxTexSize, boolean igpu, boolean persistentMap) {
		long maxHeapMiB = maxHeapBytes / (1024L * 1024L);
		if (!persistentMap || maxTexSize <= 4096 || (igpu && cores <= 4) || maxHeapMiB <= 2560L) {
			return TIER_LOW;
		}
		if (igpu || cores <= 6 || maxHeapMiB <= 4608L || maxTexSize <= 8192) {
			return TIER_MEDIUM;
		}
		return TIER_HIGH;
	}

	public static int computeMaxTexTier(int maxTexSize) {
		if (maxTexSize <= 4096) return 0;
		if (maxTexSize <= 8192) return 1;
		return 2;
	}

	public static int computeRamBucket(long maxHeapBytes) {
		long mib = maxHeapBytes / (1024L * 1024L);
		if (mib <= 2560L) return 0;
		if (mib <= 4608L) return 1;
		if (mib <= 8704L) return 2;
		return 3;
	}

	public static CrpClientCapsPayload buildClientCaps() {
		return new CrpClientCapsPayload(
			CrpClientCapsPayload.PROTOCOL_VERSION,
			detectedTier,
			computeMaxTexTier(maxTextureSize),
			integratedGpu,
			computeRamBucket(Runtime.getRuntime().maxMemory())
		);
	}

	public static void onMultiplayerJoin() {
		serverHintReceived = false;
		serverHintTier = -1;
		realismActive = true;
		remainingJoinSettleTicks = DEFAULT_JOIN_SETTLE_TICKS;
	}

	public static void onDisconnect() {
		serverHintReceived = false;
		serverHintTier = -1;
		realismActive = true;
		remainingJoinSettleTicks = 0;
	}

	public static void applyPerfHint(CrpPerfHintPayload payload) {
		if (payload == null || payload.version() != CrpPerfHintPayload.PROTOCOL_VERSION) {
			return;
		}
		serverHintReceived = true;
		int hintedTier = payload.tier();
		serverHintTier = (hintedTier >= TIER_LOW && hintedTier <= TIER_HIGH) ? hintedTier : -1;
		realismActive = payload.realismActive();
		remainingJoinSettleTicks = Math.max(0, Math.min(255, payload.joinSettleTicks()));
	}

	public static void tickJoinSettle() {
		int remaining = remainingJoinSettleTicks;
		if (remaining > 0) {
			remainingJoinSettleTicks = remaining - 1;
		}
	}

	public static int effectiveTier() {
		int hinted = serverHintTier;
		return hinted >= TIER_LOW && hinted <= TIER_HIGH ? hinted : detectedTier;
	}

	public static boolean isLowTier() {
		return effectiveTier() == TIER_LOW;
	}

	public static boolean isIntegratedGpu() {
		return integratedGpu;
	}

	public static boolean isPersistentMappingSupported() {
		return persistentMappingSupported;
	}

	public static boolean isServerHintReceived() {
		return serverHintReceived;
	}

	public static boolean isRealismActive() {
		return realismActive;
	}

	public static boolean isRealismExplicitlyInactive() {
		return serverHintReceived && !realismActive;
	}

	public static boolean isJoinSettling() {
		return remainingJoinSettleTicks > 0;
	}

	public static int remainingJoinSettleTicks() {
		return remainingJoinSettleTicks;
	}

	public static void resetForTests() {
		detectedTier = detectCpuRamTier();
		maxTextureSize = 8192;
		integratedGpu = false;
		persistentMappingSupported = true;
		serverHintTier = -1;
		serverHintReceived = false;
		realismActive = true;
		remainingJoinSettleTicks = 0;
	}

	private static int detectCpuRamTier() {
		int cores = Runtime.getRuntime().availableProcessors();
		long maxHeapMiB = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
		if (cores <= 4 || maxHeapMiB <= 2560L) {
			return TIER_LOW;
		}
		if (cores <= 6 || maxHeapMiB <= 4608L) {
			return TIER_MEDIUM;
		}
		return TIER_HIGH;
	}

	private CrpHandshakeState() {}
}

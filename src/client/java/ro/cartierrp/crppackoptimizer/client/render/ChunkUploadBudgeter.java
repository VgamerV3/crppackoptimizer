package ro.cartierrp.crppackoptimizer.client.render;

import ro.cartierrp.crppackoptimizer.network.CrpHandshakeState;

/**
 * Per-frame chunk VBO upload byte/count budgeter for GL 4.0 GPUs and join-settle bursts.
 */
public final class ChunkUploadBudgeter {
	public static final long JOIN_SETTLE_BYTE_BUDGET = 2L * 1024L * 1024L;
	public static final long GL4_STEADY_BYTE_BUDGET = 4L * 1024L * 1024L;
	public static final int JOIN_SETTLE_SECTION_CAP = 12;
	public static final int GL4_STEADY_SECTION_CAP = 32;

	private static long bytesUploadedThisFrame = 0L;
	private static int sectionsUploadedThisFrame = 0;

	public static void beginFrame() {
		bytesUploadedThisFrame = 0L;
		sectionsUploadedThisFrame = 0;
	}

	public static boolean isPacingActive() {
		return CrpHandshakeState.isJoinSettling() || !CrpHandshakeState.isPersistentMappingSupported();
	}

	public static long byteBudgetForFrame() {
		return CrpHandshakeState.isJoinSettling() ? JOIN_SETTLE_BYTE_BUDGET : GL4_STEADY_BYTE_BUDGET;
	}

	public static int sectionCapForFrame() {
		return CrpHandshakeState.isJoinSettling() ? JOIN_SETTLE_SECTION_CAP : GL4_STEADY_SECTION_CAP;
	}

	public static boolean canAcceptUpload(long sizeBytes) {
		if (!isPacingActive()) {
			return true;
		}
		if (sectionsUploadedThisFrame == 0) {
			return true; // Always make forward progress on at least one section per frame.
		}
		return sectionsUploadedThisFrame < sectionCapForFrame()
			&& (bytesUploadedThisFrame + sizeBytes) <= byteBudgetForFrame();
	}

	public static void recordUpload(long sizeBytes) {
		bytesUploadedThisFrame += Math.max(0L, sizeBytes);
		sectionsUploadedThisFrame++;
	}

	public static void resetForTests() {
		bytesUploadedThisFrame = 0L;
		sectionsUploadedThisFrame = 0;
	}

	private ChunkUploadBudgeter() {}
}

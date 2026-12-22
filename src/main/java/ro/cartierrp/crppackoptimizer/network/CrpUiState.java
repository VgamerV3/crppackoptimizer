package ro.cartierrp.crppackoptimizer.network;

/**
 * Tracks active server-side UI focus state reported via {@code crp:ui_state} so
 * pressing ESC while typing exits typing and saves (with a 2-tick debounce) and
 * a second ESC closes the UI without flashing the vanilla {@code PauseScreen}.
 */
public final class CrpUiState {
	public static final int EXIT_TYPING_DEBOUNCE_TICKS = 2;

	public enum EscDecision {
		PASS_THROUGH,
		EXIT_TYPING,
		SWALLOW_DEBOUNCE,
		CLOSE_UI
	}

	private static volatile boolean uiOpen;
	private static volatile boolean typing;
	private static volatile int sequence;
	private static volatile int debounceTicks;

	private CrpUiState() {}

	public static void applyState(CrpUiStatePayload payload) {
		if (payload == null || payload.version() != CrpUiStatePayload.PROTOCOL_VERSION) {
			return;
		}
		uiOpen = payload.uiOpen();
		typing = payload.uiOpen() && payload.typing();
		sequence = payload.sequence() & 0xFFFF;
		if (!uiOpen) {
			debounceTicks = 0;
		}
	}

	public static synchronized EscDecision onEscPressed() {
		if (!uiOpen) {
			return EscDecision.PASS_THROUGH;
		}
		if (typing) {
			typing = false;
			debounceTicks = EXIT_TYPING_DEBOUNCE_TICKS;
			return EscDecision.EXIT_TYPING;
		}
		if (debounceTicks > 0) {
			return EscDecision.SWALLOW_DEBOUNCE;
		}
		uiOpen = false;
		typing = false;
		debounceTicks = 0;
		return EscDecision.CLOSE_UI;
	}

	public static synchronized void tick() {
		if (debounceTicks > 0) {
			debounceTicks--;
		}
	}

	public static synchronized void onDisconnect() {
		uiOpen = false;
		typing = false;
		sequence = 0;
		debounceTicks = 0;
	}

	public static boolean isUiOpen() {
		return uiOpen;
	}

	public static boolean isTyping() {
		return typing;
	}

	public static int sequence() {
		return sequence;
	}

	public static int remainingDebounceTicks() {
		return debounceTicks;
	}

	public static boolean isDebouncing() {
		return debounceTicks > 0;
	}

	public static void resetForTests() {
		onDisconnect();
	}
}

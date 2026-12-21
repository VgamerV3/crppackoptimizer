package ro.cartierrp.crppackoptimizer.loader;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wraps the main-thread {@code apply()} executor during resource reloads so
 * window events are pumped whenever continuous apply work exceeds 25 ms,
 * preventing OS "Not Responding" hangs during heavy apply bursts.
 */
public final class FrameBudgetedApplyExecutor implements Executor {
	public static final long DEFAULT_BUDGET_NS = 25_000_000L; // 25 ms

	private static volatile Runnable eventPumpCallback;

	private final Executor delegate;
	private final long budgetNs;
	private final Runnable pumpAction;
	private final AtomicLong lastPumpNs = new AtomicLong(System.nanoTime());

	public FrameBudgetedApplyExecutor(Executor delegate, long budgetNs, Runnable pumpAction) {
		this.delegate = Objects.requireNonNull(delegate, "delegate");
		this.budgetNs = Math.max(1_000_000L, budgetNs);
		this.pumpAction = pumpAction;
	}

	public static void setEventPumpCallback(Runnable callback) {
		eventPumpCallback = callback;
	}

	public static Executor wrap(Executor reloadExecutor) {
		Runnable callback = eventPumpCallback;
		if (callback == null || reloadExecutor == null || reloadExecutor instanceof FrameBudgetedApplyExecutor) {
			return reloadExecutor;
		}
		return new FrameBudgetedApplyExecutor(reloadExecutor, DEFAULT_BUDGET_NS, callback);
	}

	@Override
	public void execute(Runnable command) {
		Objects.requireNonNull(command, "command");
		delegate.execute(() -> {
			try {
				command.run();
			} finally {
				maybePumpEvents();
			}
		});
	}

	void maybePumpEvents() {
		long now = System.nanoTime();
		long prev = lastPumpNs.get();
		if (now - prev >= budgetNs && lastPumpNs.compareAndSet(prev, now)) {
			if (pumpAction != null) {
				pumpAction.run();
			}
		}
	}
}

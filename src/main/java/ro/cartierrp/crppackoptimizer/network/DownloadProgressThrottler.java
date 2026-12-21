package ro.cartierrp.crppackoptimizer.network;

import java.util.OptionalLong;

/**
 * Throttles resource pack download progress toast dispatches so large downloads
 * schedule at most ~100 main-thread updates instead of tens of thousands.
 */
public final class DownloadProgressThrottler {
	private static final long MIN_INTERVAL_NS = 100_000_000L; // 100 ms
	private static final int MIN_PERCENT_STEP = 1;

	private int lastReportedPercent = -1;
	private long lastUpdateNs;
	private long lastReportedBytes = -1L;

	public boolean shouldUpdate(long downloadedBytes, OptionalLong totalBytes, long nowNs) {
		if (lastReportedBytes < 0L) {
			record(downloadedBytes, percentOf(downloadedBytes, totalBytes), nowNs);
			return true;
		}
		if (totalBytes.isPresent()) {
			long total = totalBytes.getAsLong();
			if (total > 0L && downloadedBytes >= total) {
				if (lastReportedPercent < 100) {
					record(downloadedBytes, 100, nowNs);
					return true;
				}
				return false;
			}
			int percent = percentOf(downloadedBytes, totalBytes);
			if (percent - lastReportedPercent >= MIN_PERCENT_STEP) {
				record(downloadedBytes, percent, nowNs);
				return true;
			}
			if (nowNs - lastUpdateNs >= MIN_INTERVAL_NS && downloadedBytes != lastReportedBytes) {
				record(downloadedBytes, percent, nowNs);
				return true;
			}
			return false;
		}
		if (nowNs - lastUpdateNs >= MIN_INTERVAL_NS && downloadedBytes != lastReportedBytes) {
			record(downloadedBytes, -1, nowNs);
			return true;
		}
		return false;
	}

	public void reset() {
		lastReportedPercent = -1;
		lastUpdateNs = 0L;
		lastReportedBytes = -1L;
	}

	private void record(long bytes, int percent, long nowNs) {
		lastReportedBytes = bytes;
		lastReportedPercent = percent;
		lastUpdateNs = nowNs;
	}

	private static int percentOf(long downloaded, OptionalLong total) {
		if (total.isEmpty()) {
			return -1;
		}
		long t = total.getAsLong();
		if (t <= 0L) {
			return -1;
		}
		long pct = (downloaded * 100L) / t;
		return (int) Math.max(0L, Math.min(100L, pct));
	}
}

package main.java.general;

/** Keeps a briefly displayed TH report until the Baron's haul end reaches the chat log. */
final class BaronHaulScan {
	// Emerald logs: the losing champion's report can precede "sends ye on yer way" by six seconds.
	static final long REPORT_LEAD_MS = 10_000;
	private long start, capturedAt;
	private boolean scanned;
	private DRGroupData captured;

	boolean pending(long haulStart) {
		if (start != haulStart) {
			start = haulStart;
			captured = null;
			capturedAt = 0;
			scanned = false;
		}
		return start > 0 && !scanned;
	}

	void observe(long haulStart, long now, DRGroupData report) {
		if (!pending(haulStart) || report == null || report.isEmpty()
				|| !RecordChecker.DEN.equals(RecordChecker.activityOf(report))
				|| !report.data.containsKey(RecordChecker.HAUL)) return;
		captured = report;
		capturedAt = now;
	}

	DRGroupData ready(long haulStart, long haulEnd) {
		if (!pending(haulStart) || haulEnd <= start || capturedAt < haulEnd - REPORT_LEAD_MS) return null;
		return captured;
	}

	void scanned(long haulStart) {
		if (pending(haulStart)) { scanned = true; captured = null; }
	}
}

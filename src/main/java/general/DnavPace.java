package main.java.general;

/** Live pace from wolf-count drops, with a fixed bonus for lower-value opening boards. */
final class DnavPace {
	// 2.1 approximates the midpoint of 125/71 and 173/71 for mixed opening moves.
	// The first 45 s are a heuristic window for staggered navvers' lower-value opening boards.
	private static final double OPENING_MULTIPLIER = 2.1;
	private static final long OPENING_WINDOW_MS = 45_000;
	private long periodStart = Long.MIN_VALUE, latestAt;
	private int initialCount = -1, latestLeft = -1, openingProgress;

	/** Estimated clear time, or 0 until progress is observed. Actual wolves left are never scaled. */
	long clearAt(int initial, int left, long changedAt, long start) {
		if (start != periodStart || initial != initialCount) {
			periodStart = start;
			initialCount = initial;
			latestLeft = -1;
			openingProgress = 0;
			latestAt = start;
		}
		if (left < 0 || initial <= 0 || left > initial || changedAt <= start || changedAt < latestAt) return 0;
		if (latestLeft < 0 || left > latestLeft) {
			// A corrected count invalidates the previous allocation of early progress.
			latestLeft = initial;
			openingProgress = 0;
		}
		if (left < latestLeft) {
			if (changedAt - start <= OPENING_WINDOW_MS) openingProgress += latestLeft - left;
			latestLeft = left;
			latestAt = changedAt;
		}
		double progress = initial - latestLeft + (OPENING_MULTIPLIER - 1) * openingProgress;
		if (progress <= 0) return 0;
		// Keep the earned opening bonus after 45 s; its contribution to the average rate gradually fades.
		return latestAt + Math.round(latestLeft * (double) (latestAt - start) / progress);
	}
}

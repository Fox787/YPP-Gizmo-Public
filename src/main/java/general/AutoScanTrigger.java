package main.java.general;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * When auto scan should look for a duty report, from log end times only (no scene reading):
 *   Den   a station period's end, from the chat log (StationClock periods)
 *   Lair  the final duty report the client shows (game log) at a round's end from the chat log's
 *         15-second warning; the chat round end itself if the game log has no such report
 *   CI    the forage deadline, kept pending until scanned or superseded (RumbleClock). A report
 *         without Foraging (an older ship report still on screen) is skipped and looked for again
 *         CI_RETRY_MS later.
 * Den and Lair arm auto scan for WINDOW_MS; CI waits for the player to open the report.
 * Once a report has been scanned for an end, that end doesn't arm it again.
 */
final class AutoScanTrigger {

	/** How long after a station end auto scan keeps looking for the duty report. */
	static final long WINDOW_MS = 5_000;
	static final long CI_STABLE_MS = 500;
	/** After skipping a CI report without Foraging, wait this long before looking again. */
	static final long CI_RETRY_MS = 1_000;

	private final Deque<Long> scanned = new ArrayDeque<>();
	private long candidateEnd, candidateSince;
	private String candidateReport;
	private long ciRetryAt;

	/** The end (ms) that arms auto scan now, or 0 if none does. Ends of 0 are unknown. */
	long armed(long now, long... ends) {
		for (long end : ends)
			if (unscanned(now, end, WINDOW_MS)) return end;
		return 0;
	}

	long armedCi(long now, long end) { return end > 0 && now >= end && !scanned.contains(end) ? end : 0; }

	private boolean unscanned(long now, long end, long window) {
		return end > 0 && now >= end && now - end <= window && !scanned.contains(end);
	}

	/** Accept CI once its report has stopped changing briefly, with no fixed startup delay. */
	boolean ciReportReady(long now, long end, String report) {
		if (report == null || armedCi(now, end) == 0) {
			candidateReport = null;
			return false;
		}
		if (candidateEnd != end || !report.equals(candidateReport)) {
			candidateEnd = end;
			candidateReport = report;
			candidateSince = now;
			return false;
		}
		return now - candidateSince >= CI_STABLE_MS;
	}

	/** A CI report is the forage's only if it has a Foraging station; older ship reports don't. */
	static boolean isForageReport(DRGroupData report) {
		return report != null && report.data.containsKey(RecordChecker.FORAGE);
	}

	/** The CI report on screen isn't the forage's: forget it and look again in CI_RETRY_MS. */
	void ciNotForage(long now) {
		candidateReport = null;
		ciRetryAt = now + CI_RETRY_MS;
	}

	/** True while waiting to look again after skipping a CI report. */
	boolean ciWaiting(long now) { return now < ciRetryAt; }

	/** How close the client's final report must be to the chat's lair round end to be that round's. */
	static final long LAIR_MATCH_MS = 5_000;
	/** With no matching report this long after the chat's round end, the round end arms auto scan itself. */
	static final long LAIR_FALLBACK_MS = 3_000;

	/** The lair round end that arms auto scan: the matching final report, else the chat round end once it's late. */
	static long lairEnd(long now, long chatRoundEnd, long finalReport) {
		if (chatRoundEnd <= 0) return 0;
		if (finalReport > 0 && Math.abs(finalReport - chatRoundEnd) <= LAIR_MATCH_MS) return finalReport;
		return now - chatRoundEnd >= LAIR_FALLBACK_MS ? chatRoundEnd : 0;
	}

	/** A report was scanned for this end: don't arm for it again. */
	void scanned(long end) {
		if (end <= 0 || scanned.contains(end)) return;
		scanned.addLast(end);
		while (scanned.size() > 8) scanned.removeFirst();
	}
}

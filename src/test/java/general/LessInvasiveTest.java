package main.java.general;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Phase 5: auto scan and timing from logs only; the scene is read only when opted in. */
class LessInvasiveTest {

	@Test
	void autoScanArmsForAFewSecondsAfterEachLogEndAndOnlyOnce() {
		AutoScanTrigger trigger = new AutoScanTrigger();
		long den = 1_000_000, lair = 2_000_000, ci = 3_000_000;
		assertEquals(0, trigger.armed(den - 1, den, 0, 0), "not before the end");
		assertEquals(den, trigger.armed(den + 4_000, den, 0, 0));
		assertEquals(0, trigger.armed(den + AutoScanTrigger.WINDOW_MS + 1, den, 0, 0), "window closed");
		trigger.scanned(den);
		assertEquals(0, trigger.armed(den + 1_000, den, 0, 0), "already scanned for this end");
		assertEquals(lair, trigger.armed(lair + 1_000, den, lair, 0));
		assertEquals(ci, trigger.armed(ci + 2_000, den, lair, ci));
		assertEquals(0, trigger.armed(5_000_000, 0, 0, 0), "nothing known");
	}

	@Test
	void ciWaitsForTheReportToSettleBeforeScanning() {
		var trigger = new AutoScanTrigger();
		long end = 1_000_000;
		assertFalse(trigger.ciReportReady(end, end, "Alice: 4"));
		assertFalse(trigger.ciReportReady(end + 250, end, "Alice: 4; Bob: 8"), "crew rows changed");
		assertFalse(trigger.ciReportReady(end + 500, end, "Alice: 4; Bob: 8"));
		assertTrue(trigger.ciReportReady(end + 750, end, "Alice: 4; Bob: 8"), "scan promptly once the crew rows settle");
		trigger.scanned(end);
		assertEquals(0, trigger.armedCi(end + 4_000, end));
		assertFalse(trigger.ciReportReady(end + 4_000, end, "Alice: 4; Bob: 8"), "only scan once");
	}

	@Test
	void ciKeepsLookingForALateReportWithoutExtendingOtherVoyages() {
		var trigger = new AutoScanTrigger();
		long end = 1_000_000;
		assertEquals(0, trigger.armed(end + 8_000, end), "ordinary window is unchanged");
		assertEquals(end, trigger.armedCi(end + 8_000, end));
		assertFalse(trigger.ciReportReady(end + 8_000, end, "late crew report"));
		assertTrue(trigger.ciReportReady(end + 9_000, end, "late crew report"));
		assertEquals(end, trigger.armedCi(end + 60_000, end), "dismissal must not time out the pending scan");
		assertFalse(trigger.ciReportReady(end + 60_000, end, null));
		assertFalse(trigger.ciReportReady(end + 61_000, end, "reopened report"));
		assertTrue(trigger.ciReportReady(end + 61_500, end, "reopened report"));
	}

	@Test
	void ciCanScanAfterDismissalEvenWhenNoReportDisplayWasLogged() {
		var clock = new RumbleClock();
		var trigger = new AutoScanTrigger();
		long start = feed(clock, "2026/12/07 20:06:54:987 INFO hn.doLog: Stopping foraging in 119 seconds");
		long end = clock.ciAutoScanEnd();
		assertEquals(start + 120_000, end);
		assertEquals(0, trigger.armedCi(end - 1, end), "do not scan a mid-forage report");
		feed(clock, "2026/12/07 20:08:54:825 INFO hn.doLog: Asking server to stop foraging");
		assertEquals(0, clock.lastCiReport(), "dismissal can skip the report display event");
		assertEquals(end, trigger.armedCi(end + 60_000, clock.ciAutoScanEnd()));
		assertFalse(trigger.ciReportReady(end + 60_000, end, "reopened crew report"));
		assertTrue(trigger.ciReportReady(end + 60_500, end, "reopened crew report"));
		trigger.scanned(end);
		clock.feed("showDutyReport", end + 61_000);
		assertEquals(0, trigger.armedCi(end + 61_000, clock.ciAutoScanEnd()), "reopening again must not rescan");
	}

	@Test
	void pendingCiScanIsSupersededByTheNextForageAndClearedOnSceneExit() {
		var clock = new RumbleClock();
		var trigger = new AutoScanTrigger();
		long start = 1_000_000;
		clock.feed("Stopping foraging in 119 seconds", start);
		long firstEnd = clock.ciAutoScanEnd();
		assertEquals(firstEnd, trigger.armedCi(firstEnd + 60_000, firstEnd));
		clock.feed("Stopping foraging in 119 seconds", firstEnd + 180_000);
		assertNotEquals(firstEnd, clock.ciAutoScanEnd());
		assertEquals(0, trigger.armedCi(firstEnd + 181_000, clock.ciAutoScanEnd()), "don't read a new forage's partial report for the previous round");
		clock.feed("Removing chat display for leaving scene [scene=data.GauntletSceneObject:1]", firstEnd + 182_000);
		assertEquals(0, clock.ciAutoScanEnd());
		clock.feed("Stopping foraging in 119 seconds", firstEnd + 200_000);
		clock.feed("Disabling skirmish environment mod [mod=dark_seas]", firstEnd + 201_000);
		assertEquals(0, clock.ciAutoScanEnd());
	}

	@Test
	void missingReportsAndNewCiRoundsRestartTheSettlingPeriod() {
		var trigger = new AutoScanTrigger();
		long end = 1_000_000;
		assertFalse(trigger.ciReportReady(end + 2_000, end, "crew report"));
		assertFalse(trigger.ciReportReady(end + 3_000, end, null));
		assertFalse(trigger.ciReportReady(end + 4_000, end, "crew report"));
		assertTrue(trigger.ciReportReady(end + 5_000, end, "crew report"));
		long next = end + 300_000;
		assertFalse(trigger.ciReportReady(next + 2_000, next, "crew report"), "same totals in a new round still need to settle");
		assertTrue(trigger.ciReportReady(next + 3_000, next, "crew report"));
	}

	@Test
	void lairRoundEndComesFromTheChatWarning() {
		StationClock clock = new StationClock();
		long at = 10_000_000;
		clock.message("Welcome to the vampire sanctum.", at);
		assertEquals(0, clock.lastLairRoundEnd());
		clock.message("Ye hear the sound of rustling in coffins.", at + 100_000);
		assertEquals(at + 115_000, clock.lastLairRoundEnd());
		clock.message(StationClock.ARRIVAL, at + 200_000);   // left for Woodhallow
		assertEquals(0, clock.lastLairRoundEnd());
	}

	private static long feed(RumbleClock clock, String line) {
		long at = RumbleClock.lineTime(line, 0);
		clock.feed(line, at);
		return at;
	}

	@Test
	void ciReportIsTheOneRightAfterForagingStops() {
		// Cursed Isles, 2026/11/18 (game log): two forage games end mid-period, then the period's report.
		RumbleClock clock = new RumbleClock();
		feed(clock, "2026/11/18 05:41:56:299 INFO ih.doLog: Stopping foraging in 119 seconds");
		feed(clock, "2026/11/18 05:42:59:331 INFO ih.doLog: Displaying game over duty report.");
		long mid = feed(clock, "2026/11/18 05:42:59:333 INFO ih.doLog: Game did start [diff=8]");
		clock.settleReport(mid + 5_000);
		assertEquals(0, clock.lastCiReport(), "a mid-period report");
		assertEquals(0, clock.lastFinalReport(), "a new game started right after it");
		feed(clock, "2026/11/18 05:43:55:921 INFO ih.doLog: Asking server to stop foraging");
		long report = feed(clock, "2026/11/18 05:43:56:421 INFO ih.doLog: Displaying game over duty report.");
		assertEquals(report, clock.lastCiReport());
		assertEquals(report, clock.lastFinalReport());
	}

	@Test
	void stationEndReportIsFinalWhenNoNewGameFollows() {
		// Woodhallow stations closing, 2026/11/18 06:26:50 (game log).
		RumbleClock clock = new RumbleClock();
		long report = feed(clock, "2026/11/18 06:26:50:987 INFO ih.doLog: Displaying game over duty report.");
		clock.settleReport(report + 500);
		assertEquals(0, clock.lastFinalReport(), "a new game could still start");
		clock.settleReport(report + RumbleClock.NO_NEW_GAME_MS);
		assertEquals(report, clock.lastFinalReport());
		assertEquals(0, clock.lastCiReport(), "not a forage period");
	}

	@Test
	void lairArmsOnTheReportAtTheRoundEndElseTheChatTime() {
		long round = 1_000_000;
		assertEquals(round + 400, AutoScanTrigger.lairEnd(round + 500, round, round + 400));
		assertEquals(0, AutoScanTrigger.lairEnd(round + 1_000, round, round - 60_000), "an earlier report, chat end not late yet");
		assertEquals(round, AutoScanTrigger.lairEnd(round + AutoScanTrigger.LAIR_FALLBACK_MS, round, 0), "no report logged");
		assertEquals(0, AutoScanTrigger.lairEnd(round + 10_000, 0, round), "not in a lair round");
	}
}

package main.java.general;

import com.threerings.yohoho.island.data.WerewolfIsleSceneObject;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;
import static org.junit.jupiter.api.Assertions.*;

class ForestTimingTest {
	private static StationClock clock() {
		StationClock clock = new StationClock();
		clock.message("8 o' 8 still standin'! To yer stations!", 100_000);
		clock.message("The wolf-kin gather! 30 seconds!", 190_000);
		clock.message("8 o' 8 still standin'! To yer stations!", 300_000);
		clock.message("The wolf-kin gather! 30 seconds!", 570_000);
		return clock;
	}

	private static ActivityTracker tracker(StationClock clock) {
		ActivityTracker tracker = new ActivityTracker(null, clock);
		tracker.setSelf("Observer");
		tracker.trackSceneFrom(99_000);
		return tracker;
	}

	private static DRGroupData report() {
		DRGroupData report = new DRGroupData();
		report.setActivity(RecordChecker.DEN);
		report.put("Navigating", "Bekz", "Frenetic", new int[]{1, 0, 5}, 16);
		report.put("Foraging", "Bekz", "Swift", new int[]{18, 0, 0}, 18);
		report.put("Foraging", "Xioch", "Swift", new int[]{78, 0, 0}, 78);
		return report;
	}

	private static ActivityTracker.Row nav(ActivityTracker tracker) { return tracker.lastPeriod().rows.get(0); }
	private static ActivityTracker.Row forage(ActivityTracker tracker) { return tracker.lastPeriod().rows.get(1); }

	@Test void waitingBeforeADifferentStationLeavesTheWholeSwitchWindowUncounted() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 10, 300_000);
		tracker.observeSceneActivity("Bekz", 10, 399_750);
		tracker.observeSceneActivity("Bekz", -1, 400_000);
		tracker.observeSceneActivity("Bekz", -1, 409_750);
		tracker.observeSceneActivity("Bekz", 56, 410_000);
		tracker.report(report(), 600_000);
		assertEquals(99_750, nav(tracker).ms);
		assertEquals(190_000, forage(tracker).ms);
		assertEquals(10_250, 300_000 - nav(tracker).ms - forage(tracker).ms);
	}

	@Test void returningToTheSameStationKeepsWaitingInThatStationsTime() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 10, 300_000);
		tracker.observeSceneActivity("Bekz", 10, 349_750);
		tracker.observeSceneActivity("Bekz", -1, 350_000);
		tracker.observeSceneActivity("Bekz", 10, 360_000);
		tracker.observeSceneActivity("Bekz", 10, 449_750);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(149_750, nav(tracker).ms);
		assertEquals(150_000, forage(tracker).ms);
	}

	@Test void waitingToTheEndStaysWithTheLastStation() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 10, 300_000);
		tracker.observeSceneActivity("Bekz", 10, 399_750);
		tracker.observeSceneActivity("Bekz", 56, 400_000);
		tracker.observeSceneActivity("Bekz", 56, 499_750);
		tracker.observeSceneActivity("Bekz", -1, 500_000);
		tracker.report(report(), 600_000);
		assertEquals(99_750, nav(tracker).ms);
		assertEquals(200_000, forage(tracker).ms);
	}

	@Test void reseedsAnUnchangedSymbolAtEachRoundWithoutNeedingABlankOrFrayPoll() {
		StationClock clock = clock();
		ActivityTracker tracker = tracker(clock);
		tracker.observeSceneActivity("Bekz", 10, 101_000);
		tracker.observeSceneActivity("Bekz", 10, 301_000);
		tracker.observeSceneActivity("Bekz", 10, 449_750);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(149_750, nav(tracker).ms);
		assertEquals(150_000, forage(tracker).ms);
	}

	@Test void recordsAStationAlreadySeenBeforeTheChatBoundaryAgainInsideTheRound() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 10, 298_000);
		tracker.observeSceneActivity("Bekz", 10, 300_250);
		tracker.observeSceneActivity("Bekz", 10, 449_750);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(149_750, nav(tracker).ms);
		assertTrue(forage(tracker).hasRate());
	}

	@Test void timesALateStartFromItsObservationInsteadOfDiscardingTheSplit() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 0, 300_250);
		tracker.observeSceneActivity("Bekz", 10, 340_000);
		tracker.observeSceneActivity("Bekz", 10, 449_750);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(109_750, nav(tracker).ms);
		assertEquals(150_000, forage(tracker).ms);
		assertTrue(nav(tracker).timingIssue.isEmpty());
	}

	@Test void observedWaitingDoesNotBecomeStationTimeEvenWithinTheOpeningTolerance() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", -1, 300_250);
		tracker.observeSceneActivity("Bekz", 10, 310_000);
		tracker.observeSceneActivity("Bekz", 10, 449_750);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(139_750, nav(tracker).ms);
	}

	@Test void savesDifferentUnknownCodesAndExplainsAnAmbiguousSwitch() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 10, 301_000);
		tracker.observeSceneActivity("Bekz", 137, 400_000);
		tracker.observeSceneActivity("Bekz", 138, 410_000);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(0, nav(tracker).ms);
		assertEquals(0, forage(tracker).ms);
		assertTrue(nav(tracker).timingIssue.contains("137"));
		String json = RunLog.toJson(tracker.lastPeriod(), "Observer", "Emerald", Path.of("run.jsonl"), "woodhallow");
		assertTrue(json.contains("\"station_activity\""));
		assertTrue(json.contains("\"activity_code\":137,\"observed\":400000"));
		assertTrue(json.contains("\"activity_code\":138,\"observed\":410000"));
		assertTrue(json.contains("\"timing_issue\":\"unrecognised activity 137"));
		assertEquals(15.6, ActivityTracker.rate(tracker.lastPeriod().rows.get(2)), 0.0001);
	}

	@Test void bridgesAnUnknownSymbolWhenTheSameStationReturnsOnBothSides() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 10, 301_000);
		tracker.observeSceneActivity("Bekz", 137, 350_000);
		tracker.observeSceneActivity("Bekz", 10, 360_000);
		tracker.observeSceneActivity("Bekz", 10, 449_750);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(149_750, nav(tracker).ms);
		assertTrue(forage(tracker).hasRate());
	}

	@Test void recoveredSceneFailureWarnsOnlyOnceAtTheEndWithoutRequiringAScan() {
		StationClock clock = clock();
		ActivityTracker tracker = tracker(clock);
		List<String> warnings = new ArrayList<>();
		tracker.setOnTimingWarning(warnings::add);
		tracker.recordSceneRead(true, "", 300_000);
		tracker.recordSceneRead(false, "Island scene unavailable", 400_000);
		tracker.recordSceneRead(true, "", 410_000);
		tracker.flushTimingWarnings(599_999);
		assertTrue(warnings.isEmpty());
		tracker.flushTimingWarnings(600_000);
		tracker.flushTimingWarnings(600_250);
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).contains("10.0s"));
		assertTrue(warnings.get(0).contains("Island scene unavailable"));
	}

	@Test void unknownSymbolWarningIsAlsoHeldUntilTheEnd() {
		ActivityTracker tracker = tracker(clock());
		List<String> warnings = new ArrayList<>();
		tracker.setOnTimingWarning(warnings::add);
		tracker.observeSceneActivity("Bekz", 137, 301_000);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.flushTimingWarnings(599_999);
		assertTrue(warnings.isEmpty());
		tracker.flushTimingWarnings(600_000);
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).contains("Bekz: unrecognised activity 137"));
	}

	@Test void aCleanFollowingRoundRecoversAndDoesNotRepeatThePreviousWarning() {
		StationClock clock = clock();
		ActivityTracker tracker = tracker(clock);
		List<String> warnings = new ArrayList<>();
		tracker.setOnTimingWarning(warnings::add);
		tracker.recordSceneRead(false, "Island scene unavailable", 300_000);
		tracker.flushTimingWarnings(600_000);
		clock.message("8 o' 8 still standin'! To yer stations!", 700_000);
		clock.message("The wolf-kin gather! 30 seconds!", 970_000);
		tracker.recordSceneRead(true, "", 700_000);
		tracker.observeSceneActivity("Bekz", 10, 700_250);
		tracker.observeSceneActivity("Bekz", 10, 849_750);
		tracker.observeSceneActivity("Bekz", 56, 850_000);
		tracker.report(report(), 1_000_000);
		tracker.flushTimingWarnings(1_000_000);
		assertEquals(1, warnings.size());
		assertTrue(nav(tracker).hasRate());
		assertTrue(forage(tracker).hasRate());
	}

	@Test void aSceneGapCannotProduceAnApparentlyCompleteSplit() {
		ActivityTracker tracker = tracker(clock());
		tracker.recordSceneRead(true, "", 300_000);
		tracker.observeSceneActivity("Bekz", 10, 301_000);
		tracker.recordSceneRead(false, "Scene polling paused", 400_000);
		tracker.recordSceneRead(true, "", 410_000);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(0, nav(tracker).ms);
		assertTrue(nav(tracker).timingIssue.contains("Scene polling paused"));
		String json = RunLog.toJson(tracker.lastPeriod(), "Observer", "Emerald", Path.of("run.jsonl"), "woodhallow");
		assertTrue(json.contains("\"scene_reads\""));
		assertTrue(json.contains("\"readable\":false"));
	}

	@Test void staleFrayingFlagDoesNotHideStationsAfterTheChatStartsTheRound() throws Exception {
		ActivityTracker tracker = tracker(clock());
		WerewolfIsleSceneObject scene = new WerewolfIsleSceneObject();
		scene.fraying = true;
		WerewolfIsleSceneObject.Occupant pirate = new WerewolfIsleSceneObject.Occupant();
		pirate.username = "Bekz";
		pirate.activity = 10;
		scene.occupantInfo.add(pirate);
		var field = ActivityTracker.class.getDeclaredField("scene");
		field.setAccessible(true);
		field.set(tracker, scene);
		for (long now = 300_000; now < 600_000; now += 250) {
			pirate.activity = now < 450_000 ? 10 : 56;
			tracker.poll(now);
		}
		tracker.report(report(), 600_000);
		assertTrue(nav(tracker).hasRate());
		assertTrue(forage(tracker).hasRate());
	}

	@Test void actualPollFailuresWarnAtTheRoundEndAndNeverDuringTheRound() {
		ActivityTracker tracker = tracker(clock());
		List<String> warnings = new ArrayList<>();
		tracker.setOnTimingWarning(warnings::add);
		tracker.poll(300_000); // No window or cached scene: a real discovery failure.
		tracker.poll(599_750);
		assertTrue(warnings.isEmpty());
		tracker.poll(600_000);
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).contains("Scene could not be read"));
	}

	@Test void earlyEndReleasesTheWarningImmediatelyAndMidRoundRestartRemainsExplicit() {
		StationClock clock = clock();
		ActivityTracker tracker = tracker(clock);
		tracker.trackSceneFrom(350_000);
		List<String> warnings = new ArrayList<>();
		tracker.setOnTimingWarning(warnings::add);
		tracker.recordSceneRead(false, "Island scene unavailable", 350_000);
		tracker.flushTimingWarnings(400_000);
		assertTrue(warnings.isEmpty());
		clock.message("Beware! More wolf-kin approach!", 410_000);
		tracker.flushTimingWarnings(410_000);
		assertEquals(1, warnings.size());
		tracker.observeSceneActivity("Bekz", 10, 360_000);
		tracker.observeSceneActivity("Bekz", 56, 400_000);
		tracker.report(report(), 410_000);
		assertEquals(0, nav(tracker).ms);
		assertEquals("Scene tracking started during the round", nav(tracker).timingIssue);
	}

	public static class ScenePanel extends JPanel {
		private final com.threerings.whirled.data.SceneObject held;
		ScenePanel(com.threerings.whirled.data.SceneObject scene) { held = scene; }
		@Override public boolean isDisplayable() { return true; }
	}

	public static class BrokenScene extends com.threerings.whirled.data.SceneObject {
		@Override public boolean isActive() { throw new IllegalStateException("stale view"); }
	}

	@Test void discoveryFindsTheIslandBeyondAnUnrelatedSceneAndABrokenView() throws Exception {
		ActivityTracker tracker = tracker(clock());
		ScenePanel root = new ScenePanel(new com.threerings.whirled.data.SceneObject());
		root.add(new ScenePanel(new BrokenScene()));
		WerewolfIsleSceneObject island = new WerewolfIsleSceneObject();
		root.add(new ScenePanel(island));
		var find = ActivityTracker.class.getDeclaredMethod("findScene", java.awt.Component.class, int.class);
		find.setAccessible(true);
		assertSame(island, find.invoke(tracker, root, 0));
	}

	@Test void emptyOccupantsAreDiagnosedAndAGoodReadRecovers() throws Exception {
		ActivityTracker tracker = tracker(clock());
		WerewolfIsleSceneObject scene = new WerewolfIsleSceneObject();
		var field = ActivityTracker.class.getDeclaredField("scene");
		field.setAccessible(true);
		field.set(tracker, scene);
		List<String> warnings = new ArrayList<>();
		tracker.setOnTimingWarning(warnings::add);
		for (long now = 300_000; now < 600_000; now += 250) {
			if (now == 310_000) {
				WerewolfIsleSceneObject.Occupant pirate = new WerewolfIsleSceneObject.Occupant();
				pirate.username = "Bekz";
				pirate.activity = 10;
				scene.occupantInfo.add(pirate);
			}
			tracker.poll(now);
		}
		assertTrue(warnings.isEmpty());
		tracker.poll(600_000);
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).contains("No pirate activity available"));
		tracker.report(report(), 600_000);
		assertTrue(tracker.lastPeriod().sceneReads.stream().anyMatch(ActivityTracker.SceneRead::readable));
	}

	@Test void finishingRumbleAtTheOpeningIsKnownWaitingRatherThanAnUnknownSymbol() {
		ActivityTracker tracker = tracker(clock());
		tracker.observeSceneActivity("Bekz", 42, 300_250);
		tracker.observeSceneActivity("Bekz", 10, 302_000);
		tracker.observeSceneActivity("Bekz", 10, 449_750);
		tracker.observeSceneActivity("Bekz", 56, 450_000);
		tracker.report(report(), 600_000);
		assertEquals(147_750, nav(tracker).ms);
		assertTrue(nav(tracker).timingIssue.isEmpty());
	}

	@Test void aWholeRoundMissedByThePollingLoopStillWarnsAfterwards() {
		ActivityTracker tracker = tracker(clock());
		List<String> warnings = new ArrayList<>();
		tracker.setOnTimingWarning(warnings::add);
		tracker.poll(299_000);
		tracker.poll(600_000);
		assertEquals(1, warnings.size());
		assertTrue(warnings.get(0).contains("no scene observations"));
	}

	public static class BadOccupant extends WerewolfIsleSceneObject.Occupant {
		public Object activity = "unreadable";
	}

	@Test void aBrokenOccupantDoesNotPreventReadingTheRemainingPirates() throws Exception {
		ActivityTracker tracker = tracker(clock());
		WerewolfIsleSceneObject scene = new WerewolfIsleSceneObject();
		scene.occupantInfo.add(new BadOccupant());
		WerewolfIsleSceneObject.Occupant pirate = new WerewolfIsleSceneObject.Occupant();
		pirate.username = "Bekz";
		pirate.activity = 10;
		scene.occupantInfo.add(pirate);
		var field = ActivityTracker.class.getDeclaredField("scene");
		field.setAccessible(true);
		field.set(tracker, scene);
		tracker.poll(300_000);
		tracker.report(report(), 600_000);
		assertTrue(tracker.lastPeriod().stationActivity.stream().anyMatch(event -> event.pirate().equals("Bekz") && event.code() == 10));
		assertTrue(tracker.lastPeriod().sceneReads.stream().anyMatch(read -> !read.readable() && read.detail().contains("ClassCastException")));
	}
}

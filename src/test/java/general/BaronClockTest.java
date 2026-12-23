package main.java.general;

import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BaronClockTest {
	static final String OPEN = "The treasure drums be open! Haul all ye can from the green an' gold drums while yer champions hold off the Baron!";
	static final String TIRED = "Grizzled Baron says, \"Bah! I tire o' this one. Who's next?\"";
	static final String END = "The Grizzled Baron sends ye on yer way. Every chest be yers!";

	@Test void completedStagesIncludeChampionDurationOutcomeAndCrewBasedDifficulty() {
		for (int crew : new int[]{4, 6, 7, 8}) {
			var clock = new BaronClock();
			clock.chat(crew + " o' " + crew + " still standin'! To yer stations!", 1_000);
			clock.chat(OPEN, 10_000);
			clock.gameLog("Reporting ready data.BoxingObject:1(Grizzled Baron, First):0.", 14_947);
			clock.chat("Game over.  Winner: First.", 105_000);
			clock.chat(TIRED, 105_000);
			clock.chat("Grizzled Baron says, \"Second! Step up an' face me!\"", 129_000);
			clock.chat("The Grizzled Baron has beaten Second!", 218_000);
			clock.chat(END, 224_000);
			var stages = clock.bouts();
			assertEquals(2, stages.size());
			assertEquals("First", stages.get(0).pirate());
			assertEquals(90_053, stages.get(0).end() - stages.get(0).start());
			assertEquals("game_log", stages.get(0).startSource());
			assertEquals("won", stages.get(0).outcome());
			assertEquals("lost", stages.get(1).outcome());
			assertEquals(Math.max(1, 7 - crew), stages.get(0).difficulty());
			assertEquals(Math.max(1, 7 - crew) + 1, stages.get(1).difficulty());
		}
	}

	@Test void interruptedBoutKeepsUnknownOutcomeAndDifficultyWithoutInventingCrewEvidence() {
		var clock = new BaronClock(); clock.chat(OPEN, 10_000); clock.chat(END, 20_000);
		var stage = clock.bouts().get(0);
		assertNull(stage.difficulty());
		assertEquals("unknown", stage.outcome());
		assertEquals("estimated", stage.startSource());
	}

	@Test void logsEachFinishedBoutOnceAcrossRestartsWithoutNeedingAReport(@org.junit.jupiter.api.io.TempDir java.nio.file.Path folder) throws Exception {
		var previous = GameLog.dataFolder();
		var prefs = new MemoryPreferences(null, "");
		try {
			GameLog.setDataFolder(folder);
			var game = new GameLog.Info(); game.pirate = "Observer"; game.ocean = "Emerald"; game.vesselId = 7L;
			var clock = new BaronClock();
			clock.chat("4 o' 4 still standin'! To yer stations!", 1_000);
			clock.chat(OPEN, 10_000);
			clock.gameLog("Reporting ready data.BoxingObject:1(Grizzled Baron, First):0.", 14_947);
			var log = new RunLog(prefs);
			log.recordBaronBouts(clock, game);
			var file = folder.resolve("emerald/baron_bouts_Observer.jsonl");
			assertFalse(java.nio.file.Files.exists(file));
			clock.chat(TIRED, 105_000);
			log.recordBaronBouts(clock, game);
			new RunLog(prefs).recordBaronBouts(clock, game);
			assertEquals(1, java.nio.file.Files.readAllLines(file).size());
			String saved = java.nio.file.Files.readString(file);
			assertTrue(saved.contains("\"pirate\":\"First\""));
			assertTrue(saved.contains("\"seconds\":90.053"));
			assertTrue(saved.contains("\"difficulty\":3,\"outcome\":\"won\""));
			assertNull(prefs.get("runlog.current", null), "bout logging must not change pending run bookkeeping");
		} finally { GameLog.setDataFolder(previous); }
	}

	@Test void scenePollingBeforeDelayedDrumsChatPreservesTheOpeningAndSwitches() {
		var clock = new BaronClock();
		for (long now = 10_000; now <= 12_000; now += 250)
			clock.observeScene("Other", now < 11_000 ? 51 : 42, now);
		clock.chat(OPEN, 10_000); // Arrives two seconds after its timestamp.
		for (long now = 12_250; now <= 20_000; now += 250) clock.observeScene("Other", 42, now);
		clock.chat(END, 20_000);
		assertEquals(750, clock.timing("Other", 20_000).ms());
		assertEquals(10_000, clock.visits().get(0).start());
		assertEquals(10_750, clock.visits().get(0).end());
	}

	@Test void scenePollingContinuesThroughFraysBeforeTheDrumsChatArrives() throws Exception {
		var clock = new StationClock();
		var tracker = new ActivityTracker(null, clock); tracker.trackSceneFrom(9_000);
		var scene = new com.threerings.yohoho.island.data.WerewolfIsleSceneObject();
		scene.fraying = true;
		var pirate = new com.threerings.yohoho.island.data.WerewolfIsleSceneObject.Occupant();
		pirate.username = "Other"; pirate.activity = 51;
		scene.occupantInfo.add(pirate);
		var sceneField = ActivityTracker.class.getDeclaredField("scene"); sceneField.setAccessible(true); sceneField.set(tracker, scene);
		for (long now = 10_000; now <= 12_000; now += 250) tracker.poll(now);
		clock.message(OPEN, 10_000);
		for (long now = 12_250; now <= 20_000; now += 250) tracker.poll(now);
		clock.message(END, 20_000);
		assertEquals(10_000, clock.baron().timing("Other", 20_000).ms());
	}

	@Test void openingObservationAllowsOnePollingIntervalButStillRejectsLateStarts() {
		for (long delay : new long[]{2_048, BaronClock.OPENING_SCENE_GRACE_MS, BaronClock.OPENING_SCENE_GRACE_MS + 1}) {
			var clock = new BaronClock(); clock.chat(OPEN, 10_000);
			for (long now = 10_000 + delay; now < 30_000; now += 250) clock.observeScene("Other", 51, now);
			clock.observeScene("Other", 51, 30_000);
			clock.chat(END, 30_000);
			assertEquals(delay <= BaronClock.OPENING_SCENE_GRACE_MS ? 20_000 - delay : 0,
					clock.timing("Other", 30_000).ms());
		}
	}

	@Test void recordedDecember20OpeningKeepsAllSixHaulersRates() throws Exception {
		var clock = new StationClock(); clock.message(OPEN, 1797796771000L);
		try (var input = getClass().getResourceAsStream("/baron-activity-20261220-195931.csv")) {
			assertNotNull(input);
			for (String line : new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().skip(1).toList()) {
				String[] fields = line.split(",");
				int code = Integer.parseInt(fields[1]);
				long start = Long.parseLong(fields[2]), end = Long.parseLong(fields[3]);
				for (long now = start; now < end; now += 250) clock.baron().observeScene(fields[0], code, now);
				clock.baron().observeScene(fields[0], code, end);
			}
		}
		clock.baron().ownPuzzle("Jice", "HaulObject", 1797796772966L);
		clock.message(END, 1797797099000L);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		String[] pirates = {"Trushtsthtme", "Jice", "Vackert", "Rock", "Hazardis", "Imwashed"};
		int[] scores = {28, 23, 19, 17, 14, 13};
		long[] hauling = {325952, 326034, 325952, 233929, 233929, 233180};
		for (int i = 0; i < pirates.length; i++) report.put("Treasure Haul", pirates[i], "Frenetic", null, scores[i]);
		var tracker = new ActivityTracker(null, clock); tracker.report(report, 1797797100000L);
		for (int i = 0; i < pirates.length; i++) {
			var row = tracker.lastPeriod().rows.get(i);
			assertEquals(hauling[i], row.ms, pirates[i]);
			assertTrue(row.hasRate(), pirates[i]);
		}
	}

	@Test void followsRecordedBoutsAndCountdownWithoutCountingGameOverTwice() {
		var clock = new StationClock();
		clock.message(StationClock.ARRIVAL, 1_000);
		clock.message(OPEN, 10_000);
		var game = new RumbleClock();
		game.setBaronClock(clock.baron());
		game.feed("Reporting ready data.BoxingObject:5791(Grizzled Baron, Jice):0.", 14_947);
		assertEquals("Jice", clock.baron().champion());
		clock.message("Game over.  Winner: Jice.", 105_000);
		clock.message(TIRED, 105_000);
		assertEquals(129_000, clock.baron().nextAt());
		assertEquals(1, clock.baron().boutNumber());
		clock.message("Grizzled Baron says, \"Frutigeraero! Step up an' face me!\"", 129_000);
		assertEquals(2, clock.baron().boutNumber());
		assertEquals(0, clock.baron().nextAt());
		assertEquals("Frutigeraero", clock.baron().champion());
		clock.message("The Grizzled Baron has beaten Frutigeraero!", 218_000);
		assertEquals(0, clock.baron().nextAt());
		clock.message(END, 224_000);
		assertFalse(clock.inDen());
		assertEquals(224_000, clock.baron().end());
		clock.message(StationClock.ARRIVAL, 300_000);
		assertEquals(0, clock.baron().start());
		assertEquals(0, clock.baron().boutNumber());
	}

	@Test void boutClockRunsForOtherChampionsStopsAtResultsAndResetsForTheNextBout() {
		var clock = new BaronClock();
		assertNull(clock.boutTimer(1_000));
		clock.chat(OPEN, 10_000);
		assertNull(clock.boutTimer(13_000));
		assertEquals(new BaronClock.BoutTimer(6_000, false, true), clock.boutTimer(20_000));
		clock.gameLog("Reporting ready data.BoxingObject:1(Grizzled Baron, Jice):0.", 14_947);
		assertEquals(new BaronClock.BoutTimer(5_053, false, false), clock.boutTimer(20_000));
		clock.chat(TIRED, 105_000);
		assertEquals(new BaronClock.BoutTimer(90_053, true, false), clock.boutTimer(120_000));
		clock.chat("Grizzled Baron says, \"Other! Step up an' face me!\"", 129_000);
		clock.gameLog("Reporting ready data.HaulObject:2(Jice):0.", 130_000);
		assertEquals(new BaronClock.BoutTimer(31_000, false, false), clock.boutTimer(160_000));
		clock.chat("The Grizzled Baron has beaten Other!", 218_000);
		assertEquals(new BaronClock.BoutTimer(89_000, true, false), clock.boutTimer(220_000));
		clock.chat(END, 224_000);
		assertNull(clock.boutTimer(225_000));
		clock.reset();
		assertNull(clock.boutTimer(230_000));
	}

	@Test void timesOwnHaulVisitsWithoutAssumingUnobservedPiratesWereHauling() {
		var clock = new StationClock();
		clock.message(StationClock.ARRIVAL, 1_000);
		clock.message(OPEN, 10_000);
		var game = new RumbleClock();
		game.setBaronClock(clock.baron());
		game.feed("Reporting ready data.BoxingObject:5791(Grizzled Baron, Jice):0.", 14_000);
		clock.message(TIRED, 105_000);
		game.feed("Reporting ready data.HaulObject:1(Jice):0.", 108_000);
		clock.message("Grizzled Baron says, \"Other! Step up an' face me!\"", 129_000);
		game.feed("Popped [replaced=class com.threerings.piracy.puzzle.duty.haul.client.v]", 150_000);
		game.feed("Reporting ready data.HaulObject:2(Jice):0.", 155_000);
		clock.message(TIRED, 220_000);
		clock.message(END, 230_000);
		var tracker = new ActivityTracker(null, clock);
		var report = new DRGroupData();
		report.setActivity(RecordChecker.DEN);
		report.put("Treasure Haul", "Jice", "Frenetic", new int[]{5, 5, 5}, 15);
		report.put("Treasure Haul", "Other", "Frenetic", new int[]{5, 5, 5}, 15);
		tracker.report(report, 232_000);
		var rows = tracker.lastPeriod().rows;
		assertEquals(117_000, rows.get(0).ms);
		assertTrue(rows.get(0).exact);
		assertEquals(0, rows.get(1).ms);
		assertFalse(rows.get(1).exact);
		assertEquals(15 / (117_000 / 60_000.0), ActivityTracker.rate(rows.get(0)), 1e-9);
		assertTrue(ActivityTracker.describeTimes(tracker.lastPeriod()).contains("Other Treasure Haul unknown"));
		assertEquals(10_000, tracker.lastPeriod().start);
		assertEquals(230_000, tracker.lastPeriod().end);
		String saved = RunLog.toJson(tracker.lastPeriod(), "Jice", "Ice", java.nio.file.Path.of("run.jsonl"), "woodhallow");
		assertTrue(saved.contains("\"baron_bouts\":[{\"number\":1,\"pirate\":\"Jice\""));
		assertFalse(saved.contains("haul_phase_minus_bouts"));
	}

	@Test void longBaronHaulIsNotTruncatedToAFiveMinuteStationPeriod() {
		var clock = new StationClock();
		clock.message(OPEN, 10_000);
		clock.baron().ownPuzzle("Jice", "HaulObject", 12_000);
		clock.message(END, 710_000);
		var tracker = new ActivityTracker(null, clock);
		var report = new DRGroupData();
		report.setActivity(RecordChecker.DEN);
		report.put("Treasure Haul", "Jice", "Frenetic", new int[]{1, 2, 3}, 6);
		tracker.report(report, 712_000);
		assertEquals(698_000, tracker.lastPeriod().rows.get(0).ms);
		assertEquals(700_000, tracker.lastPeriod().end - tracker.lastPeriod().start);
	}

	@Test void recordedEarlyHaulCountsBothSidesOfTheChampionsBout() {
		var clock = new StationClock();
		var game = new RumbleClock();
		game.setBaronClock(clock.baron());
		game.feed("Reporting ready data.HaulObject:412517(Jice):0.", 1797642535778L);
		clock.message(OPEN, 1797642536000L);
		game.feed("Popped [replaced=class com.threerings.piracy.puzzle.duty.haul.client.x]", 1797642886745L);
		game.feed("Reporting ready data.BoxingObject:413762(Grizzled Baron, Jice):0.", 1797642887097L);
		game.feed("Reporting ready data.HaulObject:413958(Jice):0.", 1797642979462L);
		game.feed("Popped [replaced=class com.threerings.piracy.puzzle.duty.haul.client.x]", 1797643020838L);
		game.feed("Reporting ready data.HaulObject:414185(Jice):0.", 1797643021725L);
		clock.message(END, 1797643197000L);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		report.put("Treasure Haul", "Jice", "Frenetic", new int[]{0, 25, 21}, 46);
		var tracker = new ActivityTracker(null, clock);
		tracker.report(report, 1797643198801L);
		var row = tracker.lastPeriod().rows.get(0);
		assertEquals(567_396, row.ms);
		assertTrue(row.exact);
		assertEquals(4.86, Math.round(ActivityTracker.rate(row) * 100) / 100.0);
	}

	@Test void delayedDrumsChatPreservesAlreadyClosedHaulVisits() {
		var clock = new BaronClock();
		clock.gameLog("Reporting ready data.HaulObject:1(Jice):0.", 9_778);
		clock.gameLog("Popped [replaced=class com.threerings.piracy.puzzle.duty.haul.client.x]", 12_000);
		clock.chat(OPEN, 10_000);
		clock.gameLog("Reporting ready data.HaulObject:2(Jice):0.", 15_000);
		clock.chat(END, 20_000);
		assertEquals(7_000, clock.timing("Jice", 20_000).ms());
	}

	@Test void preBaronHaulStoppedByAnotherPuzzleOrArrivalDoesNotCarryIntoTheHaul() {
		for (boolean arrival : new boolean[]{false, true}) {
			var clock = new BaronClock();
			clock.gameLog("Reporting ready data.HaulObject:1(Jice):0.", 1_000);
			if (arrival) clock.chat(StationClock.ARRIVAL, 5_000);
			else clock.gameLog("Reporting ready data.ForageObject:2(Jice):0.", 5_000);
			clock.chat(OPEN, 10_000);
			clock.gameLog("Reporting ready data.HaulObject:3(Jice):0.", 15_000);
			clock.chat(END, 20_000);
			assertEquals(5_000, clock.timing("Jice", 20_000).ms());
		}
	}

	@Test void leavesOtherHaulUnknownWhenTheFirstChampionWasNotObserved() {
		var clock = new BaronClock();
		clock.chat(OPEN, 10_000);
		clock.chat(TIRED, 105_000);
		clock.chat(END, 110_000);
		assertEquals(0, clock.timing("Other", 110_000).ms());
	}

	@Test void measuresHaulingRumblingAndWaitingSeparatelyThroughAFray() throws Exception {
		var clock = new StationClock();
		clock.message(OPEN, 10_000);
		var tracker = new ActivityTracker(null, clock);
		tracker.trackSceneFrom(9_000);
		var scene = new com.threerings.yohoho.island.data.WerewolfIsleSceneObject();
		scene.fraying = true;
		var pirate = new com.threerings.yohoho.island.data.WerewolfIsleSceneObject.Occupant();
		pirate.username = "Other";
		scene.occupantInfo.add(pirate);
		var sceneField = ActivityTracker.class.getDeclaredField("scene"); sceneField.setAccessible(true); sceneField.set(tracker, scene);
		var poll = ActivityTracker.class.getDeclaredMethod("poll", long.class); poll.setAccessible(true);
		for (long now = 10_000; now <= 230_000; now += 250) {
			pirate.activity = now >= 20_000 && now < 60_000 || now >= 130_000 && now < 160_000 ? 51
					: now >= 60_000 && now < 100_000 ? 42 : -1;
			poll.invoke(tracker, now);
			if (now == 70_000) assertEquals(BaronClock.Activity.RUMBLING, clock.baron().activities(now).get("Other"));
			if (now == 120_000) assertEquals(BaronClock.Activity.WAITING, clock.baron().activities(now).get("Other"));
		}
		clock.message(END, 230_000);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		report.put("Treasure Haul", "Other", "Frenetic", new int[]{3, 2, 2}, 7);
		tracker.report(report, 232_000);
		var row = tracker.lastPeriod().rows.get(0);
		assertEquals(139_750, row.ms); // Final waiting rolls into hauling; the earlier switch window does not.
		assertEquals(7 * 60_000.0 / 139_750, ActivityTracker.rate(row), 1e-9);
		assertEquals(39_750, clock.baron().visits().stream().filter(v -> v.activity() == BaronClock.Activity.RUMBLING)
				.mapToLong(v -> v.end() - v.start()).sum());
		assertTrue(ActivityTracker.describeTimes(tracker.lastPeriod()).contains("scene activity"));
		String saved = RunLog.toJson(tracker.lastPeriod(), "Jice", "Ice", java.nio.file.Path.of("run.jsonl"), "woodhallow");
		assertTrue(saved.contains("\"baron_activity\""));
		assertTrue(saved.contains("\"activity\":\"waiting\""));
		assertTrue(saved.contains("\"time_source\":\"scene_activity\""));
	}

	@Test void recordedEmeraldActivityNumbersGiveEveryHaulerTheirOwnRate() throws Exception {
		var clock = new StationClock();
		clock.message(OPEN, 1797542055000L);
		try (var input = getClass().getResourceAsStream("/baron-activity-20261217.csv")) {
			assertNotNull(input);
			var lines = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().skip(1).toList();
			for (String line : lines) {
				String[] fields = line.split(",");
				int code = Integer.parseInt(fields[1]);
				long start = Long.parseLong(fields[2]), end = Long.parseLong(fields[3]);
				for (long now = start; now < end; now += 250) clock.baron().observeScene(fields[0], code, now);
				clock.baron().observeScene(fields[0], code, end);
			}
		}
		clock.message(END, 1797542466000L);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		String[] pirates = {"Xioch", "Embargo", "Imalioncub", "Pandayay", "Historian"};
		int[] scores = {29, 23, 20, 18, 18};
		long[] hauling = {403608, 345282, 308333, 309325, 303791};
		for (int i = 0; i < pirates.length; i++)
			report.put("Treasure Haul", pirates[i], "Frenetic", new int[]{0, 0, scores[i]}, scores[i]);
		var tracker = new ActivityTracker(null, clock);
		tracker.report(report, 1797542467000L);
		for (int i = 0; i < pirates.length; i++) {
			var row = tracker.lastPeriod().rows.get(i);
			assertEquals(hauling[i], row.ms, pirates[i]);
			assertEquals(scores[i] * 60000.0 / hauling[i], ActivityTracker.rate(row), 1e-9, pirates[i]);
			assertTrue(row.sceneHaul);
		}
		String saved = RunLog.toJson(tracker.lastPeriod(), "Jice", "Emerald", java.nio.file.Path.of("run.jsonl"), "woodhallow");
		assertTrue(saved.contains("\"activity\":\"hauling\",\"activity_code\":51"));
		assertTrue(saved.contains("\"activity\":\"rumbling\",\"activity_code\":42"));
		assertFalse(saved.contains("\"activity\":\"unknown\""));
		assertTrue(saved.contains("\"time_source\":\"scene_activity\""));
	}

	@Test void sceneGapsAndLateStartsLeaveCumulativeHaulRatesUnknown() {
		for (boolean gap : new boolean[]{false, true}) {
			var clock = new BaronClock(); clock.chat(OPEN, 10_000);
			for (long now = gap ? 10_000 : 20_000; now <= 30_000; now += 250) {
				if (gap && now > 15_000 && now < 21_000) continue;
				clock.observeScene("Other", 51, now);
			}
			clock.chat(END, 30_000);
			assertEquals(0, clock.timing("Other", 30_000).ms());
		}
	}

	@Test void recordedThreeSecondPollingPauseKeepsEveryHaulersRate() throws Exception {
		var clock = new StationClock();
		clock.baron().gameLog("Reporting ready data.HaulObject:682952(Jice):0.", 1797719342579L);
		clock.message(OPEN, 1797719343000L);
		try (var input = getClass().getResourceAsStream("/baron-activity-20261219-222903.csv")) {
			assertNotNull(input);
			for (String line : new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().skip(1).toList()) {
				String[] fields = line.split(",");
				int code = Integer.parseInt(fields[1]);
				long start = Long.parseLong(fields[2]), end = Long.parseLong(fields[3]);
				for (long now = start; now < end; now += 250) clock.baron().observeScene(fields[0], code, now);
				clock.baron().observeScene(fields[0], code, end);
			}
		}
		clock.baron().gameLog("Popped [replaced=class com.threerings.piracy.puzzle.duty.haul.client.x]", 1797719596967L);
		clock.baron().gameLog("Reporting ready data.HaulObject:684195(Jice):0.", 1797719598137L);
		clock.baron().gameLog("Popped [replaced=class com.threerings.piracy.puzzle.duty.haul.client.x]", 1797719697042L);
		clock.baron().gameLog("Reporting ready data.HaulObject:684971(Jice):0.", 1797719790019L);
		clock.baron().gameLog("Popped [replaced=class com.threerings.piracy.puzzle.duty.haul.client.x]", 1797719866502L);
		clock.baron().gameLog("Reporting ready data.HaulObject:685162(Jice):0.", 1797719867522L);
		clock.message(END, 1797720019000L);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		String[] pirates = {"Imwashed", "Razorruby", "Umami", "Jice", "Rudis", "Tinathalard"};
		int[] scores = {43, 43, 41, 36, 34, 30};
		long[] hauling = {582138, 579460, 579894, 580833, 580387, 576371};
		double[] rates = {4.43, 4.45, 4.24, 3.72, 3.51, 3.12};
		for (int i = 0; i < pirates.length; i++)
			report.put("Treasure Haul", pirates[i], "Frenetic", new int[]{0, 0, scores[i]}, scores[i]);
		var tracker = new ActivityTracker(null, clock);
		tracker.report(report, 1797720020000L);
		for (int i = 0; i < pirates.length; i++) {
			var row = tracker.lastPeriod().rows.get(i);
			assertTrue(row.hasRate(), pirates[i]);
			assertEquals(hauling[i], row.ms, pirates[i]);
			assertEquals(rates[i], Math.round(ActivityTracker.rate(row) * 100) / 100.0, pirates[i]);
			assertEquals("Jice".equals(pirates[i]), row.exact, pirates[i]);
		}
		// Preserve the observed gap in the saved evidence, even when estimating across it.
		assertTrue(clock.baron().visits().stream().anyMatch(visit -> visit.end() == 1797719525618L));
		assertTrue(clock.baron().visits().stream().anyMatch(visit -> visit.start() == 1797719528631L));
	}

	@Test void briefPollingPausesRequireMatchingActivitiesAndStopAtFiveSeconds() {
		for (long pause : new long[]{3_000, 5_000, 5_250}) {
			for (boolean changed : new boolean[]{false, true}) {
				var clock = new BaronClock(); clock.chat(OPEN, 10_000);
				for (long now = 10_000; now <= 30_000; now += 250) {
					if (now > 15_000 && now < 15_000 + pause) continue;
					clock.observeScene("Other", changed && now >= 15_000 + pause ? 42 : 51, now);
				}
				clock.chat(END, 30_000);
				assertEquals(!changed && pause <= 5_000 ? 20_000 : 0, clock.timing("Other", 30_000).ms(),
						"pause=" + pause + ", changed=" + changed);
			}
		}
	}

	@Test void recordedForagingIntervalsDoNotSuppressTheLatestHaulersRates() throws Exception {
		var clock = new StationClock();
		clock.message(OPEN, 1797566030000L);
		try (var input = getClass().getResourceAsStream("/baron-activity-20261218.csv")) {
			assertNotNull(input);
			for (String line : new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().skip(1).toList()) {
				String[] fields = line.split(",");
				int code = Integer.parseInt(fields[1]);
				long start = Long.parseLong(fields[2]), end = Long.parseLong(fields[3]);
				for (long now = start; now < end; now += 250) clock.baron().observeScene(fields[0], code, now);
				clock.baron().observeScene(fields[0], code, end);
			}
		}
		clock.message(END, 1797566327000L);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		String[] pirates = {"Jice", "Xioch", "Shoyoo", "Tzz", "Imwashed", "Gummybears", "Lacroi", "Monsterhunts", "Mikethyson"};
		int[] scores = {23, 22, 20, 19, 19, 18, 16, 12, 11};
		long[] hauling = {295581, 290624, 293385, 288364, 295581, 223150, 288867, 192323, 196854};
		for (int i = 0; i < pirates.length; i++)
			report.put("Treasure Haul", pirates[i], "Frenetic", new int[]{0, 0, scores[i]}, scores[i]);
		var tracker = new ActivityTracker(null, clock);
		tracker.report(report, 1797566328000L);
		for (int i = 0; i < pirates.length; i++) {
			var row = tracker.lastPeriod().rows.get(i);
			assertEquals(hauling[i], row.ms, pirates[i]);
			assertEquals(scores[i] * 60000.0 / hauling[i], ActivityTracker.rate(row), 1e-9, pirates[i]);
		}
		assertTrue(clock.baron().visits().stream().anyMatch(v -> v.activity() == BaronClock.Activity.FORAGING));
	}

	@Test void recordedUnscoredForageBeforeHaulingKeepsMasterkajiAndPizalesRates() throws Exception {
		var clock = new StationClock();
		clock.message(OPEN, 1797579139000L);
		try (var input = getClass().getResourceAsStream("/baron-activity-20261218-073219.csv")) {
			assertNotNull(input);
			for (String line : new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().skip(1).toList()) {
				String[] fields = line.split(",");
				int code = Integer.parseInt(fields[1]);
				long start = Long.parseLong(fields[2]), end = Long.parseLong(fields[3]);
				for (long now = start; now < end; now += 250) clock.baron().observeScene(fields[0], code, now);
				clock.baron().observeScene(fields[0], code, end);
			}
		}
		clock.message(END, 1797579348000L);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		String[] pirates = {"Jice", "Xioch", "Chifrogon", "Bnavfreak", "Masterkaji", "Pizales", "Copperkettle", "Discflicker-East"};
		int[] scores = {17, 16, 12, 6, 5, 4, 3, 2};
		long[] hauling = {207969, 207969, 202702, 203456, 162334, 188415, 108676, 115830};
		for (int i = 0; i < pirates.length; i++)
			report.put("Treasure Haul", pirates[i], "Steady", new int[]{0, 0, scores[i]}, scores[i]);
		var tracker = new ActivityTracker(null, clock);
		tracker.report(report, 1797579350000L);
		for (int i = 0; i < pirates.length; i++) {
			var row = tracker.lastPeriod().rows.get(i);
			assertEquals(hauling[i], row.ms, pirates[i]);
			assertEquals(scores[i] * 60000.0 / hauling[i], ActivityTracker.rate(row), 1e-9, pirates[i]);
		}
		var rates = ActivityTracker.rates(tracker.lastPeriod()).get("Treasure Haul");
		assertEquals(1.85, Math.round(rates.get("Masterkaji") * 100) / 100.0);
		assertEquals(1.27, Math.round(rates.get("Pizales") * 100) / 100.0);
	}

	@Test void leavingTheSceneHidesThePirateButReturningToHaulingKeepsTheTimerRolling() {
		var clock = new BaronClock(); clock.chat(OPEN, 10_000);
		for (long now = 10_000; now <= 40_000; now += 250) {
			if (now < 20_000 || now >= 30_000) clock.observeScene("Other", 51, now);
			clock.scenePoll(now < 20_000 || now >= 30_000 ? java.util.Set.of("Other") : java.util.Set.of(), now);
			if (now == 25_000) assertTrue(clock.activities(now).isEmpty());
		}
		clock.chat(END, 40_000);
		assertEquals(30_000, clock.timing("Other", 40_000).ms());
		assertTrue(clock.visits().stream().anyMatch(visit -> visit.code() == null));
	}

	@Test void preservesDifferentUnknownNumbersAndTheirIntervalsForLaterMapping() {
		var clock = new StationClock(); clock.message(OPEN, 10_000);
		for (long now = 10_000; now <= 20_000; now += 250) {
			clock.baron().observeScene("Other", now < 12_000 ? 137 : now < 14_000 ? 138 : 51, now);
			if (now == 11_000) {
				assertEquals(BaronClock.Activity.UNKNOWN, clock.baron().activities(now).get("Other"));
				assertEquals(137, clock.baron().activityCodes(now).get("Other"));
			}
		}
		var visits = clock.baron().visits();
		assertEquals(3, visits.size());
		assertEquals(137, visits.get(0).code());
		assertEquals(138, visits.get(1).code());
		assertEquals(1_750, visits.get(0).end() - visits.get(0).start());
		assertEquals(1_750, visits.get(1).end() - visits.get(1).start());
		clock.message(END, 20_000);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		report.put("Treasure Haul", "Other", "Swift", new int[]{1, 2, 3}, 6);
		var tracker = new ActivityTracker(null, clock); tracker.report(report, 21_000);
		assertEquals(6_000, tracker.lastPeriod().rows.get(0).ms, "only observed hauling counts towards TH minutes");
		assertEquals(60.0, ActivityTracker.rate(tracker.lastPeriod().rows.get(0)), 1e-9);
		String saved = RunLog.toJson(tracker.lastPeriod(), "Jice", "Ice", java.nio.file.Path.of("run.jsonl"), "woodhallow");
		assertTrue(saved.contains("\"activity\":\"unknown\",\"activity_code\":137"));
		assertTrue(saved.contains("\"activity\":\"unknown\",\"activity_code\":138"));
	}

	@Test void recordedInvaderdimPauseUsesObservedHaulingAndPreservesUnknownActivity() throws Exception {
		var clock = new StationClock(); clock.message(OPEN, 1797734528000L);
		try (var input = getClass().getResourceAsStream("/baron-activity-20261220-invaderdim.csv")) {
			assertNotNull(input);
			for (String line : new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().skip(1).toList()) {
				String[] fields = line.split(",");
				int code = Integer.parseInt(fields[1]);
				long start = Long.parseLong(fields[2]), end = Long.parseLong(fields[3]);
				for (long now = start; now < end; now += 250) clock.baron().observeScene(fields[0], code, now);
				clock.baron().observeScene(fields[0], code, end);
			}
		}
		clock.message(END, 1797734974000L);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		report.put("Treasure Haul", "Invaderdim", "Lethargic", new int[]{0, 5, 2}, 7);
		var tracker = new ActivityTracker(null, clock); tracker.report(report, 1797734975436L);
		var row = tracker.lastPeriod().rows.get(0);
		assertEquals(418_501, row.ms); // Three brief waits return to hauling; the unknown interval stays excluded.
		assertEquals(1.0, Math.round(ActivityTracker.rate(row) * 100) / 100.0);
		assertFalse(row.exact);
		String saved = RunLog.toJson(tracker.lastPeriod(), "Jice", "Emerald", java.nio.file.Path.of("run.jsonl"), "woodhallow");
		assertTrue(saved.contains("\"activity\":\"unknown\",\"activity_code\":3,\"started\":1797734924337,\"ended\":1797734926842"));
		assertTrue(saved.contains("\"seconds\":418.501"));
		assertTrue(saved.contains("\"score_per_minute\":1.0"));
	}

	@Test void switchWindowsAreExcludedUnlessTheSameStationReturnsOrNoOtherStationFollows() {
		int[][] cases = {
			{42, 42, 9_750}, {56, 56, 9_750}, // Direct switches: exclude the last 250 ms.
			{-1, 42, 9_750}, {-1, 56, 9_750}, // Waiting before a different station: exclude the whole window.
			{-1, 51, 30_000}, {-1, -1, 30_000}, // Return to hauling, or wait until the end.
			{51, 51, 30_000}, {3, 51, 19_750} // Continuous hauling; unmapped activities still do not count.
		};
		for (int[] test : cases) {
			var clock = new BaronClock(); clock.chat(OPEN, 10_000);
			for (long now = 10_000; now <= 40_000; now += 250)
				clock.observeScene("Other", now < 20_000 ? 51 : now < 30_000 ? test[0] : test[1], now);
			clock.chat(END, 40_000);
			assertEquals(test[2], clock.timing("Other", 40_000).ms(), java.util.Arrays.toString(test));
			if (test[0] != 51) assertEquals(19_750, clock.visits().get(0).end());
		}
	}

	@Test void unknownActivityWithoutObservedHaulingLeavesTheRateUnknown() {
		var clock = new BaronClock(); clock.chat(OPEN, 10_000);
		for (long now = 10_000; now <= 20_000; now += 250) clock.observeScene("Other", 3, now);
		clock.chat(END, 20_000);
		assertEquals(0, clock.timing("Other", 20_000).ms());
	}

	@Test void aStationObservedAtOrAfterTheEndDoesNotRemoveTrailingWaiting() {
		for (long switchAt : new long[]{40_000, 40_250}) {
			var clock = new BaronClock(); clock.chat(OPEN, 10_000);
			for (long now = 10_000; now <= switchAt; now += 250)
				clock.observeScene("Other", now < 20_000 ? 51 : now < switchAt ? -1 : 42, now);
			clock.chat(END, 40_000);
			assertEquals(30_000, clock.timing("Other", switchAt).ms());
		}
	}

	@Test void zeroAndOtherUnmappedCodesAreNotCalledWaiting() {
		var clock = new BaronClock(); clock.chat(OPEN, 10_000);
		for (int code : new int[]{0, 3, -2, 31, 55, 1001}) {
			clock.observeScene("Other", code, 11_000);
			assertEquals(BaronClock.Activity.UNKNOWN, clock.activities(11_000).get("Other"));
			assertEquals(code, clock.activityCodes(11_000).get("Other"));
		}
		clock.observeScene("Other", -1, 11_000);
		assertEquals(BaronClock.Activity.WAITING, clock.activities(11_000).get("Other"));
	}

	@Test void scansDenHaulBesideForageAndCountsOnePointPerChest() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var frame = new JFrame();
			try {
				var content = new JPanel();
				content.add(station("Foraging"));
				content.add(station("Treasure Haul"));
				frame.setContentPane(content);
				var report = new DRGizmo(frame, new JTextArea(), false).activity(RecordChecker.DEN).scanDutyReport();
				assertEquals(RecordChecker.DEN, report.getActivity());
				assertEquals(14, report.get("Foraging", "Pirate").getTokenScore());
				assertEquals(6, report.get("Treasure Haul", "Pirate").getTokenScore());
			} finally { frame.dispose(); }
		});
	}
	private enum Counter { WEREWOLF_CHESTS }

	@Test void largeTimerStartsForTheFirstBaronChampionWhileYouHaul() throws Exception {
		var prefs = new MemoryPreferences(null, "");
		SwingUtilities.invokeAndWait(() -> {
			prefs.put("timerplace", WoodhallowTools.TIMERS_BOTH);
			var clock = new StationClock();
			clock.message(StationClock.ARRIVAL, 1_000);
			clock.message("6 o' 7 still standin'! Plunder the lair!", 10_000);
			var tools = new WoodhallowTools(null, new JTabbedPane(), prefs, clock, new ActivityTracker(null, clock),
					new JPanel(), new JPanel(), new JPanel());
			tools.forageBar();
			var local = GuiTestFixture.field(tools, "rumbleClock", RumbleClock.class);
			var bar = GuiTestFixture.field(tools, "forageBar", JPanel.class);
			var main = GuiTestFixture.field(tools, "labelForage", JLabel.class);
			var detail = GuiTestFixture.field(tools, "labelForageDetail", JLabel.class);
			try {
				var tick = WoodhallowTools.class.getDeclaredMethod("updateRumble", long.class);
				tick.setAccessible(true);
				// Dec 18 Emerald: the first champion has no named announcement or local BoxingObject.
				clock.message(OPEN, 290_000);
				local.feed("Reporting ready data.HaulObject:147993(Jice):0.", 290_472);
				assertEquals(-1, local.elapsed(300_000));
				tick.invoke(tools, 292_000L);
				assertTrue(bar.isVisible());
				assertEquals("Starting", main.getText());
				tick.invoke(tools, 300_000L);
				assertTrue(bar.isVisible(), "the large timer must run while another pirate fights");
				assertEquals("0:06", main.getText());
				assertTrue(detail.getText().isBlank());
				assertEquals("0:06", GuiTestFixture.field(tools, "scanTimer", JLabel.class).getText());
				clock.message(TIRED, 384_000);
				tick.invoke(tools, 389_000L);
				assertEquals("Next 0:19", main.getText());
				assertTrue(detail.getText().isBlank());
				clock.message("Grizzled Baron says, \"Shoyoo! Step up an' face me!\"", 408_000);
				tick.invoke(tools, 418_000L);
				assertEquals("0:10", main.getText());
				assertEquals("Shoyoo", detail.getText());
				clock.message("The Grizzled Baron has beaten Shoyoo!", 480_000);
				tick.invoke(tools, 483_000L);
				assertEquals("1:12", main.getText());
				assertTrue(detail.getText().isBlank());
				var position = GuiTestFixture.field(tools, "comboTimerPlace", JComboBox.class);
				position.setSelectedItem(WoodhallowTools.TIMERS_BOTTOM);
				tick.invoke(tools, 484_000L);
				assertFalse(bar.isVisible());
				position.setSelectedItem(WoodhallowTools.TIMERS_TOP);
				tick.invoke(tools, 485_000L);
				assertTrue(bar.isVisible());
				clock.message(END, 486_000);
				tick.invoke(tools, 487_000L);
				assertFalse(bar.isVisible());
			} catch (ReflectiveOperationException e) { throw new AssertionError(e); }
		});
	}

	@Test void showsChampionBesideTheTimerAndHidesTheHaulingList() throws Exception {
		var prefs = new MemoryPreferences(null, "");
		try {
			SwingUtilities.invokeAndWait(() -> {
				prefs.put("timerplace", WoodhallowTools.TIMERS_BOTH);
				var clock = new StationClock();
				clock.message(StationClock.ARRIVAL, 1_000);
				clock.message(OPEN, 10_000);
				clock.baron().gameLog("Reporting ready data.BoxingObject:1(Grizzled Baron, Jice):0.", 14_000);
				var tools = new WoodhallowTools(null, new JTabbedPane(), prefs, clock, new ActivityTracker(null, clock),
						new JPanel(), new JPanel(), new JPanel());
				tools.forageBar();
				var row = new JPanel(); row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
				row.add(new JButton("Scan"));
				tools.addToScanRow(row);
				try {
					var tick = WoodhallowTools.class.getDeclaredMethod("updateRumble", long.class); tick.setAccessible(true);
					var label = WoodhallowTools.class.getDeclaredField("baronStatus"); label.setAccessible(true);
					var bottom = WoodhallowTools.class.getDeclaredField("scanTimer"); bottom.setAccessible(true);
					clock.baron().observeScene("Jice", 42, 20_000);
					clock.baron().observeScene("Other", 51, 20_000);
					clock.baron().observeScene("Idle", -1, 20_000);
					clock.baron().observeScene("Mystery", 123, 20_000);
					tick.invoke(tools, 20_000L);
					assertFalse(((JLabel)label.get(tools)).isVisible(), "no duplicate champion status beside the timer");
					assertEquals("0:06", ((JLabel)bottom.get(tools)).getText());
					assertEquals("Jice", GuiTestFixture.field(tools, "labelForageDetail", JLabel.class).getText());
					assertTrue(GuiTestFixture.field(tools, "scanShorthand", JLabel.class).getText().isBlank());
					assertEquals("TH 1", GuiTestFixture.field(tools, "scanRound", JLabel.class).getText(), "the Baron bout beside Scan");
					for (int width : new int[]{100, 140, 180, 250}) {
						row.setSize(width, 30); row.doLayout();
						JLabel timer = (JLabel) bottom.get(tools);
						assertTrue(timer.getX() >= row.getComponent(0).getWidth(), "timer after Scan at " + width);
						assertTrue(timer.getWidth() >= timer.getPreferredSize().width, "timer clipped at " + width);
					}
					JPanel bar = GuiTestFixture.field(tools, "forageBar", JPanel.class);
					bar.setSize(100, 30); bar.doLayout();
					JLabel topTimer = GuiTestFixture.field(tools, "labelForage", JLabel.class);
					assertEquals(6, topTimer.getX());
					assertTrue(topTimer.getWidth() >= topTimer.getPreferredSize().width);
					var states = WoodhallowTools.class.getDeclaredField("baronActivities"); states.setAccessible(true);
					assertFalse(((JTextArea) states.get(tools)).isVisible(), "hide the list of haulers and waiting pirates");
					String stateText = ((JTextArea) states.get(tools)).getText();
					assertTrue(stateText.contains("TH: Other"));
					assertFalse(stateText.contains("Jice"));
					assertTrue(stateText.contains("Waiting: Idle"));
					assertTrue(stateText.contains("Activity 123: Mystery"));
					clock.message(TIRED, 105_000);
					tick.invoke(tools, 110_000L);
					assertFalse(((JLabel)label.get(tools)).isVisible());
					assertEquals("Next 0:19", ((JLabel)bottom.get(tools)).getText());
					clock.message("Grizzled Baron says, \"Other! Step up an' face me!\"", 129_000);
					var local = WoodhallowTools.class.getDeclaredField("rumbleClock"); local.setAccessible(true);
					RumbleClock localClock = (RumbleClock) local.get(tools);
					localClock.feed("Reporting ready data.HaulObject:3(Jice):0.", 130_000);
					assertEquals(-1, localClock.elapsed(170_000));
					tick.invoke(tools, 170_000L);
					assertFalse(((JLabel)label.get(tools)).isVisible());
					assertEquals("0:41", ((JLabel)bottom.get(tools)).getText());
					assertEquals("Other", GuiTestFixture.field(tools, "labelForageDetail", JLabel.class).getText());
					clock.message(END, 200_000);
					tick.invoke(tools, 201_000L);
					assertFalse(((JLabel)label.get(tools)).isVisible());
				} catch (ReflectiveOperationException e) { throw new AssertionError(e); }
			});
		} finally { prefs.clear(); }
	}
	private static final class MemoryPreferences extends java.util.prefs.AbstractPreferences {
		private final java.util.Map<String, String> values = new java.util.HashMap<>();
		MemoryPreferences(java.util.prefs.AbstractPreferences parent, String name) { super(parent, name); }
		protected void putSpi(String key, String value) { values.put(key, value); }
		protected String getSpi(String key) { return values.get(key); }
		protected void removeSpi(String key) { values.remove(key); }
		protected void removeNodeSpi() { values.clear(); }
		protected String[] keysSpi() { return values.keySet().toArray(String[]::new); }
		protected String[] childrenNamesSpi() { return new String[0]; }
		protected java.util.prefs.AbstractPreferences childSpi(String name) { return new MemoryPreferences(this, name); }
		protected void syncSpi() { }
		protected void flushSpi() { }
	}
	private static final class Tokens extends JPanel {
		private final Counter type = Counter.WEREWOLF_CHESTS;
		private final java.util.List<int[]> rows = java.util.List.of(new int[]{1, 2, 3});
	}
	private static JPanel station(String name) {
		var title = new JPanel(); title.add(new JLabel(name));
		var header = new JPanel(); header.add(new JLabel()); header.add(title);
		var pirate = new JPanel(); pirate.add(new JLabel("Pirate")); pirate.add(new JLabel("Swift")); pirate.add(new Tokens());
		var row = new JPanel(); row.add(new JLabel()); row.add(pirate);
		var station = new JPanel(); station.add(header); station.add(row);
		return station;
	}
}

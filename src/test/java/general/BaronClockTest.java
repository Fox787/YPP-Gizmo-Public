package main.java.general;

import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BaronClockTest {
	static final String OPEN = "The treasure drums be open! Haul all ye can from the green an' gold drums while yer champions hold off the Baron!";
	static final String TIRED = "Grizzled Baron says, \"Bah! I tire o' this one. Who's next?\"";
	static final String END = "The Grizzled Baron sends ye on yer way. Every chest be yers!";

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
		assertEquals(70_000, row.ms);
		assertEquals(6.0, ActivityTracker.rate(row), 1e-9);
		assertEquals(40_000, clock.baron().visits().stream().filter(v -> v.activity() == BaronClock.Activity.RUMBLING)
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
		long[] hauling = {403608, 345282, 308333, 309325, 303291};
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
				if (gap && now > 15_000 && now < 20_000) continue;
				clock.observeScene("Other", 51, now);
			}
			clock.chat(END, 30_000);
			assertEquals(0, clock.timing("Other", 30_000).ms());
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
		long[] hauling = {295581, 290624, 293385, 288364, 295581, 223150, 288867, 192323, 196603};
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
		long[] hauling = {207969, 207969, 202702, 203204, 162334, 187914, 108676, 115579};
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
		assertEquals(1.28, Math.round(rates.get("Pizales") * 100) / 100.0);
	}

	@Test void leavingTheSceneStopsHaulingAndRemovesThePirateFromTheLiveList() {
		var clock = new BaronClock(); clock.chat(OPEN, 10_000);
		for (long now = 10_000; now <= 40_000; now += 250) {
			if (now < 20_000 || now >= 30_000) clock.observeScene("Other", 51, now);
			clock.scenePoll(now < 20_000 || now >= 30_000 ? java.util.Set.of("Other") : java.util.Set.of(), now);
			if (now == 25_000) assertTrue(clock.activities(now).isEmpty());
		}
		clock.chat(END, 40_000);
		assertEquals(20_000, clock.timing("Other", 40_000).ms());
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
		assertEquals(2_000, visits.get(0).end() - visits.get(0).start());
		assertEquals(2_000, visits.get(1).end() - visits.get(1).start());
		clock.message(END, 20_000);
		var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
		report.put("Treasure Haul", "Other", "Swift", new int[]{1, 2, 3}, 6);
		var tracker = new ActivityTracker(null, clock); tracker.report(report, 21_000);
		assertEquals(0, tracker.lastPeriod().rows.get(0).ms, "unknown intervals must not create a partial TH denominator");
		String saved = RunLog.toJson(tracker.lastPeriod(), "Jice", "Ice", java.nio.file.Path.of("run.jsonl"), "woodhallow");
		assertTrue(saved.contains("\"activity\":\"unknown\",\"activity_code\":137"));
		assertTrue(saved.contains("\"activity\":\"unknown\",\"activity_code\":138"));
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
				assertEquals("~0:06", main.getText());
				assertTrue(detail.getText().isBlank());
				assertEquals("~0:06", GuiTestFixture.field(tools, "scanTimer", JLabel.class).getText());
				clock.message(TIRED, 384_000);
				tick.invoke(tools, 389_000L);
				assertEquals("Next ~0:19", main.getText());
				assertTrue(detail.getText().isBlank());
				clock.message("Grizzled Baron says, \"Shoyoo! Step up an' face me!\"", 408_000);
				tick.invoke(tools, 418_000L);
				assertEquals("0:10", main.getText());
				assertTrue(detail.getText().isBlank());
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

	@Test void showsOnlyTheBoutTimerAndCountdownAtTheLeftInBothPositions() throws Exception {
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
					String stateText = ((JTextArea) states.get(tools)).getText();
					assertTrue(stateText.contains("TH: Other"));
					assertFalse(stateText.contains("Jice"));
					assertTrue(stateText.contains("Waiting: Idle"));
					assertTrue(stateText.contains("Activity 123: Mystery"));
					clock.message(TIRED, 105_000);
					tick.invoke(tools, 110_000L);
					assertFalse(((JLabel)label.get(tools)).isVisible());
					assertEquals("Next ~0:19", ((JLabel)bottom.get(tools)).getText());
					clock.message("Grizzled Baron says, \"Other! Step up an' face me!\"", 129_000);
					var local = WoodhallowTools.class.getDeclaredField("rumbleClock"); local.setAccessible(true);
					RumbleClock localClock = (RumbleClock) local.get(tools);
					localClock.feed("Reporting ready data.HaulObject:3(Jice):0.", 130_000);
					assertEquals(-1, localClock.elapsed(170_000));
					tick.invoke(tools, 170_000L);
					assertFalse(((JLabel)label.get(tools)).isVisible());
					assertEquals("0:41", ((JLabel)bottom.get(tools)).getText());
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

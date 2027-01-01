package main.java.general;

import com.threerings.yohoho.island.data.WerewolfIsleSceneObject;
import java.nio.file.Path;
import java.util.ArrayList;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientStationTimingTest {
	private static final long START = 300_000, END = 601_237;
	private final StationClock clock = new StationClock();
	private final Object scene = new Object();

	private void start() {
		clock.clientState(scene, 1, false, true, false, 0, START - 250);
		clock.clientState(scene, 1, true, false, false, END, START);
	}
	private static DRGroupData report() {
		DRGroupData dr = new DRGroupData();
		dr.setActivity(RecordChecker.DEN);
		dr.put("Navigating", "Other", "Frenetic", new int[]{0, 0, 1}, 3);
		dr.put("Foraging", "Other", "Swift", new int[]{30, 0, 0}, 30);
		dr.put("Foraging", "Solo", "Swift", new int[]{40, 0, 0}, 40);
		return dr;
	}

	@Test void clientCreatesAndEndsARoundWithoutAnyChat() {
		start();
		assertEquals(START, clock.current().start);
		assertEquals(END, clock.expectedEnd(clock.current()));
		assertTrue(clock.current().startObserved);
		assertEquals("client", clock.current().timingSource);
		assertNull(clock.lastEnded(END - 1));
		assertEquals(END, clock.lastEnded(END).end);
		assertTrue(clock.inDen());
	}

	@Test void delayedChatEnrichesTheExistingRoundWithoutChangingItsBoundariesOrCountingTwice() {
		start();
		int fray = clock.frayNumber();
		clock.message("8 o' 12 still standin'! To yer stations!", START - 1_000);
		clock.message("The wolf-kin gather! 30 seconds!", END - 28_000);
		clock.clientState(scene, 1, true, false, false, END, END - 750);
		clock.message("Beware! More wolf-kin approach!", END - 500);
		assertEquals(START, clock.current().start);
		assertEquals(END, clock.current().end);
		assertEquals(8, clock.current().survivors);
		assertEquals(12, clock.current().crew);
		assertEquals(START - 1_000, clock.current().chatStart);
		assertEquals(fray, clock.frayNumber());
	}

	@Test void aChatPeriodAlreadyPublishedGetsTheObservedClientStartAndDeadline() {
		clock.message("8 o' 8 still standin'! To yer stations!", START - 1_000);
		start();
		assertEquals(START, clock.current().start);
		assertEquals(START - 1_000, clock.current().chatStart);
		assertEquals(END, clock.current().end);
		assertEquals("client", clock.current().timingSource);
	}

	@Test void existingChatStartIsKeptWhenClientFirstAppearsMidRound() {
		clock.message("8 o' 8 still standin'! To yer stations!", START);
		clock.clientState(scene, 1, true, false, false, END, START + 30_000);
		assertEquals(START, clock.current().start);
		assertTrue(clock.current().startObserved);
		assertEquals(END, clock.current().end);
	}

	@Test void revisedDeadlineWinsAndAStateCloseCanEndEarlyWithoutReopening() {
		start();
		clock.clientState(scene, 1, true, false, false, END + 2_000, START + 250);
		assertEquals(END + 2_000, clock.current().end);
		clock.clientState(scene, 1, false, true, false, END + 2_000, START + 1_000);
		assertEquals(START + 1_000, clock.lastEnded(START + 1_000).end);
		clock.clientState(scene, 1, true, false, false, END + 2_000, START + 1_250);
		assertEquals(START, clock.current().start);
		assertEquals(START + 1_000, clock.current().end);
	}

	@Test void changingRoundClosesOldStationsAndCreatesANewIdentity() {
		start();
		clock.clientState(scene, 2, true, false, false, END + 300_000, END + 1_000);
		assertEquals(END + 1_000, clock.current().start);
		assertEquals(END, clock.lastEnded(END + 1_000).end);
		assertEquals(2, clock.current().clientRound);
	}

	@Test void exploringAndLairPhasesAreNotConfusedWithCombat() {
		clock.clientState(scene, 0, false, false, true, 0, START - 250);
		clock.clientState(scene, 0, true, false, true, START + 120_000, START);
		assertFalse(clock.current().lair);
		clock.clientState(scene, 6, false, true, false, 0, END);
		clock.clientState(scene, 6, true, false, false, END + 300_000, END + 250);
		assertTrue(clock.current().lair);
	}

	@Test void zeroExpiredAndImplausibleDeadlinesDoNotCreateRounds() {
		clock.clientState(scene, 1, true, false, false, 0, START);
		clock.clientState(scene, 1, true, false, false, START - 1, START + 250);
		clock.clientState(scene, 1, true, false, false, START + 3_600_000, START + 500);
		assertNull(clock.current());
	}

	@Test void initialChatDiscoveryAndHistoricalArrivalDoNotEraseLiveClientTiming() {
		start();
		clock.poll(java.util.List.of(), "Observer");
		clock.message(StationClock.ARRIVAL, START - 10_000);
		assertEquals(START, clock.current().start);
		assertEquals(END, clock.current().end);
		assertEquals("client", clock.current().timingSource);
	}

	@Test void resumingClientReadsRestoresPriorityAfterAChatFallbackClose() {
		start();
		clock.message("Beware! More wolf-kin approach!", START + 30_000);
		assertEquals("chat", clock.current().timingSource);
		clock.clientState(scene, 1, true, false, false, END, START + 30_250);
		assertEquals(END, clock.current().end);
		assertEquals("client", clock.current().timingSource);
	}

	@Test void stateObservedBeforeDeadlineKeepsTheOpeningTime() {
		clock.clientState(scene, 1, false, true, false, 0, START - 250);
		clock.clientState(scene, 1, true, false, false, 0, START);
		clock.clientState(scene, 1, true, false, false, END, START + 250);
		assertEquals(START, clock.current().start);
		assertTrue(clock.current().startObserved);
	}

	@Test void joiningMidRoundDoesNotInventWholeRoundRates() {
		clock.clientState(scene, 1, true, false, false, END, START);
		assertFalse(clock.current().startObserved);
		ActivityTracker tracker = new ActivityTracker(null, clock);
		tracker.trackSceneFrom(START);
		tracker.report(report(), END);
		for (ActivityTracker.Row row : tracker.lastPeriod().rows) {
			assertFalse(row.hasRate());
			assertEquals("Client tracking started during the round", row.timingIssue);
		}
	}

	@Test void aPollingPauseAcrossTheOpeningDoesNotClaimTheStartWasObserved() {
		clock.clientState(scene, 1, false, true, false, 0, START - 10_000);
		clock.clientState(scene, 1, true, false, false, END, START);
		assertFalse(clock.current().startObserved);
	}

	@Test void gameLogConfirmsClientEndWithoutReplacingItWithReportDisplayTime() {
		start();
		clock.confirmGameLogEnd(END + 800);
		assertEquals(END, clock.current().end);
		assertEquals(END + 800, clock.current().gameLogConfirmedAt);
		assertEquals("client", clock.current().timingSource);
	}

	@Test void gameLogRefinesChatFallbackButMidRoundBoardEndsAreIgnored() {
		clock.message("8 o' 8 still standin'! To yer stations!", START);
		clock.message("The wolf-kin gather! 30 seconds!", START + 90_000);
		clock.confirmGameLogEnd(START + 30_000);
		assertEquals(0, clock.current().gameLogConfirmedAt);
		clock.confirmGameLogEnd(START + 121_456);
		assertEquals(START + 121_456, clock.current().end);
		assertEquals("game_log", clock.current().timingSource);
	}

	@Test void chatStillClosesTheRoundWhenClientReadsHaveStopped() {
		start();
		clock.message("The crew falls back to the ship.", START + 30_000);
		assertEquals(START + 30_000, clock.current().end);
		assertEquals("chat", clock.current().timingSource);
	}

	@Test void clientDeadlineIsNotSnappedToTheFiveMinuteChatEstimateAndIsSavedWithProvenance() {
		start();
		clock.confirmGameLogEnd(END + 500);
		ActivityTracker tracker = new ActivityTracker(null, clock);
		tracker.trackSceneFrom(START - 1_000);
		tracker.recordSceneRead(true, "", START);
		tracker.observeSceneActivity("Other", 10, START);
		tracker.observeSceneActivity("Other", 10, START + 99_750);
		tracker.observeSceneActivity("Other", 56, START + 100_000);
		tracker.report(report(), END + 500);
		ActivityTracker.Period p = tracker.lastPeriod();
		assertEquals(END, p.end);
		assertEquals(201_237, p.rows.get(1).ms);
		assertEquals(301_237, p.rows.get(2).ms);
		String json = RunLog.toJson(p, "Observer", "Emerald", Path.of("run.jsonl"), "woodhallow");
		assertTrue(json.contains("\"timing_source\":\"client\""));
		assertTrue(json.contains("\"period_timed\":true"));
		assertTrue(json.contains("\"period_from_chat_log\":false"));
		assertTrue(json.contains("\"client_deadline\":" + END));
		assertTrue(json.contains("\"game_log_confirmed_at\":" + (END + 500)));
	}

	public static class ServerClock {
		long offset = 8_765;
		public long b(long serverTime) { return serverTime + offset; }
	}
	public static class Context {
		final ServerClock clock = new ServerClock();
		public ServerClock gk() { return clock; }
	}
	public static class View extends JPanel {
		final Context context = new Context();
		final WerewolfIsleSceneObject held = new WerewolfIsleSceneObject();
		@Override public boolean isDisplayable() { return true; }
	}

	@Test void readerUsesTheLiveServerClockConversionAndFallsBackWhenMissing() {
		View view = new View();
		WerewolfIsleSceneObject s = view.held;
		s.round = 1;
		s.fraying = true;
		ClientStationTiming reader = new ClientStationTiming();
		assertFalse(reader.poll(s, clock, START - 250));
		reader.discoverClock(view);
		assertTrue(reader.poll(s, clock, START - 250));
		s.fraying = false;
		s.forageEnabled = true;
		s.roundEndsAt = END - view.context.clock.offset;
		assertTrue(reader.poll(s, clock, START));
		assertEquals(END, clock.current().end);
		view.context.clock.offset += 100;
		reader.poll(s, clock, START + 250);
		assertEquals(END + 100, clock.current().end);
		assertFalse(reader.poll(new Object(), clock, START + 500));
	}

	@Test void realPollRecordsOpeningBeforeDelayedChatAndKeepsOtherPiratesSplits() throws Exception {
		View view = new View();
		WerewolfIsleSceneObject s = view.held;
		s.round = 1;
		s.fraying = true;
		WerewolfIsleSceneObject.Occupant pirate = new WerewolfIsleSceneObject.Occupant();
		pirate.username = "Other";
		pirate.activity = 42;
		s.occupantInfo.add(pirate);
		ActivityTracker tracker = new ActivityTracker(null, clock);
		tracker.trackSceneFrom(START - 1_000);
		var find = ActivityTracker.class.getDeclaredMethod("findScene", java.awt.Component.class, int.class);
		find.setAccessible(true);
		assertSame(s, find.invoke(tracker, view, 0));
		var cached = ActivityTracker.class.getDeclaredField("scene");
		cached.setAccessible(true);
		cached.set(tracker, s);
		tracker.poll(START - 250);
		var warnings = new ArrayList<String>();
		tracker.setOnTimingWarning(warnings::add);
		s.fraying = false;
		s.forageEnabled = true;
		s.roundEndsAt = END - view.context.clock.offset;
		for (long now = START; now < END; now += 250) {
			pirate.activity = now < START + 100_000 ? 10 : 56;
			tracker.poll(now);
			if (now == START + 2_250) clock.message("8 o' 8 still standin'! To yer stations!", START - 500);
		}
		tracker.poll(END);
		tracker.report(report(), END + 500);
		assertTrue(warnings.isEmpty(), warnings.toString());
		assertEquals(START, tracker.lastPeriod().sceneReads.get(0).at());
		assertTrue(tracker.lastPeriod().rows.get(0).hasRate());
		assertTrue(tracker.lastPeriod().rows.get(1).hasRate());
		assertEquals(END, tracker.lastPeriod().end);
	}

	@Test void gameLogListenerIgnoresBoardRestartsAndOnlyConfirmsWoodhallow() {
		start();
		RumbleClock log = new RumbleClock();
		log.setFinalReportListener(clock::confirmGameLogEnd);
		log.feed("Adding chat display for entering scene [scene=data.WerewolfIsleSceneObject:1]", START);
		log.feed("Displaying game over duty report.", END - 2_000);
		log.feed("Game did start", END - 1_999);
		log.settleReport(END);
		assertEquals(0, clock.current().gameLogConfirmedAt);
		log.feed("Displaying game over duty report.", END + 500);
		log.settleReport(END + 1_500);
		assertEquals(END + 500, clock.current().gameLogConfirmedAt);
		log.feed("Adding chat display for entering scene [scene=data.GauntletSceneObject:2]", END + 2_000);
		log.feed("Displaying game over duty report.", END + 2_000);
		log.settleReport(END + 3_000);
		assertEquals(END + 500, clock.current().gameLogConfirmedAt);
	}

	@Test void upgradingChatOpeningDoesNotLeaveASpuriousMissingSceneWarning() throws Exception {
		View view = new View();
		WerewolfIsleSceneObject s = view.held;
		s.round = 1;
		s.fraying = true;
		var pirate = new WerewolfIsleSceneObject.Occupant();
		pirate.username = "Solo";
		pirate.activity = 42;
		s.occupantInfo.add(pirate);
		ActivityTracker tracker = new ActivityTracker(null, clock);
		tracker.trackSceneFrom(START - 10_000);
		var find = ActivityTracker.class.getDeclaredMethod("findScene", java.awt.Component.class, int.class);
		find.setAccessible(true);
		find.invoke(tracker, view, 0);
		var cache = ActivityTracker.class.getDeclaredField("scene");
		cache.setAccessible(true);
		cache.set(tracker, s);
		tracker.poll(START - 250);
		clock.message("8 o' 8 still standin'! To yer stations!", START - 2_083);
		s.fraying = false;
		s.forageEnabled = true;
		s.roundEndsAt = END - view.context.clock.offset;
		var warnings = new ArrayList<String>();
		tracker.setOnTimingWarning(warnings::add);
		for (long now = START; now <= END + 250; now += 250) tracker.poll(now);
		assertEquals(START, clock.current().start);
		assertTrue(warnings.isEmpty(), warnings.toString());
	}

	@Test void clientTimedRunEvidenceUsesTheDeadlineInsteadOfTheLaterScanTime(
			@org.junit.jupiter.api.io.TempDir Path folder) throws Exception {
		start();
		ActivityTracker tracker = new ActivityTracker(null, clock);
		tracker.report(report(), END + 500);
		Path file = folder.resolve("run.jsonl");
		java.nio.file.Files.writeString(file,
				RunLog.toJson(tracker.lastPeriod(), "Observer", "Emerald", file, "woodhallow") + "\n");
		var segment = new ChatLog.Segment();
		segment.startedAt = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(START - 1_000),
				java.time.ZoneId.systemDefault());
		segment.openedAt = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(END + 1_000),
				java.time.ZoneId.systemDefault());
		assertEquals(java.util.List.of(file), RunLog.forDivision(java.util.List.of(file), segment));
		assertEquals(1, RunLog.readReports(file).groups().size());
		assertEquals(40, RunLog.readReports(file).groups().get(0).get("Foraging", "Solo").getTokenScore());
	}
}

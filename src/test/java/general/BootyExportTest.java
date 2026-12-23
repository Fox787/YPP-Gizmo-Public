package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

class BootyExportTest {
	private static final LocalDateTime ARRIVAL = LocalDateTime.of(2026, 11, 16, 12, 0);

	@TempDir Path folder;

	@Test
	void boardingBoundsTheDivisionSoEarlierShipsCannotHideMissingChests() throws Exception {
		Path gameLog = Files.writeString(folder.resolve("yohoho.log"), """
				2026/12/20 19:06:59:535 INFO Configuring client [ocean=emerald
				2026/12/20 19:07:00:000 INFO Client object Jice$ (
				2026/12/20 19:07:38:655 INFO Vessel change [ovid=-1, nvid=6673462]
				""");
		GameLog.Info game = new GameLog.Tail().poll(gameLog);
		assertEquals(LocalDateTime.of(2026, 12, 20, 19, 7, 38, 655_000_000), game.vesselBoardedAt);
		Path chat = Files.writeString(folder.resolve("chat.txt"), """
				====== 2026/12/20 ======
				[00:52:21] The crew opens 2513 chests and finds 569 items and 529,282 pieces of eight.
				[01:53:23] Hark the dread howlin'! 'Tis Woodhallow Isle, realm o' the wolf-folk!
				[02:49:37] Ye have taken aboard 747 wolf boxes!
				[02:49:37] Ye have taken aboard 398 lunar lockers!
				[02:49:37] Ye have taken aboard 213 dire chests!
				[02:57:48] Hark the dread howlin'! 'Tis Woodhallow Isle, realm o' the wolf-folk!
				[03:59:53] Ye have taken aboard 695 wolf boxes!
				[03:59:53] Ye have taken aboard 393 lunar lockers!
				[03:59:53] Ye have taken aboard 232 dire chests!
				[19:11:49] Hark the dread howlin'! 'Tis Woodhallow Isle, realm o' the wolf-folk!
				[20:05:02] Ye have taken aboard 635 wolf boxes!
				[20:05:02] Ye have taken aboard 366 lunar lockers!
				[20:05:02] Ye have taken aboard 151 dire chests!
				[20:05:14] The crew opens 1983 chests and finds 365 items and 419,140 pieces of eight.
				""");
		ChatLog.Segment segment = ChatLog.latestBooty(List.of(chat), game.vesselBoardedAt);
		assertEquals(1, segment.runs.size());
		assertEquals(1152, segment.takenAboard.values().stream().mapToInt(Integer::intValue).sum());
		BootyExporter.ChestGap gap = BootyExporter.chestGap(segment);
		assertNotNull(gap);
		assertEquals(831, gap.missing());
		assertArrayEquals(new int[]{116, 232, 483}, gap.additionalFromTotals(new int[]{267, 598, 1118}));
		// A later restart/boarding cannot truncate an older division being rescanned.
		assertEquals(3830, ChatLog.latestBooty(List.of(chat), segment.openedAt.plusMinutes(1))
				.takenAboard.values().stream().mapToInt(Integer::intValue).sum());
		Path oldRun = folder.resolve("old.jsonl"), currentRun = folder.resolve("current.jsonl");
		Files.writeString(oldRun, "{\"ended_at\":\"2026-12-20T03:59:51\"}");
		Files.writeString(currentRun, "{\"ended_at\":\"2026-12-20T20:04:59\"}");
		assertEquals(List.of(currentRun), RunLog.forDivision(List.of(oldRun, currentRun), segment));
	}

	@Test
	void exportsFullHoldLossesSeparatelyFromCollectedChests() throws Exception {
		Path log = Files.writeString(folder.resolve("chat.txt"), """
				====== 2026/11/16 ======
				[12:00:00] Hark the dread howlin'! 'Tis Woodhallow Isle, realm o' the wolf-folk!
				[12:10:00] Ye have taken aboard 2 dire chests!
				[12:11:00] Ye abandoned 1,000 lunar lockers as the booty is full!
				[12:12:00] Hark the dread howlin'! 'Tis Woodhallow Isle, realm o' the wolf-folk!
				[12:18:00] Ye have taken aboard 3 dire chests!
				[12:20:00] The crew opens 5 chests and finds 2 items and 300 pieces of eight.
				""");
		BootyDivision division = division(1);
		division.chat = ChatLog.latestBooty(log);
		assertEquals(Map.of("dire chests", 5), division.chat.takenAboard);
		assertEquals(2, division.chat.runs.size());
		assertArrayEquals(new int[]{2, 0, 0}, division.chat.runs.get(0).tiers);
		assertArrayEquals(new int[]{3, 0, 0}, division.chat.runs.get(1).tiers);
		assertTrue(division.toText().contains("Ye abandoned 1,000 lunar lockers"));
		assertTrue(division.toJson().contains("\"abandoned_hold_full\":{\"lunar lockers\":1000}"));
	}

	@Test
	void replacesRicherRescansAndPreservesTheTextNumberAndRunLinks() throws Exception {
		Path originalData = GameLog.dataFolder();
		GameLog.setDataFolder(folder.resolve("data"));
		try {
			Path text = folder.resolve("text");
			Path originalRun = folder.resolve("old folder/emerald/runs/run_original_Pirate.jsonl");
			BootyDivision first = division(1);
			first.runFiles.add(originalRun);
			BootyExporter.Result initial = BootyExporter.export(first, text);
			BootyDivision richer = division(3);
			richer.runFiles.add(folder.resolve("run_from_next_voyage_Pirate.jsonl"));
			BootyExporter.Result updated = BootyExporter.export(richer, text);
			assertTrue(updated.replaced);
			assertEquals(initial.text, updated.text);
			assertEquals(List.of(originalRun), richer.runFiles);
			assertEquals(1, Files.readAllLines(updated.jsonl).size());
			assertTrue(Files.readString(updated.text).contains("3x Item"));
			assertTrue(Files.readString(updated.jsonl).contains("run_original_Pirate.jsonl"));
			assertFalse(Files.readString(updated.jsonl).contains("run_from_next_voyage_Pirate.jsonl"));
			assertTrue(BootyExporter.export(division(2), text).duplicate);
			assertTrue(Files.readString(updated.jsonl).contains("\"Item\":3"));

			Files.delete(updated.text);
			assertTrue(BootyExporter.export(division(3), text).duplicate);
			assertTrue(Files.readString(updated.text).contains("3x Item"));
		} finally {
			GameLog.setDataFolder(originalData);
		}
	}

	@Test
	void keepsOneRunPerArrivalAndAdoptsAChangedDataFolder() throws Exception {
		var preferences = Preferences.userRoot().node("gizmo-booty-test-" + UUID.randomUUID());
		Path originalData = GameLog.dataFolder();
		GameLog.setDataFolder(folder);
		try {
			var clock = new StationClock();
			long firstArrival = stamp(ARRIVAL);
			clock.message(StationClock.ARRIVAL, firstArrival);
			var log = new RunLog(preferences);
			DRGroupData report = forage(1);
			Path first = log.recordUntimed(report, "woodhallow", clock.lastArrival("woodhallow"));
			assertNull(log.recordUntimed(report, "woodhallow", firstArrival));

			var resumed = new RunLog(preferences);
			clock.message(StationClock.ARRIVAL, firstArrival);
			assertEquals(first, resumed.recordUntimed(forage(2), "woodhallow", clock.lastArrival("woodhallow")));
			assertEquals(2, Files.readAllLines(first).size());
			clock.message(StationClock.ARRIVAL, firstArrival + 60_000);
			Path second = resumed.recordUntimed(forage(2), "woodhallow", clock.lastArrival("woodhallow"));
			assertNotEquals(first, second);

			Path nextFolder = folder.resolve("new");
			GameLog.setDataFolder(nextFolder);
			Path moved = resumed.recordUntimed(forage(3), "woodhallow", clock.lastArrival("woodhallow"));
			assertTrue(moved.startsWith(nextFolder));
			assertEquals(1, Files.readAllLines(second).size());
		} finally {
			preferences.removeNode();
			GameLog.setDataFolder(originalData);
		}
	}

	@Test
	void includesPirateCountsOnlyWhenVoyageAndCargoMatch() throws Exception {
		BootyDivision division = division(1);
		ChatLog.Run run = new ChatLog.Run();
		run.arrivedAt = ARRIVAL;
		run.voyage = "woodhallow";
		run.tiers[0] = 3;
		run.tiers[1] = 2;
		run.tiers[2] = 1;
		division.chat.runs.add(run);

		Path file = folder.resolve("run.jsonl");
		var period = new ActivityTracker.Period();
		period.start = stamp(ARRIVAL.plusSeconds(1));
		period.end = stamp(ARRIVAL.plusMinutes(1));
		period.timedToTimer = true;
		var row = new ActivityTracker.Row();
		row.station = "Foraging";
		row.pirate = "Forager";
		row.tokens = new int[]{1, 2, 3};
		period.rows.add(row);
		Files.writeString(file, RunLog.toJson(period, "Pirate", "Emerald", file, "woodhallow") + "\n"
				+ RunLog.toJson(period, "Pirate", "Emerald", file, "cursedIsles") + "\n");
		division.runFiles.add(file);
		assertTrue(division.toJson().contains("\"pirate_chest_counts\":{\"Forager\":[3,2,1]}"));
		run.tiers[2]++;
		assertFalse(division.toJson().contains("\"pirate_chest_counts\""));
	}

	private static BootyDivision division(int count) {
		var division = new BootyDivision();
		division.game = new GameLog.Info();
		division.game.pirate = "Pirate";
		division.game.ocean = "Emerald";
		division.chat = new ChatLog.Segment();
		division.chat.openedAt = ARRIVAL.plusMinutes(20);
		var loot = new BootyDivision.PirateLoot("Pirate");
		loot.items.put("Item", count);
		division.pirates.add(loot);
		return division;
	}

	private static DRGroupData forage(int chests) {
		var report = new DRGroupData();
		report.put("Foraging", "Forager", "Swift", new int[]{0, 0, chests}, chests);
		return report;
	}

	private static long stamp(LocalDateTime time) {
		return time.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
	}
	@Test
	void onlyOffersARunForALargeShortfall() {
		assertNull(BootyExporter.chestGap(null));
		assertNull(BootyExporter.chestGap(gapDivision(100, 51).chat));
		assertNull(BootyExporter.chestGap(gapDivision(100, 120).chat));
		assertEquals(50, BootyExporter.chestGap(gapDivision(1500, 1450).chat).missing());
	}

	@Test
	void linksTheConfirmedRunAndKeepsItOnRescan(@TempDir Path folder) throws IOException {
		Path previousFolder = GameLog.dataFolder();
		GameLog.setDataFolder(folder);
		try {
			Path textFolder = folder.resolve("text");
			Path observed = folder.resolve("emerald/runs/run_observed.jsonl");
			Files.createDirectories(observed.getParent());
			Files.createFile(observed);
			BootyDivision original = gapDivision(1480, 1284);
			original.runFiles.add(observed);

			BootyExporter.Result saved = BootyExporter.export(original, textFolder, gap -> {
				assertEquals(196, gap.missing());
				return new int[]{20, 50, 126};
			});
			Path inferred = original.runFiles.get(1);
			String run = Files.readString(inferred);
			assertTrue(run.contains("\"chest_count\":196"));
			assertTrue(run.contains("\"chests_taken_aboard\":[20,50,126]"));
			assertTrue(Files.readString(saved.jsonl).contains("\"additional_chests\":[20,50,126]"));
			assertTrue(Files.readString(saved.jsonl).contains("\"total_chests_taken_aboard\":[20,50,1410]"));
			assertTrue(Files.readString(saved.text).contains("Division total (small-medium-large): 1410-50-20"));
			assertTrue(run.contains("\"rows\":[]"));
			assertTrue(run.contains("\"started_at\":null"));
			assertTrue(run.contains("\"source\":\"division_reconciliation\""));
			String references = "\"run_files\":[\"runs/" + observed.getFileName() + "\",\"runs/" + inferred.getFileName() + "\"]";
			assertTrue(Files.readString(saved.jsonl).contains(references));
			assertTrue(Files.readString(saved.text).contains(inferred.toString()));

			BootyDivision duplicate = gapDivision(1480, 1284);
			assertTrue(BootyExporter.export(duplicate, textFolder, gap -> fail("Prompted again")).duplicate);
			assertEquals(List.of(observed, inferred), duplicate.runFiles);
			assertArrayEquals(new int[]{20, 50, 126}, duplicate.additionalChests);
			assertTrue(Files.readString(saved.text).contains("1410-50-20"));

			BootyDivision moreTooltips = gapDivision(1480, 1284);
			moreTooltips.pirates.get(0).items.put("Barrel", 1);
			moreTooltips.runFiles.add(folder.resolve("emerald/runs/run_next_voyage.jsonl"));
			assertTrue(BootyExporter.export(moreTooltips, textFolder, gap -> fail("Prompted again")).replaced);
			String updated = Files.readString(saved.jsonl);
			assertTrue(updated.contains(references));
			assertTrue(updated.contains("\"taken_aboard\":{\"wolf boxes\":1284}"));
			assertEquals(1, updated.lines().count());
			assertEquals(run, Files.readString(inferred));
			// Only the bare text file name is stored (no absolute path with the user name), and a rescan
			// still finds and reuses that numbered copy in the text folder.
			assertFalse(updated.contains("text_file_path"));
			assertFalse(updated.contains(textFolder.toAbsolutePath().toString().replace("\\", "\\\\")));
			assertTrue(updated.contains("\"text_file\":\"" + saved.text.getFileName() + "\""));
			try (var copies = Files.list(textFolder)) { assertEquals(1, copies.count()); }
		} finally {
			GameLog.setDataFolder(previousFolder);
		}
	}

	@Test
	void acceptsWholeDivisionTotalsAndExportsOnlyTheCalculatedShortfall() throws IOException {
		Path previousFolder = GameLog.dataFolder();
		GameLog.setDataFolder(folder);
		try {
			BootyDivision division = gapDivision(1938, 543);
			division.chat.takenAboard.put("lunar lockers", 292);
			division.chat.takenAboard.put("dire chests", 161);
			BootyExporter.Result saved = BootyExporter.export(division, folder.resolve("text"), gap -> {
				assertEquals(942, gap.missing());
				return gap.additionalFromTotals(new int[]{292, 575, 1071});
			});
			assertArrayEquals(new int[]{131, 283, 528}, division.additionalChests);
			assertArrayEquals(new int[]{292, 575, 1071}, division.totalChestTiers());
			String json = Files.readString(saved.jsonl);
			assertTrue(json.contains("\"additional_chests\":[131,283,528]"));
			assertTrue(json.contains("\"total_chests_taken_aboard\":[292,575,1071]"));
			assertTrue(Files.readString(saved.text).contains("1071-575-292"));
			assertTrue(Files.readString(division.runFiles.get(0)).contains("\"chest_count\":942"));
			assertEquals(Map.of("wolf boxes", 543, "lunar lockers", 292, "dire chests", 161), division.chat.takenAboard);
		} finally { GameLog.setDataFolder(previousFolder); }
	}

	@Test
	void rejectsDivisionTotalsThatDisagreeWithOpenedOrLoggedChests() {
		BootyExporter.ChestGap gap = BootyExporter.chestGap(latestDivision().chat);
		for (int[] invalid : List.of(new int[]{1730}, new int[]{-1, 420, 1311}, new int[]{214, 522, 993},
				new int[]{160, 522, 1048}, new int[]{214, 419, 1097}, new int[]{214, 797, 719}))
			assertThrows(IllegalArgumentException.class, () -> gap.additionalFromTotals(invalid));
	}

	@Test
	void skippingStillExportsTheDivision(@TempDir Path folder) throws IOException {
		Path previousFolder = GameLog.dataFolder();
		GameLog.setDataFolder(folder);
		try {
			BootyDivision division = gapDivision(1480, 1284);
			BootyExporter.Result saved = BootyExporter.export(division, null, gap -> null);
			assertTrue(Files.isRegularFile(saved.jsonl));
			assertTrue(division.runFiles.isEmpty());
			assertFalse(Files.exists(folder.resolve("emerald/runs")));
		} finally {
			GameLog.setDataFolder(previousFolder);
		}
	}

	@Test
	void repairsAnExistingCountOnlyLinkWithoutDuplicatingTheRun() throws IOException {
		Path previousFolder = GameLog.dataFolder();
		GameLog.setDataFolder(folder);
		try {
			BootyDivision original = latestDivision();
			Path data = folder.resolve("emerald");
			Path inferred = RunLog.writeUnobservedRun(data, original, "Jice", new int[]{0, 0, 429});
			Files.writeString(inferred, Files.readString(inferred).replace(",\"chests_taken_aboard\":[0,0,429]", ""));
			original.runFiles.add(inferred);
			Path text = folder.resolve("text");
			BootyExporter.Result initial = BootyExporter.export(original, text);
			BootyDivision repaired = latestDivision();
			BootyExporter.Result result = BootyExporter.export(repaired, text, gap -> {
				assertEquals(429, gap.missing());
				return new int[]{53, 102, 274};
			});
			assertTrue(result.replaced);
			assertFalse(result.duplicate);
			assertEquals(initial.text, result.text);
			assertEquals(List.of(inferred), repaired.runFiles);
			assertArrayEquals(new int[]{214, 522, 994}, repaired.totalChestTiers());
			assertEquals(Map.of("wolf boxes", 720, "lunar lockers", 420, "dire chests", 161), repaired.chat.takenAboard);
			assertTrue(Files.readString(result.text).contains("994-522-214"));
			assertTrue(Files.readString(inferred).contains("\"chests_taken_aboard\":[53,102,274]"));
			assertEquals(1, Files.readAllLines(result.jsonl).size());
		} finally {
			GameLog.setDataFolder(previousFolder);
		}
	}

	@Test
	void rejectsMissingNegativeOrMismatchedTierCounts() throws IOException {
		Path previousFolder = GameLog.dataFolder();
		GameLog.setDataFolder(folder);
		try {
			for (int[] invalid : List.of(new int[]{429}, new int[]{-1, 102, 328}, new int[]{53, 102, 273})) {
				assertThrows(IllegalArgumentException.class,
						() -> BootyExporter.export(latestDivision(), null, gap -> invalid));
			}
			assertFalse(Files.exists(folder.resolve("emerald/booty_divisions_Jice.jsonl")));
			assertFalse(Files.exists(folder.resolve("emerald/runs")));
		} finally {
			GameLog.setDataFolder(previousFolder);
		}
	}

	private static BootyDivision latestDivision() {
		BootyDivision division = gapDivision(1730, 720);
		division.chat.takenAboard.put("lunar lockers", 420);
		division.chat.takenAboard.put("dire chests", 161);
		return division;
	}

	private static BootyDivision gapDivision(int opened, int logged) {
		BootyDivision division = new BootyDivision();
		division.game = new GameLog.Info();
		division.game.pirate = "Jice";
		division.game.ocean = "Emerald";
		division.pirates.add(new BootyDivision.PirateLoot("Jice"));
		division.chat = new ChatLog.Segment();
		division.chat.openedAt = LocalDateTime.of(2026, 11, 17, 1, 21, 25);
		division.chat.chestsOpened = opened;
		division.chat.takenAboard.put("wolf boxes", logged);
		return division;
	}
}

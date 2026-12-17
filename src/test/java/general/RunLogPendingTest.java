package main.java.general;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

class RunLogPendingTest {
	@TempDir Path folder;
	private Preferences prefs;
	private Path previousData;

	@BeforeEach
	void setUp() {
		prefs = Preferences.userRoot().node("gizmo-runlog-test-" + UUID.randomUUID());
		previousData = GameLog.dataFolder();
		GameLog.setDataFolder(folder.resolve("data"));
	}

	@AfterEach
	void tearDown() throws Exception {
		GameLog.setDataFolder(previousData);
		prefs.removeNode();
	}

	@Test
	void trimsLegacyBacklogsAndKeepsOnlyTheTenMostRecentRunsAcrossRestarts() throws Exception {
		List<Path> legacy = new ArrayList<>();
		StringBuilder joined = new StringBuilder();
		for (int i = 0; ; i++) {
			Path file = folder.resolve("old exported_data/emerald/runs/run_20261111-181641-" + i + "_unknown.jsonl");
			if (joined.length() + file.toString().length() + 1 > Preferences.MAX_VALUE_LENGTH) break;
			if (!legacy.isEmpty()) joined.append('|');
			joined.append(file);
			legacy.add(file);
		}
		prefs.put("runlog.pending", joined.toString());
		RunLog log = new RunLog(prefs);
		assertTrue(legacy.size() > 10);
		assertEquals(legacy.subList(legacy.size() - 10, legacy.size()), log.pending(null, "emerald"));
		assertEquals(log.pending(null, "emerald"), new RunLog(prefs).pending(null, "emerald"));
		DRGroupData report = new DRGroupData();
		report.setActivity(RecordChecker.DEN);
		report.put("Foraging", "Forager", "Swift", new int[]{0, 0, 2}, 6);
		List<Path> added = new ArrayList<>();
		long arrival = System.currentTimeMillis() - 60_000;
		for (int i = 0; i < 12; i++) {
			long runArrival = arrival + i * 1000;
			Path file = assertDoesNotThrow(() -> log.recordUntimed(report, "woodhallow", runArrival));
			assertNotNull(file);
			assertTrue(Files.readString(file).contains("\"voyage\":\"woodhallow\""));
			added.add(file);
		}
		assertTrue(joined.length() + added.stream().mapToInt(file -> file.toString().length() + 1).sum()
				> Preferences.MAX_VALUE_LENGTH, "reproduce the reported oversized pending list");
		prefs.flush();
		RunLog restarted = new RunLog(prefs);
		assertTrue(restarted.pending(null, "emerald").stream().noneMatch(legacy::contains), "old links drop off as new runs arrive");
		Path latest = added.get(added.size() - 1);
		List<Path> currentPirate = pendingFor(restarted, latest);
		assertEquals(added.subList(2, added.size()), currentPirate, "retain the ten most recent runs in order");
		assertTrue(Files.exists(added.get(0)) && Files.exists(added.get(1)), "evicting links preserves report files");
		restarted.clearPending(List.of(latest));
		RunLog afterExport = new RunLog(prefs);
		assertEquals(added.subList(2, added.size() - 1), pendingFor(afterExport, latest),
				"exporting removes its link without resurrecting previously evicted runs");
		assertTrue(Files.exists(latest), "exporting removes a pending link, preserving its report file");
		assertNotEquals(latest, afterExport.recordUntimed(report, "woodhallow", arrival + 11_000),
				"exporting the current run starts a fresh file even with the same arrival and report");
	}

	@Test
	void trimsAnExistingChunkedListEvenWhenTheTenRemainingPathsExceedOnePreferenceValue() {
		List<Path> files = new ArrayList<>();
		for (int i = 0; i < 25; i++)
			files.add(folder.resolve("archive/".repeat(120) + "emerald/runs/run_" + i + "_unknown.jsonl"));
		String joined = String.join("|", files.stream().map(Path::toString).toList());
		int count = 0;
		for (int from = 0; from < joined.length(); from += Preferences.MAX_VALUE_LENGTH)
			prefs.put("runlog.pending.1." + count++, joined.substring(from,
					Math.min(joined.length(), from + Preferences.MAX_VALUE_LENGTH)));
		prefs.putInt("runlog.pending.1.count", count);
		prefs.putInt("runlog.pending.bank", 1);
		List<Path> expected = files.subList(15, files.size());
		assertTrue(String.join("|", expected.stream().map(Path::toString).toList()).length() > Preferences.MAX_VALUE_LENGTH);
		assertEquals(expected, new RunLog(prefs).pending(null, "emerald"));
		RunLog restarted = new RunLog(prefs);
		assertEquals(expected, restarted.pending(null, "emerald"));
		restarted.clearPending(expected);
		assertTrue(new RunLog(prefs).pending(null, "emerald").isEmpty());
	}

	@Test
	void migratesLegacyLinksWhenExportedAndKeepsTheListEmptyAfterRestart() throws Exception {
		Path directory = Files.createDirectories(folder.resolve("exported_data/emerald/runs"));
		Path first = Files.writeString(directory.resolve("run_old_unknown.jsonl"), "old report\n");
		Path second = Files.writeString(directory.resolve("run_new_unknown.jsonl"), "new report\n");
		prefs.put("runlog.pending", first + "|" + second);
		RunLog log = new RunLog(prefs);
		log.clearPending(List.of(first));
		assertEquals(List.of(second), new RunLog(prefs).pending(null, "emerald"));
		log.clearPending(List.of(second));
		assertTrue(new RunLog(prefs).pending(null, "emerald").isEmpty());
		assertEquals("old report\n", Files.readString(first));
		assertEquals("new report\n", Files.readString(second));
	}

	private static List<Path> pendingFor(RunLog log, Path file) {
		String name = file.getFileName().toString();
		String pirate = name.substring(name.indexOf('_', 4) + 1, name.length() - ".jsonl".length());
		String ocean = file.getParent().getParent().getFileName().toString();
		return log.pending(pirate, ocean);
	}
}

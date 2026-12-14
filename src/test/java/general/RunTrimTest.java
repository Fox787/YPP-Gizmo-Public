package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

class RunTrimTest {
	@Test
	void keepsTheNewestTenOfThisPirateAndTheOpenRun(@TempDir Path folder) throws Exception {
		Path previous = GameLog.dataFolder();
		Preferences prefs = Preferences.userRoot().node("gizmo-run-trim-test-" + System.nanoTime());
		GameLog.setDataFolder(folder);
		try {
			Path runs = Files.createDirectories(folder.resolve("emerald/runs"));
			for (int day = 10; day < 23; day++) Files.createFile(runs.resolve("run_202611" + day + "-120000_Ann.jsonl"));
			Path other = Files.createFile(runs.resolve("run_20260101-120000_Joann.jsonl"));
			Path notes = Files.createFile(runs.resolve("run_notes_Ann.jsonl"));
			Path open = runs.resolve("run_20261110-120000_Ann.jsonl");
			Path old = runs.resolve("run_20261111-120000_Ann.jsonl");
			Path newest = runs.resolve("run_20261122-120000_Ann.jsonl");
			prefs.put("runlog.current", open.toString());
			prefs.put("runlog.pending", old + "|" + newest);
			RunLog log = new RunLog(prefs);

			assertEquals(3, log.trimRuns("Ann", "Emerald").size());
			assertTrue(Files.exists(open));
			assertFalse(Files.exists(old));
			assertFalse(Files.exists(runs.resolve("run_20261113-120000_Ann.jsonl")));
			assertTrue(Files.exists(runs.resolve("run_20261114-120000_Ann.jsonl")));
			assertTrue(Files.exists(other));
			assertTrue(Files.exists(notes));
			assertEquals(List.of(newest), log.pending("Ann", "Emerald"));
			assertTrue(log.trimRuns("Ann", "Emerald").isEmpty());
		} finally {
			GameLog.setDataFolder(previous);
			prefs.removeNode();
		}
	}

	@Test
	void countsBoardingsButNotGoingAshore(@TempDir Path folder) throws Exception {
		Path log = folder.resolve("yohoho_1.log");
		Files.writeString(log, "Client object Ann (o:1\nVessel change [ovid=-1, nvid=7]\nVessel change [ovid=7, nvid=-1]\n");
		GameLog.Tail tail = new GameLog.Tail();
		assertEquals(1, tail.poll(log).boardings);
		Files.writeString(log, "Vessel change [ovid=-1, nvid=8]\nVessel change [ovid=8, nvid=9]\n", java.nio.file.StandardOpenOption.APPEND);
		assertEquals(3, tail.poll(log).boardings);
		assertEquals(3, tail.poll(log).boardings);
	}
}

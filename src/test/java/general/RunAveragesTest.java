package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.UUID;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.*;

class RunAveragesTest {
    @TempDir Path folder;

    @Test
    void ranksEachStationIndependentlyAndOnlyAveragesReportsThePirateAppearedIn() {
        DRPersistantData run = new DRPersistantData();
        DRGroupData first = new DRGroupData();
        first.put("Foraging", "Alice", "", null, 10);
        first.put("Foraging", "Bob", "", null, 12);
        first.put("Foraging", "Swabbie One", "", null, 999);
        first.put("Treasure Haul", "Alice", "", null, 100);
        first.put("Carpentry", "Alice", "", null, -2);
        first.put("Navigating", "Alice", "", null, 9);
        first.put("Sailing", "Alice", "", null, 999);
        run.add(first);
        DRGroupData second = new DRGroupData();
        second.put("Foraging", "Alice", "", null, 0);
        second.put("Treasure Haul", "Bob", "", null, 50);
        second.put("Carpentry", "Alice", "", null, 4);
        second.put("Navigating", "Bob", "", null, 9);
        run.add(second);

        assertEquals(String.join(System.lineSeparator(),
                "Last run averages:", "", "Foraging (2 DRs):", "Bob 12.00", "Alice 5.00",
                "", "Treasure Haul (2 DRs):", "Alice 100.00", "Bob 50.00",
                "", "Carpentry (2 DRs):", "Alice 1.00",
                "", "Dnav (2 DRs):", "Alice 9.00", "Bob 9.00"), run.toAvg());
    }

    @Test
    void readsSavedReportsIncludingZeroScoresAndExcludesBriefVisitsAndPartialWrites() throws Exception {
        DRGroupData report = new DRGroupData();
        report.put("Foraging", "Alice", "Swift", new int[]{1, 2, 3}, 14);
        report.put("Treasure Haul", "Alice", "", null, 0);
        report.put("Carpentry", "Alice", "", new int[]{2, 0, 0}, -2);
        report.put("Navigating", "Alice", "", new int[]{0, 0, 3}, 9);
        ActivityTracker.Period period = RunLog.untimedPeriod(report, 1000);
        period.rows.stream().filter(row -> row.station.equals("Navigating")).forEach(row -> row.ms = 1999);
        period.rows.stream().filter(row -> row.station.equals("Carpentry")).forEach(row -> row.ms = 2000);
        Path file = folder.resolve("run.jsonl");
        String line = RunLog.toJson(period, "Observer", "Emerald", file, "woodhallow");
        Files.writeString(file, line + "\n" + line.substring(0, line.length() - 5));

        DRPersistantData saved = RunLog.readReports(file);
        assertEquals(1, saved.groups().size());
        assertEquals(14, saved.groups().get(0).get("Foraging", "Alice").getTokenScore());
        assertArrayEquals(new int[]{1, 2, 3}, saved.groups().get(0).get("Foraging", "Alice").getTokens());
        assertEquals(0, saved.groups().get(0).get("Treasure Haul", "Alice").getTokenScore());
        assertEquals(-2, saved.groups().get(0).get("Carpentry", "Alice").getTokenScore());
        assertNull(saved.groups().get(0).get("Navigating", "Alice"));
        assertTrue(RunLog.readReports(null).isEmpty());
    }

    @Test
    void selectsNewestRunForThisPirateAndOceanAfterExportOrRestart() throws Exception {
        Path previous = GameLog.dataFolder();
        Preferences prefs = Preferences.userRoot().node("gizmo-run-averages-" + UUID.randomUUID());
        try {
            GameLog.setDataFolder(folder);
            Path runs = Files.createDirectories(folder.resolve("emerald/runs"));
            Path old = Files.writeString(runs.resolve("run_20261219-120000_Alice.jsonl"), "");
            Files.setLastModifiedTime(old, FileTime.fromMillis(System.currentTimeMillis() + 60_000));
            Files.writeString(runs.resolve("run_20261220-120000-9_Alice.jsonl"), "");
            Path latest = Files.writeString(runs.resolve("run_20261220-120000-10_Alice.jsonl"), "");
            Files.writeString(runs.resolve("run_20261220-130000_Alice_unobserved.jsonl"), "");
            Files.writeString(runs.resolve("run_20261220-140000_Bob.jsonl"), "");
            Files.createDirectories(folder.resolve("ice/runs"));
            Files.writeString(folder.resolve("ice/runs/run_20261220-150000_Alice.jsonl"), "");
            prefs.put("runlog.current", old.toString());

            RunLog log = new RunLog(prefs);
            assertEquals(latest, log.latestRun("alice", "Emerald"));
            log.clearPending(java.util.List.of(old, latest));
            assertEquals(latest, new RunLog(prefs).latestRun("Alice", "emerald"));
            assertNull(log.latestRun("Nobody", "Emerald"));
            assertNull(log.latestRun("Alice", "Obsidian"));
        } finally {
            GameLog.setDataFolder(previous);
            prefs.removeNode();
        }
    }
}

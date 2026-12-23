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
    void woodhallowUsesTotalScoreOverTotalMinutesAndExcludesUnknownTimes() throws Exception {
        Path file = folder.resolve("woodhallow.jsonl");
        StringBuilder json = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            DRGroupData report = new DRGroupData();
            report.put("Foraging", "Alice", "Swift", null, i == 0 ? 10 : i == 1 ? 60 : 999);
            report.put("Foraging", "Bob", "Swift", null, 16);
            report.put("Foraging", "Unknown", "Swift", null, 900);
            report.put("Foraging", "Swabbie One", "Swift", null, 999);
            ActivityTracker.Period period = RunLog.untimedPeriod(report, 1000);
            period.rows.forEach(row -> row.ms = row.pirate.equals("Alice") ? 0 : 120_000);
            period.rows.get(0).ms = i == 0 ? 60_000 : i == 1 ? 180_000 : 0;
            period.rows.stream().filter(row -> row.pirate.equals("Unknown")).forEach(row -> row.ms = 0);
            json.append(RunLog.toJson(period, "Observer", "Emerald", file, "woodhallow")).append('\n');
        }
        Files.writeString(file, json);
        String averages = RunLog.readReports(file).toAvg();
        assertTrue(averages.contains("Foraging score/min (3 DRs):" + System.lineSeparator()
                + "Alice 17.50" + System.lineSeparator() + "Bob 8.00" + System.lineSeparator() + "Unknown -"), averages);
        assertFalse(averages.contains("Swabbie"));
    }

    @Test
    void woodhallowDnavUsesTheSameEstimatedPointsAndFloorsAsScans() throws Exception {
        DRGroupData report = new DRGroupData();
        report.put("Navigating", "Navigator", "Excellent", new int[]{0, 0, 2}, 6);
        ActivityTracker.Period period = RunLog.untimedPeriod(report, 1000);
        var row = period.rows.get(0);
        row.ms = 120_000;
        row.woodhallowNav = true;
        row.navFloor = 2000;
        Path file = folder.resolve("nav.jsonl");
        String json = RunLog.toJson(period, "Observer", "Emerald", file, "woodhallow");
        Files.writeString(file, json);
        assertTrue(RunLog.readReports(file).toAvg().contains("Navigator 8.00"));
        // Older runs saved only the rounded scan rate; its floor is still respected.
        Files.writeString(file, json.replace(",\"navigation_points\":2000.0", ""));
        assertTrue(RunLog.readReports(file).toAvg().contains("Navigator 8.00"));
    }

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

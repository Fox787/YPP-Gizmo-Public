package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static main.java.general.GuiTestFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class WoodhallowRecordChecksTest {
    @TempDir Path folder;

    private static void invoke(DRGizmoGUI gui, String name, Class<?> type, Object argument) {
        try {
            var method = DRGizmoGUI.class.getDeclaredMethod(name, type);
            method.setAccessible(true);
            method.invoke(gui, argument);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private VoyageRecords records(boolean established) throws Exception {
        StringBuilder json = new StringBuilder("[");
        // A standing forage record proves haul results never go into the forage category.
        json.append("{\"voyage\":\"woodhallow\",\"ocean\":\"emerald\",\"crewSize\":2,\"kind\":\"drScore\",\"value\":1}");
        if (established) for (int crew : new int[]{0, 2})
            for (String kind : List.of(VoyageRecords.TH_CHESTS, VoyageRecords.TH_SCORE))
                json.append(", {\"voyage\":\"woodhallow\",\"ocean\":\"emerald\",\"crewSize\":" + crew
                        + ",\"category\":\"" + VoyageRecords.categoryFor("woodhallow", kind, crew) + "\",\"value\":1}");
        Files.writeString(folder.resolve(VoyageRecords.RECORDS), json.append(']').toString());
        return new VoyageRecords(folder);
    }

    private static DRGroupData report(int small, int medium, int dire, int score) {
        DRGroupData report = new DRGroupData();
        report.setActivity(RecordChecker.DEN);
        report.put(RecordChecker.HAUL, "Alice", "Swift", new int[]{small, medium, dire}, score);
        // The champion counts towards crew size even though only Alice is hauling.
        report.put("Rumble", "Bob", "Legendary", null, 0);
        return report;
    }

    private static ChatLog.Run entry(int crew) {
        ChatLog.Run entry = new ChatLog.Run();
        entry.voyage = "woodhallow";
        entry.arrivedAt = java.time.LocalDateTime.of(2026, 12, 19, 1, 56, 9);
        entry.observe(crew + " o' " + crew + " still standin'! Plunder the lair!", 100);
        return entry;
    }

    @Test void championAbsentFromEveryReportRowStillCountsTowardsTheCrew() throws Exception {
        VoyageRecords records = records(false);
        var alerts = new RunRecordAlerts(records, new RunRecordAlerts.Run("woodhallow", "emerald", 100));
        var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
        report.put(RecordChecker.HAUL, "Cithara", "Frenetic", new int[]{0, 6, 3}, 9);
        report.put(RecordChecker.HAUL, "Xioch", "Frenetic", new int[]{0, 4, 3}, 7);
        report.put(RecordChecker.HAUL, "Jice", "Frenetic", new int[]{0, 3, 3}, 6);
        WoodhallowRecordChecks.haul(report, alerts, "2026-12-19T02:46:16", entry(4));
        alerts.finish();
        var crewClaims = VoyageRecords.parse(records.claimData()).stream().filter(r -> r.crewSize > 0).toList();
        assertEquals(2, crewClaims.size());
        for (var claim : crewClaims) {
            assertEquals(4, claim.crewSize);
            assertEquals(List.of("Cithara", "Xioch", "Jice"), claim.pirates);
        }
        var chests = crewClaims.stream().filter(r -> r.kind.equals(VoyageRecords.TH_CHESTS)).findFirst().orElseThrow();
        var score = crewClaims.stream().filter(r -> r.kind.equals(VoyageRecords.TH_SCORE)).findFirst().orElseThrow();
        assertEquals(9, chests.value);
        assertEquals(List.of(3, 3, 3), chests.pirateScores);
        assertEquals(22, score.value);
        assertEquals(List.of(9, 7, 6), score.pirateScores);
    }

    @Test void missingOrContradictoryCrewEvidenceOnlyAllowsIndividualClaims() throws Exception {
        VoyageRecords records = records(false);
        var alerts = new RunRecordAlerts(records, new RunRecordAlerts.Run("woodhallow", "emerald", 100));
        for (ChatLog.Run entry : new ChatLog.Run[]{null, entry(0), entry(1), entry(13)})
            WoodhallowRecordChecks.haul(report(4, 3, 2, 9), alerts, "2026-12-19T02:46:16", entry);
        alerts.finish();
        var claims = VoyageRecords.parse(records.claimData());
        assertEquals(2, claims.size());
        assertTrue(claims.stream().allMatch(r -> r.crewSize == 0));
    }

    @Test void haulAlertsUseExportedScoreAndListOnlyHaulersIncludingDeferredSnapshots() throws Exception {
        for (boolean established : List.of(false, true)) {
            Files.deleteIfExists(folder.resolve("record_claims.jsonl"));
            VoyageRecords records = records(established);
            RunRecordAlerts alerts = new RunRecordAlerts(records, new RunRecordAlerts.Run("woodhallow", "emerald", 100));
            // Deliberately differs from weighted loot and token sum: exported score is authoritative.
            var lines = WoodhallowRecordChecks.haul(report(4, 3, 2, 15), alerts, "2026-12-17T12:00", entry(2));
            assertEquals(established ? 4 : 0, lines.stream().filter(s -> !s.isEmpty()).count());
            if (!established) assertNull(records.claimData());
            WoodhallowRecordChecks.haul(report(1, 0, 4, 5), alerts, "2026-12-17T12:01", entry(2));
            alerts.end(1000);
            assertFalse(alerts.ready(5999));
            assertTrue(alerts.ready(6000));
            alerts.finish();
            List<VoyageRecords.Record> claims = VoyageRecords.parse(records.claimData());
            assertEquals(4, claims.size());
            assertTrue(claims.stream().allMatch(r -> r.kind.startsWith("th") && r.pirates.equals(List.of("Alice"))));
            for (int crew : new int[]{0, 2}) {
                VoyageRecords.Record chests = claims.stream().filter(r -> r.crewSize == crew && r.kind.equals(VoyageRecords.TH_CHESTS)).findFirst().orElseThrow();
                VoyageRecords.Record score = claims.stream().filter(r -> r.crewSize == crew && r.kind.equals(VoyageRecords.TH_SCORE)).findFirst().orElseThrow();
                assertEquals(4, chests.value);
                assertEquals(15, score.value);
                if (crew > 0) {
                    assertEquals(List.of(4), chests.pirateScores);
                    assertEquals(List.of(15), score.pirateScores);
                }
            }
            assertTrue(alerts.finish().isEmpty());
            assertTrue(WoodhallowRecordChecks.haul(report(4, 3, 2, 15), alerts, "2026-12-17T12:00", entry(2)).stream().allMatch(String::isEmpty));
        }
    }

    @Test void ambiguousAndLairReportsCannotCreateWoodhallowHaulClaims() throws Exception {
        VoyageRecords records = records(true);
        var alerts = new RunRecordAlerts(records, new RunRecordAlerts.Run("woodhallow", "emerald", 100));
        DRGroupData report = report(4, 3, 2, 9);
        report.setActivity(null);
        assertTrue(WoodhallowRecordChecks.haul(report, alerts, "2026-12-17T12:00", entry(2)).isEmpty());
        report.setActivity(RecordChecker.LAIR);
        assertTrue(WoodhallowRecordChecks.haul(report, alerts, "2026-12-17T12:00", entry(2)).isEmpty());
        assertNull(records.claimData());
    }

    @Test void oversizedCrewsAndMalformedRowsDoNotCreateShipwideClaims() throws Exception {
        VoyageRecords records = records(true);
        var alerts = new RunRecordAlerts(records, new RunRecordAlerts.Run("woodhallow", "emerald", 100));
        DRGroupData report = report(4, 3, 2, 9);
        for (int i = 0; i < 11; i++) report.put("Rumble", "Extra" + i, "Fine", null, 0);
        WoodhallowRecordChecks.haul(report, alerts, "2026-12-17T12:00", entry(2));
        report = report(4, 3, 2, 9);
        report.put(RecordChecker.HAUL, "Invalid", "Fine", new int[]{1, 2}, 3);
        WoodhallowRecordChecks.haul(report, alerts, "2026-12-17T12:01", entry(2));
        alerts.finish();
        assertTrue(VoyageRecords.parse(records.claimData()).stream().allMatch(r -> r.crewSize == 0));
    }

    @Test void allTwentyFourCrewSlotsAreEditableAndSurviveRestartSeparatelyFromForage() throws Exception {
        records(false);
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open();
                VoyageRecords records = field(gui, "voyageRecords", VoyageRecords.class);
                for (int crew = 1; crew <= 12; crew++) {
                    for (String kind : List.of(VoyageRecords.TH_CHESTS, VoyageRecords.TH_SCORE)) {
                        JTextField editor = recordField(gui, "Woodhallow, " + crew + " crew, " + VoyageRecords.describe("woodhallow", kind));
                        assertEquals("", editor.getText());
                        editor.setText(Integer.toString(crew + (kind.equals(VoyageRecords.TH_SCORE) ? 100 : 0)));
                        editor.postActionEvent();
                    }
                }
                assertNotNull(recordField(gui, "Woodhallow, individual, Most dire chests in one TH DR, one pirate"));
                assertNotNull(recordField(gui, "Woodhallow, individual, Best score in one TH DR, one pirate"));
                assertEquals(24, records.manualRecords().size());
            });
        }
        VoyageRecords restored = new VoyageRecords(folder);
        for (int crew = 1; crew <= 12; crew++) {
            assertEquals(crew, restored.get("woodhallow", "emerald", crew, VoyageRecords.TH_CHESTS).value);
            assertEquals(crew + 100, restored.get("woodhallow", "emerald", crew, VoyageRecords.TH_SCORE).value);
        }
        assertEquals(1, restored.get("woodhallow", "emerald", 2, VoyageRecords.DR_SCORE).value);
        var download = VoyageRecords.prepareDownload(("[{\"voyage\":\"woodhallow\",\"ocean\":\"emerald\",\"crewSize\":2,"
                + "\"category\":\"Best score in one TH DR\",\"value\":200}]").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(1, restored.manualReplacements(download).size());
        restored.applyDownload(download, VoyageRecords.RefreshPolicy.REPLACE_MANUAL, restored.manualReplacements(download));
        assertEquals(200, restored.get("woodhallow", "emerald", 2, VoyageRecords.TH_SCORE).value);
        assertEquals(2, restored.get("woodhallow", "emerald", 2, VoyageRecords.TH_CHESTS).value);
    }

    @Test void normalHaulScanReachesAlertsWithoutForagingAndRescansStayQuiet() throws Exception {
        records(true);
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            fixture.prefs.putBoolean("autocopy", false);
            fixture.prefs.putBoolean("autoscan", false);
            fixture.prefs.putBoolean("brokenrecordalert", true);
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open();
                field(gui, "comboBoxScanOcean", JComboBox.class).setSelectedItem("Emerald");
                JTextArea output = field(gui, "textAreaOutput", JTextArea.class);
                StationClock clock = field(gui, "stationClock", StationClock.class);
                clock.message(StationClock.ARRIVAL, System.currentTimeMillis() - 60_000);
                clock.message("2 o' 2 still standin'! Plunder the lair!", System.currentTimeMillis() - 50_000);
                invoke(gui, "checkDrRecords", DRGroupData.class, report(4, 3, 2, 9));
                assertTrue(output.getText().contains("best score in one TH DR: 9 (beats 1)"), output.getText());
                assertFalse(output.getText().contains("best forage score"));
                String before = output.getText();
                invoke(gui, "checkDrRecords", DRGroupData.class, report(4, 3, 2, 9));
                assertEquals(before, output.getText());
            });
        }
    }

    @Test void firstHaulRecordsPublishAfterTheBaronSendsTheCrewAway() throws Exception {
        records(false);
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            fixture.prefs.putBoolean("autocopy", false);
            fixture.prefs.putBoolean("autoscan", false);
            fixture.prefs.putBoolean("brokenrecordalert", true);
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open();
                field(gui, "comboBoxScanOcean", JComboBox.class).setSelectedItem("Emerald");
                StationClock clock = field(gui, "stationClock", StationClock.class);
                long now = System.currentTimeMillis();
                clock.message(StationClock.ARRIVAL, now - 60_000);
                clock.message("2 o' 2 still standin'! Plunder the lair!", now - 55_000);
                clock.message(BaronClockTest.OPEN, now - 50_000);
                VoyageRecords records = field(gui, "voyageRecords", VoyageRecords.class);
                invoke(gui, "checkDrRecords", DRGroupData.class, report(4, 3, 2, 9));
                assertNull(records.claimData(), "empty slots wait until the Baron phase ends");
                clock.message(BaronClockTest.END, now);
                invoke(gui, "finishRunRecords", long.class, now + 6000);
                assertEquals(4, VoyageRecords.parse(records.claimData()).size());
                String before = field(gui, "textAreaOutput", JTextArea.class).getText();
                invoke(gui, "checkDrRecords", DRGroupData.class, report(4, 3, 2, 9));
                assertEquals(before, field(gui, "textAreaOutput", JTextArea.class).getText());
            });
        }
    }

    @Test void normalScanUsesChatCrewWhenTheChampionNeverHauled() throws Exception {
        records(false);
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            fixture.prefs.putBoolean("autocopy", false);
            fixture.prefs.putBoolean("autoscan", false);
            fixture.prefs.putBoolean("brokenrecordalert", true);
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open();
                field(gui, "comboBoxScanOcean", JComboBox.class).setSelectedItem("Emerald");
                StationClock clock = field(gui, "stationClock", StationClock.class);
                long now = System.currentTimeMillis();
                clock.message(StationClock.ARRIVAL, now - 600_000);
                clock.message("Game over.  Winners: Cithara, Xioch, Jice, Kriosx.", now - 400_000);
                clock.message("4 o' 4 still standin'! Plunder the lair!", now - 399_000);
                clock.message(BaronClockTest.OPEN, now - 102_000);
                clock.message("The Grizzled Baron has beaten Kriosx!", now - 7000);
                clock.message(BaronClockTest.END, now - 1000);
                var report = new DRGroupData(); report.setActivity(RecordChecker.DEN);
                report.put(RecordChecker.HAUL, "Cithara", "Frenetic", new int[]{0, 6, 3}, 9);
                report.put(RecordChecker.HAUL, "Xioch", "Frenetic", new int[]{0, 4, 3}, 7);
                report.put(RecordChecker.HAUL, "Jice", "Frenetic", new int[]{0, 3, 3}, 6);
                invoke(gui, "checkDrRecords", DRGroupData.class, report);
                invoke(gui, "finishRunRecords", long.class, now + 6000);
                var records = field(gui, "voyageRecords", VoyageRecords.class);
                var claims = VoyageRecords.parse(records.claimData());
                assertEquals(2, claims.stream().filter(r -> r.crewSize == 4).count());
                assertTrue(claims.stream().noneMatch(r -> r.crewSize == 3));
                assertTrue(claims.stream().filter(r -> r.crewSize > 0).allMatch(r -> r.pirates.size() == 3));
            });
        }
    }
}

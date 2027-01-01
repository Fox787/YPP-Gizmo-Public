package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import javax.swing.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import static main.java.general.GuiTestFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class ForageRecordReviewTest {
    @TempDir Path folder;

    private VoyageRecords records(String voyage, int benchmark) throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int crew : new int[]{0, 2})
            for (String kind : new String[]{"chests", "score", "drChests", "drScore", "drNav", "thChests"}) {
                if (json.length() > 1) json.append(',');
                json.append(String.format("{\"voyage\":\"%s\",\"ocean\":\"emerald\",\"crewSize\":%d,\"kind\":\"%s\",\"value\":%d}",
                        voyage, crew, kind, benchmark));
            }
        Files.writeString(folder.resolve(VoyageRecords.RECORDS), json.append(']').toString());
        return new VoyageRecords(folder);
    }

    @ParameterizedTest
    @CsvSource({"Den,woodhallow,DC,1", "CI,cursedIsles,CC,1", "Den,woodhallow,DC,0", "CI,cursedIsles,CC,0"})
    void anyTopTierOnlyForagerWarnsCrewAndIndividualAlertsIncludingDeferredRecords(
            String activity, String voyage, String chest, int benchmark) throws Exception {
        records(voyage, benchmark);
        String prefix = "Check " + chest + " Only: ";
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            fixture.prefs.putBoolean("autocopy", false);
            fixture.prefs.putBoolean("autoscan", false);
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open(text -> { });
                field(gui, "comboBoxScanOcean", JComboBox.class).setSelectedItem("Emerald");
                DRGroupData report = new DRGroupData();
                report.setActivity(activity);
                report.put("Foraging", "Alice", "Incredible", new int[]{0, 0, 4}, 12);
                report.put("Foraging", "Bob", "Incredible", new int[]{1, 1, 3}, 12);
                invoke(gui, "checkDrRecords", DRGroupData.class, report);
                var runs = field(gui, "runRecordAlerts", Map.class);
                if (benchmark == 0) {
                    for (Object value : runs.values())
                        invoke(gui, "printRecordLines", List.class, ((RunRecordAlerts) value).finish());
                }
                JTextArea output = field(gui, "textAreaOutput", JTextArea.class);
                List<String> alerts = output.getText().lines().filter(line -> line.contains(" record for ")).toList();
                assertFalse(alerts.isEmpty(), output.getText());
                assertTrue(alerts.stream().allMatch(line -> line.startsWith(prefix)), output.getText());
                assertTrue(alerts.stream().anyMatch(line -> line.contains("Bob")), "another pirate's claim also needs review");
                VoyageRecords records = field(gui, "voyageRecords", VoyageRecords.class);
                assertTrue(records.claimMessage().contains(prefix));
                String before = output.getText();
                invoke(gui, "checkDrRecords", DRGroupData.class, report);
                assertEquals(before, output.getText(), "review alerts still suppress rescans");
            });
            VoyageRecords restored = new VoyageRecords(folder);
            assertTrue(restored.claimMessage().contains(prefix));
            assertTrue(restored.claimData().contains("\"recordReview\":\"" + prefix.trim() + "\""));
        }
    }

    @Test
    void mixedAndZeroLootStayUnflaggedAndOtherStationsAreUnaffected() throws Exception {
        VoyageRecords records = records("woodhallow", 1);
        for (int[] loot : new int[][]{{4, 1, 0}, {4, 0, 1}, {0, 0, 0}}) {
            String line = records.compare("woodhallow", "emerald", 2, "drScore", 20,
                    "2026-12-22T12:00", List.of("Alice", "Bob"), loot,
                    Map.of("Alice", loot, "Bob", new int[3]));
            assertFalse(line.startsWith("Check"));
        }
        for (String kind : new String[]{"drNav", "thChests"}) {
            String line = records.compare("woodhallow", "emerald", 0, kind, 5,
                    "2026-12-22T12:00", List.of("Alice"), new int[]{5, 0, 0});
            assertFalse(line.startsWith("Check"));
        }
        String lair = records.compare("vampireLairs", "emerald", 0, "drChests", 5,
                "2026-12-22T12:00", List.of("Alice"), new int[]{5, 0, 0});
        assertFalse(lair.startsWith("Check"));
    }

    @Test
    void laterReviewEvidencePreservesSavedContributions() throws Exception {
        VoyageRecords records = records("woodhallow", 1);
        var pirates = List.of("Alice", "Bob");
        int[] loot = {7, 1, 1};
        records.compare("woodhallow", "emerald", 2, "chests", 7, "2026-12-22T12:00", pirates, loot,
                Map.of("Alice", new int[]{4, 1, 1}, "Bob", new int[]{3, 0, 0}));
        // A later aggregate check has no individual shares and cannot independently spot DC only.
        records.compare("woodhallow", "emerald", 2, "chests", 7, "2026-12-22T12:00", pirates, loot);
        assertTrue(records.claimData().contains("\"pirateScores\":[4,3]"));
        assertTrue(records.claimMessage().contains("Check DC Only:"));
        assertEquals(1, records.pendingClaims().size());
    }

    @Test
    void entryTotalsRememberEarlierForagesAndCorrectedScansReplaceTheirEvidence() throws Exception {
        VoyageRecords records = records("woodhallow", 1);
        RunRecordAlerts alerts = new RunRecordAlerts(records, new RunRecordAlerts.Run("woodhallow", "emerald", 10));
        StationClock.Period first = new StationClock.Period(), second = new StationClock.Period();
        first.start = 20; first.end = 30;
        second.start = 40; second.end = 50;
        alerts.denForage(first, Map.of("Alice", new int[]{4, 0, 0}));
        alerts.denForage(second, Map.of("Alice", new int[]{3, 1, 1}));
        ChatLog.Run entry = new ChatLog.Run();
        entry.voyage = "woodhallow";
        entry.pirates.addAll(List.of("Alice", "Bob"));
        entry.crewSize = 2;
        entry.arrivedAt = LocalDateTime.of(2026, 12, 22, 12, 0);
        assertTrue(alerts.denEntryRecords(entry).stream().filter(line -> !line.isEmpty())
                .allMatch(line -> line.startsWith("Check DC Only: ")));
        alerts.denForage(first, Map.of("Alice", new int[]{4, 1, 0}));
        assertFalse(alerts.needsForageReview());
        assertTrue(alerts.denEntryRecords(entry).stream().noneMatch(line -> line.startsWith("Check")));
    }

    @ParameterizedTest
    @CsvSource({"woodhallow", "cursedIsles"})
    void savedReportsKeepEarlierTopTierOnlyEvidenceWhenEntryTotalsAreMixed(String voyage) throws Exception {
        Path file = folder.resolve("run.jsonl");
        Files.writeString(file, """
                {"voyage":"%s","scanned_at":"2026-12-22T12:01","rows":[{"station":"Foraging","pirate":"Alice","tokens":[0,0,4]}]}
                {"voyage":"%s","scanned_at":"2026-12-22T12:02","rows":[{"station":"Foraging","pirate":"Alice","tokens":[1,1,3]}]}
                """.formatted(voyage, voyage));
        ChatLog.Run entry = new ChatLog.Run();
        entry.voyage = voyage;
        entry.arrivedAt = LocalDateTime.of(2026, 12, 22, 12, 0);
        System.arraycopy(new int[]{7, 1, 1}, 0, entry.tiers, 0, 3);
        var evidence = RunLog.lootEvidence(List.of(file), entry, entry.arrivedAt.plusMinutes(3));
        assertArrayEquals(new int[]{7, 1, 1}, evidence.shares().get("Alice"));
        assertTrue(evidence.topTierOnly());
        // Unknown/missing cargo must not hide observed evidence from a partial set of reports.
        entry.tiers[0]++;
        assertTrue(RunLog.lootEvidence(List.of(file), entry, entry.arrivedAt.plusMinutes(3)).topTierOnly());
    }

    private static void invoke(DRGizmoGUI gui, String name, Class<?> type, Object value) {
        try {
            var method = DRGizmoGUI.class.getDeclaredMethod(name, type);
            method.setAccessible(true);
            method.invoke(gui, value);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
}

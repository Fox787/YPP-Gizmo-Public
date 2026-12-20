package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;

import static main.java.general.GuiTestFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class RunAveragesGuiTest {
    @TempDir Path folder;

    @Test
    void woodhallowButtonCopiesWeightedRatesFromSavedTimings() throws Exception {
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            fixture.prefs.putBoolean("autoscan", false);
            fixture.prefs.putBoolean("autocopy", true);
            Path file = folder.resolve("latest-run.jsonl");
            DRGroupData report = new DRGroupData();
            report.put("Foraging", "Alice", "Swift", new int[]{1, 2, 3}, 999);
            ActivityTracker.Period period = RunLog.untimedPeriod(report, 1000);
            period.rows.get(0).ms = 120_000;
            Files.writeString(file, RunLog.toJson(period, "Observer", "Emerald", file, "woodhallow") + "\n");
            fixture.prefs.put("runlog.current", file.toString());
            var copied = new ArrayList<String>();
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open(copied::add);
                field(gui, "formattedTextFieldSmallChest", JFormattedTextField.class).setValue(2);
                field(gui, "formattedTextFieldMediumChest", JFormattedTextField.class).setValue(3);
                field(gui, "formattedTextFieldLargeChest", JFormattedTextField.class).setValue(4);
                field(gui, "buttonOutputAvg", JButton.class).doClick();
                assertEquals(1, copied.size());
                assertTrue(copied.get(0).contains("Foraging score/min (1 DR):" + System.lineSeparator() + "Alice 10.00"));
            });
        }
    }

    @Test
    void buttonUsesSavedRunWithEmptyOrUnrelatedHistoryAndCurrentStationWeights() throws Exception {
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            fixture.prefs.putBoolean("autoscan", false);
            fixture.prefs.putBoolean("autocopy", true);
            DRGroupData report = new DRGroupData();
            report.put("Foraging", "Alice", "Swift", new int[]{1, 2, 3}, 999);
            report.put("Treasure Haul", "Alice", "", new int[]{4, 5, 6}, 999);
            report.put("Carpentry", "Alice", "", new int[]{1, 2, 3}, 999);
            report.put("Navigating", "Alice", "", new int[]{1, 2, 3}, 999);
            Path file = folder.resolve("latest-run.jsonl");
            Files.writeString(file, RunLog.toJson(RunLog.untimedPeriod(report, 1000), "Observer", "Emerald", file, "vampireLairs") + "\n");
            fixture.prefs.put("runlog.current", file.toString());
            var copied = new ArrayList<String>();

            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open(copied::add);
                // Clear saved history, then replace it with unrelated data. Neither changes the average.
                DefaultMutableTreeNode root = field(gui, "drTreeRootNode", DefaultMutableTreeNode.class);
                root.removeAllChildren();
                field(gui, "formattedTextFieldSmallChest", JFormattedTextField.class).setValue(2);
                field(gui, "formattedTextFieldMediumChest", JFormattedTextField.class).setValue(3);
                field(gui, "formattedTextFieldLargeChest", JFormattedTextField.class).setValue(4);
                Map<?, ?> weights = field(gui, "stationWeightFields", Map.class);
                ((JFormattedTextField) weights.get("navsingle")).setValue(4);
                ((JFormattedTextField) weights.get("navdouble")).setValue(5);
                ((JFormattedTextField) weights.get("navtriple")).setValue(6);
                ((JFormattedTextField) weights.get("carpslipshod")).setValue(-2);
                ((JFormattedTextField) weights.get("carpcreaky")).setValue(3);
                ((JFormattedTextField) weights.get("carpproof")).setValue(5);
                JButton button = field(gui, "buttonOutputAvg", JButton.class);
                button.doClick();
                assertEquals(1, copied.size());
                String average = copied.get(0);
                assertTrue(average.contains("Foraging (1 DR):" + System.lineSeparator() + "Alice 20.00"));
                assertTrue(average.contains("Treasure Haul (1 DR):" + System.lineSeparator() + "Alice 15.00"));
                assertTrue(average.contains("Carpentry (1 DR):" + System.lineSeparator() + "Alice 19.00"));
                assertTrue(average.contains("Dnav (1 DR):" + System.lineSeparator() + "Alice 32.00"));
                root.add(new DefaultMutableTreeNode("unrelated history"));
                button.doClick();
                assertEquals(average, copied.get(1));
                assertTrue(field(gui, "textAreaOutput", JTextArea.class).getText().contains(average));
            });
            Files.delete(file);
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = field(fixture, "gui", DRGizmoGUI.class);
                field(gui, "buttonOutputAvg", JButton.class).doClick();
                assertEquals(2, copied.size(), "missing run never falls back to the DR tree");
                assertTrue(field(gui, "textAreaOutput", JTextArea.class).getText()
                        .contains("No saved duty reports for the last run."));
            });
        }
    }
}

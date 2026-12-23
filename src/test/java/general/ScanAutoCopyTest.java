package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static main.java.general.GuiTestFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class ScanAutoCopyTest {
    @TempDir Path folder;

    @Test
    void scanCopiesTheFirstVesselMessageEvenWhenRecordCheckingFails() throws Exception {
        try (GuiTestFixture fixture = fixture()) {
            var copied = new ArrayList<String>();
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open(copied::add);
                field(gui, "profileSelector", main.java.prefobj.RadioButtonProfileSelector.class)
                    .selectForActivity(RecordChecker.DEN);
                field(gui, "comboBoxScanOcean", JComboBox.class).setSelectedItem("Emerald");
                field(gui, "checkBoxBrokenRecordAlert", JCheckBox.class).setSelected(true);
                field(gui, "checkBoxCopyScanToVessel", JCheckBox.class).setSelected(true);
                VoyageRecords records = field(gui, "voyageRecords", VoyageRecords.class);
                try {
                    var owner = DRGizmoGUI.class.getDeclaredField("voyageRecords");
                    owner.setAccessible(true);
                    owner.set(gui, null); // Simulate a failure in the optional record check.
                    try { process(gui); } finally { owner.set(gui, records); }
                } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                assertEquals(List.of("/ve Forage\nAlice 14 (-)"), copied);
                String output = field(gui, "textAreaOutput", JTextArea.class).getText();
                assertTrue(output.contains("Alice"));
                assertFalse(output.contains("Copied to clipboard."));
                assertTrue(output.contains("Record check failed:"));
            });
        }
    }

    @Test
    void busyInitialCopyIsReportedOnceAndRetriedWithoutLosingTheResult() throws Exception {
        retriesInitialCopy(new IllegalStateException("busy"), "Clipboard is busy; auto-copy will retry.");
    }

    @Test
    void otherClipboardErrorsAreVisibleAndDoNotAbortTheScan() throws Exception {
        retriesInitialCopy(new SecurityException("unavailable"), "Auto-copy failed:");
    }

    private void retriesInitialCopy(RuntimeException failure, String expectedMessage) throws Exception {
        try (GuiTestFixture fixture = fixture()) {
            var attempts = new AtomicInteger();
            var copied = new ArrayList<String>();
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open(text -> {
                    if (attempts.incrementAndGet() <= 2) throw failure;
                    copied.add(text);
                });
                field(gui, "checkBoxBrokenRecordAlert", JCheckBox.class).setSelected(false);
                field(gui, "checkBoxCopyScanToVessel", JCheckBox.class).setSelected(false);
                process(gui);
                invoke(gui, "checkSent");
                JTextArea output = field(gui, "textAreaOutput", JTextArea.class);
                assertTrue(output.getText().contains("Alice"));
                assertEquals(1, output.getText().lines().filter(line -> line.startsWith(expectedMessage)).count());
                assertTrue(copied.isEmpty());
                assertTrue(field(gui, "reportClipboard", ReportClipboard.class).hasPending());
                invoke(gui, "checkSent");
                assertEquals(1, copied.size());
                assertTrue(copied.get(0).contains("Alice"));
                assertFalse(field(gui, "reportClipboard", ReportClipboard.class).hasPending());
                assertFalse(output.getText().contains("Copied to clipboard."));
            });
        }
    }

    private GuiTestFixture fixture() {
        GuiTestFixture fixture = new GuiTestFixture(folder);
        fixture.prefs.putBoolean("autocopy", true);
        fixture.prefs.putBoolean("autoscan", false);
        fixture.prefs.putBoolean("scoreperminute", false);
        return fixture;
    }

    private static void process(DRGizmoGUI gui) {
        DRGroupData report = new DRGroupData();
        report.setActivity(RecordChecker.DEN);
        report.put("Foraging", "Alice", "Swift", new int[]{1, 2, 3}, 14);
        try {
            var method = DRGizmoGUI.class.getDeclaredMethod("processDutyReport", DRGroupData.class);
            method.setAccessible(true);
            method.invoke(gui, report);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void invoke(DRGizmoGUI gui, String name) {
        try {
            var method = DRGizmoGUI.class.getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(gui);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
}

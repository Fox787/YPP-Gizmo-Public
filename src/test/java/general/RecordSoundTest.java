package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static main.java.general.GuiTestFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class RecordSoundTest {
    @TempDir Path folder;

    @Test
    void soundsOncePerBatchAndKeepsTiesRepeatsAndDisabledAlertsQuiet() throws Exception {
        Files.writeString(folder.resolve(VoyageRecords.RECORDS), """
                [{"voyage":"woodhallow","ocean":"emerald","kind":"chests","crewSize":2,"value":1},
                 {"voyage":"woodhallow","ocean":"emerald","kind":"score","crewSize":2,"value":1}]
                """);
        try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
            var played = new ArrayList<String>();
            SwingUtilities.invokeAndWait(() -> {
                DRGizmoGUI gui = fixture.open(text -> { }, played::add);
                VoyageRecords records = field(gui, "voyageRecords", VoyageRecords.class);
                JTextArea output = field(gui, "textAreaOutput", JTextArea.class);
                JCheckBox sound = field(gui, "checkBoxRecordSound", JCheckBox.class);
                assertTrue(sound.isSelected(), "enabled by default");
                String first = compare(records, "chests", 4);
                String score = compare(records, "score", 12);
                print(gui, List.of(first, score, ""));
                assertEquals(List.of(Sounds.RECORD), played, "review caveats must not suppress audio");
                assertTrue(output.getText().contains("Check DC Only: We beat"));
                print(gui, List.of(first, score));
                print(gui, List.of(compare(records, "chests", 1)));
                assertEquals(1, played.size(), "rescans and ties are silent");
                sound.doClick();
                assertFalse(fixture.prefs.getBoolean(DRGizmoGUI.RECORDSOUND, true));
                print(gui, List.of(compare(records, "chests", 5)));
                assertTrue(output.getText().contains("5 (beats 1)"), "mute preserves the text alert");
                assertEquals(1, played.size());
                invoke(gui, "loadSettings");
                assertFalse(sound.isSelected(), "the shared setting reloads");
                field(gui, "profileSelector", main.java.prefobj.RadioButtonProfileSelector.class).selectForActivity("Den");
                assertFalse(sound.isSelected(), "switching profiles preserves mute");
                sound.doClick();
                JCheckBox alerts = field(gui, "checkBoxBrokenRecordAlert", JCheckBox.class);
                alerts.doClick();
                assertFalse(sound.isEnabled());
                assertTrue(sound.isSelected(), "disabling alerts preserves the sound preference");
                print(gui, List.of(compare(records, "chests", 6)));
                assertEquals(1, played.size());
                alerts.doClick();
                assertTrue(sound.isEnabled());
                print(gui, List.of(compare(records, "chests", 7)));
                assertEquals(2, played.size());
            });
        }
    }

    @Test
    void bundledChimeIsPlayablePcmAndUsesExistingVolumeScaling() throws Exception {
        byte[] normal = Sounds.scaled(Sounds.RECORD, 100);
        byte[] muted = Sounds.scaled(Sounds.RECORD, 0);
        assertNotNull(normal);
        try (var input = javax.sound.sampled.AudioSystem.getAudioInputStream(new java.io.ByteArrayInputStream(normal));
             var silent = javax.sound.sampled.AudioSystem.getAudioInputStream(new java.io.ByteArrayInputStream(muted))) {
            assertEquals(16, input.getFormat().getSampleSizeInBits());
            double seconds = input.getFrameLength() / input.getFormat().getFrameRate();
            assertTrue(seconds > 0.5 && seconds < 1.0);
            byte[] samples = input.readAllBytes();
            assertFalse(java.util.Arrays.equals(samples, new byte[samples.length]));
            assertArrayEquals(new byte[samples.length], silent.readAllBytes());
        }
    }

    private static String compare(VoyageRecords records, String kind, int value) {
        return records.compare("woodhallow", "emerald", 2, kind, value, "2026-12-22T12:00",
                List.of("Alice", "Bob"), new int[]{value, 0, 0});
    }

    private static void print(DRGizmoGUI gui, List<String> lines) {
        try {
            var method = DRGizmoGUI.class.getDeclaredMethod("printRecordLines", List.class);
            method.setAccessible(true);
            method.invoke(gui, lines);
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

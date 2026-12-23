package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.swing.*;
import java.nio.file.Path;
import java.util.ArrayList;
import static main.java.general.GuiTestFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class ForestTimingGuiTest {
	@Test void deferredWarningAppearsWithDebugOffWithoutScanningOrCopying(@TempDir Path folder) throws Exception {
		try (GuiTestFixture fixture = new GuiTestFixture(folder)) {
			fixture.prefs.putBoolean("scoreperminute", true);
			fixture.prefs.putBoolean("autoscan", false);
			fixture.prefs.putBoolean("debug", false);
			var copied = new ArrayList<String>();
			SwingUtilities.invokeAndWait(() -> {
				DRGizmoGUI gui = fixture.open(copied::add);
				ActivityTracker tracker = field(gui, "activityTracker", ActivityTracker.class);
				tracker.stop();
				tracker.trackSceneFrom(99_000);
				StationClock clock = field(gui, "stationClock", StationClock.class);
				clock.message("8 o' 8 still standin'! To yer stations!", 100_000);
				clock.message("The wolf-kin gather! 30 seconds!", 190_000);
				JTextArea output = field(gui, "textAreaOutput", JTextArea.class);
				tracker.poll(100_000);
				tracker.poll(219_750);
				assertFalse(output.getText().contains("Forage/Dnav round ended:"));
				tracker.poll(220_000);
				tracker.poll(220_250);
				assertEquals(1, output.getText().lines().filter(line -> line.contains("Forage/Dnav round ended:")).count());
				assertTrue(output.getText().contains("Scene could not be read"));
				assertTrue(copied.isEmpty());
			});
		}
	}
}

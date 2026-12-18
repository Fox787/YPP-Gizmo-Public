package main.java.general;

import java.awt.*;
import java.util.UUID;
import java.util.prefs.Preferences;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TimerBarLayoutTest {
	@Test
	void plankWarningCannotOverlapCrewDetailsAtNarrowWidths() throws Exception {
		var prefs = Preferences.userRoot().node("gizmo-timer-layout-" + UUID.randomUUID());
		try {
			SwingUtilities.invokeAndWait(() -> {
				var clock = new StationClock();
				var tools = new WoodhallowTools(null, new JTabbedPane(), prefs, clock, new ActivityTracker(null, clock),
						new JPanel(), new JPanel(), new JPanel());
				JPanel bar = GuiTestFixture.field(tools, "forageBar", JPanel.class);
				JLabel main = GuiTestFixture.field(tools, "labelForage", JLabel.class);
				JLabel detail = GuiTestFixture.field(tools, "labelForageDetail", JLabel.class);
				try {
					var forage = WoodhallowTools.class.getDeclaredMethod("updateForageBar", long.class, boolean.class,
							boolean.class, boolean.class, String.class, MercPlank.class, int.class);
					forage.setAccessible(true);
					var rumble = WoodhallowTools.class.getDeclaredMethod("updateTimerBar", boolean.class);
					rumble.setAccessible(true);
					for (int width : new int[]{140, 180, 220, 250, 300, 400, 600}) {
						forage.invoke(tools, -1L, false, false, true, "Plank 12 mercs!", new MercPlank(), 12);
						bar.setSize(width, bar.getPreferredSize().height);
						bar.doLayout();
						assertFalse(main.getBounds().intersects(detail.getBounds()), "overlap at " + width);
						assertTrue(main.getY() + main.getHeight() <= detail.getY());
						assertEquals(width - 12, main.getWidth());
						// Return through rumble and forage before the next plank alert.
						rumble.invoke(tools, true);
						rumble.invoke(tools, false);
						forage.invoke(tools, 60_000L, false, true, false, "", new MercPlank(), 0);
						bar.setSize(width, bar.getPreferredSize().height);
						bar.doLayout();
						assertFalse(main.getBounds().intersects(detail.getBounds()));
					}
				} catch (ReflectiveOperationException error) { throw new AssertionError(error); }
			});
		} finally { prefs.removeNode(); }
	}
}

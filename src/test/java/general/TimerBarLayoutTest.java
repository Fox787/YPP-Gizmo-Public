package main.java.general;

import java.awt.*;
import java.util.UUID;
import java.util.prefs.Preferences;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TimerBarLayoutTest {
	@Test
	void roundLabelsFollowFraysStationsAndBaronBoutsWithoutBreakingRumbleHtml() throws Exception {
		var prefs = Preferences.userRoot().node("gizmo-round-labels-" + UUID.randomUUID());
		try {
			SwingUtilities.invokeAndWait(() -> {
				prefs.put("timerplace", WoodhallowTools.TIMERS_BOTH);
				prefs.putBoolean("rumbleboard", false);
				var clock = new StationClock();
				var tools = new WoodhallowTools(null, new JTabbedPane(), prefs, clock, new ActivityTracker(null, clock),
						new JPanel(), new JPanel(), new JPanel());
				tools.forageBar();
				var local = GuiTestFixture.field(tools, "rumbleClock", RumbleClock.class);
				var round = GuiTestFixture.field(tools, "scanRound", JLabel.class);
				var shorthand = GuiTestFixture.field(tools, "scanShorthand", JLabel.class);
				var status = GuiTestFixture.field(tools, "baronStatus", JLabel.class);
				try {
					var rumble = WoodhallowTools.class.getDeclaredMethod("updateRumble", long.class);
					rumble.setAccessible(true);
					var dnav = WoodhallowTools.class.getDeclaredMethod("updateDnav", long.class);
					dnav.setAccessible(true);
					clock.message(StationClock.ARRIVAL, 1_000);
					local.feed("Reporting ready data.BoxingObject:1(Jice, Wolf):0.", 2_000);
					rumble.invoke(tools, 6_000L);
					assertEquals("Fray 1", status.getText());
					assertEquals("R1", round.getText());
					assertEquals("0:04", GuiTestFixture.field(tools, "scanTimer", JLabel.class).getText());
					assertEquals(RumbleBoard.instaShorthandStacked(0, false), shorthand.getText());
					assertNotNull(shorthand.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey),
							"the rumble shorthand must remain a rendered HTML label");
					var row = new JPanel(); row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
					row.add(new JButton("Scan")); tools.addToScanRow(row);
					java.util.Set<Integer> heights = new java.util.HashSet<>();
					for (int width : new int[]{220, 280, 393, 220, 393}) {
						row.setSize(width, 30);
						rumble.invoke(tools, 6_000L);
						row.doLayout();
						row.invalidate();
						heights.add(row.getPreferredSize().height);
						assertTrue(shorthand.getPreferredSize().height <= row.getPreferredSize().height,
								"wrapped shorthand fits the row at " + width);
						assertFalse(round.getBounds().intersects(shorthand.getBounds()), "round overlaps shorthand at " + width);
						assertTrue(round.getWidth() >= round.getPreferredSize().width, "round clipped at " + width);
						assertTrue(shorthand.getX() + shorthand.getWidth() <= width, "shorthand clipped at " + width);
					}
					// Squeezed and painted (as the game does every tick), the stacked shorthand keeps its size and the row its height.
					row.setSize(393, 30); row.doLayout(); row.invalidate();
					int steady = row.getPreferredSize().height;
					java.awt.Dimension before = shorthand.getPreferredSize();
					var image = new java.awt.image.BufferedImage(400, 80, java.awt.image.BufferedImage.TYPE_INT_ARGB);
					for (int squeeze : new int[]{10, 0, 10}) {
						shorthand.setSize(before.width - squeeze, before.height);
						shorthand.paint(image.getGraphics());
						assertEquals(before, shorthand.getPreferredSize(), "the stacked shorthand doesn't rewrap");
						row.invalidate();
						assertEquals(steady, row.getPreferredSize().height, "the Scan row keeps its height");
					}
					assertEquals(1, heights.size(), "the Scan row keeps one height as the shorthand wraps: " + heights);
					assertTrue(round.getX() < GuiTestFixture.field(tools, "scanTimer", JLabel.class).getX(),
							"Scan, then the round, then the timer");

					clock.message("6 o' 6 still standin'! To yer stations!", 10_000);
					local.feed("Popped [replaced=class com.threerings.piracy.puzzle.boxing.client.a]", 10_000);
					dnav.invoke(tools, 11_000L);
					rumble.invoke(tools, 11_000L);
					assertEquals("Fray 1", status.getText());
					assertEquals("R1", round.getText(), "stations stay on the fray just completed");
					clock.message("Beware! More wolf-kin approach!", 20_000);
					local.feed("Reporting ready data.BoxingObject:2(Jice, Wolf):0.", 20_000);
					dnav.invoke(tools, 21_000L);
					rumble.invoke(tools, 21_000L);
					assertEquals("Fray 2", status.getText());
					assertEquals("R2", round.getText());
					assertNotNull(shorthand.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey));

					clock.message(BaronClockTest.OPEN, 30_000);
					rumble.invoke(tools, 40_000L);
					assertEquals("TH 1", round.getText());
					clock.message(BaronClockTest.TIRED, 60_000);
					rumble.invoke(tools, 61_000L);
					assertEquals("TH 1", round.getText(), "between-bout countdown belongs to the finished bout");
					clock.message("Grizzled Baron says, \"Other! Step up an' face me!\"", 84_000);
					rumble.invoke(tools, 85_000L);
					assertEquals("TH 2", round.getText());
					GuiTestFixture.field(tools, "comboTimerPlace", JComboBox.class).setSelectedItem(WoodhallowTools.TIMERS_TOP);
					rumble.invoke(tools, 86_000L);
					assertEquals("", round.getText());
					GuiTestFixture.field(tools, "comboTimerPlace", JComboBox.class).setSelectedItem(WoodhallowTools.TIMERS_BOTH);
					clock.message(BaronClockTest.END, 90_000);
					rumble.invoke(tools, 91_000L);
					assertEquals("", round.getText(), "clear the round when leaving Woodhallow");
				} catch (ReflectiveOperationException error) { throw new AssertionError(error); }
			});
		} finally { prefs.removeNode(); }
	}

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

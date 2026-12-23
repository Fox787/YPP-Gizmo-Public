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
					assertEquals(RumbleBoard.denShorthand(0, false, false), shorthand.getText(), "no reds: the white insta");
					assertNotNull(shorthand.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey),
							"the white insta must remain a rendered HTML label");
					var row = new JPanel(); row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
					row.add(new JButton("Scan")); tools.addToScanRow(row);
					for (int width : new int[]{220, 280, 393}) {
						row.setSize(width, 30);
						rumble.invoke(tools, 6_000L);
						row.doLayout();
						assertFalse(round.getBounds().intersects(shorthand.getBounds()), "round overlaps shorthand at " + width);
						assertTrue(round.getWidth() >= round.getPreferredSize().width, "round clipped at " + width);
						assertTrue(shorthand.getX() + shorthand.getWidth() <= width, "shorthand clipped at " + width);
					}
					assertTrue(round.getX() < GuiTestFixture.field(tools, "scanTimer", JLabel.class).getX(),
							"Scan, then the round, then the timer");
					// Reds up: the yellow range; once both are down, the white insta again.
					clock.message("Transformation! 2 werewolves have transformed!", 7_000);
					rumble.invoke(tools, 7_000L);
					assertEquals("(15-16)", shorthand.getText(), "reds up: the yellow range");
					assertEquals("(15-16)", GuiTestFixture.field(tools, "labelRumbleShorthand", JLabel.class).getText(),
							"the timer bar above the tabs follows the same rule");
					clock.message("Dread Fang is eliminated!", 8_000);
					rumble.invoke(tools, 8_000L);
					assertEquals("(15-16)", shorthand.getText(), "one red still up");
					clock.message("Rabid Maw is eliminated!", 9_000);
					rumble.invoke(tools, 9_000L);
					assertEquals(RumbleBoard.denShorthand(0, true, false), shorthand.getText(), "reds down: the white insta");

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
	void afterTheSixthFraysStationsTheRowGoesStraightToThNotR7() throws Exception {
		var prefs = Preferences.userRoot().node("gizmo-timer-layout-" + UUID.randomUUID());
		try {
			prefs.put("timerplace", WoodhallowTools.TIMERS_BOTH);
			SwingUtilities.invokeAndWait(() -> {
				var clock = new StationClock();
				var tools = new WoodhallowTools(null, new JTabbedPane(), prefs, clock, new ActivityTracker(null, clock),
						new JPanel(), new JPanel(), new JPanel());
				tools.forageBar();
				var round = GuiTestFixture.field(tools, "scanRound", JLabel.class);
				var status = GuiTestFixture.field(tools, "baronStatus", JLabel.class);
				try {
					var rumble = WoodhallowTools.class.getDeclaredMethod("updateRumble", long.class);
					rumble.setAccessible(true);
					var dnav = WoodhallowTools.class.getDeclaredMethod("updateDnav", long.class);
					dnav.setAccessible(true);
					clock.message(StationClock.ARRIVAL, 1_000);
					long t = 10_000;
					for (int fray = 1; fray <= WoodhallowTools.DEN_FRAYS; fray++, t += 600_000) {
						if (fray > 1) clock.message("Beware! More wolf-kin approach!", t - 60_000);
						clock.message("6 o' 6 still standin'! To yer stations!", t);
						dnav.invoke(tools, t + 1_000);
						rumble.invoke(tools, t + 1_000);
						assertEquals("R" + fray, round.getText(), "stations of fray " + fray);
					}
					long after = t - 600_000 + 400_000;   // the sixth fray's 5:00 stations are over
					dnav.invoke(tools, after);
					rumble.invoke(tools, after);
					assertEquals("TH 1", round.getText(), "no R7 before the Baron is detected");
					assertEquals("Baron round 1 · Starting", status.getText());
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

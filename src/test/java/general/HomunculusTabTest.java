package main.java.general;

import java.util.UUID;
import java.util.prefs.Preferences;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HomunculusTabTest {
	private static final String SWORD = "Reporting ready data.SwordObject:12(Alice, Malevolent Cultist, Roused Homunculus):0.";

	@Test
	void confirmedHomsOpenTheirOwnTabAndReturnToTheUsersTab() throws Exception {
		Preferences prefs = Preferences.userRoot().node("gizmo-homs-test-" + UUID.randomUUID());
		int previousVolume = Sounds.volume();
		try {
			prefs.putBoolean("planksound", false);
			prefs.putBoolean("rumblesound", false);
			prefs.putInt("soundvolume", 0);
			SwingUtilities.invokeAndWait(() -> {
				var tabs = new JTabbedPane();
				var output = new JPanel();
				var options = new JPanel();
				tabs.addTab("Output", output);
				tabs.addTab("Options", options);
				var station = new StationClock();
				var tools = new WoodhallowTools(null, tabs, prefs, station, new ActivityTracker(null, station),
						new JPanel(), new JPanel(), new JPanel());
				tools.setActivity(RecordChecker.CI);
				RumbleClock clock = field(tools, "rumbleClock", RumbleClock.class);
				HomunculusCounter counter = field(tools, "homunculi", HomunculusCounter.class);
				JPanel homsTab = field(tools, "panelHomunculi", JPanel.class);
				JComponent timerBar = tools.forageBar();
				assertFalse(SwingUtilities.isDescendingFrom(counter, timerBar));
				clock.ciSwordfight().chat("Malevolent Cultist shouts, \"G'laroth!\"");
				tick(tools);
				assertEquals(-1, tabs.indexOfTab("Homs"), "shouts must not open a preview tab");
				clock.feed(SWORD.replace(", Roused Homunculus", ""), 10_000);
				tick(tools);
				assertEquals(-1, tabs.indexOfTab("Homs"), "no homs, no tab");
				clock.feed(SWORD.replace(":12(", ":13("), 10_000);
				tick(tools);
				assertSame(homsTab, tabs.getSelectedComponent());
				assertTrue(counter.isVisible());
				counter.adjust(0, 3);
				tick(tools);
				assertEquals(3, counter.totals().get("Blue"));
				tabs.setSelectedComponent(options);
				tick(tools);
				assertSame(options, tabs.getSelectedComponent(), "don't repeatedly force the Homs tab");
				clock.ciSwordfight().chat("Game over. Winners: Alice.");
				tick(tools);
				assertEquals(-1, tabs.indexOfTab("Homs"));
				assertSame(options, tabs.getSelectedComponent());
				clock.feed("Reporting ready data.BoxingObject:14(Alice, Enlightened One):0.", 10_000);
				tick(tools);
				assertEquals("Rumble", tabs.getTitleAt(tabs.getSelectedIndex()));
				clock.feed(SWORD.replace(":12(", ":15("), 10_000);
				tick(tools);
				assertSame(homsTab, tabs.getSelectedComponent());
				assertEquals(-1, tabs.indexOfTab("Rumble"));
				assertEquals(0, counter.totals().get("Blue"), "new fights start with fresh counts");
				clock.ciSwordfight().chat("Game over. Winners: Alice.");
				tick(tools);
				assertSame(options, tabs.getSelectedComponent(), "restore the user tab from before Rumble and Homs");
			});
		} finally {
			Sounds.setVolume(previousVolume);
			prefs.removeNode();
		}
	}

	@Test
	void bottomShowsTheCounterAboveTheScanRowAndDisabledShowsNothing() throws Exception {
		for (String place : new String[]{WoodhallowTools.HOMS_BOTTOM, WoodhallowTools.HOMS_OFF}) {
			Preferences prefs = Preferences.userRoot().node("gizmo-homs-test-" + UUID.randomUUID());
			int previousVolume = Sounds.volume();
			try {
				prefs.putBoolean("planksound", false);
				prefs.putBoolean("rumblesound", false);
				prefs.putInt("soundvolume", 0);
				prefs.put("homsplace", place);
				SwingUtilities.invokeAndWait(() -> {
					var tabs = new JTabbedPane();
					var output = new JPanel();
					tabs.addTab("Output", output);
					var station = new StationClock();
					var tools = new WoodhallowTools(null, tabs, prefs, station, new ActivityTracker(null, station),
							new JPanel(), new JPanel(), new JPanel());
					tools.setActivity(RecordChecker.CI);
					JComponent bottom = tools.forecastPanel();
					RumbleClock clock = field(tools, "rumbleClock", RumbleClock.class);
					HomunculusCounter counter = field(tools, "homunculi", HomunculusCounter.class);
					clock.feed(SWORD, 10_000);
					tick(tools);
					assertEquals(-1, tabs.indexOfTab("Homs"), place + ": no Homs tab");
					assertSame(output, tabs.getSelectedComponent(), place + ": stay on Output");
					assertEquals(WoodhallowTools.HOMS_BOTTOM.equals(place), SwingUtilities.isDescendingFrom(counter, bottom),
							place + ": counter above the Scan row only for Bottom");
					clock.ciSwordfight().chat("Game over. Winners: Alice.");
					tick(tools);
					assertFalse(SwingUtilities.isDescendingFrom(counter, bottom), place + ": gone after the fight");
				});
			} finally {
				Sounds.setVolume(previousVolume);
				prefs.removeNode();
			}
		}
	}

	private static void tick(WoodhallowTools tools) {
		try {
			var method = WoodhallowTools.class.getDeclaredMethod("updateRumble", long.class);
			method.setAccessible(true);
			method.invoke(tools, 10_000L);
		} catch (ReflectiveOperationException error) { throw new AssertionError(error); }
	}

	private static <T> T field(Object owner, String name, Class<T> type) {
		try {
			var field = owner.getClass().getDeclaredField(name);
			field.setAccessible(true);
			return type.cast(field.get(owner));
		} catch (ReflectiveOperationException error) { throw new AssertionError(error); }
	}
}

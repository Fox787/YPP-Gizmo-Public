package main.java.general;

import org.junit.jupiter.api.Test;
import java.awt.Component;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import javax.swing.*;

import static org.junit.jupiter.api.Assertions.*;

class DnavTimingPanelTest {
	@Test
	void decimalTimesPersistWithoutRounding() throws Exception {
		withPrefs(prefs -> {
			DnavTimingPanel panel = new DnavTimingPanel(prefs);
			field(panel, "Triple, Starting seconds").setText("37.3");
			field(panel, "Triple, Consecutive seconds").setText("35.2");
			field(panel, "Cascade single, Consecutive seconds").setText("15.3");
			field(panel, "Booch time").setText("10.5");
			var reopened = new DnavTimingPanel(prefs).settings();
			assertEquals(37.3, reopened.starting().triple());
			assertEquals(35.2, reopened.consecutive().triple());
			assertEquals(15.3, reopened.consecutive().cascade());
			assertEquals(10.5, reopened.booch());
		});
	}

	@Test
	void invalidNonblankEntriesPreserveTheLastSavedTime() throws Exception {
		withPrefs(prefs -> {
			DnavTimingPanel panel = new DnavTimingPanel(prefs);
			JTextField triple = field(panel, "Triple, Starting seconds");
			triple.setText("37.3");
			try { triple.getDocument().insertString(triple.getText().length(), "oops", null); }
			catch (javax.swing.text.BadLocationException e) { throw new AssertionError(e); }
			assertEquals("37.3", prefs.get("dnavtriplesec", null));
			triple.setText("");
			assertEquals("", prefs.get("dnavtriplesec", null));
		});
	}

	@Test
	void decimalEditsSurviveSeparateJavaSessions() throws Exception {
		Preferences prefs = Preferences.userRoot().node("dnav-restart-test-" + UUID.randomUUID());
		try {
			for (String mode : new String[]{"write", "read"}) {
				Process child = new ProcessBuilder(java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString(),
						"-Djava.awt.headless=true", "-cp", System.getProperty("java.class.path"),
						RestartProbe.class.getName(), mode, prefs.absolutePath()).redirectErrorStream(true).start();
				if (!child.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) {
					child.destroyForcibly();
					fail("Timing " + mode + " session timed out");
				}
				assertEquals(0, child.exitValue(), new String(child.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
			}
		} finally { prefs.removeNode(); }
	}

	public static class RestartProbe {
		public static void main(String[] args) throws Exception {
			Preferences prefs = Preferences.userRoot().node(args[1]);
			SwingUtilities.invokeAndWait(() -> {
				DnavTimingPanel panel = new DnavTimingPanel(prefs);
				if (args[0].equals("write")) {
					field(panel, "Triple, Starting seconds").setText("37.3");
					field(panel, "Cascade single, Consecutive seconds").setText("15.3");
					field(panel, "Booch time").setText("10.5");
					field(panel, "Donkey, Consecutive seconds").setText("");
				}
				var settings = panel.settings();
				assertEquals(37.3, settings.starting().triple());
				assertEquals(40, settings.consecutive().triple());
				assertEquals(15.3, settings.consecutive().cascade());
				assertEquals(10.5, settings.booch());
				assertEquals(-1, settings.consecutive().donkey());
			});
		}
	}

	@Test
	void existingTimesSeedBothColumnsWithoutCombiningSingleTypes() throws Exception {
		withPrefs(prefs -> {
			prefs.put("dnavsinglesec", "11");
			prefs.put("dnavcascadesec", "26");
			prefs.put("dnavtriplesec", "58");
			prefs.put("dnavdonkeysec", "");
			var settings = new DnavTimingPanel(prefs).settings();
			assertEquals(settings.starting(), settings.consecutive());
			assertEquals(11, settings.starting().single());
			assertEquals(26, settings.starting().cascade());
			assertEquals(58, settings.starting().triple());
			assertEquals(-1, settings.starting().donkey());
			assertEquals(9, settings.booch());
		});
	}

	@Test
	void editsPersistIndependentlyAcrossReopening() throws Exception {
		withPrefs(prefs -> {
			DnavTimingPanel panel = new DnavTimingPanel(prefs);
			var before = panel.settings();
			field(panel, "Triple, Starting seconds").setText("55");
			field(panel, "Triple, Consecutive seconds").setText("23");
			field(panel, "Finish single, Consecutive seconds").setText("8");
			field(panel, "Cascade single, Consecutive seconds").setText("19");
			var after = panel.settings();
			assertNotEquals(before, after);
			assertEquals(55, after.starting().triple());
			assertEquals(23, after.consecutive().triple());
			assertEquals(12, after.starting().single());
			assertEquals(-1, after.starting().cascade());
			assertEquals(8, after.consecutive().single());
			assertEquals(19, after.consecutive().cascade());
			assertEquals(after, new DnavTimingPanel(prefs).settings());
		});
	}

	@Test
	void blanksDisableOnlyTheirColumnAndKeepBothSingleTypesIndependent() throws Exception {
		withPrefs(prefs -> {
			DnavTimingPanel panel = new DnavTimingPanel(prefs);
			field(panel, "Triple, Consecutive seconds").setText("");
			field(panel, "Finish single, Starting seconds").setText("");
			field(panel, "Cascade single, Starting seconds").setText("25");
			field(panel, "Booch time").setText("");
			var settings = new DnavTimingPanel(prefs).settings();
			assertEquals(40, settings.starting().triple());
			assertEquals(-1, settings.consecutive().triple());
			assertEquals(-1, settings.starting().single());
			assertEquals(12, settings.consecutive().single());
			assertEquals(25, settings.starting().cascade());
			assertEquals(-1, settings.consecutive().cascade());
			assertEquals(-1, settings.booch());
		});
	}

	private static JTextField field(DnavTimingPanel panel, String name) {
		for (Component component : panel.getComponents())
			if (component instanceof JTextField field && name.equals(field.getAccessibleContext().getAccessibleName()))
				return field;
		throw new AssertionError("Missing timing field: " + name);
	}

	private static void withPrefs(Consumer<Preferences> check) throws Exception {
		Preferences prefs = Preferences.userRoot().node("dnav-timing-test-" + UUID.randomUUID());
		try { SwingUtilities.invokeAndWait(() -> check.accept(prefs)); }
		finally { prefs.removeNode(); }
	}
}

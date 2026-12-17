package main.java.general;

import java.awt.*;
import java.util.prefs.Preferences;
import javax.swing.*;

/** Move timings in seconds, with separate opening and consecutive columns. */
final class DnavTimingPanel extends JPanel {
	private final JTextField booch;
	// Same order as DnavPlan.MoveTimes, keeping the two single types independent.
	private final JTextField[] starting = new JTextField[7], consecutive = new JTextField[7];

	record Settings(DnavPlan.MoveTimes starting, DnavPlan.MoveTimes consecutive, double booch) { }

	DnavTimingPanel(Preferences prefs) {
		super(new GridBagLayout());
		setAlignmentX(Component.LEFT_ALIGNMENT);
		setBorder(BorderFactory.createEmptyBorder(2, 6, 0, 0));
		JLabel start = new JLabel("<html>Starting<br>(s)</html>");
		JLabel next = new JLabel("<html>Consec.<br>(s)</html>");
		HoverText.set(start, "First scoring move, and the first scoring move after each Booch. Booch time is added separately.");
		HoverText.set(next, "Every scoring move after the first, until a Booch resets to Starting times.");
		cell(start, 1, 0);
		cell(next, 2, 0);
		String boochTip = "The first scoring board is always 1-2-1 (71 points), even after Booches. Later singles, doubles and Booches leave 3-2-1 (125 points); triple+ leaves 173. After a Booch, the next move uses its Starting time. Leave blank to exclude Booches.";
		booch = field(prefs, "dnavboochsec", "9", "Booch time", boochTip);
		label("Booch", booch, boochTip, 1);
		cell(booch, 1, 1);
		cell(new JLabel("-"), 2, 1);
		move(prefs, 0, "Finish single", "dnavsinglesec", "12",
				"A single at the very end of a line (1 x the board); it cannot be followed by another move.");
		move(prefs, 1, "Cascade single", "dnavcascadesec", "",
				"A single set up to keep playing (1 x the board, leaves 125). Another scoring move must follow; use Finish single to end a line.");
		move(prefs, 2, "Double", "dnavdoublesec", "", "A double scores 2 x the current board and leaves 125.");
		move(prefs, 3, "Triple", "dnavtriplesec", "40", "A triple scores 3 x the current board and leaves 173.");
		move(prefs, 4, "Bingo", "dnavbingosec", "", "A bingo scores 4 x the current board and leaves 173.");
		move(prefs, 5, "Donkey", "dnavdonkeysec", "51", "A donkey scores 5 x the current board and leaves 173.");
		move(prefs, 6, "Vegas", "dnavvegassec", "", "A Vegas scores 6 x the current board and leaves 173.");
	}

	Settings settings() { return new Settings(times(starting), times(consecutive), seconds(booch)); }

	private static DnavPlan.MoveTimes times(JTextField[] fields) {
		return new DnavPlan.MoveTimes(seconds(fields[0]), seconds(fields[1]), seconds(fields[2]),
				seconds(fields[3]), seconds(fields[4]), seconds(fields[5]), seconds(fields[6]));
	}

	private void move(Preferences prefs, int index, String name, String key, String defaultValue, String tip) {
		// Seed the new column from the saved one-time setting once, including an explicitly blank value.
		String saved = prefs.get(key, defaultValue).trim();
		String blank = " Leave blank to exclude this move in this column.";
		String opening = tip + " First scoring move, including after each Booch; Booch time is added separately." + blank;
		String later = tip + " Later scoring moves, until a Booch resets to Starting times." + blank;
		starting[index] = field(prefs, key, defaultValue, name + ", Starting seconds", opening);
		consecutive[index] = field(prefs, key + "consecutive", saved, name + ", Consecutive seconds", later);
		label(name, starting[index], tip, index + 2);
		cell(starting[index], 1, index + 2);
		cell(consecutive[index], 2, index + 2);
	}

	private void label(String text, JTextField field, String tip, int row) {
		JLabel label = new JLabel(text);
		label.setLabelFor(field);
		HoverText.set(label, tip);
		cell(label, 0, row);
	}

	private void cell(JComponent component, int column, int row) {
		GridBagConstraints g = new GridBagConstraints();
		g.gridx = column; g.gridy = row;
		g.anchor = column == 0 ? GridBagConstraints.WEST : GridBagConstraints.CENTER;
		g.insets = new Insets(0, column == 0 ? 0 : 4, 1, 0);
		add(component, g);
	}

	/** Seconds 1-300, including decimals, or blank to exclude a move in that column. */
	private static double seconds(JTextField field) {
		try {
			double value = Double.parseDouble(field.getText().trim());
			return Double.isFinite(value) ? Math.max(1, Math.min(300, value)) : -1;
		}
		catch (NumberFormatException ignored) { return -1; }
	}

	private static JTextField field(Preferences prefs, String key, String defaultValue, String name, String tip) {
		JTextField field = new JTextField(prefs.get(key, defaultValue).trim(), 3);
		field.setHorizontalAlignment(JTextField.RIGHT);
		field.getAccessibleContext().setAccessibleName(name);
		HoverText.set(field, tip);
		Runnable save = () -> {
			double value = seconds(field);
			// An unfinished/invalid entry must not erase the last saved time. Only blank disables it.
			if (value < 0 && !field.getText().isBlank()) return;
			prefs.put(key, value < 0 ? "" : java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString());
		};
		save.run();
		field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
			@Override public void insertUpdate(javax.swing.event.DocumentEvent e) { save.run(); }
			@Override public void removeUpdate(javax.swing.event.DocumentEvent e) { save.run(); }
			@Override public void changedUpdate(javax.swing.event.DocumentEvent e) { save.run(); }
		});
		return field;
	}
}

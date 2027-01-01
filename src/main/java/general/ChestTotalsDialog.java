package main.java.general;

import javax.swing.*;
import java.awt.*;

/** Pauses Gizmo's export while leaving the separate game window usable. */
final class ChestTotalsDialog extends JDialog {

	private final JCheckBox dontAsk = new JCheckBox("Don't ask me again");
	private int[] additionalChests;

	ChestTotalsDialog(Window owner, BootyExporter.ChestGap gap) {
		super(owner, "Chest totals for booty division", Dialog.ModalityType.DOCUMENT_MODAL);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		JPanel content = new JPanel();
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
		content.add(new JLabel(String.format("The crew opened %,d chests, and the chat log accounts for %,d.",
				gap.opened(), gap.logged())));
		content.add(new JLabel("You can move around in Puzzle Pirates while this window is open."));
		content.add(new JLabel("Enter the total number of each chest size for the whole division:"));
		JPanel fields = new JPanel(new GridLayout(3, 2, 8, 4));
		JSpinner[] counts = new JSpinner[3];
		String[] labels = {"Small chests", "Medium chests", "Large chests"};
		int[] logged = gap.loggedTiers();
		for (int tier = 0; tier < counts.length; tier++) {
			counts[tier] = new JSpinner(new SpinnerNumberModel(logged[2 - tier], logged[2 - tier], gap.opened(), 1));
			JLabel label = new JLabel(labels[tier]);
			label.setLabelFor(counts[tier]);
			fields.add(label);
			fields.add(counts[tier]);
		}
		content.add(fields);
		JLabel entered = new JLabel();
		Runnable updateTotal = () -> entered.setText(String.format("Total: %,d of %,d chests opened",
				java.util.Arrays.stream(counts).mapToLong(s -> ((Number) s.getValue()).longValue()).sum(), gap.opened()));
		for (JSpinner count : counts) count.addChangeListener(e -> updateTotal.run());
		updateTotal.run();
		content.add(entered);
		JLabel warning = new JLabel(" ");
		content.add(warning);
		content.add(dontAsk);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton useTotals = new JButton("Use chest totals");
		useTotals.addActionListener(e -> {
			try {
				for (JSpinner count : counts) count.commitEdit();
				int[] tiers = {((Number) counts[2].getValue()).intValue(), ((Number) counts[1].getValue()).intValue(),
						((Number) counts[0].getValue()).intValue()};
				additionalChests = gap.additionalFromTotals(tiers);
				dispose();
			} catch (java.text.ParseException | IllegalArgumentException ex) {
				warning.setText("Enter totals adding up to " + gap.opened() + ", each at least its logged count.");
				pack();
			}
		});
		buttons.add(useTotals);
		JButton exportAsIs = new JButton("Export as is");
		exportAsIs.addActionListener(e -> dispose());
		buttons.add(exportAsIs);
		content.add(buttons);
		setContentPane(content);
		getRootPane().setDefaultButton(exportAsIs);
		getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		pack();
		setLocationRelativeTo(owner);
	}

	int[] additionalChests() { return additionalChests == null ? null : additionalChests.clone(); }
	boolean dontAskAgain() { return dontAsk.isSelected(); }
}

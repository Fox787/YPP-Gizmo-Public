package main.java.general;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Review individual saved results without changing the record benchmarks. */
final class RecordClaimsPanel extends JPanel {

	private final VoyageRecords records;
	private final JCheckBox showRemoved = new JCheckBox("Show removed claims");
	private final JButton change = new JButton("Remove selected claims");
	private final JLabel status = new JLabel();
	private final DefaultTableModel model = new DefaultTableModel(
			new String[]{"Voyage", "Ocean", "Record", "Crew", "Value", "Date / time", "Pirates / scores"}, 0) {
		@Override public boolean isCellEditable(int row, int column) { return false; }
		@Override public Class<?> getColumnClass(int column) { return column == 4 ? Integer.class : String.class; }
	};
	private final JTable table = new JTable(model);
	private List<VoyageRecords.Claim> claims = List.of();

	RecordClaimsPanel(VoyageRecords records) {
		super(new BorderLayout(6, 6));
		this.records = records;
		setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		JPanel top = new JPanel(new BorderLayout(0, 4));
		top.add(new JLabel("Remove results that do not meet the rules. They stay out of alerts and Copy claims."), BorderLayout.NORTH);
		top.add(showRemoved, BorderLayout.SOUTH);
		add(top, BorderLayout.NORTH);
		table.setAutoCreateRowSorter(true);
		table.getColumnModel().getColumn(2).setPreferredWidth(240);
		table.getColumnModel().getColumn(5).setPreferredWidth(150);
		table.getColumnModel().getColumn(6).setPreferredWidth(240);
		table.getAccessibleContext().setAccessibleName("Record claims");
		add(new JScrollPane(table), BorderLayout.CENTER);
		JPanel bottom = new JPanel(new BorderLayout(8, 0));
		bottom.add(status, BorderLayout.CENTER);
		bottom.add(change, BorderLayout.EAST);
		add(bottom, BorderLayout.SOUTH);
		HoverText.set(change, "Remove only the selected results. Other runs in the same category can still claim records.\nRemoved claims are saved across restarts and can be restored here.");
		table.getSelectionModel().addListSelectionListener(event -> change.setEnabled(table.getSelectedRowCount() > 0));
		showRemoved.addActionListener(event -> reload());
		change.addActionListener(event -> changeSelection());
		reload();
	}

	private void reload() {
		change.setText(showRemoved.isSelected() ? "Restore selected claims" : "Remove selected claims");
		change.setEnabled(false);
		model.setRowCount(0);
		try {
			claims = showRemoved.isSelected() ? records.removedClaims() : records.pendingClaims();
			for (VoyageRecords.Claim claim : claims) {
				VoyageRecords.Record r = claim.record();
				model.addRow(new Object[]{VoyageRecords.voyageName(r.voyage), r.ocean, VoyageRecords.recordLabel(r),
						VoyageRecords.recordScope(r), r.value, claim.time() == null ? r.date : claim.time(), VoyageRecords.crewText(r)});
			}
			status.setText(claims.size() + (showRemoved.isSelected() ? " removed claims" : " pending claims"));
		} catch (IOException | RuntimeException error) {
			status.setText("Could not read claims: " + error.getMessage());
		}
	}

	private void changeSelection() {
		List<VoyageRecords.Claim> selected = new ArrayList<>();
		for (int row : table.getSelectedRows()) selected.add(claims.get(table.convertRowIndexToModel(row)));
		if (selected.isEmpty()) return;
		try {
			records.setClaimsRemoved(selected, !showRemoved.isSelected());
			reload();
		} catch (IOException | RuntimeException error) {
			status.setText("Could not save claims: " + error.getMessage());
		}
	}
}

package main.java.general;

import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BaronHaulScanTest {
	@Test void keepsTheBriefFinalReportBeforeTheChatEndWithoutWaitingForAFinalReportLog() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var frame = new JFrame();
			try {
				var scan = new BaronHaulScan();
				long start = 1_000_000, result = start + 300_000, end = result + 6_000;
				assertTrue(scan.pending(start));
				frame.setContentPane(station());
				DRGroupData report = new DRGizmo(frame, new JTextArea(), false)
						.activity(RecordChecker.DEN).findDutyReportQuietly();
				assertNotNull(report);
				scan.observe(start, result + 100, report);
				assertNull(scan.ready(start, 0), "capture now, time and process when the haul ends");
				frame.setContentPane(new JPanel());
				scan.observe(start, result + 200, new DRGizmo(frame, new JTextArea(), false)
						.activity(RecordChecker.DEN).findDutyReportQuietly());
				assertSame(report, scan.ready(start, end), "a dismissed report survives the six-second chat delay");
				assertEquals(6, scan.ready(start, end).get(RecordChecker.HAUL, "Pirate").getTokenScore());
				scan.scanned(start);
				assertFalse(scan.pending(start));
				assertNull(scan.ready(start, end));
			} finally { frame.dispose(); }
		});
	}

	@Test void ignoresOldPartialReportsAndUsesTheNewestRowsOrALateReopenedReport() {
		var scan = new BaronHaulScan();
		long start = 1_000_000, end = start + 300_000;
		scan.observe(start, start + 10_000, report(1, RecordChecker.DEN));
		assertNull(scan.ready(start, end), "a mid-haul report cannot stand in for the final total");
		var first = report(5, RecordChecker.DEN);
		scan.observe(start, end - 6_000, first);
		var complete = report(6, RecordChecker.DEN);
		scan.observe(start, end - 5_900, complete);
		scan.observe(start, end - 5_800, report(50, RecordChecker.LAIR));
		assertSame(complete, scan.ready(start, end));
		assertTrue(scan.pending(start + 1_000_000), "the next haul clears the previous snapshot");
		assertNull(scan.ready(start + 1_000_000, end + 1_000_000));
		scan.observe(start + 1_000_000, end + 1_060_000, first);
		assertSame(first, scan.ready(start + 1_000_000, end + 1_000_000));
		assertFalse(scan.pending(0));
	}

	private static DRGroupData report(int score, String activity) {
		var report = new DRGroupData(); report.setActivity(activity);
		report.put(RecordChecker.HAUL, "Pirate", "Frenetic", new int[]{0, 0, score}, score);
		return report;
	}

	private enum Counter { WEREWOLF_CHESTS }
	private static final class Tokens extends JPanel {
		private final Counter type = Counter.WEREWOLF_CHESTS;
		private final java.util.List<int[]> rows = java.util.List.of(new int[]{1, 2, 3});
	}
	private static JPanel station() {
		var title = new JPanel(); title.add(new JLabel(RecordChecker.HAUL));
		var header = new JPanel(); header.add(new JLabel()); header.add(title);
		var pirate = new JPanel(); pirate.add(new JLabel("Pirate")); pirate.add(new JLabel("Frenetic")); pirate.add(new Tokens());
		var row = new JPanel(); row.add(new JLabel()); row.add(pirate);
		var station = new JPanel(); station.add(header); station.add(row);
		return station;
	}
}

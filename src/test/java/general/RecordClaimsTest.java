package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static main.java.general.GuiTestFixture.field;
import static org.junit.jupiter.api.Assertions.*;

class RecordClaimsTest {

	@TempDir Path folder;
	private static final String TIME = "2026-12-17T12:00";
	private static final List<String> PIRATES = List.of("Alice", "Bob");

	private VoyageRecords records() throws Exception {
		Files.writeString(folder.resolve(VoyageRecords.RECORDS), """
				[{"voyage":"woodhallow","ocean":"emerald","kind":"chests","crewSize":2,"value":1},
				 {"voyage":"woodhallow","ocean":"emerald","kind":"score","crewSize":2,"value":1}]
				""");
		return new VoyageRecords(folder);
	}

	private String compare(VoyageRecords records, String kind, int value, String time) {
		return records.compare("woodhallow", "emerald", 2, kind, value, time, PIRATES, new int[]{value, 0, 0});
	}

	@Test
	void removalPersistsAndSuppressesRescansWithoutLosingEvidenceOrOtherRecords() throws Exception {
		VoyageRecords records = records();
		compare(records, "chests", 4, TIME);
		compare(records, "score", 12, TIME);
		String evidence = Files.readString(folder.resolve("record_claims.jsonl"));
		records.setClaimsRemoved(List.of(records.pendingClaims().get(0)), true);
		assertEquals(evidence, Files.readString(folder.resolve("record_claims.jsonl")));
		assertEquals(1, records.get("woodhallow", "emerald", 2, "chests").value);
		assertFalse(records.claimData().contains("Most dire chests"));
		assertFalse(records.claimMessage().contains("most dire chests"));
		assertTrue(records.claimData().contains("Best score"));

		records = new VoyageRecords(folder);
		assertEquals("", compare(records, "chests", 4, TIME));
		assertEquals("", records.compare("woodhallow", "Emerald", 2, "chests", 4, TIME,
				List.of("Bob", "Alice"), new int[]{4, 0, 0}, Map.of("Alice", new int[]{3, 0, 0}, "Bob", new int[]{1, 0, 0})));
		assertEquals(evidence, Files.readString(folder.resolve("record_claims.jsonl")), "a rescan must not append the removed claim");
		assertFalse(compare(records, "chests", 4, "2026-12-18T12:00").isEmpty(), "another run with the same score still qualifies");
		assertFalse(compare(records, "chests", 5, TIME).isEmpty(), "a different result remains eligible");
		records.setClaimsRemoved(records.removedClaims(), false);
		assertFalse(compare(new VoyageRecords(folder), "chests", 4, TIME).isEmpty());
	}

	@Test
	void removingBestRevealsLowerClaimAndAllCanBeRemovedAndRestored() throws Exception {
		VoyageRecords records = records();
		compare(records, "chests", 2, TIME);
		compare(records, "chests", 5, "2026-12-17T12:10");
		assertEquals(2, records.pendingClaims().size());
		assertTrue(records.claimData().contains("\"value\":5"));
		records.setClaimsRemoved(List.of(records.pendingClaims().get(1)), true);
		assertTrue(records.claimData().contains("\"value\":2"));
		records.setClaimsRemoved(records.pendingClaims(), true);
		assertNull(records.claimData());
		assertNull(new VoyageRecords(folder).claimMessage());
		records.setClaimsRemoved(records.removedClaims(), false);
		assertEquals(2, records.pendingClaims().size());
		assertTrue(records.claimData().contains("\"value\":5"));
	}

	@Test
	void enrichedDuplicateIsOneSelectableClaimAndRemovalDoesNotAffectOtherScopes() throws Exception {
		VoyageRecords records = records();
		compare(records, "chests", 4, TIME);
		records.compare("woodhallow", "emerald", 2, "chests", 4, TIME, PIRATES, new int[]{4, 0, 0},
				Map.of("Alice", new int[]{3, 0, 0}, "Bob", new int[]{1, 0, 0}));
		assertEquals(1, records.pendingClaims().size());
		assertEquals(List.of(3, 1), records.pendingClaims().get(0).record().pirateScores);
		records.setClaimsRemoved(records.pendingClaims(), true);
		assertFalse(records.compare("woodhallow", "ice", 2, "chests", 4, TIME, PIRATES, new int[]{4, 0, 0}).isEmpty());
		assertFalse(records.compare("cursedIsles", "emerald", 2, "chests", 4, TIME, PIRATES, new int[]{4, 0, 0}).isEmpty());
		assertFalse(records.compare("woodhallow", "emerald", 0, "chests", 4, TIME, List.of("Alice"), new int[]{4, 0, 0}).isEmpty());
		assertFalse(records.compare("woodhallow", "emerald", 2, "chests", 4, TIME, List.of("Alice", "Cora"), new int[]{4, 0, 0}).isEmpty());
	}

	@Test
	void failedSaveLeavesClaimEligible() throws Exception {
		VoyageRecords records = records();
		compare(records, "chests", 4, TIME);
		Files.createDirectory(folder.resolve(VoyageRecords.REMOVED_CLAIMS));
		assertThrows(java.io.IOException.class, () -> records.setClaimsRemoved(records.pendingClaims(), true));
		assertNotNull(records.claimData());
		assertFalse(compare(records, "chests", 4, TIME).isEmpty());
	}

	@Test
	void sortedTableRemovesSelectedResultAndRestoresIt() throws Exception {
		VoyageRecords records = records();
		compare(records, "chests", 2, TIME);
		compare(records, "chests", 5, "2026-12-17T12:10");
		SwingUtilities.invokeAndWait(() -> {
			RecordClaimsPanel panel = new RecordClaimsPanel(records);
			JTable table = field(panel, "table", JTable.class);
			JButton change = field(panel, "change", JButton.class);
			assertFalse(change.isEnabled());
			table.getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(4, SortOrder.DESCENDING)));
			assertEquals(5, table.getValueAt(0, 4));
			table.setRowSelectionInterval(0, 0);
			change.doClick();
			assertTrue(records.claimData().contains("\"value\":2"));
			assertEquals(1, table.getRowCount());
			field(panel, "showRemoved", JCheckBox.class).doClick();
			assertEquals(5, table.getValueAt(0, 4));
			table.setRowSelectionInterval(0, 0);
			change.doClick();
			assertEquals(0, table.getRowCount());
			assertTrue(records.claimData().contains("\"value\":5"));
		});
	}
}

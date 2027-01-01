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
	void overallRecordNamesScopeAndSubmitsChestsInIncreasingSizeOrderAfterReload() throws Exception {
		Files.writeString(folder.resolve(VoyageRecords.RECORDS), """
				[{"voyage":"woodhallow","ocean":"emerald","kind":"chests","crewSize":8,"value":308}]
				""");
		VoyageRecords records = new VoyageRecords(folder);
		List<String> pirates = List.of("Gummybears", "Hazardis", "Helium", "Kriosx", "Mikethyson", "Osagras", "Razorruby", "Xioch");
		int[] loot = {314, 435, 0};
		String line = records.compare("woodhallow", "emerald", 8, VoyageRecords.CHESTS, 314,
				"2026-12-30T22:32:11", pirates, loot);
		assertEquals("We beat the 8-pirate Overall entry record for most dire chests: 314 (beats 308)", records.shipLine(line));
		assertTrue(line.contains("Overall entry"), line);
		assertArrayEquals(new int[]{314, 435, 0}, loot);
		String stored = Files.readString(folder.resolve("record_claims.jsonl"));
		assertTrue(stored.contains("\"loot\":[314,435,0]"), stored);
		String data = records.claimData();
		assertTrue(data.contains("\"category\":\"Most dire chests\""), data);
		assertTrue(data.contains("\"loot\":[0,435,314]"), data);
		assertTrue(data.contains("\"lootOrder\":\"small-medium-large\""), data);
		records = new VoyageRecords(folder);
		assertEquals(data, records.claimData());
		assertTrue(records.claimMessage().contains("Overall entry"));
		assertTrue(records.claimMessage().contains("Loot 0/435/314."));
		assertEquals(stored, Files.readString(folder.resolve("record_claims.jsonl")));
	}

	@Test
	void overallScoreLabelsAlsoApplyToFirstRecordsAndTiesWhileThStaysDistinct() throws Exception {
		VoyageRecords records = records();
		int[] loot = {4, 2, 1};
		String first = records.compare("woodhallow", "emerald", 3, VoyageRecords.SCORE, 17, TIME, PIRATES, loot);
		assertEquals("We set the first 3-pirate Overall entry record for best score: 17", records.shipLine(first));
		String tie = records.compare("woodhallow", "emerald", 2, VoyageRecords.SCORE, 1, TIME, PIRATES, loot);
		assertEquals("We tied the 2-pirate Overall entry record for best score: 1", records.shipLine(tie));
		String th = records.compare("woodhallow", "emerald", 2, VoyageRecords.TH_CHESTS, 4, TIME, PIRATES, loot);
		assertEquals("We set the first 2-pirate record for most dire chests in one TH DR: 4", records.shipLine(th));
		assertTrue(records.claimData().contains("\"category\":\"Most dire chests in one TH DR\""));
		assertTrue(records.claimData().contains("\"loot\":[1,2,4]"));
	}

	@Test
	void cargoBreakdownReplacesScanLootWithTheSameRecordValueAndSurvivesReload() throws Exception {
		VoyageRecords records = records();
		records.compare("woodhallow", "emerald", 2, VoyageRecords.CHESTS, 4, TIME, PIRATES, new int[]{4, 2, 0},
				Map.of("Alice", new int[]{3, 1, 0}, "Bob", new int[]{1, 1, 0}));
		assertTrue(records.claimData().contains("\"loot\":[0,2,4]"));
		records.compare("woodhallow", "emerald", 2, VoyageRecords.CHESTS, 4, TIME, PIRATES, new int[]{4, 5, 20});
		assertEquals(1, records.pendingClaims().size());
		assertTrue(records.claimData().contains("\"loot\":[20,5,4]"), records.claimData());
		assertFalse(records.claimData().contains("pirateScores"), "old scan shares cannot explain changed overall cargo");
		assertEquals(records.claimData(), new VoyageRecords(folder).claimData());
		assertEquals(2, Files.readAllLines(folder.resolve("record_claims.jsonl")).size(), "preserve both evidence snapshots");
	}

	@Test
	void entryTotalsAndIndividualDutyReportsHaveExplicitScope() throws Exception {
		VoyageRecords records = records();
		for (String voyage : List.of("cursedIsles", "vampireLairs")) {
			for (String kind : List.of(VoyageRecords.CHESTS, VoyageRecords.SCORE)) {
				String line = records.compare(voyage, "emerald", 2, kind, 7, TIME, PIRATES, new int[]{1, 2, 4});
				assertTrue(records.shipLine(line).contains("2-pirate Entry record for "), line);
			}
		}
		for (String voyage : List.of("woodhallow", "cursedIsles", "vampireLairs")) {
			for (String kind : List.of(VoyageRecords.DR_CHESTS, VoyageRecords.DR_SCORE)) {
				String line = records.compare(voyage, "emerald", 0, kind, 7, TIME, List.of("Alice"), new int[]{1, 2, 4});
				String ship = records.shipLine(line);
				assertTrue(ship.startsWith("Alice set the first record for "), ship);
				assertTrue(ship.contains("one forage") || ship.contains("one DR") || ship.contains("one duty report"), ship);
			}
		}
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

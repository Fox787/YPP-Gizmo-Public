package main.java.general;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AutoScanTriggerTest {
	private static DRGroupData report(String station) {
		DRGroupData report = new DRGroupData();
		DRIndividualData row = new DRIndividualData();
		row.setStation(station);
		row.setName("Pirate");
		report.put(row);
		return report;
	}

	@Test void onlyAReportWithForagingIsTheForages() {
		assertTrue(AutoScanTrigger.isForageReport(report(RecordChecker.FORAGE)));
		for (String ship : new String[]{"Sailing", RecordChecker.CARPENTRY, "Bilging", "Gunning", "Navigating"})
			assertFalse(AutoScanTrigger.isForageReport(report(ship)), ship);
		assertFalse(AutoScanTrigger.isForageReport(null));
		assertFalse(AutoScanTrigger.isForageReport(new DRGroupData()));
	}

	@Test void aSkippedShipReportWaitsOneSecondThenTheForageReportIsAccepted() {
		AutoScanTrigger trigger = new AutoScanTrigger();
		long end = 1_000_000;
		assertEquals(end, trigger.armedCi(end + 200, end));
		assertFalse(trigger.ciWaiting(end + 200));
		trigger.ciNotForage(end + 200);
		assertTrue(trigger.ciWaiting(end + 300));
		assertTrue(trigger.ciWaiting(end + 1_199));
		assertFalse(trigger.ciWaiting(end + 1_200));
		assertEquals(end, trigger.armedCi(end + 1_200, end), "the forage stays pending while the ship report is skipped");
		assertFalse(trigger.ciReportReady(end + 1_200, end, "forage"));
		assertTrue(trigger.ciReportReady(end + 1_700, end, "forage"));
	}
}

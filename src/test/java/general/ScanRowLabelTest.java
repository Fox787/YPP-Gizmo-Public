package main.java.general;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ScanRowLabelTest {
	@Test void theDenRoundBesideScanIsShort() {
		assertEquals("R5", WoodhallowTools.roundLabel(5));
		assertEquals("R1", WoodhallowTools.roundLabel(0));
	}

	@Test void theBaronBoutBesideScanIsTh() {
		assertEquals("TH 2", WoodhallowTools.baronRoundLabel(2));
		assertEquals("TH 1", WoodhallowTools.baronRoundLabel(0));
	}

	@Test void theDenRoundAboveTheTabsIsFray() {
		assertEquals("Fray 5", WoodhallowTools.frayLabel(5));
		assertEquals("Fray 1", WoodhallowTools.frayLabel(0));
	}
}

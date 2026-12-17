package main.java.general;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DnavPaceTest {
	@Test
	void firstOpeningDropAlreadyProducesACompensatedEstimate() {
		var pace = new DnavPace();
		assertEquals(0, pace.clearAt(10, 10, 1_000, 1_000));
		// One wolf in 40 s counts as 2.1 for pace; the actual 9 left need about 171.429 s.
		assertEquals(212_429, pace.clearAt(10, 9, 41_000, 1_000));
		assertEquals(212_429, pace.clearAt(10, 9, 41_000, 1_000), "repeated observations add no bonus");
	}

	@Test
	void staggeredEarlyDropsAreAllWeightedAndLaterDropsAreNot() {
		var pace = new DnavPace();
		assertEquals(106_714, pace.clearAt(10, 9, 21_000, 1_000));
		assertEquals(85_444, pace.clearAt(10, 7, 41_000, 1_000));
		assertEquals(110_315, pace.clearAt(10, 6, 61_000, 1_000));
	}

	@Test
	void openingBonusPersistsAfterTheWindowAndGraduallyFades() {
		var pace = new DnavPace();
		pace.clearAt(10, 9, 41_000, 1_000);
		// Four actual wolves cleared plus the fixed 1.1 opening bonus, over 80 s.
		assertEquals(175_118, pace.clearAt(10, 6, 81_000, 1_000));
		assertEquals(165_444, pace.clearAt(10, 3, 121_000, 1_000));
	}

	@Test
	void windowIncludes45SecondsButNotLaterProgress() {
		var pace = new DnavPace();
		assertEquals(238_857, pace.clearAt(10, 9, 46_000, 1_000));
		assertEquals(238_857, pace.clearAt(10, 9, 47_000, 1_000), "no jump at the cutoff without new progress");
		assertEquals(162_133, pace.clearAt(10, 8, 46_001, 1_000));
		assertEquals(451_010, new DnavPace().clearAt(10, 9, 46_001, 1_000));
	}

	@Test
	void firstProgressObservedAfterTheWindowReceivesNoBonus() {
		assertEquals(601_000, new DnavPace().clearAt(10, 9, 61_000, 1_000));
	}

	@Test
	void correctionsAndNewRoundsDoNotReuseTheOldBonus() {
		var pace = new DnavPace();
		pace.clearAt(10, 9, 41_000, 1_000);
		pace.clearAt(10, 6, 81_000, 1_000);
		assertEquals(451_000, pace.clearAt(10, 8, 91_000, 1_000), "rising count rebuilds progress without an old bonus");
		assertEquals(177_000, pace.clearAt(11, 6, 81_000, 1_000), "confirmed starting count changed");
		assertEquals(412_429, pace.clearAt(10, 9, 241_000, 201_000), "new round gets its own opening window");
	}

	@Test
	void invalidAndOutOfOrderObservationsCannotCreateOrChangeTheEstimate() {
		var pace = new DnavPace();
		assertEquals(0, pace.clearAt(-1, 5, 41_000, 1_000));
		assertEquals(0, pace.clearAt(10, -1, 41_000, 1_000));
		assertEquals(0, pace.clearAt(10, 9, 1_000, 1_000));
		assertEquals(0, pace.clearAt(10, 11, 41_000, 1_000));
		assertEquals(212_429, pace.clearAt(10, 9, 41_000, 1_000));
		assertEquals(0, pace.clearAt(10, 6, 40_000, 1_000));
		assertEquals(212_429, pace.clearAt(10, 9, 41_000, 1_000));
	}

	@Test
	void simultaneousDropsAreCombinedAndClearingUsesTheActualCount() {
		var pace = new DnavPace();
		pace.clearAt(10, 9, 41_000, 1_000);
		assertEquals(69_571, pace.clearAt(10, 6, 41_000, 1_000));
		assertEquals(81_000, pace.clearAt(10, 0, 81_000, 1_000));
	}
}

package main.java.general;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DnavPlanTest {
	@Test
	void decimalTimesAccumulateBeforeDisplayRounding() {
		var starting = new DnavPlan.MoveTimes(-1, -1, -1, 37.3, -1, -1, -1);
		var consecutive = new DnavPlan.MoveTimes(-1, -1, -1, 35.2, -1, -1, -1);
		var repeated = DnavPlan.options(700, starting, consecutive, 10.5).get(0);
		assertEquals("2T", repeated.compactName());
		assertEquals(72.5, repeated.seconds(), 1e-9);
		assertEquals("1:13", repeated.time());
		assertEquals(List.of(37.3, 72.5), repeated.steps().stream().map(DnavPlan.Step::seconds).toList());
		var opening = DnavPlan.options(300, starting, consecutive, 10.5).get(0);
		assertEquals("2T", opening.compactName());
		assertEquals(72.5, opening.seconds(), 1e-9);
	}

	@Test
	void fractionalDifferencesChooseTheFasterMoveBeforeRounding() {
		var times = new DnavPlan.MoveTimes(-1, -1, -1, 37.3, -1, 37.4, -1);
		var fastest = DnavPlan.options(200, times, times, -1).get(0);
		assertEquals("T", fastest.compactName());
		assertEquals(37.3, fastest.seconds());
	}
	@Test
	void boochTimeChangesResetsButNeverRaisesTheOpening() {
		var times = comboTime(5, 20);
		var consecutive = comboTime(5, 70);
		var reset = DnavPlan.options(950, times, consecutive, 15).get(0);
		assertEquals("Dk, B, Dk", reset.compactName());
		assertEquals(55, reset.seconds());
		assertEquals(List.of(355, 355, 980), reset.steps().stream().map(DnavPlan.Step::points).toList());
		assertEquals("2Dk", DnavPlan.options(950, times, consecutive, 80).get(0).compactName());
	}

	@Test
	void blankBoochTimeStillAllowsDonkeysAndVegases() {
		for (int multiplier : List.of(5, 6)) {
			var times = comboTime(multiplier, 20);
			var line = DnavPlan.options(1000, times, times, -1).get(0);
			assertFalse(line.booch());
			assertEquals(40, line.seconds());
			assertEquals(multiplier * (71 + 173), line.points());
		}
	}

	@Test
	void openingCombosCannotGainPointsFromAnEarlyBooch() {
		for (int multiplier : List.of(3, 4, 5, 6)) {
			var starting = comboTime(multiplier, 40);
			var consecutive = comboTime(multiplier, 60);
			var plain = DnavPlan.options(multiplier * 71, starting, consecutive, 9).get(0);
			assertFalse(plain.booch());
			assertEquals(40, plain.seconds());
			assertEquals(multiplier * 71, plain.points());
			for (var line : DnavPlan.options(multiplier * 125, starting, consecutive, 9)) {
				assertFalse(line.steps().get(0).what().equals("Booch"));
				assertEquals(multiplier * 71, line.steps().get(0).points());
			}
		}
	}

	@Test
	void repeatedCombosUseStartingThenConsecutiveTime() {
		for (int multiplier : List.of(3, 4, 5, 6)) {
			var line = DnavPlan.options(multiplier * (71 + 173),
					comboTime(multiplier, 40), comboTime(multiplier, 7), 9).get(0);
			assertFalse(line.booch());
			assertEquals(List.of(40.0, 47.0), line.steps().stream().map(DnavPlan.Step::seconds).toList());
			assertEquals(multiplier * (71 + 173), line.points());
		}
	}

	@Test
	void consecutiveTimingAlsoAppliesAfterADifferentMove() {
		var line = DnavPlan.options(600, comboTime(3, 40), comboTime(4, 7), -1).get(0);
		assertEquals("T, Bi", line.compactName());
		assertEquals(47, line.seconds());
		assertEquals(905, line.points());
	}

	@Test
	void aBlankColumnOnlyDisablesThatPosition() {
		var disabled = comboTime(3, -1);
		assertTrue(DnavPlan.options(1000, disabled, comboTime(3, 10), 9).isEmpty());
		var openingOnly = DnavPlan.options(300, comboTime(3, 40), disabled, 9);
		assertEquals(1, openingOnly.size());
		assertEquals("T, B, T", openingOnly.get(0).compactName());
		assertTrue(DnavPlan.options(400, comboTime(3, 40), disabled, -1).isEmpty());
	}

	@Test
	void finishingAndCascadeSinglesHaveIndependentTimesAndPlans() {
		var starting = new DnavPlan.MoveTimes(1, 25, -1, -1, -1, -1, -1);
		var consecutive = new DnavPlan.MoveTimes(12, -1, -1, 30, -1, -1, -1);
		var line = DnavPlan.options(600, starting, consecutive, -1).get(0);
		assertEquals("CS, T, S", line.compactName());
		assertEquals(List.of(25.0, 55.0, 67.0), line.steps().stream().map(DnavPlan.Step::seconds).toList());
		assertEquals(List.of(71, 446, 619), line.steps().stream().map(DnavPlan.Step::points).toList());
		assertTrue(line.single());
		// A cascade single is never a finishing alternative.
		var sameTime = new DnavPlan.MoveTimes(12, 12, -1, -1, -1, -1, -1);
		var alternatives = DnavPlan.options(71, sameTime, sameTime, -1);
		assertEquals(List.of("S"), alternatives.stream().map(DnavPlan.Line::compactName).toList());
	}

	private static DnavPlan.MoveTimes comboTime(int multiplier, int seconds) {
		return new DnavPlan.MoveTimes(-1, -1, -1, multiplier == 3 ? seconds : -1,
				multiplier == 4 ? seconds : -1, multiplier == 5 ? seconds : -1, multiplier == 6 ? seconds : -1);
	}

	@Test
	void aCascadeSingleCanGoAnywhereAndLeavesA125Board() {
		// A cascade single on the 71 start board leaves 125, so both triples then score more:
		// 71, then 3 x 125 = 375, then 3 x 173 = 519. 965 in 85 s beats Booch + 3 triples (99 s).
		var line = DnavPlan.options(900, 30, -1, -1, -1, -1, -1, 9, 25).get(0);
		assertEquals(List.of("Cascade single 1", "Triple 1", "Triple 2"),
				line.steps().stream().map(DnavPlan.Step::what).toList(), line.name());
		assertEquals(List.of(71, 446, 965), line.steps().stream().map(DnavPlan.Step::points).toList());
		assertEquals(85, line.seconds());
		assertEquals("CS, 2T", line.compactName());
	}

	@Test
	void blankCascadeTimeKeepsTheOldPlans() {
		assertEquals(DnavPlan.options(1900, 40, 12, 51, -1, 30, 60, 9),
				DnavPlan.options(1900, 40, 12, 51, -1, 30, 60, 9, -1));
	}

	@Test
	void blankBingoAndVegasPreserveExistingPlans() {
		assertEquals(DnavPlan.options(1900, 40, 12, 51, -1),
				DnavPlan.options(1900, 40, 12, 51, -1, -1, -1));
	}

	@Test
	void bingoUsesTheCurrentBoardAndLeaves173ForTheNextMove() {
		var line = DnavPlan.options(500, -1, -1, -1, -1, 20, -1).get(0);
		assertEquals("2Bi", line.compactName());
		assertEquals(List.of(284, 976), line.steps().stream().map(DnavPlan.Step::points).toList());
		assertEquals(40, line.seconds());
	}

	@Test
	void vegasStartsOn71AndLeaves173ForTheSingle() {
		var line = DnavPlan.options(590, -1, 12, -1, -1, -1, 50).get(0);
		assertEquals("V, S", line.compactName());
		assertEquals(1, line.vegases());
		assertEquals(List.of(426, 599), line.steps().stream().map(DnavPlan.Step::points).toList());
		assertEquals(62, line.seconds());
	}

	@Test
	void bingoCanReplaceTriplesAndFollowAVegas() {
		var lines = DnavPlan.options(1400, comboTime(6, 25), comboTime(4, 30), 9);
		var line = lines.get(0);
		assertEquals("V, 2Bi", line.compactName());
		assertEquals(1810, line.points());
		assertEquals(85, line.seconds());
		assertTrue(lines.stream().allMatch(plan -> plan.triples() == 0 && plan.doubles() == 0 && plan.donkeys() == 0));
	}

	@Test
	void disabledMovesNeverAppearInExpandedPlans() {
		for (var line : DnavPlan.options(1400, 40, 12, -1, -1, 30, -1)) {
			assertEquals(0, line.doubles());
			assertEquals(0, line.donkeys());
			assertEquals(0, line.vegases());
			assertFalse(line.steps().stream().anyMatch(step -> step.what().contains("Vegas")));
		}
	}

	@Test
	void crewOfFourWavesUseTheUnroundedPack() {
		assertEquals(624.0, DnavPlan.total(4, 2), 0.01);
		assertEquals(946.4, DnavPlan.total(4, 3), 0.1);
		assertEquals(2056.4, DnavPlan.total(4, 5), 0.1);
		assertEquals(DnavPlan.total(2, 3), DnavPlan.total(4, 3), 1e-9);   // smaller crews use 4
	}

	@Test
	void waveStrategiesUseTheFixedOpening() {
		var before2 = DnavPlan.options(DnavPlan.needed(4, 2), 40, 12).get(0);
		assertEquals("2T", before2.compactName());
		assertEquals("1:20", before2.time());
		assertEquals(732, before2.points());
		var before5 = DnavPlan.options(DnavPlan.needed(4, 5), 40, 12).get(0);
		assertEquals("5T", before5.compactName());
		assertEquals(2289, before5.points());
		for (int fray = 2; fray <= 6; fray++)
			for (var line : DnavPlan.options(DnavPlan.needed(4, fray), 40, 12)) {
				assertEquals(213, line.steps().get(0).points());
				assertTrue(line.points() >= DnavPlan.needed(4, fray));
			}
	}

	@Test
	void sevenPiratesCanClearTheLastWaveWithTenTriples() {
		var plan = DnavPlan.options(DnavPlan.needed(7, 6), 40, 12).get(0);
		assertEquals("10T", plan.compactName());
		assertEquals(4884, plan.points());
		assertTrue(plan.points() >= DnavPlan.needed(7, 6));
	}

	@Test
	void stepsTrackTheBoards() {
		DnavPlan.Line l = DnavPlan.line(true, 2, true, 40, 12);
		assertEquals(List.of(0, 213, 732, 905), l.steps().stream().map(DnavPlan.Step::points).toList());
		assertEquals(101, l.seconds());
	}
}

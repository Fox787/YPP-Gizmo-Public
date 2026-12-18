package main.java.general;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DnavRulesTest {
	private static DnavPlan.MoveTimes donkey(double seconds) {
		return new DnavPlan.MoveTimes(-1, -1, -1, -1, -1, seconds, -1);
	}

	@Test
	void openingBoochCannotImproveAnyCombo() {
		for (int multiplier : List.of(3, 4, 5, 6)) {
			var times = new DnavPlan.MoveTimes(-1, -1, -1, multiplier == 3 ? 40 : -1,
					multiplier == 4 ? 40 : -1, multiplier == 5 ? 40 : -1, multiplier == 6 ? 40 : -1);
			var lines = DnavPlan.options(multiplier * 125, times, times, 1);
			assertFalse(lines.isEmpty());
			for (var line : lines) {
				assertFalse(line.steps().get(0).what().equals("Booch"));
				assertEquals(multiplier * 71, line.steps().get(0).points());
			}
			assertEquals(80, lines.get(0).seconds());
		}
	}

	@Test
	void donkeyBoochDonkeyResetsTimeAndKeepsTheEarnedPoints() {
		var line = DnavPlan.options(950, donkey(20), donkey(70), 9).get(0);
		assertEquals("Dk, B, Dk", line.compactName());
		assertEquals(List.of(355, 355, 980), line.steps().stream().map(DnavPlan.Step::points).toList());
		assertEquals(List.of(20.0, 29.0, 49.0), line.steps().stream().map(DnavPlan.Step::seconds).toList());
		assertEquals(49, line.seconds());
	}

	@Test
	void multipleBoochesCanResetStartingTimes() {
		var line = DnavPlan.options(1500, donkey(20), donkey(70), 9).get(0);
		assertEquals("Dk, B, Dk, B, Dk", line.compactName());
		assertEquals(1605, line.points());
		assertEquals(78, line.seconds());
	}

	@Test
	void blankBoochTimeDisablesResetsAndConsecutiveTimesStillApply() {
		var line = DnavPlan.options(950, donkey(20), donkey(70), -1).get(0);
		assertEquals("2Dk", line.compactName());
		assertEquals(1220, line.points());
		assertEquals(90, line.seconds());
	}

	@Test
	void cascadeSinglesBuildBoardsButNeverFinishStrategies() {
		var starting = new DnavPlan.MoveTimes(12, 12, -1, 40, -1, -1, -1);
		{
			var lines = DnavPlan.options(900, starting, starting, 9);
			assertFalse(lines.isEmpty());
			assertTrue(lines.stream().noneMatch(line -> line.steps().get(line.steps().size() - 1).what().startsWith("Cascade")));
			assertTrue(lines.stream().anyMatch(line -> line.steps().stream().anyMatch(step -> step.what().startsWith("Cascade"))));
			assertEquals(List.of("S"), DnavPlan.options(71, starting, starting, 9).stream()
					.filter(line -> line.single()).map(DnavPlan.Line::compactName).toList());
		}
	}

	@Test
	void scoreEstimatesUse71ThenTheNormalFollowOnBoards() {
		assertEquals(213, DnavForecast.navPoints(new int[]{0, 0, 1}));
		assertEquals(732, DnavForecast.navPoints(new int[]{0, 0, 2}));
		assertEquals(905, DnavForecast.navPoints(new int[]{1, 0, 2}));
		assertEquals(392, DnavForecast.navPoints(new int[]{0, 2, 0}));
		assertEquals(196, DnavForecast.navPoints(new int[]{2, 0, 0}));
		assertEquals(213, DnavForecast.navPoints(new int[]{0, 0, 1}));
		ActivityTracker.Row row = new ActivityTracker.Row();
		row.woodhallowNav = true;
		row.tokens = new int[]{0, 0, 1};
		row.ms = 60_000;
		assertEquals(213.0 / 125, ActivityTracker.rate(row));
		row.navFloor = 300;
		assertEquals(300.0 / 125, ActivityTracker.rate(row));
	}
}

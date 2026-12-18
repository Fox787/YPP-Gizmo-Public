package main.java.general;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DnavForecastTest {
	@Test
	void largerCrewsUseThePostUpdatePackBase() {
		int[] crews = {1, 4, 5, 6, 7, 8, 9, 12};
		double[] bases = {4, 4, 5, 6, 6.6, 7.2, 7.8, 9.6};
		for (int i = 0; i < crews.length; i++) {
			assertEquals(bases[i], DnavForecast.packRaw(crews[i], 1), 1e-9);
			assertEquals(bases[i], DnavPlan.pack(crews[i], 1), 1e-9);
		}
		assertEquals(24.505338, DnavForecast.packRaw(7, 6), 1e-9);
		assertEquals(26.733096, DnavForecast.packRaw(8, 6), 1e-9);
		assertEquals(28.960854, DnavForecast.packRaw(9, 6), 1e-9);
		assertEquals(0.4, DnavForecast.werewolfOdds(7, 1).get(3), 1e-9);
		assertEquals(0.6, DnavForecast.werewolfOdds(7, 1).get(4), 1e-9);
	}

	@Test
	void forecastsPlansAndChatFloorsUseTheReducedScoreTargets() {
		int[] crews = {6, 7, 8, 9};
		double[] targets = {836, 929.6, 1023.2, 1116.8};
		for (int i = 0; i < crews.length; i++) {
			assertEquals(targets[i], DnavPlan.needed(crews[i], 2), 1e-9);
			assertEquals(targets[i], DnavForecast.during(1, crews[i], 0, 1000).neededPoints, 1e-9);
			assertEquals(targets[i], DnavForecast.waveFloor(crews[i], 2, 0), 1e-9);
		}
		var lastWave = DnavForecast.during(5, 7, 0, 1000);
		assertEquals(4801.0676, lastWave.neededPoints, 1e-9);
		assertEquals(39, lastWave.needed);
		assertEquals(288064, lastWave.clearMs);
	}

	@Test
	void takesTheWorstOrderOfTheMoonsFromTheFixedOpening() {
		assertEquals(213.0, DnavForecast.navPoints(new int[]{0, 0, 1}));
		assertEquals(732.0, DnavForecast.navPoints(new int[]{0, 0, 2}));
		// Two or more other moves: the worst order, each right after a triple.
		assertEquals(905.0, DnavForecast.navPoints(new int[]{1, 0, 2}), "a lone single comes last");
		assertEquals(1943.0, DnavForecast.navPoints(new int[]{1, 0, 4}));
		assertEquals(1828.0, DnavForecast.navPoints(new int[]{2, 0, 4}), "triple, single, triple, single, triple, triple");
		assertEquals(1078.0, DnavForecast.navPoints(new int[]{0, 1, 2}));
	}

	@Test
	void tenTriplesMatchTheFixedOpeningPlan() {
		double points = DnavForecast.navPoints(new int[]{0, 0, 10});
		assertEquals(4884.0, points);
		assertEquals(DnavPlan.line(true, 10, false, 40, 12).points(), points);
	}

	@Test
	void movesWithoutATripleUse71Then125() {
		assertEquals(392.0, DnavForecast.navPoints(new int[]{0, 2}));
		assertEquals(196.0, DnavForecast.navPoints(new int[]{2}));
		assertEquals(142.0, DnavForecast.navPoints(new int[]{0, 1, 0}));
	}

	@Test
	void scoresMissingCombosAsZero() {
		assertEquals(0.0, DnavForecast.navPoints(null));
		assertEquals(0.0, DnavForecast.navPoints(new int[0]));
		assertEquals(0.0, DnavForecast.navPoints(new int[]{0, 0, 0}));
	}

	@Test
	void theChatsWerewolfCountGivesALoneNavigatorAFloor() {
		// Crew 4, fray 2: 200 x 4 x 1.3 x 0.6 = 624 points in the wave.
		assertEquals(524.0, DnavForecast.waveFloor(4, 2, 0), 1e-9);
		assertEquals(324.0, DnavForecast.waveFloor(4, 2, 1), 1e-9);
		assertEquals(0.0, DnavForecast.waveFloor(4, 2, 9), 1e-9);
	}
}

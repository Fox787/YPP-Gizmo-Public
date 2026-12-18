package main.java.general;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.PriorityQueue;

/**
 * Solo Dnav plan from the crew size and the fray, using the exact (unrounded) size of the wave:
 *   crew base = max(crew, 4) up to six; 6 + 0.6 x (crew - 6) above six
 *   pack     = crew base x 1.3^(fray - 1), not rounded
 *   total    = 200 points x pack x werewolf share (0.4 + 0.1 x fray)
 *   cleared  once less than half a werewolf (100 points) is left, so needed = total - 100
 * Boards are worth 71 for the first scoring board, 125 after singles/doubles/Booches and 173 after
 * a triple; a triple scores 3 x the board, and a single (at the very end only) 1 x the board. Pieces broken on their own score nothing.
 * Checked against a crew-of-4 test: the werewolf bar's percentages, and the werewolves left
 * (remaining / 200, rounded to the nearest), match these totals.
 *
 * Triple, Bingo, Donkey and Vegas all score on the current board and leave a 173 board. A
 * Booch cannot change the first scoring board. The first scoring move uses its starting time;
 * later moves use their consecutive times. After scoring, a Booch leaves 125 and resets the next
 * move to its starting time. Cascade singles never finish a line.
 */
final class DnavPlan {
	static final double POINTS_PER_WEREWOLF = 200;
	static final int START_BOARD = 71, BOOCH_BOARD = 125, TRIPLE_BOARD = 173;
	static final int BOOCH_SECONDS = 9;
	/** Lines shown for each Dnav: the fastest few that differ in their moves. */
	static final int LINES = 3;
	static final String MOVE_KEY = "B = Booch; S = Single; CS = Cascade single; D = Double; T = Triple; "
			+ "Bi = Bingo; Dk = Donkey; V = Vegas. A number repeats that move.";

	private DnavPlan() { }

	/** Independent times for each scoring move; a blank (-1) disables it in this column only. */
	record MoveTimes(double single, double cascade, double doubles, double triple, double bingo, double donkey, double vegas) {
		double seconds(Move move) {
			return switch (move) {
				case SINGLE -> single;
				case CASCADE -> cascade;
				case DOUBLE -> doubles;
				case TRIPLE -> triple;
				case BINGO -> bingo;
				case DONKEY -> donkey;
				case VEGAS -> vegas;
				case BOOCH -> -1;
			};
		}
	}

	/** The pack before rounding: the wave's real size uses it as it is. */
	static double pack(int crew, int fray) {
		return DnavForecast.packRaw(crew, fray);
	}

	static double share(int fray) { return 0.4 + 0.1 * fray; }

	/** The wave's real size in werewolves, e.g. 10.28. */
	static double werewolves(int crew, int fray) { return pack(crew, fray) * share(fray); }

	/** Points in the whole wave. */
	static double total(int crew, int fray) { return POINTS_PER_WEREWOLF * werewolves(crew, fray); }

	/** Points to turn every werewolf back: the last one goes once less than half of it is left. */
	static double needed(int crew, int fray) { return total(crew, fray) - POINTS_PER_WEREWOLF / 2; }

	/** One step of a line: what to do, when it's done (s from the start) and the points by then. */
	record Step(String what, double seconds, int points) { }

	/** A solo line with optional Booch combinations, scoring moves and a final single. */
	record Line(boolean booch, int donkeys, int triples, int doubles, int bingos, int vegases,
			boolean single, double seconds, int points, List<Step> steps) {
		String name() {
			return name(false);
		}

		String compactName() {
			return name(true);
		}

		private String name(boolean compact) {
			List<String> parts = new ArrayList<>();
			String previous = null;
			int count = 0;
			for (Step step : steps) {
				String move = step.what().replaceFirst(" \\d+$", "");
				if (!move.equals(previous) && previous != null) { parts.add(moveName(previous, count, compact)); count = 0; }
				previous = move;
				count++;
			}
			if (previous != null) parts.add(moveName(previous, count, compact));
			return String.join(", ", parts);
		}

		String time() {
			long rounded = Math.round(seconds);
			return String.format(Locale.ROOT, "%d:%02d", rounded / 60, rounded % 60);
		}
	}

	private static String moveName(String move, int count, boolean compact) {
		if (compact) {
			String label = switch (move) {
				case "Booch" -> "B";
				case "Single" -> "S";
				case "Cascade single" -> "CS";
				case "Double" -> "D";
				case "Triple" -> "T";
				case "Bingo" -> "Bi";
				case "Donkey" -> "Dk";
				case "Vegas" -> "V";
				case "Booch-donkey" -> "B-Dk";
				case "Booch-Vegas" -> "B-V";
				default -> move;
			};
			return (count == 1 ? "" : count) + label;
		}
		if (move.equals("Single") || move.equals("Booch")) return move;
		if (move.startsWith("Booch-") && count == 1) return move;
		String label = move.equals("Triple") ? "Trip" : move;
		return count + " " + label + (count == 1 ? "" : move.equals("Booch-Vegas") ? "es" : "s");
	}

	static Line line(boolean booch, int triples, boolean single, int tripleSeconds, int singleSeconds) {
		return line(booch, 0, triples, 0, single, tripleSeconds, singleSeconds, 0, 0);
	}

	static Line line(boolean booch, int donkeys, int triples, boolean single, int tripleSeconds, int singleSeconds, int donkeySeconds) {
		return line(booch, donkeys, triples, 0, single, tripleSeconds, singleSeconds, donkeySeconds, 0);
	}

	/**
	 * {@code donkeys} Booch-donkeys first (each a Booch then a x5), then the triples, the doubles and the
	 * single. A double scores 2 x the board and leaves a 125 board, like a Booch (Jared, 21 Nov 2026).
	 */
	static Line line(boolean booch, int donkeys, int triples, int doubles, boolean single, int tripleSeconds, int singleSeconds,
					 int donkeySeconds, int doubleSeconds) {
		List<Step> steps = new ArrayList<>();
		int board = START_BOARD, points = 0, t = 0;
		for (int i = 0; i < donkeys; i++) {
			t += BOOCH_SECONDS + donkeySeconds;
			points += 5 * (points == 0 ? START_BOARD : BOOCH_BOARD);
			board = TRIPLE_BOARD;
			steps.add(new Step(donkeys == 1 ? "Booch-donkey" : "Booch-donkey " + (i + 1), t, points));
		}
		boolean opening = booch && donkeys == 0;
		if (opening) { t += BOOCH_SECONDS; steps.add(new Step("Booch", t, points)); }
		for (int i = 0; i < triples; i++) {
			points += 3 * board;
			t += tripleSeconds;
			board = TRIPLE_BOARD;
			steps.add(new Step("Triple " + (i + 1), t, points));
		}
		for (int i = 0; i < doubles; i++) {
			points += 2 * board;
			board = BOOCH_BOARD;
			t += doubleSeconds;
			steps.add(new Step("Double " + (i + 1), t, points));
		}
		if (single) { points += board; t += singleSeconds; steps.add(new Step("Single", t, points)); }
		return new Line(opening, donkeys, triples, doubles, 0, 0, single, t, points, List.copyOf(steps));
	}

	/** The three fastest lines (see the full version below), with only triples and a finishing single. */
	static List<Line> options(double needed, int tripleSeconds, int singleSeconds) {
		return options(needed, tripleSeconds, singleSeconds, -1);
	}

	static List<Line> options(double needed, int tripleSeconds, int singleSeconds, int donkeySeconds) {
		return options(needed, tripleSeconds, singleSeconds, donkeySeconds, -1);
	}

	/** As above; a move whose time is -1 (left blank in Options) is never used. */
	static List<Line> options(double needed, int tripleSeconds, int singleSeconds, int donkeySeconds, int doubleSeconds) {
		return options(needed, tripleSeconds, singleSeconds, donkeySeconds, doubleSeconds, -1, -1);
	}

	/** Every combo scores on the current board; the first scoring board is always 71. */
	static List<Line> options(double needed, int tripleSeconds, int singleSeconds, int donkeySeconds,
			int doubleSeconds, int bingoSeconds, int vegasSeconds) {
		return options(needed, tripleSeconds, singleSeconds, donkeySeconds, doubleSeconds, bingoSeconds, vegasSeconds, BOOCH_SECONDS);
	}

	static List<Line> options(double needed, int tripleSeconds, int singleSeconds, int donkeySeconds,
			int doubleSeconds, int bingoSeconds, int vegasSeconds, int boochSeconds) {
		return options(needed, tripleSeconds, singleSeconds, donkeySeconds, doubleSeconds, bingoSeconds, vegasSeconds,
				boochSeconds, -1);
	}

	/**
	 * As above, plus a cascade single: 1 x the board, leaving a 125 board. Unlike the finishing single it
	 * can go anywhere, since the board is set up to keep playing, so it takes its own, longer time.
	 */
	static List<Line> options(double needed, int tripleSeconds, int singleSeconds, int donkeySeconds,
			int doubleSeconds, int bingoSeconds, int vegasSeconds, int boochSeconds, int cascadeSeconds) {
		MoveTimes times = new MoveTimes(singleSeconds, cascadeSeconds, doubleSeconds, tripleSeconds,
				bingoSeconds, donkeySeconds, vegasSeconds);
		return options(needed, times, times, boochSeconds);
	}

	static List<Line> options(double needed, MoveTimes starting, MoveTimes consecutive, double boochSeconds) {
		if (!Double.isFinite(needed) || needed <= 0) return List.of();
		var queue = new PriorityQueue<Search>((a, b) -> a.seconds != b.seconds
				? Double.compare(a.seconds, b.seconds) : Integer.compare(b.points, a.points));
		Map<SearchKey, Double> fastest = new HashMap<>();
		Search start = new Search(START_BOARD, 0, 0, false, null, null);
		queue.add(start);
		// Cascade singles build the next board and cannot finish a line.
		List<Search> best = new ArrayList<>();
		java.util.Set<String> mixes = new java.util.HashSet<>();
		while (!queue.isEmpty() && best.size() < LINES) {
			Search current = queue.remove();
			if (current.points >= needed) {
				if (mixes.add(current.mix())) best.add(current);
				continue;
			}
			SearchKey key = current.key();
			Double seen = fastest.get(key);
			if (seen != null && seen < current.seconds) continue;
			MoveTimes times = current.starting() ? starting : consecutive;
			for (Move move : Move.values()) {
				if (move == Move.BOOCH && (current.points == 0 || current.move == Move.BOOCH)) continue;
				double duration = move == Move.BOOCH ? boochSeconds : times.seconds(move);
				if (!Double.isFinite(duration) || duration <= 0) continue;
				int points = current.points + move.multiplier * current.board;
				if (move == Move.SINGLE && points < needed) continue; // singles finish the line
				if (move == Move.CASCADE && points >= needed) continue;
				double seconds = current.seconds + duration;
				Search next = new Search(move.board, points, seconds, current.booch || move == Move.BOOCH, current, move);
				if (points >= needed) { queue.add(next); continue; }
				SearchKey nextKey = next.key();
				Double previous = fastest.get(nextKey);
				if (previous == null || seconds < previous) { fastest.put(nextKey, seconds); queue.add(next); }
			}
		}
		List<Line> lines = new ArrayList<>();
		for (Search result : best) lines.add(result.line());
		lines.sort(java.util.Comparator.comparingDouble(Line::seconds).thenComparing(
				java.util.Comparator.comparingInt(Line::points).reversed()));
		return List.copyOf(lines);
	}

	private enum Move {
		SINGLE(1, BOOCH_BOARD, "Single"), DOUBLE(2, BOOCH_BOARD, "Double"),
		TRIPLE(3, TRIPLE_BOARD, "Triple"), BINGO(4, TRIPLE_BOARD, "Bingo"),
		DONKEY(5, TRIPLE_BOARD, "Donkey"), VEGAS(6, TRIPLE_BOARD, "Vegas"),
		BOOCH(0, BOOCH_BOARD, "Booch"), CASCADE(1, BOOCH_BOARD, "Cascade single");
		final int multiplier, board;
		final String label;
		Move(int multiplier, int board, String label) { this.multiplier = multiplier; this.board = board; this.label = label; }
	}

	private record SearchKey(int board, int points, boolean booch, boolean starting) { }
	private record Search(int board, int points, double seconds, boolean booch, Search previous, Move move) {
		boolean starting() { return points == 0 || move == Move.BOOCH; }
		SearchKey key() { return new SearchKey(board, points, booch, starting()); }
		/** How many of each move, Booches aside. */
		String mix() {
			int[] counts = new int[Move.values().length];
			for (Search node = this; node.previous != null; node = node.previous)
				if (node.move != Move.BOOCH) counts[node.move.ordinal()]++;
			return java.util.Arrays.toString(counts);
		}
		Line line() {
			List<Search> path = new ArrayList<>();
			for (Search node = this; node.previous != null; node = node.previous) path.add(node);
			java.util.Collections.reverse(path);
			int[] counts = new int[Move.values().length];
			List<Step> steps = new ArrayList<>();
			for (Search node : path) {
				int count = ++counts[node.move.ordinal()];
				String label = node.move.label;
				if (node.move != Move.BOOCH && node.move != Move.SINGLE) label += " " + count;
				steps.add(new Step(label, node.seconds, node.points));
			}
			return new Line(booch, counts[Move.DONKEY.ordinal()], counts[Move.TRIPLE.ordinal()], counts[Move.DOUBLE.ordinal()],
					counts[Move.BINGO.ordinal()], counts[Move.VEGAS.ordinal()], counts[Move.SINGLE.ordinal()] > 0,
					seconds, points, List.copyOf(steps));
		}
	}
}

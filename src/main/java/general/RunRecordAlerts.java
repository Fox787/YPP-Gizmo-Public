package main.java.general;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Den entry totals and existing DR records alert live; first DR records wait for the best result. */
final class RunRecordAlerts {
	static final long SETTLE_MS = 5_000;
	record Run(String voyage, String ocean, long arrival) {
		Run { if (ocean != null) ocean = ocean.toLowerCase(java.util.Locale.ROOT); }
	}
	private record Category(int crew, String kind, List<String> individual) { }
	private record Benchmark(int crew, String kind) { }
	private record Result(int value, String time, List<String> pirates, int[] loot, Map<String, int[]> shares, List<Integer> scores) { }
	final Run run;
	private final VoyageRecords records;
	private final Map<Category, Result> best = new LinkedHashMap<>();
	private final Map<Category, Integer> announced = new LinkedHashMap<>();
	private final Map<Benchmark, Integer> beforeRun = new LinkedHashMap<>();
	/** One snapshot per completed forage; rescans replace it rather than adding loot twice. */
	private final Map<Long, Map<String, int[]>> denForages = new LinkedHashMap<>();
	private boolean unassignedTopTierOnly;
	private long denRevision, checkedDenRevision = -1;
	private List<String> checkedDenCrew = List.of();
	private long ended;
	/** A report came in after the end (a Den's last one comes just after the lair is plundered). */
	private boolean reportSinceEnd;

	RunRecordAlerts(VoyageRecords records, Run run) {
		this.records = records;
		this.run = run;
		for (VoyageRecords.Record record : records.forVoyage(run.voyage))
			beforeRun.merge(new Benchmark(record.crewSize, record.kind), record.value, Math::max);
	}

	String compare(int crew, String kind, int value, String time, List<String> pirates, int[] loot) {
		return compare(crew, kind, value, time, pirates, loot, Map.of());
	}

	String compare(int crew, String kind, int value, String time, List<String> pirates, int[] loot, Map<String, int[]> shares) {
		return compare(crew, kind, value, time, pirates, loot, shares, null);
	}

	String compare(int crew, String kind, int value, String time, List<String> pirates, int[] loot,
	               Map<String, int[]> shares, List<Integer> scores) {
		if (ended != 0) reportSinceEnd = true;
		if (!VoyageRecords.DR_CHESTS.equals(kind) && !VoyageRecords.DR_SCORE.equals(kind)
				&& !VoyageRecords.TH_CHESTS.equals(kind) && !VoyageRecords.TH_SCORE.equals(kind))
			return records.compare(run.voyage, run.ocean, crew, kind, value, time, pirates, loot, shares, scores);
		Category category = new Category(crew, kind, crew == 0 ? List.copyOf(pirates) : List.of());
		Result previous = best.get(category);
		if (value > 0 && (previous == null || value > previous.value)) {
			Map<String, int[]> copy = new LinkedHashMap<>();
			shares.forEach((pirate, tiers) -> copy.put(pirate, tiers.clone()));
			best.put(category, new Result(value, time, List.copyOf(pirates), loot.clone(), copy,
					scores == null ? null : List.copyOf(scores)));
		}
		if (beforeRun.getOrDefault(new Benchmark(crew, kind), 0) > 0
				&& value > announced.getOrDefault(category, 0) && isBest(category, value)) {
			announced.put(category, value);
			return records.compare(run.voyage, run.ocean, crew, kind, value, time, pirates, loot, shares, scores);
		}
		return "";
	}

	private boolean isBest(Category category, int value) {
		return best.entrySet().stream().noneMatch(other -> other.getKey().crew == category.crew
				&& other.getKey().kind.equals(category.kind) && other.getValue().value > value);
	}

	void denForage(StationClock.Period period, Map<String, int[]> shares) {
		if (!"woodhallow".equals(run.voyage) && !"cursedIsles".equals(run.voyage)) return;
		if (run.arrival <= 0 || period == null || !period.closed() || period.start < run.arrival) {
			unassignedTopTierOnly |= shares.values().stream().anyMatch(VoyageRecords::topTierOnly);
			return;
		}
		Map<String, int[]> copy = new LinkedHashMap<>();
		shares.forEach((pirate, tiers) -> copy.put(pirate, tiers.clone()));
		Map<String, int[]> previous = denForages.get(period.start);
		if (previous != null && previous.keySet().equals(copy.keySet()) && previous.entrySet().stream()
				.allMatch(share -> java.util.Arrays.equals(share.getValue(), copy.get(share.getKey())))) return;
		denForages.put(period.start, copy);
		denRevision++;
	}

	boolean needsForageReview() {
		return unassignedTopTierOnly || denForages.values().stream()
				.flatMap(shares -> shares.values().stream()).anyMatch(VoyageRecords::topTierOnly);
	}

	/** Entry records can be beaten during the Den, while the report is still available to screenshot. */
	List<String> denEntryRecords(ChatLog.Run entry) {
		if (!"woodhallow".equals(run.voyage) || entry == null || entry.finished()
				|| entry.recordCrew().isEmpty() || denForages.isEmpty()) return List.of();
		if (denRevision == checkedDenRevision && checkedDenCrew.equals(entry.recordCrew())) return List.of();
		checkedDenRevision = denRevision;
		checkedDenCrew = entry.recordCrew();
		ChatLog.Run total = entry.copy();
		java.util.Arrays.fill(total.tiers, 0);
		Map<String, int[]> shares = new LinkedHashMap<>();
		denForages.values().forEach(forage -> forage.forEach((pirate, tiers) -> {
			int[] own = shares.computeIfAbsent(pirate, name -> new int[3]);
			for (int tier = 0; tier < 3; tier++) {
				own[tier] += tiers[tier];
				total.tiers[tier] += tiers[tier];
			}
		}));
		return List.of(records.check(total, run.ocean, shares, needsForageReview()).split("\n"));
	}

	void end(long at) { if (ended == 0) ended = at; }
	/** Over, and either a report came in after that (a Den's last one) or long enough has passed for one to. */
	boolean ready(long now) { return ended != 0 && (reportSinceEnd || now - ended >= SETTLE_MS); }

	List<String> finish() {
		List<String> lines = new java.util.ArrayList<>();
		best.forEach((category, result) -> {
			if (announced.getOrDefault(category, 0) >= result.value || !isBest(category, result.value)) return;
			lines.add(records.compare(run.voyage, run.ocean, category.crew, category.kind, result.value,
					result.time, result.pirates, result.loot, result.shares, result.scores));
			announced.put(category, result.value);
		});
		return lines;
	}
}

package main.java.general;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saves every scanned duty report, with station timings, the moment it is scanned, so nothing
 * depends on reaching a booty division or staying logged in.
 *
 * One file per run under the data folder, in &lt;ocean&gt;/runs/run_&lt;start&gt;_&lt;pirate&gt;.jsonl, one JSON line per
 * station period. A run starts on a voyage arrival (or with the first report if no arrival is known)
 * and stays open across restarts. Booty exports link up to the ten most recent pending run files;
 * dropping a pending link does not delete its report. Boarding a vessel separately trims the
 * logged-in pirate's run files to the newest {@link #KEEP_RUNS}.
 */
public final class RunLog {

	private static final String CURRENT = "runlog.current", PENDING = "runlog.pending";
	private static final String PENDING_BANK = PENDING + ".bank";
	private static final int MAX_PENDING_RUNS = 10;
	private static final String ARRIVAL = "runlog.arrival", LAST_UNTIMED = "runlog.lastUntimed";
	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
	private static final Pattern REPORT_TIME = Pattern.compile("\"(scanned_at|ended_at)\":\"([^\"]+)\"");
	private static final Pattern REPORT_VOYAGE = Pattern.compile("\"voyage\":\"([^\"]+)\"");
	private static final Pattern LOOT_ROW = Pattern.compile(
			"\\{\"station\":\"(Foraging|Treasure Haul)\",\"pirate\":\"([^\"]+)\",[^{}]*?\"tokens\":\\[(\\d+),(\\d+),(\\d+)\\]");
	// Field order matches toJson; timing details after seconds are optional.
	private static final Pattern SCORE_ROW = Pattern.compile(
			"\\{\"station\":\"([^\"]+)\",\"pirate\":\"([^\"]+)\",\"rating\":(?:\"([^\"]*)\"|null),"
			+ "\"score\":(-?\\d+),\"tokens\":\\[([^\\]]*)\\],\"seconds\":(null|[\\d.]+)([^{}]*)\\}");
	private static final Pattern NAV_POINTS = Pattern.compile("\"navigation_points\":([\\d.]+)");
	private static final Pattern SAVED_RATE = Pattern.compile("\"score_per_minute\":(-?[\\d.]+)");

	static final int KEEP_RUNS = 10;

	private final Preferences prefs;
	private Path boutLog;
	private final java.util.Set<String> savedBouts = new java.util.HashSet<>();
	private static final Pattern BOUT_KEY = Pattern.compile("\"baron_started\":(\\d+),\"number\":(\\d+)");

	public RunLog(Preferences prefs) { this.prefs = prefs; }

	/** Independent of duty-report scans and booty exports; one completed stage per line. */
	void recordBaronBouts(BaronClock clock, GameLog.Info game) throws IOException {
		if (game == null || game.pirate == null || game.ocean == null) return;
		long started = clock.start();
		List<BaronClock.BoutTiming> bouts = clock.bouts();
		if (bouts.stream().noneMatch(bout -> bout.end() > 0)) return;
		Path output = GameLog.dataFolder().resolve(game.ocean.toLowerCase(Locale.ROOT))
				.resolve("baron_bouts_" + game.pirate + ".jsonl");
		GameLog.requireOutputPath(output);
		if (!output.equals(boutLog)) {
			savedBouts.clear();
			if (Files.exists(output)) {
				try (var reader = Files.newBufferedReader(output, StandardCharsets.UTF_8)) {
					String line;
					while ((line = reader.readLine()) != null) {
						Matcher key = BOUT_KEY.matcher(line);
						if (line.endsWith("}") && key.find()) savedBouts.add(key.group(1) + ":" + key.group(2));
					}
				}
			}
			boutLog = output;
		}
		for (var bout : bouts) {
			String key = started + ":" + bout.number();
			if (bout.end() == 0 || savedBouts.contains(key)) continue;
			var json = new BootyDivision.Json().open().field("baron_started", started);
			writeBout(json, bout);
			json.field("observer", game.pirate).field("ocean", game.ocean).field("vessel_id", game.vesselId).close();
			Files.createDirectories(output.getParent());
			Files.writeString(output, json + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			savedBouts.add(key);
		}
	}

	private static void writeBout(BootyDivision.Json json, BaronClock.BoutTiming bout) {
		json.field("number", bout.number()).field("pirate", bout.pirate())
				.field("started", bout.start()).field("ended", bout.end() > 0 ? bout.end() : null)
				.field("seconds", bout.end() > 0 ? Math.max(0, bout.end() - bout.start()) / 1000.0 : null)
				.field("crew_size", bout.crew() > 0 ? bout.crew() : null).field("difficulty", bout.difficulty())
				.field("outcome", bout.outcome()).field("start_source", bout.startSource());
	}

	/** Saved reports from the latest run, independent of the editable DR tree and export queue. */
	DRPersistantData latestReports() throws IOException {
		GameLog.Info game = GameLog.read();
		Path file = game != null && game.pirate != null && game.ocean != null
				? latestRun(game.pirate, game.ocean) : current();
		return readReports(file);
	}

	Path latestRun(String pirate, String ocean) throws IOException {
		Path directory = GameLog.dataFolder().resolve(ocean.toLowerCase(Locale.ROOT)).resolve("runs");
		if (!Files.isDirectory(directory)) return null;
		Pattern name = Pattern.compile("run_(\\d{8}-\\d{6})(?:-(\\d+))?_" + Pattern.quote(pirate) + "\\.jsonl",
				Pattern.CASE_INSENSITIVE);
		Path latest = null;
		String stamp = "";
		int copy = 0;
		try (var files = Files.newDirectoryStream(directory, "run_*.jsonl")) {
			for (Path file : files) {
				Matcher match = name.matcher(file.getFileName().toString());
				if (!match.matches() || !Files.isRegularFile(file)) continue;
				int suffix = match.group(2) == null ? 1 : Integer.parseInt(match.group(2));
				if (match.group(1).compareTo(stamp) > 0 || (match.group(1).equals(stamp) && suffix > copy)) {
					latest = file;
					stamp = match.group(1);
					copy = suffix;
				}
			}
		}
		return latest;
	}

	static DRPersistantData readReports(Path file) throws IOException {
		DRPersistantData result = new DRPersistantData();
		if (file == null || !Files.exists(file)) return result;
		try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			String line;
			while ((line = reader.readLine()) != null) {
				// A client may still be appending the last line. Never use a partial report.
				if (!line.endsWith("}")) continue;
				int rows = line.indexOf("\"rows\":[");
				if (rows < 0) continue;
				DRGroupData report = new DRGroupData();
				Matcher voyage = REPORT_VOYAGE.matcher(line.substring(0, rows));
				if (voyage.find()) report.setActivity(switch (voyage.group(1)) {
					case "woodhallow" -> RecordChecker.DEN;
					case "cursedIsles" -> RecordChecker.CI;
					case "vampireLairs" -> RecordChecker.LAIR;
					default -> null;
				});
				ActivityTracker.Period timing = new ActivityTracker.Period();
				Matcher row = SCORE_ROW.matcher(line.substring(rows));
				while (row.find()) {
					double seconds = "null".equals(row.group(6)) ? 0 : Double.parseDouble(row.group(6));
					if (seconds > 0 && seconds * 1000 < ActivityTracker.MIN_SCORE_MS) continue;
					int[] tokens = row.group(5).isEmpty() ? null
							: Arrays.stream(row.group(5).split(",")).map(String::trim).mapToInt(Integer::parseInt).toArray();
					report.put(row.group(1), row.group(2), row.group(3), tokens, Integer.parseInt(row.group(4)));
					ActivityTracker.Row timed = new ActivityTracker.Row();
					timed.station = row.group(1);
					timed.pirate = row.group(2);
					timed.tokens = tokens;
					timed.score = Integer.parseInt(row.group(4));
					timed.ms = Math.round(seconds * 1000);
					timed.woodhallowNav = RecordChecker.DEN.equals(report.getActivity()) && "Navigating".equals(timed.station);
					if (timed.woodhallowNav) {
						Matcher points = NAV_POINTS.matcher(row.group(7));
						Matcher rate = SAVED_RATE.matcher(row.group(7));
						if (points.find()) timed.navFloor = Double.parseDouble(points.group(1));
						else if (rate.find()) timed.navFloor = Double.parseDouble(rate.group(1)) * seconds / 60 * DnavForecast.POINTS_PER_SCORE;
					}
					timing.rows.add(timed);
				}
				if (!report.isEmpty()) result.add(report, timing);
			}
		}
		return result;
	}

	/** Next report goes into a new run file (called on arriving at Woodhallow). */
	public void startNewRun() {
		prefs.remove(CURRENT);
		prefs.remove(ARRIVAL);
		prefs.remove(LAST_UNTIMED);
	}

	/**
	 * Gizmo started while already at Woodhallow: keep adding to the current run if it was written
	 * in the last 90 minutes (a restart or reconnect mid-run), otherwise start a new one.
	 */
	public void startNewRunUnlessRecent() {
		Path cur = current();
		try {
			if (cur != null && Files.exists(cur)
					&& System.currentTimeMillis() - Files.getLastModifiedTime(cur).toMillis() < 90 * 60_000L) return;
		} catch (IOException ignored) { }
		startNewRun();
	}

	static String voyageOf(DRGroupData report) {
		String activity = RecordChecker.activityOf(report);
		if (RecordChecker.DEN.equals(activity)) return "woodhallow";
		if (RecordChecker.CI.equals(activity)) return "cursedIsles";
		if (RecordChecker.LAIR.equals(activity)) return "vampireLairs";
		return null;
	}

	/** Archives confirmed missing chests without adding a duty report or opening a tracked run. */
	static Path writeUnobservedRun(Path divisionFolder, BootyDivision division, String pirate, int[] tiers)
			throws IOException {
		String name = "run_" + division.chat.openedAt.format(STAMP) + "_" + (pirate == null ? "unknown" : pirate) + "_unobserved";
		Path folder = divisionFolder.resolve("runs");
		Path file = folder.resolve(name + ".jsonl");
		BootyDivision.Json j = new BootyDivision.Json();
		j.open();
		j.field("run", name);
		j.field("pirate", null);
		j.field("ocean", division.ocean());
		j.field("voyage", null);
		j.field("scanned_at", null);
		j.field("started", null);
		j.field("started_at", null);
		j.field("ended", null);
		j.field("ended_at", null);
		j.field("period_from_chat_log", false);
		j.key("rows").openArray().closeArray();
		j.field("chest_count", java.util.Arrays.stream(tiers).sum());
		j.key("chests_taken_aboard").openArray();
		for (int count : tiers) j.value(count);
		j.closeArray();
		j.field("source", "division_reconciliation");
		j.field("division_opened_at", division.chat.openedAt.toString());
		j.close();

		GameLog.requireOutputPath(folder);
		Files.createDirectories(folder);
		Path staged = Files.createTempFile(folder, name, ".tmp");
		try {
			Files.writeString(staged, j + "\n", StandardCharsets.UTF_8);
			try {
				Files.move(staged, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(staged, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(staged);
		}
		return file;
	}

	Path recordUntimed(DRGroupData report, String voyage, long arrival) throws IOException {
		ActivityTracker.Period period = untimedPeriod(report, System.currentTimeMillis());
		String key = Integer.toHexString(report.toString(true, false, true).hashCode());
		return record(period, voyage, arrival, key);
	}

	static ActivityTracker.Period untimedPeriod(DRGroupData report, long scannedAt) {
		ActivityTracker.Period period = new ActivityTracker.Period();
		period.start = period.end = scannedAt;
		report.data.forEach((station, pirates) -> pirates.values().forEach(pirate -> {
			ActivityTracker.Row row = new ActivityTracker.Row();
			row.station = station;
			row.pirate = pirate.getName();
			row.rating = pirate.getRating();
			row.score = pirate.getTokenScore();
			row.tokens = pirate.getTokens();
			period.rows.add(row);
		}));
		return period;
	}

	/** Appends one timed report, reusing the file for this arrival after a restart. */
	Path record(ActivityTracker.Period period, String voyage, long arrival) throws IOException {
		return record(period, voyage, arrival, null);
	}

	private Path record(ActivityTracker.Period period, String voyage, long arrival, String untimedKey) throws IOException {
		GameLog.Info game = GameLog.read();
		String pirate = game == null || game.pirate == null ? "unknown" : game.pirate;
		String ocean = game == null || game.ocean == null ? "unknown" : game.ocean;
		Path directory = GameLog.dataFolder().resolve(ocean.toLowerCase(Locale.ROOT)).resolve("runs")
				.toAbsolutePath().normalize();
		Path file = current();
		boolean newRun = file == null || !directory.equals(file.getParent()) || !thisPirate(file, pirate, ocean)
				|| (arrival > 0 && prefs.getLong(ARRIVAL, 0) != arrival);
		if (!newRun && untimedKey != null && untimedKey.equals(prefs.get(LAST_UNTIMED, ""))) return null;

		GameLog.requireOutputPath(directory);
		Files.createDirectories(directory);
		if (newRun) file = createRun(directory, pirate, arrival > 0 ? arrival : period.end);
		GameLog.requireOutputPath(file);
		try {
			Files.writeString(file, toJson(period, pirate, ocean, file, voyage) + "\n", StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			if (newRun) Files.deleteIfExists(file);
			throw e;
		}
		prefs.put(CURRENT, file.toString());
		prefs.putLong(ARRIVAL, arrival);
		if (untimedKey == null) prefs.remove(LAST_UNTIMED);
		else prefs.put(LAST_UNTIMED, untimedKey);
		addPending(file);
		return file;
	}

	private static Path createRun(Path directory, String pirate, long start) throws IOException {
		String prefix = "run_" + LocalDateTime.ofInstant(Instant.ofEpochMilli(start), ZoneId.systemDefault()).format(STAMP);
		for (int copy = 1; ; copy++) {
			String suffix = copy == 1 ? "" : "-" + copy;
			try {
				return Files.createFile(directory.resolve(prefix + suffix + "_" + pirate + ".jsonl"));
			} catch (FileAlreadyExistsException ignored) { }
		}
	}

	private static boolean thisPirate(Path file, String pirate, String ocean) {
		Path directory = file.getParent();
		return directory != null && directory.getParent() != null && directory.getParent().getFileName() != null
				&& ocean.equalsIgnoreCase(directory.getParent().getFileName().toString())
				&& file.getFileName().toString().toLowerCase(Locale.ROOT)
						.endsWith("_" + pirate.toLowerCase(Locale.ROOT) + ".jsonl");
	}

	/** Pending reports whose timestamps fall within this division's observed voyage. */
	static List<Path> forDivision(List<Path> files, ChatLog.Segment chat) throws IOException {
		if (chat == null || chat.startedAt == null || chat.openedAt == null) return files;
		List<Path> matching = new ArrayList<>();
		for (Path file : files) {
			if (!Files.isRegularFile(file)) continue;
			try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				String line;
				while ((line = reader.readLine()) != null) {
					LocalDateTime time = reportTime(line);
					if (time != null && !time.isBefore(chat.startedAt) && !time.isAfter(chat.openedAt)) {
						matching.add(file);
						break;
					}
				}
			}
		}
		return matching;
	}

	/** Run files for this pirate and ocean that have yet to be linked to an export. */
	List<Path> pending(String pirate, String ocean) {
		String name = pirate == null ? "unknown" : pirate;
		String sea = ocean == null ? "unknown" : ocean;
		return pending().stream().filter(file -> thisPirate(file, name, sea)).toList();
	}

	/** Uses scans only when all three earned tiers match retained cargo plus hold-full losses. */
	static Map<String, int[]> pirateLoot(List<Path> files, ChatLog.Run run, LocalDateTime end) {
		return lootEvidence(files, run, end).shares();
	}

	record LootEvidence(Map<String, int[]> shares, boolean topTierOnly) { }

	static LootEvidence lootEvidence(List<Path> files, ChatLog.Run run, LocalDateTime end) {
		int[] earned = run.recordTiers();
		if (run.voyage == null || run.arrivedAt == null || end == null || Arrays.stream(earned).sum() <= 0)
			return new LootEvidence(Map.of(), false);
		String station = "vampireLairs".equals(run.voyage) ? "Treasure Haul" : "Foraging";
		Map<String, int[]> byPirate = new LinkedHashMap<>();
		int[] total = new int[3];
		boolean topTierOnly = false;
		for (Path file : files) {
			try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				String report;
				while ((report = reader.readLine()) != null) {
					if (!report.endsWith("}")) continue;
					Matcher voyage = REPORT_VOYAGE.matcher(report);
					if (voyage.find() && !run.voyage.equals(voyage.group(1))) continue;
					LocalDateTime time = reportTime(report);
					if (time == null || time.isBefore(run.arrivedAt) || !time.isBefore(end)) continue;
					Matcher row = LOOT_ROW.matcher(report);
					while (row.find()) {
						if (!station.equals(row.group(1)) && !("woodhallow".equals(run.voyage) && "Treasure Haul".equals(row.group(1)))) continue;
						int[] loot = byPirate.computeIfAbsent(row.group(2), name -> new int[3]);
						int[] own = new int[3];
						for (int tier = 0; tier < 3; tier++) {
							int count = Integer.parseInt(row.group(5 - tier));
							own[tier] = count;
							loot[tier] += count;
							total[tier] += count;
						}
						if ("Foraging".equals(row.group(1))) topTierOnly |= VoyageRecords.topTierOnly(own);
					}
				}
			} catch (IOException | DateTimeParseException | NumberFormatException e) {
				return new LootEvidence(Map.of(), topTierOnly);
			}
		}
		return new LootEvidence(Arrays.equals(total, earned) ? byPirate : Map.of(), topTierOnly);
	}

	private static LocalDateTime reportTime(String report) {
		Matcher time = REPORT_TIME.matcher(report);
		boolean timed = report.contains("\"period_from_chat_log\":true") || report.contains("\"period_timed\":true");
		while (time.find()) {
			if (!timed || "ended_at".equals(time.group(1))) return LocalDateTime.parse(time.group(2));
		}
		return null;
	}

	void clearPending(List<Path> exported) {
		List<Path> remaining = pending();
		remaining.removeAll(exported);
		savePending(remaining);
		Path file = current();
		if (file != null && exported.contains(file)) startNewRun();
	}

	/**
	 * Deletes this pirate's run files on this ocean beyond the newest KEEP_RUNS, whether or not a booty
	 * division has linked them. The run being written always stays. Returns the files deleted.
	 */
	List<Path> trimRuns(String pirate, String ocean) throws IOException {
		if (pirate == null || ocean == null) return List.of();
		Path directory = GameLog.dataFolder().resolve(ocean.toLowerCase(Locale.ROOT)).resolve("runs")
				.toAbsolutePath().normalize();
		if (!Files.isDirectory(directory)) return List.of();
		GameLog.requireOutputPath(directory);
		Pattern name = Pattern.compile("run_(\\d{8}-\\d{6})(?:-(\\d+))?_" + Pattern.quote(pirate) + "(?:_unobserved)?\\.jsonl",
				Pattern.CASE_INSENSITIVE);
		record Run(Path file, String start, int copy) { }
		List<Run> runs = new ArrayList<>();
		try (var files = Files.newDirectoryStream(directory, "run_*.jsonl")) {
			for (Path file : files) {
				Matcher match = name.matcher(file.getFileName().toString());
				if (match.matches() && Files.isRegularFile(file))
					runs.add(new Run(file, match.group(1), match.group(2) == null ? 1 : Integer.parseInt(match.group(2))));
			}
		}
		Path current = current();
		runs.sort(java.util.Comparator.comparing((Run run) -> run.file().equals(current))
				.thenComparing(Run::start).thenComparingInt(Run::copy).reversed());
		List<Path> deleted = new ArrayList<>();
		try {
			for (Run run : runs.subList(Math.min(KEEP_RUNS, runs.size()), runs.size()))
				if (Files.deleteIfExists(run.file())) deleted.add(run.file());
		} finally {
			// A pending file that is gone would make pirateLoot reject the remaining reports too.
			List<Path> remaining = pending();
			if (remaining.removeAll(deleted)) savePending(remaining);
		}
		return deleted;
	}

	private Path current() {
		String value = prefs.get(CURRENT, "");
		return value.isEmpty() ? null : Paths.get(value).toAbsolutePath().normalize();
	}

	private List<Path> pending() {
		List<Path> files = new ArrayList<>();
		int bank = prefs.getInt(PENDING_BANK, -1);
		String paths;
		if (bank == 0 || bank == 1) {
			String prefix = pendingPrefix(bank);
			StringBuilder joined = new StringBuilder();
			int count = prefs.getInt(prefix + "count", 0);
			for (int i = 0; i < count; i++) joined.append(prefs.get(prefix + i, ""));
			paths = joined.toString();
		} else {
			// Existing installations stored the entire list in a single value.
			paths = prefs.get(PENDING, "");
		}
		for (String value : paths.split("\\|"))
			if (!value.isEmpty()) files.add(Paths.get(value).toAbsolutePath().normalize());
		if (files.size() > MAX_PENDING_RUNS) {
			files = new ArrayList<>(files.subList(files.size() - MAX_PENDING_RUNS, files.size()));
			savePending(files);
		}
		return files;
	}

	private void addPending(Path file) {
		List<Path> files = pending();
		if (!files.contains(file)) {
			files.add(file);
			savePending(files);
		}
	}

	private void savePending(List<Path> paths) {
		List<Path> recent = paths.subList(Math.max(0, paths.size() - MAX_PENDING_RUNS), paths.size());
		String joined = String.join("|", recent.stream().map(Path::toString).toList());
		int previous = prefs.getInt(PENDING_BANK, -1);
		int bank = previous == 0 ? 1 : 0;
		removePendingParts(bank);
		String prefix = pendingPrefix(bank);
		int count = 0;
		for (int from = 0; from < joined.length(); ) {
			int to = Math.min(joined.length(), from + Preferences.MAX_VALUE_LENGTH);
			if (to < joined.length() && Character.isHighSurrogate(joined.charAt(to - 1))) to--;
			prefs.put(prefix + count++, joined.substring(from, to));
			from = to;
		}
		prefs.putInt(prefix + "count", count);
		// Publish only once every part is saved; retain the legacy list until this succeeds.
		prefs.putInt(PENDING_BANK, bank);
		prefs.remove(PENDING);
		if (previous == 0 || previous == 1) removePendingParts(previous);
	}

	private static String pendingPrefix(int bank) { return PENDING + "." + bank + "."; }

	private void removePendingParts(int bank) {
		String prefix = pendingPrefix(bank);
		int count = prefs.getInt(prefix + "count", 0);
		for (int i = 0; i < count; i++) prefs.remove(prefix + i);
		prefs.remove(prefix + "count");
	}

	void recordRatings(ActivityTracker.Period period) throws IOException {
		Path output = GameLog.dataFolder().resolve("dr_ratings.jsonl");
		GameLog.requireOutputPath(output);
		Files.createDirectories(output.getParent());
		Files.writeString(output, ratingsJsonl(period), StandardCharsets.UTF_8,
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}

	void recordRatings(DRGroupData report, long scannedAt) throws IOException {
		recordRatings(untimedPeriod(report, scannedAt));
	}

	static String ratingsJsonl(ActivityTracker.Period period) {
		StringBuilder lines = new StringBuilder();
		for (ActivityTracker.Row row : period.rows) {
			var json = new BootyDivision.Json().open()
					.field("time", period.end)
					.field("periodMs", period.timedToTimer ? period.end - period.start : null)
					.field("station", row.station)
					.field("pirate", row.pirate)
					.field("rating", row.rating)
					.field("score", row.score);
			json.key("tokens").openArray();
			if (row.tokens != null) for (int token : row.tokens) json.value(token);
			json.closeArray()
					.field("ms", row.ms)
					.field("exact", row.exact)
					.field("perMin", row.exact ? Math.round(ActivityTracker.rate(row) * 1000) / 1000.0 : null)
					.close();
			lines.append(json).append('\n');
		}
		return lines.toString();
	}

	static String toJson(ActivityTracker.Period p, String pirate, String ocean, Path file, String voyage) {
		BootyDivision.Json j = new BootyDivision.Json();
		String name = file.getFileName().toString();
		j.open();
		j.field("run", name.endsWith(".jsonl") ? name.substring(0, name.length() - 6) : name);
		j.field("pirate", pirate);
		j.field("ocean", ocean);
		j.field("voyage", voyage);
		j.field("scanned_at", LocalDateTime.now().toString());
		j.field("started", p.start);
		j.field("started_at", LocalDateTime.ofInstant(Instant.ofEpochMilli(p.start), ZoneId.systemDefault()).toString());
		j.field("ended", p.end);
		j.field("ended_at", LocalDateTime.ofInstant(Instant.ofEpochMilli(p.end), ZoneId.systemDefault()).toString());
		j.field("period_from_chat_log", p.timedToTimer && "chat".equals(p.timingSource));
		j.field("period_timed", p.timedToTimer).field("timing_source", p.timingSource)
				.field("start_observed", p.startObserved);
		if (p.clientDeadline > 0) j.field("client_deadline", p.clientDeadline);
		if (p.gameLogConfirmedAt > 0) j.field("game_log_confirmed_at", p.gameLogConfirmedAt);
		if (!p.stationActivity.isEmpty()) {
			j.key("station_activity").openArray();
			for (var event : p.stationActivity)
				j.open().field("pirate", event.pirate()).field("activity_code", event.code()).field("observed", event.at()).close();
			j.closeArray();
		}
		if (!p.sceneReads.isEmpty()) {
			j.key("scene_reads").openArray();
			for (var read : p.sceneReads)
				j.open().field("observed", read.at()).field("readable", read.readable()).field("detail", read.detail()).close();
			j.closeArray();
		}
		if (!p.baronBouts.isEmpty()) {
			j.key("baron_bouts").openArray();
			for (var bout : p.baronBouts) {
				j.open();
				writeBout(j, bout);
				j.close();
			}
			j.closeArray();
		}
		if (!p.baronActivity.isEmpty()) {
			j.key("baron_activity").openArray();
			for (var visit : p.baronActivity) {
				j.open().field("pirate", visit.pirate()).field("activity", visit.activity().name().toLowerCase(java.util.Locale.ROOT))
						.field("activity_code", visit.code())
						.field("started", visit.start()).field("ended", visit.end()).close();
			}
			j.closeArray();
		}
		j.key("rows").openArray();
		for (ActivityTracker.Row r : p.rows) {
			j.open();
			j.field("station", r.station);
			j.field("pirate", r.pirate);
			j.field("rating", r.rating);
			j.field("score", r.score);
			j.key("tokens").openArray();
			if (r.tokens != null) for (int t : r.tokens) j.value(t);
			j.closeArray();
			j.field("seconds", r.ms > 0 ? r.ms / 1000.0 : null);
			if (!r.timingIssue.isEmpty()) j.field("timing_issue", r.timingIssue);
			if (r.sceneHaul) j.field("time_source", "scene_activity");
			j.field("score_per_minute", r.hasRate() ? Math.round(ActivityTracker.rate(r) * 100) / 100.0 : null);
			if (r.woodhallowNav) j.field("navigation_points", ActivityTracker.navPoints(r));
			j.close();
		}
		j.closeArray();
		j.close();
		return j.toString();
	}
}

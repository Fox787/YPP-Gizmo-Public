package main.java.general;

import java.awt.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.List;

/**
 * Times Woodhallow duty reports (only while "Score per minute" is on), from:
 *   - the client scene's state and server-adjusted deadline (StationClock), with game-log
 *     confirmation and chat fallback, so a pirate on one station gets the whole period;
 *   - this client's own game log: which puzzle the logged-in pirate entered and when (ownPuzzle,
 *     via RumbleClock), so your own split between Dnav and foraging is known;
 *   - the displayed duty report: each pirate's stations and scores.
 *   - the island scene, read every 250 ms from start: its occupants' station activity, role and name,
 *     and whether the fray is on, so other pirates' switches are timed too, and arriving at Woodhallow
 *     starts a new run.
 * The developers said reading the client is fine (Nov 2026): no game code or network data is changed.
 */
public final class ActivityTracker {

	/** A pirate's symbol changes, oldest first: {time, code}. */
	static final class PirateState {
		final List<long[]> changes = new ArrayList<>();
		final List<long[]> symbols = new ArrayList<>();
		long lastSeen;
		long roundStart = Long.MIN_VALUE;
		/** The symbol over their head right now (0 = none), for the live display. */
		int showing;

		int current() { return changes.isEmpty() ? 0 : (int) changes.get(changes.size() - 1)[1]; }

		/** The first station seen in this round gets the time from the start. */
		Map<Integer, Long> times(long start, long end) {
			Map<Integer, Long> times = new HashMap<>();
			int code = 0;
			long from = start;
			long stoppedAt = -1;
			boolean openingIdle = false;
			for (long[] change : changes) {
				long at = change[0];
				if (at < start - 1000) continue; // Chat timestamps and symbol lag can straddle the boundary.
				if (at >= end) break;
				int next = (int) change[1];
				if (next == 0) {
					if (code == 0) openingIdle = true;
					else if (stoppedAt < 0) stoppedAt = Math.max(from, at);
					continue;
				}
				// A late first observation is still useful: time it from the observation,
				// rather than rejecting both stations or inventing the missing opening.
				if (code == 0 && (openingIdle || at > start + SNAP_MS)) from = Math.max(start, at);
				if (next == code) { stoppedAt = -1; continue; }
				if (code != 0) {
					long boundary = stoppedAt >= 0 ? stoppedAt : Math.max(from, at);
					times.merge(code, boundary - from, Long::sum);
					from = Math.max(start, at);
				}
				code = next;
				stoppedAt = -1;
			}
			// Waiting rolls on only if the same station returns, or no other station follows.
			if (code != 0) times.merge(code, end - from, Long::sum);
			return times;
		}
	}

	static final long MAX_PERIOD_MS = 5 * 60_000L;
	private static final long SNAP_MS = 15_000;
	private static final int NAV = 10, FORAGE = 56;
	static final int POLL_MS = 250;
	private static final long SCENE_SEARCH_MS = 5_000;
	private static final long ACTIVE_DEN_SEARCH_MS = 60_000;
	static final long MAX_SCENE_GAP_MS = 2_000;
	private static final long HISTORY_MS = 6 * 3600_000L;

	record StationActivity(String pirate, int code, long at) { }
	record SceneRead(long at, boolean readable, String detail) { }
	private final List<StationActivity> stationActivity = new ArrayList<>();
	private final List<SceneRead> sceneReads = new ArrayList<>();
	private final Map<Long, StationClock.Period> watchedRounds = new LinkedHashMap<>();
	private final Set<Long> warnedRounds = new HashSet<>();
	private java.util.function.Consumer<String> onTimingWarning = unused -> { };
	private long lastPoll;
	private long lastSceneRoundStart = Long.MIN_VALUE;

	void setOnTimingWarning(java.util.function.Consumer<String> listener) { onTimingWarning = listener; }

	private String self = "";
	private final PirateState ownStations = new PirateState();
	private final Window window;
	private final StationClock clock;
	private final javax.swing.Timer timer;
	private final Map<String, PirateState> scenePirates = new LinkedHashMap<>();
	private long sceneTrackingSince = Long.MAX_VALUE;
	private Object scene;
	private long nextSceneSearch;
	private final ClientStationTiming clientTiming = new ClientStationTiming();

	void setSelf(String pirate) {
		String name = pirate == null ? "" : pirate;
		if (!self.equalsIgnoreCase(name)) ownStations.changes.clear();
		self = name;
	}

	void ownPuzzle(String object, long now) {
		int code = "NaviObject".equals(object) ? NAV : "ForageObject".equals(object) ? FORAGE : 0;
		if (code != 0) recordStation(ownStations, code, now);
	}

	/** Other pirates' station switches count from {@code now}: periods that began earlier stay "unknown". */
	void trackSceneFrom(long now) {
		scenePirates.clear();
		stationActivity.clear();
		sceneReads.clear();
		watchedRounds.clear();
		warnedRounds.clear();
		lastPoll = 0;
		lastSceneRoundStart = Long.MIN_VALUE;
		sceneTrackingSince = now;
	}

	private String lastReportKey;
	private String lastReportText;

	public ActivityTracker(Window window, StationClock clock) {
		this.window = window;
		this.clock = clock;
		this.timer = new javax.swing.Timer(POLL_MS, e -> poll(System.currentTimeMillis()));
	}

	/** Starts reading the scene; other pirates' switches are timed from now on. */
	public void start() {
		trackSceneFrom(System.currentTimeMillis());
		timer.start();
	}

	public void stop() { timer.stop(); }

	// ---------------------------------------------------------------- polling

	void poll(long now) {
		watchRound(now);
		StationClock.Period round = forestRound(now);
		if (round != null && lastSceneRoundStart != round.start) {
			lastSceneRoundStart = round.start;
			// Do not inherit the slower between-round discovery delay into the opening.
			if (scene == null || !RecordChecker.DEN.equals(SCENE_FIELDS.get(scene.getClass()).kind())) nextSceneSearch = now;
		}
		if (lastPoll != 0 && now - lastPoll > MAX_SCENE_GAP_MS) {
			recordSceneRead(false, "Scene polling paused", lastPoll + POLL_MS);
		}
		lastPoll = now;
		try {
			if (scene != null && !active(scene)) {
				scene = null;
				nextSceneSearch = now;
			}
			if (now >= nextSceneSearch) {
				Object found = findScene(window, 0);
				if (found != null) scene = found; // The view can be hidden during a puzzle.
				SceneFields cached = scene == null ? null : SCENE_FIELDS.get(scene.getClass());
				// An active Woodhallow scene remains valid even when a puzzle hides its view.
				boolean verifiedDen = cached != null && cached.active() != null && RecordChecker.DEN.equals(cached.kind());
				nextSceneSearch = now + (verifiedDen ? ACTIVE_DEN_SEARCH_MS : forestRound(now) != null ? 1_000 : SCENE_SEARCH_MS);
			}
			if (scene == null) { recordSceneRead(false, "Island scene unavailable", now); return; }
			SceneFields fields = SCENE_FIELDS.get(scene.getClass());
			if (fields.kind() == null || fields.occupants() == null) {
				recordSceneRead(false, "Island occupants unavailable", now);
				return;
			}
			boolean den = RecordChecker.DEN.equals(fields.kind());
			if (den) {
				if (now - lastAtWoodhallow > ARRIVAL_GAP_MS && onArrival != null)
					onArrival.accept(lastAtWoodhallow == 0);
				lastAtWoodhallow = now;
				// Establish the round before recording any occupant or scene observations in this poll.
				clientTiming.poll(scene, clock, now);
				watchRound(now);
				// Keep polling through frays: the first Baron haul can start before
				// its drums-open message arrives on the independent chat-log thread.
			}
			// Only Woodhallow's occupants are read (other pirates' station switches, for their score per minute).
			if (!den || now < sceneTrackingSince) {
				recordSceneRead(false, "Woodhallow scene unavailable", now);
				return;
			}
			if (!(fields.occupants().get(scene) instanceof Iterable<?> occupants)) {
				recordSceneRead(false, "Island occupants unreadable", now);
				return;
			}
			Set<String> present = new HashSet<>();
			String readError = null;
			for (Object info : occupants) {
				if (info == null) continue;
				OccupantFields occupant = OCCUPANT_FIELDS.get(info.getClass());
				if (occupant.npp()) continue;
				try {
					if (isBot(info, occupant.role())) continue;
					if (occupant.activity() == null || occupant.username() == null)
						throw new IllegalStateException("Pirate activity fields unavailable");
					int code = ((Number) occupant.activity().get(info)).intValue();
					Object name = occupant.username().get(info);
					if (name == null) throw new IllegalStateException("Pirate name unavailable");
					present.add(name.toString());
					observeSceneActivity(name.toString(), code, now);
				} catch (ReflectiveOperationException | RuntimeException e) {
					readError = "Pirate activity unreadable: " + e.getClass().getSimpleName();
				}
			}
			if (present.isEmpty()) readError = "No pirate activity available";
			recordSceneRead(readError == null, readError == null ? "" : readError, now);
			if (readError != null) nextSceneSearch = Math.min(nextSceneSearch, now + 1_000);
			if (clock != null) clock.baron().scenePoll(present, now);
		} catch (ReflectiveOperationException | RuntimeException e) {
			recordSceneRead(false, "Scene read failed: " + e.getClass().getSimpleName(), now);
			scene = null;
			nextSceneSearch = now; // Retry discovery rather than keeping a broken cached scene.
		} finally {
			flushTimingWarnings(now);
		}
	}

	private static boolean isBot(Object info, Field role) throws IllegalAccessException {
		if (role == null) return false;
		int value = ((Number) role.get(info)).intValue();
		return value == 4 || value == 12 || value == 13;
	}

	private record SceneFields(String kind, Field occupants, Field fraying, Method active) { }

	private static final ClassValue<SceneFields> SCENE_FIELDS = new ClassValue<>() {
		@Override protected SceneFields computeValue(Class<?> type) {
			Method active;
			try { active = type.getMethod("isActive"); }
			catch (NoSuchMethodException e) { active = null; }
			return new SceneFields(sceneKind(type), publicField(type, "occupantInfo"), publicField(type, "fraying"), active);
		}
	};

	private record OccupantFields(Field activity, Field username, Field role, boolean npp) { }

	private static final ClassValue<OccupantFields> OCCUPANT_FIELDS = new ClassValue<>() {
		@Override protected OccupantFields computeValue(Class<?> type) {
			for (Class<?> c = type; c != null; c = c.getSuperclass())
				if (c.getSimpleName().equals("NPPOccupantInfo")) return new OccupantFields(null, null, null, true);
			return new OccupantFields(publicField(type, "activity"), publicField(type, "username"), publicField(type, "role"), false);
		}
	};

	private static Field publicField(Class<?> type, String name) {
		try { return type.getField(name); }
		catch (NoSuchFieldException e) { return null; }
	}

	private static boolean active(Object candidate) throws ReflectiveOperationException {
		Method active = SCENE_FIELDS.get(candidate.getClass()).active();
		return active == null || Boolean.TRUE.equals(active.invoke(candidate));
	}

	/**
	 * Which station activity a scene is: RecordChecker.DEN (Woodhallow, WerewolfIsleSceneObject),
	 * CI (Cursed Isles forage, GauntletSceneObject) or LAIR (VampireLairSceneObject); null for anything else.
	 */
	private static String sceneKind(Class<?> type) {
		for (Class<?> k = type; k != null; k = k.getSuperclass()) {
			String kind = GameScene.activityOf(k.getSimpleName());
			if (kind != null) return kind;
		}
		return null;
	}


	void observeSceneActivity(String pirate, int code, long now) {
		if (clock != null && now >= sceneTrackingSince) clock.baron().observeScene(pirate, code, now);
		if (now < sceneTrackingSince) return;
		PirateState state = scenePirates.computeIfAbsent(pirate, unused -> new PirateState());
		StationClock.Period round = forestRound(now);
		long roundStart = round == null ? Long.MIN_VALUE : round.start;
		boolean newRound = state.roundStart != roundStart;
		if (state.symbols.isEmpty() || code != state.showing || newRound || now - state.lastSeen > MAX_SCENE_GAP_MS) {
			state.symbols.add(new long[]{now, code});
			stationActivity.add(new StationActivity(pirate, code, now));
			if (!pirate.equalsIgnoreCase(self)) {
				// Keep the unobserved switch window separate from both station visits.
				if (!newRound && code != state.showing && stationCode(state.showing))
					recordStation(state, 0, Math.max(roundStart, state.lastSeen));
				if (stationCode(code)) recordStation(state, code, now);
				else if (waitingCode(code)) recordStation(state, 0, now);
			}
		}
		state.roundStart = roundStart;
		state.lastSeen = now;
		state.showing = code;
		state.symbols.removeIf(change -> change[0] < now - HISTORY_MS);
	}

	private static void recordStation(PirateState pirate, int code, long at) {
		pirate.changes.add(new long[]{at, code});
		while (pirate.changes.size() > 2 && pirate.changes.get(1)[0] < at - 6 * 3600_000L)
			pirate.changes.remove(0);
	}

	private StationClock.Period forestRound(long now) {
		StationClock.Period round = clock == null ? null : clock.current();
		return round != null && now >= round.start && now < clock.expectedEnd(round) ? round : null;
	}

	private void watchRound(long now) {
		if (clock == null) return;
		StationClock.Period current = clock.current();
		if (current != null && current.clientRound >= 0 && current.chatStart != current.start) {
			// Client timing can upgrade a just-opened chat period before any report is scanned.
			watchedRounds.remove(current.chatStart);
			warnedRounds.remove(current.chatStart);
		}
		if (current != null && now >= current.start && (clock.expectedEnd(current) >= sceneTrackingSince
				|| watchedRounds.containsKey(current.start))) {
			watchedRounds.put(current.start, current);
		}
		StationClock.Period ended = clock.lastEnded(now);
		if (ended != null && watchedRounds.containsKey(ended.start)) watchedRounds.put(ended.start, ended);
		watchedRounds.entrySet().removeIf(entry -> entry.getKey() < now - HISTORY_MS);
		warnedRounds.removeIf(start -> start < now - HISTORY_MS);
		stationActivity.removeIf(event -> event.at() < now - HISTORY_MS);
		sceneReads.removeIf(event -> event.at() < now - HISTORY_MS);
	}

	void recordSceneRead(boolean readable, String detail, long now) {
		StationClock.Period round = forestRound(now);
		if (round == null || now < sceneTrackingSince) return;
		if (!readable) nextSceneSearch = Math.min(nextSceneSearch, now + 1_000);
		SceneRead previous = sceneReads.isEmpty() ? null : sceneReads.get(sceneReads.size() - 1);
		if (previous == null || previous.at() < round.start || previous.readable() != readable || !previous.detail().equals(detail))
			sceneReads.add(new SceneRead(now, readable, detail));
	}

	/** Delivers one warning per round, after its actual end (or the clock's expected end). No scan is required. */
	void flushTimingWarnings(long now) {
		watchRound(now);
		for (StationClock.Period round : watchedRounds.values()) {
			long end = clock.expectedEnd(round);
			if (now < end || !warnedRounds.add(round.start)) continue;
			List<String> issues = new ArrayList<>();
			String sceneIssue = sceneReadIssue(round.start, end, false);
			if (!sceneIssue.isEmpty()) issues.add(sceneIssue);
			for (var pirate : scenePirates.entrySet()) {
				if (pirate.getKey().equalsIgnoreCase(self)) continue;
				String issue = unknownActivityIssue(pirate.getValue(), round.start, end);
				if (!issue.isEmpty()) issues.add(pirate.getKey() + ": " + issue);
			}
			if (!issues.isEmpty()) onTimingWarning.accept("Forage/Dnav round ended: " + String.join("; ", issues)
					+ ". Some station splits may be unavailable. Diagnostics are included in the saved duty report.");
		}
	}

	private String sceneReadIssue(long start, long end, boolean significantOnly) {
		long missing = 0, longest = 0;
		Set<String> details = new LinkedHashSet<>();
		List<SceneRead> reads = sceneReads.stream().filter(read -> read.at() >= start && read.at() < end).toList();
		if (reads.isEmpty() && lastPoll != 0) return "Scene could not be read (no scene observations during the round)";
		if (sceneTrackingSince > start && sceneTrackingSince < end) details.add("tracking started during the round");
		if (!reads.isEmpty()) {
			long opening = Math.max(0, reads.get(0).at() - Math.max(start, sceneTrackingSince));
			if (opening > MAX_SCENE_GAP_MS) { missing += opening; longest = opening; details.add("opening scene data missing"); }
		}
		for (int i = 0; i < reads.size(); i++) {
			SceneRead read = reads.get(i);
			if (read.readable()) continue;
			long duration = Math.max(0, (i + 1 < reads.size() ? reads.get(i + 1).at() : end) - read.at());
			missing += duration;
			longest = Math.max(longest, duration);
			details.add(read.detail());
		}
		if (significantOnly && longest <= MAX_SCENE_GAP_MS) return "";
		if (details.isEmpty()) return "";
		return "Scene could not be read" + (missing > 0 ? String.format(Locale.ROOT, " for %.1fs", missing / 1000.0) : "")
				+ " (" + String.join(", ", details) + ")";
	}

	private static boolean stationCode(int code) { return code == NAV || code == FORAGE; }
	private static boolean waitingCode(int code) { return code == 0 || code == -1 || code == BaronClock.RUMBLE_ACTIVITY; }

	/** An unknown symbol can be bridged only when the same station is seen on both sides. */
	private static String unknownActivityIssue(PirateState pirate, long start, long end) {
		List<long[]> symbols = pirate.symbols.stream().filter(change -> change[0] >= start && change[0] < end).toList();
		int previous = 0;
		for (int i = 0; i < symbols.size(); i++) {
			int code = (int) symbols.get(i)[1];
			if (stationCode(code)) { previous = code; continue; }
			if (waitingCode(code)) continue;
			int next = 0;
			for (int j = i + 1; j < symbols.size(); j++)
				if (stationCode((int) symbols.get(j)[1])) { next = (int) symbols.get(j)[1]; break; }
			if (previous == 0 || previous != next) return "unrecognised activity " + code + " obscured the station split";
		}
		return "";
	}

	private static final ClassValue<List<Field>> COMPONENT_FIELDS = new ClassValue<>() {
		@Override protected List<Field> computeValue(Class<?> type) {
			List<Field> fields = new ArrayList<>();
			for (Class<?> c = type; c != null && !c.getName().startsWith("java"); c = c.getSuperclass()) {
				for (Field field : c.getDeclaredFields()) {
					if (!Modifier.isStatic(field.getModifiers()) && isSceneObject(field.getType()) && field.trySetAccessible())
						fields.add(field);
				}
			}
			return fields;
		}
	};

	/** Finds an active scene, including non-station scenes so they replace the last station scene. */
	private Object findScene(Component component, int depth) throws ReflectiveOperationException {
		if (component == null || !component.isDisplayable() || depth > 40) return null;
		clientTiming.discoverClock(component);
		Object fallback = null;
		for (Field field : COMPONENT_FIELDS.get(component.getClass())) {
			try {
				Object value = field.get(component);
				if (value == null || !active(value)) continue;
				if (RecordChecker.DEN.equals(SCENE_FIELDS.get(value.getClass()).kind())) return value;
				fallback = value;
			} catch (ReflectiveOperationException | RuntimeException ignored) {
				// A stale view must not prevent discovery through the remaining components.
			}
		}
		if (component instanceof Container container) {
			for (Component child : container.getComponents()) {
				Object value = findScene(child, depth + 1);
				if (value == null) continue;
				if (RecordChecker.DEN.equals(SCENE_FIELDS.get(value.getClass()).kind())) return value;
				if (fallback == null) fallback = value;
			}
		}
		return fallback;
	}

	private static boolean isSceneObject(Class<?> type) {
		for (Class<?> c = type; c != null; c = c.getSuperclass())
			if (c.getName().equals("com.threerings.whirled.data.SceneObject")) return true;
		return false;
	}

	// ---------------------------------------------------------------- duty report

	/** One pirate's line on one station of a scanned duty report, with their timing. */
	public static final class Row {
		public String station, pirate, rating;
		public int[] tokens;
		public int score;
		boolean woodhallowNav;
		public boolean exact;
		boolean sceneHaul;
		/** Minimum Dnav points inferred from solo wolf clears or same-rating duty report order. */
		double navFloor;
		/** Time on the station; 0 if unknown. */
		public long ms;
		/** Why a split could not be measured; saved even when Debug is off. */
		public String timingIssue = "";

		/** A measured visit under two seconds: left out of scoring, the saved tree and copied lists. */
		public boolean tooBrief() { return ms > 0 && ms < MIN_SCORE_MS; }
		/** A measured visit of at least five seconds, the shortest that gets a score per minute. */
		public boolean hasRate() { return ms >= MIN_RATE_MS; }
	}

	/** Visits shorter than this are left out of scoring; exactly two seconds still counts. */
	static final long MIN_SCORE_MS = 2_000;
	/** Visits from 2 s up to this still score, but show "-" for score per minute. */
	static final long MIN_RATE_MS = 5_000;

	/** One scanned duty report (station period). */
	public static final class Period {
		public long start, end;
		List<BaronClock.BoutTiming> baronBouts = List.of();
		List<BaronClock.Visit> baronActivity = List.of();
		List<StationActivity> stationActivity = List.of();
		List<SceneRead> sceneReads = List.of();
		/** True for a bounded station period (client, game log, or chat), rather than a scan-time estimate. */
		public boolean timedToTimer;
		public String timingSource = "chat";
		public boolean startObserved = true;
		public long clientDeadline, gameLogConfirmedAt;
		public final List<Row> rows = new ArrayList<>();
	}

	/** Reports scanned since the last booty export, oldest first. */
	private final List<Period> periods = new ArrayList<>();

	public List<Period> periods() { return new ArrayList<>(periods); }
	void finishExport(List<Period> exported) { periods.removeAll(exported); }

	/** The period added by the latest report() call, once; null if that report was a repeat. */
	private Period fresh;
	public Period takeNewPeriod() { Period p = fresh; fresh = null; return p; }

	/** Called when tracking starts at Woodhallow after at least ARRIVAL_GAP_MS elsewhere (a new run). */
	private java.util.function.Consumer<Boolean> onArrival;
	/** Gets true for the first sighting since Gizmo started (maybe a restart mid-run). */
	public void setOnArrival(java.util.function.Consumer<Boolean> r) { onArrival = r; }
	private long lastAtWoodhallow;
	static final long ARRIVAL_GAP_MS = 10 * 60_000L;

	/** End of the last report's period, so a fallback period never overlaps it. */
	private long lastEnd;
	private long lastStationStart = Long.MIN_VALUE;

	/** Score per minute for Woodhallow duty report rows with a known station duration. */
	public String report(DRGroupData dr) {
		return report(dr, System.currentTimeMillis());
	}

	String report(DRGroupData dr, long now) {
		boolean baronHaul = clock != null && clock.baron().start() > 0
				&& RecordChecker.DEN.equals(RecordChecker.activityOf(dr)) && dr.data.containsKey("Treasure Haul");
		StationClock.Period sp = clock == null ? null : clock.lastEnded(now);
		String key = (baronHaul ? "baron:" + clock.baron().start() : sp == null ? "" : sp.start) + "|" + dr;
		if (key.equals(lastReportKey)) return lastReportText;

		Period period = new Period();
		if (baronHaul) {
			period.baronBouts = clock.baron().bouts();
			period.baronActivity = clock.baron().visits();
			period.start = clock.baron().start();
			period.end = clock.baron().end() > 0 ? clock.baron().end() : now;
			period.timedToTimer = true;
			period.timingSource = "baron";
		} else if (sp != null && sp.start > lastStationStart) {
			period.start = sp.start;
			period.end = Math.min(sp.end, now);
			period.timedToTimer = true;
			period.timingSource = sp.timingSource;
			period.startObserved = sp.startObserved;
			period.clientDeadline = sp.clientDeadline;
			period.gameLogConfirmedAt = sp.gameLogConfirmedAt;
			lastStationStart = sp.start;
		} else {
			// No station messages found (chat log missing?): from the last report, or the last 15 minutes, to now.
			period.start = Math.max(lastEnd, now - 15 * 60_000L);
			period.end = now;
			period.timingSource = "estimated";
		}
		if (!baronHaul && ("chat".equals(period.timingSource) || "estimated".equals(period.timingSource)))
			period.end = Math.min(period.end, period.start + MAX_PERIOD_MS);
		if (period.timedToTimer && !baronHaul && "chat".equals(period.timingSource)) {
			long expected = clock.duration(sp);
			if (Math.abs(period.end - period.start - expected) <= SNAP_MS) period.end = period.start + expected;
		}
		if (!baronHaul) {
			period.stationActivity = stationActivity.stream().filter(event -> event.at() >= period.start && event.at() < period.end).toList();
			period.sceneReads = sceneReads.stream().filter(event -> event.at() >= period.start && event.at() < period.end).toList();
		}
		periods.add(period);
		fresh = period;

		boolean woodhallow = RecordChecker.DEN.equals(RecordChecker.activityOf(dr));
		Map<String, Integer> stationsOf = new HashMap<>();
		for (Map<String, DRIndividualData> rows : dr.data.values())
			for (String name : rows.keySet()) stationsOf.merge(name, 1, Integer::sum);
		for (Map.Entry<String, LinkedHashMap<String, DRIndividualData>> station : dr.data.entrySet()) {
			int code = switch (station.getKey()) {
				case "Navigating" -> NAV;
				case "Foraging" -> FORAGE;
				default -> 0;
			};
			for (DRIndividualData d : station.getValue().values()) {
				String name = d.getName();
				boolean singleStation = stationsOf.get(name) == 1;
				boolean local = name.equalsIgnoreCase(self);
				long time = 0;
				String timingIssue = "";
				if (period.timedToTimer && code != 0) {
					if (!period.startObserved) timingIssue = "Client tracking started during the round";
					else if (singleStation) time = period.end - period.start;
					else if (local) {
						time = splitTime(ownStations, code, period);
						if (time == 0) timingIssue = "Both puzzle entries were not observed in the game log";
					} else if (period.start < sceneTrackingSince) timingIssue = "Scene tracking started during the round";
					else {
						PirateState pirate = scenePirates.get(name);
						timingIssue = pirate == null ? "No station activity observed" : unknownActivityIssue(pirate, period.start, period.end);
						if (timingIssue.isEmpty()) timingIssue = sceneReadIssue(period.start, period.end, true);
						if (timingIssue.isEmpty()) {
							time = splitTime(pirate, code, period);
							if (time == 0) timingIssue = "Both Nav and Forage were not observed during the round";
						}
					}
				}
				Row row = new Row();
				row.station = station.getKey();
				row.pirate = name;
				row.rating = d.getRating();
				row.tokens = d.getTokens();
				row.score = d.getTokenScore();
				row.woodhallowNav = woodhallow && code == NAV;
				row.ms = time;
				row.timingIssue = timingIssue;
				row.exact = row.hasRate() && (singleStation || local);
				if (baronHaul && "Treasure Haul".equals(station.getKey())) {
					BaronClock.Timing timing = clock.baron().timing(name, now);
					row.ms = timing.ms();
					row.exact = timing.exact();
					row.sceneHaul = !timing.exact();
				}
				period.rows.add(row);
			}
		}
		// A lone navigator charted every werewolf the chat says was turned back, so that's a floor.
		if (woodhallow && sp != null && dr.data.containsKey("Navigating") && dr.data.get("Navigating").size() == 1) {
			double floor = clock.navFloor(sp);
			for (Row row : period.rows) if (row.woodhallowNav) row.navFloor = floor;
		}
		applyNavOrderFloors(period);
		lastEnd = period.end;
		lastReportKey = key;
		lastPeriod = period;
		StringBuilder sb = new StringBuilder();
		// No blank line between stations, as in the scan output.
		for (String block : blocks(period, " ")) sb.append(block).append("\n");
		lastReportText = sb.toString().trim();
		return lastReportText;
	}

	private static long splitTime(PirateState pirate, int code, Period period) {
		if (pirate == null) return 0;
		Map<Integer, Long> times = pirate.times(period.start, period.end);
		return times.getOrDefault(NAV, 0L) > 0 && times.getOrDefault(FORAGE, 0L) > 0 ? times.get(code) : 0;
	}

	static String describeTimes(Period period) {
		StringBuilder text = new StringBuilder("Station times");
		for (Row row : period.rows) {
			text.append('\n').append(row.pirate).append(' ').append(row.station).append(' ');
			if (row.ms == 0) text.append("unknown").append(row.timingIssue.isEmpty() ? "" : " (" + row.timingIssue + ")");
			else {
				text.append(String.format(Locale.ROOT, "%.1fs", row.ms / 1000.0));
				if (!row.exact) text.append(row.sceneHaul ? " (scene activity)" : " (scene estimate)");
			}
		}
		return text.toString();
	}

	private Period lastPeriod;

	/** The latest report's period (also after a repeat scan), or null. */
	public Period lastPeriod() { return lastPeriod; }

	/**
	 * Minimal per-station lists, Navigating first, then Foraging, then anything else:
	 * a "---Station---" line, then one "Name rate" line per pirate in duty report order ("-" if the time is unknown).
	 */
	public static List<String> blocks(Period period, String sep) { return blocks(period, sep, true); }

	/** As above; without the station name line when header is false (for copying). */
	public static List<String> blocks(Period period, String sep, boolean header) {
		Map<String, List<Row>> byStation = new LinkedHashMap<>();
		for (Row r : period.rows)
			if (!r.tooBrief()) byStation.computeIfAbsent(r.station, k -> new ArrayList<>()).add(r);
		List<String> order = new ArrayList<>(byStation.keySet());
		order.sort(Comparator.comparingInt(ActivityTracker::stationOrder));
		List<String> out = new ArrayList<>();
		for (String station : order) {
			List<Row> rows = byStation.get(station);   // in duty report order
			// The station line as in the scan output: "---Navigating---".
			StringBuilder sb = new StringBuilder(header ? "---" + station + "---" : "");
			for (Row r : rows) {
				if (sb.length() > 0) sb.append('\n');
				sb.append(r.pirate).append(sep);
				sb.append(r.hasRate() ? String.format("%.2f", rate(r)) : "-");
			}
			out.add(sb.toString());
		}
		return out;
	}

	/** Packs timed or untimed duty reports into whole vessel-chat messages. */
	static List<String> chatMessages(DRGroupData report, Period period, boolean ignoreNpc) {
		Map<String, List<String>> byStation = new LinkedHashMap<>();
		if (period == null) {
			for (var station : report.data.entrySet())
				for (DRIndividualData row : station.getValue().values())
					addChatRow(byStation, station.getKey(), row.getName(), row.getTokenScore(), "-", ignoreNpc);
		} else {
			for (Row row : period.rows) {
				if (row.tooBrief()) continue;
				String rate = row.hasRate() ? String.format("%.2f", rate(row)) : "-";
				addChatRow(byStation, row.station, row.pirate, row.score, rate, ignoreNpc);
			}
		}
		if (byStation.isEmpty()) return List.of();

		List<String> stations = new ArrayList<>(byStation.keySet());
		stations.sort(Comparator.comparingInt(ActivityTracker::stationOrder));
		List<String> blocks = new ArrayList<>();
		for (String station : stations)
			blocks.add(chatStation(station) + "\n" + String.join("\n", byStation.get(station)));
		String combined = ReportClipboard.VESSEL_COMMAND + String.join("\n\n", blocks);
		if (combined.length() <= ReportClipboard.CHAT_LIMIT) return List.of(combined);
		combined = ReportClipboard.VESSEL_COMMAND + String.join("\n", blocks);
		if (combined.length() <= ReportClipboard.CHAT_LIMIT) return List.of(combined);

		List<String> messages = new ArrayList<>();
		for (String station : stations) {
			String header = ReportClipboard.VESSEL_COMMAND + chatStation(station);
			StringBuilder message = new StringBuilder(header);
			for (String row : byStation.get(station)) {
				if (header.length() + 1 + row.length() > ReportClipboard.CHAT_LIMIT) return List.of();
				if (message.length() + 1 + row.length() > ReportClipboard.CHAT_LIMIT) {
					messages.add(message.toString());
					message.setLength(header.length());
				}
				message.append('\n').append(row);
			}
			messages.add(message.toString());
		}
		return messages;
	}

	private static void addChatRow(Map<String, List<String>> byStation, String station, String pirate,
								   int score, String rate, boolean ignoreNpc) {
		if (ignoreNpc && pirate.contains(" ")) return;
		byStation.computeIfAbsent(station, unused -> new ArrayList<>()).add(pirate + " " + score + " (" + rate + ")");
	}

	private static String chatStation(String station) {
		return switch (station) {
			case "Navigating" -> "Nav";
			case "Foraging" -> "Forage";
			default -> station;
		};
	}

	/** The report without measured visits under two seconds; the scanned report itself is left intact. */
	static DRGroupData scoredReport(DRGroupData report, Period period) {
		DRGroupData result = report.copy();
		if (period == null) return result;
		for (Row row : period.rows) {
			if (!row.tooBrief()) continue;
			Map<String, DRIndividualData> station = result.data.get(row.station);
			if (station == null) continue;
			station.remove(row.pirate);
			if (station.isEmpty()) result.data.remove(row.station);
		}
		return result;
	}

	/** station -> pirate -> score per minute, for rows with a known time; empty if period is null. */
	public static Map<String, Map<String, Double>> rates(Period period) {
		Map<String, Map<String, Double>> out = new HashMap<>();
		if (period == null) return out;
		for (Row r : period.rows)
			if (r.hasRate()) out.computeIfAbsent(r.station, k -> new HashMap<>()).put(r.pirate, rate(r));
		return out;
	}

	/** Woodhallow sorts by rating, then points: earlier rows in that rating cannot have fewer points. */
	static void applyNavOrderFloors(Period period) {
		Map<String, Double> floors = new HashMap<>();
		for (int i = period.rows.size() - 1; i >= 0; i--) {
			Row row = period.rows.get(i);
			if (!row.woodhallowNav || row.rating == null || row.rating.isBlank()) continue;
			row.navFloor = Math.max(row.navFloor, floors.getOrDefault(row.rating, 0.0));
			floors.put(row.rating, navPoints(row));
		}
	}

	static double navPoints(Row row) {
		return Math.max(DnavForecast.navPoints(row.tokens), row.navFloor);
	}

	static double rate(Row r) {
		if (!r.hasRate()) return -1;
		double score = r.woodhallowNav
				? navPoints(r) / DnavForecast.POINTS_PER_SCORE : r.score;
		return score / (r.ms / 60_000.0);
	}

	private static int stationOrder(String s) {
		String l = s.toLowerCase();
		if (l.startsWith("navigat")) return 0;
		if (l.startsWith("forag")) return 1;
		return 2;
	}

	/** When the latest station period ended, for auto scan; 0 if none. */
	public long lastStationEnd(long now) {
		StationClock.Period p = clock == null ? null : clock.lastEnded(now);
		return p == null ? 0 : p.end;
	}

	/** Pirates and their current symbol code, for the debug view. */
	public List<String> snapshot() {
		List<String> out = new ArrayList<>();
		long now = System.currentTimeMillis();
		for (Map.Entry<String, PirateState> e : scenePirates.entrySet()) {
			PirateState p = e.getValue();
			if (now - p.lastSeen > 60_000) continue;   // no longer in the scene
			long since = p.changes.isEmpty() ? now : p.changes.get(p.changes.size() - 1)[0];
			// [live symbol]; the station clock (last non-blank symbol) is shown after it.
			out.add(e.getKey() + " [" + p.showing + "]" + (p.current() == 0 ? "" : " station " + p.current() + " for " + (now - since) / 1000 + "s"));
		}
		return out;
	}
}

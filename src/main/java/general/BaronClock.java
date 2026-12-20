package main.java.general;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Woodhallow's champion bouts and concurrent haul, reconstructed from chat and puzzle logs. */
final class BaronClock {
	// Dec 14 Ice logs: result -> next champion announcement is 23-24 seconds.
	static final long BETWEEN_BOUTS_MS = 24_000;
	// YoOccupantInfo.activity values, confirmed by the Dec 17 Emerald timeline and puzzle logs.
	// These are activity codes, not indices in the client's activity icon set.
	static final int HAUL_ACTIVITY = 51, RUMBLE_ACTIVITY = 42, FORAGE_ACTIVITY = 56;
	static final long SCENE_GAP_MS = 2_000;
	/** A brief polling stall can be estimated only when the known activity matches on both sides. */
	static final long MATCHING_ACTIVITY_GAP_MS = 5_000;
	// The chat timestamp is sampled separately from the 250 ms scene timer.
	static final long OPENING_SCENE_GRACE_MS = SCENE_GAP_MS + ActivityTracker.POLL_MS;
	enum Activity { HAULING, RUMBLING, FORAGING, WAITING, UNKNOWN }
	record Visit(String pirate, Activity activity, Integer code, long start, long end) { }
	private static final class SceneState {
		final List<Visit> visits = new ArrayList<>();
		long firstSeen, lastSeen;
		boolean gap, present;
	}
	private final Map<String, SceneState> sceneStates = new LinkedHashMap<>();
	private record Observation(String pirate, Integer code, long at) { }
	private final java.util.ArrayDeque<Observation> openingActivity = new java.util.ArrayDeque<>();
	private static final Pattern NEXT = Pattern.compile("^Grizzled Baron says, \"([A-Za-z]+)! Step up an' face me!\"$");
	private static final Pattern READY = Pattern.compile("Reporting ready .*BoxingObject:\\d+\\(([^)]*)\\)");
	private static final Pattern HAUL_READY = Pattern.compile("Reporting ready .*HaulObject:\\d+\\(([A-Za-z]+)\\)");
	private static final class Bout {
		long start, end;
		String pirate;
		boolean estimatedStart;
		String startSource = "chat", outcome = "unknown";
		Bout(long start, String pirate) { this.start = start; this.pirate = pirate; }
	}
	record Timing(long start, long end, long ms, boolean exact) { }
	record BoutTiming(int number, String pirate, long start, long end, int crew, Integer difficulty,
			String outcome, String startSource) { }
	record BoutTimer(long elapsed, boolean finished, boolean estimated) { }
	private final List<Bout> bouts = new ArrayList<>();
	private final List<long[]> ownHaul = new ArrayList<>();
	private long start, end, nextAt, ownHaulStart;
	private int crew;
	private String self = "";

	synchronized void reset() {
		bouts.clear(); ownHaul.clear(); sceneStates.clear(); start = end = nextAt = ownHaulStart = 0;
		openingActivity.clear();
		crew = 0;
	}
	synchronized boolean active() { return start > 0 && end == 0; }
	synchronized long start() { return start; }
	synchronized long end() { return end; }
	synchronized long nextAt() { return active() ? nextAt : 0; }
	synchronized int boutNumber() { return bouts.size(); }

	/** The island-wide bout clock, independent of whether this client is fighting. */
	synchronized BoutTimer boutTimer(long now) {
		Bout bout = current();
		if (!active() || bout == null || now < bout.start) return null;
		return new BoutTimer(Math.max(0, (bout.end > 0 ? bout.end : now) - bout.start),
				bout.end > 0, bout.estimatedStart);
	}
	synchronized List<BoutTiming> bouts() {
		List<BoutTiming> result = new ArrayList<>();
		for (int i = 0; i < bouts.size(); i++) {
			Bout bout = bouts.get(i);
			result.add(new BoutTiming(i + 1, bout.pirate, bout.start, bout.end, crew,
					crew == 0 ? null : Math.max(1, 7 - crew) + i, bout.outcome, bout.startSource));
		}
		return List.copyOf(result);
	}
	synchronized String champion() {
		Bout bout = current();
		return bout == null || bout.end != 0 ? "" : bout.pirate;
	}
	private Bout current() { return bouts.isEmpty() ? null : bouts.get(bouts.size() - 1); }

	synchronized void chat(String message, long now) {
		if (message.equals(StationClock.ARRIVAL)) { reset(); return; }
		var standing = StationClock.SURVIVORS.matcher(message);
		if (!active() && standing.matches()) crew = Integer.parseInt(standing.group(2));
		if (message.equals("The treasure drums be open! Haul all ye can from the green an' gold drums while yer champions hold off the Baron!")) {
			if (start == 0) {
				start = now;
				Bout first = new Bout(now + 4_000, "");
				first.estimatedStart = true;
				first.startSource = "estimated";
				bouts.add(first);
				// Scene polling is already running during forage/frays. Replay the opening
				// once the independently polled chat log announces the drums.
				for (Observation observation : openingActivity)
					if (observation.at() >= start) observeScene(observation.pirate(), observation.code(), observation.at());
				openingActivity.clear();
			}
			return;
		}
		if (!active()) return;
		var next = NEXT.matcher(message);
		if (next.matches()) {
			if (nextAt == 0 && current() != null && current().end == 0) return;
			bouts.add(new Bout(now, next.group(1))); nextAt = 0;
		} else if (message.equals("Grizzled Baron says, \"Bah! I tire o' this one. Who's next?\"")
				|| message.equals("Grizzled Baron says, \"Grrr! A lucky blow, nothin' more! Send me yer next champion!\"")) {
			if (current() != null) current().outcome = "won";
			finishBout(now); nextAt = now + BETWEEN_BOUTS_MS;
		} else if (message.startsWith("The Grizzled Baron has beaten ")) {
			if (current() != null) {
				current().pirate = message.substring(30).replace("!", "");
				current().outcome = "lost";
			}
			finishBout(now); nextAt = 0;
		} else if (message.startsWith("Game over.  Winner: ") && current() != null && current().end == 0
				&& !message.contains("Winner: Grizzled Baron")) {
			if (current().pirate.isEmpty()) current().pirate = message.substring(20).replace(".", "");
			current().outcome = "won";
			finishBout(now);
		} else if (message.startsWith("Game over.  Winner: Grizzled Baron") && current() != null && current().end == 0) {
			current().outcome = "lost";
			finishBout(now);
		} else if (message.equals("The Grizzled Baron sends ye on yer way. Every chest be yers!")
				|| message.equals("The Baron's howl shakes the island to its roots! Ye flee to the ship while ye still can.")
				|| message.startsWith("Trot back to yer vessel") || message.contains("calls the crew back to the ship. Every chest be yers!")) {
			finishBout(now); end = now; nextAt = 0; stopHaul(now);
		}
	}
	private void finishBout(long now) {
		Bout bout = current();
		if (bout != null && bout.end == 0) bout.end = now;
	}

	synchronized void gameLog(String line, long now) {
		// The game and chat logs are polled independently. The first haul can be ready
		// before the drums-open chat arrives; retain its visits and clip them in timing().
		var haul = HAUL_READY.matcher(line);
		if (haul.find()) ownPuzzle(haul.group(1), "HaulObject", now);
		else if (line.contains("Reporting ready ")) stopHaul(now);
		if (line.contains("replaced=class com.threerings.piracy.puzzle.duty.haul.client.")) stopHaul(now);
		if (!active()) return;
		var ready = READY.matcher(line);
		if (ready.find() && ready.group(1).contains("Grizzled Baron")) {
			stopHaul(now);
			for (String name : ready.group(1).split(",\\s*")) {
				if (name.equals("Grizzled Baron")) continue;
				Bout bout = current();
				if (bout != null && bout.end == 0 && (bout.pirate.isEmpty() || bout.estimatedStart || bout.pirate.equals(name))) {
					bout.pirate = name; bout.start = now;
					bout.estimatedStart = false;
					bout.startSource = "game_log";
				}
			}
		}
	}
	synchronized void ownPuzzle(String pirate, String object, long now) {
		self = pirate == null ? "" : pirate;
		if ("HaulObject".equals(object)) {
			if (ownHaulStart == 0) ownHaulStart = now;
		} else stopHaul(now);
	}
	private void stopHaul(long now) {
		if (ownHaulStart != 0) { ownHaul.add(new long[]{ownHaulStart, now}); ownHaulStart = 0; }
	}

	synchronized void observeScene(String pirate, int code, long now) {
		observeScene(pirate, Integer.valueOf(code), now);
	}
	private void observeScene(String pirate, Integer code, long now) {
		if (!active()) {
			openingActivity.addLast(new Observation(pirate, code, now));
			while (!openingActivity.isEmpty() && openingActivity.peekFirst().at() < now - 10_000)
				openingActivity.removeFirst();
			return;
		}
		if (now < start) return;
		Activity activity = code == null || code == -1 ? Activity.WAITING
				: code == HAUL_ACTIVITY ? Activity.HAULING : code == RUMBLE_ACTIVITY ? Activity.RUMBLING
				: code == FORAGE_ACTIVITY ? Activity.FORAGING : Activity.UNKNOWN;
		SceneState state = sceneStates.computeIfAbsent(pirate, unused -> new SceneState());
		state.present = true;
		if (state.firstSeen == 0) state.firstSeen = now;
		List<Visit> visits = state.visits;
		Visit last = visits.isEmpty() ? null : visits.get(visits.size() - 1);
		long gap = now - state.lastSeen;
		boolean matchingPause = last != null && gap <= MATCHING_ACTIVITY_GAP_MS
				&& activity != Activity.UNKNOWN && last.activity() == activity && java.util.Objects.equals(last.code(), code);
		if (state.lastSeen != 0 && gap > SCENE_GAP_MS && !matchingPause) state.gap = true;
		if (last != null && last.activity() == activity && java.util.Objects.equals(last.code(), code)
				&& now - state.lastSeen <= SCENE_GAP_MS) {
			visits.set(visits.size() - 1, new Visit(pirate, last.activity(), last.code(), last.start(), now));
		}
		if (last == null || last.activity() != activity || !java.util.Objects.equals(last.code(), code) || now - state.lastSeen > SCENE_GAP_MS)
			visits.add(new Visit(pirate, activity, code, now, now));
		state.lastSeen = now;
		if (activity == Activity.RUMBLING && current() != null && current().end == 0 && current().pirate.isEmpty())
			current().pirate = pirate;
	}

	/** Known absence stops hauling, without inventing a raw activity code. */
	synchronized void scenePoll(Set<String> present, long now) {
		for (String pirate : List.copyOf(sceneStates.keySet()))
			if (!present.contains(pirate)) {
				observeScene(pirate, null, now);
				sceneStates.get(pirate).present = false;
			}
	}
	synchronized Map<String, Activity> activities(long now) {
		Map<String, Activity> result = new LinkedHashMap<>();
		if (!active()) return result;
		sceneStates.forEach((pirate, state) -> {
			if (state.present && now - state.lastSeen <= SCENE_GAP_MS && !state.visits.isEmpty())
				result.put(pirate, state.visits.get(state.visits.size() - 1).activity());
		});
		return result;
	}
	synchronized Map<String, Integer> activityCodes(long now) {
		Map<String, Integer> result = new LinkedHashMap<>();
		for (String pirate : activities(now).keySet()) {
			List<Visit> visits = sceneStates.get(pirate).visits;
			result.put(pirate, visits.get(visits.size() - 1).code());
		}
		return result;
	}
	synchronized List<Visit> visits() {
		List<Visit> result = new ArrayList<>();
		for (SceneState state : sceneStates.values()) result.addAll(state.visits);
		return List.copyOf(result);
	}

	synchronized Timing timing(String pirate, long now) {
		if (start == 0) return null;
		long until = end == 0 ? now : end;
		if (pirate.equalsIgnoreCase(self) && (!ownHaul.isEmpty() || ownHaulStart != 0)) {
			long ms = 0;
			for (long[] visit : ownHaul) ms += Math.max(0, Math.min(until, visit[1]) - Math.max(start, visit[0]));
			if (ownHaulStart != 0) ms += Math.max(0, until - Math.max(start, ownHaulStart));
			return new Timing(start, until, ms, true);
		}
		SceneState state = sceneStates.get(pirate);
		if (state == null || state.gap || state.firstSeen > start + OPENING_SCENE_GRACE_MS || until - state.lastSeen > SCENE_GAP_MS)
			return new Timing(start, until, 0, false);
		// Unmapped activities never count. Waiting rolls on only when hauling resumes or no station follows.
		long ms = 0;
		for (int i = 0; i < state.visits.size(); i++) {
			Visit visit = state.visits.get(i);
			if (visit.start() >= until) break;
			if (visit.activity() == Activity.HAULING) {
				ms += Math.max(0, Math.min(until, visit.end()) - Math.max(start, visit.start()));
				int next = i + 1;
				while (next < state.visits.size() && state.visits.get(next).activity() == Activity.WAITING) next++;
				boolean finished = next == state.visits.size() || state.visits.get(next).start() >= until;
				if (finished || state.visits.get(next).activity() == Activity.HAULING) {
					long resumedAt = finished ? until : state.visits.get(next).start();
					ms += Math.max(0, Math.min(until, resumedAt) - Math.max(start, visit.end()));
				}
			}
		}
		return new Timing(start, until, ms, false);
	}
}

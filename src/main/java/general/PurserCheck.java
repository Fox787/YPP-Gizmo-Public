package main.java.general;

/**
 * The purser's manifest check, from the chat log. Every check opens with one line, whatever follows:
 *   "The purser is checking a manifest. Stand by."
 *   "The purser is checking a manifest before we engage. Stand by."
 *   "The purser is checking a manifest before we go ashore. Stand by."
 *   "The purser is checking a manifest. The heathens can wait."
 * and ends with "Manifest checked." (or "Manifest checked. Back to it!"). "The purser already has your
 * manifest..." comes during a check that has already been announced, so it doesn't count again.
 */
final class PurserCheck {
	static final String START = "The purser is checking a manifest";
	/** One sound per check, even if the start line is logged twice. */
	static final long REPEAT_MS = 10_000;
	private long playedAt = Long.MIN_VALUE / 2;

	static boolean starts(String message) { return message != null && message.startsWith(START); }

	/** True when this live message should play the sound. */
	synchronized boolean due(String message, long now) {
		if (!starts(message) || now - playedAt < REPEAT_MS) return false;
		playedAt = now;
		return true;
	}
}

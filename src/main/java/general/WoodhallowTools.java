package main.java.general;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;
import javax.swing.*;

/** Gizmo's temporary gameplay tabs and their settings. Swing state stays on the event thread. */
final class WoodhallowTools {
	private final Window game;
	private final JTabbedPane tabbedPane;
	private final StationClock stationClock;
	private final ActivityTracker activityTracker;
	private final RumbleClock rumbleClock = new RumbleClock();
	private WolfCount wolfCount = new WolfCount();
	private final DnavPace dnavPace = new DnavPace();
	/** The next pack's werewolves from the island itself, so Ahoy needn't be open; Ahoy is the fallback. */
	private final DenWolves denWolves = new DenWolves();
	private final JCheckBox checkBoxClearSound;
	/** The time-left sound matrix: [activity][0] = 30 s, [activity][1] = 15 s. */
	private final JCheckBox[][] warningSounds = new JCheckBox[TimeLeftWarnings.Activity.values().length][2];
	private final TimeLeftWarnings timeLeftWarnings = new TimeLeftWarnings();
	private final JCheckBox checkBoxRumbleBoard, checkBoxRumbleShorthand;
	// Cursed Isles forage timer (Thalassa's), merc plank warning (PP_Timer's), and the rumble minute warning.
	private final JCheckBox checkBoxPlankSound, checkBoxRumbleSound, checkBoxPurserSound;
	private final PurserCheck purserCheck = new PurserCheck();
	// The Scan row: Scan, the round beside it, then the timer and shorthand on the right.
	private final JCheckBox checkBoxExtendedDnav;
	/** Where the timers go: TIMERS_TOP, TIMERS_BOTTOM or TIMERS_BOTH (pref "timerplace", top by default). */
	private final JComboBox<String> comboTimerPlace;
	static final String TIMERS_TOP = "Top", TIMERS_BOTTOM = "Bottom", TIMERS_BOTH = "Top and bottom";
	/** Where the CI Homs counter goes: its own tab, above the Scan row, or nowhere (pref "homsplace", tab by default). */
	private final JComboBox<String> comboHomsPlace;
	static final String HOMS_TAB = "Tab", HOMS_BOTTOM = "Bottom", HOMS_OFF = "Disabled";
	private final JLabel scanTimer = fitted(), scanShorthand = fitted(), scanRound = fitted();
	private final JLabel baronStatus = new JLabel();
	private final JTextArea baronActivities = new JTextArea();

	/** A label no wider than its text, so the Scan row's glue keeps it on the right (HTML text would stretch). */
	private static JLabel fitted() {
		return new JLabel(" ") {
			@Override public Dimension getMaximumSize() { return getPreferredSize(); }
		};
	}
	private long dnavEnds;
	/** Woodhallow's current station end (any period, the lair one too), 0 when none is on. Set once a second. */
	private long denEnds;
	/** The client's "Next wave in" countdown, for denEnds. */
	private final DenWaveClock waveClock = new DenWaveClock();
	private long wavePeriodStart = Long.MIN_VALUE;
	static final long FORAGE_WARNING_MS = 30_000;
	static final long PLANK_REPEAT_MS = 6500;   // PP_Timer's gap between "plank swabbie" voice lines
	private long plankPlayedAt, rumbleWarnedMinute = -1;
	private Color shorthandColor;
	private static final Color WARNING_RED = new Color(0xe03030);
	/** The forage bar's red (last 30 seconds, plank alert): lighter, so its big text reads on the window's blue. */
	private static final Color FORAGE_RED = new Color(0xff6666);
	/** Above the tabs, whichever is open: the Cursed Isles forage countdown, then the plank alert. */
	private JPanel forageBar;
	private final JPanel timerArea = new JPanel();
	private final HomunculusCounter homunculi = new HomunculusCounter();
	private final JPanel panelHomunculi = new JPanel(new BorderLayout());
	private String selectedActivity = "";
	private long homunculiRound = -1;
	void setActivity(String activity) { selectedActivity = activity; }
	private JLabel labelForage, labelForageDetail;

	/** Master switch for all score-per-minute work (timing, rates in run files, dr_ratings.jsonl, /ve rates). */
	private final JCheckBox checkBoxScorePerMinute;
	boolean scorePerMinute() { return checkBoxScorePerMinute.isSelected(); }
	void onScorePerMinuteChanged(Runnable update) { checkBoxScorePerMinute.addItemListener(event -> update.run()); }
	private JPanel panelDnav, panelRumble, ahoyRow, ahoyButtons;
	private JLabel labelWolvesLeft, labelRumble, labelRumbleShorthand;
	private JTextArea labelStrategy;
	private Color labelWolvesLeftColor;
	private RumbleBoard rumbleBoard;
	private DnavPanel rumbleForecast;
	private Component tabBeforeRumble, tabBeforeHomunculi;
	/** Between Score All and Scan: the Dnav box during stations, the Next Dnav forecast between them. */
	private final JPanel dnavArea = new JPanel() {
		// With nothing to show, a third of the Next Dnav box's height stays as a gap; otherwise what it holds.
		@Override public Dimension getPreferredSize() {
			Dimension d = super.getPreferredSize();
			if (rumbleForecast != null) d.height = Math.max(d.height, rumbleForecast.getPreferredSize().height / 3);
			return d;
		}
	};

	private long clearPlayedFor, dnavPeriodStart = Long.MIN_VALUE;
	private long lastDnavTick;
	private long rumbleSecond = -1;
	private String rumbleGroups;
	private Timer timer;
	private java.util.concurrent.ScheduledExecutorService files;
	private int manualStartingWolves = -1;
	private List<Integer> ahoyChoices = List.of();
	private DRGroupData lastReport;
	private ActivityTracker.Period reportedPeriod;

	WoodhallowTools(Window game, JTabbedPane tabs, Preferences prefs, StationClock clock, ActivityTracker tracker,
					JPanel woodhallow, JPanel rumble, JPanel sounds) {
		this.game = game;
		tabbedPane = tabs;
		stationClock = clock;
		activityTracker = tracker;
		rumbleClock.setBaronClock(clock.baron());
		baronStatus.setFont(baronStatus.getFont().deriveFont(Font.BOLD));
		baronStatus.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
		baronStatus.setVisible(false);
		HoverText.set(baronStatus, "Baron bouts after the six forest cycles. Next bout is estimated 24 seconds after the result. "
				+ "Elapsed fight time runs for every champion, even while you haul. The first-bout start may be estimated. "
				+ "TH time measures hauling activity only. Rumbling and waiting are timed separately from scene symbols.");
		baronActivities.setEditable(false);
		baronActivities.setOpaque(false);
		baronActivities.setLineWrap(true);
		baronActivities.setWrapStyleWord(true);
		baronActivities.setFont(baronStatus.getFont().deriveFont(Font.PLAIN));
		baronActivities.setBorder(BorderFactory.createEmptyBorder(0, 6, 3, 6));
		baronActivities.setVisible(false);

		checkBoxScorePerMinute = option(woodhallow, prefs, "Score/min", "scoreperminute", true);
		HoverText.set(checkBoxScorePerMinute, "Calculate Woodhallow scores per minute.");
		checkBoxClearSound = option(woodhallow, prefs, "Last wolf sound", "clearsound", true);
		HoverText.set(checkBoxClearSound, "Play a sound when the last wolf is cleared");
		checkBoxExtendedDnav = option(woodhallow, prefs, "Dnav strategies", "extendeddnav", false);
		HoverText.set(checkBoxExtendedDnav, "Show the fastest ways for a solo navigator to clear the wave");
		dnavTimes = new DnavTimingPanel(prefs);
		woodhallow.add(dnavTimes);
		OptionsPanel.showWhenSelected(checkBoxExtendedDnav, dnavTimes);

		checkBoxRumbleBoard = option(rumble, prefs, "Rumble board", "rumbleboard", true);
		HoverText.set(checkBoxRumbleBoard, "Open the Rumble tab automatically during fights to show punch sizes and recommended charge groups.");
		checkBoxRumbleShorthand = option(rumble, prefs, "Rumble shorthand", "rumbleshorthand", true);
		HoverText.set(checkBoxRumbleShorthand, "Show the recommended charge-group range beside the rumble timer.\nAt Woodhallow: the yellow range while red werewolves are up, then the white number, the groups needed to insta a white-name werewolf.");
		checkBoxRumbleSound = option(rumble, prefs, "55s warning", "rumblesound", true);
		HoverText.set(checkBoxRumbleSound, "Any rumble: a warning sound 5 seconds before each minute, in case you want to save your punch");

		comboHomsPlace = placeChoice(rumble, prefs, "CI Homs: ", "homsplace", HOMS_TAB,
				"<html>The Cursed Isles homunculus sword-colour counter:<br>its own Homs tab, above the Scan row, or not shown</html>",
				HOMS_TAB, HOMS_BOTTOM, HOMS_OFF);
		comboTimerPlace = timerPlace(sounds, prefs);
		addWarningMatrix(sounds, prefs);
		checkBoxPlankSound = option(sounds, prefs, "CI: Plank reminder", "planksound", true);
		HoverText.set(checkBoxPlankSound, "Repeat the spoken \"Plank swabbie\" reminder after forage while surplus mercs remain aboard.");
		checkBoxPurserSound = option(sounds, prefs, "Purser manifest check", "pursersound", true);
		HoverText.set(checkBoxPurserSound, "Play the game's whistle when the purser starts checking a manifest, so you know to answer.");
		// Chat log: mercs and pirates leaving the vessel, for the plank check; the purser's manifest check.
		clock.setOnLiveMessage(message -> {
			if (purserCheck.due(message, System.currentTimeMillis()) && checkBoxPurserSound.isSelected())
				Sounds.play(Sounds.PURSER);
			rumbleClock.plank().chat(message);
			rumbleClock.ciSwordfight().chat(message);
		});
		addVolume(sounds, prefs);
		createDnavTab();
		createRumbleTab();
		rumbleForecast.setExtended(checkBoxExtendedDnav.isSelected());
		checkBoxExtendedDnav.addActionListener(ev -> rumbleForecast.setExtended(checkBoxExtendedDnav.isSelected()));
		// About the Scan button's height (23 px at the usual 12 pt font).
		Font font = scanTimer.getFont();
		scanFont = font.deriveFont(Font.BOLD, font.getSize2D() * 1.45f);
		scanTimer.setFont(scanFont);
		scanShorthand.setFont(scanFont);
		scanRound.setFont(scanFont);
		HoverText.set(scanRound, "The Den fray you are on (R), then the Baron bout (TH) once he shows up.");
	}

	/** The Scan row's text size when it fits; smaller when the window is too narrow (fitScanRow). */
	private Font scanFont;
	private String scanRowFittedFor = "";

	/**
	 * Shrinks the Scan row's timer and text together when the row is narrower than they need at the usual
	 * size (a narrow window, or a long rumble shorthand), so nothing is cut off at the edge.
	 */
	private void fitScanRow() {
		Container row = scanTimer.getParent();
		if (row == null || row.getWidth() <= 0) return;
		String key = row.getWidth() + "|" + scanRound.getText() + "|" + scanTimer.getText() + "|" + scanShorthand.getText();
		if (key.equals(scanRowFittedFor)) return;
		scanRowFittedFor = key;
		scanTimer.setFont(scanFont);
		scanShorthand.setFont(scanFont);
		scanRound.setFont(scanFont);
		row.invalidate();   // BoxLayout caches its sizes; a child's invalidate doesn't reach an already invalid row
		int over = row.getPreferredSize().width - row.getWidth();
		if (over > 0) {
			int text = scanRound.getPreferredSize().width + scanTimer.getPreferredSize().width
					+ scanShorthand.getPreferredSize().width;
			float scale = Math.max(0.5f, (text - over - 2) / (float) text);
			Font smaller = scanFont.deriveFont(scanFont.getSize2D() * scale);
			scanTimer.setFont(smaller);
			scanShorthand.setFont(smaller);
			scanRound.setFont(smaller);
			row.invalidate();
		}
		((JComponent) row).revalidate();
	}

	/** After the Scan button: the Den round ("R5") or Baron bout ("TH 2"), then on the right the timer and its shorthand. */
	void addToScanRow(JPanel row) {
		row.add(Box.createHorizontalStrut(6));
		row.add(scanRound);
		row.add(Box.createHorizontalStrut(10));   // keeps "R2" and "4:41" apart in a narrow window
		row.add(Box.createHorizontalGlue());
		row.add(scanTimer);
		row.add(Box.createHorizontalStrut(6));
		row.add(scanShorthand);
		row.add(Box.createHorizontalStrut(6));
	}

	private static String clock(long seconds) { return String.format("%d:%02d", seconds / 60, seconds % 60); }

	private String baronText(long now) {
		BaronClock baron = stationClock.baron();
		if (!baron.active()) {
			if (!stationClock.inDen()) return "";
			return denFraysDone(now) ? "Baron round 1 · Starting" : frayLabel(denRound(now));
		}
		int bout = baron.boutNumber();
		long next = baron.nextAt();
		if (next > 0) return "Baron round " + bout + " done · Next bout " + clock(Math.max(0, next - now + 999) / 1000);
		BaronClock.BoutTimer timer = baron.boutTimer(now);
		if (timer == null) return "Baron round " + bout + " · Starting";
		if (timer.finished()) return "Baron round " + bout + " done · " + boutTime(timer);
		return boutTime(timer) + " · Baron round " + bout;
	}

	/** The Den fray being played; the one just finished while its stations run. */
	private int denRound(long now) { return stationClock.frayNumber() - (denEnds > now ? 1 : 0); }

	/** The Den has six frays; the Baron follows the sixth's stations. */
	static final int DEN_FRAYS = 6;

	/** The sixth fray and its stations are done: the Baron is next, though not detected yet. */
	private boolean denFraysDone(long now) { return denRound(now) > DEN_FRAYS; }

	/** The Den's fray above the tabs: "Fray 5". */
	static String frayLabel(int fray) { return "Fray " + Math.max(1, fray); }

	/** The Den's fray beside the Scan button: "R5". */
	static String roundLabel(int fray) { return "R" + Math.max(1, fray); }

	/** The Baron's bout beside the Scan button once he shows up: "TH 2". */
	static String baronRoundLabel(int bout) { return "TH " + Math.max(1, bout); }

	private static String boutTime(BaronClock.BoutTimer timer) {
		return clock(timer.elapsed() / 1000);
	}

	/**
	 * The Scan row, every tick: the plank warning, else the rumble timer and its shorthand, else the forage
	 * timer (and a merc to plank), else the vampire lair round, else the Dnav stations timer.
	 */
	private void updateScanRow(long now, long elapsed, long forageLeft, int toPlank, boolean plankAlert) {
		String left = " ", right = " ";
		String leftTip = null, rightTip = null;
		Color leftColor = labelWolvesLeftColor, rightColor = labelWolvesLeftColor;
		long lairLeft = stationClock.lairTimerEnd() - now;
		if (!timersBottom()) {
			// Nothing.
		} else if (plankAlert) {
			left = PLANK_TEXT;
			leftTip = "Surplus mercs still aboard for the next CI fray.";
			leftColor = WARNING_RED;
		} else if (stationClock.baron().active()) {
			long next = stationClock.baron().nextAt();
			BaronClock.BoutTimer boutTimer = stationClock.baron().boutTimer(now);
			left = next > 0 ? "Next " + clock(Math.max(0, next - now + 999) / 1000)
					: boutTimer == null ? "Starting" : boutTime(boutTimer);
			leftTip = baronStatus.getToolTipText();
			rightTip = stationClock.baron().champion().isBlank() ? null : "Fighting: " + stationClock.baron().champion();
		} else if (elapsed >= 0) {
			leftTip = labelRumble.getToolTipText();
			long s = elapsed / 1000;
			left = clock(s);
			if (s % 60 >= 55) leftColor = WARNING_RED;
			if (checkBoxRumbleShorthand.isSelected()) {
				rightTip = labelRumbleShorthand.getToolTipText();
				int minute = (int) (elapsed / 60_000);
				boolean maxDamage = stationClock.inDen() && stationClock.elitesLeft() == 0;
				// Woodhallow: the yellow range while reds are up, else the white-name insta; elsewhere the range.
				right = stationClock.inDen() ? RumbleBoard.denShorthand(minute, maxDamage, stationClock.elitesLeft() > 0)
						: "(" + RumbleBoard.shorthand(minute, maxDamage) + ")";
			}
		} else if (forageLeft >= 0) {
			leftTip = rightTip = stationClock.inDen()
					? "Time left on Woodhallow stations; red in the last 30 seconds."
					: "Time left to forage; red in the last 30 seconds.";
			// Its own option: the forage timer option is the bar above the tabs.
			left = clock((forageLeft + 999) / 1000);
			if (forageLeft <= FORAGE_WARNING_MS) leftColor = WARNING_RED;
			right = FORAGE_LABEL;
		} else if (lairRoundOn(lairLeft)) {
			leftTip = rightTip = "Time left in the Carpentry/Treasure Haul round; red in the last 15 seconds.";
			left = clock((lairLeft + 999) / 1000);
			if (lairLeft <= LAIR_WARNING_MS) leftColor = WARNING_RED;
			right = LAIR_ROUND_LABEL;
		} else if (dnavEnds > now) {
			// The wolf count stays in the Dnav panel, not here; the timer goes red with it when the pace is behind.
			leftTip = "Time left on Woodhallow stations; red when the wolves' pace is too slow.";
			left = clock((dnavEnds - now + 999) / 1000);
			leftColor = labelWolvesLeft.getForeground();
		}
		String round = !timersBottom() || !stationClock.inDen() ? ""
				: stationClock.baron().active() || denFraysDone(now) ? baronRoundLabel(stationClock.baron().boutNumber())
				: roundLabel(denRound(now));
		if (!round.equals(scanRound.getText())) scanRound.setText(round);
		scanRound.setForeground(labelWolvesLeftColor);
		if (!left.equals(scanTimer.getText())) scanTimer.setText(left);
		scanTimer.setForeground(leftColor);
		if (!right.equals(scanShorthand.getText())) scanShorthand.setText(right);
		scanShorthand.setForeground(rightColor);
		HoverText.set(scanTimer, leftTip);
		HoverText.set(scanShorthand, rightTip);
		fitScanRow();
	}

	static final String FORAGE_LABEL = "Forage", LAIR_ROUND_LABEL = "Haul";
	/** The lair round turns red in its last 15 seconds (the chat's coffin warning). */
	private static final long LAIR_WARNING_MS = 15_000;

	/** The vampire lair's carpentry/treasure haul round after a fray is on. */
	private static boolean lairRoundOn(long lairLeft) {
		return lairLeft > 0 && lairLeft <= StationClock.LAIR_ROUND_AFTER_FRAY_MS;
	}

	/** The plank alert: one short line, the counts are in its hover text. */
	static final String PLANK_TEXT = "Plank Merc";

	/**
	 * The timers' place: the bar above the tabs (top), the Scan button's row (bottom), or both. Covers the
	 * rumble, forage, Woodhallow station and vampire lair carpentry/treasure haul timers.
	 */
	private static JComboBox<String> timerPlace(JPanel section, Preferences prefs) {
		return placeChoice(section, prefs, "Timers: ", "timerplace", TIMERS_TOP,
				"<html>Rumble, forage, Woodhallow station and vampire lair carpentry/treasure haul timers:<br>"
				+ "top is a bar above the tabs, bottom is beside the Scan button</html>",
				TIMERS_TOP, TIMERS_BOTTOM, TIMERS_BOTH);
	}

	/** A labelled drop-down of places, saved in pref key; an unknown saved value falls back to fallback. */
	private static JComboBox<String> placeChoice(JPanel section, Preferences prefs, String label, String key,
			String fallback, String tip, String... choices) {
		JComboBox<String> place = new JComboBox<>(choices);
		String saved = prefs.get(key, fallback);
		place.setSelectedItem(List.of(choices).contains(saved) ? saved : fallback);
		place.addActionListener(ev -> prefs.put(key, (String) place.getSelectedItem()));
		HoverText.set(place, tip);
		place.setMaximumSize(place.getPreferredSize());
		JPanel row = new JPanel();
		row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		row.add(new JLabel(label));
		row.add(place);
		section.add(row);
		return place;
	}

	private boolean timersTop() { return !TIMERS_BOTTOM.equals(comboTimerPlace.getSelectedItem()); }
	private boolean timersBottom() { return !TIMERS_TOP.equals(comboTimerPlace.getSelectedItem()); }

	private static JCheckBox option(JPanel section, Preferences prefs, String label, String key, boolean defaultValue) {
		JCheckBox option = new JCheckBox(label, prefs.getBoolean(key, defaultValue));
		option.addActionListener(ev -> prefs.putBoolean(key, option.isSelected()));
		section.add(option);
		return option;
	}

	private final DnavTimingPanel dnavTimes;

	/**
	 * Time-left warnings: a 30 s and a 15 s box per activity, each its own setting. Ticking both warns
	 * twice. The ticked-by-default cells are the old single options, under their old keys.
	 */
	private void addWarningMatrix(JPanel section, Preferences prefs) {
		JPanel countdowns = OptionsPanel.subsection(section, "Countdown sounds");
		JPanel grid = new JPanel(new GridBagLayout());
		grid.setAlignmentX(Component.LEFT_ALIGNMENT);
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(0, 0, 0, 10);
		c.anchor = GridBagConstraints.WEST;
		c.gridy = 0;
		c.gridx = 1;
		grid.add(new JLabel("30 s"), c);
		c.gridx = 2;
		grid.add(new JLabel("15 s"), c);
		String[] when = {
				"Sound with %s seconds left on Woodhallow stations, using the game countdown or chat timing.",
				"Sound with %s seconds left to forage in Cursed Isles.",
				"Sound with %s seconds left in the Vampire Lair Carpentry/Treasure Haul round." };
		for (TimeLeftWarnings.Activity activity : TimeLeftWarnings.Activity.values()) {
			int row = activity.ordinal();
			c.gridy = row + 1;
			c.gridx = 0;
			grid.add(new JLabel(activity.label), c);
			for (int col = 0; col < 2; col++) {
				String key = col == 0 ? activity.key30 : activity.key15;
				boolean on = prefs.getBoolean(key, col == 0 ? activity.default30 : activity.default15);
				JCheckBox box = new JCheckBox((String) null, on);
				HoverText.set(box, String.format(when[row], col == 0 ? "30" : "15")
						+ " Select both times to hear two warnings.");
				box.getAccessibleContext().setAccessibleName(activity.label + ", " + (col == 0 ? "30" : "15") + " second warning");
				box.addActionListener(ev -> prefs.putBoolean(key, box.isSelected()));
				c.gridx = col + 1;
				grid.add(box, c);
				warningSounds[row][col] = box;
			}
		}
		grid.setMaximumSize(grid.getPreferredSize());
		countdowns.add(grid);
	}

	/** The solo lines for the Dnav before {@code fray}, fastest first (moves with a blank time left out). */
	private record PlanSettings(int crew, int fray, DnavTimingPanel.Settings times) { }
	private PlanSettings lastPlanSettings;
	private List<DnavPlan.Line> lastPlan = List.of();

	private List<DnavPlan.Line> plan(int fray) {
		int crew = stationClock.crew();
		if (crew <= 0 || fray < 2 || fray > 6) return List.of();
		DnavTimingPanel.Settings times = dnavTimes.settings();
		PlanSettings settings = new PlanSettings(crew, fray, times);
		if (!settings.equals(lastPlanSettings)) {
			lastPlan = DnavPlan.options(DnavPlan.needed(crew, fray), times.starting(), times.consecutive(), times.booch());
			lastPlanSettings = settings;
		}
		return lastPlan;
	}

	private static void addVolume(JPanel section, Preferences prefs) {
		Sounds.setVolume(prefs.getInt("soundvolume", 100));
		JLabel label = new JLabel("Volume " + Sounds.volume() + "%");
		JSlider slider = new JSlider(0, 100, Sounds.volume());
		label.setLabelFor(slider);
		HoverText.set(slider, "Gizmo sound volume. Plays a sample after adjustment.");
		slider.addChangeListener(ev -> {
			Sounds.setVolume(slider.getValue());
			label.setText("Volume " + slider.getValue() + "%");
			if (!slider.getValueIsAdjusting()) {
				prefs.putInt("soundvolume", slider.getValue());
				Sounds.play(Sounds.CLEAR);
			}
		});
		JPanel row = new JPanel(new BorderLayout(5, 0));
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		row.add(label, BorderLayout.WEST);
		row.add(slider, BorderLayout.CENTER);
		section.add(row);
	}

	void start() {
		rumbleClock.setFinalReportListener(stationClock::confirmGameLogEnd);
		rumbleClock.setPuzzleListener((object, at) ->
				SwingUtilities.invokeLater(() -> activityTracker.ownPuzzle(object, at)));
		files = Executors.newSingleThreadScheduledExecutor(task -> {
			Thread thread = new Thread(task, "Gizmo puzzle log");
			thread.setDaemon(true);
			return thread;
		});
		files.scheduleWithFixedDelay(() -> rumbleClock.poll(System.currentTimeMillis()), 0, 250, TimeUnit.MILLISECONDS);
		timer = new Timer(250, ev -> {
			long now = System.currentTimeMillis();
			updateRumble(now);
			if (now - lastDnavTick >= 1000) {
				lastDnavTick = now;
				playWerewolfSounds(now);
				updateDnav(now);
				// Not while stations are open: the Dnav box has the current wave then.
				boolean forecast = dnavEnds <= now && updateForecast();
				if (forecast != rumbleForecast.isVisible()) rumbleForecast.setVisible(forecast);
			}
		});
		timer.start();
	}

	void stop() {
		if (timer != null) timer.stop();
		if (files != null) files.shutdownNow();
	}

	/** CI forage deadline, pending until scanned, superseded by another forage, or the scene is left. */
	long ciAutoScanEnd() { return rumbleClock.ciAutoScanEnd(); }

	/**
	 * The activity the logs say a duty report scanned now belongs to (RecordChecker.DEN / CI / LAIR):
	 * the game log's scene, else a Lair arrival in chat. Null when they can't tell.
	 */
	String logActivity(long now) {
		return rumbleClock.scene().activity(now, stationClock.lastArrival("vampireLairs"));
	}

	long recordArrival(String activity) { return rumbleClock.scene().enteredAt(activity); }
	long recordRunEnd(String activity, long arrival) { return rumbleClock.scene().leftAt(activity, arrival); }

	/** When the client last showed a duty report no new game followed (game log), 0 if none. For auto scan. */
	long lastFinalReport() { return rumbleClock.lastFinalReport(); }

	void scanned(DRGroupData report, ActivityTracker.Period period) {
		lastReport = report;
		reportedPeriod = period;
	}

	private void createDnavTab() {
		panelDnav = new JPanel();
		panelDnav.setLayout(new BoxLayout(panelDnav, BoxLayout.Y_AXIS));
		// Text colours are set here, not left to the game's look and feel: its text areas and border
		// titles default to black on the dark background. Wolves left keeps the label yellow.
		javax.swing.border.TitledBorder dnavTitle = BorderFactory.createTitledBorder("Dnav");
		dnavTitle.setTitleColor(Color.WHITE);
		panelDnav.setBorder(BorderFactory.createCompoundBorder(dnavTitle,
				BorderFactory.createEmptyBorder(0, 3, 2, 3)));
		panelDnav.setVisible(false);
		labelWolvesLeft = new JLabel(" ");
		HoverText.set(labelWolvesLeft, "Wolves still to turn back. The signed time estimates how much station time will remain when they clear.\nRed means the current pace is too slow; ~ marks an unconfirmed starting count.\nFor pace only, progress in the first 45 seconds counts 2.1x to compensate for smaller opening boards. Later progress counts normally; remaining wolves are unchanged.\nCounts use the island scene, visible Ahoy text and chat.");
		Font dnavFont = labelWolvesLeft.getFont();
		// Sized from the window's font, like the Rumble tab (about 20 and 15 pt at the usual 12-13 pt).
		labelWolvesLeft.setFont(dnavFont.deriveFont(Font.BOLD, dnavFont.getSize2D() * 1.6f));
		labelWolvesLeft.setAlignmentX(Component.LEFT_ALIGNMENT);
		panelDnav.add(labelWolvesLeft);
		panelDnav.add(Box.createVerticalStrut(6));
		// A read-only text area rather than a label so the strategy wraps in a narrow window.
		labelStrategy = new JTextArea(" ") {
			// Full width, but only as tall as its wrapped lines (BoxLayout would otherwise stretch it).
			@Override public Dimension getMaximumSize() {
				return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
			}
		};
		labelStrategy.setEditable(false);
		HoverText.set(labelStrategy, DnavPlan.MOVE_KEY);
		labelStrategy.setFocusable(false);
		labelStrategy.setLineWrap(true);
		labelStrategy.setWrapStyleWord(true);
		labelStrategy.setOpaque(false);
		labelStrategy.setBorder(null);
		labelStrategy.setFont(dnavFont.deriveFont(Font.PLAIN, dnavFont.getSize2D() * 1.2f));
		labelStrategy.setForeground(Color.WHITE);
		labelStrategy.setAlignmentX(Component.LEFT_ALIGNMENT);
		labelStrategy.setColumns(1);   // never asks for more width than the window has
		// Its wrapped height depends on its width, so lay out again whenever the width changes.
		labelStrategy.addComponentListener(new java.awt.event.ComponentAdapter() {
			private int lastWidth = -1;
			@Override public void componentResized(java.awt.event.ComponentEvent e) {
				if (labelStrategy.getWidth() == lastWidth) return;
				lastWidth = labelStrategy.getWidth();
				SwingUtilities.invokeLater(() -> { labelStrategy.invalidate(); panelDnav.revalidate(); });
			}
		});
		panelDnav.add(labelStrategy);

		labelWolvesLeftColor = labelWolvesLeft.getForeground();
		// The starting count can be confirmed independently of the number remaining.
		ahoyRow = new JPanel();
		ahoyRow.setLayout(new BoxLayout(ahoyRow, BoxLayout.X_AXIS));
		ahoyRow.setAlignmentX(Component.LEFT_ALIGNMENT);
		JLabel ahoyLabel = new JLabel("Starting wolves: ");
		ahoyLabel.setForeground(Color.WHITE);
		HoverText.set(ahoyLabel, "Click the starting werewolf count the Ahoy tab shows, for the pace estimate");
		ahoyRow.add(ahoyLabel);
		ahoyButtons = new JPanel();
		ahoyButtons.setLayout(new BoxLayout(ahoyButtons, BoxLayout.X_AXIS));
		ahoyRow.add(ahoyButtons);
		panelDnav.add(Box.createVerticalStrut(6));
		panelDnav.add(ahoyRow);
	}

	/**
	 * When Woodhallow's current station period ends: the scene's server-adjusted deadline first;
	 * otherwise the client's own "Next wave in" countdown once it has
	 * been read this period (DenWaveClock), else the chat's estimate. 0 when no period is on. Stations are
	 * open while the chat's estimate hasn't passed, or, until the chat marks the period's end, while the
	 * client's countdown runs.
	 */
	private long denStationEnd(long now) {
		StationClock.Period period = stationClock.current();
		if (period == null || !stationClock.inDen() || now - period.start >= 360_000) return 0;
		if ("client".equals(period.timingSource)) return period.end > now ? period.end : 0;
		if (period.start != wavePeriodStart) {
			wavePeriodStart = period.start;
			waveClock.reset();
		}
		long chatEnd = stationClock.expectedEnd(period);
		long wave = waveClock.read(game, now);
		boolean open = chatEnd > now || (!period.closed() && wave > now);
		if (!open) return 0;
		return wave > now ? wave : chatEnd;
	}

	private void updateDnav(long now) {
		StationClock.Period period = stationClock.current();
		long ends = denEnds = denStationEnd(now);
		boolean inStations = ends > now && !period.lair;
		setDnavTab(inStations);
		dnavEnds = inStations ? ends : 0;
		if (!inStations) return;
		if (dnavPeriodStart != period.start) {
			dnavPeriodStart = period.start;
			manualStartingWolves = -1;
			ahoyChoices = List.of();
			wolfCount = new WolfCount();
		}
		StationClock.WolfProgress chat = stationClock.wolfProgress(period);
		if (chat == null) return;
		int half = chat.atHalf();
		Map<Integer, Double> odds = half < 0
				? DnavForecast.werewolfOdds(Math.max(1, stationClock.crew()), stationClock.frayNumber()) : Map.of();
		List<Integer> choices = half < 0 ? odds.keySet().stream().sorted().toList() : List.of(2 * half, 2 * half + 1);
		WolfCount.Reading reading = wolfCount.read(() -> {
					int fromScene = denWolves.read(game);
					return fromScene >= 0 ? fromScene : AhoyWolfCount.read(game);
				},
				chat, period.start, now, choices);

		ahoyRow.setVisible(reading.starting() < 0);
		if (ahoyRow.isVisible()) updateStartingChoices(choices);
		int startingWolves = reading.starting() >= 0 ? reading.starting() : manualStartingWolves;
		// The work is the wave's exact size from the crew and fray, whatever count it shows (DnavPlan).
		List<DnavPlan.Line> lines = plan(stationClock.frayNumber());
		String strategy = lines.isEmpty() ? "no plan available"
				: lines.stream().map(l -> l.time() + " " + l.compactName()).collect(java.util.stream.Collectors.joining("\n"));
		if (!("Solo: " + strategy).equals(labelStrategy.getText())) {
			labelStrategy.setText("Solo: " + strategy);
			HoverText.set(labelStrategy, lines.stream().map(l -> l.time() + " " + l.name())
					.collect(java.util.stream.Collectors.joining("\n")) + "\n" + DnavPlan.MOVE_KEY
					+ "\nTimes estimate the whole plan, using Options > Woodhallow > Dnav strategies.");
			panelDnav.revalidate();
		}
		showPace(reading, startingWolves, half, period.start, ends);
	}


	private void updateStartingChoices(List<Integer> choices) {
		if (choices.equals(ahoyChoices)) return;
		ahoyChoices = choices;
		ahoyButtons.removeAll();
		ButtonGroup group = new ButtonGroup();
		for (int count : choices) {
			JToggleButton button = new JToggleButton(String.valueOf(count), count == manualStartingWolves);
			button.setMargin(new Insets(1, 8, 1, 8));
			HoverText.set(button, "Choose this if Ahoy showed " + count + " werewolves when stations opened. This confirms the starting count for the pace estimate.");
			button.addActionListener(ev -> manualStartingWolves = count);
			group.add(button);
			ahoyButtons.add(button);
			ahoyButtons.add(Box.createHorizontalStrut(4));
		}
		ahoyButtons.revalidate();
		ahoyButtons.repaint();
	}

	private void showPace(WolfCount.Reading reading, int startingWolves, int half, long start, long ends) {
		int left = reading.remaining();
		String text;
		boolean late = false;
		if (left < 0) {
			text = "Waiting for wolf count";
		} else if (left == 0) {
			text = "Wolves cleared";
		} else {
			text = "Wolves " + left;
			int initial = startingWolves >= 0 ? startingWolves : 2 * half;
			long clearAt = dnavPace.clearAt(initial, left, reading.changedAt(), start);
			if (clearAt > 0) {
				long margin = ends - clearAt;
				long seconds = Math.abs(margin) / 1000;
				late = margin < 0;
				text += String.format(" (%s%d:%02d)%s", late ? "-" : "+", seconds / 60, seconds % 60,
						startingWolves < 0 ? " ~" : "");
			} else {
				text += " (measuring pace)";
			}
		}
		labelWolvesLeft.setText(text);
		labelWolvesLeft.setForeground(late ? Color.RED : labelWolvesLeftColor);
	}

	private void createRumbleTab() {
		labelRumble = new JLabel(" ");
		Font baseFont = labelRumble.getFont();
		Font bigFont = baseFont.deriveFont(Font.BOLD, baseFont.getSize2D() * 1.6f);
		Font timerFont = baseFont.deriveFont(Font.BOLD, baseFont.getSize2D() * 2.2f);
		// Timer on the left and the shorthand (recommended groups) on the right, both big, one line.
		labelRumble.setFont(timerFont);
		HoverText.set(labelRumble, "Time into the rumble; red in the last 5 seconds before the punch sizes change");
		labelRumbleShorthand = new JLabel(" ");
		labelRumbleShorthand.setFont(bigFont);
		HoverText.set(labelRumbleShorthand, "<html>Groups to charge this minute: the recommended range.<br>At Woodhallow, the range (yellow) while red werewolves are up,<br>then the groups for an insta on a white name (white)</html>");
		shorthandColor = labelRumbleShorthand.getForeground();
		// The Rumble tab is the board; the timer and shorthand go in the timer bar above the tabs.
		rumbleBoard = new RumbleBoard();
		panelRumble = new JPanel(new BorderLayout(0, 2));
		panelRumble.add(rumbleBoard, BorderLayout.CENTER);
		panelHomunculi.add(homunculi, BorderLayout.NORTH);
		// The timer bar above the tabs, for the rumble and the forages alike: the rumble timer (or the time
		// left) big on the left, the shorthand (or what is timed) on the right. The window's own background
		// and label colours from the game's look and feel, red text as the warning. During a rumble it holds
		// labelRumble and labelRumbleShorthand, otherwise labelForage and labelForageDetail.
		labelForage = new JLabel(" ");
		labelForage.setFont(timerFont);
		labelForageDetail = new JLabel(" ");
		labelForageDetail.setFont(bigFont);
		forageBar = new JPanel(new BorderLayout(8, 0));
		forageBar.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		forageBar.add(labelForage, BorderLayout.WEST);
		labelForageDetail.setHorizontalAlignment(SwingConstants.RIGHT);
		forageBar.add(labelForageDetail, BorderLayout.CENTER);
		forageBar.setVisible(false);
		// At Woodhallow: the next Dnav stations' forecast and solo strategy, in the main window (forecastPanel()).
		rumbleForecast = new DnavPanel(baseFont);
		rumbleForecast.setVisible(false);
	}

	/** The timer bar, for the main window to put above the tabs. Hidden unless a timer or the plank alert is on. */
	JComponent forageBar() {
		if (forageBar.getParent() != timerArea) {
			timerArea.setLayout(new BoxLayout(timerArea, BoxLayout.Y_AXIS));
			timerArea.add(forageBar);
			timerArea.add(baronStatus);
			timerArea.add(baronActivities);
		}
		return timerArea;
	}

	/**
	 * The main window's Dnav area: the Dnav box (wolves left, solo strategy, starting count) while stations
	 * are open, and the Next Dnav forecast between stations at Woodhallow, from the first fray.
	 */
	JComponent forecastPanel() {
		if (panelDnav.getParent() != dnavArea) {
			dnavArea.setLayout(new BoxLayout(dnavArea, BoxLayout.Y_AXIS));
			panelDnav.setAlignmentX(Component.LEFT_ALIGNMENT);
			rumbleForecast.setAlignmentX(Component.LEFT_ALIGNMENT);
			dnavArea.add(panelDnav);
			dnavArea.add(rumbleForecast);
		}
		return dnavArea;
	}


	/** Moves the Homs counter above the Scan row (bottom) or back into its tab's panel. */
	private void placeHomunculi(boolean bottom) {
		Container want = bottom ? dnavArea : panelHomunculi;
		if (homunculi.getParent() == want) return;
		Container was = homunculi.getParent();
		if (bottom) { forecastPanel(); homunculi.setAlignmentX(Component.LEFT_ALIGNMENT); dnavArea.add(homunculi, 0); }
		else panelHomunculi.add(homunculi, BorderLayout.NORTH);
		for (Container c : new Container[]{was, want}) {
			if (c instanceof JComponent j) { j.revalidate(); j.repaint(); }
		}
	}

	private void updateRumble(long now) {
		baronStatus.setText(baronText(now));
		baronStatus.setVisible(stationClock.inDen() && !stationClock.baron().active() && timersTop());
		Map<String, BaronClock.Activity> activities = stationClock.baron().activities(now);
		List<String> activityLines = new ArrayList<>();
		for (BaronClock.Activity activity : BaronClock.Activity.values()) {
			if (activity == BaronClock.Activity.UNKNOWN || activity == BaronClock.Activity.RUMBLING) continue;
			String names = String.join(", ", activities.entrySet().stream().filter(e -> e.getValue() == activity)
					.map(Map.Entry::getKey).toList());
			if (!names.isEmpty()) activityLines.add((activity == BaronClock.Activity.HAULING ? "TH: "
					: activity == BaronClock.Activity.FORAGING ? "Foraging: " : "Waiting: ") + names);
		}
		Map<String, Integer> activityCodes = stationClock.baron().activityCodes(now);
		Map<Integer, List<String>> unknown = new java.util.TreeMap<>();
		activities.forEach((pirate, activity) -> {
			if (activity == BaronClock.Activity.UNKNOWN)
				unknown.computeIfAbsent(activityCodes.get(pirate), unused -> new ArrayList<>()).add(pirate);
		});
		unknown.forEach((code, names) -> activityLines.add("Activity " + code + ": " + String.join(", ", names)));
		String activityText = String.join("\n", activityLines);
		if (!activityText.equals(baronActivities.getText())) baronActivities.setText(activityText);
		baronActivities.setVisible(false);
		CiSwordfight sword = rumbleClock.ciSwordfight();
		boolean ci = RecordChecker.CI.equals(selectedActivity);
		if (sword.round() != homunculiRound) { homunculiRound = sword.round(); homunculi.reset(); }
		boolean colours = ci && sword.showColours();
		Object homsPlace = comboHomsPlace.getSelectedItem();
		placeHomunculi(colours && HOMS_BOTTOM.equals(homsPlace));
		colours &= HOMS_TAB.equals(homsPlace);
		int homunculiTab = tabbedPane.indexOfComponent(panelHomunculi);
		if (colours && homunculiTab < 0) {
			tabBeforeHomunculi = userTab();
			tabbedPane.addTab("Homs", panelHomunculi);
			tabbedPane.setSelectedComponent(panelHomunculi);
		} else if (!colours && homunculiTab >= 0) {
			removeAutoTab(panelHomunculi, tabBeforeHomunculi);
		}
		long elapsed = rumbleClock.elapsed(now);
		long forageLeft = rumbleClock.forageLeft(now);
		playTimerSounds(now, elapsed, forageLeft);
		// Cursed Isles: more pirates + mercs aboard than the next fray takes. Not shown during the forage;
		// once it ends, until the next fray starts, it fills the tab and the voice line repeats.
		MercPlank plank = rumbleClock.plank();
		int toPlank = elapsed < 0 && plank.betweenFrays() ? plank.toPlank() : 0;
		// The alert always shows; the "CI: Plank reminder" option is just its voice line.
		boolean plankAlert = toPlank > 0 && forageLeft < 0;
		if (plankAlert && checkBoxPlankSound.isSelected() && now - plankPlayedAt >= PLANK_REPEAT_MS) {
			plankPlayedAt = now;
			Sounds.play(Sounds.PLANK);
		}
		String plankText = PLANK_TEXT;
		// The bar: the Cursed Isles forage (game log), else Woodhallow's stations (the client's countdown).
		// The Scan row shows Woodhallow's normal stations in its Dnav branch (with wolves left), so it only
		// takes the Den's final, Dnav-less lair period as a forage. Sounds: TimeLeftWarnings.
		long shownForageLeft = forageLeft >= 0 ? forageLeft : denForageLeft(now);
		long scanForageLeft = forageLeft >= 0 ? forageLeft : dnavEnds > now ? -1 : shownForageLeft;
		updateScanRow(now, elapsed, scanForageLeft, toPlank, plankAlert);

		boolean board = elapsed >= 0 && checkBoxRumbleBoard.isSelected();
		boolean shorthand = elapsed >= 0 && checkBoxRumbleShorthand.isSelected();
		// No forage on: the vampire lair's carpentry/treasure haul round, styled the same.
		long lairLeft = stationClock.lairTimerEnd() - now;
		boolean lairRound = shownForageLeft < 0 && lairRoundOn(lairLeft);
		long barLeft = lairRound ? lairLeft : shownForageLeft;
		boolean baronOn = stationClock.baron().active() && timersTop();
		boolean rumbleOn = !baronOn && elapsed >= 0 && timersTop();
		boolean foraging = elapsed < 0 && barLeft >= 0 && timersTop();
		updateTimerBar(rumbleOn);
		if (baronOn) updateBaronBar(now);
		else if (!rumbleOn) updateForageBar(barLeft, lairRound, foraging, plankAlert, plankText, plank, toPlank);
		// The Rumble tab is the board.
		int index = tabbedPane.indexOfComponent(panelRumble);
		if (board && index < 0) {
			tabBeforeRumble = userTab();
			tabbedPane.addTab("Rumble", panelRumble);
			tabbedPane.setSelectedComponent(panelRumble);
		} else if (!board && index >= 0) {
			removeAutoTab(panelRumble, tabBeforeRumble);
		}
		boolean woodhallow = stationClock.inDen();
		boolean maxDamage = woodhallow && stationClock.elitesLeft() == 0;
		int minute = (int) (elapsed / 60_000);
		if (board) {
			rumbleBoard.setVisible(true);
			rumbleBoard.setMinute(minute);
			rumbleBoard.setWerewolfFight(woodhallow, maxDamage);
		}
		if (!rumbleOn) {
			rumbleSecond = -1;
			rumbleGroups = null;
			return;
		}
		long seconds = elapsed / 1000;
		if (seconds != rumbleSecond) {
			rumbleSecond = seconds;
			labelRumble.setText(clock(seconds));
			labelRumble.setForeground(seconds % 60 >= 55 ? FORAGE_RED : labelWolvesLeftColor);
		}
		labelRumbleShorthand.setVisible(shorthand);
		if (shorthand) {
			String groups = woodhallow ? RumbleBoard.denShorthand(minute, maxDamage, stationClock.elitesLeft() > 0)
					: RumbleBoard.shorthand(minute, maxDamage);
			if (!groups.equals(rumbleGroups)) {
				rumbleGroups = groups;
				labelRumbleShorthand.setText(groups);
			}
		}
	}

	/** Baron bouts run island-wide, including the first champion while this client is hauling. */
	private void updateBaronBar(long now) {
		BaronClock baron = stationClock.baron();
		long next = baron.nextAt();
		BaronClock.BoutTimer timer = baron.boutTimer(now);
		labelForage.setText(next > 0 ? "Next " + clock(Math.max(0, next - now + 999) / 1000)
				: timer == null ? "Starting" : boutTime(timer));
		labelForageDetail.setText(baron.champion().isBlank() ? " " : baron.champion());
		labelForage.setForeground(labelWolvesLeftColor);
		labelForageDetail.setForeground(shorthandColor);
		labelForageDetail.setHorizontalAlignment(SwingConstants.RIGHT);
		BorderLayout layout = (BorderLayout) forageBar.getLayout();
		if (!BorderLayout.WEST.equals(layout.getConstraints(labelForage))) {
			forageBar.remove(labelForage);
			forageBar.add(labelForage, BorderLayout.WEST);
			forageBar.revalidate();
		}
		HoverText.set(forageBar, baronStatus.getToolTipText());
		HoverText.set(labelForage, baronStatus.getToolTipText());
		HoverText.set(labelForageDetail, baronStatus.getToolTipText());
		forageBar.setVisible(true);
	}

	/** Puts the rumble's labels in the timer bar during a rumble (and shows it), the forage ones otherwise. */
	private void updateTimerBar(boolean rumble) {
		boolean holdsRumble = labelRumble.getParent() == forageBar;
		if (rumble != holdsRumble) {
			forageBar.removeAll();
			forageBar.add(rumble ? labelRumble : labelForage, BorderLayout.WEST);
			forageBar.add(rumble ? labelRumbleShorthand : labelForageDetail, BorderLayout.CENTER);
			(rumble ? labelRumbleShorthand : labelForageDetail).setHorizontalAlignment(SwingConstants.RIGHT);
			HoverText.set(forageBar, null);
			forageBar.revalidate();
			forageBar.repaint();
		}
		if (rumble && !forageBar.isVisible()) forageBar.setVisible(true);
	}

	/**
	 * The forage bar, above whichever tab is open: the time left to forage (2:00 down), red text in
	 * the last 30 seconds, or the vampire lair's carpentry/treasure haul round (red in the last 15); after the
	 * forage, the plank alert in red while it lasts. Hidden otherwise.
	 */
	private void updateForageBar(long forageLeft, boolean lairRound, boolean foraging, boolean plankAlert, String plankText,
			MercPlank plank, int toPlank) {
		boolean show = foraging || plankAlert;
		if (forageBar.isVisible() != show) forageBar.setVisible(show);
		if (!show) return;
		// The long plank warning needs its own row; opposing WEST/EAST labels overlap on narrow windows.
		BorderLayout layout = (BorderLayout) forageBar.getLayout();
		String position = plankAlert ? BorderLayout.NORTH : BorderLayout.WEST;
		if (!position.equals(layout.getConstraints(labelForage))) {
			forageBar.remove(labelForage);
			forageBar.add(labelForage, position);
			forageBar.revalidate();
			forageBar.repaint();
		}
		labelForageDetail.setHorizontalAlignment(plankAlert ? SwingConstants.LEFT : SwingConstants.RIGHT);
		String time, detail, tip;
		boolean red;
		if (plankAlert) {
			time = plankText;
			detail = " ";
			tip = plank.pirates() + " pirates and " + plank.mercs() + " mercs aboard; the next fray takes "
					+ (plank.pirates() + plank.mercs() - toPlank) + ", so plank " + toPlank + (toPlank == 1 ? " merc" : " mercs");
			red = true;
		} else {
			time = clock((forageLeft + 999) / 1000);
			detail = " ";
			tip = lairRound ? "Time left in the carpentry/treasure haul round; red in the last 15 seconds"
					: stationClock.inDen() ? "Time left on Woodhallow stations; red in the last 30 seconds"
					: "Time left to forage; red in the last 30 seconds";
			red = forageLeft <= (lairRound ? LAIR_WARNING_MS : FORAGE_WARNING_MS);
		}
		if (!time.equals(labelForage.getText())) labelForage.setText(time);
		if (!detail.equals(labelForageDetail.getText())) labelForageDetail.setText(detail);
		HoverText.set(forageBar, tip);
		HoverText.set(labelForage, tip);
		HoverText.set(labelForageDetail, tip);
		labelForage.setForeground(red ? FORAGE_RED : labelWolvesLeftColor);
		labelForageDetail.setForeground(plankAlert ? FORAGE_RED : shorthandColor);
	}

	/**
	 * Woodhallow's stations, every period including the final "Plunder the lair!" one: milliseconds left,
	 * from the client's "Next wave in" countdown (else the chat's estimate), or -1 when none is on.
	 */
	private long denForageLeft(long now) {
		return denEnds > now ? denEnds - now : -1;
	}

	private boolean updateForecast() {
		if (!stationClock.inDen() || stationClock.baron().active()) return false;
		int fray = stationClock.frayNumber();
		if (fray < 1 || fray > 5) return false;   // the lair (6) has no Dnav after it
		int crew = stationClock.crew();
		if (crew <= 0) return false;              // known from the first "still standin'"
		int deaths = stationClock.frayDeaths();
		// Team pace: each navigator's werewolf points in the last duty report per minute on Nav, as if
		// they navigate the whole of the next stations. A pirate who also foraged is timed by their own
		// time on Nav when it's known; otherwise the whole station period is assumed.
		double team = 0;
		StationClock.Period lp = stationClock.lastEnded(System.currentTimeMillis());
		long len = reportedPeriod == null || lp == null || Math.abs(reportedPeriod.start - lp.start) > 5000
				? 0 : reportedPeriod.end - reportedPeriod.start;
		if (lastReport != null && len > 0 && lastReport.data.containsKey("Navigating"))
			for (ActivityTracker.Row row : reportedPeriod.rows) {
				if (!row.woodhallowNav || row.tooBrief()) continue;
				long navMs = row.hasRate() ? Math.min(row.ms, len) : len;
				team += ActivityTracker.navPoints(row) / (navMs / 60000.0);
			}
		DnavForecast f = DnavForecast.during(fray, crew, deaths, team);
		// The work is the wave's exact size (DnavPlan), so the solo lines don't depend on the count shown.
		rumbleForecast.show(f, plan(f.nextFray));
		return true;
	}

	/**
	 * Woodhallow and lair alerts, from the chat log's own messages: a rising chime on "...turned back
	 * the last werewolf!", and Thalassa's warning on "The wolf-kin gather! 30 seconds!" and on the
	 * lair's "Ye hear the sound of rustling in coffins." (15 s left of the round).
	 */
	private void playWerewolfSounds(long now) {
		// Only live messages (the chat log is also read back at startup).
		long cleared = stationClock.lastWolfClearedAt(), thirty = stationClock.thirtySecondsAt();
		if (checkBoxClearSound.isSelected() && cleared > 0 && cleared != clearPlayedFor && now - cleared < 15_000) {
			clearPlayedFor = cleared;
			Sounds.play(Sounds.CLEAR);
		}
		// Woodhallow: the client's countdown (denEnds), else 30 s after the chat's "30 seconds!" line.
		long denEnd = denEnds > now ? denEnds : thirty > 0 ? thirty + TimeLeftWarnings.THIRTY_MS : 0;
		warn(TimeLeftWarnings.Activity.WOODHALLOW, denEnd, denEnd, now);
		// Vampire Lair: 30 s from the round timer (fray end + 2:03); 15 s from the coffin warning, which
		// the chat gives 15 s before the round ends.
		warn(TimeLeftWarnings.Activity.VAMPIRE_LAIR, stationClock.lairTimerEnd(), stationClock.lastLairRoundEnd(), now);
	}

	/** The matrix's two cells for one activity: the 30 s warning against end30, the 15 s one against end15. */
	private void warn(TimeLeftWarnings.Activity activity, long end30, long end15, long now) {
		JCheckBox[] boxes = warningSounds[activity.ordinal()];
		if (timeLeftWarnings.due(activity, TimeLeftWarnings.THIRTY_MS, end30, now) && boxes[0].isSelected())
			Sounds.play(Sounds.THIRTY_SECONDS);
		if (timeLeftWarnings.due(activity, TimeLeftWarnings.FIFTEEN_MS, end15, now) && boxes[1].isSelected())
			Sounds.play(Sounds.THIRTY_SECONDS);
	}

	/**
	 * The rumble's minute warning (5 s before the punch sizes change, once a minute) and the
	 * Cursed Isles time-left warnings (the sound matrix), through the same separate-process player as the rest.
	 */
	private void playTimerSounds(long now, long rumbleElapsed, long forageLeft) {
		if (rumbleElapsed < 0) rumbleWarnedMinute = -1;
		else {
			long sec = rumbleElapsed / 1000, minute = sec / 60;
			if (60 - sec % 60 <= 5 && rumbleWarnedMinute != minute) {
				rumbleWarnedMinute = minute;
				if (checkBoxRumbleSound.isSelected()) Sounds.play(Sounds.RUMBLE_WARNING);
			}
		}
		long forageEnd = forageLeft >= 0 ? rumbleClock.forageEndsAt() : 0;
		warn(TimeLeftWarnings.Activity.CURSED_ISLES, forageEnd, forageEnd, now);
	}

	/** Shows the Dnav box (in the main window, where Next Dnav sits) during stations; hides it after. */
	private void setDnavTab(boolean show) {
		if (panelDnav.isVisible() != show) panelDnav.setVisible(show);
	}

	/** The selected user tab, or the tab from before Gizmo opened an automatic gameplay tab. */
	private Component userTab() {
		Component c = tabbedPane.getSelectedComponent();
		if (c == panelRumble) return tabBeforeRumble;
		return c == panelHomunculi ? tabBeforeHomunculi : c;
	}

	/** Removes an automatic tab; if it was showing, goes back to the user's tab (or the first tab). */
	private void removeAutoTab(Component tab, Component back) {
		boolean wasOnIt = tabbedPane.getSelectedComponent() == tab;
		tabbedPane.remove(tab);
		if (!wasOnIt) return;
		if (back != null && tabbedPane.indexOfComponent(back) >= 0) tabbedPane.setSelectedComponent(back);
		else if (tabbedPane.getTabCount() > 0) tabbedPane.setSelectedIndex(0);
	}
}

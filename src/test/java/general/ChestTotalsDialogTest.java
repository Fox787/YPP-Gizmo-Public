package main.java.general;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ChestTotalsDialogTest {

	@Test
	@Timeout(15)
	void gameRemainsClickableDuringEntryAndValidationAndExportWaitsForTotals() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		JFrame[] frames = new JFrame[2];
		ChestTotalsDialog[] prompt = new ChestTotalsDialog[1];
		JButton[] gameButton = new JButton[1];
		CountDownLatch opened = new CountDownLatch(1), gameClicked = new CountDownLatch(1);
		CompletableFuture<int[]> result = new CompletableFuture<>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				frames[0] = new JFrame("Game interaction test");
				JButton move = new JButton("Move around");
				gameButton[0] = move;
				move.addActionListener(e -> gameClicked.countDown());
				frames[0].add(move);
				frames[0].setBounds(40, 60, 220, 160);
				frames[0].setVisible(true);
				frames[1] = new JFrame("Gizmo interaction test");
				frames[1].setBounds(330, 60, 580, 320);
				frames[1].setVisible(true);
				prompt[0] = new ChestTotalsDialog(frames[1], new BootyExporter.ChestGap(3994, 1587,
						new int[]{345, 562, 680}));
				prompt[0].addWindowListener(new WindowAdapter() {
					@Override public void windowOpened(WindowEvent e) { opened.countDown(); }
				});
			});
			SwingUtilities.invokeLater(() -> {
				prompt[0].setVisible(true);
				result.complete(prompt[0].additionalChests());
			});
			assertTrue(opened.await(3, TimeUnit.SECONDS));
			assertFalse(result.isDone(), "Export must wait until the user answers");
			SwingUtilities.invokeAndWait(() -> {
				button(prompt[0], "Use chest totals").doClick();
				assertTrue(prompt[0].isVisible(), "Invalid totals must keep the prompt open");
				assertEquals(1, java.util.Arrays.stream(Window.getWindows())
						.filter(w -> w instanceof JDialog && w.isVisible()).count(), "Validation stays inside the prompt");
			});
			// Queue events through the modal event filter, without depending on desktop focus or cursor position.
			EventQueue events = Toolkit.getDefaultToolkit().getSystemEventQueue();
			for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED})
				events.postEvent(new MouseEvent(gameButton[0], id, System.currentTimeMillis(), 0,
						20, 20, 1, false, MouseEvent.BUTTON1));
			assertTrue(gameClicked.await(3, TimeUnit.SECONDS), "Game must receive mouse clicks through the modal event filter");
			assertFalse(result.isDone());
			SwingUtilities.invokeAndWait(() -> {
				List<JSpinner> counts = descendants(prompt[0], JSpinner.class);
				int[] totals = {1922, 1282, 788};
				for (int i = 0; i < 3; i++) counts.get(i).setValue(totals[i]);
				button(prompt[0], "Use chest totals").doClick();
				assertTrue(prompt[0].isVisible(), "The supplied totals leave two of the 3994 opened chests unclassified");
				assertNull(prompt[0].additionalChests());
				counts.get(0).setValue(1924);
				descendants(prompt[0], JCheckBox.class).get(0).setSelected(true);
				button(prompt[0], "Use chest totals").doClick();
				assertFalse(prompt[0].isDisplayable(), descendants(prompt[0], JLabel.class).stream()
						.map(JLabel::getText).toList().toString());
			});
			assertArrayEquals(new int[]{443, 720, 1244}, result.get(3, TimeUnit.SECONDS));
			assertTrue(prompt[0].dontAskAgain());
		} finally {
			SwingUtilities.invokeAndWait(() -> {
				if (prompt[0] != null) prompt[0].dispose();
				for (JFrame frame : frames) if (frame != null) frame.dispose();
			});
		}
	}

	@Test
	void exportAsIsAndWindowCloseLeaveCountsUnchanged() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		SwingUtilities.invokeAndWait(() -> {
			JFrame owner = new JFrame();
			try {
				for (boolean close : new boolean[]{false, true}) {
					ChestTotalsDialog dialog = new ChestTotalsDialog(owner,
							new BootyExporter.ChestGap(100, 50, new int[]{0, 0, 50}));
					try {
						if (close) dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING));
						else button(dialog, "Export as is").doClick();
						assertNull(dialog.additionalChests());
						assertFalse(dialog.isDisplayable());
					} finally { dialog.dispose(); }
				}
			} finally { owner.dispose(); }
		});
	}

	private static JButton button(Container root, String text) {
		return descendants(root, JButton.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
	}

	private static <T> List<T> descendants(Container root, Class<T> type) {
		List<T> result = new ArrayList<>();
		for (Component child : root.getComponents()) {
			if (type.isInstance(child)) result.add(type.cast(child));
			if (child instanceof Container container) result.addAll(descendants(container, type));
		}
		return result;
	}
}

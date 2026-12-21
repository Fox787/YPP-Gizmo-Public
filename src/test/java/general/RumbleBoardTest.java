package main.java.general;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RumbleBoardTest {

	@Test
	void everyThickBandGetsNumbersWhenTheDigitsFit() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			RumbleBoard board = new RumbleBoard();
			board.setFont(new Font(Font.DIALOG, Font.PLAIN, 12));
			board.setMinute(2);
			board.setWerewolfFight(true, true);
			board.setSize(280, 114);
			BufferedImage image = render(board);
			int left = board.getFontMetrics(new Font(Font.DIALOG, Font.BOLD, 11)).stringWidth("18") + 9;
			// All two- and three-row bands have room, including adjacent equal-height bands.
			for (int centre : new int[]{7, 18, 29, 43, 57, 71, 90, 101})
				assertNotEquals(new Color(0x2b2b2b).getRGB(), image.getRGB(left - 3, centre), "missing group label at " + centre);
			boolean dropOffVisible = false;
			for (int x = left + 5; x < left + 18; x++) for (int y = 3; y < 11; y++)
				if (image.getRGB(x, y) == Color.BLACK.getRGB()) dropOffVisible = true;
			assertTrue(dropOffVisible, "the top two-row band also has room for its drop-off number");
		});
	}

	@Test
	void largeBandsKeepTheirLabelsWhenAThinHighlightedEndpointWouldOverlap() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			RumbleBoard board = new RumbleBoard();
			board.setFont(new Font(Font.DIALOG, Font.PLAIN, 12));
			board.setMinute(2);
			board.setWerewolfFight(true, true);
			board.setSize(280, 114);
			BufferedImage image = render(board);
			int tickX = board.getFontMetrics(new Font(Font.DIALOG, Font.BOLD, 11)).stringWidth("18") + 6;
			// Eight groups has a three-row rectangle centred at 71; the six-group
			// endpoint is a one-row strip centred at 82. Their labels cannot both fit.
			assertNotEquals(new Color(0x2b2b2b).getRGB(), image.getRGB(tickX, 71), "label the larger eight-group rectangle");
			assertEquals(new Color(0x2b2b2b).getRGB(), image.getRGB(tickX, 82), "omit the thin six-group strip instead");
		});
	}

	@Test
	void shortBoardsUseTheAvailableWidthAndExposeEveryBandOnHover() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (int width : new int[]{150, 300}) for (int height : new int[]{92, 138, 184}) {
				for (int minute = 0; minute < 16; minute++) for (int mode = 0; mode < 3; mode++) {
					RumbleBoard board = new RumbleBoard();
					board.setSize(width, height);
					board.setMinute(minute);
					board.setWerewolfFight(mode > 0, mode == 2);
					BufferedImage image = render(board);
					for (var entry : RumbleBoard.TABLE.get(minute).entrySet()) {
						int[] data = entry.getValue();
						// Each punch's band ends at its total rows sent on the twenty-row scale.
						int y = 2 + (int) Math.round((20 - data[1] + data[2] / 2.0) * (height - 4) / 20.0);
						String help = board.getToolTipText(mouse(board, width - 8, y));
						assertEquals("<html>" + entry.getKey() + " charged groups<br>" + data[1]
								+ " rows sent<br>" + data[0] + " drop-off</html>", help);
						assertNotEquals(new Color(0x2b2b2b).getRGB(), image.getRGB(width - 8, y),
								"The band must reach the right side even in a short window");
					}
				}
			}
		});
	}

	@Test
	void hoverUsesTheSameInsetsAsTheDrawing() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			RumbleBoard board = new RumbleBoard();
			board.setBorder(BorderFactory.createEmptyBorder(7, 11, 9, 13));
			board.setSize(174, 108); // 150 x 92 inside the border.
			render(board);
			assertEquals("<html>16 charged groups<br>18 rows sent<br>16 drop-off</html>",
					board.getToolTipText(mouse(board, 150, 7 + 15)));
			assertFalse(board.getToolTipText(mouse(board, 5, 22)).contains("charged groups<br>"));
			assertFalse(board.getToolTipText(mouse(board, 165, 22)).contains("charged groups<br>"));
			assertFalse(board.getToolTipText(mouse(board, 150, 3)).contains("charged groups<br>"));
		});
	}

	@Test
	void tinyAndTallBoardsRenderWithoutErrors() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			RumbleBoard board = new RumbleBoard();
			board.setWerewolfFight(true, true);
			for (int width : new int[]{1, 20, 150}) for (int height : new int[]{1, 4, 20, 46, 360}) {
				board.setSize(width, height);
				render(board);
			}
			board.setBorder(BorderFactory.createEmptyBorder(5, 7, 9, 11));
			board.setSize(10, 10);
			render(board);
		});
	}

	private static MouseEvent mouse(RumbleBoard board, int x, int y) {
		return new MouseEvent(board, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false);
	}

	private static BufferedImage render(RumbleBoard board) {
		BufferedImage image = new BufferedImage(board.getWidth(), board.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		board.paint(graphics);
		graphics.dispose();
		return image;
	}
}

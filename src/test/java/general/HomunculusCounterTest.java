package main.java.general;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicButtonUI;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class HomunculusCounterTest {
	/** Like the game skin, paint a texture colour regardless of the button's background property. */
	public static class TexturedButtonUI extends BasicButtonUI {
		public static ComponentUI createUI(JComponent component) { return new TexturedButtonUI(); }
		@Override public void update(Graphics graphics, JComponent component) {
			graphics.setColor(Color.PINK);
			graphics.fillRect(0, 0, component.getWidth(), component.getHeight());
			paint(graphics, component);
		}
	}

	@Test
	void swordColoursSurviveAButtonSkinAndUiRefresh() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Object previous = UIManager.get("ButtonUI");
			try {
				UIManager.put("ButtonUI", TexturedButtonUI.class.getName());
				JButton ordinary = new JButton();
				ordinary.setBackground(Color.BLUE);
				assertEquals(Color.PINK.getRGB(), paintedColour(ordinary));
				var counter = new HomunculusCounter();
				assertSwordColours(counter);
				SwingUtilities.updateComponentTreeUI(counter);
				assertSwordColours(counter);
				JPanel grid = (JPanel) counter.getComponent(1);
				((JButton) grid.getComponent(0)).doClick(0);
				assertEquals(1, counter.totals().get("Blue"));
			} finally {
				UIManager.put("ButtonUI", previous);
			}
		});
	}

	private static void assertSwordColours(HomunculusCounter counter) {
		int[] colours = {0xffffff, 0xffe033, 0x800080, 0xcc8844, 0x0275d8, 0xd9534f, 0x5cb85c, 0x343a40};
		JPanel grid = (JPanel) counter.getComponent(1);
		for (int i = 0; i < colours.length; i++) {
			JButton button = (JButton) grid.getComponent(i);
			assertEquals(new Color(colours[i]).getRGB(), paintedColour(button), button.getText());
		}
	}

	private static int paintedColour(JButton button) {
		button.setSize(160, 32);
		BufferedImage image = new BufferedImage(160, 32, BufferedImage.TYPE_INT_RGB);
		Graphics graphics = image.getGraphics();
		try { button.paint(graphics); }
		finally { graphics.dispose(); }
		return image.getRGB(8, 8);
	}
}

package dev.voicesorcery.client.ui.widgets;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** One labelled stat row inside the preview/stat panels. */
public final class StatRow {
	private StatRow() {
	}

	public static int draw(GuiGraphics graphics, Font font, int x, int y, int maxWidth, Component label,
			String value, int labelColor, int valueColor) {
		graphics.drawString(font, UiKit.fit(font, label, maxWidth), x, y, labelColor, false);
		int labelWidth = font.width(label);
		int valueX = x + Math.min(labelWidth + 4, maxWidth - 20);
		graphics.drawString(font, UiKit.fit(font, value, Math.max(20, x + maxWidth - valueX)), valueX, y, valueColor,
				false);
		return y + 10;
	}
}

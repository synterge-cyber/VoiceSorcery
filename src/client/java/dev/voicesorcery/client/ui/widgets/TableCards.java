package dev.voicesorcery.client.ui.widgets;

import dev.voicesorcery.client.ui.layout.TableStyle;

import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.network.chat.Component;

/** Shared bounded card panel helpers built on {@link TableCardWidget} and {@link FrameLayout}. */
public final class TableCards {
	private TableCards() {
	}

	/**
	 * Wraps an already-sized content layout in a padded card background. The
	 * content receives {@code TableStyle.CARD_PAD} on every side via
	 * {@link FrameLayout}'s centered child placement.
	 */
	public static FrameLayout panel(Layout content, int cardWidth, Component narration) {
		content.arrangeElements();
		int width = Math.max(0, cardWidth);
		int height = content.getHeight() + 2 * TableStyle.CARD_PAD;
		TableCardWidget background = new TableCardWidget(0, 0, width, height, narration,
				(graphics, font, x, y, w, h) -> {
				});
		FrameLayout frame = new FrameLayout();
		frame.setMinDimensions(width, height);
		frame.addChild(background);
		frame.addChild(content);
		frame.arrangeElements();
		return frame;
	}

	/** Card panel with a custom bounded content renderer, using the supplied height. */
	public static FrameLayout panel(int cardWidth, int cardHeight, Component narration,
			TableCardWidget.Renderer renderer) {
		int width = Math.max(0, cardWidth);
		int height = Math.max(0, cardHeight);
		TableCardWidget card = new TableCardWidget(0, 0, width, height, narration, renderer);
		FrameLayout frame = new FrameLayout();
		frame.setMinDimensions(width, height);
		frame.addChild(card);
		frame.arrangeElements();
		return frame;
	}
}

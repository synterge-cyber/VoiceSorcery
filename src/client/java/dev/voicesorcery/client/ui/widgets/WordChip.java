package dev.voicesorcery.client.ui.widgets;

import dev.voicesorcery.word.Word;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Selectable Word chip grouped under Form/Effect/Modifier; text shows selected state. */
public final class WordChip extends AbstractWidget {
	private final Identifier wordId;
	private final int wordWeight;
	private final Runnable onToggle;
	private boolean selected;

	public WordChip(int x, int y, int width, int height, Word word, int weight, boolean selected, Runnable onToggle) {
		super(x, y, width, height, label(word, weight, selected));
		this.wordId = word.id();
		this.wordWeight = weight;
		this.selected = selected;
		this.onToggle = onToggle;
	}

	private static Component label(Word word, int weight, boolean selected) {
		return Component.literal((selected ? "[x] " : "[ ] ") + UiKit.wordName(word.id()).getString() + " (" + weight + ")");
	}

	public Identifier wordId() {
		return wordId;
	}

	public int wordWeight() {
		return wordWeight;
	}

	public boolean selected() {
		return selected;
	}

	public void setSelected(boolean selected) {
		this.selected = selected;
		this.setMessage(labelText(selected));
	}

	private Component labelText(boolean selected) {
		return Component.literal((selected ? "[x] " : "[ ] ") + UiKit.wordName(wordId).getString() + " (" + wordWeight + ")");
	}

	@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		int fill = selected ? UiKit.COLOR_SELECTED : (isHoveredOrFocused() ? UiKit.COLOR_CARD_HOVER : UiKit.COLOR_CARD);
		int border = selected ? UiKit.COLOR_ACCENT : (isHoveredOrFocused() ? UiKit.COLOR_BORDER : UiKit.COLOR_BORDER_MUTED);
		UiKit.box(graphics, getX(), getY(), getWidth(), getHeight(), fill, border);
		String text = UiKit.fit(Minecraft.getInstance().font, getMessage(), getWidth() - 6);
		graphics.drawString(Minecraft.getInstance().font, text, getX() + 4,
				getY() + Math.max(2, (getHeight() - 8) / 2), COLOR_TEXT_FOR_STATE(), false);
	}

	private int COLOR_TEXT_FOR_STATE() {
		return selected ? UiKit.COLOR_ACCENT : UiKit.COLOR_TEXT;
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (!active) {
			return;
		}
		playDownSound(Minecraft.getInstance().getSoundManager());
		onToggle.run();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!active) {
			return false;
		}
		if (event.isConfirmation()) {
			onToggle.run();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}

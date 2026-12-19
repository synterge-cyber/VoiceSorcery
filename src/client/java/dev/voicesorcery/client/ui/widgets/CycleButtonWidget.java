package dev.voicesorcery.client.ui.widgets;

import java.util.List;
import java.util.function.IntConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Compact bounded cycle selector used by the Advanced Forge for typed
 * booleans, strings, kinds, Words, and mutations. Click the left or right
 * control (or use arrow keys) to move through the supplied option list.
 */
public final class CycleButtonWidget extends AbstractWidget {
	private final Component title;
	private final List<String> values;
	private final List<String> labels;
	private final IntConsumer onChange;
	private int index;

	public CycleButtonWidget(int x, int y, int width, int height, Component title,
			List<String> values, List<String> labels, String selected, IntConsumer onChange) {
		this(x, y, width, height, title, values, labels, indexOf(values, selected), onChange);
	}

	public CycleButtonWidget(int x, int y, int width, int height, Component title,
			List<String> values, List<String> labels, int index, IntConsumer onChange) {
		super(x, y, width, height, title);
		this.title = title == null ? Component.empty() : title;
		this.values = values == null ? List.of() : List.copyOf(values);
		this.labels = labels == null ? List.of() : List.copyOf(labels);
		this.onChange = onChange;
		this.index = this.values.isEmpty() ? -1 : Math.max(0, Math.min(this.values.size() - 1, index));
		this.active = !this.values.isEmpty();
		updateMessage();
	}

	private static int indexOf(List<String> values, String selected) {
		if (values == null || values.isEmpty()) {
			return -1;
		}
		int position = values.indexOf(selected);
		return position < 0 ? 0 : position;
	}

	public int index() {
		return index;
	}

	public String selectedValue() {
		return index >= 0 && index < values.size() ? values.get(index) : "";
	}

	private String selectedLabel() {
		if (index < 0 || index >= labels.size()) {
			return "";
		}
		return labels.get(index);
	}

	public void setIndex(int next) {
		if (values.isEmpty()) {
			return;
		}
		int clamped = Math.max(0, Math.min(values.size() - 1, next));
		if (clamped != index) {
			index = clamped;
			updateMessage();
		}
	}

	private void updateMessage() {
		setMessage(Component.literal(title.getString() + ": " + selectedLabel()));
	}

	private void cycle(int delta) {
		if (values.isEmpty()) {
			return;
		}
		int next = index + delta;
		if (next < 0) {
			next = values.size() - 1;
		} else if (next >= values.size()) {
			next = 0;
		}
		if (next != index) {
			index = next;
			updateMessage();
			if (onChange != null) {
				onChange.accept(index);
			}
		}
	}

	@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		int fill = isHoveredOrFocused() ? UiKit.COLOR_CARD_HOVER : UiKit.COLOR_CARD;
		int border = isHoveredOrFocused() ? UiKit.COLOR_BORDER : UiKit.COLOR_BORDER_MUTED;
		UiKit.box(graphics, getX(), getY(), getWidth(), getHeight(), fill, border);
		var font = Minecraft.getInstance().font;
		if (!values.isEmpty()) {
			graphics.drawString(font, "<", getX() + 4, getY() + 5, UiKit.COLOR_ACCENT, false);
			graphics.drawString(font, ">", getRight() - 9, getY() + 5, UiKit.COLOR_ACCENT, false);
		}
		String text = UiKit.fit(font, getMessage(), Math.max(0, getWidth() - 22));
		graphics.drawString(font, text, getX() + 12, getY() + 5, values.isEmpty() ? UiKit.COLOR_MUTED
				: UiKit.COLOR_TEXT, false);
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (!active || values.isEmpty()) {
			return;
		}
		playDownSound(Minecraft.getInstance().getSoundManager());
		if (event.x() < getX() + getWidth() / 2) {
			cycle(-1);
		} else {
			cycle(1);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!active || values.isEmpty()) {
			return false;
		}
		if (event.isLeft()) {
			cycle(-1);
			return true;
		}
		if (event.isRight()) {
			cycle(1);
			return true;
		}
		if (event.isConfirmation()) {
			cycle(1);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}

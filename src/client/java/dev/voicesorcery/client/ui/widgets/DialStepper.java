package dev.voicesorcery.client.ui.widgets;

import java.util.function.IntConsumer;

import dev.voicesorcery.word.FormWord;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Discrete [-]/[+] dial stepper; disabled dials explicitly read "disabled". */
public final class DialStepper extends AbstractWidget {
	private final Component label;
	private final IntConsumer onChange;
	private int value;
	private int min;
	private int max;
	private boolean dialEnabled;

	public DialStepper(int x, int y, int width, int height, Component label, int min, int max,
			int initial, boolean dialEnabled, IntConsumer onChange) {
		super(x, y, width, height, label);
		this.label = label;
		this.min = min;
		this.max = max;
		this.value = Math.max(min, Math.min(max, initial));
		this.dialEnabled = dialEnabled;
		this.onChange = onChange;
		this.active = dialEnabled;
		updateMessage();
	}

	public int value() {
		return value;
	}

	public boolean dialEnabled() {
		return dialEnabled;
	}

	public void configure(int min, int max, boolean dialEnabled) {
		this.min = min;
		this.max = max;
		this.dialEnabled = dialEnabled;
		this.active = dialEnabled;
		if (!dialEnabled) {
			value = min;
		} else {
			value = Math.max(min, Math.min(max, value));
		}
		updateMessage();
	}

	public void setDialValue(int value) {
		int clamped = Math.max(min, Math.min(max, value));
		if (clamped != this.value) {
			this.value = clamped;
			updateMessage();
		}
	}

	private void updateMessage() {
		if (!dialEnabled) {
			setMessage(Component.translatable("voicesorcery.table.forge.dial_disabled", label));
		} else {
			setMessage(Component.translatable("voicesorcery.table.forge.dial_value", label, value));
		}
	}

	@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		boolean activeVisual = dialEnabled;
		int fill = activeVisual ? UiKit.COLOR_CARD : 0x66141220;
		int border = activeVisual && isHoveredOrFocused() ? UiKit.COLOR_BORDER : UiKit.COLOR_BORDER_MUTED;
		UiKit.box(graphics, getX(), getY(), getWidth(), getHeight(), fill, border);
		var font = Minecraft.getInstance().font;
		int color = activeVisual ? UiKit.COLOR_TEXT : UiKit.COLOR_MUTED;
		if (dialEnabled) {
			graphics.drawString(font, "-", getX() + 5, getY() + 6, value > min ? UiKit.COLOR_ACCENT : UiKit.COLOR_MUTED, false);
			graphics.drawString(font, "+", getRight() - 10, getY() + 6,
					value < max ? UiKit.COLOR_ACCENT : UiKit.COLOR_MUTED, false);
		}
		String text = UiKit.fit(font, getMessage(), getWidth() - 26);
		graphics.drawString(font, text, getX() + 13, getY() + 6, color, false);
	}

	private void nudge(int delta) {
		if (!dialEnabled) {
			return;
		}
		int next = Math.max(min, Math.min(max, value + delta));
		if (next != value) {
			value = next;
			updateMessage();
			onChange.accept(value);
		}
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (!dialEnabled) {
			return;
		}
		playDownSound(Minecraft.getInstance().getSoundManager());
		if (event.x() < getX() + 12) {
			nudge(-1);
		} else {
			nudge(1);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!dialEnabled) {
			return false;
		}
		if (event.isLeft()) {
			nudge(-1);
			return true;
		}
		if (event.isRight()) {
			nudge(1);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}

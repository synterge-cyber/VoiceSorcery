package dev.voicesorcery.client.ui.widgets;

import java.util.Locale;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Bounded typed NUMBER/INTEGER parameter stepper for Advanced Forge node cards. */
public final class ParamStepperWidget extends AbstractWidget {
	private final Component title;
	private final boolean integer;
	private final double min;
	private final double max;
	private final double step;
	private final @org.jetbrains.annotations.Nullable Component unit;
	private final Consumer<Double> onChange;
	private double value;

	public ParamStepperWidget(int x, int y, int width, int height, Component title,
			boolean integer, double min, double max, double initial, Consumer<Double> onChange) {
		this(x, y, width, height, title, integer, min, max, initial,
				integer ? 1.0 : defaultStep(min, max), null, onChange);
	}

	/** Guided recipe stepper with explicit step and optional localized unit suffix. */
	public ParamStepperWidget(int x, int y, int width, int height, Component title,
			boolean integer, double min, double max, double initial, double requestedStep,
			@org.jetbrains.annotations.Nullable Component unit, Consumer<Double> onChange) {
		super(x, y, width, height, title);
		this.title = title == null ? Component.empty() : title;
		this.integer = integer;
		this.min = min;
		this.max = max;
		this.onChange = onChange;
		double safeStep = requestedStep > 0.0 && Double.isFinite(requestedStep)
				? requestedStep : (integer ? 1.0 : defaultStep(min, max));
		this.step = integer ? Math.max(1.0, Math.rint(safeStep)) : safeStep;
		this.unit = unit;
		this.value = clamp(initial);
		updateMessage();
	}

	private static double defaultStep(double min, double max) {
		double span = Math.abs(max - min);
		if (span <= 1.0) {
			return 0.05;
		}
		if (span <= 5.0) {
			return 0.1;
		}
		if (span <= 20.0) {
			return 0.5;
		}
		return 1.0;
	}

	public double value() {
		return value;
	}

	private double clamp(double raw) {
		double clamped = Math.max(min, Math.min(max, raw));
		if (integer) {
			clamped = Math.rint(clamped);
			clamped = Math.max(Math.ceil(min), Math.min(Math.floor(max), clamped));
		}
		return clamped;
	}

	private void updateMessage() {
		String formatted = integer ? String.valueOf((int) Math.rint(value))
				: String.format(Locale.ROOT, "%.2f", value);
		String suffix = unit == null || unit.getString().isBlank() ? "" : " " + unit.getString();
		setMessage(Component.literal(title.getString() + ": " + formatted + suffix));
	}

	private void nudge(int direction) {
		double next = clamp(value + direction * step);
		if (Math.abs(next - value) > 1.0E-9) {
			value = next;
			updateMessage();
			if (onChange != null) {
				onChange.accept(value);
			}
		}
	}

	@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		int fill = isHoveredOrFocused() ? UiKit.COLOR_CARD_HOVER : UiKit.COLOR_CARD;
		int border = isHoveredOrFocused() ? UiKit.COLOR_BORDER : UiKit.COLOR_BORDER_MUTED;
		UiKit.box(graphics, getX(), getY(), getWidth(), getHeight(), fill, border);
		var font = Minecraft.getInstance().font;
		graphics.drawString(font, "-", getX() + 5, getY() + 5,
				value > min ? UiKit.COLOR_ACCENT : UiKit.COLOR_MUTED, false);
		graphics.drawString(font, "+", getRight() - 10, getY() + 5,
				value < max ? UiKit.COLOR_ACCENT : UiKit.COLOR_MUTED, false);
		String text = UiKit.fit(font, getMessage(), Math.max(0, getWidth() - 24));
		graphics.drawString(font, text, getX() + 13, getY() + 5, UiKit.COLOR_TEXT, false);
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		if (!active) {
			return;
		}
		playDownSound(Minecraft.getInstance().getSoundManager());
		if (event.x() < getX() + getWidth() / 2) {
			nudge(-1);
		} else {
			nudge(1);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (!active) {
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

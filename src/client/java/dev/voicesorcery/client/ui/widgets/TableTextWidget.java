package dev.voicesorcery.client.ui.widgets;

import dev.voicesorcery.client.ui.layout.TableStyle;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Non-interactive measured text widget used for card labels, hints and footer summaries. */
public final class TableTextWidget extends AbstractWidget {
	private Component text;
	private int color;
	private final boolean wrap;

	private TableTextWidget(int x, int y, int width, int height, Component text, int color, boolean wrap) {
		super(x, y, width, height, text == null ? Component.empty() : text);
		this.text = text == null ? Component.empty() : text;
		this.color = color;
		this.wrap = wrap;
	}

	public static TableTextWidget singleLine(Font font, Component text, int width, int color) {
		int safeWidth = Math.max(0, width);
		return new TableTextWidget(0, 0, safeWidth, TableStyle.LINE_HEIGHT, text, color, false);
	}

	public static TableTextWidget wrapped(Font font, Component text, int width, int color, int maxLines) {
		int safeWidth = Math.max(0, width);
		int height = UiKit.wrappedHeight(font, text, safeWidth, Math.max(1, maxLines));
		if (height <= 0) {
			height = TableStyle.LINE_HEIGHT;
		}
		return new TableTextWidget(0, 0, safeWidth, height, text, color, true);
	}

	public void setText(Component text) {
		this.text = text == null ? Component.empty() : text;
		this.setMessage(this.text);
	}

	public void setColor(int color) {
		this.color = color;
	}

	public Component text() {
		return text;
	}

	@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		Font font = Minecraft.getInstance().font;
		if (wrap) {
			UiKit.drawWrappedBounded(graphics, font, text, getX(), getY(), getWidth(), getHeight(), color);
		} else {
			int textY = getY() + Math.max(0, (getHeight() - TableStyle.LINE_HEIGHT) / 2);
			graphics.drawString(font, UiKit.fit(font, text, getWidth()), getX(), textY, color, false);
		}
	}

	@Override
	public boolean isMouseOver(double mouseX, double mouseY) {
		return false;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return false;
	}

	@Override
	public @Nullable ComponentPath nextFocusPath(FocusNavigationEvent event) {
		return null;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}

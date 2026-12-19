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

/**
 * Bounded card background with padded, scissor-clipped content renderer.
 * Non-interactive by design so it never steals mouse/focus events from
 * buttons or chips layered above it.
 */
public class TableCardWidget extends AbstractWidget {
	@FunctionalInterface
	public interface Renderer {
		void render(GuiGraphics graphics, Font font, int x, int y, int width, int height);
	}

	private static final Renderer EMPTY = (graphics, font, x, y, width, height) -> {
	};

	private Renderer renderer;
	private int fill = UiKit.COLOR_CARD;
	private int border = UiKit.COLOR_BORDER_MUTED;

	public TableCardWidget(int x, int y, int width, int height, Component narration, Renderer renderer) {
		super(x, y, width, height, narration == null ? Component.empty() : narration);
		this.renderer = renderer == null ? EMPTY : renderer;
	}

	public TableCardWidget setColors(int fill, int border) {
		this.fill = fill;
		this.border = border;
		return this;
	}

	public void setRenderer(Renderer renderer) {
		this.renderer = renderer == null ? EMPTY : renderer;
	}

	@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		UiKit.box(graphics, getX(), getY(), getWidth(), getHeight(), fill, border);
		int contentWidth = getWidth() - 2 * TableStyle.CARD_PAD;
		int contentHeight = getHeight() - 2 * TableStyle.CARD_PAD;
		if (contentWidth <= 0 || contentHeight <= 0) {
			return;
		}
		graphics.enableScissor(getX() + 1, getY() + 1, getRight() - 1, getBottom() - 1);
		try {
			renderer.render(graphics, Minecraft.getInstance().font, getX() + TableStyle.CARD_PAD,
					getY() + TableStyle.CARD_PAD, contentWidth, contentHeight);
		} finally {
			graphics.disableScissor();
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

package dev.voicesorcery.client.ui.widgets;

import java.util.function.Consumer;

import dev.voicesorcery.client.ui.layout.TableLayout;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractContainerWidget;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.layouts.Layout;

/**
 * Small wrapper around vanilla {@link ScrollableLayout}. The vanilla container
 * owns scissoring, wheel input, focus scrolling, and scrollbar rendering; this
 * helper only configures viewport bounds and exposes the container for screen
 * or TabManager registration.
 */
public final class TableScrollArea {
	private final ScrollableLayout scrollLayout;
	private final AbstractContainerWidget container;
	private int viewportWidth;
	private int viewportHeight;

	public TableScrollArea(Minecraft minecraft, Layout content, int viewportWidth, int viewportHeight) {
		this.viewportWidth = Math.max(0, viewportWidth);
		this.viewportHeight = Math.max(0, viewportHeight);
		this.scrollLayout = new ScrollableLayout(minecraft, content, this.viewportHeight);
		this.scrollLayout.setMinWidth(this.viewportWidth);
		this.scrollLayout.setMaxHeight(this.viewportHeight);
		AbstractContainerWidget[] found = new AbstractContainerWidget[1];
		this.scrollLayout.visitChildren(element -> {
			if (element instanceof AbstractContainerWidget widget) {
				found[0] = widget;
			}
		});
		if (found[0] == null) {
			throw new IllegalStateException("ScrollableLayout did not expose a container widget");
		}
		this.container = found[0];
	}

	public AbstractContainerWidget container() {
		return container;
	}

	/** Gives the single top-level widget that must be registered with the screen or TabManager. */
	public void visitWidgets(Consumer<AbstractWidget> consumer) {
		consumer.accept(container);
	}

	public void setBounds(TableLayout.Rect bounds) {
		setBounds(bounds.x(), bounds.y(), bounds.width(), bounds.height());
	}

	public void setBounds(int x, int y, int width, int height) {
		this.viewportWidth = Math.max(0, width);
		this.viewportHeight = Math.max(0, height);
		scrollLayout.setMinWidth(viewportWidth);
		scrollLayout.setMaxHeight(viewportHeight);
		scrollLayout.setX(x);
		scrollLayout.setY(y);
		scrollLayout.arrangeElements();
	}

	public void scrollToTop() {
		container.setScrollAmount(0.0);
	}

	public void setScrollAmount(double amount) {
		container.setScrollAmount(amount);
	}

	public double scrollAmount() {
		return container.scrollAmount();
	}

	public int viewportWidth() {
		return viewportWidth;
	}

	public int viewportHeight() {
		return viewportHeight;
	}

	public ScrollableLayout scrollLayout() {
		return scrollLayout;
	}
}

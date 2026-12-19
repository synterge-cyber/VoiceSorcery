package dev.voicesorcery.client.ui.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import dev.voicesorcery.client.ui.layout.TableStyle;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.network.chat.Component;

/**
 * Reusable card row: a measured card body on the left with a trailing vertical
 * action column on the right. Implements {@link Layout} so rows can be stacked
 * directly inside a {@code LinearLayout} consumed by a {@code TableScrollArea}.
 */
public final class TableCardRow implements Layout {
	private final TableCardWidget card;
	private final List<AbstractWidget> widgets;
	private final List<AbstractWidget> actions;
	private final int width;
	private final int height;
	private final int actionWidth;
	private int x;
	private int y;

	private TableCardRow(TableCardWidget card, List<AbstractWidget> widgets, List<AbstractWidget> actions,
			int width, int height, int actionWidth, int x, int y) {
		this.card = card;
		this.widgets = List.copyOf(widgets);
		this.actions = List.copyOf(actions);
		this.width = Math.max(0, width);
		this.height = Math.max(0, height);
		this.actionWidth = Math.max(0, actionWidth);
		// Keep negative positions intact: ScrollableLayout translates scrolled rows through negative Y.
		this.x = x;
		this.y = y;
		placeChildren();
	}

	/** Body width available to card text once padding and the action column are removed. */
	public static int bodyWidth(int rowWidth, int actionWidth, boolean hasActions) {
		int safeWidth = Math.max(0, rowWidth);
		int safeAction = hasActions ? Math.max(0, actionWidth) : 0;
		int gap = hasActions ? TableStyle.GAP : 0;
		return Math.max(0, safeWidth - 2 * TableStyle.CARD_PAD - safeAction - gap);
	}

	/** Height a vertical action column needs for the supplied widgets and spacing. */
	public static int actionColumnHeight(List<? extends AbstractWidget> actionWidgets) {
		if (actionWidgets == null || actionWidgets.isEmpty()) {
			return 0;
		}
		int total = 0;
		int count = 0;
		for (AbstractWidget action : actionWidgets) {
			if (action == null) {
				continue;
			}
			total += Math.max(0, action.getHeight());
			count++;
		}
		return total + Math.max(0, count - 1) * TableStyle.GAP;
	}

	public static TableCardRow create(int x, int y, int width, int height, int actionWidth,
			Component narration, TableCardWidget.Renderer body, List<AbstractWidget> actionWidgets) {
		int safeWidth = Math.max(0, width);
		int safeHeight = Math.max(0, height);
		List<AbstractWidget> actions = actionWidgets == null ? List.of()
				: actionWidgets.stream().filter(java.util.Objects::nonNull).toList();
		int columnWidth = actions.isEmpty() ? 0
				: Math.min(Math.max(0, actionWidth), Math.max(0, safeWidth - 2 * TableStyle.CARD_PAD));
		int bodyWidth = bodyWidth(safeWidth, columnWidth, !actions.isEmpty());
		TableCardWidget.Renderer clippedBody = body == null
				? (graphics, font, cx, cy, cw, ch) -> {
				}
				: (graphics, font, cx, cy, cw, ch) -> body.render(graphics, font, cx, cy,
						Math.min(cw, bodyWidth), ch);
		TableCardWidget card = new TableCardWidget(x, y, safeWidth, safeHeight, narration, clippedBody);
		List<AbstractWidget> all = new ArrayList<>();
		all.add(card);
		if (!actions.isEmpty()) {
			for (AbstractWidget action : actions) {
				if (action.getWidth() != columnWidth) {
					action.setWidth(columnWidth);
				}
			}
			all.addAll(actions);
		}
		return new TableCardRow(card, all, actions, safeWidth, safeHeight, columnWidth, x, y);
	}

	private void placeChildren() {
		card.setPosition(x, y);
		if (actions.isEmpty()) {
			return;
		}
		int actionX = x + width - TableStyle.CARD_PAD - actionWidth;
		int actionY = y + TableStyle.CARD_PAD;
		for (AbstractWidget action : actions) {
			action.setPosition(actionX, actionY);
			actionY += Math.max(0, action.getHeight()) + TableStyle.GAP;
		}
	}

	public TableCardWidget card() {
		return card;
	}

	/** Top-level widgets in render order: card background first, then action controls. */
	public List<AbstractWidget> widgets() {
		return widgets;
	}

	@Override
	public void setX(int x) {
		this.x = x;
		placeChildren();
	}

	@Override
	public void setY(int y) {
		this.y = y;
		placeChildren();
	}

	@Override
	public int getX() {
		return x;
	}

	@Override
	public int getY() {
		return y;
	}

	@Override
	public int getWidth() {
		return width;
	}

	@Override
	public int getHeight() {
		return height;
	}

	@Override
	public void arrangeElements() {
		placeChildren();
	}

	@Override
	public void visitChildren(Consumer<LayoutElement> consumer) {
		for (AbstractWidget widget : widgets) {
			consumer.accept(widget);
		}
	}
}

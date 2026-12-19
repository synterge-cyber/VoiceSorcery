package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure geometry for the radial page selector. The center hub stays centered
 * while page cards are placed in two columns on either side of it, sized to
 * the window so cards never overlap the hub or one another.
 */
public final class RadialMenuLayout {
	public static final int CARD_HEIGHT = 48;
	public static final int HUB_HEIGHT = 52;
	public static final int PREFERRED_CARD_WIDTH = 128;
	public static final int PREFERRED_HUB_WIDTH = 220;
	public static final int MIN_HUB_WIDTH = 96;
	public static final int EDGE_MARGIN = 8;
	public static final int HUB_GAP = 10;
	public static final int CARD_GAP = 8;
	public static final int TOP_RESERVE = 42;
	public static final int BOTTOM_RESERVE = 28;

	private RadialMenuLayout() {
	}

	public record Rect(int x, int y, int width, int height) {
		public Rect {
			width = Math.max(0, width);
			height = Math.max(0, height);
		}

		public int right() {
			return x + width;
		}

		public int bottom() {
			return y + height;
		}

		public int centerX() {
			return x + width / 2;
		}

		public int centerY() {
			return y + height / 2;
		}

		public boolean contains(int px, int py) {
			return px >= x && px < right() && py >= y && py < bottom();
		}

		public boolean intersects(Rect other) {
			return other != null
					&& width > 0 && height > 0 && other.width > 0 && other.height > 0
					&& x < other.right() && other.x < right()
					&& y < other.bottom() && other.y < bottom();
		}
	}

	public record Layout(Rect hub, List<Rect> cards) {
		public Layout {
			hub = hub == null ? new Rect(0, 0, 0, 0) : hub;
			cards = cards == null ? List.of() : List.copyOf(cards);
		}

		/** Returns the card index under the point, or -1 when the point is not over a card. */
		public int cardAt(int mouseX, int mouseY) {
			for (int i = 0; i < cards.size(); i++) {
				if (cards.get(i).contains(mouseX, mouseY)) {
					return i;
				}
			}
			return -1;
		}

		/** Nearest card center, used when the pointer is outside every card and the hub. */
		public int nearestCard(int mouseX, int mouseY) {
			int bestIndex = -1;
			long bestDistance = Long.MAX_VALUE;
			for (int i = 0; i < cards.size(); i++) {
				Rect card = cards.get(i);
				long dx = mouseX - card.centerX();
				long dy = mouseY - card.centerY();
				long distance = dx * dx + dy * dy;
				if (distance < bestDistance) {
					bestDistance = distance;
					bestIndex = i;
				}
			}
			return bestIndex;
		}
	}

	/** Computes non-overlapping hub and card rectangles for the current screen size. */
	public static Layout compute(int width, int height, int count) {
		int safeWidth = Math.max(0, width);
		int safeHeight = Math.max(0, height);
		int cardCount = Math.max(0, count);
		int cardHeight = Math.min(CARD_HEIGHT, safeHeight);
		int hubHeight = Math.min(HUB_HEIGHT, safeHeight);

		int availableForHub = safeWidth - 2 * EDGE_MARGIN - 2 * HUB_GAP - 2 * PREFERRED_CARD_WIDTH;
		int hubWidth = Math.max(
				Math.min(MIN_HUB_WIDTH, safeWidth),
				Math.min(PREFERRED_HUB_WIDTH, availableForHub));
		hubWidth = Math.max(0, Math.min(hubWidth, safeWidth));
		int cardWidth = Math.max(0, (safeWidth - 2 * EDGE_MARGIN - 2 * HUB_GAP - hubWidth) / 2);

		int hubX = Math.max(0, Math.min(Math.max(0, safeWidth - hubWidth),
				(safeWidth - hubWidth) / 2));
		int hubY = Math.max(0, Math.min(Math.max(0, safeHeight - hubHeight),
				(safeHeight - hubHeight) / 2));
		Rect hub = new Rect(hubX, hubY, hubWidth, hubHeight);

		int leftX = Math.max(0, hubX - HUB_GAP - cardWidth);
		int rightX = Math.min(Math.max(0, safeWidth - cardWidth), hubX + hubWidth + HUB_GAP);
		int contentTop = Math.min(TOP_RESERVE, safeHeight);
		int contentBottom = Math.max(contentTop, safeHeight - Math.min(BOTTOM_RESERVE, safeHeight));
		int availableHeight = contentBottom - contentTop;

		int leftCount = (cardCount + 1) / 2;
		int rightCount = cardCount - leftCount;
		List<Rect> cards = new ArrayList<>(cardCount);
		addColumn(cards, leftX, cardWidth, cardHeight, leftCount, contentTop, availableHeight);
		addColumn(cards, rightX, cardWidth, cardHeight, rightCount, contentTop, availableHeight);
		return new Layout(hub, cards);
	}

	private static void addColumn(
			List<Rect> cards,
			int x,
			int cardWidth,
			int cardHeight,
			int rows,
			int contentTop,
			int availableHeight
	) {
		if (rows <= 0) {
			return;
		}
		int gap = CARD_GAP;
		if (rows > 1) {
			int needed = rows * cardHeight + (rows - 1) * gap;
			if (needed > availableHeight) {
				gap = Math.max(0, (availableHeight - rows * cardHeight) / (rows - 1));
			}
		}
		int totalHeight = rows * cardHeight + Math.max(0, rows - 1) * gap;
		int startY = contentTop + Math.max(0, (availableHeight - totalHeight) / 2);
		for (int row = 0; row < rows; row++) {
			cards.add(new Rect(x, startY + row * (cardHeight + gap), cardWidth, cardHeight));
		}
	}
}

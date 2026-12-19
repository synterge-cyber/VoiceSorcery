package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RadialMenuLayoutTest {
	private static final int[][] SIZES = {
			{320, 240},
			{427, 240},
			{640, 360},
			{854, 480},
			{1280, 720},
			{1920, 1080}
	};

	@Test
	void cardsStayInsideWindowWithoutOverlappingEachOtherOrHub() {
		for (int[] size : SIZES) {
			for (int count = 1; count <= 5; count++) {
				RadialMenuLayout.Layout layout = RadialMenuLayout.compute(size[0], size[1], count);
				assertEquals(count, layout.cards().size(), "card count at " + size[0] + "x" + size[1]);
				RadialMenuLayout.Rect hub = layout.hub();
				assertTrue(hub.x() >= 0 && hub.y() >= 0, "hub origin at " + size[0] + "x" + size[1]);
				assertTrue(hub.right() <= size[0], "hub right overflow at " + size[0] + "x" + size[1]);
				assertTrue(hub.bottom() <= size[1], "hub bottom overflow at " + size[0] + "x" + size[1]);
				for (int i = 0; i < layout.cards().size(); i++) {
					RadialMenuLayout.Rect card = layout.cards().get(i);
					String label = "card " + i + "/" + count + " at " + size[0] + "x" + size[1];
					assertTrue(card.width() > 0 && card.height() > 0, label + " should be visible");
					assertTrue(card.x() >= 0 && card.y() >= 0, label + " origin");
					assertTrue(card.right() <= size[0], label + " right overflow");
					assertTrue(card.bottom() <= size[1], label + " bottom overflow");
					assertTrue(card.y() >= RadialMenuLayout.TOP_RESERVE, label + " overlaps title area");
					assertTrue(card.bottom() <= size[1] - RadialMenuLayout.BOTTOM_RESERVE,
							label + " overlaps footer area");
					assertFalse(card.intersects(hub), label + " overlaps center hub");
					assertEquals(i, layout.cardAt(card.centerX(), card.centerY()), label + " hit test");
					for (int j = i + 1; j < layout.cards().size(); j++) {
						assertFalse(card.intersects(layout.cards().get(j)),
								label + " overlaps card " + j);
					}
				}
			}
		}
	}

	@Test
	void pointingSelectsCardUnderCursorOrNearestCardOutsideHub() {
		RadialMenuLayout.Layout layout = RadialMenuLayout.compute(640, 360, 5);
		RadialMenuLayout.Rect first = layout.cards().get(0);
		assertEquals(0, layout.cardAt(first.centerX(), first.centerY()));
		assertEquals(-1, layout.cardAt(layout.hub().centerX(), layout.hub().centerY()));
		assertTrue(layout.nearestCard(first.centerX() + 2, first.centerY() - 2) >= 0);
	}

	@Test
	void emptyLayoutHasNoCardsAndTinyWindowsStaySafe() {
		assertTrue(RadialMenuLayout.compute(640, 360, 0).cards().isEmpty());
		RadialMenuLayout.Layout tiny = RadialMenuLayout.compute(0, 0, 5);
		assertEquals(5, tiny.cards().size());
		for (RadialMenuLayout.Rect card : tiny.cards()) {
			assertTrue(card.width() >= 0 && card.height() >= 0 && card.x() >= 0 && card.y() >= 0);
		}
		assertTrue(tiny.hub().width() >= 0 && tiny.hub().height() >= 0);
	}
}

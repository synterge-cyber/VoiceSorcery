package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.word.WordCategory;

import org.junit.jupiter.api.Test;

class TableLayoutTest {
	private static final int[][] SIZES = {
			{320, 240},
			{427, 240},
			{640, 360},
			{854, 480},
			{1280, 720},
			{1920, 1080}
	};

	@Test
	void shellBoundsStayInsideEveryTargetWindow() {
		for (int[] size : SIZES) {
			for (boolean notice : new boolean[]{false, true}) {
				TableLayout.Shell shell = TableLayout.shell(size[0], size[1], notice, false);
				for (TableLayout.Rect rect : List.of(shell.tabBar(), shell.header(), shell.notice(),
						shell.content(), shell.footer())) {
					assertTrue(rect.x() >= 0, "x negative at " + size[0] + "x" + size[1]);
					assertTrue(rect.y() >= 0, "y negative at " + size[0] + "x" + size[1]);
					assertTrue(rect.width() >= 0, "width negative at " + size[0] + "x" + size[1]);
					assertTrue(rect.height() >= 0, "height negative at " + size[0] + "x" + size[1]);
					assertTrue(rect.right() <= size[0], "right overflow at " + size[0] + "x" + size[1]);
					assertTrue(rect.bottom() <= size[1], "bottom overflow at " + size[0] + "x" + size[1]);
				}
				assertFalse(shell.tabBar().intersects(shell.header()));
				assertFalse(shell.header().intersects(shell.notice()));
				assertFalse(shell.notice().intersects(shell.content()));
				assertFalse(shell.header().intersects(shell.content()));
				assertFalse(shell.content().intersects(shell.footer()));
				assertFalse(shell.tabBar().intersects(shell.content()));
				assertTrue(shell.content().width() <= TableStyle.MAX_CONTENT_WIDTH);
				if (!notice) {
					assertEquals(0, shell.notice().height());
				}
			}
		}
	}

	@Test
	void tinyWindowsClampToNonNegativeRectangles() {
		for (int[] size : new int[][]{{0, 0}, {20, 20}, {100, 80}, {319, 200}}) {
			TableLayout.Shell shell = TableLayout.shell(size[0], size[1], true, false);
			for (TableLayout.Rect rect : List.of(shell.tabBar(), shell.header(), shell.notice(),
					shell.content(), shell.footer())) {
				assertTrue(rect.x() >= 0 && rect.y() >= 0 && rect.width() >= 0 && rect.height() >= 0);
			}
			assertFalse(shell.header().intersects(shell.content()));
			assertFalse(shell.content().intersects(shell.footer()));
		}
		TableLayout.Rect content = TableLayout.centeredContent(320, 240, 120, 22);
		assertTrue(content.x() >= 0 && content.y() >= 0 && content.width() >= 0 && content.height() >= 0);
		assertTrue(content.inside(new TableLayout.Rect(0, 0, 320, 240)));
	}

	@Test
	void forgeSwitchesAtBreakpointAndStaysBounded() {
		TableLayout.ForgeRegions below = TableLayout.forge(559, 300, false);
		assertTrue(below.stacked());
		assertEquals(new TableLayout.Rect(0, 0, 559, 300), below.left());

		TableLayout.ForgeRegions at = TableLayout.forge(560, 300, false);
		assertFalse(at.stacked());
		TableLayout.Rect content = new TableLayout.Rect(0, 0, 560, 300);
		for (TableLayout.Rect rect : List.of(at.left(), at.right(), at.nameField(),
				at.previewViewport(), at.previewCard())) {
			assertTrue(rect.inside(content), "region outside content: " + rect);
		}
		assertFalse(at.left().intersects(at.right()));
		assertFalse(at.nameField().intersects(at.previewViewport()));
		assertTrue(at.previewViewport().height() >= TableStyle.PREVIEW_MIN_HEIGHT);

		TableLayout.ForgeRegions narrow = TableLayout.forge(304, 132, false);
		assertTrue(narrow.stacked());
		for (TableLayout.Rect rect : List.of(narrow.left(), narrow.right(), narrow.nameField(),
				narrow.previewViewport(), narrow.previewCard())) {
			assertTrue(rect.inside(new TableLayout.Rect(0, 0, 304, 132)), "stacked region outside content: " + rect);
		}
	}

	@Test
	void forgeRegionsStayInsideContentAcrossMatrix() {
		for (int[] size : SIZES) {
			for (boolean notice : new boolean[]{false, true}) {
				TableLayout.Shell shell = TableLayout.shell(size[0], size[1], notice, false);
				TableLayout.Rect content = shell.content();
				TableLayout.Rect localContent = new TableLayout.Rect(0, 0, content.width(), content.height());
				TableLayout.ForgeRegions regions = TableLayout.forge(content.width(), content.height(), notice);
				for (TableLayout.Rect rect : List.of(regions.left(), regions.right(), regions.nameField(),
						regions.previewViewport(), regions.previewCard())) {
					assertTrue(rect.x() >= 0 && rect.y() >= 0 && rect.width() >= 0 && rect.height() >= 0);
					assertTrue(rect.inside(localContent), "forge region " + rect + " outside " + localContent
							+ " at " + size[0] + "x" + size[1] + " notice=" + notice);
				}
				if (!regions.stacked()) {
					assertFalse(regions.left().intersects(regions.right()));
					assertFalse(regions.nameField().intersects(regions.previewViewport()));
				}
			}
		}
	}

	@Test
	void gridWrapsExpectedCounts() {
		int width = 300;
		int minCell = 96;
		int gap = 4;
		int[] counts = {1, 3, 5, 9, 12};
		int[] expectedColumns = {1, 3, 3, 3, 3};
		int[] expectedRows = {1, 1, 2, 3, 4};
		int[] expectedCellWidths = {300, 97, 97, 97, 97};
		for (int i = 0; i < counts.length; i++) {
			TableLayout.GridPlan plan = TableLayout.grid(width, minCell, counts[i], gap);
			assertEquals(expectedColumns[i], plan.columns(), "columns for " + counts[i]);
			assertEquals(expectedRows[i], plan.rows(), "rows for " + counts[i]);
			assertEquals(expectedCellWidths[i], plan.cellWidth(), "cell width for " + counts[i]);
			int expectedHeight = expectedRows[i] * TableStyle.CHIP_HEIGHT
					+ (expectedRows[i] - 1) * gap;
			assertEquals(expectedHeight, plan.totalHeight(), "height for " + counts[i]);
		}
		TableLayout.GridPlan tight = TableLayout.grid(120, minCell, 5, gap);
		assertEquals(1, tight.columns());
		assertEquals(5, tight.rows());
		assertEquals(120, tight.cellWidth());
		assertEquals(5 * TableStyle.CHIP_HEIGHT + 4 * gap, tight.totalHeight());
		TableLayout.GridPlan empty = TableLayout.grid(width, minCell, 0, gap);
		assertEquals(0, empty.columns());
		assertEquals(0, empty.rows());
		assertEquals(0, empty.totalHeight());
	}

	@Test
	void scrollContentWidthReservesScrollbarGutter() {
		assertEquals(300, TableLayout.scrollContentWidth(320));
		assertEquals(280, TableLayout.scrollContentWidth(300));
		assertEquals(0, TableLayout.scrollContentWidth(20));
		assertEquals(0, TableLayout.scrollContentWidth(10));
		assertEquals(0, TableLayout.scrollContentWidth(-5));
		assertTrue(TableLayout.scrollContentWidth(320) < 320);
	}

	@Test
	void v014CatalogueCountsAndSyntheticFixturesFitForgeGrids() {
		assertEquals(9, dev.voicesorcery.word.WordRegistry.forms().size());
		assertEquals(7, dev.voicesorcery.word.WordRegistry.effects().size());
		assertEquals(4, dev.voicesorcery.word.WordRegistry.modifiers().size());
		assertEquals(20, dev.voicesorcery.word.WordRegistry.all().size());
		for (int count : new int[]{ 4, 5, 6, 12, 15, 20 }) {
			TableLayout.GridPlan plan = TableLayout.grid(300, TableStyle.WORD_CELL_MIN_WIDTH, count,
					TableStyle.GAP);
			assertTrue(plan.columns() >= 1, "columns for " + count);
			assertTrue(plan.totalHeight() > 0, "height for " + count);
		}
		dev.voicesorcery.word.FormWord debugForm = (dev.voicesorcery.word.FormWord)
				TableDebugFixtures.syntheticWords(WordCategory.FORM).get(0);
		assertFalse(debugForm.isProjectileProducing());
		assertTrue(debugForm.compatibleModifiers().stream()
				.anyMatch(id -> id.getPath().contains("split")));
	}

	@Test
	void debugFixtureGateIsDevelopmentAndPropertyOnly() {
		assertTrue(TableDebugFixtures.isEnabled(true, true));
		assertFalse(TableDebugFixtures.isEnabled(true, false));
		assertFalse(TableDebugFixtures.isEnabled(false, true));
		assertFalse(TableDebugFixtures.isEnabled(false, false));
		assertTrue(TableDebugFixtures.syntheticWords(WordCategory.FORM).size() >= 12);
		assertTrue(TableDebugFixtures.syntheticWords(WordCategory.EFFECT).size() >= 12);
		assertTrue(TableDebugFixtures.syntheticWords(WordCategory.MODIFIER).size() >= 12);
	}

	@Test
	void sevenTabShellAndAdvancedForgeFitEveryLogicalSize() {
		assertEquals(7, TableLayout.TAB_COUNT);
		for (int[] size : SIZES) {
			for (boolean notice : new boolean[]{false, true}) {
				TableLayout.Shell shell = TableLayout.shell(size[0], size[1], notice, false);
				TableLayout.Rect content = shell.content();
				assertFalse(content.intersects(shell.footer()));
				assertFalse(content.intersects(shell.tabBar()));
				TableLayout.AdvancedPlan shortPlan = TableLayout.advanced(content.width(), content.height(),
						2, 1, 4, 0);
				assertEquals(TableLayout.scrollContentWidth(content.width()), shortPlan.card().width());
				assertEquals(0, shortPlan.viewport().x());
				assertEquals(0, shortPlan.viewport().y());
				assertEquals(content.width(), shortPlan.viewport().width());
				assertTrue(shortPlan.card().width() <= content.width());
				assertTrue(shortPlan.estimatedHeight() > 0);
				assertEquals(1, shortPlan.nodeRows());
				assertEquals(4, shortPlan.paramRows());
				assertEquals(0, shortPlan.errorRows());

				TableLayout.AdvancedPlan longPlan = TableLayout.advanced(content.width(), content.height(),
						11, 20, 12, 48);
				assertTrue(longPlan.templateRows() > 0);
				assertEquals(20, longPlan.nodeRows());
				assertEquals(240, longPlan.paramRows());
				assertEquals(32, longPlan.errorRows(), "error rows are bounded");
				assertTrue(longPlan.scrolls(), "long node/error lists scroll at " + size[0] + "x" + size[1]);
				assertEquals(TableLayout.scrollContentWidth(content.width()), longPlan.card().width());
				assertTrue(longPlan.estimatedHeight() > content.height() || content.height() >= 900);
			}
		}
	}
}

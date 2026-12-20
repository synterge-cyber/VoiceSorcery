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
				for (TableLayout.Rect rect : List.of(shell.tabBar(), shell.purpose(), shell.header(), shell.notice(),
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
			for (TableLayout.Rect rect : List.of(shell.tabBar(), shell.purpose(), shell.header(), shell.notice(),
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
	void filterToolbarPinsAboveViewportAtSupportedAndNarrowWidths() {
		for (int[] size : SIZES) {
			TableLayout.Shell shell = TableLayout.shell(size[0], size[1], false, false);
			TableLayout.Rect content = shell.content();
			TableLayout.Rect area = new TableLayout.Rect(0, 0, content.width(), content.height());
			TableLayout.FilterToolbarPlan plan = TableLayout.filterToolbar(0, 0, area.width(), 3);
			assertTrue(plan.toolbar().inside(area), "toolbar outside content at " + size[0] + "x" + size[1]);
			assertTrue(plan.searchField().inside(plan.toolbar()), "search field outside toolbar");
			assertTrue(plan.searchClear().inside(plan.toolbar()), "clear search outside toolbar");
			assertTrue(plan.filtersArea().inside(plan.toolbar()), "filters outside toolbar");
			assertTrue(plan.resultCount().inside(plan.toolbar()), "count outside toolbar");
			assertTrue(plan.clearFilters().inside(plan.toolbar()), "clear filters outside toolbar");
			for (int i = 0; i < 3; i++) {
				assertTrue(plan.filterCell(i).inside(plan.toolbar()), "filter cell outside toolbar");
				assertFalse(plan.filterCell(i).intersects(plan.searchField()), "filter overlaps search");
			}
			int viewportY = plan.toolbar().bottom();
			int viewportHeight = Math.max(0, area.height() - plan.toolbar().height());
			assertEquals(viewportY, plan.toolbar().height());
			assertTrue(viewportHeight >= 0);
			assertFalse(plan.toolbar().intersects(new TableLayout.Rect(0, viewportY,
					area.width(), viewportHeight)), "toolbar overlaps viewport");
			if (size[0] >= TableStyle.MIN_SCREEN_WIDTH) {
				assertEquals(3, plan.filters().columns(), "three filters fit at " + size[0] + "x" + size[1]);
				assertTrue(plan.toolbar().height() <= area.height(),
						"toolbar leaves viewport at " + size[0] + "x" + size[1]);
			}
		}
		TableLayout.FilterToolbarPlan narrow = TableLayout.filterToolbar(0, 0, 120, 3);
		assertEquals(1, narrow.filters().columns());
		assertEquals(3, narrow.filters().rows());
		assertTrue(narrow.toolbar().height() > TableLayout.filterToolbar(0, 0, 304, 3).toolbar().height());
		TableLayout.FilterToolbarPlan tiny = TableLayout.filterToolbar(0, 0, 0, 3);
		for (TableLayout.Rect rect : List.of(tiny.toolbar(), tiny.searchField(), tiny.searchClear(),
				tiny.filtersArea(), tiny.resultCount(), tiny.clearFilters())) {
			assertTrue(rect.x() >= 0 && rect.y() >= 0 && rect.width() >= 0 && rect.height() >= 0);
		}
	}

	@Test
	void collapsedFilterToolbarLeavesMoreViewportAndKeepsToggleReachable() {
		for (int[] size : SIZES) {
			TableLayout.Rect content = TableLayout.shell(size[0], size[1], false, false).content();
			int width = content.width();
			TableLayout.FilterToolbarPlan collapsed = TableLayout.filterToolbar(0, 0, width, 3, false);
			TableLayout.FilterToolbarPlan expanded = TableLayout.filterToolbar(0, 0, width, 3, true);
			assertTrue(collapsed.toolbar().height() < expanded.toolbar().height());
			assertTrue(collapsed.searchField().inside(collapsed.toolbar()));
			assertTrue(collapsed.searchClear().inside(collapsed.toolbar()));
			assertTrue(collapsed.filtersToggle().inside(collapsed.toolbar()));
			assertEquals(0, collapsed.filtersArea().height());
			assertEquals(TableStyle.CARD_PAD, collapsed.toolbar().height() - TableStyle.FIELD_HEIGHT);
			assertFalse(collapsed.searchField().intersects(collapsed.filtersToggle()));
			assertTrue(expanded.filtersToggle().inside(expanded.toolbar()));
			int collapsedViewport = Math.max(0, content.height() - collapsed.toolbar().height());
			int expandedViewport = Math.max(0, content.height() - expanded.toolbar().height());
			assertTrue(collapsedViewport > expandedViewport, "collapsed toolbar must save viewport height");
		}
		TableLayout.FilterToolbarPlan negative = TableLayout.filterToolbar(0, 0, 0, 3, false);
		for (TableLayout.Rect rect : List.of(negative.toolbar(), negative.searchField(), negative.searchClear(),
				negative.filtersToggle(), negative.filtersArea(), negative.resultCount(), negative.clearFilters())) {
			assertTrue(rect.x() >= 0 && rect.y() >= 0 && rect.width() >= 0 && rect.height() >= 0);
		}
	}

	@Test
	void removedHeaderChromeStartsContentRightBelowTabs() {
		for (int[] size : SIZES) {
			TableLayout.Shell shell = TableLayout.shell(size[0], size[1], false, false);
			assertEquals(0, shell.header().height());
			assertEquals(shell.purpose().bottom() + TableStyle.CONTENT_GAP, shell.content().y());
			TableLayout.Shell noticeShell = TableLayout.shell(size[0], size[1], true, false);
			assertEquals(0, noticeShell.header().height());
			assertEquals(noticeShell.notice().bottom() + TableStyle.CONTENT_GAP, noticeShell.content().y());
		}
	}

	@Test
	void cardRowHeightGrowsWithWrappedDescriptionAndKeepsBodyWidthAtMinimumSize() {
		int base = TableLayout.cardRowHeight(3 * TableStyle.LINE_HEIGHT, TableStyle.BUTTON_HEIGHT);
		int withDescription = TableLayout.cardRowHeight(5 * TableStyle.LINE_HEIGHT, TableStyle.BUTTON_HEIGHT);
		assertTrue(withDescription > base);
		for (int[] size : SIZES) {
			TableLayout.Rect content = TableLayout.shell(size[0], size[1], false, false).content();
			int innerWidth = TableLayout.scrollContentWidth(content.width());
			int actionWidth = Math.min(124, Math.max(0, innerWidth - 2 * TableStyle.CARD_PAD));
			int bodyWidth = Math.max(0, innerWidth - 2 * TableStyle.CARD_PAD - actionWidth - TableStyle.GAP);
			assertTrue(bodyWidth > 0, "research description width at " + size[0] + "x" + size[1]);
			assertTrue(TableLayout.cardRowHeight(withDescription, TableStyle.BUTTON_HEIGHT) <= 200);
		}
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

	@Test
	void guidedPlanMeasuresRecipeKnobsAndErrorsAcrossMinimumSizes() {
		for (int[] size : SIZES) {
			TableLayout.Shell shell = TableLayout.shell(size[0], size[1], false, false);
			TableLayout.Rect content = shell.content();
			TableLayout.Rect local = new TableLayout.Rect(0, 0, content.width(), content.height());
			TableLayout.GuidedPlan longPlan = TableLayout.guided(content.width(), content.height(),
					20, 14, 60);
			assertTrue(longPlan.viewport().inside(local), "guided viewport at " + size[0] + "x" + size[1]);
			assertEquals(TableLayout.scrollContentWidth(content.width()), longPlan.card().width());
			assertTrue(longPlan.card().width() <= content.width());
			assertTrue(longPlan.recipeRows() > 0);
			assertEquals(14, longPlan.knobRows());
			assertEquals(32, longPlan.errorRows(), "long Guided error lists remain bounded and scrollable");
			assertTrue(longPlan.estimatedHeight() > longPlan.viewport().height(),
					"long Guided content scrolls at " + size[0] + "x" + size[1]);
			assertTrue(longPlan.scrolls());
			assertTrue(longPlan.estimatedHeight() <= 4000, "Guided height stays bounded at " + size[0] + "x" + size[1]);

			TableLayout.GuidedPlan shortPlan = TableLayout.guided(content.width(), content.height(),
					2, 3, 0);
			assertTrue(shortPlan.card().width() > 0, "minimum Guided card width at " + size[0] + "x" + size[1]);
			assertTrue(shortPlan.estimatedHeight() < longPlan.estimatedHeight());
			assertTrue(shortPlan.viewport().inside(local));
		}
		TableLayout.GuidedPlan tiny = TableLayout.guided(0, 0, 20, 20, 100);
		assertEquals(0, tiny.viewport().width());
		assertEquals(0, tiny.card().width());
		assertTrue(tiny.estimatedHeight() > 0);
	}
}

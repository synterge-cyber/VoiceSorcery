package dev.voicesorcery.client.ui.layout;

/**
 * Pure layout math for the Arcane Table screen. This class intentionally has
 * no Minecraft imports so it can be unit tested without a client runtime.
 */
public final class TableLayout {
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

		public Rect inset(int horizontal, int vertical) {
			return new Rect(x + horizontal, y + vertical,
					Math.max(0, width - 2 * horizontal),
					Math.max(0, height - 2 * vertical));
		}

		public boolean contains(int px, int py) {
			return width > 0 && height > 0 && px >= x && px < right() && py >= y && py < bottom();
		}

		public boolean intersects(Rect other) {
			if (other == null || width <= 0 || height <= 0 || other.width <= 0 || other.height <= 0) {
				return false;
			}
			return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
		}

		public boolean inside(Rect bounds) {
			return x >= bounds.x && y >= bounds.y && right() <= bounds.right() && bottom() <= bounds.bottom();
		}
	}

	public record Shell(Rect tabBar, Rect purpose, Rect header, Rect notice, Rect content, Rect footer) {
	}

	public record ForgeRegions(
			boolean stacked,
			Rect left,
			Rect right,
			Rect nameField,
			Rect previewViewport,
			Rect previewCard
	) {
	}

	public record GridPlan(int columns, int rows, int cellWidth, int totalHeight) {
	}

	public record AdvancedPlan(
			Rect viewport,
			Rect card,
			int templateRows,
			int nodeRows,
			int paramRows,
			int errorRows,
			int estimatedHeight,
			boolean scrolls
	) {
	}

	public record GuidedPlan(
			Rect viewport,
			Rect card,
			int recipeRows,
			int knobRows,
			int errorRows,
			int estimatedHeight,
			boolean scrolls
	) {
	}

	public record FilterToolbarPlan(
			Rect toolbar,
			Rect searchField,
			Rect searchClear,
			Rect filtersToggle,
			Rect filtersArea,
			GridPlan filters,
			Rect resultCount,
			Rect clearFilters,
			boolean expanded
	) {
		public Rect filterCell(int index) {
			int columns = filters.columns();
			if (columns <= 0 || index < 0 || index >= columns * filters.rows()) {
				return new Rect(filtersArea.x(), filtersArea.y(), 0, 0);
			}
			int row = index / columns;
			int column = index % columns;
			int cellX = filtersArea.x() + column * (filters.cellWidth() + TableStyle.GAP);
			int cellY = filtersArea.y() + row * (TableStyle.CHIP_HEIGHT + TableStyle.GAP);
			return new Rect(cellX, cellY, filters.cellWidth(), TableStyle.CHIP_HEIGHT);
		}
	}

	public static final int TAB_COUNT = 7;

	private TableLayout() {
	}

	/** Bounded, horizontally centered content column between the given chrome heights. */
	public static Rect centeredContent(int screenWidth, int screenHeight,
			int headerHeight, int footerHeight) {
		int sw = Math.max(0, screenWidth);
		int sh = Math.max(0, screenHeight);
		int width = Math.min(TableStyle.MAX_CONTENT_WIDTH, Math.max(0, sw - 2 * TableStyle.PAD));
		int x = Math.max(0, (sw - width) / 2);
		int bottom = Math.max(0, sh - Math.max(0, footerHeight));
		int top = Math.min(bottom, Math.max(0, headerHeight));
		return new Rect(x, top, width, Math.max(0, bottom - top));
	}

	/**
	 * Full-screen shell bounds. The content rectangle starts below the fixed
	 * header/optional notice plus the HeaderAndFooterLayout content gap, and
	 * never overlaps the footer.
	 */
	public static Shell shell(int screenWidth, int screenHeight, boolean hasNotice, boolean blocked) {
		return shell(screenWidth, screenHeight, hasNotice, blocked, 2);
	}

	/**
	 * Full-screen shell bounds with an explicit purpose-strip line count (1 or 2).
	 * Wide layouts use one line so the strip stays compact; narrow layouts reserve
	 * room for two wrapped lines without overlapping content.
	 */
	public static Shell shell(int screenWidth, int screenHeight, boolean hasNotice, boolean blocked,
			int purposeLines) {
		int sw = Math.max(0, screenWidth);
		int sh = Math.max(0, screenHeight);

		int footerHeight = Math.min(TableStyle.FOOTER_HEIGHT, sh);
		int footerY = Math.max(0, sh - footerHeight);
		Rect footer = new Rect(0, footerY, sw, footerHeight);

		int tabHeight = Math.min(TableStyle.TAB_BAR_HEIGHT, footerY);
		Rect tabBar = new Rect(0, 0, sw, tabHeight);

		int desiredPurpose = Math.max(1, Math.min(2, purposeLines)) <= 1
				? TableStyle.LINE_HEIGHT + 2
				: TableStyle.PURPOSE_HEIGHT;
		int purposeHeight = Math.min(desiredPurpose, Math.max(0, footerY - tabBar.bottom()));
		Rect purpose = new Rect(0, tabBar.bottom(), sw, purposeHeight);

		int desiredHeader = blocked || sw < TableStyle.FORGE_SPLIT_BREAKPOINT
				? TableStyle.HEADER_HEIGHT_NARROW
				: TableStyle.HEADER_HEIGHT_WIDE;
		int headerHeight = Math.min(desiredHeader, Math.max(0, footerY - purpose.bottom()));
		Rect header = new Rect(0, purpose.bottom(), sw, headerHeight);

		int noticeHeight = hasNotice
				? Math.min(TableStyle.NOTICE_HEIGHT, Math.max(0, footerY - header.bottom()))
				: 0;
		Rect notice = new Rect(0, header.bottom(), sw, noticeHeight);

		int contentTop = notice.bottom() + TableStyle.CONTENT_GAP;
		Rect content = centeredContent(sw, sh, contentTop, footerHeight);
		return new Shell(tabBar, purpose, header, notice, content, footer);
	}

	/**
	 * Forge regions relative to the content rectangle. In wide mode left/right
	 * are independent columns with a fixed name field above the scrollable
	 * preview viewport. In stacked mode {@code left} is the single outer scroll
	 * viewport and the remaining rects are scroll-content-local anchors; the
	 * actual stacked card heights are measured from content.
	 */
	public static ForgeRegions forge(int contentWidth, int contentHeight, boolean hasNotice) {
		int cw = Math.max(0, contentWidth);
		int ch = Math.max(0, contentHeight);
		boolean stacked = cw < TableStyle.FORGE_SPLIT_BREAKPOINT;

		if (stacked) {
			Rect outer = new Rect(0, 0, cw, ch);
			int innerWidth = scrollContentWidth(cw);
			int fieldHeight = Math.min(TableStyle.FIELD_HEIGHT, ch);
			Rect nameField = new Rect(TableStyle.SCROLL_INSET, 0, innerWidth, fieldHeight);
			int previewY = Math.min(ch, nameField.bottom() + TableStyle.GAP);
			int previewHeight = Math.min(TableStyle.PREVIEW_MIN_HEIGHT, Math.max(0, ch - previewY));
			Rect preview = new Rect(TableStyle.SCROLL_INSET, previewY, innerWidth, previewHeight);
			Rect right = new Rect(0, 0, 0, 0);
			return new ForgeRegions(true, outer, right, nameField, preview, preview);
		}

		int gap = TableStyle.SECTION_GAP;
		int minRightWidth = 200;
		int leftWidth = Math.max(220, cw * 44 / 100);
		leftWidth = Math.min(leftWidth, Math.max(0, cw - gap - minRightWidth));
		int rightWidth = Math.max(0, cw - gap - leftWidth);
		Rect left = new Rect(0, 0, leftWidth, ch);
		Rect right = new Rect(leftWidth + gap, 0, rightWidth, ch);

		int nameLabelHeight = Math.min(TableStyle.NAME_LABEL_HEIGHT, ch);
		int nameY = Math.min(ch, nameLabelHeight + TableStyle.NAME_GAP);
		int fieldHeight = Math.min(TableStyle.FIELD_HEIGHT, Math.max(0, ch - nameY));
		Rect nameField = new Rect(right.x(), right.y() + nameY, right.width(), fieldHeight);

		int previewY = Math.min(ch, nameY + fieldHeight + TableStyle.GAP);
		int previewHeight = Math.max(0, ch - previewY);
		Rect previewViewport = new Rect(right.x(), right.y() + previewY, right.width(), previewHeight);

		int cardWidth = scrollContentWidth(right.width());
		int cardX = previewViewport.x() + TableStyle.SCROLL_INSET;
		Rect previewCard = new Rect(cardX, previewViewport.y(), cardWidth, previewViewport.height());
		return new ForgeRegions(false, left, right, nameField, previewViewport, previewCard);
	}

	/**
	 * Wrapping grid math: columns shrink down to one when width is tight, and
	 * the returned cell width fills the available width exactly.
	 */
	public static GridPlan grid(int availableWidth, int minCellWidth, int itemCount, int gap) {
		int width = Math.max(0, availableWidth);
		int minCell = Math.max(1, minCellWidth);
		int spacing = Math.max(0, gap);
		int count = Math.max(0, itemCount);
		if (count == 0) {
			return new GridPlan(0, 0, 0, 0);
		}
		int columns = Math.min(count, Math.max(1, (width + spacing) / (minCell + spacing)));
		int rows = (count + columns - 1) / columns;
		int cellWidth = Math.max(0, (width - spacing * (columns - 1)) / columns);
		int totalHeight = rows * TableStyle.CHIP_HEIGHT + Math.max(0, rows - 1) * spacing;
		return new GridPlan(columns, rows, cellWidth, totalHeight);
	}

	/** Width available to content widgets inside a ScrollableLayout viewport. */
	public static int scrollContentWidth(int viewportWidth) {
		return Math.max(0, viewportWidth - TableStyle.SCROLL_RESERVE);
	}

	/** Shared measured card-row height including vertical padding. */
	public static int cardRowHeight(int bodyHeight, int actionHeight) {
		return Math.max(Math.max(0, bodyHeight), Math.max(0, actionHeight)) + 2 * TableStyle.CARD_PAD;
	}

	/**
	 * Expanded responsive pinned filter toolbar geometry (kept for callers that
	 * want the full panel). Filters wrap into columns down to one per row; all
	 * rectangles stay inside the toolbar.
	 */
	public static FilterToolbarPlan filterToolbar(int x, int y, int width, int filterCount) {
		return filterToolbar(x, y, width, filterCount, true);
	}

	/**
	 * Responsive pinned filter toolbar geometry for list tabs. Collapsed mode
	 * keeps a compact single search row with a Filters toggle so the scroll
	 * viewport gets nearly all of the content height. Expanded mode shows the
	 * search row, wrapping filter cells, and result/clear row.
	 */
	public static FilterToolbarPlan filterToolbar(int x, int y, int width, int filterCount, boolean expanded) {
		int w = Math.max(0, width);
		int pad = 4;
		int rowGap = 2;
		int innerWidth = Math.max(0, w - 2 * pad);
		int innerX = x + pad;
		int searchY = y + pad;

		int searchClearWidth = Math.min(18, innerWidth);
		int toggleWidth = innerWidth <= 0 ? 0 : Math.min(88, Math.max(0, innerWidth / 3));
		int clearGap = searchClearWidth > 0 ? TableStyle.GAP : 0;
		int toggleGap = toggleWidth > 0 ? TableStyle.GAP : 0;
		int compactCountWidth = 0;
		int compactCountGap = 0;
		if (!expanded && innerWidth >= 420) {
			compactCountWidth = 108;
			compactCountGap = TableStyle.GAP;
		}
		int searchWidth = Math.max(0, innerWidth - searchClearWidth - toggleWidth
				- clearGap - toggleGap - compactCountWidth - compactCountGap);
		Rect searchField = new Rect(innerX, searchY, searchWidth, TableStyle.FIELD_HEIGHT);
		Rect searchClear = new Rect(searchField.right() + clearGap, searchY + 1,
				searchClearWidth, TableStyle.BUTTON_HEIGHT);
		Rect resultCount;
		Rect filtersToggle;
		if (compactCountWidth > 0) {
			resultCount = new Rect(searchClear.right() + compactCountGap, searchY + 1,
					compactCountWidth, TableStyle.BUTTON_HEIGHT);
			filtersToggle = new Rect(resultCount.right() + toggleGap, searchY + 1,
					toggleWidth, TableStyle.BUTTON_HEIGHT);
		} else {
			resultCount = new Rect(innerX, searchY, 0, 0);
			filtersToggle = new Rect(searchClear.right() + toggleGap, searchY + 1,
					toggleWidth, TableStyle.BUTTON_HEIGHT);
		}

		if (!expanded) {
			Rect filtersArea = new Rect(innerX, searchY + TableStyle.FIELD_HEIGHT, innerWidth, 0);
			GridPlan filters = new GridPlan(0, 0, 0, 0);
			int height = Math.max(0, searchY + TableStyle.FIELD_HEIGHT + pad - y);
			Rect toolbar = new Rect(x, y, w, height);
			Rect clearFilters = new Rect(innerX, searchY + TableStyle.FIELD_HEIGHT, 0, 0);
			return new FilterToolbarPlan(toolbar, searchField, searchClear, filtersToggle,
					filtersArea, filters, resultCount, clearFilters, false);
		}

		GridPlan filters = grid(innerWidth, 84, Math.max(0, filterCount), TableStyle.GAP);
		int filtersY = searchY + TableStyle.FIELD_HEIGHT + rowGap;
		Rect filtersArea = new Rect(innerX, filtersY, innerWidth, filters.totalHeight());
		int statusY = filtersArea.bottom() + (filters.totalHeight() > 0 ? rowGap : 0);

		int clearWidth = innerWidth <= 0 ? 0 : Math.min(96, Math.max(0, innerWidth / 2));
		int countGap = clearWidth > 0 ? TableStyle.GAP : 0;
		int countWidth = Math.max(0, innerWidth - clearWidth - countGap);
		resultCount = new Rect(innerX, statusY, countWidth, TableStyle.BUTTON_HEIGHT);
		Rect clearFilters = new Rect(resultCount.right() + countGap, statusY,
				clearWidth, TableStyle.BUTTON_HEIGHT);
		int height = Math.max(0, statusY + TableStyle.BUTTON_HEIGHT + pad - y);
		Rect toolbar = new Rect(x, y, w, height);
		return new FilterToolbarPlan(toolbar, searchField, searchClear, filtersToggle, filtersArea,
				filters, resultCount, clearFilters, true);
	}

	/**
	 * Pure layout estimate for the Advanced Forge tab at a content viewport.
	 * The real tab uses measured widgets in one TableScrollArea; this plan
	 * pins card width, template grid wrapping, and long node/param/error list
	 * overflow behavior across logical sizes without a client runtime.
	 */
	public static GuidedPlan guided(int contentWidth, int contentHeight, int recipeCount,
			int knobRows, int errorCount) {
		int cw = Math.max(0, contentWidth);
		int ch = Math.max(0, contentHeight);
		Rect viewport = new Rect(0, 0, cw, ch);
		int cardWidth = scrollContentWidth(cw);
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		GridPlan recipes = grid(innerWidth, 150, Math.max(0, recipeCount), TableStyle.GAP);
		int knobs = Math.max(0, knobRows);
		int errorRows = Math.min(32, Math.max(0, errorCount));
		// Mode/header card + recipe picker + sentence builder + name + spell card + preview.
		int estimated = 48 + 24 + recipes.totalHeight() + 56
				+ knobs * (TableStyle.BUTTON_HEIGHT + 2 * TableStyle.LINE_HEIGHT + 12)
				+ 48 + 56 + Math.max(TableStyle.PREVIEW_MIN_HEIGHT, 72 + errorRows * TableStyle.LINE_HEIGHT);
		Rect card = new Rect(0, 0, cardWidth, estimated);
		return new GuidedPlan(viewport, card, recipes.rows(), knobs, errorRows, estimated, estimated > ch);
	}

	public static AdvancedPlan advanced(int contentWidth, int contentHeight, int templateCount,
			int nodeCount, int paramRowsPerNode, int errorCount) {
		int cw = Math.max(0, contentWidth);
		int ch = Math.max(0, contentHeight);
		Rect viewport = new Rect(0, 0, cw, ch);
		int cardWidth = scrollContentWidth(cw);
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		GridPlan templates = grid(innerWidth, 116, Math.max(0, templateCount), TableStyle.GAP);
		int nodes = Math.max(0, nodeCount);
		int paramsPerNode = Math.max(0, paramRowsPerNode);
		int paramRows = nodes * paramsPerNode;
		int errorRows = Math.min(32, Math.max(0, errorCount));
		int nodeHeight = 34 + paramsPerNode * (TableStyle.BUTTON_HEIGHT + 2) + TableStyle.BUTTON_HEIGHT + 8;
		int estimated = 24
				+ templates.totalHeight()
				+ 48
				+ 72
				+ nodes * nodeHeight
				+ 120
				+ errorRows * TableStyle.LINE_HEIGHT;
		Rect card = new Rect(0, 0, cardWidth, estimated);
		return new AdvancedPlan(viewport, card, templates.rows(), nodes, paramRows, errorRows,
				estimated, estimated > ch);
	}
}

package dev.voicesorcery.client.ui.layout;

/**
 * Shared spacing, sizing, and breakpoint tokens for the Arcane Table UI.
 *
 * <p>All values are logical screen units (already GUI-scaled). The supported
 * minimum target is {@link #MIN_SCREEN_WIDTH} x {@link #MIN_SCREEN_HEIGHT};
 * smaller windows are clamped by {@link TableLayout} rather than producing
 * negative rectangles.</p>
 */
public final class TableStyle {
	public static final int GAP = 4;
	public static final int PAD = 8;
	public static final int SECTION_GAP = 8;
	public static final int CARD_PAD = 8;
	public static final int MAX_CONTENT_WIDTH = 880;
	public static final int MIN_SCREEN_WIDTH = 320;
	public static final int MIN_SCREEN_HEIGHT = 240;
	public static final int BUTTON_HEIGHT = 18;
	public static final int FIELD_HEIGHT = 20;
	public static final int CHIP_HEIGHT = 18;
	public static final int PREVIEW_MIN_HEIGHT = 96;
	public static final int FORGE_SPLIT_BREAKPOINT = 560;

	/** TabNavigationBar always renders at y = 0 with a fixed 24 px height. */
	public static final int TAB_BAR_HEIGHT = 24;
	/** Dedicated purpose strip directly below the tab bar (up to two wrapped lines). */
	public static final int PURPOSE_HEIGHT = 22;
	/**
	 * The old always-visible header title/status block was removed; tab content
	 * starts directly below the tab bar/notice. Kept as zero-height tokens so
	 * existing shell rects stay non-overlapping and testable.
	 */
	public static final int HEADER_HEIGHT_WIDE = 0;
	public static final int HEADER_HEIGHT_NARROW = 0;
	public static final int NOTICE_HEIGHT = 20;
	public static final int FOOTER_HEIGHT = 22;
	public static final int FOOTER_ROW_HEIGHT = 18;
	/** Small breathing gap between the tab bar or notice and the content area. */
	public static final int CONTENT_GAP = 4;

	/** ScrollableLayout insets its content 10 px from the left edge. */
	public static final int SCROLL_INSET = 10;
	public static final int SCROLLBAR_WIDTH = 6;
	public static final int SCROLLBAR_SPACING = 4;
	/**
	 * ScrollableLayout sizes its container to content width + 20: 10 px left
	 * inset plus 4 px spacing and a 6 px scrollbar gutter on the right.
	 */
	public static final int SCROLL_RESERVE = SCROLL_INSET + SCROLLBAR_SPACING + SCROLLBAR_WIDTH;

	public static final int LINE_HEIGHT = 10;
	public static final int NAME_LABEL_HEIGHT = 10;
	public static final int NAME_GAP = 2;
	public static final int WORD_CELL_MIN_WIDTH = 92;
	public static final int DIAL_MIN_WIDTH = 90;
	public static final int DIAL_HEIGHT = 20;
	public static final int FOOTER_CLOSE_WIDTH = 64;
	public static final int FOOTER_INSCRIBE_WIDTH = 96;
	public static final int DIALOG_MAX_WIDTH = 280;

	private TableStyle() {
	}
}

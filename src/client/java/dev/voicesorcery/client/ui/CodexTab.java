package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.client.ui.filter.TableFilter;
import dev.voicesorcery.client.ui.filter.TableFilterState;
import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.ConfirmationDialog;
import dev.voicesorcery.client.ui.widgets.TableCardRow;
import dev.voicesorcery.client.ui.widgets.TableFilterToolbar;
import dev.voicesorcery.client.ui.widgets.TableScrollArea;
import dev.voicesorcery.client.ui.widgets.TableTextBlock;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.ForgeConfirmC2S;
import dev.voicesorcery.network.PageActionC2S;
import dev.voicesorcery.network.TableSyncS2C;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Codex tab: known blueprints, stats, source page count, affordability, re-inscribe/forget. */
public final class CodexTab extends TableTab {
	private static final int ACTION_WIDTH = 134;
	private final TableFilterState filterState = new TableFilterState();
	private TableFilterState.Snapshot appliedFilter = new TableFilterState.Snapshot("", "", "", "");
	private @Nullable TableScrollArea scrollArea;
	private @Nullable TableFilterToolbar toolbar;
	private boolean filtersExpanded;
	private double scrollOffset;
	private @Nullable ScreenRectangle lastLayoutArea;

	public CodexTab(ArcaneTableScreen screen) {
		super(screen, TableTabInfo.CODEX);
	}

	@Override
	Layout buildContent(int contentWidth, int contentHeight) {
		if (scrollArea != null) {
			scrollOffset = scrollArea.scrollAmount();
		}
		scrollArea = null;
		toolbar = null;

		TableSyncS2C sync = screen.sync();
		if (sync == null) {
			return null;
		}
		Font font = screen.getFont();
		List<TableSyncS2C.CodexView> all = sync.codex();
		List<String> formOptions = TableFilter.unionTags(all.stream()
				.map(TableSyncS2C.CodexView::formTags).toList());
		List<String> effectOptions = TableFilter.unionTags(all.stream()
				.map(TableSyncS2C.CodexView::effectTags).toList());
		filterState.sanitize(TableFilter.Kind.CODEX, formOptions, effectOptions);
		TableFilterState.Snapshot nextFilter = filterState.snapshot();
		if (!nextFilter.equals(appliedFilter)) {
			scrollOffset = 0;
			appliedFilter = nextFilter;
		}

		List<TableSyncS2C.CodexView> filtered = filtered(all);
		int innerWidth = TableLayout.scrollContentWidth(contentWidth);
		LinearLayout content = buildListContent(font, innerWidth, all, filtered);
		toolbar = new TableFilterToolbar(screen, TableFilter.Kind.CODEX, filterState,
				formOptions, effectOptions, filtered.size(), all.size(), filtersExpanded,
				this::onFilterChanged, expanded -> {
					filtersExpanded = expanded;
					onFilterChanged();
				});
		int toolbarHeight = toolbar.heightForWidth(contentWidth);
		scrollArea = new TableScrollArea(Minecraft.getInstance(), content, contentWidth,
				Math.max(0, contentHeight - toolbarHeight));
		topLevelWidgets.add(toolbar);
		topLevelWidgets.addAll(toolbar.widgets());
		topLevelWidgets.add(scrollArea.container());
		return scrollArea.scrollLayout();
	}

	private LinearLayout buildListContent(Font font, int innerWidth,
			List<TableSyncS2C.CodexView> all, List<TableSyncS2C.CodexView> filtered) {
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.SECTION_GAP);
		if (all.isEmpty()) {
			content.addChild(messageCard(font, innerWidth,
					Component.translatable("voicesorcery.table.codex.empty"), Component.empty()));
		} else if (filtered.isEmpty()) {
			content.addChild(emptyMatchCard(font, innerWidth));
		} else {
			for (TableSyncS2C.CodexView entry : filtered) {
				content.addChild(codexRow(font, innerWidth, entry));
			}
		}
		return content;
	}

	private List<TableSyncS2C.CodexView> filtered(List<TableSyncS2C.CodexView> all) {
		List<TableSyncS2C.CodexView> filtered = new ArrayList<>();
		for (TableSyncS2C.CodexView entry : all) {
			TableFilter.Item item = new TableFilter.Item(entry.graph(), false,
					entry.formTags(), entry.effectTags());
			if (filterState.matches(TableFilter.Kind.CODEX, item, searchableText(entry))) {
				filtered.add(entry);
			}
		}
		return filtered;
	}

	private void onFilterChanged() {
		TableSyncS2C sync = screen.sync();
		if (sync == null || toolbar == null) {
			return;
		}
		TableFilterState.Snapshot nextFilter = filterState.snapshot();
		if (!nextFilter.equals(appliedFilter)) {
			scrollOffset = 0;
			appliedFilter = nextFilter;
		} else if (scrollArea != null) {
			scrollOffset = scrollArea.scrollAmount();
		}
		if (lastLayoutArea == null) {
			toolbar.syncControlsFromState();
			return;
		}
		List<TableSyncS2C.CodexView> all = sync.codex();
		List<TableSyncS2C.CodexView> filtered = filtered(all);
		Font font = screen.getFont();
		int contentWidth = lastLayoutArea.width();
		int contentHeight = lastLayoutArea.height();
		int innerWidth = TableLayout.scrollContentWidth(contentWidth);
		LinearLayout content = buildListContent(font, innerWidth, all, filtered);
		TableScrollArea oldArea = scrollArea;
		TableScrollArea nextArea = new TableScrollArea(Minecraft.getInstance(), content, contentWidth,
				Math.max(0, contentHeight - toolbar.heightForWidth(contentWidth)));
		scrollArea = nextArea;
		if (oldArea != null) {
			int index = topLevelWidgets.indexOf(oldArea.container());
			if (index >= 0) {
				topLevelWidgets.set(index, nextArea.container());
			} else {
				topLevelWidgets.add(nextArea.container());
			}
			screen.replaceTabWidget(this, oldArea.container(), nextArea.container());
		} else {
			topLevelWidgets.add(nextArea.container());
		}
		toolbar.syncControlsFromState();
		toolbar.updateResults(filtered.size(), all.size());
		doLayout(lastLayoutArea);
	}

	private void clearFilters() {
		if (toolbar != null) {
			toolbar.clearAll();
		} else {
			filterState.clear();
			onFilterChanged();
		}
	}

	private TableCardRow emptyMatchCard(Font font, int rowWidth) {
		int actionWidth = Math.min(96, Math.max(0, rowWidth - 2 * TableStyle.CARD_PAD));
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, actionWidth, true);
		Component message = Component.translatable("voicesorcery.table.filter.empty_match");
		TableTextBlock body = new TableTextBlock(font, bodyWidth).wrapped(message, UiKit.COLOR_MUTED, 4);
		Button clear = Button.builder(Component.translatable("voicesorcery.table.filter.clear_filters"),
				button -> clearFilters())
				.bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		List<AbstractWidget> actions = List.of(clear);
		int height = TableLayout.cardRowHeight(Math.max(TableStyle.LINE_HEIGHT, body.height()),
				TableCardRow.actionColumnHeight(actions));
		return TableCardRow.create(0, 0, rowWidth, height, actionWidth, message, body::render, actions);
	}

	private TableCardRow messageCard(Font font, int rowWidth, Component message, Component narration) {
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, 0, false);
		TableTextBlock body = new TableTextBlock(font, bodyWidth).wrapped(message, UiKit.COLOR_MUTED, 4);
		int height = Math.max(TableStyle.LINE_HEIGHT, body.height()) + 2 * TableStyle.CARD_PAD;
		return TableCardRow.create(0, 0, rowWidth, height, 0, narration, body::render, List.of());
	}

	private TableCardRow codexRow(Font font, int rowWidth, TableSyncS2C.CodexView entry) {
		int actionWidth = Math.min(ACTION_WIDTH, Math.max(0, rowWidth - 2 * TableStyle.CARD_PAD));
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, actionWidth, true);
		TableTextBlock body = new TableTextBlock(font, bodyWidth);
		Component entryTitle = entry.graph()
				? Component.translatableWithFallback("voicesorcery.table.codex.graph", "Graph spell")
				: UiKit.blueprintTitle(entry.blueprint());
		body.wrapped(entryTitle, UiKit.COLOR_ACCENT);
		if (entry.graph()) {
			body.wrapped(Component.translatable("voicesorcery.table.codex.graph_version",
					entry.rulesVersion()), UiKit.COLOR_INFO);
		}
		if (!entry.shareCode().isEmpty()) {
			body.wrapped(Component.literal(UiKit.fit(font, entry.shareCode(), bodyWidth)), UiKit.COLOR_MUTED);
		}
		Component stats = Component.translatable("voicesorcery.table.card.stats",
				entry.weight(), entry.castAetherCost(), entry.channelTicks(), UiKit.seconds(entry.channelTicks()),
				entry.cooldownTicks(), UiKit.seconds(entry.cooldownTicks()));
		body.wrapped(stats, UiKit.COLOR_MUTED);
		body.wrapped(Component.literal(entry.effectSummary()), UiKit.COLOR_INFO);
		Component source = Component.translatable("voicesorcery.table.codex.source_line",
				entry.pageCount(), entry.inscriptionCount());
		body.wrapped(source, UiKit.COLOR_MUTED);
		Component costLine;
		int costColor;
		if (entry.canReinscribe()) {
			costLine = Component.translatable("voicesorcery.table.codex.reinscribe_cost_ok");
			costColor = UiKit.COLOR_GOOD;
		} else {
			costLine = Component.translatable("voicesorcery.table.codex.reinscribe_cost_blocked",
					UiKit.reasonText(entry.reinscribeError(), false, ""));
			costColor = UiKit.COLOR_BAD;
		}
		body.wrapped(costLine, costColor);
		if (!entry.forgetAllowed()) {
			body.wrapped(Component.translatable("voicesorcery.table.codex.forget_blocked"), UiKit.COLOR_WARNING);
		} else {
			body.wrapped(Component.translatable("voicesorcery.table.codex.forget_available"), UiKit.COLOR_MUTED);
		}

		Button reinscribe = Button.builder(Component.translatable("voicesorcery.table.codex.reinscribe"), button -> {
			String initial = entry.graph() ? "Graph Spell"
					: UiKit.blueprintTitle(entry.blueprint()).getString();
			if (initial.length() > 32) {
				initial = initial.substring(0, 32);
			}
			screen.showDialog(new ConfirmationDialog(
					Component.translatable("voicesorcery.table.codex.reinscribe_title"),
					Component.translatable("voicesorcery.table.codex.reinscribe_message"),
					Component.translatable("voicesorcery.table.codex.reinscribe_confirm"),
					true,
					initial,
					Component.translatable("voicesorcery.table.dialog.name"),
					name -> screen.sendForgeConfirm(new ForgeConfirmC2S(
							ForgeConfirmC2S.Mode.REINSCRIBE, null, entry.signature(), name))
			));
		}).bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		reinscribe.active = entry.canReinscribe();

		Button forget = Button.builder(Component.translatable("voicesorcery.table.codex.forget"), button -> {
			screen.showDialog(new ConfirmationDialog(
					Component.translatable("voicesorcery.table.codex.forget_title"),
					Component.translatable("voicesorcery.table.codex.forget_message"),
					Component.translatable("voicesorcery.table.codex.forget"),
					name -> screen.sendPageAction(new PageActionC2S(
							PageActionC2S.Action.FORGET_CODEX, null, entry.signature(), "", "", true))
			));
		}).bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		forget.active = entry.forgetAllowed();

		List<AbstractWidget> actions = new ArrayList<>();
		actions.add(reinscribe);
		actions.add(forget);
		if (entry.graph() && !entry.shareCode().isEmpty()) {
			Button copyCode = Button.builder(Component.translatable("voicesorcery.table.codex.copy_code"), button ->
					Minecraft.getInstance().keyboardHandler.setClipboard(entry.shareCode()))
					.bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
			actions.add(copyCode);
		}
		int actionHeight = TableCardRow.actionColumnHeight(actions);
		int height = Math.max(body.height(), actionHeight) + 2 * TableStyle.CARD_PAD;
		return TableCardRow.create(0, 0, rowWidth, height, actionWidth,
				entryTitle, body::render, actions);
	}

	private static String searchableText(TableSyncS2C.CodexView entry) {
		StringBuilder builder = new StringBuilder();
		if (entry.graph()) {
			builder.append(Component.translatable("voicesorcery.table.codex.graph").getString()).append(' ');
		} else if (entry.blueprint() != null) {
			builder.append(UiKit.blueprintTitle(entry.blueprint()).getString()).append(' ');
		}
		appendBlueprintWords(builder, entry.blueprint() == null ? null : entry.blueprint().form(),
				entry.blueprint() == null ? null : entry.blueprint().effect(),
				entry.blueprint() == null ? List.of() : entry.blueprint().modifiers(),
				entry.blueprint() == null ? null : entry.blueprint().mutation());
		appendTags(builder, entry.formTags());
		appendTags(builder, entry.effectTags());
		builder.append(entry.effectSummary()).append(' ').append(entry.shareCode());
		return builder.toString();
	}

	private static void appendBlueprintWords(StringBuilder builder, @Nullable Identifier form,
			@Nullable Identifier effect, List<Identifier> modifiers, @Nullable Identifier mutation) {
		appendWord(builder, form);
		appendWord(builder, effect);
		for (Identifier modifier : modifiers) {
			appendWord(builder, modifier);
		}
		if (mutation != null) {
			builder.append(mutation).append(' ').append(UiKit.mutationName(mutation).getString()).append(' ');
		}
	}

	private static void appendWord(StringBuilder builder, @Nullable Identifier id) {
		if (id == null) {
			return;
		}
		builder.append(id).append(' ').append(UiKit.wordName(id).getString()).append(' ');
	}

	private static void appendTags(StringBuilder builder, List<String> tags) {
		for (String raw : tags) {
			Identifier id = UiKit.parseIdentifier(raw);
			builder.append(raw).append(' ');
			if (id != null) {
				builder.append(UiKit.wordName(id).getString()).append(' ');
			}
		}
	}

	@Override
	public void doLayout(ScreenRectangle area) {
		lastLayoutArea = area;
		if (scrollArea == null || toolbar == null) {
			return;
		}
		TableLayout.FilterToolbarPlan plan = TableLayout.filterToolbar(area.left(), area.top(),
				area.width(), TableFilterToolbar.FILTER_COUNT, filtersExpanded);
		toolbar.applyLayout(plan);
		TableLayout.Rect viewport = new TableLayout.Rect(area.left(), plan.toolbar().bottom(),
				area.width(), Math.max(0, area.height() - plan.toolbar().height()));
		scrollArea.setBounds(viewport);
		scrollArea.setScrollAmount(scrollOffset);
	}

	@Override
	boolean isFilterSearchFocused() {
		return toolbar != null && toolbar.isSearchFocused();
	}

	@Override
	int filterSearchCursor() {
		return toolbar == null ? 0 : toolbar.cursorPosition();
	}

	@Override
	void restoreFilterSearchFocus(int cursor) {
		if (toolbar != null) {
			toolbar.restoreSearchFocus(cursor);
		}
	}

	@Override
	boolean focusFilterSearch() {
		return toolbar != null && toolbar.focusSearch();
	}

	@Override
	boolean clearFilterOnEscape() {
		return toolbar != null && toolbar.handleEscape();
	}
}

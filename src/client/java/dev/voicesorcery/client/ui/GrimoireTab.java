package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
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

/** Grimoire tab: ordered pages with attunement, trials, mutations and page actions. */
public final class GrimoireTab extends TableTab {
	private static final int ACTION_WIDTH = 130;
	private final TableFilterState filterState = new TableFilterState();
	private TableFilterState.Snapshot appliedFilter = new TableFilterState.Snapshot("", "", "", "");
	private @Nullable TableScrollArea scrollArea;
	private @Nullable TableFilterToolbar toolbar;
	private boolean filtersExpanded;
	private double scrollOffset;
	private @Nullable ScreenRectangle lastLayoutArea;

	public GrimoireTab(ArcaneTableScreen screen) {
		super(screen, TableTabInfo.GRIMOIRE);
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
		List<TableSyncS2C.PageView> all = sortedPages(sync);
		List<String> formOptions = TableFilter.unionTags(all.stream()
				.map(TableSyncS2C.PageView::formTags).toList());
		List<String> effectOptions = TableFilter.unionTags(all.stream()
				.map(TableSyncS2C.PageView::effectTags).toList());
		filterState.sanitize(TableFilter.Kind.GRIMOIRE, formOptions, effectOptions);
		TableFilterState.Snapshot nextFilter = filterState.snapshot();
		if (!nextFilter.equals(appliedFilter)) {
			scrollOffset = 0;
			appliedFilter = nextFilter;
		}

		List<TableSyncS2C.PageView> filtered = filtered(all);
		int innerWidth = TableLayout.scrollContentWidth(contentWidth);
		LinearLayout content = buildListContent(font, innerWidth, all, filtered);
		toolbar = new TableFilterToolbar(screen, TableFilter.Kind.GRIMOIRE, filterState,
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

	private static List<TableSyncS2C.PageView> sortedPages(TableSyncS2C sync) {
		List<TableSyncS2C.PageView> sorted = new ArrayList<>(sync.pages());
		sorted.sort(Comparator
				.comparing((TableSyncS2C.PageView page) -> !page.attuned())
				.thenComparingInt(page -> page.attuned() ? Math.max(0, page.attunedIndex()) : 0));
		return sorted;
	}

	private LinearLayout buildListContent(Font font, int innerWidth,
			List<TableSyncS2C.PageView> all, List<TableSyncS2C.PageView> filtered) {
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.SECTION_GAP);
		if (all.isEmpty()) {
			content.addChild(messageCard(font, innerWidth,
					Component.translatable("voicesorcery.table.grimoire.empty")));
		} else if (filtered.isEmpty()) {
			content.addChild(emptyMatchCard(font, innerWidth));
		} else {
			for (TableSyncS2C.PageView page : filtered) {
				content.addChild(pageRow(font, innerWidth, page));
			}
		}
		return content;
	}

	private List<TableSyncS2C.PageView> filtered(List<TableSyncS2C.PageView> all) {
		List<TableSyncS2C.PageView> filtered = new ArrayList<>();
		for (TableSyncS2C.PageView page : all) {
			TableFilter.Item item = new TableFilter.Item(page.graph(), page.attuned(),
					page.formTags(), page.effectTags());
			if (filterState.matches(TableFilter.Kind.GRIMOIRE, item, searchableText(page))) {
				filtered.add(page);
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
		List<TableSyncS2C.PageView> all = sortedPages(sync);
		List<TableSyncS2C.PageView> filtered = filtered(all);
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

	private TableCardRow messageCard(Font font, int rowWidth, Component message) {
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, 0, false);
		TableTextBlock body = new TableTextBlock(font, bodyWidth).wrapped(message, UiKit.COLOR_MUTED, 4);
		int height = Math.max(TableStyle.LINE_HEIGHT, body.height()) + 2 * TableStyle.CARD_PAD;
		return TableCardRow.create(0, 0, rowWidth, height, 0, Component.empty(), body::render, List.of());
	}

	private TableCardRow pageRow(Font font, int rowWidth, TableSyncS2C.PageView page) {
		int actionWidth = Math.min(ACTION_WIDTH, Math.max(0, rowWidth - 2 * TableStyle.CARD_PAD));
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, actionWidth, true);
		TableTextBlock body = new TableTextBlock(font, bodyWidth);
		body.wrapped(Component.literal(page.displayName()), UiKit.COLOR_ACCENT);

		Component status = switch (statusKey(page)) {
			case "active" -> Component.translatable("voicesorcery.table.grimoire.status.active");
			case "inactive" -> Component.translatable("voicesorcery.table.grimoire.status.inactive");
			default -> Component.translatable("voicesorcery.table.grimoire.status.unattuned");
		};
		Component rankStatus = Component.translatable("voicesorcery.table.grimoire.rank_status", page.rank(), status);
		body.wrapped(rankStatus, page.attuned() && page.activeAttuned() ? UiKit.COLOR_GOOD
				: page.attuned() ? UiKit.COLOR_WARNING : UiKit.COLOR_MUTED);

		appendCostStats(body, page, activeCastMode());
		body.wrapped(Component.translatable("voicesorcery.table.grimoire.cast_stats",
				page.completedCasts(),
				UiKit.seconds((int) Math.min(Integer.MAX_VALUE, page.totalChannelTicks()))),
				UiKit.COLOR_MUTED);
		body.wrapped(Component.literal(page.effectSummary()), UiKit.COLOR_INFO);
		if (page.graph()) {
			body.wrapped(Component.translatable("voicesorcery.table.grimoire.graph_line",
					page.rulesVersion(), page.requiredTier().isBlank() ? "-" : page.requiredTier()),
					UiKit.COLOR_INFO);
			body.wrapped(Component.translatable("voicesorcery.table.grimoire.graph_budget",
					page.complexityUsed(), page.complexityLimit(), page.powerUsed(), page.powerLimit()),
					page.budgetWithin() ? UiKit.COLOR_MUTED : UiKit.COLOR_WARNING);
			if (page.rulesVersion() == 0) {
				body.wrapped(Component.translatable("voicesorcery.table.grimoire.legacy_graph"),
						UiKit.COLOR_WARNING);
			}
			if (!page.shareCode().isEmpty()) {
				body.wrapped(Component.literal(UiKit.fit(font, page.shareCode(), bodyWidth)),
						UiKit.COLOR_MUTED);
			}
		}

		int done = page.completedTrials().size();
		Component trialHeader = Component.translatable("voicesorcery.table.grimoire.trials_header", done,
				page.trials().size());
		body.wrapped(trialHeader, UiKit.COLOR_ACCENT);
		for (String trialId : page.trials()) {
			boolean completed = page.completedTrials().contains(trialId);
			Component line = Component.translatable("voicesorcery.table.grimoire.trial_line",
					UiKit.trialName(trialId),
					Component.translatable(completed
							? "voicesorcery.table.grimoire.trial_done"
							: "voicesorcery.table.grimoire.trial_not_done"));
			body.wrapped(line, completed ? UiKit.COLOR_GOOD : UiKit.COLOR_MUTED);
		}

		List<AbstractWidget> actions = new ArrayList<>();
		Button attune = Button.builder(
				Component.translatable(page.attuned()
						? "voicesorcery.table.grimoire.detach"
						: "voicesorcery.table.grimoire.attune"),
				button -> screen.sendPageAction(new PageActionC2S(
						page.attuned() ? PageActionC2S.Action.DETACH : PageActionC2S.Action.ATTUNE,
						page.id(), "", "", "", false)))
				.bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		actions.add(attune);

		Button rename = Button.builder(Component.translatable("voicesorcery.table.grimoire.rename"), button -> {
			screen.showDialog(new ConfirmationDialog(
					Component.translatable("voicesorcery.table.grimoire.rename_title"),
					Component.translatable("voicesorcery.table.grimoire.rename_message"),
					Component.translatable("voicesorcery.table.grimoire.rename_confirm"),
					true,
					page.displayName(),
					Component.translatable("voicesorcery.table.dialog.name"),
					name -> screen.sendPageAction(new PageActionC2S(
							PageActionC2S.Action.RENAME, page.id(), "", name, "", false))
			));
		}).bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		actions.add(rename);

		Button record = Button.builder(Component.translatable("voicesorcery.table.grimoire.re_record"), button ->
				screen.openRecordPage(page.id(), page.displayName()))
				.bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		actions.add(record);

		Button delete = Button.builder(Component.translatable("voicesorcery.table.grimoire.delete"), button -> {
			screen.showDialog(new ConfirmationDialog(
					Component.translatable("voicesorcery.table.grimoire.delete_title"),
					Component.translatable("voicesorcery.table.grimoire.delete_message", page.displayName()),
					Component.translatable("voicesorcery.table.grimoire.delete_confirm"),
					name -> screen.sendPageAction(new PageActionC2S(
							PageActionC2S.Action.DELETE, page.id(), "", "", "", false))
			));
		}).bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		actions.add(delete);

		if (page.graph() && !page.shareCode().isEmpty()) {
			Button copyCode = Button.builder(Component.translatable("voicesorcery.table.grimoire.copy_code"), button ->
					Minecraft.getInstance().keyboardHandler.setClipboard(page.shareCode()))
					.bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
			actions.add(copyCode);
		}
		boolean showOptions = !page.graph() && page.mutation().isEmpty() && !page.mutationOptions().isEmpty()
				&& page.rank() == 0;
		if (!page.mutation().isEmpty()) {
			Component mutationLine = Component.translatable("voicesorcery.table.grimoire.mutation_line",
					UiKit.mutationName(page.mutation()), UiKit.mutationDescription(page.mutation()));
			body.wrapped(mutationLine, UiKit.COLOR_INFO);
		} else if (showOptions) {
			if (!page.trialsComplete()) {
				body.wrapped(Component.translatable("voicesorcery.table.grimoire.mutation_locked"), UiKit.COLOR_MUTED);
			} else {
				body.wrapped(Component.translatable("voicesorcery.table.grimoire.mutation_ready"), UiKit.COLOR_ACCENT);
				boolean bothBlocked = page.mutationOptions().stream()
						.noneMatch(TableSyncS2C.MutationOptionView::fitsCurrentWand);
				for (TableSyncS2C.MutationOptionView option : page.mutationOptions()) {
					Identifier mutationId = UiKit.parseIdentifier(option.id());
					Component text = Component.translatable("voicesorcery.table.grimoire.mutation_option",
							UiKit.mutationName(mutationId), option.weightDelta(), option.totalWeight(),
							UiKit.mutationDescription(mutationId));
					if (!option.fitsCurrentWand()) {
						text = Component.translatable("voicesorcery.table.grimoire.mutation_requires_adept", text);
					}
					body.wrapped(text, option.fitsCurrentWand() ? UiKit.COLOR_TEXT : UiKit.COLOR_BAD);
					Button choose = Button.builder(
							Component.translatable("voicesorcery.table.grimoire.mutation_choose",
									UiKit.mutationName(mutationId)),
							button -> screen.sendPageAction(new PageActionC2S(
									PageActionC2S.Action.CHOOSE_MUTATION, page.id(), "", "",
									option.id(), false)))
							.bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
					choose.active = option.fitsCurrentWand();
					actions.add(choose);
				}
				if (bothBlocked) {
					body.wrapped(Component.translatable("voicesorcery.table.grimoire.mutation_both_blocked"),
							UiKit.COLOR_WARNING);
				}
			}
		}

		int actionHeight = TableCardRow.actionColumnHeight(actions);
		int height = Math.max(body.height(), actionHeight) + 2 * TableStyle.CARD_PAD;
		TableCardRow row = TableCardRow.create(0, 0, rowWidth, height, actionWidth,
				Component.literal(page.displayName()), body::render, actions);
		int fill = page.attuned() && page.activeAttuned() ? 0xDD24203A : UiKit.COLOR_CARD;
		int border = page.attuned() && page.activeAttuned() ? UiKit.COLOR_ACCENT : UiKit.COLOR_BORDER_MUTED;
		row.card().setColors(fill, border);
		return row;
	}

	private static CastInputMode activeCastMode() {
		CastInputController controller = CastInputController.instance();
		return controller == null ? CastInputMode.KEYBOARD : controller.mode();
	}

	private static void appendCostStats(TableTextBlock body, TableSyncS2C.PageView page,
			CastInputMode activeMode) {
		int channel = activeMode == CastInputMode.VOICE && page.voiceChannelTicks() > 0
				? page.voiceChannelTicks()
				: page.channelTicks();
		int cooldown = activeMode == CastInputMode.VOICE && page.voiceCooldownTicks() > 0
				? page.voiceCooldownTicks()
				: page.cooldownTicks();
		Component stats = Component.translatable(activeMode == CastInputMode.VOICE
						? "voicesorcery.table.card.stats_voice"
						: "voicesorcery.table.card.stats",
				page.weight(), page.castAetherCost(), channel, UiKit.seconds(channel),
				cooldown, UiKit.seconds(cooldown));
		body.wrapped(stats, UiKit.COLOR_MUTED);
	}

	private static String searchableText(TableSyncS2C.PageView page) {
		StringBuilder builder = new StringBuilder();
		builder.append(page.displayName()).append(' ');
		String alias = VoiceClientState.alias(page.id());
		if (alias != null && !alias.isBlank()) {
			builder.append(alias).append(' ');
		}
		if (page.graph()) {
			builder.append(Component.translatable("voicesorcery.table.codex.graph").getString()).append(' ');
		}
		if (page.blueprint() != null) {
			dev.voicesorcery.blueprint.Blueprint blueprint = page.blueprint();
			appendBlueprintWords(builder, blueprint.form(), blueprint.effect(), blueprint.modifiers(),
					blueprint.mutation());
		} else {
			appendBlueprintWords(builder, null, null, List.of(), null);
		}
		if (!page.mutation().isEmpty()) {
			Identifier mutation = UiKit.parseIdentifier(page.mutation());
			builder.append(page.mutation()).append(' ');
			if (mutation != null) {
				builder.append(UiKit.mutationName(mutation).getString()).append(' ');
			}
		}
		appendTags(builder, page.formTags());
		appendTags(builder, page.effectTags());
		builder.append(page.effectSummary()).append(' ').append(page.shareCode());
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

	private static String statusKey(TableSyncS2C.PageView page) {
		if (!page.attuned()) {
			return "unattuned";
		}
		return page.activeAttuned() ? "active" : "inactive";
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

package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.ConfirmationDialog;
import dev.voicesorcery.client.ui.widgets.TableCardRow;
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
import org.jetbrains.annotations.Nullable;

/** Codex tab: known blueprints, stats, source page count, affordability, re-inscribe/forget. */
public final class CodexTab extends TableTab {
	private static final int ACTION_WIDTH = 134;
	private @Nullable TableScrollArea scrollArea;
	private double scrollOffset;
	private boolean resetScrollOnBuild = true;

	public CodexTab(ArcaneTableScreen screen) {
		super(screen);
	}

	@Override
	String titleKey() {
		return "voicesorcery.table.tab.codex";
	}

	@Override
	void onSync() {
		scrollOffset = 0;
		resetScrollOnBuild = true;
	}

	@Override
	Layout buildContent(int contentWidth, int contentHeight) {
		if (scrollArea != null && !resetScrollOnBuild) {
			scrollOffset = scrollArea.scrollAmount();
		}
		resetScrollOnBuild = false;
		scrollArea = null;

		TableSyncS2C sync = screen.sync();
		if (sync == null) {
			return null;
		}
		Font font = screen.getFont();
		int innerWidth = TableLayout.scrollContentWidth(contentWidth);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.SECTION_GAP);
		if (sync.codex().isEmpty()) {
			content.addChild(messageCard(font, innerWidth,
					Component.translatable("voicesorcery.table.codex.empty"), Component.empty()));
		} else {
			for (TableSyncS2C.CodexView entry : sync.codex()) {
				content.addChild(codexRow(font, innerWidth, entry));
			}
		}
		scrollArea = new TableScrollArea(Minecraft.getInstance(), content, contentWidth, contentHeight);
		topLevelWidgets.add(scrollArea.container());
		return scrollArea.scrollLayout();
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

	@Override
	public void doLayout(ScreenRectangle area) {
		if (scrollArea == null) {
			return;
		}
		TableLayout.Rect content = new TableLayout.Rect(area.left(), area.top(), area.width(), area.height());
		scrollArea.setBounds(content);
		scrollArea.setScrollAmount(scrollOffset);
	}
}

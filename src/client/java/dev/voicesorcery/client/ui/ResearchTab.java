package dev.voicesorcery.client.ui;

import java.util.List;

import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.TableCardRow;
import dev.voicesorcery.client.ui.widgets.TableScrollArea;
import dev.voicesorcery.client.ui.widgets.TableTextBlock;
import dev.voicesorcery.client.ui.widgets.TableTextWidget;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.ResearchC2S;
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

/** Research tab: known Words, deterministic recipes, ingredients, Aether cost and parent gate. */
public final class ResearchTab extends TableTab {
	private static final int ACTION_WIDTH = 124;
	private @Nullable TableScrollArea scrollArea;
	private double scrollOffset;
	private boolean resetScrollOnBuild = true;

	public ResearchTab(ArcaneTableScreen screen) {
		super(screen, TableTabInfo.RESEARCH);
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
		content.addChild(TableTextWidget.wrapped(font,
				Component.translatable("voicesorcery.table.research.proficiency_note"), innerWidth,
				UiKit.COLOR_MUTED, 3));
		content.addChild(knownCard(font, innerWidth, sync));
		for (TableSyncS2C.ResearchView recipe : sync.research()) {
			content.addChild(recipeRow(font, innerWidth, recipe));
		}
		scrollArea = new TableScrollArea(Minecraft.getInstance(), content, contentWidth, contentHeight);
		topLevelWidgets.add(scrollArea.container());
		return scrollArea.scrollLayout();
	}

	private TableCardRow knownCard(Font font, int rowWidth, TableSyncS2C sync) {
		Component title = Component.translatable("voicesorcery.table.research.known_title");
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, 0, false);
		TableTextBlock body = new TableTextBlock(font, bodyWidth);
		body.wrapped(title, UiKit.COLOR_ACCENT);
		body.wrapped(knownWordsComponent(sync), UiKit.COLOR_TEXT);
		int height = Math.max(TableStyle.LINE_HEIGHT, body.height()) + 2 * TableStyle.CARD_PAD;
		return TableCardRow.create(0, 0, rowWidth, height, 0, title, body::render, List.of());
	}

	private static Component knownWordsComponent(TableSyncS2C sync) {
		if (sync == null || sync.knownWords().isEmpty()) {
			return Component.translatable("voicesorcery.table.research.known_none");
		}
		StringBuilder builder = new StringBuilder();
		for (String raw : sync.knownWords()) {
			Identifier id = UiKit.parseIdentifier(raw);
			if (!builder.isEmpty()) {
				builder.append(", ");
			}
			builder.append(id == null ? raw : UiKit.wordName(id).getString());
		}
		return Component.literal(builder.toString());
	}

	private TableCardRow recipeRow(Font font, int rowWidth, TableSyncS2C.ResearchView recipe) {
		int actionWidth = Math.min(ACTION_WIDTH, Math.max(0, rowWidth - 2 * TableStyle.CARD_PAD));
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, actionWidth, true);
		TableTextBlock body = new TableTextBlock(font, bodyWidth);

		Identifier wordId = UiKit.parseIdentifier(recipe.wordId());
		Identifier parentId = UiKit.parseIdentifier(recipe.parentWordId());
		String path = wordId == null ? recipe.wordId() : wordId.getPath();
		Component title = Component.translatableWithFallback("voicesorcery.research." + path,
				UiKit.wordName(wordId).getString());
		body.wrapped(title, UiKit.COLOR_ACCENT);
		Component description = UiKit.wordDescription(wordId);
		if (!description.getString().isBlank()) {
			body.wrapped(description, UiKit.COLOR_MUTED);
		}
		Component parentLine = Component.translatable("voicesorcery.table.research.parent",
				UiKit.wordName(parentId),
				Component.translatable(recipe.parentKnown()
						? "voicesorcery.table.research.parent_known"
						: "voicesorcery.table.research.parent_missing"));
		body.wrapped(parentLine, recipe.parentKnown() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD);

		StringBuilder materials = new StringBuilder();
		boolean allMaterials = true;
		for (TableSyncS2C.MaterialView material : recipe.materials()) {
			if (!materials.isEmpty()) {
				materials.append(" · ");
			}
			materials.append(UiKit.materialLine(font, material.itemId(), material.need(), material.have()));
			if (material.have() < material.need()) {
				allMaterials = false;
			}
		}
		body.wrapped(Component.translatable("voicesorcery.table.research.materials", materials.toString()),
				allMaterials ? UiKit.COLOR_TEXT : UiKit.COLOR_BAD);
		Component aetherLine = Component.translatable("voicesorcery.table.research.aether_line",
				recipe.aetherCost(), recipe.aetherHave());
		body.wrapped(aetherLine, recipe.aetherHave() >= recipe.aetherCost() ? UiKit.COLOR_TEXT : UiKit.COLOR_BAD);
		Component status;
		int statusColor;
		if (recipe.known()) {
			status = Component.translatable("voicesorcery.table.research.status_known");
			statusColor = UiKit.COLOR_INFO;
		} else if (recipe.canResearch()) {
			status = Component.translatable("voicesorcery.table.research.status_ready");
			statusColor = UiKit.COLOR_GOOD;
		} else {
			status = Component.translatable("voicesorcery.table.research.status_missing");
			statusColor = UiKit.COLOR_BAD;
		}
		body.wrapped(status, statusColor);

		Button research = Button.builder(Component.translatable("voicesorcery.table.research.research"), button ->
				screen.sendResearch(new ResearchC2S(recipe.wordId())))
				.bounds(0, 0, actionWidth, TableStyle.BUTTON_HEIGHT).build();
		research.active = recipe.canResearch();
		List<AbstractWidget> actions = List.of(research);
		int actionHeight = TableCardRow.actionColumnHeight(actions);
		int height = TableLayout.cardRowHeight(body.height(), actionHeight);
		return TableCardRow.create(0, 0, rowWidth, height, actionWidth, title, body::render, actions);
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

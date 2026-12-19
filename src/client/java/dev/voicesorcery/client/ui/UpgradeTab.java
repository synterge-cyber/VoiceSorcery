package dev.voicesorcery.client.ui;

import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.TableCards;
import dev.voicesorcery.client.ui.widgets.TableScrollArea;
import dev.voicesorcery.client.ui.widgets.TableTextWidget;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.network.TableUpgradeC2S;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Upgrade section: Adept's Wand requirements, deed status and upgrade action. */
public final class UpgradeTab extends TableTab {
	private @Nullable TableScrollArea scrollArea;
	private double scrollOffset;
	private boolean resetScrollOnBuild = true;

	public UpgradeTab(ArcaneTableScreen screen) {
		super(screen);
	}

	@Override
	String titleKey() {
		return "voicesorcery.table.tab.upgrade";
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
		if (sync == null || sync.blocked()) {
			return null;
		}
		Font font = screen.getFont();
		int cardWidth = TableLayout.scrollContentWidth(contentWidth);
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.GAP);

		content.addChild(TableTextWidget.wrapped(font,
				Component.translatable("voicesorcery.table.upgrade.intro"), innerWidth, UiKit.COLOR_TEXT, 3));
		content.addChild(TableTextWidget.singleLine(font,
				Component.translatable("voicesorcery.table.upgrade.requirements"), innerWidth, UiKit.COLOR_ACCENT));
		TableSyncS2C.UpgradeView upgrade = sync.upgrade();
		if (upgrade.alreadyAdept()) {
			content.addChild(TableTextWidget.singleLine(font,
					Component.translatable("voicesorcery.table.upgrade.already_adept"), innerWidth, UiKit.COLOR_GOOD));
		}
		Component rankLine = Component.translatable("voicesorcery.table.upgrade.rank1",
				Component.translatable(upgrade.hasRankOne()
						? "voicesorcery.table.upgrade.met"
						: "voicesorcery.table.upgrade.not_met"));
		content.addChild(TableTextWidget.singleLine(font, rankLine, innerWidth,
				upgrade.hasRankOne() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD));
		for (TableSyncS2C.MaterialView material : upgrade.materials()) {
			boolean met = material.have() >= material.need();
			Component line = Component.translatable("voicesorcery.table.upgrade.material_line",
					UiKit.itemName(material.itemId()), material.have(), material.need(),
					Component.translatable(met ? "voicesorcery.table.upgrade.met" : "voicesorcery.table.upgrade.not_met"));
			content.addChild(TableTextWidget.singleLine(font, line, innerWidth,
					met ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD));
		}
		FrameLayout spacer = new FrameLayout();
		spacer.setMinDimensions(innerWidth, 6);
		content.addChild(spacer);
		Component status = upgrade.canUpgrade()
				? Component.translatable("voicesorcery.table.upgrade.ready")
				: Component.translatable("voicesorcery.table.upgrade.not_ready");
		content.addChild(TableTextWidget.singleLine(font, status, innerWidth,
				upgrade.canUpgrade() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD));

		int buttonWidth = Math.min(190, innerWidth);
		Button upgradeButton = Button.builder(Component.translatable("voicesorcery.table.upgrade.action"),
				button -> screen.sendWandUpgrade(new dev.voicesorcery.network.WandUpgradeC2S(
						dev.voicesorcery.network.WandUpgradeC2S.Target.ADEPT)))
				.bounds(0, 0, buttonWidth, TableStyle.BUTTON_HEIGHT).build();
		upgradeButton.active = upgrade.canUpgrade();
		FrameLayout buttonRow = new FrameLayout();
		buttonRow.setMinDimensions(innerWidth, TableStyle.BUTTON_HEIGHT);
		buttonRow.addChild(upgradeButton, settings -> settings.alignHorizontallyRight());
		content.addChild(buttonRow);

		content.addChild(TableTextWidget.wrapped(font,
				Component.translatable("voicesorcery.table.upgrade.masters_intro"), innerWidth,
				UiKit.COLOR_TEXT, 3));
		if (upgrade.alreadyMasters()) {
			content.addChild(TableTextWidget.singleLine(font,
					Component.translatable("voicesorcery.table.upgrade.already_masters"), innerWidth,
					UiKit.COLOR_GOOD));
		}
		Component deedLine = Component.translatable("voicesorcery.table.upgrade.deed",
				Component.translatable(upgrade.hasDeed()
						? "voicesorcery.table.upgrade.met" : "voicesorcery.table.upgrade.not_met"));
		content.addChild(TableTextWidget.singleLine(font, deedLine, innerWidth,
				upgrade.hasDeed() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD));
		for (TableSyncS2C.MaterialView material : upgrade.mastersMaterials()) {
			boolean met = material.have() >= material.need();
			Component line = Component.translatable("voicesorcery.table.upgrade.material_line",
					UiKit.itemName(material.itemId()), material.have(), material.need(),
					Component.translatable(met ? "voicesorcery.table.upgrade.met"
							: "voicesorcery.table.upgrade.not_met"));
			content.addChild(TableTextWidget.singleLine(font, line, innerWidth,
					met ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD));
		}
		Component mastersStatus = upgrade.canUpgradeMasters()
				? Component.translatable("voicesorcery.table.upgrade.masters_ready")
				: Component.translatable("voicesorcery.table.upgrade.masters_not_ready");
		content.addChild(TableTextWidget.singleLine(font, mastersStatus, innerWidth,
				upgrade.canUpgradeMasters() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD));
		Button mastersButton = Button.builder(
				Component.translatable("voicesorcery.table.upgrade.masters_action"),
				button -> screen.sendWandUpgrade(new dev.voicesorcery.network.WandUpgradeC2S(
						dev.voicesorcery.network.WandUpgradeC2S.Target.MASTERS)))
				.bounds(0, 0, buttonWidth, TableStyle.BUTTON_HEIGHT).build();
		mastersButton.active = upgrade.canUpgradeMasters();
		FrameLayout mastersRow = new FrameLayout();
		mastersRow.setMinDimensions(innerWidth, TableStyle.BUTTON_HEIGHT);
		mastersRow.addChild(mastersButton, settings -> settings.alignHorizontallyRight());
		content.addChild(mastersRow);

		FrameLayout panel = TableCards.panel(content, cardWidth,
				Component.translatable("voicesorcery.table.tab.upgrade"));
		scrollArea = new TableScrollArea(Minecraft.getInstance(), panel, contentWidth, contentHeight);
		topLevelWidgets.add(scrollArea.container());
		return scrollArea.scrollLayout();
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

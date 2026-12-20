package dev.voicesorcery.client.ui;

import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.client.TableClientState;
import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.ConfirmationDialog;
import dev.voicesorcery.client.ui.widgets.TableCardWidget;
import dev.voicesorcery.client.ui.widgets.TableTextWidget;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.AdvancedForgeConfirmC2S;
import dev.voicesorcery.network.AdvancedForgeDraftC2S;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.network.ForgeConfirmC2S;
import dev.voicesorcery.network.ForgeDraftC2S;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.PageActionC2S;
import dev.voicesorcery.network.ResearchC2S;
import dev.voicesorcery.network.SpellArchitectCancelC2S;
import dev.voicesorcery.network.SpellArchitectGenerateC2S;
import dev.voicesorcery.network.SpellArchitectResultS2C;
import dev.voicesorcery.network.SpellArchitectStatusC2S;
import dev.voicesorcery.network.SpellArchitectStatusS2C;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.network.TableUpgradeC2S;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractContainerWidget;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.Nullable;

/**
 * Main Arcane Table screen: full-screen responsive shell with vanilla tab
 * navigation, fixed chrome, and clipped scrollable tab content. All
 * authoritative values come from TableSyncS2C and ForgePreviewS2C; the client
 * only renders them and sends requests.
 */
public final class ArcaneTableScreen extends Screen {
	private record FooterLine(Component text, int color) {
	}

	private TableSyncS2C sync;
	private TableTabInfo activeTab = TableTabInfo.FORGE;
	private final ForgeTab forgeTab;
	private final CodexTab codexTab;
	private final GrimoireTab grimoireTab;
	private final ResearchTab researchTab;
	private final UpgradeTab upgradeTab;
	private final GuideTab guideTab;
	private final AdvancedForgeTab advancedForgeTab;
	private @Nullable ConfirmationDialog dialog;
	private int dialogLeft;
	private int dialogTop;
	private int dialogWidth;
	private int dialogHeight;

	private TableLayout.Shell shell = TableLayout.shell(0, 0, false, false);
	private TableLayout.Rect contentRect = new TableLayout.Rect(0, 0, 0, 0);
	private boolean hasNotice;
	private @Nullable TabManager tabManager;
	private @Nullable TabNavigationBar tabNavigationBar;
	private @Nullable Button attuneButton;
	private @Nullable Button inscribeButton;
	private @Nullable TableTextWidget footerSummaryWidget;
	private @Nullable Button closeButton;
	private boolean rebuilding;

	public ArcaneTableScreen(@Nullable TableSyncS2C initialSync) {
		super(Component.translatable("voicesorcery.table.title"));
		this.forgeTab = new ForgeTab(this);
		this.codexTab = new CodexTab(this);
		this.grimoireTab = new GrimoireTab(this);
		this.researchTab = new ResearchTab(this);
		this.upgradeTab = new UpgradeTab(this);
		this.guideTab = new GuideTab(this);
		this.advancedForgeTab = new AdvancedForgeTab(this);
		TableSyncS2C resolved = initialSync != null ? initialSync : TableClientState.sync();
		setSyncInternal(resolved);
	}

	private void setSyncInternal(@Nullable TableSyncS2C payload) {
		this.sync = payload;
		forgeTab.onSync();
		codexTab.onSync();
		grimoireTab.onSync();
		researchTab.onSync();
		upgradeTab.onSync();
		guideTab.onSync();
		advancedForgeTab.onSync();
	}

	@Override
	protected void init() {
		TableSyncS2C latest = TableClientState.sync();
		if (latest != null && latest != sync) {
			setSyncInternal(latest);
		}
		rebuildTableWidgets();
	}

	/** Rebuilds all widgets without re-running Screen.init; used for tab switches and dialogs. */
	public void rebuildTableWidgets() {
		boolean previousRebuilding = rebuilding;
		rebuilding = true;
		try {
			TableTabInfo activeTabBefore = activeTab;
			TableTab activeBefore = activeTabObject();
			boolean restoreFilterFocus = activeBefore != null && activeBefore.isFilterSearchFocused();
			int filterCursor = restoreFilterFocus ? activeBefore.filterSearchCursor() : 0;
			boolean blocked = sync != null && sync.blocked();
			hasNotice = sync != null && !blocked && !sync.firstAttunementComplete();
			int purposeLines = 2;
			if (sync != null && !blocked) {
				Component purposeText = activeTabObject().purpose();
				int purposeWidth = Math.max(1, this.width - 2 * TableStyle.PAD);
				purposeLines = Math.max(1, Math.min(2,
						UiKit.wrappedLineCount(this.font, purposeText, purposeWidth)));
			}
			shell = TableLayout.shell(this.width, this.height, hasNotice, blocked, purposeLines);
			contentRect = shell.content();
			clearWidgets();
			tabManager = null;
			tabNavigationBar = null;
			attuneButton = null;
			inscribeButton = null;
			footerSummaryWidget = null;
			closeButton = null;
			for (TableTabInfo tab : TableTabInfo.values()) {
				tabObject(tab).resetContent();
			}
			if (dialog != null) {
				dialog.build(this);
				return;
			}
			buildChrome();
			if (sync == null || sync.blocked()) {
				addStateCard(sync == null);
				return;
			}
			for (TableTabInfo tab : TableTabInfo.values()) {
				tabObject(tab).prepareContent(contentRect.width(), contentRect.height());
			}
			TableTab active = activeTabObject();
			tabManager = new TabManager(this::addTableWidget, this::removeWidget, this::onTabSelected,
					selected -> {
					});
			tabNavigationBar = TabNavigationBar.builder(tabManager, Math.max(0, this.width))
					.addTabs(tabObjects())
					.build();
			addTableWidget(tabNavigationBar);
			tabNavigationBar.arrangeElements();
			tabManager.setTabArea(new ScreenRectangle(contentRect.x(), contentRect.y(),
					contentRect.width(), contentRect.height()));
			tabManager.setCurrentTab(active, false);
			updateChromeState();
			active.onActivated();
			if (restoreFilterFocus && activeTab == activeTabBefore) {
				active.restoreFilterSearchFocus(filterCursor);
			}
		} finally {
			rebuilding = previousRebuilding;
		}
	}

	/** Replaces a widget belonging to the active tab without rebuilding the screen. */
	public void replaceTabWidget(TableTab tab, AbstractWidget oldWidget, AbstractWidget newWidget) {
		if (rebuilding || tab == null || tab != activeTabObject() || newWidget == null) {
			return;
		}
		if (oldWidget != null && children().contains(oldWidget)) {
			removeWidget(oldWidget);
		}
		addRenderableWidget(newWidget);
	}

	private void buildChrome() {
		int screenWidth = Math.max(0, this.width);
		int headerBottom = shell.header().bottom() + shell.notice().height();
		HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, headerBottom, shell.footer().height());

		LinearLayout headerColumn = LinearLayout.vertical();
		boolean hasHeaderColumn = false;
		if (hasNotice && shell.notice().height() > 0) {
			LinearLayout noticeRow = buildNoticeRow(screenWidth, shell.notice().height());
			if (noticeRow != null) {
				headerColumn.addChild(noticeRow, settings -> settings
						.paddingTop(shell.tabBar().height())
						.paddingLeft(TableStyle.PAD)
						.paddingRight(TableStyle.PAD));
				hasHeaderColumn = true;
			}
		}
		headerColumn.arrangeElements();
		if (hasHeaderColumn) {
			layout.addToHeader(headerColumn);
		}

		LinearLayout footerRow = buildFooterRow(screenWidth);
		footerRow.arrangeElements();
		layout.addToFooter(footerRow, settings -> settings.alignHorizontallyCenter());
		layout.arrangeElements();

		if (attuneButton != null) {
			addTableWidget(attuneButton);
		}
		if (footerSummaryWidget != null) {
			addTableWidget(footerSummaryWidget);
		}
		if (inscribeButton != null) {
			addTableWidget(inscribeButton);
		}
		if (closeButton != null) {
			addTableWidget(closeButton);
		}
	}

	private @Nullable LinearLayout buildNoticeRow(int screenWidth, int noticeHeight) {
		int rowWidth = Math.max(0, screenWidth - 2 * TableStyle.PAD);
		int buttonWidth = Math.min(150, rowWidth);
		int textWidth = Math.max(0, rowWidth - buttonWidth - TableStyle.GAP);
		TableTextWidget noticeText = TableTextWidget.singleLine(this.font,
				Component.translatable("voicesorcery.table.not_attuned"), textWidth, UiKit.COLOR_WARNING);
		noticeText.setHeight(Math.max(TableStyle.LINE_HEIGHT, noticeHeight));
		attuneButton = Button.builder(Component.translatable("voicesorcery.table.first_attune"), button ->
				sendPageAction(new PageActionC2S(PageActionC2S.Action.FIRST_ATTUNE, null, "", "", "", false)))
				.bounds(0, 0, buttonWidth, TableStyle.BUTTON_HEIGHT).build();
		LinearLayout row = LinearLayout.horizontal().spacing(TableStyle.GAP);
		row.addChild(noticeText);
		row.addChild(attuneButton);
		row.arrangeElements();
		return row;
	}

	private LinearLayout buildFooterRow(int screenWidth) {
		int rowWidth = Math.max(0, screenWidth - 2 * TableStyle.PAD);
		boolean hasInscribe = sync != null && !sync.blocked();
		int closeWidth = Math.min(TableStyle.FOOTER_CLOSE_WIDTH, rowWidth);
		int remainingAfterClose = Math.max(0, rowWidth - closeWidth - TableStyle.GAP);
		int inscribeWidth = hasInscribe ? Math.min(TableStyle.FOOTER_INSCRIBE_WIDTH, remainingAfterClose) : 0;
		int summaryWidth = hasInscribe
				? Math.max(0, remainingAfterClose - inscribeWidth - TableStyle.GAP)
				: remainingAfterClose;
		FooterLine line = evaluateFooterLine();
		footerSummaryWidget = TableTextWidget.singleLine(this.font, line.text(), summaryWidth, line.color());
		footerSummaryWidget.setHeight(TableStyle.FOOTER_ROW_HEIGHT);
		closeButton = Button.builder(Component.translatable("voicesorcery.table.close"), button -> onClose())
				.bounds(0, 0, closeWidth, TableStyle.BUTTON_HEIGHT).build();
		if (hasInscribe) {
			inscribeButton = Button.builder(Component.translatable("voicesorcery.table.forge.inscribe"),
					button -> activeTabObject().inscribe())
					.bounds(0, 0, inscribeWidth, TableStyle.BUTTON_HEIGHT).build();
			boolean show = activeTab == TableTabInfo.FORGE || activeTab == TableTabInfo.ADVANCED;
			inscribeButton.visible = show;
			inscribeButton.active = show && activeTabObject().canInscribe();
		} else {
			inscribeButton = null;
		}
		LinearLayout row = LinearLayout.horizontal().spacing(TableStyle.GAP);
		row.addChild(footerSummaryWidget);
		if (inscribeButton != null) {
			row.addChild(inscribeButton);
		}
		row.addChild(closeButton);
		return row;
	}

	private FooterLine evaluateFooterLine() {
		if (sync != null) {
			Component resultLine = UiKit.resultLine(sync.result());
			if (resultLine != null) {
				return new FooterLine(resultLine, sync.result().success() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD);
			}
			Component summary = activeTabObject().footerSummary();
			if (summary != null) {
				return new FooterLine(summary, activeTabObject().footerSummaryColor());
			}
		}
		return new FooterLine(Component.translatable("voicesorcery.table.footer.hint"), UiKit.COLOR_MUTED);
	}

	private void updateChromeState() {
		FooterLine line = evaluateFooterLine();
		if (footerSummaryWidget != null) {
			footerSummaryWidget.setText(line.text());
			footerSummaryWidget.setColor(line.color());
		}
		if (inscribeButton != null) {
			boolean show = (activeTab == TableTabInfo.FORGE || activeTab == TableTabInfo.ADVANCED)
					&& sync != null && !sync.blocked();
			inscribeButton.visible = show;
			inscribeButton.active = show && activeTabObject().canInscribe();
		}
	}

	private void addStateCard(boolean loading) {
		if (contentRect.width() <= 0 || contentRect.height() <= 0) {
			return;
		}
		Component text = Component.translatable(loading ? "voicesorcery.table.loading" : "voicesorcery.table.blocked");
		int color = loading ? UiKit.COLOR_MUTED : UiKit.COLOR_BAD;
		TableCardWidget card = new TableCardWidget(contentRect.x(), contentRect.y(),
				contentRect.width(), contentRect.height(), text,
				(graphics, font, x, y, width, height) -> UiKit.drawWrappedBounded(graphics, font, text, x, y,
						width, height, color));
		addTableWidget(card);
	}

	private void onTabSelected(net.minecraft.client.gui.components.tabs.Tab selected) {
		if (!(selected instanceof TableTab tableTab)) {
			return;
		}
		TableTabInfo next = screenTabOf(tableTab);
		if (next == activeTab) {
			return;
		}
		TableTabInfo previous = activeTab;
		activeTab = next;
		if (rebuilding) {
			return;
		}
		if (previous != next) {
			tabObject(previous).onDeactivated();
		}
		tableTab.onActivated();
		updateChromeState();
	}

	private TableTab[] tabObjects() {
		return new TableTab[]{forgeTab, codexTab, grimoireTab, researchTab, upgradeTab, guideTab, advancedForgeTab};
	}

	private TableTab tabObject(TableTabInfo tab) {
		return switch (tab) {
			case FORGE -> forgeTab;
			case CODEX -> codexTab;
			case GRIMOIRE -> grimoireTab;
			case RESEARCH -> researchTab;
			case UPGRADE -> upgradeTab;
			case GUIDE -> guideTab;
			case ADVANCED -> advancedForgeTab;
		};
	}

	private TableTabInfo screenTabOf(TableTab tableTab) {
		for (TableTabInfo tab : TableTabInfo.values()) {
			if (tabObject(tab) == tableTab) {
				return tab;
			}
		}
		return activeTab;
	}

	private TableTab activeTabObject() {
		return tabObject(activeTab);
	}

	public TableSyncS2C sync() {
		return sync;
	}

	boolean hasNotice() {
		return hasNotice;
	}

	public <T extends GuiEventListener & Renderable & NarratableEntry> T addTableWidget(T widget) {
		return addRenderableWidget(widget);
	}

	public void focusWidget(GuiEventListener widget) {
		setInitialFocus(widget);
	}

	public void setDialogPanel(int left, int top, int width, int height) {
		dialogLeft = left;
		dialogTop = top;
		dialogWidth = width;
		dialogHeight = height;
	}

	public void showDialog(ConfirmationDialog nextDialog) {
		this.dialog = nextDialog;
		rebuildTableWidgets();
	}

	public void closeDialog() {
		this.dialog = null;
		rebuildTableWidgets();
	}

	public void openRecordPage(UUID pageId, String pageName) {
		if (pageId == null) {
			return;
		}
		if (minecraft != null) {
			minecraft.setScreen(new RecordIncantationScreen(this, pageId, pageName == null ? "" : pageName));
		}
	}

	public void onServerSync(TableSyncS2C payload) {
		if (payload == null) {
			return;
		}
		if (("forge".equals(payload.result().action()) || "reinscribe".equals(payload.result().action()))
				&& payload.result().success()
				&& !payload.result().pageId().isEmpty()) {
			UUID pageId = parseUuid(payload.result().pageId());
			if (pageId != null) {
				dialog = null;
				forgeTab.clearDraft();
				advancedForgeTab.clearDraft();
				setSyncInternal(payload);
				openRecordPage(pageId, payload.result().pageName());
				return;
			}
		}
		boolean changed = setSyncIfChanged(payload);
		if (changed) {
			setSyncInternal(payload);
		}
		rebuildTableWidgets();
	}

	private boolean setSyncIfChanged(TableSyncS2C payload) {
		return sync != payload;
	}

	public void onPreview(ForgePreviewS2C payload) {
		if (payload == null) {
			return;
		}
		forgeTab.applyPreview(payload);
	}

	void onForgePreviewChanged() {
		if (activeTab == TableTabInfo.FORGE) {
			updateChromeState();
		}
	}

	public void onAdvancedPreview(AdvancedForgePreviewS2C payload) {
		if (payload == null) {
			return;
		}
		advancedForgeTab.onAdvancedPreview(payload);
	}

	void onAdvancedPreviewChanged() {
		if (activeTab == TableTabInfo.ADVANCED) {
			updateChromeState();
		}
	}

	public void sendForgeDraft(ForgeDraftC2S payload) {
		send(payload);
	}

	public void sendForgeConfirm(ForgeConfirmC2S payload) {
		send(payload);
	}

	public void sendAdvancedForgeDraft(AdvancedForgeDraftC2S payload) {
		send(payload);
	}

	public void sendAdvancedForgeConfirm(AdvancedForgeConfirmC2S payload) {
		send(payload);
	}

	public void sendPageAction(PageActionC2S payload) {
		send(payload);
	}

	public void sendResearch(ResearchC2S payload) {
		send(payload);
	}

	public void sendUpgrade(TableUpgradeC2S payload) {
		send(payload);
	}

	public void sendWandUpgrade(dev.voicesorcery.network.WandUpgradeC2S payload) {
		send(payload);
	}

	public void sendSpellArchitectGenerate(SpellArchitectGenerateC2S payload) {
		send(payload);
	}

	public void sendSpellArchitectCancel(SpellArchitectCancelC2S payload) {
		send(payload);
	}

	public void sendSpellArchitectStatus(SpellArchitectStatusC2S payload) {
		send(payload);
	}

	public void onSpellArchitectStatus(SpellArchitectStatusS2C payload) {
		if (payload != null) {
			advancedForgeTab.onArchitectStatus(payload);
		}
	}

	public void onSpellArchitectResult(SpellArchitectResultS2C payload) {
		if (payload != null) {
			advancedForgeTab.onArchitectResult(payload);
		}
	}

	private void send(CustomPacketPayload payload) {
		try {
			ClientPlayNetworking.send(payload);
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not send table payload {}: {}", payload.type().id(),
					exception.getMessage());
		}
	}

	private static @Nullable UUID parseUuid(String raw) {
		try {
			return UUID.fromString(raw);
		} catch (RuntimeException exception) {
			return null;
		}
	}

	@Override
	public void onClose() {
		if (advancedForgeTab != null) {
			advancedForgeTab.onScreenClosed();
		}
		super.onClose();
	}

	@Override
	public void removed() {
		if (advancedForgeTab != null) {
			advancedForgeTab.onScreenClosed();
		}
		super.removed();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		UiKit.box(graphics, 0, 0, Math.max(0, this.width), Math.max(0, this.height), UiKit.COLOR_BG,
				UiKit.COLOR_BORDER);
		renderPurposeStrip(graphics);
		if (dialog != null) {
			graphics.fill(0, 0, this.width, this.height, 0x99000000);
		}
		super.render(graphics, mouseX, mouseY, delta);
	}

	private void renderPurposeStrip(GuiGraphics graphics) {
		TableLayout.Rect purpose = shell.purpose();
		if (sync == null || sync.blocked() || purpose.height() <= 0 || purpose.width() <= 0) {
			return;
		}
		Component text = activeTabObject().purpose();
		int x = purpose.x() + TableStyle.PAD;
		int width = Math.max(0, purpose.width() - 2 * TableStyle.PAD);
		int lines = Math.min(2, UiKit.wrappedLineCount(this.font, text, width));
		if (lines <= 0) {
			return;
		}
		int height = Math.min(purpose.height() - 1, lines * TableStyle.LINE_HEIGHT);
		UiKit.drawWrappedBounded(graphics, this.font, text, x, purpose.y() + 1, width,
				Math.max(TableStyle.LINE_HEIGHT, height), UiKit.COLOR_MUTED);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (dialog != null) {
			if (event.isEscape()) {
				closeDialog();
				return true;
			}
			return super.keyPressed(event);
		}
		if (event.hasControlDown() && event.key() == InputConstants.KEY_F) {
			if (activeTabObject().focusFilterSearch()) {
				return true;
			}
		}
		if (!isTextInputFocused() && event.key() == InputConstants.KEY_SLASH
				&& !event.hasControlDown() && !event.hasAltDown()) {
			if (activeTabObject().focusFilterSearch()) {
				return true;
			}
		}
		if (event.isEscape() && activeTabObject().clearFilterOnEscape()) {
			clearFocus();
			return true;
		}
		if (!isTextInputFocused()) {
			int key = event.key();
			if (key >= InputConstants.KEY_1 && key <= InputConstants.KEY_7) {
				TableTabInfo[] values = TableTabInfo.values();
				TableTabInfo next = values[key - InputConstants.KEY_1];
				if (next != activeTab) {
					TableTabInfo previous = activeTab;
					activeTab = next;
					tabObject(previous).onDeactivated();
					rebuildTableWidgets();
				}
				return true;
			}
			if (tabNavigationBar != null && tabNavigationBar.keyPressed(event)) {
				return true;
			}
		}
		return super.keyPressed(event);
	}

	private boolean isTextInputFocused() {
		GuiEventListener focused = getFocused();
		if (focused instanceof EditBox || focused instanceof MultiLineEditBox) {
			return true;
		}
		return focused instanceof AbstractContainerWidget container && container.getFocused() instanceof EditBox;
	}

}

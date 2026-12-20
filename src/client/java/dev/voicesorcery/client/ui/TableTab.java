package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.ForgePreviewS2C;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** One tab inside the Arcane Table screen. */
abstract class TableTab implements Tab {
	protected final ArcaneTableScreen screen;
	protected final TableTabInfo info;
	protected final List<AbstractWidget> topLevelWidgets = new ArrayList<>();

	protected TableTab(ArcaneTableScreen screen, TableTabInfo info) {
		this.screen = screen;
		this.info = java.util.Objects.requireNonNull(info, "info");
	}

	TableTabInfo info() {
		return info;
	}

	String titleKey() {
		return info.titleKey();
	}

	String descriptionKey() {
		return info.descriptionKey();
	}

	Component purpose() {
		return info.description();
	}

	/** Builds this tab's measured scroll content and top-level widgets. */
	@Nullable
	abstract Layout buildContent(int contentWidth, int contentHeight);

	void prepareContent(int contentWidth, int contentHeight) {
		topLevelWidgets.clear();
		buildContent(contentWidth, contentHeight);
	}

	void resetContent() {
		topLevelWidgets.clear();
	}

	/** Called when this tab becomes the active tab (including initial selection). */
	void onActivated() {
	}

	/** Called when another tab replaces this one. */
	void onDeactivated() {
	}

	void onSync() {
	}

	void onPreview(ForgePreviewS2C payload) {
	}

	boolean canInscribe() {
		return false;
	}

	void inscribe() {
	}

	List<AbstractWidget> footerActions() {
		return List.of();
	}

	@Nullable Component footerSummary() {
		return null;
	}

	int footerSummaryColor() {
		return UiKit.COLOR_MUTED;
	}

	boolean isFilterSearchFocused() {
		return false;
	}

	int filterSearchCursor() {
		return 0;
	}

	void restoreFilterSearchFocus(int cursor) {
	}

	boolean focusFilterSearch() {
		return false;
	}

	boolean clearFilterOnEscape() {
		return false;
	}

	@Override
	public Component getTabTitle() {
		return Component.translatable(titleKey());
	}

	@Override
	public Component getTabExtraNarration() {
		return Component.translatable("voicesorcery.table.tab.narration",
				info.title(), info.description());
	}

	@Override
	public void visitChildren(Consumer<AbstractWidget> consumer) {
		for (AbstractWidget widget : topLevelWidgets) {
			consumer.accept(widget);
		}
	}

	@Override
	public void doLayout(ScreenRectangle area) {
	}
}

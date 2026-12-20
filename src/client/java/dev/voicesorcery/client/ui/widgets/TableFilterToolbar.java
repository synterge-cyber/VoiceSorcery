package dev.voicesorcery.client.ui.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import dev.voicesorcery.client.ui.ArcaneTableScreen;
import dev.voicesorcery.client.ui.filter.TableFilter;
import dev.voicesorcery.client.ui.filter.TableFilterState;
import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;

import net.minecraft.client.gui.ComponentPath;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.navigation.FocusNavigationEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Pinned list-tab search/filter toolbar. The toolbar itself renders the panel
 * background and owns top-level child widgets (search field, single-select
 * filter cycles, result count, clear actions) laid out by pure
 * {@link TableLayout#filterToolbar(int, int, int, int)} geometry.
 */
public final class TableFilterToolbar extends AbstractWidget {
	public static final int FILTER_COUNT = 3;
	private static final int SEARCH_MAX_LENGTH = 64;

	private record FilterControl(CycleButtonWidget widget, String field, List<String> values) {
	}

	private final ArcaneTableScreen screen;
	private final TableFilterState state;
	private final TableFilter.Kind kind;
	private final EditBox searchField;
	private final Button clearSearch;
	private final Button filtersToggle;
	private final List<FilterControl> filterControls = new ArrayList<>();
	private final TableTextWidget resultCount;
	private final Button clearFilters;
	private final List<AbstractWidget> children;
	private final Runnable onChanged;
	private final Consumer<Boolean> onExpandedChanged;
	private boolean expanded;
	private boolean resultCountFits;
	private boolean updating;
	private int shown;
	private int total;

	public TableFilterToolbar(ArcaneTableScreen screen, TableFilter.Kind kind, TableFilterState state,
			List<String> formOptions, List<String> effectOptions, int shown, int total,
			boolean expanded, Runnable onChanged, Consumer<Boolean> onExpandedChanged) {
		super(0, 0, 0, 0, Component.translatable("voicesorcery.table.filter.bar"));
		this.screen = screen;
		this.kind = kind == null ? TableFilter.Kind.CODEX : kind;
		this.state = state == null ? new TableFilterState() : state;
		this.onChanged = onChanged == null ? () -> {
		} : onChanged;
		this.onExpandedChanged = onExpandedChanged == null ? value -> {
		} : onExpandedChanged;
		this.expanded = expanded;
		this.shown = Math.max(0, shown);
		this.total = Math.max(0, total);
		Font font = screen.getFont();

		this.searchField = new EditBox(font, 0, 0, 100, TableStyle.FIELD_HEIGHT,
				Component.translatable("voicesorcery.table.filter.search"));
		searchField.setMaxLength(SEARCH_MAX_LENGTH);
		searchField.setHint(Component.translatable("voicesorcery.table.filter.search_hint"));
		searchField.setValue(this.state.query());
		searchField.setResponder(value -> {
			if (updating) {
				return;
			}
			if (this.state.setQuery(value == null ? "" : value)) {
				onChanged.run();
			}
		});

		this.clearSearch = Button.builder(Component.translatable("voicesorcery.table.filter.clear_search"),
				button -> clearQuery())
				.bounds(0, 0, 18, TableStyle.BUTTON_HEIGHT).build();
		this.filtersToggle = Button.builder(toggleLabel(), button -> {
			this.expanded = !this.expanded;
			updateExpandedState();
			this.onExpandedChanged.accept(this.expanded);
		}).bounds(0, 0, 88, TableStyle.BUTTON_HEIGHT).build();

		List<String> allLabel = List.of(Component.translatable("voicesorcery.table.filter.all").getString());
		addFilterControl(font, "form", "voicesorcery.table.filter.form", formOptions, allLabel);
		addFilterControl(font, "effect", "voicesorcery.table.filter.effect", effectOptions, allLabel);
		if (this.kind == TableFilter.Kind.CODEX) {
			addOptionControl(font, "type", "voicesorcery.table.filter.type",
					List.of("classic", "graph"),
					List.of("voicesorcery.table.filter.type.classic", "voicesorcery.table.filter.type.graph"));
		} else {
			addOptionControl(font, "attunement", "voicesorcery.table.filter.attunement",
					List.of("attuned", "unattuned"),
					List.of("voicesorcery.table.filter.attuned", "voicesorcery.table.filter.unattuned"));
		}

		this.resultCount = TableTextWidget.singleLine(font, countText(this.shown, this.total), 100,
				UiKit.COLOR_MUTED);
		this.clearFilters = Button.builder(Component.translatable("voicesorcery.table.filter.clear_filters"),
				button -> clearAll()).bounds(0, 0, 96, TableStyle.BUTTON_HEIGHT).build();

		List<AbstractWidget> widgets = new ArrayList<>();
		widgets.add(searchField);
		widgets.add(clearSearch);
		widgets.add(filtersToggle);
		for (FilterControl control : filterControls) {
			widgets.add(control.widget());
		}
		widgets.add(resultCount);
		widgets.add(clearFilters);
		this.children = List.copyOf(widgets);
		syncControlsFromState();
		updateResults(this.shown, this.total);
	}

	public boolean isExpanded() {
		return expanded;
	}

	private int activeFilterCount() {
		int count = 0;
		if (!state.formTag().isEmpty()) {
			count++;
		}
		if (!state.effectTag().isEmpty()) {
			count++;
		}
		if (!state.modeFilter().isEmpty()) {
			count++;
		}
		return count;
	}

	private Component toggleLabel() {
		if (expanded) {
			return Component.translatable("voicesorcery.table.filter.toggle_hide");
		}
		int active = activeFilterCount();
		return active > 0
				? Component.translatable("voicesorcery.table.filter.toggle_show_count", active)
				: Component.translatable("voicesorcery.table.filter.toggle_show");
	}

	private void updateExpandedState() {
		for (FilterControl control : filterControls) {
			control.widget().visible = expanded;
			control.widget().active = expanded;
		}
		clearFilters.visible = expanded && state.isActive();
		clearFilters.active = state.isActive();
		clearSearch.active = !state.query().isEmpty();
		resultCount.visible = expanded || resultCountFits;
		filtersToggle.setMessage(toggleLabel());
	}

	private void addFilterControl(Font font, String field, String titleKey, @Nullable List<String> options,
			List<String> allLabel) {
		List<String> values = new ArrayList<>();
		List<String> labels = new ArrayList<>();
		values.add("");
		labels.addAll(allLabel);
		List<String> safeOptions = options == null ? List.of() : options;
		for (String option : safeOptions) {
			if (option == null || option.isBlank()) {
				continue;
			}
			values.add(option);
			labels.add(UiKit.wordName(UiKit.parseIdentifier(option)).getString());
		}
		CycleButtonWidget widget = new CycleButtonWidget(0, 0, 100, TableStyle.BUTTON_HEIGHT,
				Component.translatable(titleKey), values, labels, selectedFor(field), index -> {
					if (updating) {
						return;
					}
					String selected = values.get(Math.max(0, Math.min(values.size() - 1, index)));
					setField(field, selected);
				});
		filterControls.add(new FilterControl(widget, field, List.copyOf(values)));
	}

	private void addOptionControl(Font font, String field, String titleKey, List<String> options,
			List<String> labelKeys) {
		List<String> values = new ArrayList<>();
		List<String> labels = new ArrayList<>();
		values.add("");
		labels.add(Component.translatable("voicesorcery.table.filter.all").getString());
		for (int i = 0; i < options.size(); i++) {
			values.add(options.get(i));
			labels.add(Component.translatable(labelKeys.get(i)).getString());
		}
		CycleButtonWidget widget = new CycleButtonWidget(0, 0, 100, TableStyle.BUTTON_HEIGHT,
				Component.translatable(titleKey), values, labels, selectedFor(field), index -> {
					if (updating) {
						return;
					}
					String selected = values.get(Math.max(0, Math.min(values.size() - 1, index)));
					setField(field, selected);
				});
		filterControls.add(new FilterControl(widget, field, List.copyOf(values)));
	}

	private String selectedFor(String field) {
		return switch (field) {
			case "form" -> state.formTag();
			case "effect" -> state.effectTag();
			default -> state.modeFilter();
		};
	}

	private void setField(String field, String value) {
		boolean changed;
		switch (field) {
			case "form" -> changed = state.setFormTag(value);
			case "effect" -> changed = state.setEffectTag(value);
			default -> changed = state.setModeFilter(value);
		}
		if (changed) {
			onChanged.run();
		}
	}

	private static Component countText(int shown, int total) {
		return Component.translatable("voicesorcery.table.filter.count", shown, total);
	}

	public int heightForWidth(int width) {
		return TableLayout.filterToolbar(0, 0, width, filterControls.size(), expanded).toolbar().height();
	}

	public List<AbstractWidget> widgets() {
		return children;
	}

	public void applyLayout(TableLayout.FilterToolbarPlan plan) {
		setX(plan.toolbar().x());
		setY(plan.toolbar().y());
		setWidth(plan.toolbar().width());
		setHeight(plan.toolbar().height());

		place(searchField, plan.searchField());
		place(clearSearch, plan.searchClear());
		place(filtersToggle, plan.filtersToggle());
		for (int i = 0; i < filterControls.size(); i++) {
			place(filterControls.get(i).widget(), plan.filterCell(i));
		}
		place(resultCount, plan.resultCount());
		place(clearFilters, plan.clearFilters());
		resultCountFits = plan.resultCount().width() > 0;
		updateExpandedState();
	}

	public void setToolbarBounds(TableLayout.Rect bounds) {
		TableLayout.FilterToolbarPlan plan = TableLayout.filterToolbar(bounds.x(), bounds.y(),
				bounds.width(), filterControls.size(), expanded);
		applyLayout(plan);
	}

	private static void place(AbstractWidget widget, TableLayout.Rect rect) {
		widget.setX(rect.x());
		widget.setY(rect.y());
		widget.setWidth(rect.width());
		widget.setHeight(rect.height());
	}

	public void updateResults(int shownCount, int totalCount) {
		this.shown = Math.max(0, shownCount);
		this.total = Math.max(0, totalCount);
		resultCount.setText(countText(this.shown, this.total));
		updateExpandedState();
	}

	public void syncControlsFromState() {
		updating = true;
		try {
			if (!searchField.getValue().equals(state.query())) {
				searchField.setValue(state.query());
			}
			searchField.setCursorPosition(Math.min(searchField.getValue().length(),
					searchField.getCursorPosition()));
			for (FilterControl control : filterControls) {
				String selected = selectedFor(control.field());
				int index = control.values().indexOf(selected);
				if (index < 0) {
					index = 0;
				}
				control.widget().setIndex(index);
			}
		} finally {
			updating = false;
		}
		updateExpandedState();
	}

	public void clearQuery() {
		if (state.query().isEmpty()) {
			return;
		}
		updating = true;
		try {
			state.setQuery("");
			searchField.setValue("");
		} finally {
			updating = false;
		}
		updateResults(shown, total);
		onChanged.run();
	}

	public void clearAll() {
		boolean changed = state.clear();
		syncControlsFromState();
		if (changed) {
			onChanged.run();
		} else {
			updateResults(shown, total);
		}
	}

	public boolean focusSearch() {
		screen.focusWidget(searchField);
		searchField.setFocused(true);
		searchField.setCursorPosition(searchField.getValue().length());
		return true;
	}

	public boolean isSearchFocused() {
		return searchField.isFocused();
	}

	public int cursorPosition() {
		return searchField.getCursorPosition();
	}

	public void restoreSearchFocus(int cursor) {
		screen.focusWidget(searchField);
		searchField.setFocused(true);
		int clamped = Math.max(0, Math.min(searchField.getValue().length(), cursor));
		searchField.setCursorPosition(clamped);
	}

	public boolean handleEscape() {
		if (!searchField.isFocused()) {
			return false;
		}
		if (state.query().isEmpty()) {
			return false;
		}
		updating = true;
		try {
			state.setQuery("");
			searchField.setValue("");
		} finally {
			updating = false;
		}
		searchField.setFocused(false);
		updateResults(shown, total);
		onChanged.run();
		return true;
	}

	@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		UiKit.box(graphics, getX(), getY(), getWidth(), getHeight(),
				UiKit.COLOR_CARD, UiKit.COLOR_BORDER_MUTED);
	}

	@Override
	public boolean isMouseOver(double mouseX, double mouseY) {
		return false;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		return false;
	}

	@Override
	public @Nullable ComponentPath nextFocusPath(FocusNavigationEvent event) {
		return null;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}

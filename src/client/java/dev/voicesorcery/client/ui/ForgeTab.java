package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.DialStepper;
import dev.voicesorcery.client.ui.widgets.PreviewPanel;
import dev.voicesorcery.client.ui.widgets.TableCardWidget;
import dev.voicesorcery.client.ui.widgets.TableScrollArea;
import dev.voicesorcery.client.ui.widgets.TableTextWidget;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.client.ui.widgets.WordChip;
import dev.voicesorcery.network.ForgeConfirmC2S;
import dev.voicesorcery.network.ForgeDraftC2S;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.ModifierWord;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordCategory;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Forge tab: Word chips, dial steppers, name field, live server preview and Inscribe. */
public final class ForgeTab extends TableTab {
	private final Set<Identifier> known = new HashSet<>();
	private @Nullable Identifier selectedForm;
	private @Nullable Identifier selectedEffect;
	private final LinkedHashSet<Identifier> selectedModifiers = new LinkedHashSet<>();
	private int rangeLevel;
	private int sizeLevel;
	private String draftName = "";

	private int pendingRequestId = -1;
	private int nextRequestId = 1;
	private @Nullable ForgePreviewS2C preview;

	private final List<WordChip> formChips = new ArrayList<>();
	private final List<WordChip> effectChips = new ArrayList<>();
	private final List<WordChip> modifierChips = new ArrayList<>();
	private @Nullable DialStepper rangeStepper;
	private @Nullable DialStepper sizeStepper;
	private @Nullable EditBox nameBox;
	private @Nullable TableTextWidget wideNameLabel;
	private @Nullable TableTextWidget formSelectedWidget;
	private @Nullable TableTextWidget effectSelectedWidget;
	private @Nullable TableTextWidget modifierSelectedWidget;
	private @Nullable TableCardWidget previewCardWidget;

	private @Nullable TableScrollArea stackedScroll;
	private @Nullable TableScrollArea leftScroll;
	private @Nullable TableScrollArea previewScroll;
	private boolean stackedLayout;
	private @Nullable TableLayout.ForgeRegions layoutRegions;
	private double stackedScrollOffset;
	private double leftScrollOffset;
	private double previewScrollOffset;

	public ForgeTab(ArcaneTableScreen screen) {
		super(screen, TableTabInfo.FORGE);
	}

	@Override
	void onActivated() {
		requestPreview();
	}

	void clearDraft() {
		selectedForm = null;
		selectedEffect = null;
		selectedModifiers.clear();
		rangeLevel = 0;
		sizeLevel = 0;
		draftName = "";
		preview = null;
		pendingRequestId = -1;
	}

	@Override
	void onSync() {
		TableSyncS2C sync = screen.sync();
		known.clear();
		if (sync != null) {
			for (String word : sync.knownWords()) {
				Identifier id = UiKit.parseIdentifier(word);
				if (id != null) {
					known.add(id);
				}
			}
		}
		if (selectedForm != null && !known.contains(selectedForm)) {
			selectedForm = null;
		}
		if (selectedEffect != null && !known.contains(selectedEffect)) {
			selectedEffect = null;
		}
		selectedModifiers.removeIf(id -> !known.contains(id) || WordRegistry.modifier(id).isEmpty());
		normaliseDials(sync);
		preview = null;
		pendingRequestId = -1;
	}

	private void normaliseDials(@Nullable TableSyncS2C sync) {
		int minRange = sync == null ? 0 : sync.minRangeLevel();
		int maxRange = sync == null ? 2 : sync.maxRangeLevel();
		int minSize = sync == null ? 0 : sync.minSizeLevel();
		int maxSize = sync == null ? 2 : sync.maxSizeLevel();
		if (!rangeEnabled()) {
			rangeLevel = minRange;
		} else {
			rangeLevel = Math.max(minRange, Math.min(maxRange, rangeLevel));
		}
		if (!sizeEnabled()) {
			sizeLevel = minSize;
		} else {
			sizeLevel = Math.max(minSize, Math.min(maxSize, sizeLevel));
		}
	}

	private boolean rangeEnabled() {
		return selectedForm != null
				&& WordRegistry.form(selectedForm).map(FormWord::supportsRange).orElse(false);
	}

	private boolean sizeEnabled() {
		return selectedEffect != null
				&& selectedForm != null
				&& WordRegistry.form(selectedForm).map(FormWord::supportsSize).orElse(false);
	}

	private List<Word> wordsFor(WordCategory category) {
		List<Word> result = new ArrayList<>();
		if (category == WordCategory.FORM) {
			for (FormWord word : WordRegistry.forms()) {
				if (known.contains(word.id())) {
					result.add(word);
				}
			}
		} else if (category == WordCategory.EFFECT) {
			for (EffectWord word : WordRegistry.effects()) {
				if (known.contains(word.id())) {
					result.add(word);
				}
			}
		} else {
			for (ModifierWord word : WordRegistry.modifiers()) {
				if (known.contains(word.id())) {
					result.add(word);
				}
			}
		}
		result.addAll(TableDebugFixtures.extraWords(category));
		return result;
	}

	private int weightOf(Word word) {
		BalanceDefaults balance = BalanceDefaults.defaults();
		return balance.wordWeights().getOrDefault(word.id(), word.defaultWeight());
	}

	@Override
	Layout buildContent(int contentWidth, int contentHeight) {
		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked()) {
			return null;
		}
		captureScrollOffsets();
		leftScroll = null;
		previewScroll = null;
		stackedScroll = null;
		nameBox = null;
		wideNameLabel = null;
		formSelectedWidget = null;
		effectSelectedWidget = null;
		modifierSelectedWidget = null;
		rangeStepper = null;
		sizeStepper = null;
		previewCardWidget = null;
		formChips.clear();
		effectChips.clear();
		modifierChips.clear();
		layoutRegions = null;
		stackedLayout = false;

		Font font = screen.getFont();
		if (!sync.firstAttunementComplete()) {
			return buildLockedContent(font, contentWidth, contentHeight);
		}
		layoutRegions = TableLayout.forge(contentWidth, contentHeight, screen.hasNotice());
		return layoutRegions.stacked()
				? buildStacked(font, sync, contentWidth, contentHeight)
				: buildWide(font, sync, contentWidth, contentHeight);
	}

	private void captureScrollOffsets() {
		if (stackedScroll != null) {
			stackedScrollOffset = stackedScroll.scrollAmount();
		}
		if (leftScroll != null) {
			leftScrollOffset = leftScroll.scrollAmount();
		}
		if (previewScroll != null) {
			previewScrollOffset = previewScroll.scrollAmount();
		}
	}

	private Layout buildLockedContent(Font font, int contentWidth, int contentHeight) {
		stackedLayout = true;
		int innerWidth = TableLayout.scrollContentWidth(contentWidth);
		int textWidth = Math.max(0, innerWidth - 2 * TableStyle.CARD_PAD);
		TableTextWidget locked = TableTextWidget.wrapped(font,
				Component.translatable("voicesorcery.table.forge.locked"), textWidth, UiKit.COLOR_WARNING, 4);
		LinearLayout cardContent = LinearLayout.vertical();
		cardContent.addChild(locked);
		FrameLayout card = cardFrame(cardContent, innerWidth, Component.translatable("voicesorcery.table.forge.locked"));
		LinearLayout outer = LinearLayout.vertical();
		outer.addChild(card);
		stackedScroll = new TableScrollArea(Minecraft.getInstance(), outer, contentWidth, contentHeight);
		topLevelWidgets.add(stackedScroll.container());
		return stackedScroll.scrollLayout();
	}

	private Layout buildStacked(Font font, TableSyncS2C sync, int contentWidth, int contentHeight) {
		stackedLayout = true;
		int innerWidth = TableLayout.scrollContentWidth(contentWidth);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.SECTION_GAP);
		addStatusLines(content, font, innerWidth, sync);
		content.addChild(buildPickerCard(font, innerWidth));
		content.addChild(buildDialsCard(font, innerWidth, sync));
		content.addChild(buildNoteCard(font, innerWidth));
		content.addChild(buildNameSection(font, innerWidth));
		int previewHeight = Math.max(TableStyle.PREVIEW_MIN_HEIGHT,
				PreviewPanel.measureHeight(font, innerWidth, preview));
		content.addChild(buildPreviewCard(innerWidth, previewHeight));
		stackedScroll = new TableScrollArea(Minecraft.getInstance(), content, contentWidth, contentHeight);
		topLevelWidgets.add(stackedScroll.container());
		return stackedScroll.scrollLayout();
	}

	private Layout buildWide(Font font, TableSyncS2C sync, int contentWidth, int contentHeight) {
		TableLayout.ForgeRegions regions = layoutRegions;
		if (regions == null) {
			return null;
		}
		stackedLayout = false;
		int leftInner = TableLayout.scrollContentWidth(regions.left().width());
		LinearLayout leftContent = LinearLayout.vertical().spacing(TableStyle.SECTION_GAP);
		addStatusLines(leftContent, font, leftInner, sync);
		leftContent.addChild(buildPickerCard(font, leftInner));
		leftContent.addChild(buildDialsCard(font, leftInner, sync));
		leftContent.addChild(buildNoteCard(font, leftInner));
		leftScroll = new TableScrollArea(Minecraft.getInstance(), leftContent,
				regions.left().width(), regions.left().height());
		topLevelWidgets.add(leftScroll.container());

		int rightWidth = regions.right().width();
		wideNameLabel = TableTextWidget.singleLine(font,
				Component.translatable("voicesorcery.table.forge.name"), rightWidth, UiKit.COLOR_MUTED);
		topLevelWidgets.add(wideNameLabel);
		nameBox = createNameBox(rightWidth);
		topLevelWidgets.add(nameBox);

		int previewInner = TableLayout.scrollContentWidth(regions.previewViewport().width());
		int previewHeight = Math.max(regions.previewViewport().height(),
				Math.max(TableStyle.PREVIEW_MIN_HEIGHT, PreviewPanel.measureHeight(font, previewInner, preview)));
		LinearLayout previewContent = LinearLayout.vertical();
		previewContent.addChild(buildPreviewCard(previewInner, previewHeight));
		previewScroll = new TableScrollArea(Minecraft.getInstance(), previewContent,
				regions.previewViewport().width(), regions.previewViewport().height());
		topLevelWidgets.add(previewScroll.container());
		return leftScroll.scrollLayout();
	}

	private static void addStatusLines(LinearLayout content, Font font, int innerWidth, TableSyncS2C sync) {
		content.addChild(TableTextWidget.wrapped(font, UiKit.tableStatusLine(sync), innerWidth,
				UiKit.COLOR_TEXT, 2));
		content.addChild(TableTextWidget.wrapped(font, UiKit.tableCapsLine(sync), innerWidth,
				UiKit.COLOR_MUTED, 2));
	}

	private FrameLayout buildPickerCard(Font font, int cardWidth) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout pickerContent = LinearLayout.vertical().spacing(TableStyle.SECTION_GAP);
		for (WordCategory category : WordCategory.values()) {
			LinearLayout section = LinearLayout.vertical().spacing(TableStyle.GAP);
			section.addChild(TableTextWidget.singleLine(font,
					Component.translatable(categoryTranslationKey(category)), innerWidth, UiKit.COLOR_ACCENT));
			int detailWidth = Math.max(0, innerWidth - 6);
			TableTextWidget selectedSummary = TableTextWidget.wrapped(font,
					selectedSummaryText(category), detailWidth, selectedSummaryColor(category), 3);
			selectedSummary.setHeight(TableStyle.LINE_HEIGHT * 3);
			setSelectedSummaryWidget(category, selectedSummary);
			section.addChild(selectedSummary, settings -> settings.paddingLeft(6));
			List<Word> words = wordsFor(category);
			if (words.isEmpty()) {
				int placeholderWidth = Math.max(0, innerWidth - 6);
				TableTextWidget placeholder = TableTextWidget.singleLine(font,
						Component.translatable("voicesorcery.table.forge.none_known"), placeholderWidth,
						UiKit.COLOR_MUTED);
				section.addChild(placeholder, settings -> settings.paddingLeft(6));
			} else {
				TableLayout.GridPlan plan = TableLayout.grid(innerWidth, TableStyle.WORD_CELL_MIN_WIDTH,
						words.size(), TableStyle.GAP);
				GridLayout grid = new GridLayout();
				grid.columnSpacing(TableStyle.GAP).rowSpacing(TableStyle.GAP);
				int columns = Math.max(1, plan.columns());
				for (int index = 0; index < words.size(); index++) {
					Word word = words.get(index);
					boolean selected = switch (category) {
						case FORM -> word.id().equals(selectedForm);
						case EFFECT -> word.id().equals(selectedEffect);
						case MODIFIER -> selectedModifiers.contains(word.id());
					};
					WordChip chip = new WordChip(0, 0, Math.max(0, plan.cellWidth()), TableStyle.CHIP_HEIGHT,
							word, weightOf(word), selected, () -> toggleWord(category, word));
					grid.addChild(chip, index / columns, index % columns);
					chipsFor(category).add(chip);
				}
				grid.arrangeElements();
				section.addChild(grid);
			}
			section.arrangeElements();
			pickerContent.addChild(section);
		}
		return cardFrame(pickerContent, cardWidth, Component.translatable("voicesorcery.table.tab.forge"));
	}

	private static String categoryTranslationKey(WordCategory category) {
		return switch (category) {
			case FORM -> "voicesorcery.table.category.form";
			case EFFECT -> "voicesorcery.table.category.effect";
			case MODIFIER -> "voicesorcery.table.category.modifier";
		};
	}

	private @Nullable Identifier selectedWord(WordCategory category) {
		return switch (category) {
			case FORM -> selectedForm;
			case EFFECT -> selectedEffect;
			case MODIFIER -> selectedModifiers.stream().min(Comparator.naturalOrder()).orElse(null);
		};
	}

	private Component selectedSummaryText(WordCategory category) {
		Identifier wordId = selectedWord(category);
		if (wordId == null) {
			return Component.translatable("voicesorcery.table.forge.description_none");
		}
		Component description = Component.translatableWithFallback(
				"voicesorcery.word." + wordId.getPath() + ".description", "");
		return Component.translatable("voicesorcery.table.forge.word_description",
				UiKit.wordName(wordId), description);
	}

	private int selectedSummaryColor(WordCategory category) {
		return selectedWord(category) != null ? UiKit.COLOR_TEXT : UiKit.COLOR_MUTED;
	}

	private void setSelectedSummaryWidget(WordCategory category, @Nullable TableTextWidget widget) {
		switch (category) {
			case FORM -> formSelectedWidget = widget;
			case EFFECT -> effectSelectedWidget = widget;
			case MODIFIER -> modifierSelectedWidget = widget;
		}
	}

	private @Nullable TableTextWidget selectedSummaryWidget(WordCategory category) {
		return switch (category) {
			case FORM -> formSelectedWidget;
			case EFFECT -> effectSelectedWidget;
			case MODIFIER -> modifierSelectedWidget;
		};
	}

	private void refreshSelectedSummaries() {
		for (WordCategory category : WordCategory.values()) {
			TableTextWidget widget = selectedSummaryWidget(category);
			if (widget != null) {
				widget.setText(selectedSummaryText(category));
				widget.setColor(selectedSummaryColor(category));
			}
		}
	}

	private List<WordChip> chipsFor(WordCategory category) {
		return switch (category) {
			case FORM -> formChips;
			case EFFECT -> effectChips;
			case MODIFIER -> modifierChips;
		};
	}

	private void toggleWord(WordCategory category, Word word) {
		if (!known.contains(word.id())) {
			// Debug fixture entries are layout-only; real state/network behavior is unaffected.
			return;
		}
		switch (category) {
			case FORM -> selectedForm = selectedForm != null && selectedForm.equals(word.id()) ? null : word.id();
			case EFFECT -> selectedEffect = selectedEffect != null && selectedEffect.equals(word.id()) ? null
					: word.id();
			case MODIFIER -> {
				if (!selectedModifiers.remove(word.id())) {
					selectedModifiers.add(word.id());
				}
			}
		}
		normaliseDials(screen.sync());
		refreshChipSelection();
		refreshSelectedSummaries();
		refreshDialControls();
		requestPreview();
	}

	private void refreshChipSelection() {
		for (WordChip chip : formChips) {
			chip.setSelected(chip.wordId().equals(selectedForm));
		}
		for (WordChip chip : effectChips) {
			chip.setSelected(chip.wordId().equals(selectedEffect));
		}
		for (WordChip chip : modifierChips) {
			chip.setSelected(selectedModifiers.contains(chip.wordId()));
		}
	}

	private void refreshDialControls() {
		TableSyncS2C sync = screen.sync();
		if (sync == null) {
			return;
		}
		if (rangeStepper != null) {
			rangeStepper.configure(sync.minRangeLevel(), sync.maxRangeLevel(), rangeEnabled());
			rangeStepper.setDialValue(rangeEnabled() ? rangeLevel : sync.minRangeLevel());
		}
		if (sizeStepper != null) {
			sizeStepper.configure(sync.minSizeLevel(), sync.maxSizeLevel(), sizeEnabled());
			sizeStepper.setDialValue(sizeEnabled() ? sizeLevel : sync.minSizeLevel());
		}
	}

	private FrameLayout buildDialsCard(Font font, int cardWidth, TableSyncS2C sync) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		rangeLevel = clamp(rangeLevel, sync.minRangeLevel(), sync.maxRangeLevel());
		sizeLevel = clamp(sizeLevel, sync.minSizeLevel(), sync.maxSizeLevel());
		boolean stack = innerWidth < TableStyle.DIAL_MIN_WIDTH * 2 + TableStyle.GAP;
		LinearLayout dials = stack ? LinearLayout.vertical().spacing(TableStyle.GAP)
				: LinearLayout.horizontal().spacing(TableStyle.GAP);
		int rangeWidth = stack ? innerWidth : Math.max(0, (innerWidth - TableStyle.GAP) / 2);
		int sizeWidth = stack ? innerWidth : Math.max(0, innerWidth - rangeWidth - TableStyle.GAP);
		rangeStepper = new DialStepper(0, 0, rangeWidth, TableStyle.DIAL_HEIGHT,
				Component.translatable("voicesorcery.table.forge.range"),
				sync.minRangeLevel(), sync.maxRangeLevel(),
				rangeEnabled() ? rangeLevel : sync.minRangeLevel(), rangeEnabled(), value -> {
					rangeLevel = value;
					requestPreview();
				});
		sizeStepper = new DialStepper(0, 0, sizeWidth, TableStyle.DIAL_HEIGHT,
				Component.translatable("voicesorcery.table.forge.size"),
				sync.minSizeLevel(), sync.maxSizeLevel(),
				sizeEnabled() ? sizeLevel : sync.minSizeLevel(), sizeEnabled(), value -> {
					sizeLevel = value;
					requestPreview();
				});
		dials.addChild(rangeStepper);
		dials.addChild(sizeStepper);
		return cardFrame(dials, cardWidth, Component.translatable("voicesorcery.table.forge.range"));
	}

	private FrameLayout buildNoteCard(Font font, int cardWidth) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		TableTextWidget note = TableTextWidget.wrapped(font,
				Component.translatable("voicesorcery.table.forge.spoken_note"), innerWidth, UiKit.COLOR_MUTED, 3);
		LinearLayout content = LinearLayout.vertical();
		content.addChild(note);
		return cardFrame(content, cardWidth, note.text());
	}

	private LinearLayout buildNameSection(Font font, int innerWidth) {
		LinearLayout section = LinearLayout.vertical().spacing(TableStyle.NAME_GAP);
		section.addChild(TableTextWidget.singleLine(font,
				Component.translatable("voicesorcery.table.forge.name"), innerWidth, UiKit.COLOR_MUTED));
		nameBox = createNameBox(innerWidth);
		section.addChild(nameBox);
		section.arrangeElements();
		return section;
	}

	private EditBox createNameBox(int width) {
		EditBox box = new EditBox(screen.getFont(), 0, 0, Math.max(0, width), TableStyle.FIELD_HEIGHT,
				Component.translatable("voicesorcery.table.forge.name"));
		box.setMaxLength(32);
		box.setValue(draftName);
		box.setHint(Component.translatable("voicesorcery.table.forge.name_hint"));
		box.setResponder(value -> {
			draftName = value == null ? "" : value;
			requestPreview();
		});
		return box;
	}

	private FrameLayout cardFrame(LinearLayout content, int cardWidth, Component narration) {
		content.arrangeElements();
		int width = Math.max(0, cardWidth);
		int height = content.getHeight() + 2 * TableStyle.CARD_PAD;
		TableCardWidget background = new TableCardWidget(0, 0, width, height, narration,
				(graphics, font, x, y, w, h) -> {
				});
		FrameLayout frame = new FrameLayout();
		frame.setMinDimensions(width, height);
		frame.addChild(background);
		frame.addChild(content);
		frame.arrangeElements();
		return frame;
	}

	private TableCardWidget buildPreviewCard(int cardWidth, int cardHeight) {
		int width = Math.max(0, cardWidth);
		int height = Math.max(0, cardHeight);
		previewCardWidget = new TableCardWidget(0, 0, width, height,
				Component.translatable("voicesorcery.table.forge.preview"),
				(graphics, renderFont, x, y, w, h) -> PreviewPanel.renderContent(graphics, renderFont, x, y, w, h,
						preview));
		return previewCardWidget;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private Blueprint buildDraft() {
		List<Identifier> modifiers = selectedModifiers.stream().sorted(Comparator.naturalOrder()).toList();
		return Blueprint.forged(selectedForm, selectedEffect, modifiers, rangeLevel, sizeLevel);
	}

	void requestPreview() {
		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked() || !sync.firstAttunementComplete()) {
			return;
		}
		int requestId = nextRequestId++;
		pendingRequestId = requestId;
		preview = null;
		syncPreviewCardHeight();
		screen.onForgePreviewChanged();
		screen.sendForgeDraft(new ForgeDraftC2S(requestId, buildDraft(), draftName));
	}

	void applyPreview(ForgePreviewS2C payload) {
		if (payload == null || payload.requestId() != pendingRequestId) {
			return;
		}
		preview = payload;
		syncPreviewCardHeight();
		screen.onForgePreviewChanged();
	}

	@Override
	boolean canInscribe() {
		return preview != null && preview.canInscribe();
	}

	@Override
	void inscribe() {
		if (preview != null && preview.canInscribe()) {
			screen.sendForgeConfirm(new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE, buildDraft(), "", draftName));
		}
	}

	private void syncPreviewCardHeight() {
		if (previewCardWidget == null) {
			return;
		}
		Font font = screen.getFont();
		int width = previewCardWidget.getWidth();
		int measured = PreviewPanel.measureHeight(font, width, preview);
		if (stackedLayout) {
			int desired = Math.max(TableStyle.PREVIEW_MIN_HEIGHT, measured);
			previewCardWidget.setHeight(desired);
			if (stackedScroll != null) {
				stackedScroll.scrollLayout().arrangeElements();
			}
		} else {
			int viewportHeight = layoutRegions == null ? 0 : layoutRegions.previewViewport().height();
			int desired = Math.max(viewportHeight, Math.max(TableStyle.PREVIEW_MIN_HEIGHT, measured));
			previewCardWidget.setHeight(desired);
			if (previewScroll != null) {
				previewScroll.scrollLayout().arrangeElements();
			}
		}
	}

	@Override
	public void doLayout(ScreenRectangle area) {
		if (topLevelWidgets.isEmpty()) {
			return;
		}
		TableLayout.Rect content = new TableLayout.Rect(area.left(), area.top(), area.width(), area.height());
		if (stackedLayout) {
			if (stackedScroll != null) {
				stackedScroll.setBounds(content);
				stackedScroll.setScrollAmount(stackedScrollOffset);
			}
			return;
		}
		TableLayout.ForgeRegions regions = layoutRegions;
		if (regions == null) {
			return;
		}
		if (leftScroll != null) {
			TableLayout.Rect left = regions.left();
			leftScroll.setBounds(content.x() + left.x(), content.y() + left.y(), left.width(), left.height());
			leftScroll.setScrollAmount(leftScrollOffset);
		}
		if (wideNameLabel != null) {
			TableLayout.Rect right = regions.right();
			wideNameLabel.setPosition(content.x() + right.x(), content.y() + right.y());
		}
		if (nameBox != null) {
			TableLayout.Rect field = regions.nameField();
			nameBox.setPosition(content.x() + field.x(), content.y() + field.y());
		}
		if (previewScroll != null) {
			TableLayout.Rect viewport = regions.previewViewport();
			previewScroll.setBounds(content.x() + viewport.x(), content.y() + viewport.y(),
					viewport.width(), viewport.height());
			previewScroll.setScrollAmount(previewScrollOffset);
		}
	}

	@Override
	@Nullable Component footerSummary() {
		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked()) {
			return null;
		}
		if (!sync.firstAttunementComplete()) {
			return Component.translatable("voicesorcery.table.forge.locked");
		}
		if (preview == null) {
			return Component.translatable("voicesorcery.table.preview.loading");
		}
		if (!preview.previewAvailable()) {
			return Component.translatable("voicesorcery.table.preview.unavailable");
		}
		if (!preview.nameError().isEmpty()) {
			return UiKit.errorText(preview.nameError(), "");
		}
		if (!preview.errors().isEmpty()) {
			ForgePreviewS2C.PreviewError first = preview.errors().get(0);
			return UiKit.errorText(first.code(), first.detail());
		}
		if (!preview.affordable()) {
			return Component.translatable("voicesorcery.table.preview.not_affordable");
		}
		return Component.translatable("voicesorcery.table.preview.inscription_cost",
				preview.paperCost(), preview.inscriptionAetherCost(), preview.paperHave(), preview.aetherHave());
	}

	@Override
	int footerSummaryColor() {
		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked() || !sync.firstAttunementComplete()) {
			return UiKit.COLOR_WARNING;
		}
		if (preview == null || !preview.previewAvailable()) {
			return UiKit.COLOR_MUTED;
		}
		if (!preview.nameError().isEmpty() || !preview.errors().isEmpty() || !preview.affordable()) {
			return UiKit.COLOR_BAD;
		}
		return UiKit.COLOR_GOOD;
	}
}

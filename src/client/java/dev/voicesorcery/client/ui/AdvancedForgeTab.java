package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.AdvancedPreviewPanel;
import dev.voicesorcery.client.ui.widgets.CycleButtonWidget;
import dev.voicesorcery.client.ui.widgets.ParamStepperWidget;
import dev.voicesorcery.client.ui.widgets.TableCardWidget;
import dev.voicesorcery.client.ui.widgets.TableCards;
import dev.voicesorcery.client.ui.widgets.TableScrollArea;
import dev.voicesorcery.client.ui.widgets.TableTextWidget;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.AdvancedForgeConfirmC2S;
import dev.voicesorcery.network.AdvancedForgeDraftC2S;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.NodeCategory;
import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamSpec;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamType;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Seventh Arcane Table tab: Advanced Forge graph authoring with template
 * selection, typed parameter/port editors, share-code import/export, and the
 * full server-authoritative preview. All edits are local draft state only;
 * the server revalidates and signs every preview and inscription.
 */
public final class AdvancedForgeTab extends TableTab {
	private final AdvancedForgeState state = new AdvancedForgeState();
	private @Nullable TableScrollArea scrollArea;
	private double scrollOffset;
	private boolean resetScrollOnBuild = true;
	private @Nullable TableCardWidget previewCardWidget;
	private @Nullable EditBox nameBox;
	private @Nullable EditBox shareBox;
	private String shareInput = "";
	private @Nullable Component statusMessage;
	private boolean statusGood;

	private int addEmitterIndex;
	private int addEffectIndex;
	private int addShapeIndex;
	private int addTimingIndex;
	private int addTriggerIndex;
	private int addCostIndex;
	private String edgeParentId = "";
	private String edgePort = ProgramPort.ACTION.name();
	private String edgeChildId = "";

	public AdvancedForgeTab(ArcaneTableScreen screen) {
		super(screen);
	}

	@Override
	String titleKey() {
		return "voicesorcery.table.tab.advanced";
	}

	@Override
	void onSync() {
		state.invalidatePreview();
		scrollOffset = 0;
		resetScrollOnBuild = true;
	}

	@Override
	void onActivated() {
		requestPreview();
	}

	void clearDraft() {
		state.clearDraft();
		shareInput = "";
		statusMessage = null;
		statusGood = false;
		previewCardWidget = null;
		addEmitterIndex = 0;
		addEffectIndex = 0;
		addShapeIndex = 0;
		addTimingIndex = 0;
		addTriggerIndex = 0;
		addCostIndex = 0;
		edgeParentId = "";
		edgeChildId = "";
	}

	private boolean canAuthor() {
		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked() || !sync.firstAttunementComplete()) {
			return false;
		}
		String tier = sync.wandTier();
		return "adept".equals(tier) || "masters".equals(tier);
	}

	@Override
	Layout buildContent(int contentWidth, int contentHeight) {
		if (scrollArea != null && !resetScrollOnBuild) {
			scrollOffset = scrollArea.scrollAmount();
		}
		resetScrollOnBuild = false;
		scrollArea = null;
		previewCardWidget = null;
		nameBox = null;
		shareBox = null;
		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked()) {
			return null;
		}
		Font font = screen.getFont();
		if (!canAuthor()) {
			return buildLockedContent(font, contentWidth, contentHeight);
		}
		int cardWidth = TableLayout.scrollContentWidth(contentWidth);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.SECTION_GAP);
		content.addChild(buildTemplatesCard(font, cardWidth));
		content.addChild(buildNameCard(font, cardWidth));
		content.addChild(buildPreviewCard(cardWidth));
		for (ProgramNode node : state.draft().nodes()) {
			content.addChild(buildNodeCard(font, cardWidth, node));
		}
		content.addChild(buildAddNodeCard(font, cardWidth));
		content.addChild(buildEdgesCard(font, cardWidth));
		content.addChild(buildShareCard(font, cardWidth));
		if (statusMessage != null) {
			content.addChild(TableTextWidget.wrapped(font, statusMessage,
					Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD),
					statusGood ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD, 3));
		}
		scrollArea = new TableScrollArea(Minecraft.getInstance(), content, contentWidth, contentHeight);
		topLevelWidgets.add(scrollArea.container());
		return scrollArea.scrollLayout();
	}

	private Layout buildLockedContent(Font font, int contentWidth, int contentHeight) {
		int cardWidth = TableLayout.scrollContentWidth(contentWidth);
		int textWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		Component message = Component.translatable("voicesorcery.advanced.locked");
		TableTextWidget locked = TableTextWidget.wrapped(font, message, textWidth, UiKit.COLOR_WARNING, 4);
		LinearLayout cardContent = LinearLayout.vertical();
		cardContent.addChild(locked);
		FrameLayout card = TableCards.panel(cardContent, cardWidth,
				Component.translatable("voicesorcery.table.tab.advanced"));
		LinearLayout outer = LinearLayout.vertical();
		outer.addChild(card);
		scrollArea = new TableScrollArea(Minecraft.getInstance(), outer, contentWidth, contentHeight);
		topLevelWidgets.add(scrollArea.container());
		return scrollArea.scrollLayout();
	}

	private FrameLayout buildTemplatesCard(Font font, int cardWidth) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.GAP);
		content.addChild(TableTextWidget.wrapped(font,
				Component.translatable("voicesorcery.advanced.templates_hint"), innerWidth,
				UiKit.COLOR_MUTED, 2));
		List<SpellcraftTemplates.Template> templates = SpellcraftTemplates.all();
		TableLayout.GridPlan plan = TableLayout.grid(innerWidth, 116, templates.size(), TableStyle.GAP);
		int columns = Math.max(1, plan.columns());
		GridLayout grid = new GridLayout();
		grid.columnSpacing(TableStyle.GAP).rowSpacing(TableStyle.GAP);
		for (int index = 0; index < templates.size(); index++) {
			SpellcraftTemplates.Template template = templates.get(index);
			Component label = Component.translatableWithFallback(
					"voicesorcery.advanced.template." + template.id(), template.displayName());
			Button button = Button.builder(label, b -> selectTemplate(template.id()))
					.bounds(0, 0, Math.max(0, plan.cellWidth()), TableStyle.BUTTON_HEIGHT).build();
			grid.addChild(button, index / columns, index % columns);
		}
		grid.arrangeElements();
		content.addChild(grid);
		return TableCards.panel(content, cardWidth, Component.translatable("voicesorcery.advanced.templates_title"));
	}

	private void selectTemplate(String templateId) {
		if (state.selectTemplate(templateId)) {
			statusMessage = Component.translatable("voicesorcery.advanced.template_loaded");
			statusGood = true;
		} else {
			statusMessage = Component.translatable("voicesorcery.advanced.template_missing");
			statusGood = false;
		}
		shareInput = "";
		screen.rebuildTableWidgets();
	}

	private FrameLayout buildNameCard(Font font, int cardWidth) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.NAME_GAP);
		content.addChild(TableTextWidget.singleLine(font,
				Component.translatable("voicesorcery.table.forge.name_hint"), innerWidth, UiKit.COLOR_MUTED));
		EditBox box = new EditBox(font, 0, 0, innerWidth, TableStyle.FIELD_HEIGHT,
				Component.translatable("voicesorcery.table.forge.name"));
		box.setMaxLength(AdvancedForgeState.MAX_NAME);
		box.setValue(state.name());
		box.setHint(Component.translatable("voicesorcery.table.forge.name"));
		box.setResponder(value -> {
			state.setName(value == null ? "" : value);
			requestPreview();
		});
		nameBox = box;
		content.addChild(box);
		return TableCards.panel(content, cardWidth, Component.translatable("voicesorcery.table.forge.name"));
	}

	private TableCardWidget buildPreviewCard(int cardWidth) {
		AdvancedForgePreviewS2C preview = state.preview();
		int height = Math.max(TableStyle.PREVIEW_MIN_HEIGHT,
				AdvancedPreviewPanel.measureHeight(screen.getFont(), cardWidth, preview));
		previewCardWidget = new TableCardWidget(0, 0, cardWidth, height,
				Component.translatable("voicesorcery.advanced.preview"),
				(graphics, renderFont, x, y, w, h) -> AdvancedPreviewPanel.renderContent(graphics, renderFont,
						x, y, w, h, state.preview()));
		return previewCardWidget;
	}

	private FrameLayout buildNodeCard(Font font, int cardWidth, ProgramNode node) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout content = LinearLayout.vertical().spacing(2);
		boolean isEntry = node.id().equals(state.draft().entryId());
		Component header = Component.translatable(isEntry
				? "voicesorcery.advanced.node.header_entry"
				: "voicesorcery.advanced.node.header",
				node.id(), describeNode(node));
		content.addChild(TableTextWidget.singleLine(font, header, innerWidth, UiKit.COLOR_ACCENT));
		if (node instanceof EffectNode effect) {
			content.addChild(buildEffectSelector(innerWidth, effect));
			content.addChild(mutationSelectorFor(effect, innerWidth));
		}
		ProgramCapabilities.KindInfo info = ProgramCapabilities.info(node);
		if (info != null) {
			var params = ProgramCapabilities.params(node);
			for (ParamSpec spec : info.params().values()) {
				if (!params.containsKey(spec.name())) {
					continue;
				}
				content.addChild(buildParamEditor(innerWidth, node.id(), spec, params.get(spec.name())));
			}
		}
		GridLayout actions = new GridLayout();
		actions.columnSpacing(TableStyle.GAP).rowSpacing(TableStyle.GAP);
		int buttonWidth = Math.max(0, (innerWidth - TableStyle.GAP) / 2);
		Button duplicate = Button.builder(Component.translatable("voicesorcery.advanced.node.duplicate"),
				b -> duplicateNode(node.id()))
				.bounds(0, 0, buttonWidth, TableStyle.BUTTON_HEIGHT).build();
		Button remove = Button.builder(Component.translatable("voicesorcery.advanced.node.remove"),
				b -> removeNode(node.id()))
				.bounds(0, 0, buttonWidth, TableStyle.BUTTON_HEIGHT).build();
		remove.active = state.draft().nodes().size() > 1;
		Button setEntry = Button.builder(Component.translatable("voicesorcery.advanced.node.set_entry"),
				b -> setEntry(node.id()))
				.bounds(0, 0, buttonWidth, TableStyle.BUTTON_HEIGHT).build();
		setEntry.active = !isEntry;
		actions.addChild(duplicate, 0, 0);
		actions.addChild(remove, 0, 1);
		actions.addChild(setEntry, 1, 0);
		actions.arrangeElements();
		content.addChild(actions);
		return TableCards.panel(content, cardWidth, header);
	}

	private CycleButtonWidget buildEffectSelector(int innerWidth, EffectNode effect) {
		List<EffectWord> effects = WordRegistry.effects();
		List<String> effectValues = new ArrayList<>();
		List<String> effectLabels = new ArrayList<>();
		for (EffectWord word : effects) {
			effectValues.add(word.id().toString());
			effectLabels.add(UiKit.wordName(word.id()).getString());
		}
		Identifier currentEffect = effect.effect() == null ? WordRegistry.EMBER : effect.effect();
		return new CycleButtonWidget(0, 0, innerWidth, TableStyle.BUTTON_HEIGHT,
				Component.translatable("voicesorcery.advanced.effect_word"), effectValues, effectLabels,
				currentEffect.toString(), idx -> {
					Identifier nextEffect = UiKit.parseIdentifier(effectValues.get(idx));
					if (nextEffect != null) {
						changeEffectWord(effect.id(), nextEffect);
					}
				});
	}

	private void changeEffectWord(String nodeId, Identifier nextEffect) {
		ProgramNode node = state.draft().node(nodeId);
		if (!(node instanceof EffectNode current)) {
			return;
		}
		Identifier mutation = current.mutation();
		if (mutation != null && MutationRegistry.get(mutation)
				.map(def -> !def.primaryEffect().equals(nextEffect)).orElse(true)) {
			mutation = null;
		}
		commitEdit(state.draft().replaceNode(new EffectNode(current.id(), nextEffect, mutation,
				current.potency(), current.primary())));
	}

	private void changeMutation(String nodeId, @Nullable Identifier mutation) {
		ProgramNode node = state.draft().node(nodeId);
		if (!(node instanceof EffectNode current)) {
			return;
		}
		commitEdit(state.draft().replaceNode(new EffectNode(current.id(), current.effect(), mutation,
				current.potency(), current.primary())));
	}

	private CycleButtonWidget mutationSelectorFor(EffectNode effect, int innerWidth) {
		List<String> values = new ArrayList<>();
		List<String> labels = new ArrayList<>();
		values.add("");
		labels.add(Component.translatable("voicesorcery.advanced.none").getString());
		for (MutationRegistry.Definition definition : MutationRegistry.optionsFor(effect.effect())) {
			values.add(definition.id().toString());
			labels.add(UiKit.mutationName(definition.id()).getString());
		}
		String selected = effect.mutation() == null ? "" : effect.mutation().toString();
		return new CycleButtonWidget(0, 0, innerWidth, TableStyle.BUTTON_HEIGHT,
				Component.translatable("voicesorcery.advanced.effect_mutation"), values, labels, selected, idx -> {
					String raw = values.get(idx);
					changeMutation(effect.id(), raw.isEmpty() ? null : UiKit.parseIdentifier(raw));
				});
	}

	private TableTextWidget describeNodeText(Font font, int width, ProgramNode node) {
		return TableTextWidget.singleLine(font, Component.literal(describeNode(node)), width, UiKit.COLOR_TEXT);
	}

	private static String describeNode(ProgramNode node) {
		return switch (node) {
			case dev.voicesorcery.program.model.EmitterNode emitter -> emitter.kind().name();
			case dev.voicesorcery.program.model.ShapeNode shape -> shape.kind().name();
			case dev.voicesorcery.program.model.TimingNode timing -> timing.kind().name();
			case dev.voicesorcery.program.model.TriggerNode trigger -> trigger.kind().name();
			case dev.voicesorcery.program.model.CostNode cost -> cost.kind().name();
			case EffectNode effect -> (effect.effect() == null ? "effect" : effect.effect().getPath())
					+ (effect.mutation() == null ? "" : " + " + effect.mutation().getPath());
		};
	}

	private AbstractWidget buildParamEditor(int width, String nodeId, ParamSpec spec, Object value) {
		Component title = Component.translatableWithFallback("voicesorcery.advanced.param." + spec.name(),
				pretty(spec.name()));
		if (spec.type() == ParamType.BOOLEAN) {
			boolean current = value instanceof Boolean bool && bool;
			return new CycleButtonWidget(0, 0, width, TableStyle.BUTTON_HEIGHT, title,
					List.of("false", "true"),
					List.of(Component.translatable("voicesorcery.advanced.off").getString(),
							Component.translatable("voicesorcery.advanced.on").getString()),
					String.valueOf(current), idx -> commitEdit(state.draft().setParam(nodeId, spec.name(), idx == 1)));
		}
		if (spec.type() == ParamType.STRING) {
			Set<String> rawValues = new LinkedHashSet<>(List.of("aim", "self", "forward"));
			String current = value == null ? "aim" : String.valueOf(value);
			rawValues.add(current);
			List<String> values = new ArrayList<>(rawValues);
			return new CycleButtonWidget(0, 0, width, TableStyle.BUTTON_HEIGHT, title, values, values,
					current, idx -> commitEdit(state.draft().setParam(nodeId, spec.name(), values.get(idx))));
		}
		double number = value instanceof Number n ? n.doubleValue() : spec.defaultValue();
		boolean integer = spec.type() == ParamType.INTEGER;
		return new ParamStepperWidget(0, 0, width, TableStyle.BUTTON_HEIGHT, title, integer,
				spec.min(), spec.max(), number,
				next -> commitEdit(state.draft().setParam(nodeId, spec.name(),
						integer ? (Object) (int) Math.rint(next) : (Object) next)));
	}

	private void commitEdit(boolean changed) {
		if (changed) {
			state.markDraftEdited();
			statusMessage = null;
			statusGood = false;
		}
		screen.rebuildTableWidgets();
	}

	private void duplicateNode(String nodeId) {
		String copyId = state.draft().duplicateNode(nodeId);
		if (copyId != null) {
			state.markDraftEdited();
			statusMessage = Component.translatable("voicesorcery.advanced.node.duplicated", copyId);
			statusGood = true;
		} else {
			statusMessage = Component.translatable("voicesorcery.advanced.limit_reached");
			statusGood = false;
		}
		screen.rebuildTableWidgets();
	}

	private void removeNode(String nodeId) {
		if (state.draft().removeNode(nodeId)) {
			state.markDraftEdited();
			statusMessage = Component.translatable("voicesorcery.advanced.node.removed", nodeId);
			statusGood = true;
		} else {
			statusMessage = Component.translatable("voicesorcery.advanced.last_node");
			statusGood = false;
		}
		screen.rebuildTableWidgets();
	}

	private void setEntry(String nodeId) {
		commitEdit(state.draft().setEntry(nodeId));
	}

	private FrameLayout buildAddNodeCard(Font font, int cardWidth) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.GAP);
		content.addChild(TableTextWidget.singleLine(font,
				Component.translatable("voicesorcery.advanced.node.count",
						state.draft().nodes().size(), AdvancedForgeDraft.MAX_NODES),
				innerWidth, UiKit.COLOR_MUTED));
		List<EmitterKind> emitterKinds = List.of(EmitterKind.values());
		addPickerRow(content, innerWidth, Component.translatable("voicesorcery.advanced.add.emitter"),
				enumValues(emitterKinds), enumLabels(emitterKinds), addEmitterIndex, idx -> addEmitterIndex = idx,
				() -> addDefault(NodeCategory.EMITTER, emitterKinds.get(addEmitterIndex).name(), null, null));
		List<EffectWord> effects = WordRegistry.effects();
		List<String> effectValues = effects.stream().map(word -> word.id().toString()).toList();
		List<String> effectLabels = effects.stream().map(word -> UiKit.wordName(word.id()).getString()).toList();
		addEffectIndex = Math.max(0, Math.min(effects.size() - 1, addEffectIndex));
		addPickerRow(content, innerWidth, Component.translatable("voicesorcery.advanced.add.effect"),
				effectValues, effectLabels, addEffectIndex, idx -> addEffectIndex = idx,
				() -> addDefault(NodeCategory.EFFECT, "effect",
						UiKit.parseIdentifier(effectValues.get(addEffectIndex)), null));
		List<ShapeKind> shapeKinds = List.of(ShapeKind.values());
		addPickerRow(content, innerWidth, Component.translatable("voicesorcery.advanced.add.shape"),
				enumValues(shapeKinds), enumLabels(shapeKinds), addShapeIndex, idx -> addShapeIndex = idx,
				() -> addDefault(NodeCategory.SHAPE, shapeKinds.get(addShapeIndex).name(), null, null));
		List<TimingKind> timingKinds = List.of(TimingKind.values());
		addPickerRow(content, innerWidth, Component.translatable("voicesorcery.advanced.add.timing"),
				enumValues(timingKinds), enumLabels(timingKinds), addTimingIndex, idx -> addTimingIndex = idx,
				() -> addDefault(NodeCategory.TIMING, timingKinds.get(addTimingIndex).name(), null, null));
		List<TriggerKind> triggerKinds = List.of(TriggerKind.values());
		addPickerRow(content, innerWidth, Component.translatable("voicesorcery.advanced.add.trigger"),
				enumValues(triggerKinds), enumLabels(triggerKinds), addTriggerIndex, idx -> addTriggerIndex = idx,
				() -> addDefault(NodeCategory.TRIGGER, triggerKinds.get(addTriggerIndex).name(), null, null));
		List<CostKind> costKinds = List.of(CostKind.values());
		addPickerRow(content, innerWidth, Component.translatable("voicesorcery.advanced.add.cost"),
				enumValues(costKinds), enumLabels(costKinds), addCostIndex, idx -> addCostIndex = idx,
				() -> addDefault(NodeCategory.COST, costKinds.get(addCostIndex).name(), null, null));
		return TableCards.panel(content, cardWidth, Component.translatable("voicesorcery.advanced.nodes_title"));
	}

	private static List<String> enumValues(List<? extends Enum<?>> values) {
		return values.stream().map(Enum::name).toList();
	}

	private static List<String> enumLabels(List<? extends Enum<?>> values) {
		return values.stream().map(value -> pretty(value.name())).toList();
	}

	private void addPickerRow(LinearLayout content, int innerWidth, Component title,
			List<String> values, List<String> labels, int selectedIndex,
			java.util.function.IntConsumer onSelect, Runnable onAdd) {
		int addWidth = Math.min(64, Math.max(24, innerWidth / 4));
		int pickerWidth = Math.max(0, innerWidth - addWidth - TableStyle.GAP);
		CycleButtonWidget picker = new CycleButtonWidget(0, 0, pickerWidth, TableStyle.BUTTON_HEIGHT,
				title, values, labels, selectedIndex, onSelect);
		Button add = Button.builder(Component.translatable("voicesorcery.advanced.add"), b -> onAdd.run())
				.bounds(0, 0, addWidth, TableStyle.BUTTON_HEIGHT).build();
		LinearLayout row = LinearLayout.horizontal().spacing(TableStyle.GAP);
		row.addChild(picker);
		row.addChild(add);
		row.arrangeElements();
		content.addChild(row);
	}

	private void addDefault(NodeCategory category, String kind, @Nullable Identifier effect, @Nullable Identifier mutation) {
		String id = state.draft().addDefaultNode(category, kind, effect, mutation);
		if (id != null) {
			state.markDraftEdited();
			statusMessage = Component.translatable("voicesorcery.advanced.node.added", id);
			statusGood = true;
		} else {
			statusMessage = Component.translatable("voicesorcery.advanced.limit_reached");
			statusGood = false;
		}
		screen.rebuildTableWidgets();
	}

	private FrameLayout buildEdgesCard(Font font, int cardWidth) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.GAP);
		content.addChild(TableTextWidget.singleLine(font,
				Component.translatable("voicesorcery.advanced.edge.count",
						state.draft().edges().size(), AdvancedForgeDraft.MAX_EDGES),
				innerWidth, UiKit.COLOR_MUTED));
		List<ProgramNode> nodes = state.draft().nodes();
		List<String> nodeIds = nodes.stream().map(ProgramNode::id).toList();
		List<String> nodeLabels = nodeIds.stream().map(id -> id + " (" + describeNode(state.draft().node(id)) + ")").toList();
		if (!nodeIds.contains(edgeParentId)) {
			edgeParentId = nodeIds.isEmpty() ? "" : nodeIds.get(0);
		}
		if (!nodeIds.contains(edgeChildId)) {
			edgeChildId = nodeIds.isEmpty() ? "" : nodeIds.get(0);
		}
		List<String> ports = List.of(ProgramPort.values()).stream().map(Enum::name).toList();
		List<String> portLabels = List.of(ProgramPort.values()).stream().map(value -> pretty(value.name())).toList();
		content.addChild(new CycleButtonWidget(0, 0, innerWidth, TableStyle.BUTTON_HEIGHT,
				Component.translatable("voicesorcery.advanced.edge.parent"), nodeIds, nodeLabels,
				edgeParentId, idx -> edgeParentId = nodeIds.get(idx)));
		content.addChild(new CycleButtonWidget(0, 0, innerWidth, TableStyle.BUTTON_HEIGHT,
				Component.translatable("voicesorcery.advanced.edge.port"), ports, portLabels,
				edgePort, idx -> edgePort = ports.get(idx)));
		content.addChild(new CycleButtonWidget(0, 0, innerWidth, TableStyle.BUTTON_HEIGHT,
				Component.translatable("voicesorcery.advanced.edge.child"), nodeIds, nodeLabels,
				edgeChildId, idx -> edgeChildId = nodeIds.get(idx)));
		Button addEdge = Button.builder(Component.translatable("voicesorcery.advanced.edge.add"), b -> {
			boolean added = state.draft().addEdge(edgeParentId, ProgramPort.valueOf(edgePort), edgeChildId);
			if (added) {
				state.markDraftEdited();
				statusMessage = Component.translatable("voicesorcery.advanced.edge.added");
				statusGood = true;
			} else {
				statusMessage = Component.translatable("voicesorcery.advanced.edge.add_failed");
				statusGood = false;
			}
			screen.rebuildTableWidgets();
		}).bounds(0, 0, innerWidth, TableStyle.BUTTON_HEIGHT).build();
		addEdge.active = !nodeIds.isEmpty();
		content.addChild(addEdge);
		if (state.draft().edges().isEmpty()) {
			content.addChild(TableTextWidget.singleLine(font,
					Component.translatable("voicesorcery.advanced.edge.none"), innerWidth, UiKit.COLOR_MUTED));
		} else {
			int removeWidth = Math.min(64, Math.max(24, innerWidth / 4));
			int labelWidth = Math.max(0, innerWidth - removeWidth - TableStyle.GAP);
			for (ProgramEdge edge : state.draft().edges()) {
				Component label = Component.translatable("voicesorcery.advanced.edge.line",
						edge.from(), edge.port().name(), edge.to());
				TableTextWidget text = TableTextWidget.singleLine(font, label, labelWidth, UiKit.COLOR_TEXT);
				Button remove = Button.builder(Component.translatable("voicesorcery.advanced.edge.remove"), b -> {
					if (state.draft().removeEdge(edge)) {
						state.markDraftEdited();
						statusMessage = Component.translatable("voicesorcery.advanced.edge.removed");
						statusGood = true;
					}
					screen.rebuildTableWidgets();
				}).bounds(0, 0, removeWidth, TableStyle.BUTTON_HEIGHT).build();
				LinearLayout row = LinearLayout.horizontal().spacing(TableStyle.GAP);
				row.addChild(text);
				row.addChild(remove);
				row.arrangeElements();
				content.addChild(row);
			}
		}
		return TableCards.panel(content, cardWidth, Component.translatable("voicesorcery.advanced.edges_title"));
	}

	private FrameLayout buildShareCard(Font font, int cardWidth) {
		int innerWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.GAP);
		content.addChild(TableTextWidget.wrapped(font,
				Component.translatable("voicesorcery.advanced.share_hint"), innerWidth,
				UiKit.COLOR_MUTED, 2));
		EditBox box = new EditBox(font, 0, 0, innerWidth, TableStyle.FIELD_HEIGHT,
				Component.translatable("voicesorcery.advanced.share_field"));
		box.setMaxLength(dev.voicesorcery.program.SpellShareCode.MAX_CODE_CHARS);
		box.setValue(shareInput);
		box.setHint(Component.translatable("voicesorcery.advanced.share_field"));
		box.setResponder(value -> shareInput = value == null ? "" : value);
		shareBox = box;
		content.addChild(box);
		int half = Math.max(0, (innerWidth - TableStyle.GAP) / 2);
		Button importButton = Button.builder(Component.translatable("voicesorcery.advanced.share_import"), b -> {
			if (state.importDraft(shareInput)) {
				shareInput = "";
				statusMessage = Component.translatable("voicesorcery.advanced.share_imported");
				statusGood = true;
			} else {
				statusMessage = Component.translatable("voicesorcery.advanced.import_failed", state.importError());
				statusGood = false;
			}
			screen.rebuildTableWidgets();
		}).bounds(0, 0, half, TableStyle.BUTTON_HEIGHT).build();
		Button exportButton = Button.builder(Component.translatable("voicesorcery.advanced.share_export"), b -> {
			String code = state.exportCode();
			if (code.isEmpty()) {
				statusMessage = Component.translatable("voicesorcery.advanced.export_unavailable");
				statusGood = false;
			} else {
				Minecraft.getInstance().keyboardHandler.setClipboard(code);
				statusMessage = Component.translatable("voicesorcery.advanced.share_exported");
				statusGood = true;
			}
			screen.rebuildTableWidgets();
		}).bounds(0, 0, half, TableStyle.BUTTON_HEIGHT).build();
		LinearLayout row = LinearLayout.horizontal().spacing(TableStyle.GAP);
		row.addChild(importButton);
		row.addChild(exportButton);
		row.arrangeElements();
		content.addChild(row);
		return TableCards.panel(content, cardWidth, Component.translatable("voicesorcery.advanced.share_title"));
	}

	private static String pretty(String raw) {
		if (raw == null || raw.isEmpty()) {
			return "";
		}
		StringBuilder builder = new StringBuilder();
		for (String part : raw.split("_")) {
			if (part.isEmpty()) {
				continue;
			}
			if (!builder.isEmpty()) {
				builder.append(' ');
			}
			builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase(Locale.ROOT));
		}
		return builder.toString();
	}

	void requestPreview() {
		if (!canAuthor()) {
			return;
		}
		int requestId = state.beginPreviewRequest();
		syncPreviewCardHeight();
		screen.onAdvancedPreviewChanged();
		screen.sendAdvancedForgeDraft(new AdvancedForgeDraftC2S(requestId, state.name(),
				state.documentJsonForPreview()));
	}

	void onAdvancedPreview(AdvancedForgePreviewS2C payload) {
		if (!state.acceptPreview(payload)) {
			return;
		}
		syncPreviewCardHeight();
		screen.onAdvancedPreviewChanged();
	}

	private void syncPreviewCardHeight() {
		if (previewCardWidget == null) {
			return;
		}
		int measured = Math.max(TableStyle.PREVIEW_MIN_HEIGHT,
				AdvancedPreviewPanel.measureHeight(screen.getFont(), previewCardWidget.getWidth(), state.preview()));
		previewCardWidget.setHeight(measured);
		if (scrollArea != null) {
			scrollArea.scrollLayout().arrangeElements();
		}
	}

	@Override
	boolean canInscribe() {
		return canAuthor() && state.canInscribe();
	}

	@Override
	void inscribe() {
		AdvancedForgePreviewS2C preview = state.preview();
		if (preview == null || !canInscribe()) {
			return;
		}
		screen.sendAdvancedForgeConfirm(new AdvancedForgeConfirmC2S(preview.requestId(), state.name(),
				preview.canonicalDocumentJson(), preview.signature()));
	}

	@Override
	@Nullable Component footerSummary() {
		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked()) {
			return null;
		}
		if (!canAuthor()) {
			return Component.translatable("voicesorcery.advanced.locked");
		}
		AdvancedForgePreviewS2C preview = state.preview();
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
			return AdvancedPreviewPanel.errorText(preview.errors().get(0));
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
		if (sync == null || sync.blocked() || !canAuthor()) {
			return UiKit.COLOR_WARNING;
		}
		AdvancedForgePreviewS2C preview = state.preview();
		if (preview == null || !preview.previewAvailable()) {
			return UiKit.COLOR_MUTED;
		}
		if (!preview.nameError().isEmpty() || !preview.errors().isEmpty() || !preview.affordable()) {
			return UiKit.COLOR_BAD;
		}
		return UiKit.COLOR_GOOD;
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

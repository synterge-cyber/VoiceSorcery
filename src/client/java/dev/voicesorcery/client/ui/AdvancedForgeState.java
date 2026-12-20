package dev.voicesorcery.client.ui;

import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.recipe.SpellRecipeSelection;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Advanced Forge screen state: bounded draft graph, display name, import
 * status, Guided/Expert mode, guided recipe selection, and the latest
 * request-matched server preview. The client never computes inscription
 * authority; only the latest matching server response may enable Inscribe.
 */
public final class AdvancedForgeState {
	public static final int MAX_NAME = GuidedForgeState.MAX_NAME;

	public enum Mode {
		GUIDED,
		EXPERT
	}

	private final GuidedForgeState guided;
	private AdvancedForgeDraft draft;
	private String name;
	private Mode mode = Mode.GUIDED;
	private String lastGuidedCanonicalJson = "";
	private boolean guidedEdited;
	private boolean customGraphNotice;
	private int pendingRequestId = -1;
	private int nextRequestId = 1;
	private @Nullable AdvancedForgePreviewS2C preview;
	private String importError = "";
	private boolean lastImportSucceeded;

	public AdvancedForgeState() {
		this.guided = new GuidedForgeState();
		this.draft = AdvancedForgeDraft.fromProgram(guided.buildProgram());
		this.name = guided.name();
		this.lastGuidedCanonicalJson = draft.canonicalJsonOrEmpty();
	}

	public AdvancedForgeDraft draft() {
		return draft;
	}

	public String name() {
		return name;
	}

	public Mode mode() {
		return mode;
	}

	public boolean isGuidedMode() {
		return mode == Mode.GUIDED;
	}

	public boolean isExpertMode() {
		return mode == Mode.EXPERT;
	}

	public SpellRecipeSelection guidedSelection() {
		return guided.selection();
	}

	public SpellRecipe guidedRecipe() {
		return guided.recipe();
	}

	public GuidedForgeState guidedState() {
		return guided.copy();
	}

	public GuidedForgeState guided() {
		return guided.copy();
	}

	public String lastGuidedCanonicalJson() {
		return lastGuidedCanonicalJson;
	}

	public boolean guidedEdited() {
		return guidedEdited;
	}

	public boolean customGraphNotice() {
		return customGraphNotice;
	}

	public boolean hasCustomGraphNotice() {
		return customGraphNotice;
	}

	public void dismissCustomGraphNotice() {
		customGraphNotice = false;
	}

	/** True when the current draft no longer matches the last Guided-built graph. */
	public boolean isCustomGraph() {
		String canonical = draft.canonicalJsonOrEmpty();
		return canonical.isEmpty() || !canonical.equals(lastGuidedCanonicalJson);
	}

	/**
	 * Switches modes without silently rewriting custom graphs. Expert -> Guided
	 * succeeds only when the draft still equals the last Guided-built canonical
	 * graph; otherwise the tab stays in Expert and shows the custom-graph notice.
	 */
	public boolean setMode(@Nullable Mode next) {
		if (next == null || next == mode) {
			return true;
		}
		if (next == Mode.EXPERT) {
			mode = Mode.EXPERT;
			customGraphNotice = false;
			return true;
		}
		if (isCustomGraph()) {
			customGraphNotice = true;
			return false;
		}
		guided.setName(name);
		mode = Mode.GUIDED;
		customGraphNotice = false;
		return true;
	}

	public Mode toggleMode() {
		if (mode == Mode.GUIDED) {
			setMode(Mode.EXPERT);
		} else {
			setMode(Mode.GUIDED);
		}
		return mode;
	}

	public boolean requestGuidedMode() {
		return setMode(Mode.GUIDED);
	}

	public boolean switchToExpert() {
		return setMode(Mode.EXPERT);
	}

	public boolean switchToGuided() {
		return setMode(Mode.GUIDED);
	}

	public boolean selectGuidedRecipe(String recipeId) {
		if (!guided.selectRecipe(recipeId)) {
			return false;
		}
		name = guided.name();
		mode = Mode.GUIDED;
		customGraphNotice = false;
		rebuildGuidedDraft();
		return true;
	}

	/** Applies one Guided knob edit, rebuilding the draft and invalidating the preview. */
	public boolean setGuidedKnob(String knobId, @Nullable Object value) {
		SpellRecipeSelection before = guided.selection();
		if (!guided.setKnob(knobId, value)) {
			return false;
		}
		if (guided.selection().equals(before)) {
			return false;
		}
		mode = Mode.GUIDED;
		rebuildGuidedDraft();
		return true;
	}

	/**
	 * Phase 6 seam / trusted Guided selection loader: validates a recipe
	 * selection locally, updates Guided controls and name, builds the draft,
	 * and leaves the tab in Guided mode ready for a normal preview request.
	 */
	public boolean applyRecipeSelection(SpellRecipeSelection selection, @Nullable String newName) {
		if (!guided.applyRecipeSelection(selection, newName)) {
			return false;
		}
		name = guided.name();
		mode = Mode.GUIDED;
		customGraphNotice = false;
		rebuildGuidedDraft();
		return true;
	}

	public boolean applyRecipeSelection(SpellRecipeSelection selection) {
		return applyRecipeSelection(selection, null);
	}

	/**
	 * Explicitly discards a custom graph and rebuilds the last Guided recipe
	 * selection. Callers confirm with the user when edits would be lost.
	 */
	public boolean startOverInGuided() {
		SpellProgram program = guided.buildProgram();
		draft = AdvancedForgeDraft.fromProgram(program);
		lastGuidedCanonicalJson = draft.canonicalJsonOrEmpty();
		guided.setName(name);
		guidedEdited = false;
		customGraphNotice = false;
		mode = Mode.GUIDED;
		markDraftEdited();
		return true;
	}

	private void rebuildGuidedDraft() {
		SpellProgram program = guided.buildProgram();
		draft = AdvancedForgeDraft.fromProgram(program);
		lastGuidedCanonicalJson = draft.canonicalJsonOrEmpty();
		guidedEdited = true;
		customGraphNotice = false;
		markDraftEdited();
	}

	public String importError() {
		return importError;
	}

	public boolean lastImportSucceeded() {
		return lastImportSucceeded;
	}

	public @Nullable AdvancedForgePreviewS2C preview() {
		return preview;
	}

	public int pendingRequestId() {
		return pendingRequestId;
	}

	public boolean selectTemplate(String templateId) {
		SpellcraftTemplates.Template template = SpellcraftTemplates.find(templateId);
		if (template == null) {
			importError = "unknown_template";
			lastImportSucceeded = false;
			return false;
		}
		draft = AdvancedForgeDraft.fromProgram(template.build());
		name = defaultTemplateName(templateId);
		preview = null;
		pendingRequestId = -1;
		importError = "";
		lastImportSucceeded = true;
		mode = Mode.EXPERT;
		customGraphNotice = false;
		return true;
	}

	private static String defaultTemplateName(String templateId) {
		SpellcraftTemplates.Template template = SpellcraftTemplates.find(templateId);
		String candidate = template == null ? defaultName(templateId) : template.displayName();
		if (candidate == null || candidate.isBlank()) {
			candidate = "Spell";
		}
		return candidate.length() > MAX_NAME ? candidate.substring(0, MAX_NAME) : candidate;
	}

	private static String defaultName(String recipeId) {
		SpellRecipe recipe = SpellRecipeCatalog.find(recipeId);
		String candidate = recipe == null ? "Spell" : recipe.displayName();
		return candidate.length() > MAX_NAME ? candidate.substring(0, MAX_NAME) : candidate;
	}

	public void setName(String raw) {
		String cleaned = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "");
		name = cleaned.length() > MAX_NAME ? cleaned.substring(0, MAX_NAME) : cleaned;
		guided.setName(name);
	}

	public boolean importDraft(String raw) {
		AdvancedForgeDraft.ImportResult result = draft.importCodeOrJson(raw);
		if (!result.success()) {
			importError = result.error();
			lastImportSucceeded = false;
			return false;
		}
		importError = "";
		lastImportSucceeded = true;
		preview = null;
		pendingRequestId = -1;
		String canonical = draft.canonicalJsonOrEmpty();
		boolean matchesGuided = !canonical.isEmpty() && canonical.equals(lastGuidedCanonicalJson);
		if (matchesGuided) {
			// Imported graph came from the current recipe-backed Guided selection:
			// return to the existing Guided selection with deterministic local IDs.
			draft = AdvancedForgeDraft.fromProgram(guided.buildProgram());
			guided.setName(name);
			mode = Mode.GUIDED;
			customGraphNotice = false;
		} else {
			// Arbitrary share codes/JSON open as custom Expert graphs; never reverse-engineered.
			mode = Mode.EXPERT;
			customGraphNotice = false;
		}
		return true;
	}

	public void markDraftEdited() {
		importError = "";
		lastImportSucceeded = false;
		preview = null;
		pendingRequestId = -1;
		if (!isCustomGraph()) {
			customGraphNotice = false;
		}
	}

	public void invalidatePreview() {
		preview = null;
		pendingRequestId = -1;
	}

	public int beginPreviewRequest() {
		int requestId = nextRequestId++;
		pendingRequestId = requestId;
		preview = null;
		return requestId;
	}

	public boolean acceptPreview(@Nullable AdvancedForgePreviewS2C payload) {
		if (payload == null || payload.requestId() != pendingRequestId) {
			return false;
		}
		preview = payload;
		return true;
	}

	public String documentJsonForPreview() {
		return draft.snapshotJson();
	}

	/** Current validated share code only after a successful server preview. */
	public String exportCode() {
		if (preview == null || !preview.previewAvailable()) {
			return "";
		}
		return preview.shareCode();
	}

	public boolean canInscribe() {
		return preview != null && preview.previewAvailable() && preview.canInscribe();
	}

	public @Nullable AdvancedForgePreviewS2C.PreviewError firstError() {
		if (preview == null) {
			return null;
		}
		if (!preview.errors().isEmpty()) {
			return preview.errors().get(0);
		}
		return null;
	}

	public void clearDraft() {
		guided.selectRecipe(SpellRecipeCatalog.DEFAULT_RECIPE_ID);
		this.draft = AdvancedForgeDraft.fromProgram(guided.buildProgram());
		this.name = guided.name();
		this.mode = Mode.GUIDED;
		this.lastGuidedCanonicalJson = draft.canonicalJsonOrEmpty();
		this.guidedEdited = false;
		this.customGraphNotice = false;
		this.preview = null;
		this.pendingRequestId = -1;
		this.importError = "";
		this.lastImportSucceeded = false;
	}
}

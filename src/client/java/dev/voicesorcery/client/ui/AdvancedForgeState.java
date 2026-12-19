package dev.voicesorcery.client.ui;

import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.SpellcraftTemplates;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Advanced Forge screen state: bounded draft graph, display name, import
 * status, and the latest request-matched server preview. The client never
 * computes inscription authority; only the latest matching server response may
 * enable Inscribe.
 */
public final class AdvancedForgeState {
	public static final int MAX_NAME = 32;

	private AdvancedForgeDraft draft;
	private String name;
	private int pendingRequestId = -1;
	private int nextRequestId = 1;
	private @Nullable AdvancedForgePreviewS2C preview;
	private String importError = "";
	private boolean lastImportSucceeded;

	public AdvancedForgeState() {
		this.draft = AdvancedForgeDraft.starter();
		this.name = defaultTemplateName("starter_fire_dart");
	}

	public AdvancedForgeDraft draft() {
		return draft;
	}

	public String name() {
		return name;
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
		return true;
	}

	private static String defaultTemplateName(String templateId) {
		SpellcraftTemplates.Template template = SpellcraftTemplates.find(templateId);
		String candidate = template == null ? "Spell" : template.displayName();
		if (candidate == null || candidate.isBlank()) {
			candidate = "Spell";
		}
		return candidate.length() > MAX_NAME ? candidate.substring(0, MAX_NAME) : candidate;
	}

	public void setName(String raw) {
		String cleaned = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "");
		name = cleaned.length() > MAX_NAME ? cleaned.substring(0, MAX_NAME) : cleaned;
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
		return true;
	}

	public void markDraftEdited() {
		importError = "";
		lastImportSucceeded = false;
		preview = null;
		pendingRequestId = -1;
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
		this.draft = AdvancedForgeDraft.starter();
		this.name = defaultTemplateName("starter_fire_dart");
		this.preview = null;
		this.pendingRequestId = -1;
		this.importError = "";
		this.lastImportSucceeded = false;
	}
}

package dev.voicesorcery.client.ui;

import java.util.List;

import dev.voicesorcery.network.SpellArchitectGenerateC2S;
import dev.voicesorcery.network.SpellArchitectResultS2C;
import dev.voicesorcery.network.SpellArchitectResultS2C.CandidateView;
import dev.voicesorcery.network.SpellArchitectResultS2C.Status;
import dev.voicesorcery.network.SpellArchitectStatusS2C;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.recipe.SpellRecipeSelection;

import org.jetbrains.annotations.Nullable;

/**
 * Pure client-side state for the Describe-your-spell panel. Tracks server
 * status handshake, one in-flight request id, stale/duplicate result rejection,
 * candidate selection and self-healing availability from result statuses.
 * Contains no HTTP client, endpoint, or API key.
 */
public final class SpellArchitectClientState {
	public static final int MAX_PROMPT_CHARS = Math.min(SpellArchitectGenerateC2S.MAX_PROMPT_CHARS, 800);
	public static final String DETAIL_CANCELLED = "voicesorcery.spellcraft.detail.cancelled";

	private boolean statusKnown;
	private boolean enabled;
	private boolean reachable;
	private boolean experimental = true;
	private String statusDetailKey = "";
	private String prompt = "";
	private int nextRequestId = 1;
	private int activeRequestId = -1;
	private @Nullable Status lastStatus;
	private String lastMessageKey = "";
	private String lastDetailKey = "";
	private List<CandidateView> candidates = List.of();
	private int selectedCandidate = -1;

	public void applyStatus(@Nullable SpellArchitectStatusS2C payload) {
		if (payload == null) {
			return;
		}
		statusKnown = true;
		enabled = payload.enabled();
		reachable = payload.reachable();
		experimental = payload.experimental();
		statusDetailKey = payload.detailKey();
		if (!enabled) {
			activeRequestId = -1;
			lastStatus = null;
			lastMessageKey = "";
			lastDetailKey = "";
			candidates = List.of();
			selectedCandidate = -1;
		}
	}

	public boolean statusKnown() {
		return statusKnown;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public boolean isReachable() {
		return reachable;
	}

	public boolean experimental() {
		return experimental;
	}

	public String statusDetailKey() {
		return statusDetailKey;
	}

	public String prompt() {
		return prompt;
	}

	public void setPrompt(@Nullable String raw) {
		String value = raw == null ? "" : raw.replace("\r\n", "\n").replace('\r', '\n');
		StringBuilder cleaned = new StringBuilder(Math.min(value.length(), MAX_PROMPT_CHARS));
		for (int i = 0; i < value.length() && cleaned.length() < MAX_PROMPT_CHARS; i++) {
			char c = value.charAt(i);
			if (c == '\n' || c == '\t' || (c >= 0x20 && c != 0x7f)) {
				cleaned.append(c);
			}
		}
		prompt = cleaned.toString();
	}

	public boolean canGenerate() {
		return statusKnown && enabled && reachable && activeRequestId < 0 && !prompt.trim().isEmpty();
	}

	public boolean isWaiting() {
		return activeRequestId >= 0;
	}

	public int activeRequestId() {
		return activeRequestId;
	}

	/** Starts one request if ready; returns its request id, or -1 when not allowed. */
	public int beginGenerate(@Nullable String rawPrompt) {
		setPrompt(rawPrompt);
		if (!canGenerate()) {
			return -1;
		}
		int requestId = nextRequestId++;
		if (nextRequestId <= 0) {
			nextRequestId = 1;
		}
		activeRequestId = requestId;
		lastStatus = null;
		lastMessageKey = "";
		lastDetailKey = "";
		candidates = List.of();
		selectedCandidate = -1;
		return requestId;
	}

	public void cancelLocal() {
		if (activeRequestId < 0) {
			return;
		}
		activeRequestId = -1;
		lastStatus = Status.CANCELLED;
		lastMessageKey = Status.CANCELLED.messageKey();
		lastDetailKey = DETAIL_CANCELLED;
		candidates = List.of();
		selectedCandidate = -1;
	}

	public boolean acceptResult(@Nullable SpellArchitectResultS2C payload) {
		if (payload == null || activeRequestId < 0 || payload.requestId() != activeRequestId) {
			return false;
		}
		activeRequestId = -1;
		lastStatus = payload.status();
		lastMessageKey = safeMessageKey(payload.status(), payload.messageKey());
		lastDetailKey = payload.detailKey() == null ? "" : payload.detailKey();
		if (payload.status() == Status.SUCCESS) {
			if (enabled) {
				reachable = true;
			}
			if (payload.candidates().isEmpty()) {
				lastStatus = Status.INVALID;
				lastMessageKey = Status.INVALID.messageKey();
				candidates = List.of();
				selectedCandidate = -1;
			} else {
				candidates = payload.candidates();
				selectedCandidate = 0;
			}
		} else {
			candidates = List.of();
			selectedCandidate = -1;
			if (payload.status() == Status.UNAVAILABLE) {
				reachable = false;
			} else if (payload.status() == Status.SUCCESS) {
				reachable = true;
			}
		}
		return true;
	}

	private static String safeMessageKey(Status status, @Nullable String serverKey) {
		Status resolved = status == null ? Status.FAILED : status;
		if (serverKey != null && serverKey.startsWith("voicesorcery.spellcraft.") && serverKey.length() <= 160) {
			return serverKey;
		}
		return resolved.messageKey();
	}

	public @Nullable Status lastStatus() {
		return lastStatus;
	}

	public String lastMessageKey() {
		return lastMessageKey;
	}

	public String lastDetailKey() {
		return lastDetailKey;
	}

	public List<CandidateView> candidates() {
		return candidates;
	}

	public boolean hasCandidates() {
		return !candidates.isEmpty();
	}

	public int selectedCandidateIndex() {
		return selectedCandidate;
	}

	public @Nullable CandidateView selectedCandidate() {
		if (selectedCandidate < 0 || selectedCandidate >= candidates.size()) {
			return null;
		}
		return candidates.get(selectedCandidate);
	}

	public @Nullable CandidateView selectCandidate(int index) {
		if (index < 0 || index >= candidates.size()) {
			return null;
		}
		selectedCandidate = index;
		return candidates.get(index);
	}

	public void clear() {
		statusKnown = false;
		enabled = false;
		reachable = false;
		experimental = true;
		statusDetailKey = "";
		prompt = "";
		nextRequestId = 1;
		activeRequestId = -1;
		lastStatus = null;
		lastMessageKey = "";
		lastDetailKey = "";
		candidates = List.of();
		selectedCandidate = -1;
	}

	public static @Nullable SpellRecipeSelection selectionFor(@Nullable CandidateView candidate) {
		if (candidate == null) {
			return null;
		}
		SpellRecipeSelection raw = new SpellRecipeSelection(candidate.recipeId(), candidate.knobs());
		SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(raw);
		return result.success() ? result.selection() : null;
	}

	public static String candidateName(@Nullable CandidateView candidate) {
		if (candidate == null) {
			return "Spell";
		}
		if (candidate.name() != null && !candidate.name().isBlank()) {
			return candidate.name();
		}
		SpellRecipe recipe = SpellRecipeCatalog.find(candidate.recipeId());
		return recipe == null ? "Spell" : recipe.displayName();
	}

	public static String recipeTitle(String recipeId) {
		SpellRecipe recipe = SpellRecipeCatalog.find(recipeId);
		return recipe == null ? (recipeId == null || recipeId.isBlank() ? "Custom Spell" : recipeId)
				: recipe.displayName();
	}
}

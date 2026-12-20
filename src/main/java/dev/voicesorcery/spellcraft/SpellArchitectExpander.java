package dev.voicesorcery.spellcraft;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.recipe.SpellRecipeSelection;
import dev.voicesorcery.table.AdvancedPreviewEvaluator;

import org.jetbrains.annotations.Nullable;

/**
 * Pure recipe expander shared with Guided Forge: validates a model intent via
 * {@link SpellRecipeCatalog}, builds an ordinary schema-2 draft and evaluates
 * it with the same {@link AdvancedPreviewEvaluator} used by the normal
 * Advanced Forge preview handler. Model output never bypasses validation.
 */
public final class SpellArchitectExpander {
	public record RepairIssue(String code, String detail) {
		public RepairIssue {
			code = code == null ? "invalid" : truncate(code, 96);
			detail = detail == null ? "" : truncate(detail.replaceAll("[\\p{Cntrl}]", " ").trim(), 160);
		}

		public String format() {
			return code + (detail.isEmpty() ? "" : "(" + detail + ")");
		}

		private static String truncate(String text, int max) {
			return text.length() > max ? text.substring(0, max) : text;
		}
	}

	public record ExpansionResult(
			boolean success,
			SpellRecipeSelection selection,
			String name,
			SpellProgram program,
			AdvancedForgePreviewS2C preview,
			List<RepairIssue> issues,
			String limitSummary
	) {
		public ExpansionResult {
			selection = selection == null ? SpellRecipeSelection.empty("") : selection;
			name = name == null ? "" : name;
			preview = preview;
			issues = issues == null ? List.of() : List.copyOf(issues);
			limitSummary = limitSummary == null ? "" : limitSummary;
		}

		public static ExpansionResult failure(List<RepairIssue> issues, String limitSummary,
				@Nullable SpellRecipeSelection selection, String name) {
			return new ExpansionResult(false, selection, name, null, null, issues, limitSummary);
		}

		public List<String> errorStrings() {
			List<String> result = new ArrayList<>();
			for (RepairIssue issue : issues) {
				result.add(issue.format());
			}
			return List.copyOf(result);
		}
	}

	private SpellArchitectExpander() {
	}

	public static ExpansionResult expand(@Nullable SpellArchitectIntent intent,
			@Nullable SpellArchitectPlayerSnapshot snapshot) {
		if (intent == null) {
			return ExpansionResult.failure(List.of(new RepairIssue("intent:missing", "no candidate intent")),
					"", SpellRecipeSelection.empty(""), "");
		}
		if (snapshot == null) {
			return ExpansionResult.failure(List.of(new RepairIssue("snapshot:missing", "no player snapshot")),
					"", SpellRecipeSelection.empty(intent.recipeId()), "");
		}
		String baseLimits = snapshot.limitSummary();
		SpellRecipeSelection requested = new SpellRecipeSelection(intent.recipeId(), intent.knobs());
		SpellRecipeCatalog.BuildResult build = SpellRecipeCatalog.build(requested);
		if (!build.success()) {
			List<RepairIssue> issues = new ArrayList<>();
			for (SpellRecipeCatalog.FieldError error : build.errors()) {
				String field = error.field() == null || error.field().isBlank() ? "recipe" : error.field();
				issues.add(new RepairIssue(field + ":" + error.code(), error.detail()));
			}
			if (issues.isEmpty()) {
				issues.add(new RepairIssue("recipe:build_failed", "invalid recipe or knob selection"));
			}
			return ExpansionResult.failure(issues, baseLimits, requested, intent.name());
		}
		SpellRecipe recipe = build.recipe();
		SpellRecipeSelection selection = build.selection();
		SpellProgram program = build.program();
		if (recipe == null || selection == null || program == null) {
			return ExpansionResult.failure(List.of(new RepairIssue("recipe:build_failed", "missing recipe output")),
					baseLimits, requested, intent.name());
		}
		String canonical = SpellProgramCodec.encodeCanonical(program);
		String proposedName = SpellArchitectPlayerSnapshot.sanitizeName(intent.name());
		String proposedError = snapshot.nameError(proposedName);
		String finalName;
		if (proposedName.isEmpty() || proposedError != null) {
			finalName = fallbackName(recipe);
		} else {
			finalName = proposedName;
		}
		String fallbackError = snapshot.nameError(finalName);
		AdvancedForgePreviewS2C preview = AdvancedPreviewEvaluator.evaluate(new AdvancedPreviewEvaluator.Input(
				0,
				canonical,
				snapshot.heldTier(),
				snapshot.knownWords(),
				snapshot.knownSignatures(),
				snapshot.profile(),
				snapshot.config(),
				snapshot.sessionValid(),
				snapshot.progressBlocked(),
				snapshot.firstAttunementComplete(),
				fallbackError == null ? "" : fallbackError,
				snapshot.paperHave(),
				snapshot.aetherHave(),
				snapshot.casterMaxHealth(),
				snapshot.availableHealth()
		));
		if (!preview.previewAvailable() || !preview.errors().isEmpty()) {
			List<RepairIssue> issues = new ArrayList<>();
			for (AdvancedForgePreviewS2C.PreviewError error : preview.errors()) {
				issues.add(new RepairIssue("preview:" + error.code(), error.detail()));
			}
			if (issues.isEmpty()) {
				issues.add(new RepairIssue("preview:unavailable", "preview did not validate"));
			}
			String limits = baseLimits
					+ ", complexity=" + preview.complexityUsed() + "/" + preview.complexityLimit()
					+ ", power=" + preview.powerUsed() + "/" + preview.powerLimit()
					+ ", weight=" + preview.weight()
					+ ", requiredTier=" + preview.requiredTier()
					+ ", heldTier=" + preview.heldTier();
			if (!preview.missingWords().isEmpty()) {
				limits += ", missingWords=" + String.join(",", preview.missingWords());
			}
			return ExpansionResult.failure(issues, limits, selection, finalName);
		}
		return new ExpansionResult(true, selection, finalName, program, preview, List.of(), baseLimits);
	}


	/** Validates a model-proposed VS2 document/share-code directly through the shared preview evaluator. */
	public static ExpansionResult expandDocument(@Nullable SpellArchitectIntent intent,
			@Nullable SpellArchitectPlayerSnapshot snapshot) {
		if (intent == null) {
			return ExpansionResult.failure(List.of(new RepairIssue("intent:missing", "no candidate intent")),
					"", SpellRecipeSelection.empty(""), "");
		}
		if (snapshot == null) {
			return ExpansionResult.failure(List.of(new RepairIssue("snapshot:missing", "no player snapshot")),
					"", SpellRecipeSelection.empty(""), "");
		}
		String raw = intent.documentJson() == null ? "" : intent.documentJson().trim();
		String proposedName = SpellArchitectPlayerSnapshot.sanitizeName(intent.name());
		String proposedError = snapshot.nameError(proposedName);
		String finalName;
		if (proposedName.isEmpty() || proposedError != null) {
			String fallback = SpellArchitectPlayerSnapshot.sanitizeName("Custom Spell");
			finalName = snapshot.nameError(fallback) == null ? fallback : "Spell";
		} else {
			finalName = proposedName;
		}
		String fallbackError = snapshot.nameError(finalName);
		AdvancedForgePreviewS2C preview = AdvancedPreviewEvaluator.evaluate(new AdvancedPreviewEvaluator.Input(
				0,
				raw,
				snapshot.heldTier(),
				snapshot.knownWords(),
				snapshot.knownSignatures(),
				snapshot.profile(),
				snapshot.config(),
				snapshot.sessionValid(),
				snapshot.progressBlocked(),
				snapshot.firstAttunementComplete(),
				fallbackError == null ? "" : fallbackError,
				snapshot.paperHave(),
				snapshot.aetherHave(),
				snapshot.casterMaxHealth(),
				snapshot.availableHealth()
		));
		if (!preview.previewAvailable() || !preview.errors().isEmpty()) {
			List<RepairIssue> issues = new ArrayList<>();
			for (AdvancedForgePreviewS2C.PreviewError error : preview.errors()) {
				issues.add(new RepairIssue("preview:" + error.code(), error.detail()));
			}
			if (issues.isEmpty()) {
				issues.add(new RepairIssue("preview:unavailable", "preview did not validate"));
			}
			String limits = snapshot.limitSummary()
					+ ", complexity=" + preview.complexityUsed() + "/" + preview.complexityLimit()
					+ ", power=" + preview.powerUsed() + "/" + preview.powerLimit()
					+ ", weight=" + preview.weight()
					+ ", requiredTier=" + preview.requiredTier()
					+ ", heldTier=" + preview.heldTier();
			return ExpansionResult.failure(issues, limits, SpellRecipeSelection.empty(""), finalName);
		}
		SpellProgram program = null;
		try {
			String canonical = preview.canonicalDocumentJson();
			if (canonical != null && !canonical.isBlank()) {
				program = SpellProgramCodec.decode(canonical);
			}
		} catch (RuntimeException ignored) {
		}
		return new ExpansionResult(true, SpellRecipeSelection.empty(""), finalName, program, preview, List.of(),
				snapshot.limitSummary());
	}

	public static String fallbackName(SpellRecipe recipe) {
		String candidate = recipe == null ? "Spell" : recipe.displayName();
		if (candidate == null || candidate.isBlank()) {
			candidate = "Spell";
		}
		candidate = SpellArchitectPlayerSnapshot.sanitizeName(candidate);
		if (candidate.isBlank()) {
			candidate = "Spell";
		}
		return candidate.length() > SpellArchitectPlayerSnapshot.MAX_NAME_CHARS
				? candidate.substring(0, SpellArchitectPlayerSnapshot.MAX_NAME_CHARS) : candidate;
	}
}

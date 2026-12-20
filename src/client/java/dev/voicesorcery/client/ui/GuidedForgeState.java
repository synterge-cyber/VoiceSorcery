package dev.voicesorcery.client.ui;

import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.recipe.RecipeKnobSpec;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.recipe.SpellRecipeSelection;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Guided Forge controller: stores a validated recipe selection and spell
 * name and deterministically builds an ordinary schema-2 program through the
 * recipe catalog. No client widgets, screens, or server preview authority live
 * here; the Advanced Forge tab pairs this with {@link AdvancedForgeState}.
 */
public final class GuidedForgeState {
	public static final int MAX_NAME = 32;

	private SpellRecipeSelection selection;
	private String name;
	private String lastError = "";

	public GuidedForgeState() {
		this(SpellRecipeCatalog.DEFAULT_RECIPE_ID);
	}

	public GuidedForgeState(String recipeId) {
		this.selection = SpellRecipeSelection.empty(recipeId);
		this.name = defaultNameFor(recipeId);
		if (!selectRecipe(recipeId)) {
			throw new IllegalArgumentException("Unknown guided recipe: " + recipeId);
		}
	}

	private GuidedForgeState(SpellRecipeSelection selection, String name) {
		this.selection = Objects.requireNonNull(selection, "selection");
		this.name = sanitizeName(name);
	}

	public static GuidedForgeState of(SpellRecipeSelection selection, @Nullable String name) {
		Objects.requireNonNull(selection, "selection");
		GuidedForgeState state = new GuidedForgeState(selection, name == null ? "" : name);
		if (!state.applyRecipeSelection(selection, name)) {
			throw new IllegalArgumentException("Invalid guided recipe selection: " + state.lastError);
		}
		return state;
	}

	public SpellRecipeSelection selection() {
		return selection;
	}

	public String recipeId() {
		return selection.recipeId();
	}

	public SpellRecipe recipe() {
		SpellRecipe recipe = SpellRecipeCatalog.find(selection.recipeId());
		if (recipe == null) {
			throw new IllegalStateException("Unknown guided recipe: " + selection.recipeId());
		}
		return recipe;
	}

	public String name() {
		return name;
	}

	public String lastError() {
		return lastError;
	}

	public static String defaultNameFor(String recipeId) {
		SpellRecipe recipe = SpellRecipeCatalog.find(recipeId);
		String candidate = recipe == null ? "Spell" : recipe.displayName();
		if (candidate == null || candidate.isBlank()) {
			candidate = "Spell";
		}
		return candidate.length() > MAX_NAME ? candidate.substring(0, MAX_NAME) : candidate;
	}

	public static String sanitizeName(@Nullable String raw) {
		String cleaned = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "");
		return cleaned.length() > MAX_NAME ? cleaned.substring(0, MAX_NAME) : cleaned;
	}

	public void setName(@Nullable String raw) {
		this.name = sanitizeName(raw);
	}

	/** Loads a recipe's defaults and resets the spell name to its default label. */
	public boolean selectRecipe(String recipeId) {
		SpellRecipe recipe = SpellRecipeCatalog.find(recipeId);
		if (recipe == null) {
			lastError = "unknown_recipe:" + recipeId;
			return false;
		}
		SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(recipe.defaultSelection());
		if (!result.success()) {
			lastError = summarizeErrors(result);
			return false;
		}
		this.selection = result.selection();
		this.name = defaultNameFor(recipeId);
		this.lastError = "";
		return true;
	}

	/**
	 * Applies one knob edit. Numeric edits coerce into structural bounds;
	 * changes to an effect clear an incompatible mutation and hide/reset
	 * conditional knobs deterministically. Unknown knobs or malformed choices
	 * are rejected without changing state.
	 */
	public boolean setKnob(String knobId, @Nullable Object value) {
		SpellRecipe recipe = SpellRecipeCatalog.find(selection.recipeId());
		if (recipe == null) {
			lastError = "unknown_recipe:" + selection.recipeId();
			return false;
		}
		RecipeKnobSpec spec = recipe.knob(knobId);
		if (spec == null) {
			lastError = "unknown_knob:" + knobId;
			return false;
		}
		SpellRecipeSelection candidate;
		try {
			candidate = selection.with(knobId, value);
		} catch (RuntimeException exception) {
			lastError = "invalid_type:" + knobId;
			return false;
		}
		SpellRecipeSelection coerced = SpellRecipeCatalog.coerce(candidate);
		if (spec.isConditional() && !spec.condition().matches(coerced.knobs())) {
			lastError = "knob_not_applicable:" + knobId;
			return false;
		}
		if (!matchesRequestedValue(spec, candidate.value(knobId), coerced.value(knobId))) {
			lastError = "invalid_value:" + knobId;
			return false;
		}
		this.selection = coerced;
		this.lastError = "";
		return true;
	}

	private static boolean matchesRequestedValue(RecipeKnobSpec spec, @Nullable Object requested,
			@Nullable Object coerced) {
		if (spec.isNumeric()) {
			if (!(requested instanceof Number number) || !Double.isFinite(number.doubleValue())) {
				return false;
			}
			return coerced instanceof Number;
		}
		return switch (spec.type()) {
			case CHOICE -> {
				if (!(requested instanceof String text)) {
					yield false;
				}
				yield coerced instanceof String current
						&& current.equals(text.trim().toLowerCase(Locale.ROOT));
			}
			case WORD_SLOT -> {
				if (!(requested instanceof String text)) {
					yield false;
				}
				Identifier id = parseIdentifier(text);
				yield id != null && coerced instanceof String current && current.equals(id.toString());
			}
			case MUTATION_SLOT -> {
				if (requested == null) {
					yield "".equals(coerced);
				}
				if (!(requested instanceof String text)) {
					yield false;
				}
				String trimmed = text.trim();
				if (trimmed.isEmpty()) {
					yield "".equals(coerced);
				}
				Identifier id = parseIdentifier(trimmed);
				yield id != null && coerced instanceof String current && current.equals(id.toString());
			}
			case BOOLEAN -> {
				if (requested instanceof Boolean bool) {
					yield bool.equals(coerced);
				}
				if (requested instanceof String text) {
					if ("true".equalsIgnoreCase(text.trim())) {
						yield Boolean.TRUE.equals(coerced);
					}
					if ("false".equalsIgnoreCase(text.trim())) {
						yield Boolean.FALSE.equals(coerced);
					}
				}
				yield false;
			}
			case INTEGER, NUMBER -> false;
		};
	}

	/**
	 * Selection-loading seam for the Phase 6 "Describe your spell" panel and
	 * other trusted Guided entry points. Validates against the local catalog,
	 * normalizes typed values, and optionally applies a spell name.
	 */
	public boolean applyRecipeSelection(SpellRecipeSelection nextSelection, @Nullable String newName) {
		if (nextSelection == null) {
			lastError = "unknown_recipe:null";
			return false;
		}
		SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(nextSelection);
		if (!result.success()) {
			lastError = summarizeErrors(result);
			return false;
		}
		String previousRecipeId = selection.recipeId();
		this.selection = result.selection();
		if (newName != null) {
			setName(newName);
		} else if (!selection.recipeId().equals(previousRecipeId) || name == null || name.isBlank()) {
			this.name = defaultNameFor(selection.recipeId());
		} else {
			this.name = sanitizeName(name);
		}
		this.lastError = "";
		return true;
	}

	public boolean applyRecipeSelection(SpellRecipeSelection nextSelection) {
		return applyRecipeSelection(nextSelection, null);
	}

	public boolean setRecipeSelection(SpellRecipeSelection nextSelection, @Nullable String newName) {
		return applyRecipeSelection(nextSelection, newName);
	}

	public boolean setEffect(@Nullable Identifier effect) {
		return setKnob(SpellRecipe.EFFECT_KNOB, effect == null ? "" : effect.toString());
	}

	public boolean setMutation(@Nullable Identifier mutation) {
		return setKnob(SpellRecipe.MUTATION_KNOB, mutation == null ? "" : mutation.toString());
	}

	public SpellRecipeCatalog.BuildResult buildResult() {
		return SpellRecipeCatalog.build(selection);
	}

	public SpellProgram buildProgram() {
		SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(selection);
		if (!result.success()) {
			throw new IllegalStateException("Guided selection is invalid: " + result.errors());
		}
		return result.program();
	}

	public SpellProgram program() {
		return buildProgram();
	}

	public GuidedForgeState copy() {
		return new GuidedForgeState(selection, name);
	}

	private static String summarizeErrors(SpellRecipeCatalog.BuildResult result) {
		return result.errors().stream()
				.map(error -> error.field() + ":" + error.code() + (error.detail().isEmpty() ? ""
						: "(" + error.detail() + ")"))
				.collect(Collectors.joining(","));
	}

	private static @Nullable Identifier parseIdentifier(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return Identifier.parse(raw.trim());
		} catch (RuntimeException exception) {
			return null;
		}
	}
}

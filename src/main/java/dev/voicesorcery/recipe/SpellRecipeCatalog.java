package dev.voicesorcery.recipe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellWordUsage;
import dev.voicesorcery.program.compile.ProgramCostRules;
import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamSpec;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamType;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure guided recipe catalog shared by Guided Forge and later server-side
 * authoring flows. Recipes are authoring-only templates over ordinary
 * schema-2 graphs; catalog code never participates in validation, runtime,
 * costs, signatures, or page storage.
 */
public final class SpellRecipeCatalog {
	public static final String DEFAULT_RECIPE_ID = "starter_fire_dart";
	public static final String ERROR_UNKNOWN_RECIPE = "voicesorcery.recipe.error.unknown_recipe";
	public static final String ERROR_UNKNOWN_KNOB = "voicesorcery.recipe.error.unknown_knob";
	public static final String ERROR_INVALID_TYPE = "voicesorcery.recipe.error.invalid_type";
	public static final String ERROR_OUT_OF_RANGE = "voicesorcery.recipe.error.out_of_range";
	public static final String ERROR_INVALID_CHOICE = "voicesorcery.recipe.error.invalid_choice";
	public static final String ERROR_INVALID_WORD = "voicesorcery.recipe.error.invalid_word";
	public static final String ERROR_UNKNOWN_MUTATION = "voicesorcery.recipe.error.unknown_mutation";
	public static final String ERROR_INCOMPATIBLE_MUTATION = "voicesorcery.recipe.error.incompatible_mutation";
	public static final String ERROR_KNOB_NOT_APPLICABLE = "voicesorcery.recipe.error.knob_not_applicable";
	public static final String ERROR_BUILD_FAILED = "voicesorcery.recipe.error.build_failed";

	/** Clear structured field/knob error from catalog validation or building. */
	public record FieldError(String field, String code, String messageKey, String detail) {
		public FieldError {
			field = field == null ? "" : field;
			code = code == null ? "" : code;
			messageKey = messageKey == null ? "" : messageKey;
			detail = detail == null ? "" : detail;
		}

		public String knobId() {
			return "recipeId".equals(field) ? "" : field;
		}

		@Override
		public String toString() {
			return field + ":" + code + (detail.isEmpty() ? "" : "(" + detail + ")");
		}
	}

	/** Result of validating and/or building a recipe selection. */
	public record BuildResult(
			boolean success,
			@Nullable SpellRecipe recipe,
			@Nullable SpellRecipeSelection selection,
			@Nullable SpellProgram program,
			List<Identifier> requiredWords,
			List<FieldError> errors
	) {
		public BuildResult {
			requiredWords = requiredWords == null ? List.of() : List.copyOf(requiredWords);
			errors = errors == null ? List.of() : List.copyOf(errors);
		}

		public boolean valid() {
			return success;
		}

		public List<FieldError> knobErrors() {
			return errors;
		}

		public SpellProgram programOrThrow() {
			if (!success || program == null) {
				throw new IllegalStateException("Recipe build failed: " + errors);
			}
			return program;
		}

		public static BuildResult failure(@Nullable SpellRecipe recipe, List<FieldError> errors) {
			return new BuildResult(false, recipe, null, null, List.of(), errors);
		}
	}

	private static final List<SpellRecipe> FAMILIES = buildFamilies();
	private static final List<SpellRecipe> PRESETS = buildPresets();
	private static final List<SpellRecipe> ALL = buildAll();

	private SpellRecipeCatalog() {
	}

	public static List<SpellRecipe> all() {
		return ALL;
	}

	public static List<SpellRecipe> families() {
		return FAMILIES;
	}

	public static List<SpellRecipe> presets() {
		return PRESETS;
	}

	public static List<SpellRecipe> allRecipes() {
		return ALL;
	}

	public static @Nullable SpellRecipe find(String recipeId) {
		if (recipeId == null) {
			return null;
		}
		for (SpellRecipe recipe : ALL) {
			if (recipe.id().equals(recipeId)) {
				return recipe;
			}
		}
		return null;
	}

	public static SpellRecipeSelection defaultsFor(String recipeId) {
		return defaultSelection(recipeId);
	}

	public static SpellRecipeSelection defaultSelection(String recipeId) {
		SpellRecipe recipe = find(recipeId);
		if (recipe == null) {
			return SpellRecipeSelection.empty(recipeId == null ? "" : recipeId);
		}
		return recipe.defaultSelection();
	}

	public static @Nullable SpellRecipe recipeForTemplate(String templateId) {
		if (templateId == null) {
			return null;
		}
		for (SpellRecipe recipe : PRESETS) {
			if (templateId.equals(recipe.templateId())) {
				return recipe;
			}
		}
		return null;
	}

	/** Validates and builds a selection; errors name the offending recipe/knob field. */
	public static BuildResult build(@Nullable SpellRecipeSelection selection) {
		return resolveAndBuild(selection, true);
	}

	public static BuildResult build(String recipeId, @Nullable Map<String, ?> knobs) {
		return build(new SpellRecipeSelection(recipeId, knobs));
	}

	/** Alias with validation semantics returning the same structured build result. */
	public static BuildResult validate(@Nullable SpellRecipeSelection selection) {
		return build(selection);
	}

	public static BuildResult validateSelection(@Nullable SpellRecipeSelection selection) {
		return build(selection);
	}

	public static BuildResult buildSelection(@Nullable SpellRecipeSelection selection) {
		return build(selection);
	}

	public static boolean isValid(@Nullable SpellRecipeSelection selection) {
		return build(selection).success();
	}

	public static SpellProgram buildDefaults(String recipeId) {
		BuildResult result = build(defaultSelection(recipeId));
		if (!result.success()) {
			throw new IllegalArgumentException("Recipe defaults failed for '" + recipeId + "': " + result.errors());
		}
		return result.program();
	}

	/**
	 * Deterministic lenient normalization for UI/ingest: fills defaults, clamps
	 * numeric values into bounds, rounds integers, resets hidden conditional
	 * knobs, and clears mutation values incompatible with the selected effect.
	 * Strict validation still belongs in {@link #build(SpellRecipeSelection)}.
	 */
	public static SpellRecipeSelection coerce(@Nullable SpellRecipeSelection selection) {
		if (selection == null) {
			return SpellRecipeSelection.empty("");
		}
		SpellRecipe recipe = find(selection.recipeId());
		if (recipe == null) {
			return SpellRecipeSelection.empty(selection.recipeId());
		}
		LinkedHashMap<String, Object> resolved = defaultsMap(recipe);
		for (Map.Entry<String, Object> entry : selection.knobs().entrySet()) {
			RecipeKnobSpec spec = recipe.knob(entry.getKey());
			if (spec == null) {
				continue;
			}
			Object normalized = coerceValue(recipe, spec, entry.getValue(), resolved);
			if (normalized != null) {
				resolved.put(spec.id(), normalized);
			}
		}
		sanitizeAfterNormalization(recipe, resolved, true);
		return new SpellRecipeSelection(recipe.id(), resolved);
	}

	public static SpellRecipeSelection normalize(@Nullable SpellRecipeSelection selection) {
		return coerce(selection);
	}

	public static SpellRecipeSelection sanitize(@Nullable SpellRecipeSelection selection) {
		return coerce(selection);
	}

	public static List<Identifier> requiredWords(@Nullable SpellRecipeSelection selection) {
		BuildResult result = build(selection);
		return result.success() ? result.requiredWords() : List.of();
	}

	public static List<Identifier> requiredWords(String recipeId) {
		return requiredWords(defaultSelection(recipeId));
	}

	public static List<Identifier> missingWords(@Nullable SpellRecipeSelection selection,
			@Nullable Set<Identifier> knownWords) {
		BuildResult result = build(selection);
		if (!result.success()) {
			return List.of();
		}
		return SpellWordUsage.missingWords(result.program(), knownWords);
	}

	public static String requiredTier(@Nullable SpellRecipeSelection selection) {
		BuildResult result = build(selection);
		if (!result.success()) {
			return "";
		}
		ServerConfig config = new ServerConfig();
		var plan = ProgramCostRules.plan(result.program().nodes(), config.toBalanceDefaults(), config);
		return ProgressionService.requiredTier(result.program(), plan, config);
	}

	public static String requiredTier(String recipeId) {
		return requiredTier(defaultSelection(recipeId));
	}

	// ---------- Validation / resolution ----------

	private static BuildResult resolveAndBuild(@Nullable SpellRecipeSelection selection, boolean strict) {
		if (selection == null) {
			return BuildResult.failure(null, List.of(new FieldError("recipeId", "unknown_recipe",
					ERROR_UNKNOWN_RECIPE, "selection=null")));
		}
		SpellRecipe recipe = find(selection.recipeId());
		if (recipe == null) {
			return BuildResult.failure(null, List.of(new FieldError("recipeId", "unknown_recipe",
					ERROR_UNKNOWN_RECIPE, "recipeId=" + selection.recipeId())));
		}
		List<FieldError> errors = new ArrayList<>();
		LinkedHashMap<String, Object> resolved = defaultsMap(recipe);
		for (Map.Entry<String, Object> entry : selection.knobs().entrySet()) {
			String knobId = entry.getKey();
			RecipeKnobSpec spec = recipe.knob(knobId);
			if (spec == null) {
				errors.add(new FieldError(knobId, "unknown_knob", ERROR_UNKNOWN_KNOB,
						"knob=" + knobId + ",recipe=" + recipe.id()));
				continue;
			}
			Object raw = entry.getValue();
			Object normalized = strict
					? validateValue(recipe, spec, raw, resolved, errors)
					: coerceValue(recipe, spec, raw, resolved);
			if (normalized != null) {
				resolved.put(knobId, normalized);
			}
		}
		validateVisibility(recipe, resolved, selection.knobs(), errors);
		checkMutationCompatibility(recipe, resolved, selection.knobs(), errors);
		if (!errors.isEmpty()) {
			return BuildResult.failure(recipe, errors);
		}
		sanitizeAfterNormalization(recipe, resolved, false);
		SpellRecipeSelection normalizedSelection = new SpellRecipeSelection(recipe.id(), resolved);
		SpellProgram program;
		try {
			program = recipe.buildValidated(normalizedSelection);
		} catch (RuntimeException exception) {
			String detail = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
			return BuildResult.failure(recipe, List.of(new FieldError("recipe", "build_failed",
					ERROR_BUILD_FAILED, detail)));
		}
		return new BuildResult(true, recipe, normalizedSelection, program,
				SpellWordUsage.requiredWords(program), List.of());
	}

	private static LinkedHashMap<String, Object> defaultsMap(SpellRecipe recipe) {
		LinkedHashMap<String, Object> values = new LinkedHashMap<>();
		for (RecipeKnobSpec spec : recipe.knobs()) {
			values.put(spec.id(), spec.defaultValue());
		}
		return values;
	}

	private static void validateVisibility(SpellRecipe recipe, LinkedHashMap<String, Object> resolved,
			Map<String, Object> rawKnobs, List<FieldError> errors) {
		if (rawKnobs == null) {
			return;
		}
		for (RecipeKnobSpec spec : recipe.knobs()) {
			if (!spec.isConditional() || spec.condition().matches(resolved)) {
				continue;
			}
			if (!rawKnobs.containsKey(spec.id())) {
				continue;
			}
			Object normalized = resolved.get(spec.id());
			if (!Objects.equals(normalized, spec.defaultValue())) {
				errors.add(new FieldError(spec.id(), "knob_not_applicable", ERROR_KNOB_NOT_APPLICABLE,
						"conditional on " + spec.condition().knobId()));
			}
		}
	}

	private static void sanitizeAfterNormalization(SpellRecipe recipe, LinkedHashMap<String, Object> resolved,
			boolean clearIncompatibleMutation) {
		// Reset hidden conditional knobs to defaults and enforce effect/mutation compatibility.
		Object effectValue = resolved.get(SpellRecipe.EFFECT_KNOB);
		Identifier effect = parseIdentifier(effectValue == null ? null : String.valueOf(effectValue));
		for (RecipeKnobSpec spec : recipe.knobs()) {
			if (spec.isConditional() && !spec.condition().matches(resolved)) {
				resolved.put(spec.id(), spec.defaultValue());
			}
		}
		Object mutationValue = resolved.get(SpellRecipe.MUTATION_KNOB);
		if (mutationValue instanceof String mutationText && !mutationText.isBlank()) {
			Identifier mutation = parseIdentifier(mutationText);
			MutationRegistry.Definition definition = mutation == null
					? null : MutationRegistry.get(mutation).orElse(null);
			if (clearIncompatibleMutation && (definition == null || effect == null
					|| !definition.primaryEffect().equals(effect))) {
				resolved.put(SpellRecipe.MUTATION_KNOB, "");
			}
		}
	}

	private static void checkMutationCompatibility(SpellRecipe recipe, LinkedHashMap<String, Object> resolved,
			Map<String, Object> rawKnobs, List<FieldError> errors) {
		RecipeKnobSpec mutationSpec = recipe.knob(SpellRecipe.MUTATION_KNOB);
		if (mutationSpec == null) {
			return;
		}
		Object mutationRaw = resolved.get(SpellRecipe.MUTATION_KNOB);
		if (!(mutationRaw instanceof String mutationText) || mutationText.isBlank()) {
			return;
		}
		Identifier mutation = parseIdentifier(mutationText);
		if (mutation == null || MutationRegistry.get(mutation).isEmpty()) {
			return;
		}
		MutationRegistry.Definition definition = MutationRegistry.get(mutation).orElseThrow();
		Object effectRaw = resolved.get(SpellRecipe.EFFECT_KNOB);
		Identifier effect = effectRaw == null ? null : parseIdentifier(String.valueOf(effectRaw));
		if (effect == null || !definition.primaryEffect().equals(effect)) {
			errors.add(new FieldError(SpellRecipe.MUTATION_KNOB, "incompatible_mutation",
					ERROR_INCOMPATIBLE_MUTATION,
					"mutation=" + mutation + ",effect=" + effect));
		}
	}

	private static @Nullable Object validateValue(SpellRecipe recipe, RecipeKnobSpec spec, Object raw,
			Map<String, Object> resolved, List<FieldError> errors) {
		return normalizeStrict(recipe, spec, raw, resolved, errors);
	}

	private static @Nullable Object normalizeStrict(SpellRecipe recipe, RecipeKnobSpec spec, Object raw,
			Map<String, Object> resolved, List<FieldError> errors) {
		switch (spec.type()) {
			case CHOICE -> {
				String value = raw instanceof String text ? text.trim().toLowerCase(Locale.ROOT) : null;
				if (value == null) {
					errors.add(new FieldError(spec.id(), "invalid_type", ERROR_INVALID_TYPE, "expected choice string"));
					return null;
				}
				boolean found = spec.choices().stream().anyMatch(choice -> choice.id().equals(value));
				if (!found) {
					errors.add(new FieldError(spec.id(), "invalid_choice", ERROR_INVALID_CHOICE, "value=" + raw));
					return null;
				}
				return value;
			}
			case WORD_SLOT -> {
				if (!(raw instanceof String text)) {
					errors.add(new FieldError(spec.id(), "invalid_type", ERROR_INVALID_TYPE, "expected word id"));
					return null;
				}
				Identifier id = parseIdentifier(text);
				if (id == null || WordRegistry.effect(id).isEmpty()
						|| (SpellRecipe.EFFECT_KNOB.equals(spec.id()) && !recipe.compatibleEffects().contains(id))) {
					errors.add(new FieldError(spec.id(), "invalid_word", ERROR_INVALID_WORD, "value=" + raw));
					return null;
				}
				return id.toString();
			}
			case MUTATION_SLOT -> {
				if (raw == null) {
					return "";
				}
				if (!(raw instanceof String text)) {
					errors.add(new FieldError(spec.id(), "invalid_type", ERROR_INVALID_TYPE,
							"expected mutation id or empty"));
					return null;
				}
				String trimmed = text.trim();
				if (trimmed.isEmpty()) {
					return "";
				}
				Identifier id = parseIdentifier(trimmed);
				if (id == null || MutationRegistry.get(id).isEmpty()) {
					errors.add(new FieldError(spec.id(), "unknown_mutation", ERROR_UNKNOWN_MUTATION,
							"value=" + raw));
					return null;
				}
				return id.toString();
			}
			case BOOLEAN -> {
				if (raw instanceof Boolean bool) {
					return bool;
				}
				if (raw instanceof String text) {
					if ("true".equalsIgnoreCase(text.trim())) {
						return true;
					}
					if ("false".equalsIgnoreCase(text.trim())) {
						return false;
					}
				}
				errors.add(new FieldError(spec.id(), "invalid_type", ERROR_INVALID_TYPE, "expected boolean"));
				return null;
			}
			case INTEGER -> {
				if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
					errors.add(new FieldError(spec.id(), "invalid_type", ERROR_INVALID_TYPE, "expected integer"));
					return null;
				}
				long rounded = Math.round(number.doubleValue());
				if (rounded < spec.min() || rounded > spec.max()) {
					errors.add(new FieldError(spec.id(), "out_of_range", ERROR_OUT_OF_RANGE,
							"value=" + number + ",range=[" + spec.min() + "," + spec.max() + "]"));
					return null;
				}
				return (int) rounded;
			}
			case NUMBER -> {
				if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
					errors.add(new FieldError(spec.id(), "invalid_type", ERROR_INVALID_TYPE, "expected number"));
					return null;
				}
				double value = number.doubleValue();
				if (value < spec.min() || value > spec.max()) {
					errors.add(new FieldError(spec.id(), "out_of_range", ERROR_OUT_OF_RANGE,
							"value=" + value + ",range=[" + spec.min() + "," + spec.max() + "]"));
					return null;
				}
				return value;
			}
		}
		return null;
	}

	private static @Nullable Object coerceValue(SpellRecipe recipe, RecipeKnobSpec spec, @Nullable Object raw,
			Map<String, Object> resolved) {
		switch (spec.type()) {
			case CHOICE -> {
				if (!(raw instanceof String text)) {
					return spec.defaultValue();
				}
				String value = text.trim().toLowerCase(Locale.ROOT);
				for (RecipeKnobSpec.Choice choice : spec.choices()) {
					if (choice.id().equals(value)) {
						return value;
					}
				}
				return spec.defaultValue();
			}
			case WORD_SLOT -> {
				if (!(raw instanceof String text)) {
					return spec.defaultValue();
				}
				Identifier id = parseIdentifier(text);
				if (id == null || WordRegistry.effect(id).isEmpty()
						|| (SpellRecipe.EFFECT_KNOB.equals(spec.id()) && !recipe.compatibleEffects().contains(id))) {
					return spec.defaultValue();
				}
				return id.toString();
			}
			case MUTATION_SLOT -> {
				if (raw == null) {
					return "";
				}
				if (!(raw instanceof String text)) {
					return "";
				}
				String trimmed = text.trim();
				if (trimmed.isEmpty()) {
					return "";
				}
				Identifier id = parseIdentifier(trimmed);
				if (id == null || MutationRegistry.get(id).isEmpty()) {
					return "";
				}
				return id.toString();
			}
			case BOOLEAN -> {
				if (raw instanceof Boolean bool) {
					return bool;
				}
				if (raw instanceof String text) {
					if ("true".equalsIgnoreCase(text.trim())) {
						return true;
					}
					if ("false".equalsIgnoreCase(text.trim())) {
						return false;
					}
				}
				return spec.defaultValue();
			}
			case INTEGER -> {
				if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
					return spec.defaultValue();
				}
				long rounded = Math.round(number.doubleValue());
				long min = (long) Math.ceil(spec.min());
				long max = (long) Math.floor(spec.max());
				return (int) Math.max(min, Math.min(max, rounded));
			}
			case NUMBER -> {
				if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
					return spec.defaultValue();
				}
				double value = number.doubleValue();
				return Math.max(spec.min(), Math.min(spec.max(), value));
			}
		}
		return null;
	}

	// ---------- Definition helpers ----------

	private static final String GROUP_CARRIES = "voicesorcery.recipe.group.carries";
	private static final String GROUP_DELIVERY = "voicesorcery.recipe.group.delivery";
	private static final String GROUP_AREA = "voicesorcery.recipe.group.area";
	private static final String GROUP_TIMING = "voicesorcery.recipe.group.timing";
	private static final String GROUP_TRIGGER = "voicesorcery.recipe.group.trigger";
	private static final String GROUP_MODIFIERS = "voicesorcery.recipe.group.modifiers";
	private static final String GROUP_COST = "voicesorcery.recipe.group.cost";

	private static String knobKey(String id, String suffix) {
		return "voicesorcery.recipe.knob." + id + "." + suffix;
	}

	private static String unitKey(String unit) {
		return unit == null || unit.isBlank() ? "" : "voicesorcery.recipe.unit." + unit;
	}

	private static RecipeKnobSpec effectKnob(String defaultEffect) {
		return new RecipeKnobSpec("effect", knobKey("effect", "label"), knobKey("effect", "description"),
				GROUP_CARRIES, RecipeKnobSpec.Type.WORD_SLOT, defaultEffect, 0, 0, 0, "", List.of(),
				RecipeKnobSpec.Condition.always());
	}

	private static RecipeKnobSpec mutationKnob() {
		return new RecipeKnobSpec("mutation", knobKey("mutation", "label"), knobKey("mutation", "description"),
				GROUP_CARRIES, RecipeKnobSpec.Type.MUTATION_SLOT, "", 0, 0, 0, "", List.of(),
				RecipeKnobSpec.Condition.always());
	}

	private static RecipeKnobSpec choiceKnob(String id, String group, String defaultValue, String... values) {
		List<RecipeKnobSpec.Choice> choices = new ArrayList<>();
		for (String value : values) {
			choices.add(new RecipeKnobSpec.Choice(value, knobKey(id, "choice." + value),
					knobKey(id, "choice." + value + ".description")));
		}
		return new RecipeKnobSpec(id, knobKey(id, "label"), knobKey(id, "description"), group,
				RecipeKnobSpec.Type.CHOICE, defaultValue, 0, 0, 0, "", choices,
				RecipeKnobSpec.Condition.always());
	}

	private static RecipeKnobSpec integerKnob(String id, String group, int defaultValue, int min, int max,
			@Nullable String unit, @Nullable RecipeKnobSpec.Condition condition) {
		return new RecipeKnobSpec(id, knobKey(id, "label"), knobKey(id, "description"), group,
				RecipeKnobSpec.Type.INTEGER, defaultValue, min, max, 1.0, unitKey(unit), List.of(),
				condition == null ? RecipeKnobSpec.Condition.always() : condition);
	}

	private static RecipeKnobSpec numberKnob(String id, String group, double defaultValue, double min, double max,
			double step, @Nullable String unit, @Nullable RecipeKnobSpec.Condition condition) {
		return new RecipeKnobSpec(id, knobKey(id, "label"), knobKey(id, "description"), group,
				RecipeKnobSpec.Type.NUMBER, defaultValue, min, max, step, unitKey(unit), List.of(),
				condition == null ? RecipeKnobSpec.Condition.always() : condition);
	}

	private static RecipeKnobSpec booleanKnob(String id, String group, boolean defaultValue,
			@Nullable RecipeKnobSpec.Condition condition) {
		return new RecipeKnobSpec(id, knobKey(id, "label"), knobKey(id, "description"), group,
				RecipeKnobSpec.Type.BOOLEAN, defaultValue, 0, 1, 1.0, "", List.of(),
				condition == null ? RecipeKnobSpec.Condition.always() : condition);
	}

	private static List<Identifier> allEffects() {
		List<Identifier> effects = new ArrayList<>();
		for (EffectWord word : WordRegistry.effects()) {
			effects.add(word.id());
		}
		return List.copyOf(effects);
	}

	private static SpellRecipe recipe(String id, String displayName, String role, boolean preset,
			@Nullable String templateId, List<Identifier> forms, List<RecipeKnobSpec> knobs,
			SpellRecipe.ProgramBuilder builder) {
		return new SpellRecipe(id,
				"voicesorcery.recipe." + id + ".title",
				"voicesorcery.recipe." + id + ".description",
				"voicesorcery.recipe.role." + role,
				displayName, preset, templateId, forms, allEffects(), knobs, builder);
	}

	private static List<SpellRecipe> buildFamilies() {
		List<SpellRecipe> list = new ArrayList<>();
		list.add(recipe("flick", "Flick Projectile", "projectile", false, null,
				List.of(WordRegistry.FLICK), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						numberKnob("speed", GROUP_DELIVERY, 1.5, 0.5, 3.0, 0.1, "blocks_per_tick", null),
						numberKnob("lifetime_seconds", GROUP_DELIVERY, 4.0, 1.0, 6.0, 0.5, "seconds", null),
						integerKnob("targets", GROUP_MODIFIERS, 1, 1, 64, "targets", null),
						integerKnob("split_children", GROUP_MODIFIERS, 0, 0, 64, "children", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						integerKnob("charge", GROUP_TIMING, 0, 0, 100, "ticks", null),
						booleanKnob("repeat", GROUP_TIMING, false, null),
						integerKnob("repeat_count", GROUP_TIMING, 2, 1, 16, "count",
								RecipeKnobSpec.Condition.when("repeat", "true")),
						integerKnob("repeat_interval", GROUP_TIMING, 20, 1, 100, "ticks",
								RecipeKnobSpec.Condition.when("repeat", "true")),
						booleanKnob("seek", GROUP_MODIFIERS, false, null),
						numberKnob("seek_range", GROUP_MODIFIERS, 24.0, 4.0, 24.0, 1.0, "blocks",
								RecipeKnobSpec.Condition.when("seek", "true")),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::flick));
		list.add(recipe("ward", "Ward", "ward", false, null,
				List.of(WordRegistry.WARD), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("duration_seconds", GROUP_TIMING, 5.0, 1.0, 20.0, 0.5, "seconds", null),
						numberKnob("interval_seconds", GROUP_TIMING, 1.0, 0.5, 2.0, 0.5, "seconds", null),
						choiceKnob("trigger", GROUP_TRIGGER, "on_damage_taken", "on_damage_taken", "each_tick"),
						integerKnob("max_fires", GROUP_TRIGGER, 3, 1, 64, "count", null),
						numberKnob("absorption_hp", GROUP_TRIGGER, 4.0, 0.0, 8.0, 1.0, "hp",
								RecipeKnobSpec.Condition.when("trigger", "on_damage_taken")),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::ward));
		list.add(recipe("blink", "Blink", "blink", false, null,
				List.of(WordRegistry.BLINK), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("distance", GROUP_DELIVERY, 15.0, 4.0, 128.0, 1.0, "blocks", null),
						numberKnob("radius", GROUP_AREA, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						integerKnob("delay_ticks", GROUP_TIMING, 1, 1, 20, "ticks", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::blink));
		list.add(recipe("beam", "Beam", "beam", false, null,
				List.of(WordRegistry.BEAM), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("range", GROUP_DELIVERY, 12.0, 4.0, 128.0, 1.0, "blocks", null),
						numberKnob("hit_radius", GROUP_DELIVERY, 0.35, 0.2, 2.0, 0.05, "blocks", null),
						integerKnob("targets", GROUP_MODIFIERS, 1, 1, 64, "targets", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						integerKnob("charge", GROUP_TIMING, 0, 0, 100, "ticks", null),
						booleanKnob("seek", GROUP_MODIFIERS, false, null),
						numberKnob("seek_range", GROUP_MODIFIERS, 24.0, 4.0, 24.0, 1.0, "blocks",
								RecipeKnobSpec.Condition.when("seek", "true")),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::beam));
		list.add(recipe("cone", "Cone", "cone", false, null,
				List.of(WordRegistry.CONE), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("range", GROUP_DELIVERY, 4.0, 2.0, 128.0, 1.0, "blocks", null),
						numberKnob("half_angle", GROUP_DELIVERY, 30.0, 15.0, 60.0, 5.0, "degrees", null),
						integerKnob("max_targets", GROUP_DELIVERY, 6, 1, 64, "targets", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						integerKnob("charge", GROUP_TIMING, 0, 0, 100, "ticks", null),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::cone));
		list.add(recipe("aura", "Aura", "aura", false, null,
				List.of(WordRegistry.AURA), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 3.0, 1.0, 64.0, 0.5, "blocks", null),
						integerKnob("max_targets", GROUP_AREA, 4, 1, 64, "targets", null),
						numberKnob("duration_seconds", GROUP_TIMING, 5.0, 1.0, 20.0, 0.5, "seconds", null),
						numberKnob("interval_seconds", GROUP_TIMING, 1.0, 0.5, 2.0, 0.5, "seconds", null),
						choiceKnob("trigger", GROUP_TRIGGER, "each_tick", "each_tick", "on_damage_taken", "on_expiry"),
						integerKnob("max_fires", GROUP_TRIGGER, 4, 1, 64, "count", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::aura));
		list.add(recipe("zone", "Zone", "zone", false, null,
				List.of(WordRegistry.ZONE), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 3.0, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("placement_range", GROUP_DELIVERY, 16.0, 4.0, 32.0, 1.0, "blocks", null),
						integerKnob("max_targets", GROUP_AREA, 4, 1, 64, "targets", null),
						numberKnob("duration_seconds", GROUP_TIMING, 5.0, 1.0, 20.0, 0.5, "seconds", null),
						numberKnob("interval_seconds", GROUP_TIMING, 1.0, 0.5, 2.0, 0.5, "seconds", null),
						choiceKnob("trigger", GROUP_TRIGGER, "each_tick", "each_tick", "on_enter", "on_exit",
								"on_expiry"),
						integerKnob("max_fires", GROUP_TRIGGER, 4, 1, 64, "count", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::zone));
		list.add(recipe("sigil", "Sigil Trap", "trap", false, null,
				List.of(WordRegistry.SIGIL), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 2.5, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("placement_range", GROUP_DELIVERY, 16.0, 4.0, 32.0, 1.0, "blocks", null),
						numberKnob("arm_delay_seconds", GROUP_TIMING, 1.0, 0.0, 2.0, 0.5, "seconds", null),
						numberKnob("duration_seconds", GROUP_TIMING, 3.0, 1.0, 20.0, 0.5, "seconds", null),
						numberKnob("interval_seconds", GROUP_TIMING, 1.0, 0.5, 2.0, 0.5, "seconds", null),
						choiceKnob("trigger", GROUP_TRIGGER, "on_enter", "on_enter", "on_exit"),
						integerKnob("max_fires", GROUP_TRIGGER, 1, 1, 64, "count", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::sigil));
		list.add(recipe("skyfall", "Skyfall", "skyfall", false, null,
				List.of(WordRegistry.SKYFALL), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						integerKnob("count", GROUP_AREA, 4, 1, 64, "count", null),
						numberKnob("radius", GROUP_AREA, 2.0, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("spacing", GROUP_AREA, 2.0, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("height", GROUP_DELIVERY, 10.0, 4.0, 24.0, 1.0, "blocks", null),
						numberKnob("aim_range", GROUP_DELIVERY, 16.0, 4.0, 32.0, 1.0, "blocks", null),
						integerKnob("max_targets", GROUP_DELIVERY, 8, 1, 64, "targets", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 0, 0, 64, "jumps", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 0.0, 0.0, 64.0, 0.5, "blocks", null),
						integerKnob("charge", GROUP_TIMING, 0, 0, 100, "ticks", null),
						booleanKnob("seek", GROUP_MODIFIERS, false, null),
						numberKnob("seek_range", GROUP_MODIFIERS, 24.0, 4.0, 24.0, 1.0, "blocks",
								RecipeKnobSpec.Condition.when("seek", "true")),
						numberKnob("toll", GROUP_COST, 0.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::skyfall));
		return List.copyOf(list);
	}

	private static List<SpellRecipe> buildPresets() {
		List<SpellRecipe> list = new ArrayList<>();
		list.add(recipe("starter_fire_dart", "Fire Dart", "projectile", true, "starter_fire_dart",
				List.of(WordRegistry.FLICK), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("speed", GROUP_DELIVERY, 1.5, 0.5, 3.0, 0.1, "blocks_per_tick", null),
						numberKnob("lifetime_seconds", GROUP_DELIVERY, 4.0, 1.0, 6.0, 0.5, "seconds", null),
						integerKnob("targets", GROUP_MODIFIERS, 1, 1, 64, "targets", null)),
				RecipeGraphs::starterFireDart));
		list.add(recipe("starter_gust_cone", "Gust Cone", "cone", true, "starter_gust_cone",
				List.of(WordRegistry.CONE), List.of(
						effectKnob(WordRegistry.GALE.toString()), mutationKnob(),
						numberKnob("range", GROUP_DELIVERY, 4.0, 2.0, 128.0, 1.0, "blocks", null),
						numberKnob("half_angle", GROUP_DELIVERY, 30.0, 15.0, 60.0, 5.0, "degrees", null),
						integerKnob("max_targets", GROUP_DELIVERY, 6, 1, 64, "targets", null)),
				RecipeGraphs::starterGustCone));
		list.add(recipe("meteor_storm", "Meteor Storm", "zone", true, "meteor_storm",
				List.of(WordRegistry.ZONE, WordRegistry.SKYFALL), List.of(
						effectKnob(WordRegistry.EMBER.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 3.0, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("duration_seconds", GROUP_TIMING, 1.0, 1.0, 20.0, 0.5, "seconds", null),
						integerKnob("skyfall_count", GROUP_DELIVERY, 3, 1, 64, "count", null),
						numberKnob("skyfall_radius", GROUP_AREA, 2.0, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("spacing", GROUP_DELIVERY, 2.0, 1.0, 64.0, 0.5, "blocks", null)),
				RecipeGraphs::meteorStorm));
		list.add(recipe("charged_beam", "Charged Beam", "beam", true, "charged_beam",
				List.of(WordRegistry.BEAM), List.of(
						effectKnob(WordRegistry.SHOCK.toString()), mutationKnob(),
						integerKnob("targets", GROUP_MODIFIERS, 3, 1, 64, "targets", null),
						integerKnob("charge", GROUP_TIMING, 20, 0, 100, "ticks", null),
						numberKnob("range", GROUP_DELIVERY, 16.0, 4.0, 128.0, 1.0, "blocks", null)),
				RecipeGraphs::chargedBeam));
		list.add(recipe("toll_sanctum", "Toll Sanctum", "aura", true, "toll_sanctum",
				List.of(WordRegistry.AURA), List.of(
						effectKnob(WordRegistry.RIME.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 3.0, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("duration_seconds", GROUP_TIMING, 5.0, 1.0, 20.0, 0.5, "seconds", null),
						numberKnob("interval_seconds", GROUP_TIMING, 1.0, 0.5, 2.0, 0.5, "seconds", null),
						integerKnob("max_fires", GROUP_TRIGGER, 3, 1, 64, "count", null),
						choiceKnob("trigger", GROUP_TRIGGER, "each_tick", "each_tick", "on_damage_taken", "on_expiry"),
						numberKnob("toll", GROUP_COST, 2.0, 0.0, 5.0, 0.5, "hp", null)),
				RecipeGraphs::tollSanctum));
		list.add(recipe("frost_trap", "Frost Trap", "trap", true, "frost_trap",
				List.of(WordRegistry.SIGIL), List.of(
						effectKnob(WordRegistry.RIME.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 2.5, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("arm_delay_seconds", GROUP_TIMING, 1.0, 0.0, 2.0, 0.5, "seconds", null),
						numberKnob("duration_seconds", GROUP_TIMING, 3.0, 1.0, 20.0, 0.5, "seconds", null),
						integerKnob("max_fires", GROUP_TRIGGER, 1, 1, 64, "count", null),
						choiceKnob("trigger", GROUP_TRIGGER, "on_enter", "on_enter", "on_exit")),
				RecipeGraphs::frostTrap));
		list.add(recipe("vortex_crucible", "Vortex Crucible", "zone", true, "vortex_crucible",
				List.of(WordRegistry.ZONE), List.of(
						effectKnob(WordRegistry.VORTEX.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 3.5, 1.0, 64.0, 0.5, "blocks", null),
						numberKnob("duration_seconds", GROUP_TIMING, 1.0, 1.0, 20.0, 0.5, "seconds", null),
						integerKnob("max_fires", GROUP_TRIGGER, 2, 1, 64, "count", null)),
				RecipeGraphs::vortexCrucible));
		list.add(recipe("seeking_arc", "Seeking Arc", "projectile", true, "seeking_arc",
				List.of(WordRegistry.FLICK), List.of(
						effectKnob(WordRegistry.SHOCK.toString()), mutationKnob(),
						booleanKnob("seek", GROUP_MODIFIERS, true, null),
						numberKnob("seek_range", GROUP_MODIFIERS, 24.0, 4.0, 24.0, 1.0, "blocks",
								RecipeKnobSpec.Condition.when("seek", "true")),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 2, 0, 64, "jumps", null)),
				RecipeGraphs::seekingArc));
		list.add(recipe("thorn_ward", "Thorn Ward", "ward", true, "thorn_ward",
				List.of(WordRegistry.WARD, WordRegistry.FLICK), List.of(
						effectKnob(WordRegistry.SHOCK.toString()), mutationKnob(),
						numberKnob("duration_seconds", GROUP_TIMING, 5.0, 1.0, 20.0, 0.5, "seconds", null),
						integerKnob("max_fires", GROUP_TRIGGER, 3, 1, 64, "count", null),
						integerKnob("chain_jumps", GROUP_MODIFIERS, 2, 0, 64, "jumps", null)),
				RecipeGraphs::thornWard));
		list.add(recipe("cluster_shard", "Cluster Shard", "projectile", true, "cluster_shard",
				List.of(WordRegistry.FLICK), List.of(
						effectKnob(WordRegistry.REND.toString()), mutationKnob(),
						numberKnob("radius", GROUP_AREA, 2.0, 1.0, 64.0, 0.5, "blocks", null),
						integerKnob("split_children", GROUP_MODIFIERS, 2, 0, 64, "children", null),
						numberKnob("detonate_radius", GROUP_MODIFIERS, 2.0, 0.0, 64.0, 0.5, "blocks", null)),
				RecipeGraphs::clusterShard));
		list.add(recipe("tempest_cone", "Tempest Cone", "cone", true, "tempest_cone",
				List.of(WordRegistry.CONE), List.of(
						effectKnob(WordRegistry.GALE.toString()), mutationKnob(),
						numberKnob("range", GROUP_DELIVERY, 6.0, 2.0, 128.0, 1.0, "blocks", null),
						numberKnob("half_angle", GROUP_DELIVERY, 40.0, 15.0, 60.0, 5.0, "degrees", null),
						integerKnob("max_targets", GROUP_DELIVERY, 6, 1, 64, "targets", null),
						integerKnob("charge", GROUP_TIMING, 20, 0, 100, "ticks", null)),
				RecipeGraphs::tempestCone));
		return List.copyOf(list);
	}

	private static List<SpellRecipe> buildAll() {
		List<SpellRecipe> all = new ArrayList<>(FAMILIES);
		all.addAll(PRESETS);
		return List.copyOf(all);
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

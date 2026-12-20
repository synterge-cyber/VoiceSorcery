package dev.voicesorcery.recipe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellWordUsage;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure guided recipe definition: stable id, localization keys for labels,
 * knobs, word/mutation slots, and a deterministic builder that emits an
 * ordinary schema-2 {@link SpellProgram}. Recipe metadata is authoring-only
 * and is never embedded into spell documents.
 */
public final class SpellRecipe {
	public static final String EFFECT_KNOB = SpellRecipeSelection.EFFECT_KNOB;
	public static final String MUTATION_KNOB = SpellRecipeSelection.MUTATION_KNOB;

	@FunctionalInterface
	public interface ProgramBuilder {
		SpellProgram build(SpellRecipeSelection selection);
	}

	private final String id;
	private final String titleKey;
	private final String descriptionKey;
	private final String roleKey;
	private final String displayName;
	private final boolean preset;
	private final @Nullable String templateId;
	private final List<Identifier> compatibleForms;
	private final List<Identifier> compatibleEffects;
	private final List<RecipeKnobSpec> knobs;
	private final ProgramBuilder builder;

	public SpellRecipe(
			String id,
			String titleKey,
			String descriptionKey,
			String roleKey,
			String displayName,
			boolean preset,
			@Nullable String templateId,
			List<Identifier> compatibleForms,
			List<Identifier> compatibleEffects,
			List<RecipeKnobSpec> knobs,
			ProgramBuilder builder
	) {
		this.id = Objects.requireNonNull(id, "id").trim();
		if (this.id.isEmpty()) {
			throw new IllegalArgumentException("Recipe id must not be blank");
		}
		this.titleKey = Objects.requireNonNull(titleKey, "titleKey");
		this.descriptionKey = Objects.requireNonNull(descriptionKey, "descriptionKey");
		this.roleKey = Objects.requireNonNull(roleKey, "roleKey");
		this.displayName = displayName == null || displayName.isBlank() ? this.id : displayName;
		this.preset = preset;
		this.templateId = templateId;
		this.compatibleForms = compatibleForms == null ? List.of() : List.copyOf(compatibleForms);
		this.compatibleEffects = compatibleEffects == null ? List.of() : List.copyOf(compatibleEffects);
		this.knobs = knobs == null ? List.of() : List.copyOf(knobs);
		this.builder = Objects.requireNonNull(builder, "builder");
		Map<String, RecipeKnobSpec> seen = new LinkedHashMap<>();
		for (RecipeKnobSpec knob : this.knobs) {
			if (seen.put(knob.id(), knob) != null) {
				throw new IllegalArgumentException("Duplicate knob '" + knob.id() + "' in recipe " + this.id);
			}
		}
		for (RecipeKnobSpec knob : this.knobs) {
			if (knob.isConditional() && !seen.containsKey(knob.condition().knobId())) {
				throw new IllegalArgumentException("Conditional knob '" + knob.id() + "' references unknown '"
						+ knob.condition().knobId() + "' in recipe " + this.id);
			}
		}
	}

	public String id() {
		return id;
	}

	public String titleKey() {
		return titleKey;
	}

	public String descriptionKey() {
		return descriptionKey;
	}

	public String roleKey() {
		return roleKey;
	}

	/** Default display name used for new spell names; labels are metadata only. */
	public String displayName() {
		return displayName;
	}

	public String defaultName() {
		return displayName;
	}

	public boolean preset() {
		return preset;
	}

	public @Nullable String templateId() {
		return templateId;
	}

	public List<Identifier> compatibleForms() {
		return compatibleForms;
	}

	public List<Identifier> compatibleEffects() {
		return compatibleEffects;
	}

	public List<RecipeKnobSpec> knobs() {
		return knobs;
	}

	public List<RecipeKnobSpec> supportedKnobs() {
		return knobs;
	}

	public List<Identifier> forms() {
		return compatibleForms;
	}

	public List<Identifier> effects() {
		return compatibleEffects;
	}

	public List<Identifier> mutationsFor(@Nullable Identifier effect) {
		return compatibleMutations(effect);
	}

	public @Nullable RecipeKnobSpec knob(String knobId) {
		if (knobId == null) {
			return null;
		}
		for (RecipeKnobSpec knob : knobs) {
			if (knob.id().equals(knobId)) {
				return knob;
			}
		}
		return null;
	}

	public List<Identifier> compatibleMutations(@Nullable Identifier effect) {
		List<Identifier> mutations = new ArrayList<>();
		if (effect == null) {
			return List.of();
		}
		for (MutationRegistry.Definition definition : MutationRegistry.optionsFor(effect)) {
			mutations.add(definition.id());
		}
		return List.copyOf(mutations);
	}

	/** Choice list for a knob, with mutation choices filtered by the selection's effect. */
	public List<RecipeKnobSpec.Choice> choicesFor(String knobId, @Nullable SpellRecipeSelection selection) {
		RecipeKnobSpec spec = knob(knobId);
		if (spec == null) {
			return List.of();
		}
		if (spec.type() == RecipeKnobSpec.Type.WORD_SLOT) {
			if (EFFECT_KNOB.equals(spec.id())) {
				List<RecipeKnobSpec.Choice> choices = new ArrayList<>();
				for (Identifier effect : compatibleEffects) {
					String path = effect.getPath();
					choices.add(new RecipeKnobSpec.Choice(effect.toString(),
							"voicesorcery.word." + path,
							"voicesorcery.word." + path + ".description"));
				}
				return List.copyOf(choices);
			}
			return spec.choices();
		}
		if (spec.type() == RecipeKnobSpec.Type.MUTATION_SLOT) {
			Identifier effect = selection == null ? null : selection.effect();
			if (effect == null) {
				RecipeKnobSpec effectSpec = knob(EFFECT_KNOB);
				if (effectSpec != null) {
					String fallback = effectSpec.defaultString();
					try {
						effect = Identifier.parse(fallback);
					} catch (RuntimeException ignored) {
						effect = compatibleEffects.isEmpty() ? null : compatibleEffects.get(0);
					}
				}
			}
			List<RecipeKnobSpec.Choice> choices = new ArrayList<>();
			choices.add(new RecipeKnobSpec.Choice("",
					"voicesorcery.recipe.knob.mutation.none",
					"voicesorcery.recipe.knob.mutation.none.description"));
			for (Identifier mutation : compatibleMutations(effect)) {
				String path = mutation.getPath();
				choices.add(new RecipeKnobSpec.Choice(mutation.toString(),
						"voicesorcery.mutation." + path,
						"voicesorcery.mutation." + path + ".description"));
			}
			return List.copyOf(choices);
		}
		if (spec.type() == RecipeKnobSpec.Type.CHOICE) {
			return spec.choices();
		}
		if (spec.type() == RecipeKnobSpec.Type.BOOLEAN) {
			return List.of(
					new RecipeKnobSpec.Choice("false", "voicesorcery.advanced.off", ""),
					new RecipeKnobSpec.Choice("true", "voicesorcery.advanced.on", ""));
		}
		return List.of();
	}

	public SpellRecipeSelection defaultSelection() {
		LinkedHashMap<String, Object> values = new LinkedHashMap<>();
		for (RecipeKnobSpec knob : knobs) {
			values.put(knob.id(), knob.defaultValue());
		}
		return new SpellRecipeSelection(id, values);
	}

	SpellProgram buildValidated(SpellRecipeSelection selection) {
		return builder.build(selection);
	}

	/** Builds through the shared catalog validation path; throws on invalid selections. */
	public SpellProgram build(SpellRecipeSelection selection) {
		SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(selection);
		if (!result.success()) {
			throw new IllegalArgumentException("Invalid recipe selection for '" + id + "': " + result.errors());
		}
		return result.program();
	}

	public SpellProgram buildDefaults() {
		return SpellRecipeCatalog.buildDefaults(id);
	}

	public List<Identifier> requiredWords(SpellRecipeSelection selection) {
		SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(selection);
		if (result.success()) {
			return result.requiredWords();
		}
		return SpellWordUsage.requiredWords(buildDefaults());
	}

	public List<Identifier> requiredWords() {
		return SpellWordUsage.requiredWords(buildDefaults());
	}

	public List<Identifier> missingWords(SpellRecipeSelection selection, java.util.Set<Identifier> knownWords) {
		return SpellWordUsage.missingWords(build(selection), knownWords);
	}

	public String defaultRequiredTier() {
		return SpellRecipeCatalog.requiredTier(defaultSelection());
	}

	/** All registry effect words, used as default compatible effect metadata. */
	public static List<Identifier> registryEffects() {
		List<Identifier> effects = new ArrayList<>();
		for (EffectWord word : WordRegistry.effects()) {
			effects.add(word.id());
		}
		return List.copyOf(effects);
	}
}

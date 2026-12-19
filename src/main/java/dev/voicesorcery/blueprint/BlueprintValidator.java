package dev.voicesorcery.blueprint;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.ModifierWord;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Pure validator for forged blueprints and the built-in seed cantrip. It
 * returns every applicable error code instead of mutating or silently dropping
 * illegal draft parts.
 */
public final class BlueprintValidator {
	private final BalanceDefaults balance;
	private final int maxModifiers;

	public BlueprintValidator() {
		this(BalanceDefaults.defaults(), ServerConfig.HARD_MAX_MODIFIERS_PER_BLUEPRINT);
	}

	public BlueprintValidator(BalanceDefaults balance) {
		this(balance, ServerConfig.HARD_MAX_MODIFIERS_PER_BLUEPRINT);
	}

	public BlueprintValidator(BalanceDefaults balance, int maxModifiers) {
		this.balance = Objects.requireNonNull(balance, "balance");
		this.maxModifiers = Math.max(0, Math.min(ServerConfig.HARD_MAX_MODIFIERS_PER_BLUEPRINT, maxModifiers));
	}

	/**
	 * Ownership and cap context. A null {@code knownWords} skips the player
	 * knowledge check; a null {@code wandTier} skips the Weight cap check.
	 */
	public record ValidationContext(Set<Identifier> knownWords, WandTier wandTier) {
		public ValidationContext {
			if (knownWords != null) {
				knownWords = Set.copyOf(knownWords);
			}
		}

		public static ValidationContext allWords(WandTier wandTier) {
			return new ValidationContext(WordRegistry.allIds(), wandTier);
		}

		public static ValidationContext forPlayer(Set<Identifier> knownWords, WandTier wandTier) {
			return new ValidationContext(knownWords, wandTier);
		}
	}

	public record Error(BlueprintError error, String detail) {
		public Error {
			Objects.requireNonNull(error, "error");
		}

		public String code() {
			return error.code();
		}

		public String translationKey() {
			return error.translationKey();
		}
	}

	public record Result(boolean valid, Blueprint canonical, Integer weight, List<Error> errors) {
		public Result {
			Objects.requireNonNull(canonical, "canonical");
			errors = List.copyOf(errors);
		}

		public boolean has(BlueprintError code) {
			return errors.stream().anyMatch(error -> error.error() == code);
		}

		public List<BlueprintError> errorCodes() {
			return errors.stream().map(Error::error).toList();
		}
	}

	/**
	 * Validate a forged-page draft. A draft needs one Form; an Effect is required
	 * unless the Form supports effect-less casting (Blink).
	 */
	public Result validate(Blueprint draft, ValidationContext context) {
		Objects.requireNonNull(draft, "draft");
		ValidationContext ctx = context == null ? new ValidationContext(null, null) : context;
		List<Error> errors = new ArrayList<>();

		if (draft.schema() != BalanceDefaults.BLUEPRINT_SCHEMA_VERSION) {
			add(errors, BlueprintError.UNSUPPORTED_SCHEMA, "schema=" + draft.schema());
		}

		FormWord formWord = resolveForm(draft.form(), errors);
		EffectWord effectWord = resolveEffect(draft.effect(), formWord, errors);
		boolean effectless = draft.effect() == null
				&& formWord != null
				&& formWord.supportsEffectless();
		List<ModifierWord> modifierWords = resolveModifiers(draft, formWord, errors);
		if (draft.modifiers().size() > maxModifiers) {
			add(errors, BlueprintError.MODIFIER_LIMIT_EXCEEDED,
					"modifiers=" + draft.modifiers().size() + ",cap=" + maxModifiers);
		}

		boolean rangeValid = validateRange(draft, formWord, errors);
		boolean sizeValid = validateSize(draft, effectWord, errors);

		if (ctx.knownWords() != null) {
			Set<Identifier> referenced = new LinkedHashSet<>();
			referenced.add(draft.form());
			if (draft.effect() != null) {
				referenced.add(draft.effect());
			}
			referenced.addAll(draft.modifiers());
			for (Identifier id : referenced) {
				if (WordRegistry.isKnown(id) && !ctx.knownWords().contains(id)) {
					add(errors, BlueprintError.WORD_NOT_KNOWN, id.toString());
				}
			}
		}

		MutationRegistry.Definition mutation = resolveMutation(draft, effectWord, errors);
		validateConflicts(draft, modifierWords, mutation, errors);

		Integer weight = null;
		boolean modifiersResolvable = modifierWords.size() == draft.modifiers().size()
				&& !hasDuplicateModifier(draft.modifiers());
		if (formWord != null && (effectWord != null || effectless) && modifiersResolvable
				&& (draft.mutation() == null || mutation != null)) {
			int computed = balance.wordWeight(formWord.id());
			if (effectWord != null) {
				computed += balance.wordWeight(effectWord.id());
			}
			for (ModifierWord modifier : modifierWords) {
				computed += balance.wordWeight(modifier.id());
			}
			computed += draft.rangeLevel() * balance.rangeSurchargePerLevel();
			if (effectWord != null) {
				computed += draft.sizeLevel() * balance.sizeSurchargePerLevel() * balance.effectAreaFactor(effectWord.id());
			}
			if (mutation != null) {
				computed += balance.mutationWeight(mutation.id());
			}
			weight = computed;
			if (rangeValid && sizeValid && ctx.wandTier() != null) {
				WandTier.Caps caps = balance.caps(ctx.wandTier());
				if (computed > caps.weightCap()) {
					add(errors, BlueprintError.WEIGHT_CAP_EXCEEDED,
							"weight=" + computed + ",cap=" + caps.weightCap());
				}
			}
		}

		return new Result(errors.isEmpty(), draft.canonical(), weight, errors);
	}

	/** Validate a forged draft with every catalogue Word known and no wand cap check. */
	public Result validate(Blueprint draft) {
		return validate(draft, new ValidationContext(null, null));
	}

	/** Validate the fixed built-in Flick cantrip blueprint. */
	public Result validateCantrip(Blueprint draft) {
		Objects.requireNonNull(draft, "draft");
		List<Error> errors = new ArrayList<>();

		if (draft.schema() != BalanceDefaults.BLUEPRINT_SCHEMA_VERSION) {
			add(errors, BlueprintError.UNSUPPORTED_SCHEMA, "schema=" + draft.schema());
		}
		if (!WordRegistry.FLICK.equals(draft.form())) {
			add(errors, BlueprintError.INVALID_CANTRIP_FORM, String.valueOf(draft.form()));
		}
		if (draft.effect() != null) {
			add(errors, BlueprintError.INVALID_CANTRIP_EFFECT, draft.effect().toString());
		}
		if (!draft.modifiers().isEmpty()) {
			add(errors, BlueprintError.INVALID_CANTRIP_MODIFIER, draft.modifiers().toString());
		}
		if (draft.rangeLevel() != 0) {
			add(errors, BlueprintError.INVALID_CANTRIP_RANGE, "range=" + draft.rangeLevel());
		}
		if (draft.sizeLevel() != 0) {
			add(errors, BlueprintError.INVALID_CANTRIP_SIZE, "size=" + draft.sizeLevel());
		}
		if (draft.mutation() != null) {
			add(errors, BlueprintError.INVALID_CANTRIP_MUTATION, draft.mutation().toString());
		}

		Integer weight = errors.isEmpty() ? balance.wordWeight(WordRegistry.FLICK) : null;
		return new Result(errors.isEmpty(), draft.canonical(), weight, errors);
	}

	private FormWord resolveForm(Identifier id, List<Error> errors) {
		if (id == null) {
			add(errors, BlueprintError.MISSING_FORM, "form");
			return null;
		}
		Word word = WordRegistry.get(id).orElse(null);
		if (word == null) {
			add(errors, BlueprintError.UNKNOWN_FORM, id.toString());
			return null;
		}
		if (!(word instanceof FormWord form)) {
			add(errors, BlueprintError.WRONG_CATEGORY_FORM, id + " is " + word.category());
			return null;
		}
		return form;
	}

	private EffectWord resolveEffect(Identifier id, FormWord formWord, List<Error> errors) {
		if (id == null) {
			if (formWord == null || !formWord.supportsEffectless()) {
				add(errors, BlueprintError.MISSING_EFFECT, "effect");
			}
			return null;
		}
		Word word = WordRegistry.get(id).orElse(null);
		if (word == null) {
			add(errors, BlueprintError.UNKNOWN_EFFECT, id.toString());
			return null;
		}
		if (!(word instanceof EffectWord effect)) {
			add(errors, BlueprintError.WRONG_CATEGORY_EFFECT, id + " is " + word.category());
			return null;
		}
		return effect;
	}

	private List<ModifierWord> resolveModifiers(Blueprint draft, FormWord formWord, List<Error> errors) {
		List<ModifierWord> result = new ArrayList<>();
		Set<Identifier> seen = new HashSet<>();
		for (Identifier modifierId : draft.modifiers()) {
			if (modifierId == null) {
				add(errors, BlueprintError.UNKNOWN_MODIFIER, "null");
				continue;
			}
			boolean firstOccurrence = seen.add(modifierId);
			if (!firstOccurrence) {
				add(errors, BlueprintError.DUPLICATE_MODIFIER, modifierId.toString());
				continue;
			}
			Word word = WordRegistry.get(modifierId).orElse(null);
			if (word == null) {
				add(errors, BlueprintError.UNKNOWN_MODIFIER, modifierId.toString());
				continue;
			}
			if (!(word instanceof ModifierWord modifier)) {
				add(errors, BlueprintError.WRONG_CATEGORY_MODIFIER, modifierId + " is " + word.category());
				continue;
			}
			result.add(modifier);
			if (formWord != null && !formWord.supportsModifier(modifier.id())) {
				add(errors, BlueprintError.INCOMPATIBLE_MODIFIER, modifierId + " cannot attach to " + formWord.id());
			}
		}
		return result;
	}

	private static void validateConflicts(
			Blueprint draft,
			List<ModifierWord> modifierWords,
			MutationRegistry.Definition mutation,
			List<Error> errors
	) {
		for (int i = 0; i < modifierWords.size(); i++) {
			ModifierWord first = modifierWords.get(i);
			for (int j = i + 1; j < modifierWords.size(); j++) {
				ModifierWord second = modifierWords.get(j);
				if (modifiersConflict(first.id(), second.id())) {
					add(errors, BlueprintError.MODIFIER_CONFLICT,
							first.id() + " conflicts with " + second.id());
				}
			}
		}
		if (mutation != null
				&& MutationRegistry.SHOCK_CHAIN.equals(mutation.id())
				&& containsModifier(modifierWords, WordRegistry.CHAIN)) {
			add(errors, BlueprintError.MODIFIER_CONFLICT,
					MutationRegistry.SHOCK_CHAIN + " conflicts with " + WordRegistry.CHAIN);
		}
	}

	/** Split conflicts with the three v0.1.4 delivery modifiers. */
	private static boolean modifiersConflict(Identifier first, Identifier second) {
		return (WordRegistry.SPLIT.equals(first) && isSplitConflict(second))
				|| (WordRegistry.SPLIT.equals(second) && isSplitConflict(first));
	}

	private static boolean isSplitConflict(Identifier modifierId) {
		return WordRegistry.PIERCE.equals(modifierId)
				|| WordRegistry.CHAIN.equals(modifierId)
				|| WordRegistry.DETONATE.equals(modifierId);
	}

	private static boolean containsModifier(List<ModifierWord> modifierWords, Identifier modifierId) {
		for (ModifierWord modifier : modifierWords) {
			if (modifier.id().equals(modifierId)) {
				return true;
			}
		}
		return false;
	}

	private boolean validateRange(Blueprint draft, FormWord formWord, List<Error> errors) {
		int range = draft.rangeLevel();
		if (range < balance.minRangeLevel() || range > balance.maxRangeLevel()) {
			add(errors, BlueprintError.RANGE_OUT_OF_BOUNDS, "range=" + range);
			return false;
		}
		if (formWord != null && !formWord.supportsRange() && range != formWord.defaultRangeLevel()) {
			add(errors, BlueprintError.RANGE_DISABLED, "range=" + range);
			return false;
		}
		return true;
	}

	private boolean validateSize(Blueprint draft, EffectWord effectWord, List<Error> errors) {
		int size = draft.sizeLevel();
		if (size < balance.minSizeLevel() || size > balance.maxSizeLevel()) {
			add(errors, BlueprintError.SIZE_OUT_OF_BOUNDS, "size=" + size);
			return false;
		}
		// Size is disabled without an Effect and on Forms that do not support it.
		boolean sizeDisabled = effectWord == null
				|| WordRegistry.form(draft.form()).map(form -> !form.supportsSize()).orElse(false);
		if (sizeDisabled && size != 0) {
			add(errors, BlueprintError.SIZE_DISABLED, "size=" + size);
			return false;
		}
		return true;
	}

	private MutationRegistry.Definition resolveMutation(Blueprint draft, EffectWord effectWord, List<Error> errors) {
		if (draft.mutation() == null) {
			return null;
		}
		MutationRegistry.Definition definition = MutationRegistry.get(draft.mutation()).orElse(null);
		if (definition == null) {
			add(errors, BlueprintError.UNKNOWN_MUTATION, draft.mutation().toString());
			return null;
		}
		if (effectWord == null || !definition.primaryEffect().equals(effectWord.id())) {
			add(errors, BlueprintError.MUTATION_INCOMPATIBLE,
					draft.mutation() + " is not an option for " + draft.effect());
			return null;
		}
		return definition;
	}

	private static boolean hasDuplicateModifier(List<Identifier> modifiers) {
		Set<Identifier> seen = new HashSet<>();
		for (Identifier id : modifiers) {
			if (!seen.add(id)) {
				return true;
			}
		}
		return false;
	}

	private static void add(List<Error> errors, BlueprintError error, String detail) {
		errors.add(new Error(error, detail));
	}
}

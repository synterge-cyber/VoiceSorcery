package dev.voicesorcery.blueprint;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueprintValidatorTest {
	private final BlueprintValidator validator = new BlueprintValidator();
	private final Identifier unknown = Identifier.parse("voicesorcery:unknown");

	@Test
	void acceptsBasicForgedBlueprint() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		BlueprintValidator.Result result = validator.validate(blueprint);
		assertTrue(result.valid());
		assertEquals(List.of(), result.errors());
		assertEquals(4, result.weight());
		assertEquals(blueprint, result.canonical());
	}

	@Test
	void forgedPagesRequireExactlyOneFormAndOneEffect() {
		assertError(BlueprintError.MISSING_FORM, Blueprint.forged(null, WordRegistry.EMBER));
		assertError(BlueprintError.MISSING_EFFECT, Blueprint.forged(WordRegistry.FLICK, null));
		assertError(BlueprintError.MISSING_EFFECT, Blueprint.forged(WordRegistry.WARD, null));
		assertError(BlueprintError.MISSING_FORM, new Blueprint(1, null, null, List.of(), 0, 0, null));
		assertTrue(validator.validate(new Blueprint(1, null, null, List.of(), 0, 0, null))
				.errors().stream().map(BlueprintValidator.Error::error).toList()
				.containsAll(List.of(BlueprintError.MISSING_FORM, BlueprintError.MISSING_EFFECT)));
	}

	@Test
	void effectlessBlinkIsValidAndWeighedFromFormModifiersAndRangeOnly() {
		Blueprint base = Blueprint.forged(WordRegistry.BLINK, null);
		BlueprintValidator.Result baseResult = validator.validate(base);
		assertTrue(baseResult.valid());
		assertEquals(List.of(), baseResult.errors());
		assertEquals(3, baseResult.weight());
		assertFalse(baseResult.canonical().isCantrip());

		BlueprintValidator.Result rangeOne = validator.validate(base.withRangeLevel(1));
		assertTrue(rangeOne.valid());
		assertEquals(4, rangeOne.weight());

		BlueprintValidator.Result rangeTwo = validator.validate(base.withRangeLevel(2));
		assertTrue(rangeTwo.valid());
		assertEquals(5, rangeTwo.weight());

		assertError(BlueprintError.SIZE_DISABLED, base.withSizeLevel(1));
		assertError(BlueprintError.MUTATION_INCOMPATIBLE, base.withMutation(MutationRegistry.CINDER));
		assertError(BlueprintError.INCOMPATIBLE_MODIFIER, base.withAddedModifier(WordRegistry.SPLIT));

		// Word ownership check still covers the Form and never introduces null.
		BlueprintValidator.Result unknown = validator.validate(base,
				BlueprintValidator.ValidationContext.forPlayer(Set.of(WordRegistry.FLICK), WandTier.APPRENTICE));
		assertTrue(unknown.has(BlueprintError.WORD_NOT_KNOWN));
		assertEquals(1, unknown.errors().size());
		assertEquals("voicesorcery:blink", unknown.errors().get(0).detail());
	}

	@Test
	void rejectsUnsupportedSchema() {
		assertError(BlueprintError.UNSUPPORTED_SCHEMA,
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER).withSchema(0));
		assertError(BlueprintError.UNSUPPORTED_SCHEMA,
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER).withSchema(2));
	}

	@Test
	void rejectsUnknownWordsWithSpecificCodes() {
		assertError(BlueprintError.UNKNOWN_FORM, Blueprint.forged(unknown, WordRegistry.EMBER));
		assertError(BlueprintError.UNKNOWN_EFFECT, Blueprint.forged(WordRegistry.FLICK, unknown));
		assertError(BlueprintError.UNKNOWN_MODIFIER,
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(unknown), 0, 0));
	}

	@Test
	void rejectsEveryWrongCategoryCombination() {
		for (Word word : WordRegistry.all()) {
			if (word.category() != dev.voicesorcery.word.WordCategory.FORM) {
				Blueprint draft = Blueprint.forged(word.id(), WordRegistry.EMBER);
				assertTrue(validator.validate(draft).has(BlueprintError.WRONG_CATEGORY_FORM),
						"form field accepted " + word.id());
			}
			if (word.category() != dev.voicesorcery.word.WordCategory.EFFECT) {
				Blueprint draft = Blueprint.forged(WordRegistry.FLICK, word.id());
				assertTrue(validator.validate(draft).has(BlueprintError.WRONG_CATEGORY_EFFECT),
						"effect field accepted " + word.id());
			}
			if (word.category() != dev.voicesorcery.word.WordCategory.MODIFIER) {
				Blueprint draft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(word.id()), 0, 0);
				assertTrue(validator.validate(draft).has(BlueprintError.WRONG_CATEGORY_MODIFIER),
						"modifier field accepted " + word.id());
			}
		}
	}

	@Test
	void splitIsLegalOnlyOnFlickAndRejectedElsewhere() {
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.SPLIT), 0, 0)).valid());
		assertError(BlueprintError.INCOMPATIBLE_MODIFIER,
				Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(WordRegistry.SPLIT), 0, 0));
		assertError(BlueprintError.INCOMPATIBLE_MODIFIER,
				Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE, List.of(WordRegistry.SPLIT), 0, 0));
	}

	@Test
	void perFormModifierMetadataAndNewWordsValidate() {
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.CONE, WordRegistry.QUAKE)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.BEAM, WordRegistry.GALE,
				List.of(WordRegistry.PIERCE), 1, 0)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.BEAM, WordRegistry.RIME,
				List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), 0, 1)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.WARD, WordRegistry.QUAKE,
				List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), 0, 0)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE)
				.withMutation(MutationRegistry.AFTERSHOCK)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE)
				.withMutation(MutationRegistry.FAULT_LINE)).valid());

		assertError(BlueprintError.INCOMPATIBLE_MODIFIER,
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER, List.of(WordRegistry.SPLIT), 0, 0));
		assertError(BlueprintError.INCOMPATIBLE_MODIFIER,
				Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER, List.of(WordRegistry.PIERCE), 0, 0));
		assertError(BlueprintError.INCOMPATIBLE_MODIFIER,
				Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER, List.of(WordRegistry.DETONATE), 0, 0));
		assertError(BlueprintError.INCOMPATIBLE_MODIFIER,
				Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(WordRegistry.PIERCE), 0, 0));
	}

	@Test
	void modifierLimitConflictsAndShockChainMutationConflictAreExplicit() {
		BlueprintValidator capped = new BlueprintValidator(BalanceDefaults.defaults(), 1);
		Blueprint one = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.PIERCE), 0, 0);
		assertTrue(capped.validate(one).valid());
		Blueprint two = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0);
		assertTrue(validator.validate(two).valid());
		assertTrue(capped.validate(two).has(BlueprintError.MODIFIER_LIMIT_EXCEEDED));
		Blueprint three = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.CHAIN, WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0);
		assertError(BlueprintError.MODIFIER_LIMIT_EXCEEDED, three);

		for (Identifier conflict : List.of(WordRegistry.PIERCE, WordRegistry.CHAIN, WordRegistry.DETONATE)) {
			Blueprint draft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.SPLIT, conflict), 0, 0);
			BlueprintValidator.Result result = validator.validate(draft);
			assertTrue(result.has(BlueprintError.MODIFIER_CONFLICT), "Split must conflict with " + conflict);
			assertTrue(result.errors().stream().anyMatch(error -> error.error() == BlueprintError.MODIFIER_CONFLICT
					&& error.detail().contains("voicesorcery:split")
					&& error.detail().contains(conflict.toString())));
		}

		Blueprint shockChainModifier = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK,
				List.of(WordRegistry.CHAIN), 0, 0).withMutation(MutationRegistry.SHOCK_CHAIN);
		BlueprintValidator.Result result = validator.validate(shockChainModifier);
		assertTrue(result.has(BlueprintError.MODIFIER_CONFLICT));
		assertTrue(result.errors().stream().anyMatch(error -> error.error() == BlueprintError.MODIFIER_CONFLICT
				&& error.detail().contains("voicesorcery:shock_chain")
				&& error.detail().contains("voicesorcery:chain")));

		// Overload + Chain modifier and Flare + Detonate are allowed.
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK,
				List.of(WordRegistry.CHAIN), 0, 0).withMutation(MutationRegistry.OVERLOAD)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0).withMutation(MutationRegistry.FLARE)).valid());
	}

	@Test
	void duplicateModifiersAreRejected() {
		Blueprint draft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.SPLIT, WordRegistry.SPLIT), 0, 0);
		BlueprintValidator.Result result = validator.validate(draft);
		assertTrue(result.has(BlueprintError.DUPLICATE_MODIFIER));
		assertFalse(result.valid());
	}

	@Test
	void dialBoundsAreZeroToTwo() {
		for (int level = 0; level <= 2; level++) {
			assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), level, 0)).valid());
			assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, level)).valid());
		}
		assertError(BlueprintError.RANGE_OUT_OF_BOUNDS, Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), -1, 0));
		assertError(BlueprintError.RANGE_OUT_OF_BOUNDS, Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 3, 0));
		assertError(BlueprintError.SIZE_OUT_OF_BOUNDS, Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, -1));
		assertError(BlueprintError.SIZE_OUT_OF_BOUNDS, Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 3));
	}

	@Test
	void disabledDialsMustStayAtDefaultLevel() {
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 0)).valid());
		assertError(BlueprintError.RANGE_DISABLED, Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 1, 0));
		assertError(BlueprintError.RANGE_DISABLED, Blueprint.forged(WordRegistry.WARD, WordRegistry.GALE, List.of(), 2, 0));
		assertError(BlueprintError.SIZE_DISABLED, Blueprint.forged(WordRegistry.FLICK, null, List.of(), 0, 1));
	}

	@Test
	void rejectsWordsNotKnownByThePlayer() {
		Blueprint draft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 0);
		BlueprintValidator.Result result = validator.validate(draft,
				BlueprintValidator.ValidationContext.forPlayer(Set.of(WordRegistry.FLICK, WordRegistry.EMBER), WandTier.APPRENTICE));
		assertTrue(result.has(BlueprintError.WORD_NOT_KNOWN));
		assertEquals("voicesorcery:rime", result.errors().stream()
				.filter(error -> error.error() == BlueprintError.WORD_NOT_KNOWN)
				.findFirst().orElseThrow().detail());

		BlueprintValidator.Result known = validator.validate(draft,
				BlueprintValidator.ValidationContext.forPlayer(WordRegistry.allIds(), WandTier.APPRENTICE));
		assertTrue(known.valid());
		assertTrue(validator.validate(draft, BlueprintValidator.ValidationContext.allWords(WandTier.APPRENTICE)).valid());
	}

	@Test
	void enforcesWeightCapBoundariesPerWandTier() {
		BlueprintValidator.ValidationContext apprentice = BlueprintValidator.ValidationContext.allWords(WandTier.APPRENTICE);
		BlueprintValidator.ValidationContext adept = BlueprintValidator.ValidationContext.allWords(WandTier.ADEPT);

		// Flick(1) + Ember(2) + range2 + size1 = 6 -> exactly at Apprentice cap.
		Blueprint atCap = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 2, 1);
		assertEquals(6, validator.validate(atCap, apprentice).weight());
		assertTrue(validator.validate(atCap, apprentice).valid());

		// + one more size level = 7 -> over Apprentice cap, still under Adept cap.
		Blueprint overCap = atCap.withSizeLevel(2);
		assertEquals(7, validator.validate(overCap, apprentice).weight());
		assertError(BlueprintError.WEIGHT_CAP_EXCEEDED, overCap, apprentice);
		assertTrue(validator.validate(overCap, adept).valid());
	}

	@Test
	void mutationsValidateAgainstPrimaryEffectAndCountTowardCap() {
		Blueprint base = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.SPLIT), 2, 2); // weight 1+2+2+2+2 = 9
		BlueprintValidator.ValidationContext adept = BlueprintValidator.ValidationContext.allWords(WandTier.ADEPT);
		assertEquals(9, validator.validate(base, adept).weight());

		Blueprint withCinder = base.withMutation(MutationRegistry.CINDER); // +1 = 10
		assertEquals(10, validator.validate(withCinder, adept).weight());
		assertTrue(validator.validate(withCinder, adept).valid());

		Blueprint withFlare = base.withMutation(MutationRegistry.FLARE); // +2 = 11 > Adept cap 10
		assertEquals(11, validator.validate(withFlare, adept).weight());
		assertError(BlueprintError.WEIGHT_CAP_EXCEEDED, withFlare, adept);

		assertError(BlueprintError.UNKNOWN_MUTATION, base.withMutation(unknown), adept);
		assertError(BlueprintError.MUTATION_INCOMPATIBLE,
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 0, 0).withMutation(MutationRegistry.CINDER), adept);
		assertError(BlueprintError.MUTATION_INCOMPATIBLE,
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 0).withMutation(MutationRegistry.GUST), adept);
	}

	@Test
	void canonicisesModifierOrderAfterValidation() {
		Blueprint unsorted = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(unknown, WordRegistry.SPLIT), 0, 0);
		BlueprintValidator.Result result = validator.validate(unsorted);
		assertFalse(result.valid());
		assertEquals(List.of(WordRegistry.SPLIT, unknown), result.canonical().modifiers());
	}

	@Test
	void validatesBuiltInCantrip() {
		Blueprint cantrip = Blueprint.cantrip();
		BlueprintValidator.Result result = validator.validateCantrip(cantrip);
		assertTrue(result.valid());
		assertEquals(1, result.weight());
		assertTrue(validator.validate(cantrip).has(BlueprintError.MISSING_EFFECT));
		assertError(BlueprintError.MISSING_EFFECT, cantrip);

		assertCantripError(BlueprintError.UNSUPPORTED_SCHEMA, cantrip.withSchema(2));
		assertCantripError(BlueprintError.INVALID_CANTRIP_FORM, cantrip.withForm(WordRegistry.WARD));
		assertCantripError(BlueprintError.INVALID_CANTRIP_EFFECT, cantrip.withEffect(WordRegistry.EMBER));
		assertCantripError(BlueprintError.INVALID_CANTRIP_MODIFIER, cantrip.withAddedModifier(WordRegistry.SPLIT));
		assertCantripError(BlueprintError.INVALID_CANTRIP_RANGE, cantrip.withRangeLevel(1));
		assertCantripError(BlueprintError.INVALID_CANTRIP_SIZE, cantrip.withSizeLevel(1));
		assertCantripError(BlueprintError.INVALID_CANTRIP_MUTATION, cantrip.withMutation(MutationRegistry.CINDER));
	}

	@Test
	void usesBalanceOverridesForCapsAndWeights() {
		BalanceDefaults overridden = BalanceDefaults.builder()
				.wandCaps(WandTier.APPRENTICE, new WandTier.Caps(5, 100, 3, 1))
				.wordWeight(WordRegistry.FLICK, 2)
				.build();
		BlueprintValidator custom = new BlueprintValidator(overridden);
		Blueprint draft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 0);
		BlueprintValidator.Result result = custom.validate(draft,
				BlueprintValidator.ValidationContext.allWords(WandTier.APPRENTICE));
		assertEquals(4, result.weight());
		assertTrue(result.valid());
		// Flick(2) + Ember(2) + range1 = 5 hits new cap; range2 = 6 exceeds it.
		BlueprintValidator.ValidationContext ctx = BlueprintValidator.ValidationContext.allWords(WandTier.APPRENTICE);
		assertEquals(5, custom.validate(draft.withRangeLevel(1), ctx).weight());
		assertTrue(custom.validate(draft.withRangeLevel(1), ctx).valid());
		assertTrue(custom.validate(draft.withRangeLevel(2), ctx).has(BlueprintError.WEIGHT_CAP_EXCEEDED));
	}

	private void assertError(BlueprintError code, Blueprint draft) {
		assertError(code, draft, null);
	}

	private void assertError(BlueprintError code, Blueprint draft, BlueprintValidator.ValidationContext context) {
		BlueprintValidator.Result result = context == null ? validator.validate(draft) : validator.validate(draft, context);
		assertFalse(result.valid(), "expected " + code + " for " + draft);
		assertTrue(result.has(code), "expected " + code + " but got " + result.errorCodes());
	}

	private void assertCantripError(BlueprintError code, Blueprint draft) {
		BlueprintValidator.Result result = validator.validateCantrip(draft);
		assertFalse(result.valid());
		assertTrue(result.has(code), "expected " + code + " but got " + result.errorCodes());
	}
}

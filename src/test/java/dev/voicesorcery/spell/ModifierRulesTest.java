package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintError;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.modifiers.SplitModifier;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.ModifierWord;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

final class ModifierRulesTest {
	private final BlueprintValidator validator = new BlueprintValidator();

	@Test
	void formModifierMatrixMatchesTheSettledCompatibilityTable() {
		Map<Identifier, Set<Identifier>> expected = Map.of(
				WordRegistry.FLICK, Set.of(WordRegistry.SPLIT, WordRegistry.PIERCE,
						WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.WARD, Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.BLINK, Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.BEAM, Set.of(WordRegistry.PIERCE, WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.CONE, Set.of(WordRegistry.CHAIN),
				WordRegistry.AURA, Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.ZONE, Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.SIGIL, Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.SKYFALL, Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE));
		for (FormWord form : WordRegistry.forms()) {
			for (ModifierWord modifier : WordRegistry.modifiers()) {
				boolean compatible = expected.get(form.id()).contains(modifier.id());
				assertEquals(compatible, form.supportsModifier(modifier.id()),
						form.id() + " x " + modifier.id());
				Blueprint draft = Blueprint.forged(form.id(), WordRegistry.EMBER,
						List.of(modifier.id()), 0, 0);
				BlueprintValidator.Result result = validator.validate(draft);
				assertEquals(compatible, result.valid(), form.id() + " x " + modifier.id() + " -> " + result.errors());
				if (!compatible) {
					assertTrue(result.has(BlueprintError.INCOMPATIBLE_MODIFIER));
				}
			}
		}
	}

	@Test
	void everyModifierIsCompatibleWithMoreThanOneFormExceptDocumentedSplit() {
		for (ModifierWord modifier : WordRegistry.modifiers()) {
			int supporting = 0;
			for (FormWord form : WordRegistry.forms()) {
				if (form.supportsModifier(modifier.id())) {
					supporting++;
				}
			}
			if (WordRegistry.SPLIT.equals(modifier.id())) {
				assertEquals(1, supporting, "Split is the documented projectile-only exception in v0.1.4");
				assertEquals(Set.of(WordRegistry.FLICK), WordRegistry.formsSupporting(modifier.id()));
			} else {
				assertTrue(supporting > 1, modifier.id() + " must attach to more than one Form");
			}
		}
	}

	@Test
	void everyFormWorksWithEveryEffectOnItsCompatibleModifiersAndCombinations() {
		List<Identifier> effects = List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
				WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE);
		for (FormWord form : WordRegistry.forms()) {
			for (Identifier effect : effects) {
				assertTrue(validator.validate(Blueprint.forged(form.id(), effect)).valid(),
						form.id() + " + " + effect + " should be valid");
				for (ModifierWord modifier : WordRegistry.modifiers()) {
					if (!form.supportsModifier(modifier.id())) {
						continue;
					}
					BlueprintValidator.Result result = validator.validate(Blueprint.forged(
							form.id(), effect, List.of(modifier.id()), 0, 0));
					assertTrue(result.valid(), form.id() + " + " + effect + " + " + modifier.id()
							+ " -> " + result.errors());
				}
			}
		}

		// Allowed pairs among non-conflicting compatible forms.
		List<Blueprint> allowedPairs = List.of(
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
						List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE,
						List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), 0, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK,
						List.of(WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0),
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
						List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0),
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.RIME,
						List.of(WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0),
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.REND,
						List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), 0, 0),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.SHOCK,
						List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), 0, 0),
				Blueprint.forged(WordRegistry.BLINK, WordRegistry.QUAKE,
						List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), 0, 0)
		);
		for (Blueprint pair : allowedPairs) {
			BlueprintValidator.Result result = validator.validate(pair);
			assertTrue(result.valid(), pair + " -> " + result.errors());
			assertEquals(pair.canonical(), result.canonical());
		}
	}

	@Test
	void conflictsAndLimitsAreEnforcedWithoutChangingCanonicalOrdering() {
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.CHAIN, WordRegistry.PIERCE), 0, 0)).valid());
		assertFalse(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.CHAIN, WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0)).valid());
		assertTrue(validator.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.CHAIN, WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0))
				.has(BlueprintError.MODIFIER_LIMIT_EXCEEDED));

		for (Identifier conflicting : List.of(WordRegistry.PIERCE, WordRegistry.CHAIN, WordRegistry.DETONATE)) {
			BlueprintValidator.Result result = validator.validate(Blueprint.forged(
					WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.SPLIT, conflicting), 0, 0));
			assertTrue(result.has(BlueprintError.MODIFIER_CONFLICT), "Split conflicts with " + conflicting);
		}

		Blueprint shockMutation = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK,
				List.of(WordRegistry.CHAIN), 0, 0).withMutation(MutationRegistry.SHOCK_CHAIN);
		assertTrue(validator.validate(shockMutation).has(BlueprintError.MODIFIER_CONFLICT));
		Blueprint overloadChain = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK,
				List.of(WordRegistry.CHAIN), 0, 0).withMutation(MutationRegistry.OVERLOAD);
		assertTrue(validator.validate(overloadChain).valid(), "Shock Overload may take the Chain modifier");
		Blueprint flareDetonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0).withMutation(MutationRegistry.FLARE);
		assertTrue(validator.validate(flareDetonate).valid(), "Flare + Detonate is additive and allowed");

		// Canonical sorted modifier ordering is unchanged for multiple modifiers.
		Blueprint unsorted = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.CHAIN, WordRegistry.PIERCE), 0, 0);
		assertEquals(List.of(WordRegistry.CHAIN, WordRegistry.PIERCE),
				validator.validate(unsorted).canonical().modifiers());
	}

	@Test
	void serverConfigModifierCapPlumbsIntoValidator() {
		ServerConfig config = new ServerConfig();
		config.caps.maxModifiersPerBlueprint = 1;
		BlueprintValidator capped = new BlueprintValidator(
				BalanceDefaults.defaults(), config.caps.maxModifiersPerBlueprint);
		Blueprint two = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0);
		assertTrue(capped.validate(two).has(BlueprintError.MODIFIER_LIMIT_EXCEEDED));
		config.caps.maxModifiersPerBlueprint = 0;
		BlueprintValidator none = new BlueprintValidator(
				BalanceDefaults.defaults(), config.caps.maxModifiersPerBlueprint);
		Blueprint one = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.SPLIT), 0, 0);
		assertTrue(none.validate(one).has(BlueprintError.MODIFIER_LIMIT_EXCEEDED));
		assertTrue(none.validate(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)).valid());
	}

	@Test
	void splitRuntimeGateUsesProjectileAndCompatibilityMetadata() {
		Identifier debugForm = Identifier.fromNamespaceAndPath("voicesorcery", "debug_projectile_form");
		FormWord futureProjectile = new FormWord(debugForm, 1, Word.Source.RESEARCH,
				true, true, false, true, Set.of(WordRegistry.SPLIT));
		FormWord nonProjectile = new FormWord(Identifier.fromNamespaceAndPath("voicesorcery", "debug_ray_form"),
				1, Word.Source.RESEARCH, true, true, false, false, Set.of(WordRegistry.SPLIT));
		FormWord projectileWithoutSplit = new FormWord(
				Identifier.fromNamespaceAndPath("voicesorcery", "debug_plain_projectile"),
				1, Word.Source.RESEARCH, true, true, false, true, Set.of());

		assertTrue(SplitModifier.supportsSplit(futureProjectile));
		assertTrue(SplitModifier.shouldSplit(futureProjectile, List.of(WordRegistry.SPLIT)));
		assertFalse(SplitModifier.shouldSplit(futureProjectile, List.of()));
		assertFalse(SplitModifier.supportsSplit(nonProjectile));
		assertFalse(SplitModifier.shouldSplit(nonProjectile, List.of(WordRegistry.SPLIT)));
		assertFalse(SplitModifier.shouldSplit(projectileWithoutSplit, List.of(WordRegistry.SPLIT)));
		assertFalse(SplitModifier.supportsSplit(null));
		assertFalse(SplitModifier.shouldSplit((Blueprint) null));

		assertTrue(SplitModifier.shouldSplit(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.SPLIT), 0, 0)));
		assertFalse(SplitModifier.shouldSplit(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)));
		assertFalse(SplitModifier.shouldSplit(Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
				List.of(WordRegistry.SPLIT), 0, 0)), "Beam metadata does not declare Split");
	}

	@Test
	void oldV013BlueprintsValidateIdentically() {
		assertTrue(validator.validateCantrip(Blueprint.cantrip()).valid());
		List<Blueprint> oldPages = List.of(
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.SPLIT), 0, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 1, 0),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 0),
				Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE, List.of(), 1, 0),
				Blueprint.forged(WordRegistry.BLINK, null, List.of(), 2, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK, List.of(), 0, 0)
						.withMutation(MutationRegistry.SHOCK_CHAIN),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.SHOCK, List.of(), 0, 1)
						.withMutation(MutationRegistry.SHOCK_CHAIN),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND, List.of(), 1, 0)
						.withMutation(MutationRegistry.DEEP_CUT),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 2, 1)
						.withMutation(MutationRegistry.CINDER)
		);
		for (Blueprint page : oldPages) {
			BlueprintValidator.Result result = validator.validate(page);
			assertTrue(result.valid(), page + " -> " + result.errors());
			assertEquals(page.canonical(), result.canonical());
		}
	}
}

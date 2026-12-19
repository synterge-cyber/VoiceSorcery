package dev.voicesorcery.progression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.ModifierWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class TrialSelectionTest {
	@Test
	void everyValidV014PageGetsThreeApplicableTrialsWithTwoAverage() {
		List<Blueprint> pages = validBlueprints();
		assertTrue(pages.size() >= 150, "expected a broad v0.1.4 blueprint enumeration, got " + pages.size());
		int index = 0;
		for (Blueprint blueprint : pages) {
			UUID pageId = new UUID(0x51A7_0000_0000L + index, 0x4000_8000_0000L + index);
			index++;
			List<Identifier> first = TrialService.selectTrials(pageId, blueprint);
			List<Identifier> second = TrialService.selectTrials(pageId, blueprint);
			assertEquals(first, second, "selection must be deterministic for " + blueprint);
			assertEquals(3, first.size(), "exactly three trials for " + blueprint);
			assertEquals(3, new HashSet<>(first).size(), "trials must be distinct for " + blueprint);
			int average = 0;
			for (Identifier trialId : first) {
				TrialDefinition definition = TrialDefinition.byId(trialId);
				assertTrue(definition != null, "known trial id for " + blueprint);
				assertTrue(definition.isApplicable(blueprint), trialId + " must be applicable to " + blueprint);
				if (definition.averageCompletable()) {
					average++;
				}
			}
			assertTrue(average >= 2, "at least two average-completable trials for " + blueprint + ": " + first);
		}
	}

	@Test
	void oldV013PageSelectionsAreByteIdentical() {
		List<Blueprint> oldPages = new ArrayList<>();
		BlueprintValidator validator = new BlueprintValidator();
		for (FormWord form : List.of(WordRegistry.FLICK_WORD, WordRegistry.WARD_WORD, WordRegistry.BLINK_WORD)) {
			for (EffectWord effect : List.of(WordRegistry.EMBER_WORD, WordRegistry.GALE_WORD,
					WordRegistry.RIME_WORD, WordRegistry.SHOCK_WORD, WordRegistry.REND_WORD)) {
				List<List<Identifier>> modifiers = new ArrayList<>();
				modifiers.add(List.of());
				if (WordRegistry.FLICK.equals(form.id())) {
					modifiers.add(List.of(WordRegistry.SPLIT));
				}
				for (List<Identifier> mods : modifiers) {
					int maxRange = form.supportsRange() ? 2 : 0;
					int maxSize = form.supportsSize() ? 2 : 0;
					for (int range = 0; range <= maxRange; range++) {
						for (int size = 0; size <= maxSize; size++) {
							Blueprint bp = Blueprint.forged(form.id(), effect.id(), mods, range, size);
							if (validator.validate(bp).valid()) {
								oldPages.add(bp);
							}
						}
					}
				}
			}
		}
		assertTrue(oldPages.size() >= 100);
		int index = 0;
		for (Blueprint blueprint : oldPages) {
			UUID pageId = new UUID(0x0130_0000_0000L + index, 0x4000_8000_0000L + index);
			index++;
			assertEquals(legacySelection(pageId, blueprint), TrialService.selectTrials(pageId, blueprint),
					"v0.1.3 page must keep its exact trial ids: " + blueprint);
		}
	}

	@Test
	void newFormAndQuakeTrialsAreScopedToTheirWords() {
		Blueprint beam = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER);
		Blueprint cone = Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER);
		Blueprint quake = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE);
		Blueprint flickEmber = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);

		assertTrue(TrialDefinition.BEAM_HOSTILE.isApplicable(beam));
		assertFalse(TrialDefinition.BEAM_HOSTILE.isApplicable(cone));
		assertFalse(TrialDefinition.BEAM_HOSTILE.isApplicable(flickEmber));
		assertTrue(TrialDefinition.CONE_HOSTILE.isApplicable(cone));
		assertFalse(TrialDefinition.CONE_HOSTILE.isApplicable(beam));
		assertTrue(TrialDefinition.QUAKE_HOSTILE.isApplicable(quake));
		assertTrue(TrialDefinition.QUAKE_HOSTILE.averageCompletable());
		assertFalse(TrialDefinition.QUAKE_HOSTILE.isApplicable(flickEmber));
		assertTrue(TrialDefinition.KILL_HOSTILE.isApplicable(quake));
		assertTrue(TrialDefinition.KNOCKBACK_HOSTILE.isApplicable(quake));
		assertFalse(TrialDefinition.KNOCKBACK_HOSTILE.isApplicable(flickEmber));
		assertTrue(TrialDefinition.LONG_RANGE_AFFECT.isApplicable(beam));
		assertTrue(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.isApplicable(cone));
		assertTrue(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.isApplicable(quake));
		assertTrue(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.isApplicable(Blueprint.forged(
				WordRegistry.WARD, WordRegistry.EMBER, List.of(WordRegistry.CHAIN), 0, 0)));
		assertTrue(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.isApplicable(Blueprint.forged(
				WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.PIERCE), 0, 0)));
		assertTrue(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.isApplicable(Blueprint.forged(
				WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.DETONATE), 0, 0)));
		assertFalse(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.isApplicable(flickEmber));
		assertFalse(TrialDefinition.BEAM_HOSTILE.isApplicable(Blueprint.forged(WordRegistry.BEAM, null)));
		assertFalse(TrialDefinition.CONE_HOSTILE.isApplicable(Blueprint.forged(WordRegistry.CONE, null)));
	}

	@Test
	void effectlessPagesHaveNoApplicableTrials() {
		Blueprint effectlessBlink = Blueprint.forged(WordRegistry.BLINK, null, List.of(), 1, 0);
		assertTrue(TrialService.selectTrials(UUID.fromString("00000000-0000-4000-8000-000000000001"),
				effectlessBlink).isEmpty());
		for (TrialDefinition definition : TrialDefinition.values()) {
			assertFalse(definition.isApplicable(effectlessBlink));
		}
	}

	@Test
	void inapplicableTrialsAreNeverAssigned() {
		Blueprint galeWard = Blueprint.forged(WordRegistry.WARD, WordRegistry.GALE, List.of(), 0, 0);
		for (int i = 0; i < 50; i++) {
			UUID id = new UUID(0x1000L + i, 0x2000L + i);
			List<Identifier> trials = TrialService.selectTrials(id, galeWard);
			assertFalse(trials.contains(TrialDefinition.KILL_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.LONG_RANGE_AFFECT.id()));
			assertFalse(trials.contains(TrialDefinition.IGNITE_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.SLOW_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.SHOCK_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.BLEED_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.id()));
			assertFalse(trials.contains(TrialDefinition.BEAM_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.CONE_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.QUAKE_HOSTILE.id()));
		}
		Blueprint wardEmber = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 0);
		for (int i = 0; i < 50; i++) {
			List<Identifier> trials = TrialService.selectTrials(new UUID(0x3000L + i, 0x4000L + i), wardEmber);
			assertTrue(TrialDefinition.byId(trials.get(0)).isApplicable(wardEmber));
		}
	}

	@Test
	void shockAndRendTrialsApplyOnlyToTheirEffectsAndExtendKillHostile() {
		Blueprint shock = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK);
		Blueprint rend = Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND);
		Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		Blueprint rime = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME);

		assertTrue(TrialDefinition.SHOCK_HOSTILE.isApplicable(shock));
		assertTrue(TrialDefinition.SHOCK_HOSTILE.averageCompletable());
		assertFalse(TrialDefinition.SHOCK_HOSTILE.isApplicable(rend));
		assertFalse(TrialDefinition.SHOCK_HOSTILE.isApplicable(ember));

		assertTrue(TrialDefinition.BLEED_HOSTILE.isApplicable(rend));
		assertTrue(TrialDefinition.BLEED_HOSTILE.averageCompletable());
		assertFalse(TrialDefinition.BLEED_HOSTILE.isApplicable(shock));
		assertFalse(TrialDefinition.BLEED_HOSTILE.isApplicable(rime));

		assertTrue(TrialDefinition.KILL_HOSTILE.isApplicable(ember));
		assertTrue(TrialDefinition.KILL_HOSTILE.isApplicable(rime));
		assertTrue(TrialDefinition.KILL_HOSTILE.isApplicable(shock));
		assertTrue(TrialDefinition.KILL_HOSTILE.isApplicable(rend));
		assertFalse(TrialDefinition.KILL_HOSTILE.isApplicable(Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE)));

		for (Blueprint blueprint : List.of(shock, rend)) {
			for (int i = 0; i < 50; i++) {
				List<Identifier> trials = TrialService.selectTrials(new UUID(0x5000L + i, 0x6000L + i), blueprint);
				assertEquals(3, trials.size());
				assertEquals(3, Set.copyOf(trials).size());
				for (Identifier trialId : trials) {
					TrialDefinition definition = TrialDefinition.byId(trialId);
					assertTrue(definition != null && definition.isApplicable(blueprint));
				}
				if (blueprint.effect().equals(WordRegistry.SHOCK)) {
					assertFalse(trials.contains(TrialDefinition.BLEED_HOSTILE.id()));
				} else {
					assertFalse(trials.contains(TrialDefinition.SHOCK_HOSTILE.id()));
				}
			}
		}
	}

	private static List<Blueprint> validBlueprints() {
		List<Blueprint> result = new ArrayList<>();
		BlueprintValidator validator = new BlueprintValidator();
		for (FormWord form : WordRegistry.forms()) {
			List<Identifier> compatible = new ArrayList<>();
			for (ModifierWord modifier : WordRegistry.modifiers()) {
				if (form.supportsModifier(modifier.id())) {
					compatible.add(modifier.id());
				}
			}
			List<List<Identifier>> modifierOptions = new ArrayList<>();
			modifierOptions.add(List.of());
			for (Identifier modifier : compatible) {
				modifierOptions.add(List.of(modifier));
			}
			for (int i = 0; i < compatible.size(); i++) {
				for (int j = i + 1; j < compatible.size(); j++) {
					modifierOptions.add(List.of(compatible.get(i), compatible.get(j)));
				}
			}
			for (EffectWord effect : WordRegistry.effects()) {
				for (List<Identifier> modifiers : modifierOptions) {
					int rangeMax = form.supportsRange() ? 2 : 0;
					int sizeMax = form.supportsSize() ? 2 : 0;
					for (int range = 0; range <= rangeMax; range++) {
						for (int size = 0; size <= sizeMax; size++) {
							Blueprint blueprint = Blueprint.forged(form.id(), effect.id(), modifiers, range, size);
							if (validator.validate(blueprint).valid()) {
								result.add(blueprint);
							}
						}
					}
				}
			}
		}
		return result;
	}

	private static List<Identifier> legacySelection(UUID pageId, Blueprint blueprint) {
		List<TrialDefinition> eligible = new ArrayList<>();
		for (TrialDefinition definition : TrialDefinition.values()) {
			if (definition.ordinal() >= TrialDefinition.BEAM_HOSTILE.ordinal()) {
				break;
			}
			if (legacyApplicable(definition, blueprint)) {
				eligible.add(definition);
			}
		}
		List<TrialDefinition> easy = new ArrayList<>();
		for (TrialDefinition definition : eligible) {
			if (definition.averageCompletable()) {
				easy.add(definition);
			}
		}
		Random random = new Random(legacySeed(pageId, blueprint));
		Collections.shuffle(easy, random);
		List<TrialDefinition> selected = new ArrayList<>(3);
		selected.add(easy.get(0));
		selected.add(easy.get(1));
		List<TrialDefinition> remaining = new ArrayList<>(eligible);
		remaining.removeAll(selected);
		Collections.shuffle(remaining, random);
		selected.add(remaining.get(0));
		Collections.shuffle(selected, random);
		return selected.stream().map(TrialDefinition::id).toList();
	}

	private static boolean legacyApplicable(TrialDefinition definition, Blueprint blueprint) {
		Identifier form = blueprint.form();
		Identifier effect = blueprint.effect();
		boolean flick = WordRegistry.FLICK.equals(form);
		boolean ward = WordRegistry.WARD.equals(form);
		boolean blink = WordRegistry.BLINK.equals(form);
		boolean ember = WordRegistry.EMBER.equals(effect);
		boolean gale = WordRegistry.GALE.equals(effect);
		boolean rime = WordRegistry.RIME.equals(effect);
		boolean shock = WordRegistry.SHOCK.equals(effect);
		boolean rend = WordRegistry.REND.equals(effect);
		boolean split = blueprint.modifiers().contains(WordRegistry.SPLIT);
		return switch (definition) {
			case AFFECT_HOSTILE -> true;
			case KILL_HOSTILE -> ember || rime || shock || rend;
			case LONG_RANGE_AFFECT -> flick;
			case AFFECT_TWO_IN_ONE_CAST ->
					(flick && split) || ((flick || blink) && blueprint.sizeLevel() >= 1);
			case CAST_LOW_HEALTH -> true;
			case CAST_IN_NEW_BIOME -> true;
			case IGNITE_HOSTILE -> ember;
			case SLOW_HOSTILE -> rime;
			case KNOCKBACK_HOSTILE -> gale;
			case WARD_BLOCK -> ward;
			case SHOCK_HOSTILE -> shock;
			case BLEED_HOSTILE -> rend;
			default -> false;
		};
	}

	private static long legacySeed(UUID pageId, Blueprint blueprint) {
		long seed = pageId == null ? 0x9E3779B97F4A7C15L
				: pageId.getMostSignificantBits() * 31L + pageId.getLeastSignificantBits();
		seed = seed * 31L + (blueprint.form() == null ? 0 : blueprint.form().hashCode());
		seed = seed * 31L + (blueprint.effect() == null ? 0 : blueprint.effect().hashCode());
		for (Identifier modifier : blueprint.canonical().modifiers()) {
			seed = seed * 31L + modifier.hashCode();
		}
		return seed;
	}
}

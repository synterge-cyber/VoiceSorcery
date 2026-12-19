package dev.voicesorcery.progression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

class TrialSelectionTest {
	@Test
	void everyValidV013PageGetsThreeApplicableTrialsWithTwoAverage() {
		List<Blueprint> pages = validBlueprints();
		assertTrue(pages.size() >= 150, "expected a broad v0.1.3 blueprint enumeration, got " + pages.size());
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
		Blueprint galeFlick = Blueprint.forged(WordRegistry.WARD, WordRegistry.GALE, List.of(), 0, 0);
		for (int i = 0; i < 50; i++) {
			UUID id = new UUID(0x1000L + i, 0x2000L + i);
			List<Identifier> trials = TrialService.selectTrials(id, galeFlick);
			assertFalse(trials.contains(TrialDefinition.KILL_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.LONG_RANGE_AFFECT.id()));
			assertFalse(trials.contains(TrialDefinition.IGNITE_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.SLOW_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.SHOCK_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.BLEED_HOSTILE.id()));
			assertFalse(trials.contains(TrialDefinition.AFFECT_TWO_IN_ONE_CAST.id()));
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
			for (EffectWord effect : WordRegistry.effects()) {
				List<List<Identifier>> modifierOptions = new ArrayList<>();
				modifierOptions.add(List.of());
				if (WordRegistry.FLICK.equals(form.id())) {
					modifierOptions.add(List.of(WordRegistry.SPLIT));
				}
				for (List<Identifier> modifiers : modifierOptions) {
					int rangeMin = form.supportsRange() ? 0 : 0;
					int rangeMax = form.supportsRange() ? 2 : 0;
					int sizeMin = form.supportsSize() ? 0 : 0;
					int sizeMax = form.supportsSize() ? 2 : 0;
					for (int range = rangeMin; range <= rangeMax; range++) {
						for (int size = sizeMin; size <= sizeMax; size++) {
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
}

package dev.voicesorcery.balance;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintError;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CostModelTest {
	private final CostModel costModel = new CostModel();

	@Test
	void flickCantripMatchesCanonicalExample() {
		CostModel.Preview preview = costModel.preview(Blueprint.cantrip());
		assertEquals(1, preview.weight());
		assertEquals(0, preview.aetherCost());
		assertEquals(13, preview.channelTicks());
		assertEquals(25, preview.cooldownTicks());
		assertTrue(preview.effectSummary().contains("cantrip"));
	}

	@Test
	void fireDartMatchesCanonicalExample() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		CostModel.Preview preview = costModel.preview(fireDart);
		assertEquals(4, preview.weight());
		assertEquals(20, preview.aetherCost());
		assertEquals(22, preview.channelTicks());
		assertEquals(40, preview.cooldownTicks());
		assertTrue(preview.effectSummary().contains("Flick"));
		assertTrue(preview.effectSummary().contains("Ember"));
		assertTrue(preview.effectSummary().contains("range 1"));
	}

	@Test
	void fireDartWithSplitMatchesCanonicalExample() {
		Blueprint split = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.SPLIT), 0, 0);
		CostModel.Preview preview = costModel.preview(split);
		assertEquals(5, preview.weight());
		assertEquals(25, preview.aetherCost());
		assertEquals(25, preview.channelTicks());
		assertEquals(45, preview.cooldownTicks());
		assertTrue(preview.effectSummary().contains("Split"));
	}

	@Test
	void frostboltMatchesCanonicalExample() {
		Blueprint frostbolt = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 1, 0);
		CostModel.Preview preview = costModel.preview(frostbolt);
		assertEquals(4, preview.weight());
		assertEquals(20, preview.aetherCost());
		assertEquals(22, preview.channelTicks());
		assertEquals(40, preview.cooldownTicks());
	}

	@Test
	void emberWardMatchesCanonicalExample() {
		Blueprint emberWard = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 0);
		CostModel.Preview preview = costModel.preview(emberWard);
		assertEquals(4, preview.weight());
		assertEquals(20, preview.aetherCost());
		assertEquals(22, preview.channelTicks());
		assertEquals(80, preview.cooldownTicks());
		assertTrue(preview.effectSummary().contains("range disabled"));
	}

	@Test
	void galeBlinkMatchesCanonicalExample() {
		Blueprint galeBlink = Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE, List.of(), 1, 0);
		CostModel.Preview preview = costModel.preview(galeBlink);
		assertEquals(6, preview.weight());
		assertEquals(30, preview.aetherCost());
		assertEquals(28, preview.channelTicks());
		assertEquals(80, preview.cooldownTicks());
		assertTrue(preview.effectSummary().contains("arrival"));
	}

	@Test
	void effectlessBlinkWeightPreviewAndSummaryAreValid() {
		Blueprint blink = Blueprint.forged(WordRegistry.BLINK, null);
		assertEquals(3, costModel.weight(blink));

		CostModel.Preview preview = costModel.preview(blink);
		assertEquals(3, preview.weight());
		assertEquals(15, preview.aetherCost());
		assertEquals(19, preview.channelTicks());
		assertEquals(65, preview.cooldownTicks());
		assertTrue(preview.effectSummary().contains("Blink teleport"));
		assertTrue(preview.effectSummary().contains("range 0"));
		assertTrue(preview.effectSummary().contains("size disabled"));
		assertTrue(preview.effectSummary().contains("no Effect on arrival"));

		Blueprint rangeTwo = blink.withRangeLevel(2);
		assertEquals(5, costModel.weight(rangeTwo));
		CostModel.Preview rangedPreview = costModel.preview(rangeTwo);
		assertEquals(5, rangedPreview.weight());
		assertEquals(25, rangedPreview.aetherCost());
		assertEquals(25, rangedPreview.channelTicks());
		assertEquals(75, rangedPreview.cooldownTicks());
		assertTrue(rangedPreview.effectSummary().contains("range 2"));
		assertTrue(rangedPreview.effectSummary().contains("size disabled"));
	}

	@Test
	void dialSurchargesAndEffectAreaFactorsMatchFormula() {
		Blueprint base = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		assertEquals(3, costModel.weight(base));
		assertEquals(4, costModel.weight(base.withRangeLevel(1)));
		assertEquals(5, costModel.weight(base.withRangeLevel(2)));
		assertEquals(4, costModel.weight(base.withSizeLevel(1)));
		assertEquals(5, costModel.weight(base.withSizeLevel(2)));
		assertEquals(5, costModel.weight(base.withRangeLevel(1).withSizeLevel(1)));
		assertEquals(7, costModel.weight(base.withRangeLevel(2).withSizeLevel(2)));

		for (Identifier effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
				WordRegistry.SHOCK, WordRegistry.REND)) {
			Blueprint draft = Blueprint.forged(WordRegistry.FLICK, effect, List.of(), 2, 2);
			int effectWeight = effect.equals(WordRegistry.SHOCK) ? 3 : 2;
			assertEquals(1 + effectWeight + 2 + 2, costModel.weight(draft));
		}
	}

	@Test
	void shockAndRendCostWeightAndPreviewsIncludeTheirRoles() {
		Blueprint shock = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK);
		Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		CostModel.Preview shockPreview = costModel.preview(shock);
		CostModel.Preview emberPreview = costModel.preview(ember);
		assertEquals(4, shockPreview.weight(), "Flick 1 + Shock 3");
		assertEquals(20, shockPreview.aetherCost());
		assertEquals(22, shockPreview.channelTicks());
		assertEquals(40, shockPreview.cooldownTicks());
		assertTrue(shockPreview.weight() > emberPreview.weight());
		assertTrue(shockPreview.aetherCost() > emberPreview.aetherCost());
		assertTrue(shockPreview.cooldownTicks() > emberPreview.cooldownTicks());
		assertTrue(shockPreview.effectSummary().contains("instant Shock"));
		assertTrue(shockPreview.effectSummary().contains("Chain"));
		assertTrue(shockPreview.effectSummary().contains("Overload"));

		Blueprint chain = shock.withMutation(MutationRegistry.SHOCK_CHAIN);
		CostModel.Preview chainPreview = costModel.preview(chain);
		assertEquals(5, chainPreview.weight());
		assertTrue(chainPreview.effectSummary().contains("Chain"));
		assertTrue(chainPreview.effectSummary().contains("falloff"));
		Blueprint overload = shock.withMutation(MutationRegistry.OVERLOAD);
		CostModel.Preview overloadPreview = costModel.preview(overload);
		assertEquals(6, overloadPreview.weight());
		assertTrue(overloadPreview.effectSummary().contains("Overload"));
		assertTrue(overloadPreview.effectSummary().contains("1.6"));

		Blueprint rend = Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND);
		CostModel.Preview rendPreview = costModel.preview(rend);
		assertEquals(3, rendPreview.weight(), "Flick 1 + Rend 2");
		assertEquals(15, rendPreview.aetherCost());
		assertTrue(rendPreview.effectSummary().contains("Rend"));
		assertTrue(rendPreview.effectSummary().contains("bleed"));
		assertTrue(rendPreview.effectSummary().contains("Deep Cut"));
		assertTrue(rendPreview.effectSummary().contains("Sunder"));

		Blueprint deepCut = rend.withMutation(MutationRegistry.DEEP_CUT);
		assertEquals(5, costModel.weight(deepCut));
		assertTrue(costModel.preview(deepCut).effectSummary().contains("Deep Cut"));
		Blueprint sunder = rend.withMutation(MutationRegistry.SUNDER);
		assertEquals(4, costModel.weight(sunder));
		assertTrue(costModel.preview(sunder).effectSummary().contains("Sunder"));
		assertTrue(costModel.preview(sunder).effectSummary().contains("armor"));

		Blueprint deepChill = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME)
				.withMutation(MutationRegistry.DEEP_CHILL);
		CostModel.Preview rimeDeepChill = costModel.preview(deepChill);
		assertTrue(rimeDeepChill.effectSummary().contains("cold"));
		assertTrue(rimeDeepChill.effectSummary().contains("Freeze"));
		assertTrue(rimeDeepChill.effectSummary().contains("Deep Chill"));
		Blueprint frostbite = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME)
				.withMutation(MutationRegistry.FROSTBITE);
		CostModel.Preview rimeFrostbite = costModel.preview(frostbite);
		assertTrue(rimeFrostbite.effectSummary().contains("Frostbite"));
		assertTrue(rimeFrostbite.effectSummary().contains("shatters"));
	}

	@Test
	void formCooldownBasesAndMutationWeightAreApplied() {
		Blueprint ward = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 2);
		CostModel.Preview wardPreview = costModel.preview(ward);
		assertEquals(6, wardPreview.weight());
		assertEquals(30, wardPreview.aetherCost());
		assertEquals(28, wardPreview.channelTicks());
		assertEquals(90, wardPreview.cooldownTicks());

		Blueprint blink = Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE, List.of(), 2, 0);
		assertEquals(7, costModel.weight(blink));
		assertEquals(50 + 5 * 7, costModel.preview(blink).cooldownTicks());

		// Flick(1) + Ember(2) + Split(2) = 5; Cinder adds 1 -> 6.
		Blueprint mutated = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.SPLIT), 0, 0).withMutation(MutationRegistry.CINDER);
		CostModel.Preview mutatedPreview = costModel.preview(mutated);
		assertEquals(6, mutatedPreview.weight());
		assertEquals(30, mutatedPreview.aetherCost());
		assertEquals(28, mutatedPreview.channelTicks());
		assertEquals(50, mutatedPreview.cooldownTicks());
		assertTrue(mutatedPreview.effectSummary().contains("Cinder"));
		assertTrue(mutatedPreview.effectSummary().contains("+1 Weight"));
	}

	@Test
	void costModelReadsServerConfigOverrides() {
		BalanceDefaults custom = BalanceDefaults.builder()
				.wordWeight(WordRegistry.FLICK, 2)
				.mutationWeight(MutationRegistry.CINDER, 3)
				.formCooldownBaseTicks(WordRegistry.FLICK, 30)
				.rangeSurchargePerLevel(3)
				.sizeSurchargePerLevel(2)
				.effectAreaFactor(WordRegistry.EMBER, 4)
				.aetherPerWeight(10)
				.channelBaseTicks(5)
				.channelTicksPerWeight(2)
				.cooldownTicksPerWeight(4)
				.cantripAetherCost(7)
				.wandCaps(WandTier.APPRENTICE, new WandTier.Caps(8, 100, 3, 1))
				.build();
		CostModel customModel = new CostModel(custom);

		// Flick 2 + Ember 2 + range1*3 + size1*2*4 + Cinder 3 = 18.
		Blueprint draft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 1)
				.withMutation(MutationRegistry.CINDER);
		CostModel.Preview preview = customModel.preview(draft);
		assertEquals(18, preview.weight());
		assertEquals(180, preview.aetherCost());
		assertEquals(5 + 2 * 18, preview.channelTicks());
		assertEquals(30 + 4 * 18, preview.cooldownTicks());

		assertEquals(7, customModel.preview(Blueprint.cantrip()).aetherCost());
		// Custom Flick(2) + Ember(2) = 4 <= cap 8, but with range? cap 8: weight with range1=7 valid, range2=10 invalid.
		BlueprintValidator customValidator = new BlueprintValidator(custom);
		BlueprintValidator.ValidationContext ctx = BlueprintValidator.ValidationContext.allWords(WandTier.APPRENTICE);
		Blueprint noDials = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		assertEquals(4, customValidator.validate(noDials, ctx).weight());
		assertTrue(customValidator.validate(noDials.withRangeLevel(1), ctx).valid());
		assertEquals(7, customValidator.validate(noDials.withRangeLevel(1), ctx).weight());
		assertFalse(customValidator.validate(noDials.withRangeLevel(1).withSizeLevel(1), ctx).valid());
		assertTrue(customValidator.validate(noDials.withRangeLevel(1).withSizeLevel(1), ctx)
				.has(BlueprintError.WEIGHT_CAP_EXCEEDED));
	}

	@Test
	void v014WordsModifiersAndMutationsSummarizeAndPriceCorrectly() {
		Blueprint beam = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER);
		CostModel.Preview beamPreview = costModel.preview(beam);
		assertEquals(5, beamPreview.weight(), "Beam 3 + Ember 2");
		assertEquals(25, beamPreview.aetherCost());
		assertEquals(25, beamPreview.channelTicks(), "10 + 3 * 5");
		assertEquals(55, beamPreview.cooldownTicks(), "Beam base 30 + 5 * 5");
		assertTrue(beamPreview.effectSummary().contains("Beam line"));
		assertTrue(beamPreview.effectSummary().contains("along a bounded line"));
		assertTrue(beamPreview.effectSummary().contains("Ember"));

		Blueprint cone = Blueprint.forged(WordRegistry.CONE, WordRegistry.GALE);
		CostModel.Preview conePreview = costModel.preview(cone);
		assertEquals(4, conePreview.weight(), "Cone 2 + Gale 2");
		assertEquals(55, conePreview.cooldownTicks(), "Cone base 35 + 5 * 4");
		assertTrue(conePreview.effectSummary().contains("Cone blast"));
		assertTrue(conePreview.effectSummary().contains("forward cone"));
		assertTrue(conePreview.effectSummary().contains("Gale"));

		Blueprint quake = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE);
		CostModel.Preview quakePreview = costModel.preview(quake);
		assertEquals(4, quakePreview.weight(), "Flick 1 + Quake 3");
		assertEquals(40, quakePreview.cooldownTicks());
		assertTrue(quakePreview.effectSummary().contains("Quake"));
		assertTrue(quakePreview.effectSummary().contains("physical area impact"));
		assertTrue(quakePreview.effectSummary().contains("stagger"));
		// Quake's area factor 2 doubles size surcharge: Flick 1 + Quake 3 + 1*1*2 = 6.
		assertEquals(6, costModel.weight(quake.withSizeLevel(1)));
		assertEquals(6, costModel.weight(beam.withSizeLevel(1)),
				"Beam 3 + Ember 2 + size 1 * Ember area factor 1");

		Blueprint aftershock = quake.withMutation(MutationRegistry.AFTERSHOCK);
		CostModel.Preview aftershockPreview = costModel.preview(aftershock);
		assertEquals(6, aftershockPreview.weight());
		assertTrue(aftershockPreview.effectSummary().contains("Mutation Aftershock"));
		assertTrue(aftershockPreview.effectSummary().contains("implodes targets"));
		assertTrue(aftershockPreview.effectSummary().contains("delayed second Quake pulse"));
		Blueprint concussion = quake.withMutation(MutationRegistry.CONCUSSION);
		CostModel.Preview concussionPreview = costModel.preview(concussion);
		assertEquals(5, concussionPreview.weight());
		assertTrue(concussionPreview.effectSummary().contains("Mutation Concussion"));
		assertTrue(concussionPreview.effectSummary().contains("Weakness"));

		Blueprint chain = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.CHAIN), 0, 0);
		CostModel.Preview chainPreview = costModel.preview(chain);
		assertEquals(6, chainPreview.weight(), "Flick 1 + Ember 2 + Chain 3");
		assertTrue(chainPreview.effectSummary().contains("Chain: jumps deterministically"));
		Blueprint pierce = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE), 0, 0);
		assertEquals(5, costModel.weight(pierce));
		assertTrue(costModel.preview(pierce).effectSummary().contains("Pierce: passes through"));
		Blueprint detonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0);
		assertEquals(5, costModel.weight(detonate));
		assertTrue(costModel.preview(detonate).effectSummary().contains("Detonate: adds an impact area burst"));

		Blueprint shockChainMutation = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK)
				.withMutation(MutationRegistry.SHOCK_CHAIN);
		String mutationSummary = costModel.preview(shockChainMutation).effectSummary();
		assertTrue(mutationSummary.contains("Mutation Shock Chain"),
				"mutation must be distinguished from the general Chain Modifier");
		assertTrue(!mutationSummary.contains("Chain:"), "Shock Chain mutation is not the Chain Modifier");
	}

	@Test
	void rejectsInvalidBlueprintsForPricing() {
		Identifier unknown = Identifier.parse("voicesorcery:unknown");
		assertThrows(IllegalArgumentException.class,
				() -> costModel.preview(Blueprint.forged(unknown, WordRegistry.EMBER)));
		assertThrows(IllegalArgumentException.class,
				() -> costModel.preview(Blueprint.forged(WordRegistry.FLICK, unknown)));
		assertThrows(IllegalArgumentException.class,
				() -> costModel.preview(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(unknown), 0, 0)));
		assertThrows(IllegalArgumentException.class,
				() -> costModel.preview(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER).withMutation(unknown)));
	}
}

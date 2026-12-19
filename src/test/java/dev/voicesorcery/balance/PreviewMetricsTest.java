package dev.voicesorcery.balance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

final class PreviewMetricsTest {
	private static final double EPSILON = 1.0E-9;
	private static final double PI = Math.PI;

	private final ServerConfig config = new ServerConfig();

	private PreviewMetrics metrics(Blueprint blueprint) {
		return PreviewMetrics.compute(blueprint, config, WandTier.APPRENTICE);
	}

	@Test
	void plainSingleTargetDeliveryAndLegacyAreaRadius() {
		PreviewMetrics ember = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER));
		assertEquals(1, ember.maxTargets());
		assertEquals(0.0, ember.areaBlocks(), EPSILON);
		assertEquals(5.0, ember.expectedTotalDamage(), EPSILON);

		PreviewMetrics sizeOne = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 1));
		assertEquals(1, sizeOne.maxTargets());
		assertEquals(PI * 4.0, sizeOne.areaBlocks(), EPSILON);
		assertEquals(5.0, sizeOne.expectedTotalDamage(), EPSILON);

		PreviewMetrics flare = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 2)
				.withMutation(MutationRegistry.FLARE));
		assertEquals(1, flare.maxTargets());
		assertEquals(PI * 16.0, flare.areaBlocks(), EPSILON, "size 3 + Flare 1 = radius 4");
		assertEquals(5.0, flare.expectedTotalDamage(), EPSILON);

		PreviewMetrics beam = metrics(Blueprint.forged(WordRegistry.BEAM, WordRegistry.GALE));
		assertEquals(1, beam.maxTargets());
		assertEquals(0.0, beam.areaBlocks(), EPSILON);
		assertEquals(0.0, beam.expectedTotalDamage(), EPSILON, "Gale is control-only");

		PreviewMetrics ward = metrics(Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 2));
		assertEquals(1, ward.maxTargets(), "old size-radius Ward pages stay single-target");
		assertEquals(0.0, ward.areaBlocks(), EPSILON);
		assertEquals(5.0, ward.expectedTotalDamage(), EPSILON);
	}

	@Test
	void pierceChainAndLegacyShockMutationCountTargetsAndFalloff() {
		PreviewMetrics pierce = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE), 0, 0));
		assertEquals(3, pierce.maxTargets(), "default pierce target cap");
		assertEquals(0.0, pierce.areaBlocks(), EPSILON);
		assertEquals(5.0 * (1.0 + 0.7 + 0.49), pierce.expectedTotalDamage(), 1.0E-6);

		PreviewMetrics pierceChain = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0));
		assertEquals(5, pierceChain.maxTargets(), "pierce cap 3 + chain default 2 jumps");
		assertEquals(5.0 * (1.0 + 0.7 + 0.49 + 0.65 + 0.65 * 0.65),
				pierceChain.expectedTotalDamage(), 1.0E-6);

		PreviewMetrics beamShock = metrics(Blueprint.forged(WordRegistry.BEAM, WordRegistry.SHOCK,
				List.of(WordRegistry.PIERCE), 0, 0).withMutation(MutationRegistry.OVERLOAD));
		assertEquals(3, beamShock.maxTargets());
		assertEquals(10.0 * 1.6 + 10.0 * 0.7 + 10.0 * 0.49, beamShock.expectedTotalDamage(), 1.0E-6,
				"Overload boosts only the primary target");

		PreviewMetrics legacyShockChain = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK)
				.withMutation(MutationRegistry.SHOCK_CHAIN));
		assertEquals(3, legacyShockChain.maxTargets());
		assertEquals(10.0 + 10.0 * 0.65 + 10.0 * 0.65 * 0.65,
				legacyShockChain.expectedTotalDamage(), 1.0E-6);

		PreviewMetrics blinkShockChain = metrics(Blueprint.forged(WordRegistry.BLINK, WordRegistry.SHOCK)
				.withMutation(MutationRegistry.SHOCK_CHAIN));
		assertEquals(1, blinkShockChain.maxTargets(), "Blink has no primary trigger for the mutation chain");
		assertEquals(10.0, blinkShockChain.expectedTotalDamage(), EPSILON);
	}

	@Test
	void detonateAddsCappedBurstTargetsAndStacksRadiusWithFlare() {
		Blueprint flickDetonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0);
		PreviewMetrics detonate = metrics(flickDetonate);
		assertEquals(1 + 8, detonate.maxTargets());
		assertEquals(PI, detonate.areaBlocks(), EPSILON);
		assertEquals(5.0 * 9.0, detonate.expectedTotalDamage(), EPSILON);

		PreviewMetrics flareDetonate = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 2).withMutation(MutationRegistry.FLARE));
		assertEquals(9, flareDetonate.maxTargets());
		assertEquals(PI * 25.0, flareDetonate.areaBlocks(), EPSILON, "size 3 + Flare 1 + Detonate 1 = radius 5");
		assertEquals(45.0, flareDetonate.expectedTotalDamage(), EPSILON);

		config.spells.maxAreaRadius = 4.0;
		assertEquals(PI * 16.0, metrics(flickDetonate.withSizeLevel(2).withMutation(MutationRegistry.FLARE))
				.areaBlocks(), EPSILON, "combined radius clamps to maxAreaRadius");
		config.spells.maxAreaRadius = 8.0;

		PreviewMetrics beamPierceDetonate = metrics(Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0));
		assertEquals(3 + 8, beamPierceDetonate.maxTargets());
		assertEquals(PI, beamPierceDetonate.areaBlocks(), EPSILON);
		assertEquals(5.0 * (1.0 + 0.7 + 0.49 + 8.0), beamPierceDetonate.expectedTotalDamage(), 1.0E-6);

		PreviewMetrics wardDetonate = metrics(Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0));
		assertEquals(1 + 8, wardDetonate.maxTargets());
		assertEquals(PI, wardDetonate.areaBlocks(), EPSILON);
		assertEquals(45.0, wardDetonate.expectedTotalDamage(), EPSILON);

		PreviewMetrics blinkDetonate = metrics(Blueprint.forged(WordRegistry.BLINK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0));
		assertEquals(8, blinkDetonate.maxTargets(), "Blink arrival burst uses the detonate target cap");
		assertEquals(PI, blinkDetonate.areaBlocks(), EPSILON);
		assertEquals(40.0, blinkDetonate.expectedTotalDamage(), EPSILON);

		PreviewMetrics blinkSizeOne = metrics(Blueprint.forged(WordRegistry.BLINK, WordRegistry.EMBER, List.of(), 0, 1));
		assertEquals(8, blinkSizeOne.maxTargets());
		assertEquals(PI * 4.0, blinkSizeOne.areaBlocks(), EPSILON);
		assertEquals(40.0, blinkSizeOne.expectedTotalDamage(), EPSILON);

		PreviewMetrics blinkPlain = metrics(Blueprint.forged(WordRegistry.BLINK, WordRegistry.EMBER));
		assertEquals(1, blinkPlain.maxTargets());
		assertEquals(0.0, blinkPlain.areaBlocks(), EPSILON);
		assertEquals(5.0, blinkPlain.expectedTotalDamage(), EPSILON);
	}

	@Test
	void coneSectorUsesRangeHalfAngleCapAndFlareBonus() {
		PreviewMetrics cone = metrics(Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER));
		assertEquals(6, cone.maxTargets(), "default cone target cap");
		assertEquals(Math.toRadians(30.0) * 4.0 * 4.0, cone.areaBlocks(), 1.0E-6);
		assertEquals(5.0 * 6.0, cone.expectedTotalDamage(), EPSILON);

		PreviewMetrics flareCone = metrics(Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER)
				.withMutation(MutationRegistry.FLARE));
		assertEquals(Math.toRadians(40.0) * 4.0 * 4.0, flareCone.areaBlocks(), 1.0E-6,
				"Flare widens the Cone half-angle by 10 degrees");
		assertEquals(6, flareCone.maxTargets());

		PreviewMetrics ranged = metrics(Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER, List.of(), 1, 1));
		assertEquals(Math.toRadians(40.0) * 6.0 * 6.0, ranged.areaBlocks(), 1.0E-6);

		PreviewMetrics overloadCone = metrics(Blueprint.forged(WordRegistry.CONE, WordRegistry.SHOCK)
				.withMutation(MutationRegistry.OVERLOAD));
		assertEquals(6, overloadCone.maxTargets());
		assertEquals(10.0 * 1.6 + 5.0 * 10.0, overloadCone.expectedTotalDamage(), 1.0E-6,
				"Cone nearest target is primary; the rest are non-primary");
	}

	@Test
	void quakePulseAftershockAndConcussionMetricsFollowRuntimeCaps() {
		PreviewMetrics blinkQuake = metrics(Blueprint.forged(WordRegistry.BLINK, WordRegistry.QUAKE));
		assertEquals(8, blinkQuake.maxTargets(), "Blink Quake pulse replaces the arrival burst");
		assertEquals(PI * 4.0, blinkQuake.areaBlocks(), EPSILON);
		assertEquals(8.0 * 6.0, blinkQuake.expectedTotalDamage(), EPSILON);

		PreviewMetrics blinkQuakeAftershock = metrics(Blueprint.forged(WordRegistry.BLINK, WordRegistry.QUAKE)
				.withMutation(MutationRegistry.AFTERSHOCK));
		assertEquals(16, blinkQuakeAftershock.maxTargets(), "pulse cap 8 + Aftershock second-pulse cap 8");
		assertEquals(8.0 * 6.0 + 8.0 * 6.0 * 0.6, blinkQuakeAftershock.expectedTotalDamage(), 1.0E-6);

		PreviewMetrics flickQuakeAftershock = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE)
				.withMutation(MutationRegistry.AFTERSHOCK));
		assertEquals(1 + 8 + 8, flickQuakeAftershock.maxTargets());
		assertEquals(6.0 + 48.0 + 28.8, flickQuakeAftershock.expectedTotalDamage(), 1.0E-6);

		PreviewMetrics concussion = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE)
				.withMutation(MutationRegistry.CONCUSSION));
		assertEquals(1 + 8, concussion.maxTargets());
		assertEquals(PI * 4.0, concussion.areaBlocks(), EPSILON,
				"Concussion keeps the sphere pulse shape");
		assertEquals(6.0 + 48.0, concussion.expectedTotalDamage(), EPSILON);

		PreviewMetrics concussionDetonate = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE,
				List.of(WordRegistry.DETONATE), 0, 0).withMutation(MutationRegistry.CONCUSSION));
		assertEquals(PI * 9.0, concussionDetonate.areaBlocks(), EPSILON,
				"Concussion keeps Detonate's additive radius");

		PreviewMetrics coneQuake = metrics(Blueprint.forged(WordRegistry.CONE, WordRegistry.QUAKE));
		assertEquals(6 + 8, coneQuake.maxTargets());
		assertEquals(Math.max(Math.toRadians(30.0) * 16.0, PI * 4.0), coneQuake.areaBlocks(), 1.0E-6,
				"largest relevant Cone sector or Quake pulse sphere");
		assertEquals(6.0 * 6.0 + 8.0 * 6.0, coneQuake.expectedTotalDamage(), EPSILON);

		PreviewMetrics flickPierceQuake = metrics(Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE,
				List.of(WordRegistry.PIERCE), 0, 0));
		assertEquals(3 + 8, flickPierceQuake.maxTargets());
		assertEquals(6.0 * (1.0 + 0.7 + 0.49) + 48.0, flickPierceQuake.expectedTotalDamage(), 1.0E-6);

		PreviewMetrics flickChainQuake = metrics(Blueprint.forged(WordRegistry.WARD, WordRegistry.QUAKE,
				List.of(WordRegistry.CHAIN), 0, 0));
		assertEquals(1 + 8 + 2, flickChainQuake.maxTargets());
		assertEquals(6.0 + 48.0 + 6.0 * (0.65 + 0.65 * 0.65),
				flickChainQuake.expectedTotalDamage(), 1.0E-6);
	}

	@Test
	void metricsUseConfigCapsAndExcludeDoTsConditionalBonusesAndCantrips() {
		config.caps.maxConeTargets = 2;
		config.caps.maxPierceTargets = 2;
		config.caps.maxDetonateTargets = 2;
		config.spells.chainMaxJumps = 1;
		assertEquals(2, metrics(Blueprint.forged(WordRegistry.CONE, WordRegistry.GALE)).maxTargets());
		PreviewMetrics pierce = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE), 0, 0));
		assertEquals(2, pierce.maxTargets());
		assertEquals(5.0 * 1.7, pierce.expectedTotalDamage(), 1.0E-6);
		PreviewMetrics chain = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.CHAIN), 0, 0));
		assertEquals(2, chain.maxTargets());
		assertEquals(5.0 + 3.25, chain.expectedTotalDamage(), 1.0E-6);
		PreviewMetrics detonate = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0));
		assertEquals(3, detonate.maxTargets());
		assertEquals(15.0, detonate.expectedTotalDamage(), EPSILON);

		PreviewMetrics ember = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER));
		assertEquals(5.0, ember.expectedTotalDamage(), EPSILON, "burn DoT is excluded");
		PreviewMetrics rend = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND));
		assertEquals(5.0, rend.expectedTotalDamage(), EPSILON, "bleed DoT is excluded");
		PreviewMetrics rimeFrostbite = metrics(Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME)
				.withMutation(MutationRegistry.FROSTBITE));
		assertEquals(4.0, rimeFrostbite.expectedTotalDamage(), EPSILON, "conditional Frostbite bonus is excluded");

		PreviewMetrics cantrip = metrics(Blueprint.cantrip());
		assertEquals(0, cantrip.maxTargets());
		assertEquals(0.0, cantrip.areaBlocks(), EPSILON);
		assertEquals(0.0, cantrip.expectedTotalDamage(), EPSILON);

		PreviewMetrics blinkEffectless = metrics(Blueprint.forged(WordRegistry.BLINK, null));
		assertEquals(0, blinkEffectless.maxTargets());
		assertEquals(0.0, blinkEffectless.expectedTotalDamage(), EPSILON);
		assertTrue(PreviewMetrics.compute(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER),
				config, WandTier.ADEPT).expectedTotalDamage() >= 0.0);
	}
}

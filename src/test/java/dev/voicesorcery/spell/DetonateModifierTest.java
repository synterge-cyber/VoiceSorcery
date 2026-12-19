package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.modifiers.DetonateModifier;
import dev.voicesorcery.word.WordRegistry;

final class DetonateModifierTest {
	private static final double EPSILON = 1.0E-9;

	@Test
	void targetCapClampsToHardCeilingAndConfiguredValue() {
		ServerConfig config = new ServerConfig();
		assertEquals(8, DetonateModifier.maxTargets(config));
		config.caps.maxDetonateTargets = 99;
		assertEquals(ServerConfig.HARD_MAX_DETONATE_TARGETS, DetonateModifier.maxTargets(config));
		config.caps.maxDetonateTargets = 0;
		assertEquals(1, DetonateModifier.maxTargets(config));
		config.caps.maxDetonateTargets = 5;
		assertEquals(5, DetonateModifier.maxTargets(config));
	}

	@Test
	void sharedRadiusFormulaAddsFlareAndDetonateMultiplicativelyButCapsGlobally() {
		ServerConfig config = new ServerConfig();
		Blueprint base = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		assertEquals(0.0, EffectApplier.areaRadius(base, config), EPSILON);
		Blueprint detonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0);
		assertEquals(1.0, EffectApplier.areaRadius(detonate, config), EPSILON,
				"Detonate enables a radius-1 burst even at size 0");
		assertEquals(3.0, EffectApplier.areaRadius(detonate.withSizeLevel(1), config), EPSILON);
		assertEquals(4.0, EffectApplier.areaRadius(detonate.withSizeLevel(2), config), EPSILON);

		Blueprint flare = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(), 0, 2).withMutation(MutationRegistry.FLARE);
		assertEquals(4.0, EffectApplier.areaRadius(flare, config), EPSILON);
		Blueprint flareDetonate = flare.withAddedModifier(WordRegistry.DETONATE);
		assertEquals(5.0, EffectApplier.areaRadius(flareDetonate, config), EPSILON,
				"size 3 + Flare 1 + Detonate 1");
		assertEquals(4.0, EffectApplier.areaRadius(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 1).withMutation(MutationRegistry.FLARE), config), EPSILON);

		config.spells.maxAreaRadius = 4.0;
		assertEquals(4.0, EffectApplier.areaRadius(flareDetonate, config), EPSILON,
				"global maxAreaRadius caps the combined radius");
		config.spells.maxAreaRadius = 1.5;
		assertEquals(1.0, EffectApplier.areaRadius(detonate, config), EPSILON,
				"a cap above the combined radius does not raise it");
	}

	@Test
	void detonateRadiusAndQuakeBaseRadiusStackOnAllCompatibleForms() {
		ServerConfig config = new ServerConfig();
		Blueprint beamQuakeDetonate = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE,
				List.of(WordRegistry.DETONATE), 0, 1);
		assertEquals(5.0, EffectApplier.areaRadius(beamQuakeDetonate, config), EPSILON,
				"size 2 + Quake base 2 + Detonate 1");
		Blueprint wardEmberDetonate = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 0);
		assertEquals(1.0, EffectApplier.areaRadius(wardEmberDetonate, config), EPSILON);
		Blueprint blinkEmberDetonate = Blueprint.forged(WordRegistry.BLINK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 1);
		assertEquals(3.0, EffectApplier.areaRadius(blinkEmberDetonate, config), EPSILON);
	}

	@Test
	void detonateIsIncompatibleWithConeAndCompatibleWithTheOtherBurstForms() {
		assertTrue(WordRegistry.FLICK_WORD.supportsModifier(WordRegistry.DETONATE));
		assertTrue(WordRegistry.BEAM_WORD.supportsModifier(WordRegistry.DETONATE));
		assertTrue(WordRegistry.WARD_WORD.supportsModifier(WordRegistry.DETONATE));
		assertTrue(WordRegistry.BLINK_WORD.supportsModifier(WordRegistry.DETONATE));
		assertFalse(WordRegistry.CONE_WORD.supportsModifier(WordRegistry.DETONATE));
	}
}

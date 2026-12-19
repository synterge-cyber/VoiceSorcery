package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.modifiers.PierceModifier;
import dev.voicesorcery.word.WordRegistry;

final class PierceModifierTest {
	private static final double EPSILON = 1.0E-9;

	@Test
	void targetCapClampsToHardCeilingAndConfiguredValue() {
		ServerConfig config = new ServerConfig();
		assertEquals(3, PierceModifier.maxTargets(config));
		config.caps.maxPierceTargets = 99;
		assertEquals(ServerConfig.HARD_MAX_PIERCE_TARGETS, PierceModifier.maxTargets(config));
		config.caps.maxPierceTargets = 0;
		assertEquals(1, PierceModifier.maxTargets(config));
		config.caps.maxPierceTargets = 4;
		assertEquals(4, PierceModifier.maxTargets(config));
	}

	@Test
	void indexZeroIsFullPotencyAndLaterTargetsUseConfiguredFalloff() {
		ServerConfig config = new ServerConfig();
		assertEquals(1.0, PierceModifier.potency(config, 0), EPSILON);
		assertEquals(1.0, PierceModifier.potency(config, -1), EPSILON);
		assertEquals(0.7, PierceModifier.potency(config, 1), EPSILON);
		assertEquals(0.7 * 0.7, PierceModifier.potency(config, 2), EPSILON);
		assertEquals(Math.pow(0.7, 4), PierceModifier.potency(config, 4), EPSILON);

		config.spells.pierceFalloff = 3.0;
		assertEquals(1.0, PierceModifier.potency(config, 1), EPSILON);
		config.spells.pierceFalloff = 0.0;
		assertEquals(0.1, PierceModifier.potency(config, 1), EPSILON);
		config.spells.pierceFalloff = Double.NaN;
		assertEquals(0.7, PierceModifier.potency(config, 1), EPSILON);
	}

	@Test
	void pierceIsOnlyCompatibleWithFlickAndBeamMetadataAndOnlyActiveWhenAttached() {
		assertFalse(PierceModifier.isActive(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)));
		Blueprint pierced = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.PIERCE), 0, 0);
		assertTrue(PierceModifier.isActive(pierced));
		assertFalse(PierceModifier.isActive(null));

		assertTrue(WordRegistry.FLICK_WORD.supportsModifier(WordRegistry.PIERCE));
		assertTrue(WordRegistry.BEAM_WORD.supportsModifier(WordRegistry.PIERCE));
		assertFalse(WordRegistry.WARD_WORD.supportsModifier(WordRegistry.PIERCE));
		assertFalse(WordRegistry.BLINK_WORD.supportsModifier(WordRegistry.PIERCE));
		assertFalse(WordRegistry.CONE_WORD.supportsModifier(WordRegistry.PIERCE));
	}
}

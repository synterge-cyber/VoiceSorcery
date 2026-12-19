package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.effects.RendEffect;
import dev.voicesorcery.spell.effects.SpellEffects;
import dev.voicesorcery.word.WordRegistry;

final class RendEffectTest {
	private static final double EPSILON = 1.0E-9;
	private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);
	private static final SpellTargeting.Scaling PVP = new SpellTargeting.Scaling(0.5, 0.5);

	@Test
	void rendDirectAndBleedScaleWithPowerDeepCutAndTargetScaling() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint rend = Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND);
		SpellPower apprentice = SpellPower.of(rend, WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(rend, WandTier.ADEPT, balance);

		assertEquals(5.0 * 0.875, RendEffect.directDamage(spells, apprentice, PVE), EPSILON);
		assertEquals(5.0 * 2.0, RendEffect.directDamage(spells, adept, PVE), EPSILON);
		assertEquals(0.75 * 0.875, RendEffect.bleedDamagePerStack(spells, apprentice, PVE, false), EPSILON);
		assertEquals(0.75 * 1.5 * 0.875,
				RendEffect.bleedDamagePerStack(spells, apprentice, PVE, true), EPSILON);
		assertEquals(100, RendEffect.bleedDurationTicks(spells, false));
		assertEquals(120, RendEffect.bleedDurationTicks(spells, true));

		assertEquals(5.0, RendEffect.directDamage(spells, adept, PVP), EPSILON);
		assertEquals(0.75 * 2.0 * 0.5, RendEffect.bleedDamagePerStack(spells, adept, PVP, false), EPSILON);
		assertEquals(0.75 * 1.5 * 2.0 * 0.5,
				RendEffect.bleedDamagePerStack(spells, adept, PVP, true), EPSILON);
	}

	@Test
	void rendIsRegisteredAsAnEffect() {
		assertTrue(SpellEffects.get(WordRegistry.REND).isPresent());
		assertInstanceOf(RendEffect.class, SpellEffects.get(WordRegistry.REND).orElseThrow());
	}
}

package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.effects.RimeEffect;

final class RimeEffectTest {
	private static final double EPSILON = 1.0E-9;
	private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);

	@Test
	void frostbiteOnlyBurstsAlreadyControlledTargetsBeforeThisHit() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		SpellPower power = new SpellPower(WandTier.ADEPT, 1.0, 1.0, 0);

		RimeEffect.Scaled uncontrolled = RimeEffect.scaled(spells, power, PVE, false, true, false);
		assertEquals(spells.rimeDamage, uncontrolled.damage(), EPSILON);

		RimeEffect.Scaled controlled = RimeEffect.scaled(spells, power, PVE, false, true, true);
		assertEquals(spells.rimeDamage + spells.frostbiteBonusDamage, controlled.damage(), EPSILON);

		RimeEffect.Scaled withoutFrostbite = RimeEffect.scaled(spells, power, PVE, false, false, true);
		assertEquals(spells.rimeDamage, withoutFrostbite.damage(), EPSILON);
	}

	@Test
	void deepChillExtendsBothSlowAndFreezeAndClampsToSafeCeiling() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		SpellPower power = new SpellPower(WandTier.ADEPT, 1.0, 1.5, 0);
		RimeEffect.Scaled output = RimeEffect.scaled(spells, power, PVE, true, false, false);
		assertEquals((spells.rimeSlowTicks + spells.deepChillBonusSlowTicks) * 1.5, output.slowTicks());
		assertEquals((spells.rimeFreezeTicks + spells.deepChillBonusFreezeTicks) * 1.5, output.freezeTicks());

		SpellPower huge = new SpellPower(WandTier.ADEPT, 1.0, 1000.0, 0);
		RimeEffect.Scaled clamped = RimeEffect.scaled(spells, huge, PVE, true, false, false);
		assertEquals(RimeEffect.MAX_CONTROL_TICKS, clamped.slowTicks());
		assertEquals(RimeEffect.MAX_CONTROL_TICKS, clamped.freezeTicks());
	}
}

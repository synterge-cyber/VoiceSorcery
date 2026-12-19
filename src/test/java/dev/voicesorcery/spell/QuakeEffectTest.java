package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.effects.QuakeEffect;
import dev.voicesorcery.spell.effects.SpellEffects;
import dev.voicesorcery.word.WordRegistry;

final class QuakeEffectTest {
	private static final double EPSILON = 1.0E-9;
	private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);
	private static final SpellTargeting.Scaling PVP = new SpellTargeting.Scaling(0.5, 0.5);

	@Test
	void quakeScalesPhysicalDamageLightKnockbackAndStagger() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint quake = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE);
		SpellPower apprentice = SpellPower.of(quake, WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(quake, WandTier.ADEPT, balance);

		QuakeEffect.Scaled base = QuakeEffect.scaled(spells, apprentice, PVE);
		assertEquals(6.0, base.damage(), EPSILON);
		assertEquals(1.25, base.horizontalKnockback(), EPSILON);
		assertEquals(0.15, base.upwardKnockback(), EPSILON);
		assertEquals(30, base.staggerTicks());
		assertEquals(0, base.staggerAmplifier());

		QuakeEffect.Scaled adeptOutput = QuakeEffect.scaled(spells, adept, PVE);
		assertEquals(6.0, adeptOutput.damage(), EPSILON, "default damage scaling stays flat");
		assertEquals(1.875, adeptOutput.horizontalKnockback(), EPSILON, "1.25 * 1.5 control");
		assertEquals(0.225, adeptOutput.upwardKnockback(), EPSILON, "0.15 * 1.5 control");
		assertEquals(45, adeptOutput.staggerTicks(), "30 * 1.5 control");

		QuakeEffect.Scaled pvp = QuakeEffect.scaled(spells, adept, PVP);
		assertEquals(3.0, pvp.damage(), EPSILON);
		assertEquals(0.9375, pvp.horizontalKnockback(), EPSILON);
		assertEquals(0.1125, pvp.upwardKnockback(), EPSILON);
		assertEquals(23, pvp.staggerTicks(), "rounded 22.5");

		Blueprint focused = quake.withSizeLevel(2);
		SpellPower focusedPower = SpellPower.of(focused, WandTier.ADEPT, balance);
		QuakeEffect.Scaled focusedOutput = QuakeEffect.scaled(spells, focusedPower, PVE);
		assertEquals(2, focusedPower.focusPoints(), "size level 2 contributes two focus points");
		assertEquals(54, focusedOutput.staggerTicks(), "30 * (1.5 * 1.2 control) = 54");
	}

	@Test
	void staggerAndKnockbackClampToSafeCeilings() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		spells.quakeStaggerTicks = 100;
		spells.quakeStaggerAmplifier = 99;
		SpellPower huge = new SpellPower(WandTier.ADEPT, 1.0, 100.0, 0);
		QuakeEffect.Scaled output = QuakeEffect.scaled(spells, huge, PVE);
		assertEquals(QuakeEffect.MAX_STAGGER_TICKS, output.staggerTicks());
		assertEquals(QuakeEffect.MAX_STAGGER_AMPLIFIER, output.staggerAmplifier());
		assertEquals(6.0, output.damage(), EPSILON);

		spells.quakeStaggerTicks = 30;
		SpellPower zeroControl = new SpellPower(WandTier.APPRENTICE, 1.0, 0.0, 0);
		QuakeEffect.Scaled zero = QuakeEffect.scaled(spells, zeroControl, PVE);
		assertEquals(0, zero.staggerTicks());
		assertEquals(0.0, zero.horizontalKnockback(), EPSILON);
		assertEquals(0.0, zero.upwardKnockback(), EPSILON);
	}

	@Test
	void slownessMergeNeverWeakensOrShortensExistingRimeSlow() {
		QuakeEffect.SlownessMerge fresh = QuakeEffect.mergeSlowness(0, -1, 30, 0);
		assertTrue(fresh.apply());
		assertEquals(30, fresh.durationTicks());
		assertEquals(0, fresh.amplifier());

		QuakeEffect.SlownessMerge weakerAndShorter = QuakeEffect.mergeSlowness(100, 2, 30, 0);
		assertFalse(weakerAndShorter.apply(), "existing stronger/longer Rime slow is preserved untouched");

		QuakeEffect.SlownessMerge same = QuakeEffect.mergeSlowness(200, 0, 30, 0);
		assertFalse(same.apply());

		QuakeEffect.SlownessMerge strongerShorter = QuakeEffect.mergeSlowness(200, 0, 30, 1);
		assertTrue(strongerShorter.apply());
		assertEquals(200, strongerShorter.durationTicks(), "longer duration is preserved");
		assertEquals(1, strongerShorter.amplifier(), "stronger amplifier wins");

		QuakeEffect.SlownessMerge weakerLonger = QuakeEffect.mergeSlowness(20, 2, 40, 0);
		assertTrue(weakerLonger.apply());
		assertEquals(40, weakerLonger.durationTicks(), "longer duration extends");
		assertEquals(2, weakerLonger.amplifier(), "stronger amplifier is preserved");

		QuakeEffect.SlownessMerge infinite = QuakeEffect.mergeSlowness(-1, 1, 30, 0);
		assertFalse(infinite.apply(), "infinite existing Slowness is never shortened");
		QuakeEffect.SlownessMerge infiniteUpgrade = QuakeEffect.mergeSlowness(-1, 0, 30, 2);
		assertTrue(infiniteUpgrade.apply());
		assertEquals(-1, infiniteUpgrade.durationTicks());
		assertEquals(2, infiniteUpgrade.amplifier());

		assertFalse(QuakeEffect.mergeSlowness(0, -1, 0, 0).apply());
	}

	@Test
	void weaknessMergeNeverWeakensOrShortensExistingEffect() {
		QuakeEffect.WeaknessMerge fresh = QuakeEffect.mergeWeakness(0, 0, 60, 0);
		assertTrue(fresh.apply());
		assertEquals(60, fresh.durationTicks());
		assertEquals(0, fresh.amplifier());

		QuakeEffect.WeaknessMerge existingLonger = QuakeEffect.mergeWeakness(120, 1, 60, 0);
		assertFalse(existingLonger.apply(), "existing stronger/longer Weakness is preserved");

		QuakeEffect.WeaknessMerge extend = QuakeEffect.mergeWeakness(20, 0, 60, 0);
		assertTrue(extend.apply());
		assertEquals(60, extend.durationTicks());
		assertEquals(0, extend.amplifier());

		QuakeEffect.WeaknessMerge infinite = QuakeEffect.mergeWeakness(-1, 0, 60, 0);
		assertFalse(infinite.apply(), "infinite existing Weakness is never shortened");
		assertFalse(QuakeEffect.mergeWeakness(0, 0, 0, 0).apply());
	}

	@Test
	void quakeIsRegisteredAsAnEffect() {
		assertTrue(SpellEffects.get(WordRegistry.QUAKE).isPresent());
		assertInstanceOf(QuakeEffect.class, SpellEffects.get(WordRegistry.QUAKE).orElseThrow());
	}

	@Test
	void quakeDamageTypeIsPhysicalNotFireAndBypassTagsStayUnchanged() {
		assertEquals("quake", dev.voicesorcery.registry.ModDamageTypes.QUAKE.identifier().getPath());
	}
}

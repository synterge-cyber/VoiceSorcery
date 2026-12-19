package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.effects.EmberEffect;
import dev.voicesorcery.spell.effects.GaleEffect;
import dev.voicesorcery.spell.effects.RimeEffect;
import dev.voicesorcery.word.WordRegistry;

/** Pure effect-output assertions for v0.1.2 power scaling. */
final class EffectScalingTest {
	private static final double EPSILON = 1.0E-9;
	private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);
	private static final SpellTargeting.Scaling PVP = new SpellTargeting.Scaling(0.5, 0.5);

	@Test
	void emberScalesDirectDamageAndBurnDurationIndependently() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();

		Blueprint basic = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		SpellPower apprentice = SpellPower.of(basic, WandTier.APPRENTICE, balance);
		EmberEffect.ScaledOutput apprenticeHit = EmberEffect.scaled(spells, apprentice, PVE, false);
		assertEquals(5.0, apprenticeHit.directDamage(), EPSILON);
		assertEquals(80, apprenticeHit.fireTicks());

		SpellPower adept = SpellPower.of(basic, WandTier.ADEPT, balance);
		EmberEffect.ScaledOutput adeptHit = EmberEffect.scaled(spells, adept, PVE, false);
		assertEquals(5.0, adeptHit.directDamage(), EPSILON);
		assertEquals(120, adeptHit.fireTicks());

		Blueprint cinder = basic.withSizeLevel(2).withMutation(MutationRegistry.CINDER);
		SpellPower focused = SpellPower.of(cinder, WandTier.APPRENTICE, balance);
		assertEquals(3, focused.focusPoints());
		EmberEffect.ScaledOutput cinderHit = EmberEffect.scaled(spells, focused, PVE, true);
		assertEquals(5.0, cinderHit.directDamage(), EPSILON);
		assertEquals(156, cinderHit.fireTicks(), "(80 + 40 Cinder) * 1.30 control");

		EmberEffect.ScaledOutput noCinderHit = EmberEffect.scaled(spells, focused, PVE, false);
		assertEquals(104, noCinderHit.fireTicks(), "Cinder adds 40 base ticks before scaling");

		// Split children apply their 0.6 power exactly once to damage and burn.
		Blueprint split = basic.withSizeLevel(2)
				.withMutation(MutationRegistry.FLARE)
				.withAddedModifier(WordRegistry.SPLIT);
		SpellPower parentPower = SpellPower.of(split, WandTier.ADEPT, balance);
		SpellPower childPower = parentPower.scale(config.spells.splitChildPotency);
		EmberEffect.ScaledOutput parentHit = EmberEffect.scaled(spells, parentPower, PVE, false);
		EmberEffect.ScaledOutput childHit = EmberEffect.scaled(spells, childPower, PVE, false);
		assertEquals(5.0, parentHit.directDamage(), EPSILON);
		assertEquals(168, parentHit.fireTicks());
		assertEquals(3.0, childHit.directDamage(), EPSILON);
		assertEquals(101, childHit.fireTicks());

		// PvP control/damage scaling is applied by SpellTargeting, not SpellPower.
		EmberEffect.ScaledOutput pvpHit = EmberEffect.scaled(spells, adept, PVP, false);
		assertEquals(2.5, pvpHit.directDamage(), EPSILON);
		assertEquals(60, pvpHit.fireTicks());
	}

	@Test
	void burnStackingExtendsCapsAndUsesSplitScaledTicks() {
		assertEquals(80, EmberEffect.stackedFireTicks(0, 80, 240), "empty target");
		assertEquals(100, EmberEffect.stackedFireTicks(20, 80, 240),
				"refresh near expiry extends remaining burn instead of replacing it");
		assertEquals(240, EmberEffect.stackedFireTicks(200, 80, 240), "cap clamps stacked burn");
		assertEquals(240, EmberEffect.stackedFireTicks(240, 80, 240), "already-capped burn");
		assertEquals(80, EmberEffect.stackedFireTicks(-10, 80, 240), "negative remaining ticks count as zero");
		assertEquals(30, EmberEffect.stackedFireTicks(30, 0, 240), "zero addition leaves existing burn");
		assertEquals(100, EmberEffect.stackedFireTicks(80, 101, 100), "configured cap is respected");
		assertEquals(141, EmberEffect.stackedFireTicks(40, 101, 240),
				"Split-scaled 101-tick child burn adds to existing remaining ticks");
		assertEquals(240, EmberEffect.stackedFireTicks(150, 101, 240));
	}

	@Test
	void galeScalesHorizontalAndUpwardImpulseWithGustAndUpdraftRelativeValues() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint gale = Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE);
		SpellPower apprentice = SpellPower.of(gale, WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(gale, WandTier.ADEPT, balance);

		GaleEffect.Impulse baseApprentice = GaleEffect.scaledImpulse(spells, apprentice, PVE, false, false);
		assertEquals(2.0, baseApprentice.horizontal(), EPSILON);
		assertEquals(0.35, baseApprentice.upward(), EPSILON);

		GaleEffect.Impulse baseAdept = GaleEffect.scaledImpulse(spells, adept, PVE, false, false);
		assertEquals(2.0 * 1.5, baseAdept.horizontal(), EPSILON);
		assertEquals(0.35 * 1.5, baseAdept.upward(), EPSILON);

		GaleEffect.Impulse gust = GaleEffect.scaledImpulse(spells, adept, PVE, true, false);
		assertEquals(baseAdept.horizontal() * spells.gustMultiplier, gust.horizontal(), EPSILON);
		assertEquals(baseAdept.upward(), gust.upward(), EPSILON);

		GaleEffect.Impulse updraft = GaleEffect.scaledImpulse(spells, adept, PVE, false, true);
		assertEquals(baseAdept.horizontal(), updraft.horizontal(), EPSILON);
		assertEquals(1.2, updraft.upward(), EPSILON, "(0.35 + 0.45) * 1.50 control");
		assertEquals(baseAdept.upward() + spells.updraftBonusLift * adept.control(),
				updraft.upward(), EPSILON);

		// Focused Gust/Updraft pages visibly increase control without touching damage.
		Blueprint focusedGust = Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE)
				.withSizeLevel(2)
				.withMutation(MutationRegistry.GUST);
		SpellPower focusedGustPower = SpellPower.of(focusedGust, WandTier.ADEPT, balance);
		assertEquals(3, focusedGustPower.focusPoints());
		assertEquals(1.95, focusedGustPower.control(), EPSILON);
		GaleEffect.Impulse focusedGustImpulse = GaleEffect.scaledImpulse(
				spells, focusedGustPower, PVE, true, false);
		assertEquals(2.0 * 1.35 * 1.95, focusedGustImpulse.horizontal(), EPSILON);
		assertTrue(focusedGustImpulse.horizontal() > gust.horizontal());
		assertEquals(0.35 * 1.95, focusedGustImpulse.upward(), EPSILON);

		Blueprint focusedUpdraft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE)
				.withMutation(MutationRegistry.UPDRAFT);
		SpellPower focusedUpdraftPower = SpellPower.of(focusedUpdraft, WandTier.ADEPT, balance);
		assertEquals(1, focusedUpdraftPower.focusPoints());
		GaleEffect.Impulse focusedUpdraftImpulse = GaleEffect.scaledImpulse(
				spells, focusedUpdraftPower, PVE, false, true);
		assertEquals((0.35 + 0.45) * 1.65, focusedUpdraftImpulse.upward(), EPSILON);
		assertTrue(focusedUpdraftImpulse.upward() > updraft.upward());

		GaleEffect.Impulse pvp = GaleEffect.scaledImpulse(spells, adept, PVP, false, false);
		assertEquals(baseAdept.horizontal() * 0.5, pvp.horizontal(), EPSILON);
		assertEquals(baseAdept.upward() * 0.5, pvp.upward(), EPSILON);
	}

	@Test
	void rimeScalesColdDamageSlowAndFreezeWithConditionalFrostbiteAndDeepChill() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint rime = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME);
		SpellPower apprentice = SpellPower.of(rime, WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(rime, WandTier.ADEPT, balance);

		RimeEffect.Scaled baseApprentice = RimeEffect.scaled(spells, apprentice, PVE, false, false, false);
		assertEquals(4.0, baseApprentice.damage(), EPSILON);
		assertEquals(80, baseApprentice.slowTicks());
		assertEquals(60, baseApprentice.freezeTicks());

		RimeEffect.Scaled baseAdept = RimeEffect.scaled(spells, adept, PVE, false, false, false);
		assertEquals(4.0, baseAdept.damage(), EPSILON);
		assertEquals(120, baseAdept.slowTicks(), "80 * 1.50 control");
		assertEquals(90, baseAdept.freezeTicks(), "60 * 1.50 control");

		RimeEffect.Scaled deepChill = RimeEffect.scaled(spells, adept, PVE, true, false, false);
		assertEquals(baseAdept.damage(), deepChill.damage(), EPSILON);
		assertEquals(180, deepChill.slowTicks(), "(80 + 40 Deep Chill) * 1.50");
		assertEquals(135, deepChill.freezeTicks(), "(60 + 30 Deep Chill) * 1.50");

		RimeEffect.Scaled frostbiteUncontrolled = RimeEffect.scaled(spells, adept, PVE, false, true, false);
		assertEquals(4.0, frostbiteUncontrolled.damage(), EPSILON,
				"Frostbite does not add damage to an uncontrolled target");
		assertEquals(baseAdept.slowTicks(), frostbiteUncontrolled.slowTicks());
		assertEquals(baseAdept.freezeTicks(), frostbiteUncontrolled.freezeTicks());

		RimeEffect.Scaled frostbiteControlled = RimeEffect.scaled(spells, adept, PVE, false, true, true);
		assertEquals(4.0 + 3.0, frostbiteControlled.damage(), EPSILON,
				"Frostbite shatter bonus applies to already slowed/frozen targets");
		assertEquals(baseAdept.slowTicks(), frostbiteControlled.slowTicks());
		assertEquals(baseAdept.freezeTicks(), frostbiteControlled.freezeTicks());

		Blueprint focusedBlueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME)
				.withSizeLevel(2)
				.withMutation(MutationRegistry.FROSTBITE);
		SpellPower focused = SpellPower.of(focusedBlueprint, WandTier.ADEPT, balance);
		assertEquals(3, focused.focusPoints());
		RimeEffect.Scaled focusedBoth = RimeEffect.scaled(spells, focused, PVE, true, true, true);
		assertEquals(4.0 + 3.0, focusedBoth.damage(), EPSILON);
		assertEquals(234, focusedBoth.slowTicks(), "(80 + 40) * 1.95 control");
		assertEquals(176, focusedBoth.freezeTicks(), "(60 + 30) * 1.95 control, rounded");
		assertTrue(focusedBoth.damage() > baseAdept.damage());
		assertTrue(focusedBoth.slowTicks() > baseAdept.slowTicks());
		assertTrue(focusedBoth.freezeTicks() > baseAdept.freezeTicks());

		RimeEffect.Scaled pvp = RimeEffect.scaled(spells, adept, PVP, false, false, false);
		assertEquals(2.0, pvp.damage(), EPSILON);
		assertEquals(60, pvp.slowTicks());
		assertEquals(45, pvp.freezeTicks());
	}

	@Test
	void wardScalesAbsorptionDurationAndStoredRetaliationPower() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint ward = Blueprint.forged(WordRegistry.WARD, WordRegistry.RIME);
		SpellPower apprentice = SpellPower.of(ward, WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(ward, WandTier.ADEPT, balance);

		assertEquals(4.0, WardManager.scaledAbsorption(4.0, apprentice.control()), EPSILON);
		assertEquals(100, WardManager.scaledDurationTicks(100, apprentice.control()));
		assertEquals(6.0, WardManager.scaledAbsorption(4.0, adept.control()), EPSILON);
		assertEquals(150, WardManager.scaledDurationTicks(100, adept.control()));

		Blueprint focusedWard = Blueprint.forged(WordRegistry.WARD, WordRegistry.RIME)
				.withSizeLevel(2)
				.withMutation(MutationRegistry.DEEP_CHILL);
		SpellPower focused = SpellPower.of(focusedWard, WandTier.ADEPT, balance);
		assertEquals(3, focused.focusPoints());
		assertEquals(1.95, focused.control(), EPSILON);
		assertEquals(7.8, WardManager.scaledAbsorption(4.0, focused.control()), EPSILON);
		assertEquals(195, WardManager.scaledDurationTicks(100, focused.control()));
		assertTrue(WardManager.scaledAbsorption(4.0, focused.control())
				> WardManager.scaledAbsorption(4.0, adept.control()));
		assertTrue(WardManager.scaledDurationTicks(100, focused.control())
				> WardManager.scaledDurationTicks(100, adept.control()));

		// Existing 1200-tick config ceiling still caps a scaled duration.
		assertEquals(1200, WardManager.scaledDurationTicks(1200, focused.control()));
		assertEquals(1, WardManager.scaledDurationTicks(1, 0.1), "scaled duration never becomes zero");

		// Retaliation runs through the stored SpellPower: damage stays flat at
		// 1.0x while control (and therefore slow/freeze) scales with tier/focus.
		RimeEffect.Scaled retaliation = RimeEffect.scaled(spells, focused, PVE, true, false, false);
		assertEquals(4.0, retaliation.damage(), EPSILON);
		assertEquals(234, retaliation.slowTicks());
		RimeEffect.Scaled apprenticeRetaliation = RimeEffect.scaled(spells, apprentice, PVE, true, false, false);
		assertEquals(retaliation.damage(), apprenticeRetaliation.damage(), EPSILON);
		assertTrue(retaliation.slowTicks() > apprenticeRetaliation.slowTicks());
	}

	@Test
	void quakeScalesDirectDamageAndControlThroughTheSharedEffectSeam() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint quake = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE);
		SpellPower apprentice = SpellPower.of(quake, WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(quake, WandTier.ADEPT, balance);
		var base = dev.voicesorcery.spell.effects.QuakeEffect.scaled(spells, apprentice, PVE);
		var focused = dev.voicesorcery.spell.effects.QuakeEffect.scaled(spells, adept, PVE);
		assertEquals(6.0, base.damage(), EPSILON);
		assertEquals(6.0, focused.damage(), EPSILON);
		assertEquals(1.25, base.horizontalKnockback(), EPSILON);
		assertEquals(1.875, focused.horizontalKnockback(), EPSILON);
		assertEquals(30, base.staggerTicks());
		assertEquals(45, focused.staggerTicks());
		assertTrue(config.spells.galeHorizontal > config.spells.quakeKnockbackHorizontal,
				"Gale remains the dedicated knockback Effect");
	}

	@Test
	void rangeLevelsDoNotChangeAnyEffectScaling() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint[] baseBlueprints = {
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.RIME),
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE)
		};
		for (Blueprint base : baseBlueprints) {
			Blueprint ranged = base.withRangeLevel(2);
			for (WandTier tier : WandTier.values()) {
				SpellPower basePower = SpellPower.of(base, tier, balance);
				SpellPower rangedPower = SpellPower.of(ranged, tier, balance);
				assertEquals(basePower, rangedPower, "range must not change SpellPower for " + base.form() + "/" + base.effect());

				EmberEffect.ScaledOutput baseEmber = EmberEffect.scaled(spells, basePower, PVE, false);
				EmberEffect.ScaledOutput rangedEmber = EmberEffect.scaled(spells, rangedPower, PVE, false);
				assertEquals(baseEmber.directDamage(), rangedEmber.directDamage(), EPSILON);
				assertEquals(baseEmber.fireTicks(), rangedEmber.fireTicks());

				GaleEffect.Impulse baseGale = GaleEffect.scaledImpulse(spells, basePower, PVE, false, false);
				GaleEffect.Impulse rangedGale = GaleEffect.scaledImpulse(spells, rangedPower, PVE, false, false);
				assertEquals(baseGale.horizontal(), rangedGale.horizontal(), EPSILON);
				assertEquals(baseGale.upward(), rangedGale.upward(), EPSILON);

				RimeEffect.Scaled baseRime = RimeEffect.scaled(spells, basePower, PVE, false, false, false);
				RimeEffect.Scaled rangedRime = RimeEffect.scaled(spells, rangedPower, PVE, false, false, false);
				assertEquals(baseRime.damage(), rangedRime.damage(), EPSILON);
				assertEquals(baseRime.slowTicks(), rangedRime.slowTicks());
				assertEquals(baseRime.freezeTicks(), rangedRime.freezeTicks());

				assertEquals(WardManager.scaledAbsorption(4.0, basePower.control()),
						WardManager.scaledAbsorption(4.0, rangedPower.control()), EPSILON);
				assertEquals(WardManager.scaledDurationTicks(100, basePower.control()),
						WardManager.scaledDurationTicks(100, rangedPower.control()));
				var baseQuake = dev.voicesorcery.spell.effects.QuakeEffect.scaled(spells, basePower, PVE);
				var rangedQuake = dev.voicesorcery.spell.effects.QuakeEffect.scaled(spells, rangedPower, PVE);
				assertEquals(baseQuake.damage(), rangedQuake.damage(), EPSILON);
				assertEquals(baseQuake.horizontalKnockback(), rangedQuake.horizontalKnockback(), EPSILON);
				assertEquals(baseQuake.staggerTicks(), rangedQuake.staggerTicks());
			}
		}
	}
}

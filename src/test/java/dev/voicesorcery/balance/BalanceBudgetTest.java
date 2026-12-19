package dev.voicesorcery.balance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.effects.EmberEffect;
import dev.voicesorcery.spell.effects.RendEffect;
import dev.voicesorcery.spell.effects.RimeEffect;
import dev.voicesorcery.spell.effects.ShockEffect;
import dev.voicesorcery.spell.status.StatusMath;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Deterministic PvE balance benchmarks for the default flat 1.0x damage profile
 * and original plan cost/time formulas (5 Aether per Weight, 4/s regeneration
 * after 40 ticks, channel 10 + 3/Weight, cooldown base + 5/Weight).
 *
 * <p>Each 30-second simulation advances game ticks with the real cast cadence
 * (channel then cooldown), spends Aether at cast completion, credits direct
 * damage on the completion tick, and burns the target using vanilla's
 * remaining-fire-tick rule: while fire ticks are positive, 1 HP is dealt when
 * {@code remainingFireTicks % 20 == 0}, then one tick is removed. Ember's
 * stacked burn uses {@link EmberEffect#stackedFireTicks} so the benchmark and
 * production share the same extend-and-cap rule. Targets are treated as
 * surviving dummies for the full window; no randomness, travel time, or miss
 * penalty is modeled.</p>
 */
class BalanceBudgetTest {
	private static final int TICKS_PER_SECOND = 20;
	private static final int SIMULATION_TICKS = 30 * TICKS_PER_SECOND;
	private static final double EPSILON = 1.0E-9;
	private static final UUID PAGE_ID = UUID.fromString("00000000-0000-4000-8000-00000000b001");
	private static final SpellTargeting.Scaling PVE_SCALING = new SpellTargeting.Scaling(1.0, 1.0);

	// Full-charge sword DPS reference: damage * 1.6 attacks/second, no crits.
	private static final double WOODEN_SWORD_DPS = 4.0 * 1.6;
	private static final double STONE_SWORD_DPS = 5.0 * 1.6;
	private static final double IRON_SWORD_DPS = 6.0 * 1.6;
	private static final double DIAMOND_SWORD_DPS = 7.0 * 1.6;
	private static final double NETHERITE_SWORD_DPS = 8.0 * 1.6;
	private static final double NETHERITE_SHARPNESS_V_DPS = (8.0 + 3.0) * 1.6;

	// Gale balance budget: on flat ground one knockback cast should move a
	// zombie roughly 3-4 blocks, not launch it across the map. The dedicated
	// server self-tests measure actual displacement against these bounds; this
	// pure test keeps the configured knobs in a sane range around that budget.
	private static final double GALE_DISPLACEMENT_MIN_BLOCKS = 3.0;
	private static final double GALE_DISPLACEMENT_MAX_BLOCKS = 4.0;
	private static final double GALE_HORIZONTAL_MIN = 0.5;
	private static final double GALE_HORIZONTAL_MAX = 2.0;

	private record SimulationResult(
			CostModel.Preview preview,
			SpellPower power,
			double directPerHit,
			int burnTicksPerHit,
			int castsStarted,
			int casts,
			double directDamage,
			double burnDamage,
			double totalDamage,
			double dps,
			int remainingFireTicksAtEnd,
			int minAether
	) {
	}

	@Test
	void v014QuakeAndDeliveryProfilesStayBoundedAndDeterministic() {
		ServerConfig config = new ServerConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint quake = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE);
		SpellPower quakePower = SpellPower.of(quake, WandTier.APPRENTICE, balance);
		double quakeHit = dev.voicesorcery.spell.effects.QuakeEffect.directDamage(
				config.spells, quakePower, PVE_SCALING);
		assertEquals(6.0, quakeHit, EPSILON);
		PreviewMetrics quakeMetrics = PreviewMetrics.compute(quake, config, WandTier.APPRENTICE);
		assertEquals(1 + 8, quakeMetrics.maxTargets());
		assertEquals(Math.PI * 4.0, quakeMetrics.areaBlocks(), EPSILON);
		assertEquals(quakeHit + 8 * quakeHit, quakeMetrics.expectedTotalDamage(), 1.0E-6);
		assertEquals(quakeMetrics, PreviewMetrics.compute(quake, config, WandTier.APPRENTICE),
				"metrics are deterministic");

		Blueprint beamShock = Blueprint.forged(WordRegistry.BEAM, WordRegistry.SHOCK,
				List.of(WordRegistry.PIERCE), 0, 0);
		PreviewMetrics beamMetrics = PreviewMetrics.compute(beamShock, config, WandTier.APPRENTICE);
		assertEquals(3, beamMetrics.maxTargets());
		assertEquals(0.0, beamMetrics.areaBlocks(), EPSILON);
		assertEquals(10.0 * (1.0 + 0.7 + 0.49), beamMetrics.expectedTotalDamage(), 1.0E-6);

		Blueprint coneShock = Blueprint.forged(WordRegistry.CONE, WordRegistry.SHOCK)
				.withMutation(MutationRegistry.OVERLOAD);
		PreviewMetrics coneMetrics = PreviewMetrics.compute(coneShock, config, WandTier.APPRENTICE);
		assertEquals(6, coneMetrics.maxTargets());
		assertEquals(10.0 * 1.6 + 5.0 * 10.0, coneMetrics.expectedTotalDamage(), 1.0E-6);
		assertTrue(Double.isFinite(coneMetrics.areaBlocks()) && coneMetrics.areaBlocks() > 0.0);
	}

	@Test
	void swordReferenceConstantsMatchFullChargeBaseline() {
		assertEquals(6.4, WOODEN_SWORD_DPS, EPSILON);
		assertEquals(8.0, STONE_SWORD_DPS, EPSILON);
		assertEquals(9.6, IRON_SWORD_DPS, EPSILON);
		assertEquals(11.2, DIAMOND_SWORD_DPS, EPSILON);
		assertEquals(12.8, NETHERITE_SWORD_DPS, EPSILON);
		assertEquals(17.6, NETHERITE_SHARPNESS_V_DPS, EPSILON);
	}

	@Test
	void benchmarkMatrixMeetsCostAndFlatDamageConsistency() {
		ServerConfig config = new ServerConfig();
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);

		assertBenchmarkCase(config,
				"Apprentice Flick+Ember",
				fireDart, WandTier.APPRENTICE,
				3, 0, 1.00, 1.00,
				5.0, 80, 54, 9,
				2.42, 2.58);
		assertBenchmarkCase(config,
				"Apprentice Cinder+size2",
				fireDart.withSizeLevel(2).withMutation(MutationRegistry.CINDER), WandTier.APPRENTICE,
				6, 3, 1.00, 1.30,
				5.0, 156, 78, 5,
				1.75, 1.92);
		assertBenchmarkCase(config,
				"Adept Flick+Ember",
				fireDart, WandTier.ADEPT,
				3, 0, 1.00, 1.50,
				5.0, 120, 54, 11,
				2.85, 3.02);
		assertBenchmarkCase(config,
				"Adept Flare+size2",
				fireDart.withSizeLevel(2).withMutation(MutationRegistry.FLARE), WandTier.ADEPT,
				7, 3, 1.00, 1.95,
				5.0, 156, 86, 6,
				1.92, 2.08);
		assertBenchmarkCase(config,
				"Adept Flare+Split+size2 (parent only)",
				fireDart.withSizeLevel(2)
						.withMutation(MutationRegistry.FLARE)
						.withAddedModifier(WordRegistry.SPLIT),
				WandTier.ADEPT,
				9, 4, 1.00, 2.10,
				5.0, 168, 102, 5,
				1.72, 1.88);
	}

	@Test
	void defaultDamageStaysFlatWhileTierAndFocusRaiseControlCostAndCapacity() {
		ServerConfig config = new ServerConfig();
		Blueprint basic = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		Blueprint focused = basic.withSizeLevel(2).withMutation(MutationRegistry.CINDER);
		Blueprint invested = basic.withSizeLevel(2).withMutation(MutationRegistry.FLARE);

		SimulationResult apprenticeBasic = simulate(config, basic, WandTier.APPRENTICE);
		SimulationResult apprenticeFocused = simulate(config, focused, WandTier.APPRENTICE);
		SimulationResult adeptBasic = simulate(config, basic, WandTier.ADEPT);
		SimulationResult adeptFocusedSamePage = simulate(config, focused, WandTier.ADEPT);
		SimulationResult adeptInvested = simulate(config, invested, WandTier.ADEPT);

		// Direct damage stays flat at 1.0x across tiers and focus points.
		for (SimulationResult result : List.of(apprenticeBasic, apprenticeFocused,
				adeptBasic, adeptFocusedSamePage, adeptInvested)) {
			assertEquals(1.00, result.power().damage(), EPSILON);
			assertEquals(5.0, result.directPerHit(), EPSILON);
		}

		// Adept's advantage is control, capacity, and sustained casting, not a
		// 2x direct-damage spike.
		assertTrue(adeptBasic.dps() > apprenticeBasic.dps());
		assertEquals(apprenticeBasic.directPerHit(), adeptBasic.directPerHit(), EPSILON);
		assertTrue(adeptBasic.power().control() > apprenticeBasic.power().control());
		assertTrue(adeptBasic.burnTicksPerHit() > apprenticeBasic.burnTicksPerHit());
		assertTrue(config.toBalanceDefaults().caps(WandTier.ADEPT).maxAether()
				> config.toBalanceDefaults().caps(WandTier.APPRENTICE).maxAether());

		// Focus points raise control, burn duration, weight, and Aether cost,
		// but never multiply direct damage.
		assertTrue(apprenticeFocused.power().focusPoints() > apprenticeBasic.power().focusPoints());
		assertEquals(apprenticeBasic.directPerHit(), apprenticeFocused.directPerHit(), EPSILON);
		assertTrue(apprenticeFocused.burnTicksPerHit() > apprenticeBasic.burnTicksPerHit());
		assertTrue(apprenticeFocused.preview().aetherCost() > apprenticeBasic.preview().aetherCost());
		assertTrue(apprenticeFocused.preview().weight() > apprenticeBasic.preview().weight());

		assertTrue(adeptFocusedSamePage.power().focusPoints() > 0);
		assertEquals(adeptBasic.directPerHit(), adeptFocusedSamePage.directPerHit(), EPSILON);
		assertTrue(adeptFocusedSamePage.power().control() > adeptBasic.power().control());
		assertTrue(adeptFocusedSamePage.burnTicksPerHit() > adeptBasic.burnTicksPerHit());

		assertTrue(adeptInvested.power().focusPoints() > adeptBasic.power().focusPoints());
		assertEquals(adeptBasic.directPerHit(), adeptInvested.directPerHit(), EPSILON);
		assertTrue(adeptInvested.burnTicksPerHit() > adeptBasic.burnTicksPerHit());
		assertTrue(adeptInvested.preview().aetherCost() > adeptBasic.preview().aetherCost());
	}

	@Test
	void splitChildrenAddOutputOnceWithoutDoubleScaling() {
		ServerConfig config = new ServerConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint splitBlueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)
				.withSizeLevel(2)
				.withMutation(MutationRegistry.FLARE)
				.withAddedModifier(WordRegistry.SPLIT);

		SimulationResult parent = simulate(config, splitBlueprint, WandTier.ADEPT);
		assertEquals(4, parent.power().focusPoints());
		assertTrue(parent.dps() >= 1.72 && parent.dps() <= 1.88,
				"parent-only Split benchmark should stay in 1.72-1.88 band: " + parent.dps());

		SpellPower parentPower = parent.power();
		SpellPower childPower = parentPower.scale(config.spells.splitChildPotency);
		assertEquals(1.00, parentPower.damage(), EPSILON);
		assertEquals(parentPower.damage() * 0.6, childPower.damage(), EPSILON);
		assertEquals(parentPower.control() * 0.6, childPower.control(), EPSILON);
		assertTrue(Math.abs(childPower.damage() - parentPower.damage() * 0.36) > 1.0E-6,
				"Split must scale once (0.6), not twice (0.36)");
		assertEquals(parentPower.focusPoints(), childPower.focusPoints());

		EmberEffect.ScaledOutput parentHit = EmberEffect.scaled(
				config.spells, parentPower, PVE_SCALING, false);
		EmberEffect.ScaledOutput childHit = EmberEffect.scaled(
				config.spells, childPower, PVE_SCALING, false);
		assertEquals(5.0, parentHit.directDamage(), EPSILON);
		assertEquals(168, parentHit.fireTicks());
		assertEquals(3.0, childHit.directDamage(), EPSILON);
		assertEquals(101, childHit.fireTicks(), "Split-scaled child burn ticks");
		assertTrue(childHit.directDamage() < parentHit.directDamage());
		assertTrue(childHit.fireTicks() < parentHit.fireTicks());

		// Two children landing add 1.2x the parent's direct hit: parent + 2
		// children = 2.2x parent direct output, all with one 0.6 scale each.
		double twoChildDirect = 2.0 * childHit.directDamage();
		assertEquals(parentHit.directDamage() * 1.2, twoChildDirect, EPSILON);
		assertEquals(parentHit.directDamage() * 2.2, parentHit.directDamage() + twoChildDirect, EPSILON);
		assertTrue(parentHit.directDamage() + twoChildDirect > parentHit.directDamage());
		assertTrue(balance.caps(WandTier.ADEPT).weightCap() >= parent.preview().weight());
	}

	@Test
	void galeKnockbackKnobsStayInDocumentedSaneRange() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		assertTrue(GALE_DISPLACEMENT_MIN_BLOCKS >= 3.0 && GALE_DISPLACEMENT_MAX_BLOCKS <= 4.0,
				"documented displacement budget should remain 3-4 blocks");
		assertTrue(spells.galeHorizontal >= GALE_HORIZONTAL_MIN && spells.galeHorizontal <= GALE_HORIZONTAL_MAX,
				"galeHorizontal " + spells.galeHorizontal + " outside sane range");
		assertTrue(spells.galeUpward >= 0.1 && spells.galeUpward <= 0.6,
				"galeUpward " + spells.galeUpward + " outside sane range");
		assertTrue(spells.gustMultiplier >= 1.0 && spells.gustMultiplier <= 1.5,
				"gustMultiplier " + spells.gustMultiplier + " outside sane range");
		assertTrue(spells.updraftBonusLift >= 0.2 && spells.updraftBonusLift <= 0.6,
				"updraftBonusLift " + spells.updraftBonusLift + " outside sane range");
		assertEquals(2.0, spells.galeHorizontal, 0.0001);
		assertEquals(0.35, spells.galeUpward, 0.0001);
		assertEquals(1.35, spells.gustMultiplier, 0.0001);
		assertEquals(0.45, spells.updraftBonusLift, 0.0001);
	}

	@Test
	void mutationRolesStayMechanicallyDistinct() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		SpellPower power = new SpellPower(WandTier.APPRENTICE, 1.0, 1.0, 0);

		ShockEffect.Scaled shockBase = ShockEffect.scaled(spells, power, PVE_SCALING, false);
		ShockEffect.Scaled shockOverload = ShockEffect.scaled(spells, power, PVE_SCALING, true);
		assertEquals(shockBase.damage(), shockBase.baseDamage(), EPSILON);
		assertEquals(shockBase.baseDamage() * spells.overloadDamageMultiplier,
				shockOverload.damage(), EPSILON, "Overload boosts only the primary Shock hit");
		double chainHop = ShockEffect.chainHopDamage(spells, power, PVE_SCALING, 1);
		assertTrue(chainHop > 0.0 && chainHop < shockBase.damage(),
				"Chain adds falloff jumps rather than boosting the primary hit");

		RimeEffect.Scaled rimeBase = RimeEffect.scaled(spells, power, PVE_SCALING, false, false, false);
		RimeEffect.Scaled rimeDeepChill = RimeEffect.scaled(spells, power, PVE_SCALING, true, false, false);
		assertEquals(rimeBase.damage(), rimeDeepChill.damage(), EPSILON,
				"Deep Chill extends control without direct damage");
		assertTrue(rimeDeepChill.slowTicks() > rimeBase.slowTicks());
		assertTrue(rimeDeepChill.freezeTicks() > rimeBase.freezeTicks());
		RimeEffect.Scaled frostbiteUncontrolled = RimeEffect.scaled(spells, power, PVE_SCALING, false, true, false);
		RimeEffect.Scaled frostbiteControlled = RimeEffect.scaled(spells, power, PVE_SCALING, false, true, true);
		assertEquals(rimeBase.damage(), frostbiteUncontrolled.damage(), EPSILON);
		assertTrue(frostbiteControlled.damage() > rimeBase.damage(),
				"Frostbite adds conditional shatter damage only on already-controlled targets");

		double rendDirect = RendEffect.directDamage(spells, power, PVE_SCALING);
		double rendBleed = RendEffect.bleedDamagePerStack(spells, power, PVE_SCALING, false);
		double deepCutBleed = RendEffect.bleedDamagePerStack(spells, power, PVE_SCALING, true);
		assertEquals(rendDirect, RendEffect.directDamage(spells, power, PVE_SCALING), EPSILON,
				"Deep Cut leaves the physical impact unchanged");
		assertEquals(rendBleed * spells.deepCutBleedMultiplier, deepCutBleed, EPSILON);
		assertEquals(spells.rendBleedDurationTicks + spells.deepCutBonusDurationTicks,
				RendEffect.bleedDurationTicks(spells, true));
		var sunder = StatusMath.sunderModifier(spells.sunderArmorReduction);
		assertEquals(-spells.sunderArmorReduction, sunder.amount(), EPSILON);
		assertEquals(net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL,
				sunder.operation());
		assertEquals(StatusMath.SUNDER_MODIFIER_ID, sunder.id());
	}

	@Test
	void fireImmuneTargetTakesZeroEmberDamageAndDiesToShockRendRime() {
		ServerConfig config = new ServerConfig();
		Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		Blueprint shock = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK);
		Blueprint rend = Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND);
		Blueprint rime = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME);

		DiversityResult emberImmune = simulateDiversity(config, ember, WandTier.APPRENTICE, TargetProfile.FIRE_IMMUNE);
		assertEquals(0.0, emberImmune.totalDamage(), EPSILON, "Ember must deal zero damage to fire-immune targets");
		assertEquals(-1, emberImmune.killTick(), "fire-immune target cannot be killed by Ember");

		DiversityResult shockImmune = simulateDiversity(config, shock, WandTier.APPRENTICE, TargetProfile.FIRE_IMMUNE);
		DiversityResult rendImmune = simulateDiversity(config, rend, WandTier.APPRENTICE, TargetProfile.FIRE_IMMUNE);
		// Basic Apprentice Rime is control-first and cannot sustain enough casts
		// under plan costs to finish 20 HP inside 30 s; Adept capacity does.
		DiversityResult rimeImmune = simulateDiversity(config, rime, WandTier.ADEPT, TargetProfile.FIRE_IMMUNE);
		for (DiversityResult result : List.of(shockImmune, rendImmune, rimeImmune)) {
			assertTrue(result.totalDamage() > 0.0, "non-fire effects must deal damage to fire-immune targets");
			assertTrue(result.killTick() >= 0 && result.killTick() < SIMULATION_TICKS,
					"non-fire effect should kill the fire-immune target within 30 s");
			assertTrue(result.dps() > 0.5, "non-fire kill rate should be positive and competitive: " + result.dps());
		}
		assertTrue(shockImmune.killTick() < rimeImmune.killTick(),
				"instant Shock should kill the fire-immune target faster than low-damage Rime");
		assertTrue(rendImmune.killTick() < rimeImmune.killTick(),
				"Rend impact + bleed should kill the fire-immune target faster than basic Rime");

		DiversityResult normalEmber = simulateDiversity(config, ember, WandTier.APPRENTICE, TargetProfile.NORMAL);
		assertTrue(normalEmber.killTick() >= 0 && normalEmber.killTick() < SIMULATION_TICKS,
				"existing Ember PvE kill cadence must keep working against normal targets");
	}

	@Test
	void armoredAndBossProfilesKeepDistinctDamagePaths() {
		ServerConfig config = new ServerConfig();
		Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		Blueprint shock = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK);
		Blueprint rend = Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND);
		Blueprint rime = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME);

		DiversityResult normalShock = simulateDiversity(config, shock, WandTier.APPRENTICE, TargetProfile.NORMAL);
		DiversityResult armoredShock = simulateDiversity(config, shock, WandTier.APPRENTICE, TargetProfile.ARMORED);
		assertEquals(normalShock.killTick(), armoredShock.killTick(),
				"Shock bypasses armor so armored and normal kill timing match");

		DiversityResult normalRime = simulateDiversity(config, rime, WandTier.ADEPT, TargetProfile.NORMAL);
		DiversityResult armoredRime = simulateDiversity(config, rime, WandTier.ADEPT, TargetProfile.ARMORED);
		assertTrue(normalRime.killTick() >= 0);
		assertTrue(armoredRime.killTick() > normalRime.killTick(),
				"armor halves Rime direct cold damage and delays the kill");
		assertTrue(armoredRime.casts() > normalRime.casts(), "armored Rime needs more casts under flat damage");

		DiversityResult armoredEmber = simulateDiversity(config, ember, WandTier.APPRENTICE, TargetProfile.ARMORED);
		assertTrue(armoredEmber.totalDamage() > 0.0);
		DiversityResult armoredRend = simulateDiversity(config, rend, WandTier.APPRENTICE, TargetProfile.ARMORED);
		assertTrue(armoredRend.totalDamage() > 0.0, "Rend bleed still bypasses armor");
		Blueprint sunder = rend.withMutation(MutationRegistry.SUNDER);
		DiversityResult normalSunder = simulateDiversity(config, sunder, WandTier.APPRENTICE, TargetProfile.ARMORED);
		assertTrue(normalSunder.totalDamage() > 0.0 && normalSunder.killTick() >= 0,
				"Sunder Rend should still deal positive armored damage");
		double armoredFactorWhileSundered =
				1.0 - (1.0 - 0.5) * (1.0 - config.spells.sunderArmorReduction);
		assertTrue(armoredFactorWhileSundered > 0.5,
				"Sunder increases later physical Rend impact damage against armored targets");

		DiversityResult bossShock = simulateDiversity(config, shock, WandTier.ADEPT, TargetProfile.BOSS);
		DiversityResult bossRend = simulateDiversity(config, rend, WandTier.APPRENTICE, TargetProfile.BOSS);
		DiversityResult bossRime = simulateDiversity(config, rime, WandTier.APPRENTICE, TargetProfile.BOSS);
		DiversityResult bossEmber = simulateDiversity(config, ember, WandTier.APPRENTICE, TargetProfile.BOSS);
		assertTrue(bossShock.killTick() >= 0 && bossShock.killTick() < SIMULATION_TICKS,
				"Adept Shock should burst a high-health boss profile within 30 s");
		for (DiversityResult result : List.of(bossRend, bossRime, bossEmber)) {
			assertTrue(result.totalDamage() > 0.0, "boss profile should take positive damage");
		}
	}

	private enum TargetProfile {
		NORMAL(20.0, false, 0.0),
		FIRE_IMMUNE(20.0, true, 0.0),
		ARMORED(20.0, false, 10.0),
		BOSS(80.0, false, 0.0);

		final double maxHealth;
		final boolean fireImmune;
		final double armor;

		TargetProfile(double maxHealth, boolean fireImmune, double armor) {
			this.maxHealth = maxHealth;
			this.fireImmune = fireImmune;
			this.armor = armor;
		}
	}

	private record DiversityResult(
			CostModel.Preview preview,
			SpellPower power,
			double totalDamage,
			double dps,
			int killTick,
			int casts
	) {
	}

	/**
	 * Deterministic 30-second damage-diversity profile simulation. Armored
	 * targets apply a 50% mitigation to non-bypass damage; Shock and Rend bleed
	 * bypass it, and Sunder improves later Rend impacts. Fire-immune targets
	 * ignore Ember direct damage and burn entirely.
	 */
	private static DiversityResult simulateDiversity(
			ServerConfig config,
			Blueprint blueprint,
			WandTier tier,
			TargetProfile profile
	) {
		BalanceDefaults balance = config.toBalanceDefaults();
		SpellPower power = SpellPower.of(blueprint, tier, balance);
		CostModel.Preview preview = new CostModel(balance).preview(blueprint);
		ServerConfig.Spells spells = config.spells;
		Identifier effect = blueprint.effect();
		Identifier mutation = blueprint.mutation();
		boolean cinder = MutationRegistry.CINDER.equals(mutation);
		boolean deepChill = MutationRegistry.DEEP_CHILL.equals(mutation);
		boolean frostbite = MutationRegistry.FROSTBITE.equals(mutation);
		boolean overload = MutationRegistry.OVERLOAD.equals(mutation);
		boolean deepCut = MutationRegistry.DEEP_CUT.equals(mutation);
		boolean sunder = MutationRegistry.SUNDER.equals(mutation);

		int maxAether = balance.caps(tier).maxAether();
		PlayerProgress progress = new PlayerProgress();
		progress.setAether(maxAether);

		int activeEndTick = -1;
		long readyTick = 0L;
		int castsStarted = 0;
		int casts = 0;
		double health = profile.maxHealth;
		double totalDamage = 0.0;
		int killTick = -1;
		int remainingFireTicks = 0;
		long slowUntil = -1L;
		long frozenUntil = -1L;
		long sunderUntil = -1L;
		StatusMath.BleedState bleed = null;

		for (int tick = 0; tick < SIMULATION_TICKS && killTick < 0; tick++) {
			progress.tickRegen(tick, maxAether, spells.aetherRegenDelayTicks, spells.aetherRegenPerSecond);

			if (bleed != null && tick > bleed.expiryTick()) {
				bleed = null;
			}
			if (bleed != null && bleed.pulseDue(tick)) {
				double pulse = bleed.stacks() * bleed.perStackDamage();
				totalDamage += pulse;
				health -= pulse;
				if (health <= 0.0) {
					killTick = tick;
					break;
				}
				long nextPulse = StatusMath.nextPulseAfter(
						bleed.nextPulseTick(), tick, spells.rendBleedIntervalTicks);
				bleed = new StatusMath.BleedState(
						bleed.stacks(), bleed.perStackDamage(), bleed.expiryTick(), nextPulse);
			}

			if (activeEndTick >= 0 && tick >= activeEndTick) {
				progress.spendAether(preview.aetherCost());
				progress.setCooldown(PAGE_ID, tick + preview.cooldownTicks());
				progress.markCastActivity(tick);
				casts++;
				double dealt = 0.0;
				if (WordRegistry.EMBER.equals(effect)) {
					if (!profile.fireImmune) {
						EmberEffect.ScaledOutput ember = EmberEffect.scaled(spells, power, PVE_SCALING, cinder);
						dealt = ember.directDamage() * (profile == TargetProfile.ARMORED ? 0.5 : 1.0);
						remainingFireTicks = EmberEffect.stackedFireTicks(
								remainingFireTicks, ember.fireTicks(), spells.emberMaxFireTicks);
					}
				} else if (WordRegistry.RIME.equals(effect)) {
					boolean controlled = slowUntil > tick || frozenUntil > tick;
					RimeEffect.Scaled rime = RimeEffect.scaled(
							spells, power, PVE_SCALING, deepChill, frostbite, controlled);
					dealt = rime.damage() * (profile == TargetProfile.ARMORED ? 0.5 : 1.0);
					if (health - dealt > 0.0) {
						slowUntil = Math.max(slowUntil, tick + rime.slowTicks());
						frozenUntil = Math.max(frozenUntil, tick + rime.freezeTicks());
					}
				} else if (WordRegistry.SHOCK.equals(effect)) {
					ShockEffect.Scaled shock = ShockEffect.scaled(spells, power, PVE_SCALING, overload);
					dealt = shock.damage();
				} else if (WordRegistry.REND.equals(effect)) {
					double factor = profile == TargetProfile.ARMORED ? 0.5 : 1.0;
					if (profile == TargetProfile.ARMORED && sunder && tick <= sunderUntil) {
						factor = 1.0 - (1.0 - factor) * (1.0 - spells.sunderArmorReduction);
					}
					dealt = RendEffect.directDamage(spells, power, PVE_SCALING) * factor;
					if (health - dealt > 0.0) {
						double perStack = RendEffect.bleedDamagePerStack(spells, power, PVE_SCALING, deepCut);
						bleed = StatusMath.applyBleed(
								bleed,
								tick,
								perStack,
								config.caps.maxBleedStacksPerTarget,
								spells.rendBleedDurationTicks,
								deepCut ? spells.deepCutBonusDurationTicks : 0,
								spells.rendBleedMaxDurationTicks,
								spells.rendBleedIntervalTicks);
						if (sunder && profile.armor > 0.0) {
							sunderUntil = tick + Math.min(
									StatusMath.MAX_SUNDER_DURATION_TICKS, spells.sunderDurationTicks);
						}
					}
				}
				totalDamage += dealt;
				health -= dealt;
				if (health <= 0.0) {
					killTick = tick;
					break;
				}
				activeEndTick = -1;
				readyTick = (long) tick + preview.cooldownTicks();
			}

			if (activeEndTick < 0 && tick >= readyTick && progress.aether() >= preview.aetherCost()) {
				activeEndTick = tick + preview.channelTicks();
				castsStarted++;
			}

			if (remainingFireTicks > 0) {
				if (remainingFireTicks % 20 == 0) {
					totalDamage += 1.0;
					health -= 1.0;
					if (health <= 0.0) {
						killTick = tick;
						break;
					}
				}
				remainingFireTicks--;
			}
		}

		double dps = totalDamage / (SIMULATION_TICKS / (double) TICKS_PER_SECOND);
		return new DiversityResult(preview, power, totalDamage, dps, killTick, casts);
	}

	@Test
	void spellAndBalancePackagesContainNoRandomApiUse() throws IOException {
		Pattern forbidden = Pattern.compile(
				"\\b(?:Random|ThreadLocalRandom|SecureRandom|SplittableRandom)\\b"
						+ "|Math\\.random\\s*\\(|\\bnext(?:Int|Double|Float|Long|Boolean)\\s*\\(");
		List<Path> roots = List.of(
				Path.of("src/main/java/dev/voicesorcery/spell"),
				Path.of("src/main/java/dev/voicesorcery/balance"));
		for (Path root : roots) {
			assertTrue(Files.isDirectory(root), "source root should exist: " + root);
			try (Stream<Path> files = Files.walk(root)) {
				for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
					String source = Files.readString(file);
					assertFalse(forbidden.matcher(source).find(),
							"deterministic spell/balance code must not use random APIs: " + file);
				}
			}
		}
	}

	private static void assertBenchmarkCase(
			ServerConfig config,
			String label,
			Blueprint blueprint,
			WandTier tier,
			int expectedWeight,
			int expectedFocus,
			double expectedDamagePower,
			double expectedControlPower,
			double expectedDirectPerHit,
			int expectedBurnTicksPerHit,
			int expectedCycleTicks,
			int expectedCasts,
			double minDps,
			double maxDps
	) {
		BalanceDefaults balance = config.toBalanceDefaults();
		SimulationResult result = simulate(config, blueprint, tier);
		CostModel.Preview preview = result.preview();

		assertEquals(expectedWeight, preview.weight(), label + " weight");
		assertEquals(expectedWeight * balance.aetherPerWeight(), preview.aetherCost(), label + " Aether cost");
		assertEquals(expectedCycleTicks, preview.channelTicks() + preview.cooldownTicks(),
				label + " channel + cooldown cycle");
		assertEquals(expectedFocus, result.power().focusPoints(), label + " focus");
		assertEquals(expectedDamagePower, result.power().damage(), EPSILON, label + " damage power");
		assertEquals(expectedControlPower, result.power().control(), EPSILON, label + " control power");
		assertEquals(expectedDirectPerHit, result.directPerHit(), EPSILON, label + " direct per hit");
		assertEquals(expectedBurnTicksPerHit, result.burnTicksPerHit(), label + " burn ticks per hit");

		assertEquals(expectedCasts, result.casts(), label + " cast completions");
		assertTrue(result.castsStarted() >= result.casts()
				&& result.castsStarted() - result.casts() <= 1,
				label + " at most one channel may still be in progress at window end");
		assertEquals(expectedDirectPerHit * expectedCasts, result.directDamage(), 1.0E-6,
				label + " direct damage credited on completion");
		assertEquals(result.directDamage() + result.burnDamage(), result.totalDamage(), EPSILON,
				label + " total must be direct + burn without double counting");
		assertTrue(result.burnDamage() > 0.0, label + " should deliver burn damage");
		assertTrue(result.burnDamage() < result.casts() * expectedBurnTicksPerHit / 20.0,
				label + " must not credit full burn on every hit (actual " + result.burnDamage()
						+ ", naive " + (result.casts() * expectedBurnTicksPerHit / 20.0) + ")");
		assertTrue(result.dps() >= minDps && result.dps() <= maxDps,
				label + " raw DPS " + result.dps() + " outside target band [" + minDps + ", " + maxDps + "]");

		assertTrue(preview.weight() <= balance.caps(tier).weightCap(), label + " fits tier weight cap");
		assertTrue(preview.aetherCost() <= balance.caps(tier).maxAether(), label + " fits Aether pool");
		int maxAether = balance.caps(tier).maxAether();
		assertTrue(result.minAether() < maxAether / 2,
				label + " repeated casting should meaningfully drain Aether, min=" + result.minAether());
		double regenPerCycle = config.spells.aetherRegenPerSecond
				* (expectedCycleTicks / (double) TICKS_PER_SECOND);
		assertTrue(regenPerCycle < preview.aetherCost(),
				label + " regen per cycle " + regenPerCycle + " must stay below cost " + preview.aetherCost());
	}

	private static SimulationResult simulate(ServerConfig config, Blueprint blueprint, WandTier tier) {
		BalanceDefaults balance = config.toBalanceDefaults();
		SpellPower power = SpellPower.of(blueprint, tier, balance);
		CostModel.Preview preview = new CostModel(balance).preview(blueprint);
		EmberEffect.ScaledOutput ember = EmberEffect.scaled(
				config.spells,
				power,
				PVE_SCALING,
				MutationRegistry.CINDER.equals(blueprint.mutation()));
		double directPerHit = ember.directDamage();
		int burnTicksPerHit = ember.fireTicks();

		int maxAether = balance.caps(tier).maxAether();
		PlayerProgress progress = new PlayerProgress();
		progress.setAether(maxAether);

		int activeEndTick = -1;
		long readyTick = 0L;
		int castsStarted = 0;
		int castsCompleted = 0;
		double directDamage = 0.0;
		double burnDamage = 0.0;
		int remainingFireTicks = 0;
		int minAether = maxAether;

		for (int tick = 0; tick < SIMULATION_TICKS; tick++) {
			progress.tickRegen(tick, maxAether, config.spells.aetherRegenDelayTicks,
					config.spells.aetherRegenPerSecond);

			if (activeEndTick >= 0 && tick >= activeEndTick) {
				progress.spendAether(preview.aetherCost());
				progress.setCooldown(PAGE_ID, tick + preview.cooldownTicks());
				progress.markCastActivity(tick);
				castsCompleted++;
				directDamage += directPerHit;
				remainingFireTicks = EmberEffect.stackedFireTicks(
						remainingFireTicks, burnTicksPerHit, config.spells.emberMaxFireTicks);
				activeEndTick = -1;
				readyTick = (long) tick + preview.cooldownTicks();
			}

			// CastService.begin does not refresh cast activity; only completion does.
			if (activeEndTick < 0 && tick >= readyTick && progress.aether() >= preview.aetherCost()) {
				activeEndTick = tick + preview.channelTicks();
				castsStarted++;
			}

			// Vanilla remaining-fire-tick rule: damage 1 HP when the counter is a
			// multiple of 20, then decrement it by one.
			if (remainingFireTicks > 0) {
				if (remainingFireTicks % 20 == 0) {
					burnDamage += 1.0;
				}
				remainingFireTicks--;
			}

			minAether = Math.min(minAether, progress.aether());
		}

		double totalDamage = directDamage + burnDamage;
		double dps = totalDamage / (SIMULATION_TICKS / (double) TICKS_PER_SECOND);
		return new SimulationResult(
				preview,
				power,
				directPerHit,
				burnTicksPerHit,
				castsStarted,
				castsCompleted,
				directDamage,
				burnDamage,
				totalDamage,
				dps,
				remainingFireTicks,
				minAether
		);
	}
}

package dev.voicesorcery.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.word.WordRegistry;

/** Config merge, clamping, and old-file compatibility checks. */
final class ServerConfigMergeTest {
	private static final double EPSILON = 1.0E-9;

	@Test
	void oldStyleJsonReceivesNewDefaultsAndKeepsOverrides() {
		JsonObject old = JsonParser.parseString("""
				{
				  "schemaVersion": 1,
				  "spells": {
				    "emberDamage": 4.0,
				    "galeHorizontal": 0.8,
				    "emberFireTicks": 60
				  },
				  "balance": {
				    "aetherPerWeight": 3,
				    "wandCaps": {
				      "apprentice": { "weightCap": 5 }
				    }
				  }
				}
				""").getAsJsonObject();

		ServerConfig config = ServerConfig.fromMergedJson(old);

		// Existing custom playtest values survive the merge unchanged.
		assertEquals(4.0, config.spells.emberDamage, EPSILON);
		assertEquals(0.8, config.spells.galeHorizontal, EPSILON);
		assertEquals(60, config.spells.emberFireTicks);
		assertEquals(3, config.balance.aetherPerWeight);
		assertEquals(5, config.balance.wandCaps.get(WandTier.APPRENTICE.id()).weightCap);
		assertEquals(100, config.balance.wandCaps.get(WandTier.APPRENTICE.id()).maxAether);

		// Additive v0.1.2 and v0.1.3 fields arrive from defaults.
		assertEquals(240, config.spells.emberMaxFireTicks);
		assertEquals(30, config.spells.deepChillBonusFreezeTicks);
		assertEquals(10.0, config.spells.shockDamage, EPSILON);
		assertEquals(1.6, config.spells.overloadDamageMultiplier, EPSILON);
		assertEquals(6.0, config.spells.shockChainRange, EPSILON);
		assertEquals(2, config.spells.shockChainMaxJumps);
		assertEquals(0.65, config.spells.shockChainFalloff, EPSILON);
		assertEquals(5.0, config.spells.rendDamage, EPSILON);
		assertEquals(0.75, config.spells.rendBleedDamagePerStack, EPSILON);
		assertEquals(20, config.spells.rendBleedIntervalTicks);
		assertEquals(100, config.spells.rendBleedDurationTicks);
		assertEquals(200, config.spells.rendBleedMaxDurationTicks);
		assertEquals(1.5, config.spells.deepCutBleedMultiplier, EPSILON);
		assertEquals(20, config.spells.deepCutBonusDurationTicks);
		assertEquals(0.25, config.spells.sunderArmorReduction, EPSILON);
		assertEquals(120, config.spells.sunderDurationTicks);
		assertEquals(5, config.caps.maxBleedStacksPerTarget);
		assertEquals(256, config.caps.maxActiveStatuses);
		assertEquals(2, config.caps.maxModifiersPerBlueprint);
		assertEquals(6, config.caps.maxConeTargets);
		assertEquals(3, config.caps.maxPierceTargets);
		assertEquals(8, config.caps.maxDetonateTargets);
		assertEquals(128, config.caps.maxPendingAftershocks);
		assertEquals(12, config.spells.beamRanges[0]);
		assertEquals(16, config.spells.beamRanges[1]);
		assertEquals(20, config.spells.beamRanges[2]);
		assertEquals(0.35, config.spells.beamHitRadius, EPSILON);
		assertEquals(4, config.spells.coneRanges[0]);
		assertEquals(30.0, config.spells.coneHalfAnglesDegrees[0], EPSILON);
		assertEquals(10.0, config.spells.flareConeHalfAngleBonusDegrees, EPSILON);
		assertEquals(6.0, config.spells.quakeDamage, EPSILON);
		assertEquals(2.0, config.spells.quakeBaseRadius, EPSILON);
		assertEquals(1.25, config.spells.quakeKnockbackHorizontal, EPSILON);
		assertEquals(0.15, config.spells.quakeKnockbackUpward, EPSILON);
		assertEquals(30, config.spells.quakeStaggerTicks);
		assertEquals(0, config.spells.quakeStaggerAmplifier);
		assertEquals(20, config.spells.quakeAftershockDelayTicks);
		assertEquals(0.6, config.spells.quakeAftershockPotency, EPSILON);
		assertEquals(1.0, config.spells.quakeAftershockPullStrength, EPSILON);
		assertEquals(4, config.spells.quakeAftershockPullTicks);
		assertEquals(20, config.spells.quakeConcussionBonusStaggerTicks);
		assertEquals(60, config.spells.quakeConcussionWeaknessTicks);
		assertEquals(8.0, config.spells.maxAreaRadius, EPSILON);
		assertEquals(6.0, config.spells.chainRange, EPSILON);
		assertEquals(2, config.spells.chainMaxJumps);
		assertEquals(0.65, config.spells.chainFalloff, EPSILON);
		assertEquals(0.7, config.spells.pierceFalloff, EPSILON);
		assertEquals(1.0, config.spells.detonateBonusRadius, EPSILON);
		assertEquals(0.0, config.balance.focusDamageBonusPerPoint, EPSILON);
		assertEquals(0.10, config.balance.focusControlBonusPerPoint, EPSILON);
		ServerConfig.WandPowerData apprentice = config.balance.wandPower.get(WandTier.APPRENTICE.id());
		ServerConfig.WandPowerData adept = config.balance.wandPower.get(WandTier.ADEPT.id());
		assertNotNull(apprentice);
		assertNotNull(adept);
		assertEquals(1.00, apprentice.damageMultiplier, EPSILON);
		assertEquals(1.00, apprentice.controlMultiplier, EPSILON);
		assertEquals(1.00, adept.damageMultiplier, EPSILON);
		assertEquals(1.50, adept.controlMultiplier, EPSILON);

		BalanceDefaults balance = config.toBalanceDefaults();
		assertEquals(3, balance.aetherPerWeight());
		assertEquals(5, balance.caps(WandTier.APPRENTICE).weightCap());
		assertEquals(new WandTier.Power(1.00, 1.00), balance.power(WandTier.APPRENTICE));
		assertEquals(new WandTier.Power(1.00, 1.50), balance.power(WandTier.ADEPT));
		assertEquals(0.0, balance.focusDamageBonusPerPoint(), EPSILON);
		assertEquals(0.10, balance.focusControlBonusPerPoint(), EPSILON);
		// New Words, mutations, and area factors are filled from defaults when
		// an old config only carries the original entries.
		assertEquals(3, balance.wordWeight(WordRegistry.SHOCK));
		assertEquals(2, balance.wordWeight(WordRegistry.REND));
		assertEquals(3, balance.wordWeight(WordRegistry.BEAM));
		assertEquals(2, balance.wordWeight(WordRegistry.CONE));
		assertEquals(3, balance.wordWeight(WordRegistry.QUAKE));
		assertEquals(3, balance.wordWeight(WordRegistry.CHAIN));
		assertEquals(2, balance.wordWeight(WordRegistry.PIERCE));
		assertEquals(2, balance.wordWeight(WordRegistry.DETONATE));
		assertEquals(1, balance.effectAreaFactor(WordRegistry.SHOCK));
		assertEquals(1, balance.effectAreaFactor(WordRegistry.REND));
		assertEquals(2, balance.effectAreaFactor(WordRegistry.QUAKE));
		assertEquals(30, balance.formCooldownBaseTicks(WordRegistry.BEAM));
		assertEquals(35, balance.formCooldownBaseTicks(WordRegistry.CONE));
		assertEquals(1, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.SHOCK_CHAIN));
		assertEquals(2, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.OVERLOAD));
		assertEquals(2, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.DEEP_CUT));
		assertEquals(1, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.SUNDER));
		assertEquals(2, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.AFTERSHOCK));
		assertEquals(1, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.CONCUSSION));
	}

	@Test
	void invalidNewValuesAreClampedOrFallBackToDefaults() {
		JsonObject invalid = JsonParser.parseString("""
				{
				  "caps": {
				    "maxBleedStacksPerTarget": 99,
				    "maxActiveStatuses": 9999
				  },
				  "spells": {
				    "emberDamage": -3.0,
				    "emberFireTicks": 100000,
				    "emberMaxFireTicks": 9999,
				    "galeHorizontal": -2.0,
				    "rimeSlowAmplifier": -4,
				    "frostbiteBonusDamage": 500.0,
				    "deepChillBonusFreezeTicks": -10,
				    "shockDamage": 500.0,
				    "overloadDamageMultiplier": 99.0,
				    "shockChainRange": -5.0,
				    "shockChainMaxJumps": 20,
				    "shockChainFalloff": 5.0,
				    "rendDamage": -1.0,
				    "rendBleedDamagePerStack": -0.5,
				    "rendBleedIntervalTicks": 1,
				    "rendBleedDurationTicks": 9999,
				    "rendBleedMaxDurationTicks": 10,
				    "deepCutBleedMultiplier": 0.2,
				    "deepCutBonusDurationTicks": -5,
				    "sunderArmorReduction": 2.0,
				    "sunderDurationTicks": 5
				  },
				  "balance": {
				    "focusDamageBonusPerPoint": -1.0,
				    "focusControlBonusPerPoint": 999.0,
				    "wandPower": {
				      "apprentice": { "damageMultiplier": -2.0, "controlMultiplier": 50.0 },
				      "adept": null
				    }
				  }
				}
				""").getAsJsonObject();

		ServerConfig config = ServerConfig.fromMergedJson(invalid);

		assertEquals(0.0, config.spells.emberDamage, EPSILON);
		assertEquals(600, config.spells.emberFireTicks);
		assertEquals(600, config.spells.emberMaxFireTicks);
		assertEquals(0.0, config.spells.galeHorizontal, EPSILON);
		assertEquals(0, config.spells.rimeSlowAmplifier);
		assertEquals(100.0, config.spells.frostbiteBonusDamage, EPSILON);
		assertEquals(0, config.spells.deepChillBonusFreezeTicks);
		assertEquals(100.0, config.spells.shockDamage, EPSILON);
		assertEquals(10.0, config.spells.overloadDamageMultiplier, EPSILON);
		assertEquals(0.0, config.spells.shockChainRange, EPSILON);
		assertEquals(4, config.spells.shockChainMaxJumps);
		assertEquals(1.0, config.spells.shockChainFalloff, EPSILON);
		assertEquals(0.0, config.spells.rendDamage, EPSILON);
		assertEquals(0.0, config.spells.rendBleedDamagePerStack, EPSILON);
		assertEquals(10, config.spells.rendBleedIntervalTicks);
		assertEquals(600, config.spells.rendBleedDurationTicks);
		assertEquals(600, config.spells.rendBleedMaxDurationTicks,
				"max bleed duration is clamped and raised to at least the base duration");
		assertEquals(1.0, config.spells.deepCutBleedMultiplier, EPSILON);
		assertEquals(0, config.spells.deepCutBonusDurationTicks);
		assertEquals(0.8, config.spells.sunderArmorReduction, EPSILON);
		assertEquals(20, config.spells.sunderDurationTicks);
		assertEquals(8, config.caps.maxBleedStacksPerTarget);
		assertEquals(512, config.caps.maxActiveStatuses);
		assertEquals(0.0, config.balance.focusDamageBonusPerPoint, EPSILON);
		assertEquals(2.0, config.balance.focusControlBonusPerPoint, EPSILON);
		assertEquals(0.1, config.balance.wandPower.get(WandTier.APPRENTICE.id()).damageMultiplier, EPSILON);
		assertEquals(10.0, config.balance.wandPower.get(WandTier.APPRENTICE.id()).controlMultiplier, EPSILON);
		assertEquals(1.0, config.balance.wandPower.get(WandTier.ADEPT.id()).damageMultiplier, EPSILON);
		assertEquals(1.5, config.balance.wandPower.get(WandTier.ADEPT.id()).controlMultiplier, EPSILON);

		BalanceDefaults balance = config.toBalanceDefaults();
		assertEquals(new WandTier.Power(0.1, 10.0), balance.power(WandTier.APPRENTICE));
		assertEquals(new WandTier.Power(1.0, 1.5), balance.power(WandTier.ADEPT));
		assertEquals(0.0, balance.focusDamageBonusPerPoint(), EPSILON);
		assertEquals(2.0, balance.focusControlBonusPerPoint(), EPSILON);
	}

	@Test
	void newDeliveryFieldsClampAndArraysResetWhenMalformed() {
		JsonObject invalid = JsonParser.parseString("""
				{
				  "caps": {
				    "maxModifiersPerBlueprint": 9,
				    "maxConeTargets": 99,
				    "maxPierceTargets": 99,
				    "maxDetonateTargets": 99,
				    "maxPendingAftershocks": 9999
				  },
				  "spells": {
				    "beamRanges": [99, -1],
				    "beamHitRadius": 99.0,
				    "coneRanges": [0, 0, 0],
				    "coneHalfAnglesDegrees": [1.0, 90.0, 999.0],
				    "flareConeHalfAngleBonusDegrees": -5.0,
				    "quakeDamage": 999.0,
				    "quakeBaseRadius": -2.0,
				    "quakeKnockbackHorizontal": 99.0,
				    "quakeKnockbackUpward": -1.0,
				    "quakeStaggerTicks": 500,
				    "quakeStaggerAmplifier": 9,
				    "quakeAftershockDelayTicks": 0,
				    "quakeAftershockPotency": 5.0,
				    "quakeAftershockPullStrength": 99.0,
				    "quakeAftershockPullTicks": 99,
				    "quakeConcussionBonusStaggerTicks": 99,
				    "quakeConcussionWeaknessTicks": 999,
				    "maxAreaRadius": 99.0,
				    "chainRange": 999.0,
				    "chainMaxJumps": 99,
				    "chainFalloff": 0.0,
				    "pierceFalloff": 5.0,
				    "detonateBonusRadius": 99.0
				  }
				}
				""").getAsJsonObject();

		ServerConfig config = ServerConfig.fromMergedJson(invalid);
		assertEquals(2, config.caps.maxModifiersPerBlueprint);
		assertEquals(16, config.caps.maxConeTargets);
		assertEquals(5, config.caps.maxPierceTargets);
		assertEquals(16, config.caps.maxDetonateTargets);
		assertEquals(256, config.caps.maxPendingAftershocks);
		org.junit.jupiter.api.Assertions.assertArrayEquals(new int[] { 12, 16, 20 }, config.spells.beamRanges);
		assertEquals(2.0, config.spells.beamHitRadius, EPSILON);
		org.junit.jupiter.api.Assertions.assertArrayEquals(new int[] { 1, 1, 1 }, config.spells.coneRanges);
		org.junit.jupiter.api.Assertions.assertArrayEquals(new double[] { 5.0, 80.0, 80.0 },
				config.spells.coneHalfAnglesDegrees);
		assertEquals(0.0, config.spells.flareConeHalfAngleBonusDegrees, EPSILON);
		assertEquals(100.0, config.spells.quakeDamage, EPSILON);
		assertEquals(0.0, config.spells.quakeBaseRadius, EPSILON);
		assertEquals(10.0, config.spells.quakeKnockbackHorizontal, EPSILON);
		assertEquals(0.0, config.spells.quakeKnockbackUpward, EPSILON);
		assertEquals(100, config.spells.quakeStaggerTicks);
		assertEquals(4, config.spells.quakeStaggerAmplifier);
		assertEquals(1, config.spells.quakeAftershockDelayTicks);
		assertEquals(2.0, config.spells.quakeAftershockPotency, EPSILON);
		assertEquals(3.0, config.spells.quakeAftershockPullStrength, EPSILON);
		assertEquals(20, config.spells.quakeAftershockPullTicks);
		assertEquals(60, config.spells.quakeConcussionBonusStaggerTicks);
		assertEquals(200, config.spells.quakeConcussionWeaknessTicks);
		assertEquals(16.0, config.spells.maxAreaRadius, EPSILON);
		assertEquals(64.0, config.spells.chainRange, EPSILON);
		assertEquals(4, config.spells.chainMaxJumps);
		assertEquals(0.1, config.spells.chainFalloff, EPSILON);
		assertEquals(1.0, config.spells.pierceFalloff, EPSILON);
		assertEquals(4.0, config.spells.detonateBonusRadius, EPSILON);
	}

	@Test
	void nanAndInfiniteValuesAreClampedToFiniteSafeValues() {
		JsonObject root = new JsonObject();
		JsonObject spells = new JsonObject();
		spells.addProperty("emberDamage", Double.NaN);
		spells.addProperty("galeUpward", Double.POSITIVE_INFINITY);
		spells.addProperty("rimeDamage", Double.NaN);
		spells.addProperty("wardAbsorptionHp", -5);
		root.add("spells", spells);

		JsonObject balance = new JsonObject();
		balance.addProperty("focusDamageBonusPerPoint", Double.NaN);
		balance.addProperty("focusControlBonusPerPoint", Double.NaN);
		JsonObject apprentice = new JsonObject();
		apprentice.addProperty("damageMultiplier", Double.NaN);
		apprentice.addProperty("controlMultiplier", Double.NEGATIVE_INFINITY);
		JsonObject wandPower = new JsonObject();
		wandPower.add("apprentice", apprentice);
		balance.add("wandPower", wandPower);
		root.add("balance", balance);

		ServerConfig config = ServerConfig.fromMergedJson(root);

		assertTrue(Double.isFinite(config.spells.emberDamage));
		assertEquals(0.0, config.spells.emberDamage, EPSILON);
		assertEquals(10.0, config.spells.galeUpward, EPSILON);
		assertEquals(0.0, config.spells.rimeDamage, EPSILON);
		assertEquals(0, config.spells.wardAbsorptionHp);
		assertEquals(0.0, config.balance.focusDamageBonusPerPoint, EPSILON);
		assertEquals(0.0, config.balance.focusControlBonusPerPoint, EPSILON);
		assertEquals(0.1, config.balance.wandPower.get(WandTier.APPRENTICE.id()).damageMultiplier, EPSILON);
		assertEquals(0.1, config.balance.wandPower.get(WandTier.APPRENTICE.id()).controlMultiplier, EPSILON);
		assertEquals(1.0, config.balance.wandPower.get(WandTier.ADEPT.id()).damageMultiplier, EPSILON);
		assertEquals(1.5, config.balance.wandPower.get(WandTier.ADEPT.id()).controlMultiplier, EPSILON);

		BalanceDefaults built = config.toBalanceDefaults();
		assertTrue(Double.isFinite(built.power(WandTier.APPRENTICE).damage()));
		assertTrue(Double.isFinite(built.power(WandTier.APPRENTICE).control()));
		assertEquals(0.1, built.power(WandTier.APPRENTICE).damage(), EPSILON);
		assertEquals(0.1, built.power(WandTier.APPRENTICE).control(), EPSILON);
	}

	@Test
	void nullNestedObjectsFallBackWithoutCrashing() {
		JsonObject root = JsonParser.parseString("""
				{
				  "pvp": null,
				  "caps": null,
				  "spells": null,
				  "voice": null,
				  "balance": null
				}
				""").getAsJsonObject();
		ServerConfig config = ServerConfig.fromMergedJson(root);
		assertEquals(240, config.spells.emberMaxFireTicks);
		assertEquals(5.0, config.spells.emberDamage, EPSILON);
		assertEquals(0.0, config.balance.focusDamageBonusPerPoint, EPSILON);
		assertEquals(1.0, config.balance.wandPower.get(WandTier.APPRENTICE.id()).damageMultiplier, EPSILON);

		JsonObject nullPower = new JsonObject();
		JsonObject balance = new JsonObject();
		balance.add("wandPower", JsonNull.INSTANCE);
		nullPower.add("balance", balance);
		ServerConfig fromNullMap = ServerConfig.fromMergedJson(nullPower);
		assertEquals(1.0, fromNullMap.balance.wandPower.get(WandTier.ADEPT.id()).damageMultiplier, EPSILON);
		assertEquals(new WandTier.Power(1.0, 1.5), fromNullMap.toBalanceDefaults().power(WandTier.ADEPT));
	}

	@Test
	void toBalanceDefaultsFallsBackForInvalidUnvalidatedData() {
		ServerConfig config = new ServerConfig();
		config.balance.wandPower.get(WandTier.APPRENTICE.id()).damageMultiplier = Double.NaN;
		config.balance.wandPower.remove(WandTier.ADEPT.id());
		config.balance.focusDamageBonusPerPoint = -5.0;
		BalanceDefaults balance = config.toBalanceDefaults();
		assertEquals(new WandTier.Power(1.0, 1.0), balance.power(WandTier.APPRENTICE));
		assertEquals(new WandTier.Power(1.0, 1.5), balance.power(WandTier.ADEPT));
		assertEquals(0.0, balance.focusDamageBonusPerPoint(), EPSILON);
		// Existing word weights remain untouched by the new power defaults.
		assertEquals(2, balance.wordWeight(WordRegistry.EMBER));
	}

	@Test
	void oldConfigReceivesProgramCapsAndNewFieldsClampSafely() {
		JsonObject old = new JsonObject();
		old.addProperty("schemaVersion", 1);
		ServerConfig merged = ServerConfig.fromMergedJson(old);
		assertEquals(1, merged.schemaVersion);
		assertEquals(32, merged.caps.maxProgramNodes);
		assertEquals(1024, merged.caps.maxScheduledProgramTasks);
		assertEquals(400, merged.spells.programMaxDurationTicks);
		assertEquals(10.0, merged.spells.programMaxTollHp, 1.0E-9);
		assertEquals(1.0, merged.spells.programMinHealthAfterToll, 1.0E-9);

		JsonObject invalid = JsonParser.parseString("""
				{
				  "caps": {
				    "maxProgramNodes": 999,
				    "maxProgramEdges": -5,
				    "maxCompiledOps": 9999,
				    "maxCastInstancesPerCaster": 999,
				    "maxCastInstancesTotal": 9999,
				    "maxPersistentEmittersPerCaster": 999,
				    "maxPersistentEmittersTotal": 9999,
				    "maxActiveTriggersPerCast": 999,
				    "maxActiveTriggersTotal": 9999,
				    "maxScheduledProgramTasks": 99999,
				    "maxProgramTasksPerTick": 99999,
				    "maxTriggerFiresPerNode": 9999,
				    "maxTriggerDepth": 99
				  },
				  "spells": {
				    "programMaxDurationTicks": 9999,
				    "programMaxDelayTicks": 0,
				    "programMaxChargeTicks": 999,
				    "programMaxIntervalTicks": -1,
				    "programMaxRepeatCount": 999,
				    "programMaxTollHp": 999.0,
				    "programMinHealthAfterToll": 0.0
				  }
				}
				""").getAsJsonObject();
		ServerConfig clamped = ServerConfig.fromMergedJson(invalid);
		assertEquals(ServerConfig.HARD_MAX_PROGRAM_NODES, clamped.caps.maxProgramNodes);
		assertEquals(0, clamped.caps.maxProgramEdges);
		assertEquals(ServerConfig.HARD_MAX_COMPILED_OPS, clamped.caps.maxCompiledOps);
		assertEquals(ServerConfig.HARD_MAX_CAST_INSTANCES_PER_CASTER, clamped.caps.maxCastInstancesPerCaster);
		assertEquals(ServerConfig.HARD_MAX_CAST_INSTANCES_TOTAL, clamped.caps.maxCastInstancesTotal);
		assertEquals(ServerConfig.HARD_MAX_PERSISTENT_EMITTERS_PER_CASTER, clamped.caps.maxPersistentEmittersPerCaster);
		assertEquals(ServerConfig.HARD_MAX_PERSISTENT_EMITTERS_TOTAL, clamped.caps.maxPersistentEmittersTotal);
		assertEquals(ServerConfig.HARD_MAX_ACTIVE_TRIGGERS_PER_CAST, clamped.caps.maxActiveTriggersPerCast);
		assertEquals(ServerConfig.HARD_MAX_ACTIVE_TRIGGERS_TOTAL, clamped.caps.maxActiveTriggersTotal);
		assertEquals(ServerConfig.HARD_MAX_SCHEDULED_PROGRAM_TASKS, clamped.caps.maxScheduledProgramTasks);
		assertEquals(ServerConfig.HARD_MAX_PROGRAM_TASKS_PER_TICK, clamped.caps.maxProgramTasksPerTick);
		assertEquals(ServerConfig.HARD_MAX_TRIGGER_FIRES_PER_NODE, clamped.caps.maxTriggerFiresPerNode);
		assertEquals(ServerConfig.HARD_MAX_TRIGGER_DEPTH, clamped.caps.maxTriggerDepth);
		assertEquals(ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS, clamped.spells.programMaxDurationTicks);
		assertEquals(1, clamped.spells.programMaxDelayTicks);
		assertEquals(ServerConfig.HARD_MAX_PROGRAM_CHARGE_TICKS, clamped.spells.programMaxChargeTicks);
		assertEquals(1, clamped.spells.programMaxIntervalTicks);
		assertEquals(ServerConfig.HARD_MAX_PROGRAM_REPEAT_COUNT, clamped.spells.programMaxRepeatCount);
		assertEquals(ServerConfig.HARD_MAX_PROGRAM_TOLL_HP, clamped.spells.programMaxTollHp, 1.0E-9);
		assertEquals(1.0, clamped.spells.programMinHealthAfterToll, 1.0E-9);
	}
}

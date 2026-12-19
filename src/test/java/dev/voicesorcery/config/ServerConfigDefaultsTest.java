package dev.voicesorcery.config;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;

/** Release-default config checks for v0.1 freeze. */
final class ServerConfigDefaultsTest {
	@Test
	void debugCommandsAreDisabledByDefaultForRelease() {
		ServerConfig config = new ServerConfig();
		assertFalse(config.debugCommandsEnabled, "operator debug subtree must be opt-in on friends' servers");
	}

	@Test
	void pvpDefaultsMatchPlan() {
		ServerConfig config = new ServerConfig();
		assertTrue(config.pvp.enabled);
		assertEquals(0.5, config.pvp.damageScale);
		assertEquals(0.5, config.pvp.controlScale);
		assertFalse(config.pvp.friendlyFire);
	}

	@Test
	void blinkDistancesDefaultToPlaytestRange() {
		ServerConfig config = new ServerConfig();
		assertArrayEquals(new int[] { 15, 19, 23 }, config.spells.blinkDistances);
	}

	@Test
	void capsAndWandDefaultsMatchPlan() {
		ServerConfig config = new ServerConfig();
		assertEquals(8, config.caps.maxProjectilesPerCaster);
		assertEquals(2, config.caps.maxSplitChildrenPerProjectile);
		assertEquals(16, config.caps.maxCandidateEntitiesPerHit);
		assertEquals(5, config.caps.maxBleedStacksPerTarget);
		assertEquals(256, config.caps.maxActiveStatuses);
		assertEquals(2, config.caps.maxModifiersPerBlueprint);
		assertEquals(6, config.caps.maxConeTargets);
		assertEquals(3, config.caps.maxPierceTargets);
		assertEquals(8, config.caps.maxDetonateTargets);
		assertEquals(128, config.caps.maxPendingAftershocks);
		assertEquals(8, ServerConfig.HARD_MAX_BLEED_STACKS_PER_TARGET);
		assertEquals(512, ServerConfig.HARD_MAX_ACTIVE_STATUSES);
		assertEquals(2, ServerConfig.HARD_MAX_MODIFIERS_PER_BLUEPRINT);
		assertEquals(16, ServerConfig.HARD_MAX_CONE_TARGETS);
		assertEquals(5, ServerConfig.HARD_MAX_PIERCE_TARGETS);
		assertEquals(16, ServerConfig.HARD_MAX_DETONATE_TARGETS);
		assertEquals(4, ServerConfig.HARD_MAX_CHAIN_JUMPS);
		assertEquals(256, ServerConfig.HARD_MAX_PENDING_AFTERSHOCKS);
		assertEquals(16.0, ServerConfig.HARD_MAX_AREA_RADIUS_CAP);
		assertEquals(6, config.balance.wandCaps.get(WandTier.APPRENTICE.id()).weightCap);
		assertEquals(100, config.balance.wandCaps.get(WandTier.APPRENTICE.id()).maxAether);
		assertEquals(10, config.balance.wandCaps.get(WandTier.ADEPT.id()).weightCap);
		assertEquals(160, config.balance.wandCaps.get(WandTier.ADEPT.id()).maxAether);
		ServerConfig copy = config.copy();
		copy.pvp.enabled = false;
		assertTrue(config.pvp.enabled, "copy must not mutate the original config");
	}

	@Test
	void voiceCastBonusDefaultsMatchPhase4Plan() {
		ServerConfig config = new ServerConfig();
		assertTrue(config.voice.bonusEnabled);
		assertEquals(0.6, config.voice.channelMultiplier);
		assertEquals(0.75, config.voice.cooldownMultiplier);
	}

	@Test
	void baseSpellAndEconomyDefaultsMatchBalancePass() {
		ServerConfig config = new ServerConfig();
		assertEquals(5.0, config.spells.emberDamage);
		assertEquals(80, config.spells.emberFireTicks);
		assertEquals(240, config.spells.emberMaxFireTicks);
		assertEquals(40, config.spells.cinderBonusFireTicks);
		assertEquals(1, config.spells.flareBonusRadius);
		assertEquals(2.0, config.spells.galeHorizontal);
		assertEquals(0.35, config.spells.galeUpward);
		assertEquals(1.35, config.spells.gustMultiplier);
		assertEquals(0.45, config.spells.updraftBonusLift);
		assertEquals(4.0, config.spells.rimeDamage);
		assertEquals(80, config.spells.rimeSlowTicks);
		assertEquals(60, config.spells.rimeFreezeTicks);
		assertEquals(0, config.spells.rimeSlowAmplifier);
		assertEquals(40, config.spells.deepChillBonusSlowTicks);
		assertEquals(30, config.spells.deepChillBonusFreezeTicks);
		assertEquals(3.0, config.spells.frostbiteBonusDamage);
		assertEquals(10.0, config.spells.shockDamage);
		assertEquals(1.6, config.spells.overloadDamageMultiplier);
		assertEquals(6.0, config.spells.shockChainRange);
		assertEquals(2, config.spells.shockChainMaxJumps);
		assertEquals(0.65, config.spells.shockChainFalloff);
		assertEquals(5.0, config.spells.rendDamage);
		assertEquals(0.75, config.spells.rendBleedDamagePerStack);
		assertEquals(20, config.spells.rendBleedIntervalTicks);
		assertEquals(100, config.spells.rendBleedDurationTicks);
		assertEquals(200, config.spells.rendBleedMaxDurationTicks);
		assertEquals(1.5, config.spells.deepCutBleedMultiplier);
		assertEquals(20, config.spells.deepCutBonusDurationTicks);
		assertEquals(0.25, config.spells.sunderArmorReduction);
		assertEquals(120, config.spells.sunderDurationTicks);
		assertEquals(4, ServerConfig.HARD_MAX_SHOCK_CHAIN_JUMPS);
		assertEquals(4.0, config.spells.aetherRegenPerSecond);
		assertEquals(40, config.spells.aetherRegenDelayTicks);
		assertEquals(5, config.balance.aetherPerWeight);
		assertEquals(10, config.balance.channelBaseTicks);
		assertEquals(3, config.balance.channelTicksPerWeight);
		assertEquals(5, config.balance.cooldownTicksPerWeight);
		assertEquals(0.0, config.balance.focusDamageBonusPerPoint, 1.0E-9);
		assertEquals(0.10, config.balance.focusControlBonusPerPoint, 1.0E-9);
		assertEquals(1.00, config.balance.wandPower.get(WandTier.APPRENTICE.id()).damageMultiplier, 1.0E-9);
		assertEquals(1.00, config.balance.wandPower.get(WandTier.APPRENTICE.id()).controlMultiplier, 1.0E-9);
		assertEquals(1.00, config.balance.wandPower.get(WandTier.ADEPT.id()).damageMultiplier, 1.0E-9);
		assertEquals(1.50, config.balance.wandPower.get(WandTier.ADEPT.id()).controlMultiplier, 1.0E-9);
	}

	@Test
	void deliveryGeometryModifierAndQuakeDefaultsMatchPlan() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		assertArrayEquals(new int[] { 12, 16, 20 }, spells.beamRanges);
		assertEquals(0.35, spells.beamHitRadius);
		assertArrayEquals(new int[] { 4, 6, 8 }, spells.coneRanges);
		assertArrayEquals(new double[] { 30.0, 40.0, 50.0 }, spells.coneHalfAnglesDegrees);
		assertEquals(10.0, spells.flareConeHalfAngleBonusDegrees);
		assertEquals(6.0, spells.quakeDamage);
		assertEquals(2.0, spells.quakeBaseRadius);
		assertEquals(1.25, spells.quakeKnockbackHorizontal);
		assertEquals(0.15, spells.quakeKnockbackUpward);
		assertEquals(30, spells.quakeStaggerTicks);
		assertEquals(0, spells.quakeStaggerAmplifier);
		assertEquals(20, spells.quakeAftershockDelayTicks);
		assertEquals(0.6, spells.quakeAftershockPotency);
		assertEquals(1.0, spells.quakeAftershockPullStrength);
		assertEquals(4, spells.quakeAftershockPullTicks);
		assertEquals(20, spells.quakeConcussionBonusStaggerTicks);
		assertEquals(60, spells.quakeConcussionWeaknessTicks);
		assertEquals(8.0, spells.maxAreaRadius);
		assertEquals(6.0, spells.chainRange);
		assertEquals(2, spells.chainMaxJumps);
		assertEquals(0.65, spells.chainFalloff);
		assertEquals(0.7, spells.pierceFalloff);
		assertEquals(1.0, spells.detonateBonusRadius);
	}

	@Test
	void programCapsAndSpellDefaultsMatchPlan() {
		ServerConfig config = new ServerConfig();
		assertEquals(32, config.caps.maxProgramNodes);
		assertEquals(64, config.caps.maxProgramEdges);
		assertEquals(128, config.caps.maxCompiledOps);
		assertEquals(8, config.caps.maxCastInstancesPerCaster);
		assertEquals(128, config.caps.maxCastInstancesTotal);
		assertEquals(8, config.caps.maxPersistentEmittersPerCaster);
		assertEquals(64, config.caps.maxPersistentEmittersTotal);
		assertEquals(16, config.caps.maxActiveTriggersPerCast);
		assertEquals(128, config.caps.maxActiveTriggersTotal);
		assertEquals(1024, config.caps.maxScheduledProgramTasks);
		assertEquals(256, config.caps.maxProgramTasksPerTick);
		assertEquals(64, config.caps.maxTriggerFiresPerNode);
		assertEquals(4, config.caps.maxTriggerDepth);
		assertEquals(64, ServerConfig.HARD_MAX_PROGRAM_NODES);
		assertEquals(128, ServerConfig.HARD_MAX_PROGRAM_EDGES);
		assertEquals(256, ServerConfig.HARD_MAX_COMPILED_OPS);
		assertEquals(16, ServerConfig.HARD_MAX_CAST_INSTANCES_PER_CASTER);
		assertEquals(256, ServerConfig.HARD_MAX_CAST_INSTANCES_TOTAL);
		assertEquals(16, ServerConfig.HARD_MAX_PERSISTENT_EMITTERS_PER_CASTER);
		assertEquals(128, ServerConfig.HARD_MAX_PERSISTENT_EMITTERS_TOTAL);
		assertEquals(32, ServerConfig.HARD_MAX_ACTIVE_TRIGGERS_PER_CAST);
		assertEquals(256, ServerConfig.HARD_MAX_ACTIVE_TRIGGERS_TOTAL);
		assertEquals(4096, ServerConfig.HARD_MAX_SCHEDULED_PROGRAM_TASKS);
		assertEquals(1024, ServerConfig.HARD_MAX_PROGRAM_TASKS_PER_TICK);
		assertEquals(256, ServerConfig.HARD_MAX_TRIGGER_FIRES_PER_NODE);
		assertEquals(8, ServerConfig.HARD_MAX_TRIGGER_DEPTH);
		assertEquals(400, config.spells.programMaxDurationTicks);
		assertEquals(100, config.spells.programMaxDelayTicks);
		assertEquals(100, config.spells.programMaxChargeTicks);
		assertEquals(100, config.spells.programMaxIntervalTicks);
		assertEquals(16, config.spells.programMaxRepeatCount);
		assertEquals(10.0, config.spells.programMaxTollHp);
		assertEquals(1.0, config.spells.programMinHealthAfterToll);
	}
}

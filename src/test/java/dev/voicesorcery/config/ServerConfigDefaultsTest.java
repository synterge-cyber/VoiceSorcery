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
		assertEquals(8, ServerConfig.HARD_MAX_BLEED_STACKS_PER_TARGET);
		assertEquals(512, ServerConfig.HARD_MAX_ACTIVE_STATUSES);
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
		assertEquals(8.0, config.spells.emberDamage);
		assertEquals(80, config.spells.emberFireTicks);
		assertEquals(240, config.spells.emberMaxFireTicks);
		assertEquals(40, config.spells.cinderBonusFireTicks);
		assertEquals(1, config.spells.flareBonusRadius);
		assertEquals(2.0, config.spells.galeHorizontal);
		assertEquals(0.35, config.spells.galeUpward);
		assertEquals(1.35, config.spells.gustMultiplier);
		assertEquals(0.45, config.spells.updraftBonusLift);
		assertEquals(2.0, config.spells.rimeDamage);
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
		assertEquals(6.0, config.spells.aetherRegenPerSecond);
		assertEquals(20, config.spells.aetherRegenDelayTicks);
		assertEquals(2, config.balance.aetherPerWeight);
		assertEquals(10, config.balance.channelBaseTicks);
		assertEquals(2, config.balance.channelTicksPerWeight);
		assertEquals(4, config.balance.cooldownTicksPerWeight);
		assertEquals(0.35, config.balance.focusDamageBonusPerPoint, 1.0E-9);
		assertEquals(0.10, config.balance.focusControlBonusPerPoint, 1.0E-9);
		assertEquals(0.875, config.balance.wandPower.get(WandTier.APPRENTICE.id()).damageMultiplier, 1.0E-9);
		assertEquals(1.00, config.balance.wandPower.get(WandTier.APPRENTICE.id()).controlMultiplier, 1.0E-9);
		assertEquals(2.00, config.balance.wandPower.get(WandTier.ADEPT.id()).damageMultiplier, 1.0E-9);
		assertEquals(1.50, config.balance.wandPower.get(WandTier.ADEPT.id()).controlMultiplier, 1.0E-9);
	}
}

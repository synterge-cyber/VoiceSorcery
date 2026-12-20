package dev.voicesorcery.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class Phase1ConfigTest {
	private static final double EPS = 1.0E-9;

	@Test
	void oldConfigGainsNewFormVortexSeekAndShoutDefaults() {
		JsonObject old = JsonParser.parseString("""
				{ "schemaVersion": 1, "spells": { "emberDamage": 4.5 } }
				""").getAsJsonObject();
		ServerConfig config = ServerConfig.fromMergedJson(old);
		assertEquals(4.5, config.spells.emberDamage, EPS);
		assertEquals(100, config.spells.auraDefaultDurationTicks);
		assertEquals(20, config.spells.auraDefaultIntervalTicks);
		assertEquals(3.0, config.spells.auraBaseRadius, EPS);
		assertEquals(100, config.spells.zoneDefaultDurationTicks);
		assertEquals(20, config.spells.zoneDefaultIntervalTicks);
		assertEquals(16.0, config.spells.zonePlacementRange, EPS);
		assertEquals(3.0, config.spells.zoneBaseRadius, EPS);
		assertEquals(200, config.spells.sigilDefaultDurationTicks);
		assertEquals(20, config.spells.sigilArmDelayTicks);
		assertEquals(16.0, config.spells.sigilPlacementRange, EPS);
		assertEquals(2.5, config.spells.sigilBaseRadius, EPS);
		assertEquals(3, config.spells.skyfallBaseCount);
		assertEquals(1, config.spells.skyfallSizeCountBonus);
		assertEquals(2.0, config.spells.skyfallSpacing, EPS);
		assertEquals(10.0, config.spells.skyfallHeight, EPS);
		assertEquals(2.0, config.spells.skyfallBaseRadius, EPS);
		assertEquals(3.5, config.spells.vortexDefaultRadius, EPS);
		assertEquals(1.0, config.spells.vortexPullStrength, EPS);
		assertEquals(1.0, config.spells.vortexCollapseRadiusBonus, EPS);
		assertEquals(0.5, config.spells.vortexCollapseStrengthBonus, EPS);
		assertEquals(1.0, config.spells.vortexCrushMinDistance, EPS);
		assertEquals(4.0, config.spells.vortexCrushDamage, EPS);
		assertEquals(20, config.spells.vortexCrushStaggerTicks);
		assertEquals(8, config.caps.maxVortexTargets);
		assertEquals(24.0, config.caps.maxSeekRange, EPS);
		assertEquals(32768, config.caps.maxGraphDocumentChars);
		assertEquals(1.25, config.spells.shoutRadiusMultiplier, EPS);
		assertEquals(1.25, config.spells.shoutRangeMultiplier, EPS);
		assertEquals(1.20, config.spells.shoutConeAngleMultiplier, EPS);
		assertEquals(1.20, config.spells.shoutKnockbackMultiplier, EPS);
		assertEquals(1.5, config.spells.shoutAetherMultiplier, EPS);
		assertEquals(1.25, config.spells.shoutCooldownMultiplier, EPS);
		assertEquals(1.0, config.spells.shoutChannelMultiplier, EPS);
		BalanceDefaultsView.checkDefaults(config);
	}

	@Test
	void newFieldsClampToHardBounds() {
		JsonObject invalid = JsonParser.parseString("""
				{
				  "caps": { "maxVortexTargets": 99, "maxSeekRange": 999.0, "maxGraphDocumentChars": 999999 },
				  "spells": {
				    "auraDefaultDurationTicks": 99999,
				    "sigilArmDelayTicks": -5,
				    "skyfallBaseCount": 0,
				    "vortexDefaultRadius": -2.0,
				    "vortexCrushStaggerTicks": 999,
				    "shoutAetherMultiplier": 99.0,
				    "shoutCooldownMultiplier": 0.1,
				    "shoutChannelMultiplier": 99.0
				  }
				}
				""").getAsJsonObject();
		ServerConfig config = ServerConfig.fromMergedJson(invalid);
		assertEquals(ServerConfig.HARD_MAX_VORTEX_TARGETS, config.caps.maxVortexTargets);
		assertEquals(ServerConfig.HARD_MAX_SEEK_RANGE, config.caps.maxSeekRange, EPS);
		assertEquals(ServerConfig.HARD_MAX_GRAPH_DOCUMENT_CHARS, config.caps.maxGraphDocumentChars);
		assertEquals(ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS, config.spells.auraDefaultDurationTicks);
		assertEquals(0, config.spells.sigilArmDelayTicks);
		assertEquals(1, config.spells.skyfallBaseCount);
		assertEquals(0.5, config.spells.vortexDefaultRadius, EPS);
		assertEquals(100, config.spells.vortexCrushStaggerTicks);
		assertEquals(3.0, config.spells.shoutAetherMultiplier, EPS);
		assertEquals(1.0, config.spells.shoutCooldownMultiplier, EPS);
		assertEquals(2.0, config.spells.shoutChannelMultiplier, EPS);
		assertTrue(config.balance.apprenticeBaseComplexity == 10);
	}

	private static final class BalanceDefaultsView {
		static void checkDefaults(ServerConfig config) {
			var balance = config.toBalanceDefaults();
			assertEquals(3, balance.wordWeight(dev.voicesorcery.word.WordRegistry.VORTEX));
			assertEquals(1, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.COLLAPSE));
			assertEquals(2, balance.mutationWeight(dev.voicesorcery.progression.MutationRegistry.CRUSH));
			assertEquals(40, balance.formCooldownBaseTicks(dev.voicesorcery.word.WordRegistry.AURA));
		}
	}
}

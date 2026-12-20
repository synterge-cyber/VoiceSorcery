package dev.voicesorcery.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class LimitsMigrationTest {
	@Test
	void oldBalanceCeilingsAreIgnoredAndNewLimitsDefaultHigh() {
		ServerConfig config = ServerConfig.fromMergedJson(JsonParser.parseString("""
				{
				  "schemaVersion": 1,
				  "spells": { "maxAreaRadius": 3.0 },
				  "caps": { "maxDetonateTargets": 2 }
				}
				""").getAsJsonObject());
		assertEquals(64.0, config.limits.maxEffectRadius, 1.0E-9);
		assertEquals(1024, config.limits.maxCandidateEntitiesPerScan);
		assertEquals(4096, config.limits.maxScheduledTasks);
		assertEquals(256, config.limits.maxActivePlans);
		assertEquals(8, config.limits.maxTriggerDepth);
		assertTrue(config.limits.maxEffectRadius > 20.0);
		assertFalse(config.limits.maxEffectRadius <= config.spells.maxAreaRadius,
				"old balance key must not seed the technical ceiling");
	}
}

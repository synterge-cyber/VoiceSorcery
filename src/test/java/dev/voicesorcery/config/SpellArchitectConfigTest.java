package dev.voicesorcery.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Phase 6 additive spellcraftLlm defaults, merge, clamps and persistence. */
final class SpellArchitectConfigTest {
	@Test
	void defaultsMatchPlan() {
		ServerConfig.SpellcraftLlm llm = new ServerConfig().spellcraftLlm;
		assertNotNull(llm);
		assertTrue(llm.enabled);
		assertEquals("http://127.0.0.1:9935/v1", llm.endpoint);
		assertEquals("", llm.model);
		assertEquals(30000, llm.requestTimeoutMs);
		assertEquals(1, llm.maxConcurrentRequests);
		assertEquals(2, llm.maxQueuedRequests);
		assertEquals(800, llm.maxPromptChars);
		assertEquals(2, llm.maxCandidates);
		assertEquals(2, llm.maxRevisionPasses);
		assertEquals(1200, llm.maxOutputTokens);
		assertEquals(5000, llm.healthIntervalMs);
		assertEquals(ServerConfig.CURRENT_SCHEMA_VERSION, new ServerConfig().schemaVersion);
	}

	@Test
	void oldConfigsGainDefaultsPreserveUnrelatedValuesAndMergePartialBlock() {
		JsonObject old = JsonParser.parseString("""
				{
				  "schemaVersion": 1,
				  "pvp": { "damageScale": 0.25 },
				  "spells": { "emberDamage": 7.5 },
				  "spellcraftLlm": {
				    "endpoint": " http://127.0.0.1:9999/v1 ",
				    "model": "  local-model  ",
				    "maxCandidates": 1
				  }
				}
				""").getAsJsonObject();
		ServerConfig config = ServerConfig.fromMergedJson(old);
		assertEquals(0.25, config.pvp.damageScale, 1.0E-9);
		assertEquals(7.5, config.spells.emberDamage, 1.0E-9);
		assertEquals("http://127.0.0.1:9999/v1", config.spellcraftLlm.endpoint);
		assertEquals("local-model", config.spellcraftLlm.model);
		assertEquals(1, config.spellcraftLlm.maxCandidates);
		assertTrue(config.spellcraftLlm.enabled);
		assertEquals(800, config.spellcraftLlm.maxPromptChars);
		assertEquals(30000, config.spellcraftLlm.requestTimeoutMs);

		JsonObject nullBlock = JsonParser.parseString("{\"spellcraftLlm\": null, \"caps\": null}")
				.getAsJsonObject();
		ServerConfig fallback = ServerConfig.fromMergedJson(nullBlock);
		assertNotNull(fallback.spellcraftLlm);
		assertTrue(fallback.spellcraftLlm.enabled);
		assertEquals("http://127.0.0.1:9935/v1", fallback.spellcraftLlm.endpoint);
		assertEquals(2, fallback.spellcraftLlm.maxCandidates);
	}

	@Test
	void invalidEndpointFallsBackAndNumericFieldsClampDefensively() {
		JsonObject raw = JsonParser.parseString("""
				{
				  "spellcraftLlm": {
				    "endpoint": "ftp://example.invalid/v1",
				    "model": "  ",
				    "requestTimeoutMs": 1,
				    "maxConcurrentRequests": 99,
				    "maxQueuedRequests": -5,
				    "maxPromptChars": 99999,
				    "maxCandidates": 9,
				    "maxRevisionPasses": 9,
				    "maxOutputTokens": 99,
				    "healthIntervalMs": 1
				  }
				}
				""").getAsJsonObject();
		ServerConfig config = ServerConfig.fromMergedJson(raw);
		ServerConfig.SpellcraftLlm llm = config.spellcraftLlm;
		assertEquals("http://127.0.0.1:9935/v1", llm.endpoint);
		assertEquals("", llm.model);
		assertEquals(2000, llm.requestTimeoutMs);
		assertEquals(8, llm.maxConcurrentRequests);
		assertEquals(0, llm.maxQueuedRequests);
		assertEquals(2000, llm.maxPromptChars);
		assertEquals(3, llm.maxCandidates);
		assertEquals(2, llm.maxRevisionPasses);
		assertEquals(128, llm.maxOutputTokens);
		assertEquals(1000, llm.healthIntervalMs);

		JsonObject low = JsonParser.parseString("""
				{
				  "spellcraftLlm": {
				    "requestTimeoutMs": 999999,
				    "maxConcurrentRequests": 0,
				    "maxQueuedRequests": 999,
				    "maxPromptChars": 1,
				    "maxCandidates": 0,
				    "maxRevisionPasses": -3,
				    "maxOutputTokens": 99999,
				    "healthIntervalMs": 999999
				  }
				}
				""").getAsJsonObject();
		ServerConfig clamped = ServerConfig.fromMergedJson(low);
		assertEquals(120000, clamped.spellcraftLlm.requestTimeoutMs);
		assertEquals(1, clamped.spellcraftLlm.maxConcurrentRequests);
		assertEquals(16, clamped.spellcraftLlm.maxQueuedRequests);
		assertEquals(100, clamped.spellcraftLlm.maxPromptChars);
		assertEquals(1, clamped.spellcraftLlm.maxCandidates);
		assertEquals(0, clamped.spellcraftLlm.maxRevisionPasses);
		assertEquals(4096, clamped.spellcraftLlm.maxOutputTokens);
		assertEquals(60000, clamped.spellcraftLlm.healthIntervalMs);
		assertFalse(!clamped.spellcraftLlm.enabled);
	}

	@Test
	void savingWritesAdditiveBlockAndReloadPreservesValues(@TempDir Path tempDir) throws Exception {
		ServerConfig config = new ServerConfig();
		config.spellcraftLlm.enabled = false;
		config.spellcraftLlm.model = "tiny-model";
		config.spells.emberDamage = 3.25;
		Path path = tempDir.resolve("server.json");
		config.save(path);
		JsonObject saved = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
		assertTrue(saved.has("spellcraftLlm"));
		JsonObject block = saved.getAsJsonObject("spellcraftLlm");
		assertFalse(block.get("enabled").getAsBoolean());
		assertEquals("tiny-model", block.get("model").getAsString());
		assertEquals("http://127.0.0.1:9935/v1", block.get("endpoint").getAsString());
		assertEquals(3.25, saved.getAsJsonObject("spells").get("emberDamage").getAsDouble(), 1.0E-9);
		ServerConfig reloaded = ServerConfig.fromMergedJson(saved);
		assertFalse(reloaded.spellcraftLlm.enabled);
		assertEquals("tiny-model", reloaded.spellcraftLlm.model);
		assertEquals(3.25, reloaded.spells.emberDamage, 1.0E-9);
	}
}

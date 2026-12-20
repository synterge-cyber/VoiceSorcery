package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.resources.Identifier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EffectVfxRegistryTest {
	private static final List<String> EXPECTED_IDS = List.of(
			"ember", "gale", "rime", "shock", "rend", "quake", "vortex");
	private static final Map<String, Integer> EXPECTED_WEIGHTS = Map.of(
			"ember", 2, "gale", 2, "rime", 2, "shock", 3, "rend", 2, "quake", 3, "vortex", 3);
	private static final Map<String, String> EXPECTED_IMPACT_SOUNDS = Map.of(
			"ember", "ember_impact",
			"gale", "gale_burst",
			"rime", "rime_frost",
			"shock", "shock_impact",
			"rend", "rend_impact",
			"quake", "gale_burst",
			"vortex", "flick_impact");
	private static final Map<String, Map<String, Integer>> EXPECTED_ACCENTS = Map.of(
			"ember", Map.of("cinder", 0xFFB347, "flare", 0xFFE066),
			"gale", Map.of("gust", 0xC8FFF0, "updraft", 0xE0FFF8),
			"rime", Map.of("deep_chill", 0xB8E8FF, "frostbite", 0xDFF6FF),
			"shock", Map.of("shock_chain", 0xFFF07A, "overload", 0xFFF7B0),
			"rend", Map.of("deep_cut", 0xFF8A9A, "sunder", 0xFFC0C8),
			"quake", Map.of("aftershock", 0xD9B878, "concussion", 0xF0CC90),
			"vortex", Map.of("collapse", 0xC79AFF, "crush", 0xDBB8FF));

	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	@AfterEach
	void restoreBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	@Test
	void loadsAllSevenRealJsonResourcesFromClasspath() {
		assertEquals(7, EffectVfxRegistry.reloadFromClasspath());
		assertEquals(7, EffectVfxRegistry.loadedCount());
		assertEquals(Set.copyOf(EXPECTED_IDS), EffectVfxRegistry.all().keySet());

		for (String id : EXPECTED_IDS) {
			EffectVfxProfile profile = EffectVfxRegistry.resolvePath(id);
			assertFalse(EffectVfxRegistry.isFallback(profile), "unexpected fallback for " + id);
			assertEquals(id, profile.id());
			assertEquals(EXPECTED_WEIGHTS.get(id), profile.weight());
			assertEquals(id + "_mask.png", profile.textures().primary().getPath().replace("textures/spells/masks/", ""));
			assertEquals(id + "_secondary.png",
					profile.textures().secondary().getPath().replace("textures/spells/masks/", ""));
			assertEquals("voicesorcery", profile.primaryMask().getNamespace());
			assertEquals("voicesorcery", profile.secondaryMask().getNamespace());
			assertTrue(profile.primaryMaskPath().startsWith("textures/spells/masks/"));
			assertTrue(profile.secondaryMaskPath().startsWith("textures/spells/masks/"));
			assertNotNull(profile.colors());
			assertTrue(profile.colors().core() != profile.colors().mid());
			assertTrue(profile.colors().mid() != profile.colors().edge());
			assertTrue(profile.colors().core() != profile.colors().edge());

			EffectVfxProfile.Shader shader = profile.shader();
			assertTrue(shader.scrollU() >= EffectVfxRegistry.MIN_SCROLL
					&& shader.scrollU() <= EffectVfxRegistry.MAX_SCROLL);
			assertTrue(shader.scrollV() >= EffectVfxRegistry.MIN_SCROLL
					&& shader.scrollV() <= EffectVfxRegistry.MAX_SCROLL);
			assertTrue(shader.secondaryScrollU() >= EffectVfxRegistry.MIN_SCROLL
					&& shader.secondaryScrollU() <= EffectVfxRegistry.MAX_SCROLL);
			assertTrue(shader.secondaryScrollV() >= EffectVfxRegistry.MIN_SCROLL
					&& shader.secondaryScrollV() <= EffectVfxRegistry.MAX_SCROLL);
			assertTrue(shader.fresnelPower() >= EffectVfxRegistry.MIN_FRESNEL
					&& shader.fresnelPower() <= EffectVfxRegistry.MAX_FRESNEL);
			assertTrue(shader.dissolveSharpness() >= EffectVfxRegistry.MIN_DISSOLVE
					&& shader.dissolveSharpness() <= EffectVfxRegistry.MAX_DISSOLVE);
			assertTrue(shader.vertexJitter() >= EffectVfxRegistry.MIN_JITTER
					&& shader.vertexJitter() <= EffectVfxRegistry.MAX_JITTER);
			assertEquals("rend".equals(id) || "vortex".equals(id) ? false : true, shader.additive());
			assertTrue(profile.dynamicLightLevel() >= 0 && profile.dynamicLightLevel() <= 15);
			assertEquals(profile.dynamicLightLevel(), profile.dynamic_light_level());
			assertNotNull(profile.ambientParticle());
			assertNotNull(profile.impactParticle());
			assertTrue(profile.particleDensityMultiplier() >= EffectVfxRegistry.MIN_DENSITY
					&& profile.particleDensityMultiplier() <= EffectVfxRegistry.MAX_DENSITY);
			Identifier sound = profile.impactSound();
			assertNotNull(sound, "missing impact sound for " + id);
			assertEquals("voicesorcery", sound.getNamespace());
			assertEquals(EXPECTED_IMPACT_SOUNDS.get(id), sound.getPath());
			assertEquals(EXPECTED_ACCENTS.get(id), profile.mutationAccents());
			for (Map.Entry<String, Integer> accent : EXPECTED_ACCENTS.get(id).entrySet()) {
				assertEquals(accent.getValue(), profile.mutationAccent(accent.getKey()));
				assertTrue(profile.hasMutationAccent(accent.getKey()));
			}
			assertNull(profile.mutationAccent("not_a_mutation"));
		}

		EffectVfxProfile ember = EffectVfxRegistry.resolve(Identifier.fromNamespaceAndPath("voicesorcery", "ember"));
		assertEquals(0xFFF0B8, ember.coreColor());
		assertEquals(0xFF6B2C, ember.midColor());
		assertEquals(0x7A1A12, ember.edgeColor());
		assertEquals(10, ember.dynamicLightLevel());
		assertEquals(Identifier.parse("minecraft:flame"), ember.ambientParticle());
		assertEquals(Identifier.parse("minecraft:lava"), ember.impactParticle());
		assertEquals(0.12, ember.scrollV());
		assertEquals(-0.18, ember.secondaryScrollV());
		assertEquals(2.0, ember.fresnelPower());
		assertEquals(4.0, ember.dissolveSharpness());
		assertEquals(0.02, ember.vertexJitter());
		assertTrue(ember.additive());

		EffectVfxProfile rend = EffectVfxRegistry.resolvePath("voicesorcery:REND");
		assertEquals("rend", rend.id());
		assertFalse(rend.additive());
		assertEquals(0xE23A55, rend.midColor());
		assertEquals(9.0, rend.dissolveSharpness());
	}

	@Test
	void unknownMissingAndCorruptIdsFallBackToArcane() {
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolve((Identifier) null));
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolve((String) null));
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolvePath(null));
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolvePath(""));
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolvePath("   "));
		assertSame(EffectVfxRegistry.FALLBACK,
				EffectVfxRegistry.resolve(Identifier.fromNamespaceAndPath("voicesorcery", "future_effect")));
		assertEquals("arcane", EffectVfxRegistry.resolvePath("future_effect").id());
		assertTrue(EffectVfxRegistry.isFallback(EffectVfxRegistry.resolvePath("future_effect")));
		assertTrue(EffectVfxRegistry.isFallback(null));
		assertFalse(EffectVfxRegistry.isFallback(EffectVfxRegistry.resolvePath("ember")));
		assertEquals("arcane", EffectVfxRegistry.FALLBACK.id());
		assertEquals(0xFAF8FF, EffectVfxRegistry.FALLBACK.colors().core());
		assertEquals(0x8FA8FF, EffectVfxRegistry.FALLBACK.colors().mid());
		assertEquals(0x2B2F6B, EffectVfxRegistry.FALLBACK.colors().edge());
		assertNull(EffectVfxRegistry.FALLBACK.mutationAccent("cinder"));

		// A malformed resource is skipped and resolves to the built-in fallback.
		EffectVfxRegistry.reload(Map.of("broken", "{not valid json"));
		assertEquals(0, EffectVfxRegistry.loadedCount());
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolvePath("broken"));

		// Non-object JSON and missing ids are likewise rejected safely.
		EffectVfxRegistry.reload(Map.of("list_root", "[]", "empty_root", "{}"));
		assertEquals(0, EffectVfxRegistry.loadedCount());
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolvePath("list_root"));

		// Mixing one corrupt file with valid profiles keeps the valid profile.
		EffectVfxRegistry.reload(Map.of("corrupt", "<<<", "ember", validProfileJson("ember")));
		assertEquals(1, EffectVfxRegistry.loadedCount());
		assertEquals("ember", EffectVfxRegistry.resolvePath("ember").id());
		assertSame(EffectVfxRegistry.FALLBACK, EffectVfxRegistry.resolvePath("corrupt"));
	}

	@Test
	void clampsAllNumericBoundsDefensivelyToSpecRanges() {
		String high = """
				{
				  "schema": 1,
				  "id": "extreme_high",
				  "weight": 999,
				  "colors": { "core": "#FFFFFF", "mid": "#808080", "edge": "#000000" },
				  "textures": {
				    "primary_mask": "textures/spells/masks/ring_mask.png",
				    "secondary_mask": "textures/spells/masks/slash_mask.png"
				  },
				  "shader": {
				    "scroll_u": 99.0,
				    "scroll_v": -99.0,
				    "secondary_scroll_u": 99.0,
				    "secondary_scroll_v": -99.0,
				    "fresnel_power": 99.0,
				    "dissolve_sharpness": 99.0,
				    "vertex_jitter": 99.0,
				    "additive": false
				  },
				  "lighting": { "dynamic_light_level": 99 },
				  "particles": {
				    "ambient": "minecraft:flame",
				    "impact": "minecraft:lava",
				    "density_multiplier": 99.0
				  },
				  "impact_sound": "voicesorcery:ember_impact",
				  "mutation_accents": { "bad": "#XYZ", "ok": "#ABCDEF" }
				}
				""";
		EffectVfxRegistry.reload(Map.of("extreme_high.json", high));
		EffectVfxProfile clampedHigh = EffectVfxRegistry.resolvePath("extreme_high");
		assertFalse(EffectVfxRegistry.isFallback(clampedHigh));
		assertEquals(64, clampedHigh.weight());
		assertEquals(EffectVfxRegistry.MAX_SCROLL, clampedHigh.scrollU());
		assertEquals(EffectVfxRegistry.MIN_SCROLL, clampedHigh.scrollV());
		assertEquals(EffectVfxRegistry.MAX_SCROLL, clampedHigh.secondaryScrollU());
		assertEquals(EffectVfxRegistry.MIN_SCROLL, clampedHigh.secondaryScrollV());
		assertEquals(EffectVfxRegistry.MAX_FRESNEL, clampedHigh.fresnelPower());
		assertEquals(EffectVfxRegistry.MAX_DISSOLVE, clampedHigh.dissolveSharpness());
		assertEquals(EffectVfxRegistry.MAX_JITTER, clampedHigh.vertexJitter());
		assertFalse(clampedHigh.additive());
		assertEquals(15, clampedHigh.dynamicLightLevel());
		assertEquals(EffectVfxRegistry.MAX_DENSITY, clampedHigh.particleDensityMultiplier());
		assertEquals(Map.of("ok", 0xABCDEF), clampedHigh.mutationAccents());

		String low = """
				{
				  "schema": 1,
				  "id": "extreme_low",
				  "weight": -10,
				  "shader": {
				    "scroll_u": -99.0,
				    "scroll_v": 99.0,
				    "secondary_scroll_u": -99.0,
				    "secondary_scroll_v": 99.0,
				    "fresnel_power": -5.0,
				    "dissolve_sharpness": -5.0,
				    "vertex_jitter": -1.0,
				    "additive": true
				  },
				  "lighting": { "dynamic_light_level": -4 },
				  "particles": { "density_multiplier": -5.0 }
				}
				""";
		EffectVfxRegistry.reload(Map.of("extreme_low", low));
		EffectVfxProfile clampedLow = EffectVfxRegistry.resolvePath("extreme_low");
		assertFalse(EffectVfxRegistry.isFallback(clampedLow));
		assertEquals(0, clampedLow.weight());
		assertEquals(EffectVfxRegistry.MIN_SCROLL, clampedLow.scrollU());
		assertEquals(EffectVfxRegistry.MAX_SCROLL, clampedLow.scrollV());
		assertEquals(EffectVfxRegistry.MIN_SCROLL, clampedLow.secondaryScrollU());
		assertEquals(EffectVfxRegistry.MAX_SCROLL, clampedLow.secondaryScrollV());
		assertEquals(EffectVfxRegistry.MIN_FRESNEL, clampedLow.fresnelPower());
		assertEquals(EffectVfxRegistry.MIN_DISSOLVE, clampedLow.dissolveSharpness());
		assertEquals(EffectVfxRegistry.MIN_JITTER, clampedLow.vertexJitter());
		assertTrue(clampedLow.additive());
		assertEquals(0, clampedLow.dynamicLightLevel());
		assertEquals(EffectVfxRegistry.MIN_DENSITY, clampedLow.particleDensityMultiplier());
		// Missing fields fall back to the built-in arcane defaults rather than failing.
		assertEquals(EffectVfxRegistry.FALLBACK.ambientParticle(), clampedLow.ambientParticle());
		assertEquals(0.0, clampedLow.mutationAccents().size());
	}

	@Test
	void resolveAcceptsNamespacedAndCaseVariants() {
		EffectVfxProfile direct = EffectVfxRegistry.resolvePath("ember");
		assertEquals(direct, EffectVfxRegistry.resolvePath("voicesorcery:ember"));
		assertEquals(direct, EffectVfxRegistry.resolvePath("  EMBER  "));
		assertEquals(direct, EffectVfxRegistry.resolvePath("voicesorcery:EMBER.json"));
		assertEquals(direct, EffectVfxRegistry.resolve(Identifier.fromNamespaceAndPath("voicesorcery", "ember")));
		assertEquals(direct, EffectVfxRegistry.profile("ember"));
		assertEquals(direct, EffectVfxRegistry.get("ember"));
		EffectVfxProfile parsed = EffectVfxRegistry.parseProfile("ignored.json", validProfileJson("ember"));
		assertNotNull(parsed);
		assertEquals("ember", parsed.id());
		assertEquals(direct.coreColor(), parsed.coreColor());
		assertEquals(direct.midColor(), parsed.midColor());
		assertEquals(direct.edgeColor(), parsed.edgeColor());
	}

	private static String validProfileJson(String id) {
		return """
				{
				  "schema": 1,
				  "id": "%s",
				  "weight": 2,
				  "colors": { "core": "#FFF0B8", "mid": "#FF6B2C", "edge": "#7A1A12" },
				  "textures": {
				    "primary_mask": "textures/spells/masks/%s_mask.png",
				    "secondary_mask": "textures/spells/masks/%s_secondary.png"
				  },
				  "shader": {
				    "scroll_u": 0.0, "scroll_v": 0.12,
				    "secondary_scroll_u": 0.03, "secondary_scroll_v": -0.18,
				    "fresnel_power": 2.0, "dissolve_sharpness": 4.0,
				    "vertex_jitter": 0.02, "additive": true
				  },
				  "lighting": { "dynamic_light_level": 10 },
				  "particles": {
				    "ambient": "minecraft:flame",
				    "impact": "minecraft:lava",
				    "density_multiplier": 1.0
				  }
				}
				""".formatted(id, id, id);
	}
}

package dev.voicesorcery.word;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.resources.Identifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WordRegistryTest {
	@Test
	void registersAllFifteenV014Words() {
		Map<Identifier, Word> expected = new LinkedHashMap<>();
		expected.put(VoiceSorcery.id("flick"), WordRegistry.FLICK_WORD);
		expected.put(VoiceSorcery.id("ward"), WordRegistry.WARD_WORD);
		expected.put(VoiceSorcery.id("blink"), WordRegistry.BLINK_WORD);
		expected.put(VoiceSorcery.id("beam"), WordRegistry.BEAM_WORD);
		expected.put(VoiceSorcery.id("cone"), WordRegistry.CONE_WORD);
		expected.put(VoiceSorcery.id("ember"), WordRegistry.EMBER_WORD);
		expected.put(VoiceSorcery.id("gale"), WordRegistry.GALE_WORD);
		expected.put(VoiceSorcery.id("rime"), WordRegistry.RIME_WORD);
		expected.put(VoiceSorcery.id("shock"), WordRegistry.SHOCK_WORD);
		expected.put(VoiceSorcery.id("rend"), WordRegistry.REND_WORD);
		expected.put(VoiceSorcery.id("quake"), WordRegistry.QUAKE_WORD);
		expected.put(VoiceSorcery.id("split"), WordRegistry.SPLIT_WORD);
		expected.put(VoiceSorcery.id("chain"), WordRegistry.CHAIN_WORD);
		expected.put(VoiceSorcery.id("pierce"), WordRegistry.PIERCE_WORD);
		expected.put(VoiceSorcery.id("detonate"), WordRegistry.DETONATE_WORD);
		expected.put(VoiceSorcery.id("aura"), WordRegistry.AURA_WORD);
		expected.put(VoiceSorcery.id("zone"), WordRegistry.ZONE_WORD);
		expected.put(VoiceSorcery.id("sigil"), WordRegistry.SIGIL_WORD);
		expected.put(VoiceSorcery.id("skyfall"), WordRegistry.SKYFALL_WORD);
		expected.put(VoiceSorcery.id("vortex"), WordRegistry.VORTEX_WORD);
		assertEquals(20, WordRegistry.all().size());
		assertEquals(20, WordRegistry.allIds().size());
		assertEquals(expected.keySet(), WordRegistry.allIds());
		for (Map.Entry<Identifier, Word> entry : expected.entrySet()) {
			assertEquals(entry.getValue(), WordRegistry.get(entry.getKey()).orElseThrow());
		}
	}

	@Test
	void weightsCategoriesAndSourcesMatchTheWordTable() {
		assertWord(WordRegistry.FLICK_WORD, WordCategory.FORM, 1, Word.Source.STARTER);
		assertWord(WordRegistry.WARD_WORD, WordCategory.FORM, 2, Word.Source.STARTER);
		assertWord(WordRegistry.BLINK_WORD, WordCategory.FORM, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.BEAM_WORD, WordCategory.FORM, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.CONE_WORD, WordCategory.FORM, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.EMBER_WORD, WordCategory.EFFECT, 2, Word.Source.STARTER);
		assertWord(WordRegistry.GALE_WORD, WordCategory.EFFECT, 2, Word.Source.STARTER);
		assertWord(WordRegistry.RIME_WORD, WordCategory.EFFECT, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.SHOCK_WORD, WordCategory.EFFECT, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.REND_WORD, WordCategory.EFFECT, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.QUAKE_WORD, WordCategory.EFFECT, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.SPLIT_WORD, WordCategory.MODIFIER, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.CHAIN_WORD, WordCategory.MODIFIER, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.PIERCE_WORD, WordCategory.MODIFIER, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.DETONATE_WORD, WordCategory.MODIFIER, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.AURA_WORD, WordCategory.FORM, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.ZONE_WORD, WordCategory.FORM, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.SIGIL_WORD, WordCategory.FORM, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.SKYFALL_WORD, WordCategory.FORM, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.VORTEX_WORD, WordCategory.EFFECT, 3, Word.Source.RESEARCH);
	}

	private static void assertWord(Word word, WordCategory category, int weight, Word.Source source) {
		assertEquals(category, word.category());
		assertEquals(weight, word.defaultWeight());
		assertEquals(source, word.source());
		assertEquals("voicesorcery", word.id().getNamespace());
	}

	@Test
	void categoryLookupHelpersReturnOnlyMatchingTypes() {
		assertEquals(9, WordRegistry.forms().size());
		assertEquals(7, WordRegistry.effects().size());
		assertEquals(4, WordRegistry.modifiers().size());
		assertTrue(WordRegistry.form(WordRegistry.FLICK).isPresent());
		assertTrue(WordRegistry.form(WordRegistry.BEAM).isPresent());
		assertTrue(WordRegistry.form(WordRegistry.EMBER).isEmpty());
		assertTrue(WordRegistry.effect(WordRegistry.EMBER).isPresent());
		assertTrue(WordRegistry.effect(WordRegistry.QUAKE).isPresent());
		assertTrue(WordRegistry.effect(WordRegistry.WARD).isEmpty());
		assertTrue(WordRegistry.modifier(WordRegistry.SPLIT).isPresent());
		assertTrue(WordRegistry.modifier(WordRegistry.CHAIN).isPresent());
		assertTrue(WordRegistry.modifier(WordRegistry.GALE).isEmpty());
		assertFalse(WordRegistry.isKnown(VoiceSorcery.id("missing")));
		assertFalse(WordRegistry.isKnown(null));
	}

	@Test
	void formDialSupportAndOldWordsMatchTheDialTable() {
		assertTrue(WordRegistry.FLICK_WORD.supportsRange());
		assertTrue(WordRegistry.FLICK_WORD.supportsSize());
		assertFalse(WordRegistry.WARD_WORD.supportsRange());
		assertTrue(WordRegistry.WARD_WORD.supportsSize());
		assertTrue(WordRegistry.BLINK_WORD.supportsRange());
		assertTrue(WordRegistry.BLINK_WORD.supportsSize());
		assertTrue(WordRegistry.BEAM_WORD.supportsRange());
		assertTrue(WordRegistry.BEAM_WORD.supportsSize());
		assertTrue(WordRegistry.CONE_WORD.supportsRange());
		assertTrue(WordRegistry.CONE_WORD.supportsSize());
		assertFalse(WordRegistry.FLICK_WORD.supportsEffectless());
		assertFalse(WordRegistry.WARD_WORD.supportsEffectless());
		assertTrue(WordRegistry.BLINK_WORD.supportsEffectless());
		assertFalse(WordRegistry.BEAM_WORD.supportsEffectless());
		assertFalse(WordRegistry.CONE_WORD.supportsEffectless());
		assertEquals(0, WordRegistry.FLICK_WORD.defaultRangeLevel());
		assertEquals(0, WordRegistry.FLICK_WORD.defaultSizeLevel());
	}

	@Test
	void projectileAndModifierCompatibilityMetadataMatchesTheMatrix() {
		assertTrue(WordRegistry.FLICK_WORD.isProjectileProducing());
		assertFalse(WordRegistry.WARD_WORD.isProjectileProducing());
		assertFalse(WordRegistry.BLINK_WORD.isProjectileProducing());
		assertFalse(WordRegistry.BEAM_WORD.isProjectileProducing());
		assertFalse(WordRegistry.CONE_WORD.isProjectileProducing());

		assertEquals(Set.of(WordRegistry.SPLIT, WordRegistry.PIERCE, WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.FLICK_WORD.compatibleModifiers());
		assertEquals(Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.WARD_WORD.compatibleModifiers());
		assertEquals(Set.of(WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.BLINK_WORD.compatibleModifiers());
		assertEquals(Set.of(WordRegistry.PIERCE, WordRegistry.CHAIN, WordRegistry.DETONATE),
				WordRegistry.BEAM_WORD.compatibleModifiers());
		assertEquals(Set.of(WordRegistry.CHAIN), WordRegistry.CONE_WORD.compatibleModifiers());

		assertTrue(WordRegistry.FLICK_WORD.supportsModifier(WordRegistry.SPLIT));
		assertTrue(WordRegistry.FLICK_WORD.supportsModifier(WordRegistry.PIERCE));
		assertFalse(WordRegistry.WARD_WORD.supportsModifier(WordRegistry.SPLIT));
		assertFalse(WordRegistry.WARD_WORD.supportsModifier(WordRegistry.PIERCE));
		assertFalse(WordRegistry.BEAM_WORD.supportsModifier(WordRegistry.SPLIT));
		assertFalse(WordRegistry.CONE_WORD.supportsModifier(WordRegistry.DETONATE));
		assertFalse(WordRegistry.CONE_WORD.supportsModifier(WordRegistry.PIERCE));
		assertFalse(WordRegistry.FLICK_WORD.supportsModifier(null));

		assertEquals(Set.of(WordRegistry.FLICK), WordRegistry.formsSupporting(WordRegistry.SPLIT));
		assertEquals(Set.of(WordRegistry.FLICK, WordRegistry.BEAM),
				WordRegistry.formsSupporting(WordRegistry.PIERCE));
		assertEquals(Set.of(WordRegistry.FLICK, WordRegistry.WARD, WordRegistry.BLINK,
				WordRegistry.BEAM, WordRegistry.CONE, WordRegistry.AURA, WordRegistry.ZONE,
				WordRegistry.SIGIL, WordRegistry.SKYFALL), WordRegistry.formsSupporting(WordRegistry.CHAIN));
		assertEquals(Set.of(WordRegistry.FLICK, WordRegistry.WARD, WordRegistry.BLINK,
				WordRegistry.BEAM, WordRegistry.AURA, WordRegistry.ZONE,
				WordRegistry.SIGIL, WordRegistry.SKYFALL), WordRegistry.formsSupporting(WordRegistry.DETONATE));
		assertEquals(Set.of(), WordRegistry.formsSupporting(null));
	}

	@Test
	void splitMetadataIsGeneralizedToProjectileProducingForms() {
		for (FormWord form : WordRegistry.forms()) {
			boolean expected = form.isProjectileProducing();
			assertEquals(expected, form.supportsModifier(WordRegistry.SPLIT),
					"Split compatibility must come from Form projectile metadata: " + form.id());
		}
	}
}

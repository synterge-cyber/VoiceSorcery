package dev.voicesorcery.word;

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
	void registersAllNineV013Words() {
		Map<Identifier, Word> expected = Map.of(
				VoiceSorcery.id("flick"), WordRegistry.FLICK_WORD,
				VoiceSorcery.id("ward"), WordRegistry.WARD_WORD,
				VoiceSorcery.id("blink"), WordRegistry.BLINK_WORD,
				VoiceSorcery.id("ember"), WordRegistry.EMBER_WORD,
				VoiceSorcery.id("gale"), WordRegistry.GALE_WORD,
				VoiceSorcery.id("rime"), WordRegistry.RIME_WORD,
				VoiceSorcery.id("shock"), WordRegistry.SHOCK_WORD,
				VoiceSorcery.id("rend"), WordRegistry.REND_WORD,
				VoiceSorcery.id("split"), WordRegistry.SPLIT_WORD
		);
		assertEquals(9, WordRegistry.all().size());
		assertEquals(9, WordRegistry.allIds().size());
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
		assertWord(WordRegistry.EMBER_WORD, WordCategory.EFFECT, 2, Word.Source.STARTER);
		assertWord(WordRegistry.GALE_WORD, WordCategory.EFFECT, 2, Word.Source.STARTER);
		assertWord(WordRegistry.RIME_WORD, WordCategory.EFFECT, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.SHOCK_WORD, WordCategory.EFFECT, 3, Word.Source.RESEARCH);
		assertWord(WordRegistry.REND_WORD, WordCategory.EFFECT, 2, Word.Source.RESEARCH);
		assertWord(WordRegistry.SPLIT_WORD, WordCategory.MODIFIER, 2, Word.Source.RESEARCH);
	}

	private static void assertWord(Word word, WordCategory category, int weight, Word.Source source) {
		assertEquals(category, word.category());
		assertEquals(weight, word.defaultWeight());
		assertEquals(source, word.source());
		assertEquals("voicesorcery", word.id().getNamespace());
	}

	@Test
	void categoryLookupHelpersReturnOnlyMatchingTypes() {
		assertEquals(3, WordRegistry.forms().size());
		assertEquals(5, WordRegistry.effects().size());
		assertEquals(1, WordRegistry.modifiers().size());
		assertTrue(WordRegistry.form(WordRegistry.FLICK).isPresent());
		assertTrue(WordRegistry.form(WordRegistry.EMBER).isEmpty());
		assertTrue(WordRegistry.effect(WordRegistry.EMBER).isPresent());
		assertTrue(WordRegistry.effect(WordRegistry.WARD).isEmpty());
		assertTrue(WordRegistry.modifier(WordRegistry.SPLIT).isPresent());
		assertTrue(WordRegistry.modifier(WordRegistry.GALE).isEmpty());
		assertFalse(WordRegistry.isKnown(VoiceSorcery.id("missing")));
		assertFalse(WordRegistry.isKnown(null));
	}

	@Test
	void formDialSupportMatchesTheDialTable() {
		assertTrue(WordRegistry.FLICK_WORD.supportsRange());
		assertTrue(WordRegistry.FLICK_WORD.supportsSize());
		assertFalse(WordRegistry.WARD_WORD.supportsRange());
		assertTrue(WordRegistry.WARD_WORD.supportsSize());
		assertTrue(WordRegistry.BLINK_WORD.supportsRange());
		assertTrue(WordRegistry.BLINK_WORD.supportsSize());
		assertFalse(WordRegistry.FLICK_WORD.supportsEffectless());
		assertFalse(WordRegistry.WARD_WORD.supportsEffectless());
		assertTrue(WordRegistry.BLINK_WORD.supportsEffectless());
		assertEquals(0, WordRegistry.FLICK_WORD.defaultRangeLevel());
		assertEquals(0, WordRegistry.FLICK_WORD.defaultSizeLevel());
	}

	@Test
	void splitAllowsOnlyFlick() {
		assertEquals(Set.of(WordRegistry.FLICK), WordRegistry.SPLIT_WORD.allowedForms());
		assertTrue(WordRegistry.SPLIT_WORD.supportsForm(WordRegistry.FLICK));
		assertFalse(WordRegistry.SPLIT_WORD.supportsForm(WordRegistry.WARD));
		assertFalse(WordRegistry.SPLIT_WORD.supportsForm(WordRegistry.BLINK));
		assertFalse(WordRegistry.SPLIT_WORD.supportsForm(null));
	}
}

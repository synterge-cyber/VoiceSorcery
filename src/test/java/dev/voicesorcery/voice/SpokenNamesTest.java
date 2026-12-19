package dev.voicesorcery.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SpokenNamesTest {
	@Test
	void acceptsRealWordsIncludingGameVocabulary() {
		SpokenNames.Validation result = SpokenNames.validate("  Ember   FLICK ");
		assertTrue(result.valid());
		assertEquals("ember flick", result.normalized());
		assertTrue(SpokenNames.validate("flick cantrip").valid());
		assertTrue(SpokenNames.validate("Rime Blink").valid());
		// Regression: common words outside the top-10k frequency list are still real words.
		assertTrue(SpokenNames.validate("Pistol").valid());
		assertEquals("pistol", SpokenNames.validate("Pistol").normalized());
	}

	@Test
	void acceptsNewV013GameVocabularyAndKeepsAliasesDistinct() {
		String[] newWords = { "shock", "rend", "chain", "overload", "deep", "cut", "sunder",
				"beam", "cone", "quake", "pierce", "detonate", "aftershock", "concussion" };
		java.util.Set<String> normalized = new java.util.HashSet<>();
		for (String word : newWords) {
			SpokenNames.Validation validation = SpokenNames.validate(word);
			assertTrue(validation.valid(), "new game word should validate: " + word);
			assertEquals(word, validation.normalized());
			normalized.add(validation.normalized());
		}
		assertEquals(newWords.length, normalized.size());
		assertTrue(SpokenNames.validate("Rend Shock").valid());
		assertTrue(SpokenNames.validate("Sunder Ward").valid());
		assertTrue(SpokenNames.validate("Beam Quake").valid());
		assertTrue(SpokenNames.validate("concussion quake").valid());
		assertTrue(SpokenNames.validate("Detonate Cone").valid());
		assertTrue(SpokenNames.validate("Pierce Aftershock").valid());
		assertTrue(SpokenNames.validate("Vortex Collapse").valid());
		UUID page = UUID.randomUUID();
		assertEquals(page, SpokenNames.matchExact("  Shock, REND! ", Map.of("shock rend", page)));
	}

	@Test
	void acceptsNewSpellcraftVocabulary() {
		String[] words = { "aura", "zone", "sigil", "skyfall", "volley", "vortex",
				"collapse", "crush", "masters", "shout" };
		for (String word : words) {
			assertTrue(SpokenNames.validate(word).valid(), word);
		}
		assertTrue(SpokenNames.validate("vortex aura").valid());
		assertTrue(SpokenNames.validate("collapse sigil").valid());
	}

	@Test
	void rejectsInventedWordsPunctuationAndLongPhrases() {
		assertEquals("unknown_word", SpokenNames.validate("voltrak").errorCode());
		assertEquals("unknown_word", SpokenNames.validate("ember voltrak").errorCode());
		assertEquals("not_a_word", SpokenNames.validate("ember-flick").errorCode());
		assertEquals("not_a_word", SpokenNames.validate("ember 2").errorCode());
		assertEquals("too_many_words", SpokenNames.validate("one two three four").errorCode());
		assertEquals("empty", SpokenNames.validate("   ").errorCode());
	}

	@Test
	void matchesTranscriptExactlyAfterPunctuationNormalization() {
		UUID page = UUID.randomUUID();
		Map<String, UUID> aliases = Map.of("ember flick", page);
		assertEquals("ember flick", SpokenNames.normalizeTranscript("  Ember, Flick. "));
		assertEquals(page, SpokenNames.matchExact("Ember, Flick.", aliases));
		assertNull(SpokenNames.matchExact("Amber Flick", aliases));
		assertNull(SpokenNames.matchExact("please cast Ember Flick", aliases));
		assertNull(SpokenNames.matchExact("", aliases));
	}

	@Test
	void conflictsAreExactNormalizedDuplicatesAndIgnoreTheSamePage() {
		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		Map<UUID, String> aliases = Map.of(first, "ember flick", second, "gale ward");
		assertEquals(first, SpokenNames.conflict("ember flick", aliases, second));
		assertNull(SpokenNames.conflict("ember flick", aliases, first));
		assertNull(SpokenNames.conflict("rime blink", aliases, second));
		assertFalse(SpokenNames.validate("voltrax").valid());
	}
}

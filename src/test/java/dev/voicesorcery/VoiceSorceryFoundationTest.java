package dev.voicesorcery;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VoiceSorceryFoundationTest {
	@Test
	void modIdIsStable() {
		assertEquals("voicesorcery", VoiceSorcery.MOD_ID);
	}

	@Test
	void namespacedIdsUseModId() {
		assertEquals("voicesorcery:flick", VoiceSorcery.id("flick").toString());
	}
}

package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

final class CastHitsTest {
	@Test
	void reserveMarkAppliedAndExclusionAreBounded() {
		CastHits hits = new CastHits();
		UUID first = new UUID(0L, 1L);
		assertFalse(hits.isReservedOrApplied(first));
		assertTrue(hits.reserve(first));
		assertTrue(hits.isReservedOrApplied(first));
		assertTrue(hits.reserve(first), "re-reserving an existing target is idempotent");

		UUID second = new UUID(0L, 2L);
		assertTrue(hits.markApplied(second));
		assertTrue(hits.isReservedOrApplied(second));
		assertFalse(hits.markApplied(null));
		assertFalse(hits.reserve(null));
		assertFalse(hits.isReservedOrApplied(null));

		hits.clear();
		UUID overflow = null;
		for (int i = 0; i < CastHits.HARD_CAP; i++) {
			UUID id = new UUID(0L, 1000L + i);
			assertTrue(hits.reserve(id));
			overflow = id;
		}
		assertEquals(CastHits.HARD_CAP, hits.size());
		UUID excess = new UUID(0L, 99_999L);
		assertFalse(hits.reserve(excess), "excess tracking fails closed");
		assertFalse(hits.markApplied(excess), "excess tracking fails closed");
		assertFalse(hits.isReservedOrApplied(excess));
		assertTrue(hits.isReservedOrApplied(overflow));
	}
}

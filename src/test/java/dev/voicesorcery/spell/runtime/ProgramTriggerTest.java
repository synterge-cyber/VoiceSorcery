package dev.voicesorcery.spell.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.program.model.TriggerKind;

class ProgramTriggerTest {
	@Test
	void triggerStateHonorsMaxFires() {
		TriggerState state = new TriggerState("t", TriggerKind.EACH_TICK, 2, 4);
		assertTrue(state.canFire());
		assertTrue(state.fire());
		assertTrue(state.fire());
		assertFalse(state.fire());
		assertEquals(2, state.fires());
		assertFalse(state.canFire());
	}

	@Test
	void onEnterInsideSetIsBoundedEvictsOldestAndRetainsPresent() {
		TriggerState state = new TriggerState("enter", TriggerKind.ON_ENTER, 10, 2);
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		UUID c = UUID.randomUUID();
		assertTrue(state.markEntered(a));
		assertFalse(state.markEntered(a), "already inside does not re-enter");
		assertTrue(state.markEntered(b));
		assertEquals(2, state.insideCount());
		assertTrue(state.markEntered(c), "bounded set evicts oldest");
		assertEquals(Set.of(b, c), state.insideSnapshot());
		state.retainInside(Set.of(c));
		assertEquals(Set.of(c), state.insideSnapshot());
		state.clearInside();
		assertEquals(0, state.insideCount());
	}
}

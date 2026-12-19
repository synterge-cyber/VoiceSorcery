package dev.voicesorcery.spell.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class ProgramLifecycleTest {
	@Test
	void castInstanceStateAndCountersAreBoundedValues() {
		assertEquals(5, CastInstance.State.values().length);
		assertTrue(CastInstance.State.valueOf("CANCELLED").ordinal() > 0);
	}

	@Test
	void schedulerCleanupClearsCastTasksWithoutTouchingOtherCasts() {
		ProgramScheduler scheduler = new ProgramScheduler(8);
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		scheduler.schedule(10, a, now -> { });
		scheduler.schedule(20, a, now -> { });
		scheduler.schedule(30, b, now -> { });
		assertEquals(2, scheduler.clearForCast(a));
		assertEquals(1, scheduler.pendingCount());
		assertEquals(0, scheduler.pendingForCast(a));
		assertEquals(1, scheduler.pendingForCast(b));
		scheduler.clear();
		assertEquals(0, scheduler.pendingCount());
	}

	@Test
	void triggerStateCancelClearsInsideSetAndFires() {
		TriggerState state = new TriggerState("t", dev.voicesorcery.program.model.TriggerKind.ON_ENTER, 1, 4);
		state.markEntered(UUID.randomUUID());
		assertTrue(state.fire());
		assertFalse(state.canFire());
		state.clearInside();
		assertEquals(0, state.insideCount());
	}
}

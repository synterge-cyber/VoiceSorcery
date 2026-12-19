package dev.voicesorcery.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.network.ProgressSyncS2C;
import dev.voicesorcery.spell.CastState;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class CastClientStateTest {
	@AfterEach
	void clearState() {
		CastClientState.clear();
		ProgressClientState.clear();
	}

	@Test
	void delayedSyncSlidesChannelProgressMarkerBack() {
		UUID session = UUID.randomUUID();
		UUID page = UUID.randomUUID();
		CastClientState.accept(new CastSyncS2C(session, page, CastState.CHANNELING, 1000L, 1022L, 22, 0, ""), 100L);
		assertEquals(22, CastClientState.progressTotalTicks());
		assertEquals(0.0, CastClientState.progressFraction(100L), 1.0e-9);
		assertEquals(0.5, CastClientState.progressFraction(111L), 1.0e-9);
		assertEquals(11.0, CastClientState.remainingTicks(111L), 1.0e-9);

		// Damage adds 15 ticks: endGameTick grows 1022 -> 1037 and delayTicks 0 -> 15.
		CastClientState.accept(new CastSyncS2C(session, page, CastState.DELAYED, 1000L, 1037L, 22, 15, "damage_delay"), 111L);
		assertEquals(37, CastClientState.progressTotalTicks());
		assertEquals(26.0, CastClientState.remainingTicks(111L), 1.0e-9);
		double delayedProgress = CastClientState.progressFraction(111L);
		assertTrue(delayedProgress < 0.4, "marker should slide back after delay, got " + delayedProgress);
		assertEquals(0.81, CastClientState.progressFraction(130L), 0.02);

		CastClientState.accept(new CastSyncS2C(session, page, CastState.COMPLETED, 1000L, 1037L, 22, 15, ""), 137L);
		assertEquals(0, CastClientState.progressTotalTicks());
		assertEquals(0.0, CastClientState.progressFraction(137L), 1.0e-9);
	}

	@Test
	void progressSyncEstimatesCooldownFromServerTicks() {
		UUID page = UUID.randomUUID();
		ProgressSyncS2C payload = new ProgressSyncS2C(
				80,
				100,
				true,
				true,
				List.of("voicesorcery:flick"),
				List.of(page),
				List.of(new ProgressSyncS2C.CooldownEntry(page, 1060L)),
				1000L,
				1000L,
				1,
				0,
				13,
				25,
				8,
				19
		);
		ProgressClientState.accept(payload, 500L);
		assertEquals(60, ProgressClientState.cooldownRemainingTicks(page, 500L));
		assertEquals(40, ProgressClientState.cooldownRemainingTicks(page, 520L));
		assertEquals(0, ProgressClientState.cooldownRemainingTicks(page, 580L));
		assertEquals(0, ProgressClientState.cooldownRemainingTicks(UUID.randomUUID(), 500L));
	}
}

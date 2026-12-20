package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import dev.voicesorcery.client.render.vfx.FormVisualManager.ActiveVisual;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.vfx.EffectVisualProfiles;

import org.junit.jupiter.api.Test;

class FormVisualManagerTest {
	private static FormVisualS2C start(long id, String form, String effect, double x, double y, double z,
			double dx, double dy, double dz, double radius, double halfAngle, int duration, int delay,
			int interval, int count) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, form, effect, "",
				x, y, z, dx, dy, dz, radius, halfAngle, 0.0, duration, delay, interval, count);
	}

	private static FormVisualS2C action(long id, FormVisualS2C.Action action, String form, String effect,
			double x, double y, double z, double radius, int count) {
		return new FormVisualS2C(id, action, form, effect, "",
				x, y, z, 0.0, 0.0, 0.0, radius, 0.0, 0.0, 0, 0, 0, count);
	}

	@Test
	void startCreatesPulseImpactOneShotsAndEndRemoves() {
		FormVisualManager manager = new FormVisualManager();
		FormVisualS2C zone = start(10L, "zone", "rime", 1.0, 64.0, 2.0, 0, 0, 0, 3.0, 0, 100, 0, 20, 0);
		assertTrue(manager.accept(zone, 100L, ClientConfig.VfxDetail.FULL));
		assertEquals(1, manager.activeCount());
		assertNotNull(manager.activeVisual(10L));
		assertEquals(3.0, manager.activeVisual(10L).radius());
		assertEquals(EffectVisualProfiles.resolvePath("rime").primaryColor(),
				manager.activeVisual(10L).profile().primaryColor());

		assertTrue(manager.accept(action(10L, FormVisualS2C.Action.PULSE, "zone",
				"rime", 1.0, 64.0, 2.0, 3.0, 0), 105L, ClientConfig.VfxDetail.FULL));
		assertEquals(1, manager.oneShotCount());
		assertEquals(FormVisualManager.OneShotKind.PULSE, manager.oneShots().get(0).kind());

		assertTrue(manager.accept(action(10L, FormVisualS2C.Action.IMPACT, "zone",
				"rime", 2.0, 64.0, 2.0, 3.0, 2), 106L, ClientConfig.VfxDetail.FULL));
		assertEquals(2, manager.oneShotCount());

		assertTrue(manager.accept(action(10L, FormVisualS2C.Action.END, "zone",
				"rime", 1.0, 64.0, 2.0, 3.0, 0), 107L, ClientConfig.VfxDetail.FULL));
		assertNull(manager.activeVisual(10L));
		assertEquals(0, manager.activeCount());
		// Persistent forms leave a short END fade cue; one-shot pulses/impacts remain until expiry.
		assertEquals(3, manager.oneShotCount());
		assertTrue(manager.oneShots().stream().anyMatch(shot -> shot.kind() == FormVisualManager.OneShotKind.END_FADE));
	}

	@Test
	void startReplacesExistingEmitterForKey() {
		FormVisualManager manager = new FormVisualManager();
		manager.accept(start(5L, "sigil", "ember", 0, 64, 0, 0, 0, 0, 2.0, 0, 200, 20, 20, 0),
				0L, ClientConfig.VfxDetail.FULL);
		manager.accept(start(5L, "sigil", "shock", 4, 65, 4, 0, 0, 0, 4.0, 0, 80, 10, 10, 0),
				10L, ClientConfig.VfxDetail.FULL);
		assertEquals(1, manager.activeCount());
		assertEquals(4.0, manager.activeVisual(5L).radius());
		assertEquals("shock", manager.activeVisual(5L).effect());
		assertEquals(80, manager.activeVisual(5L).durationTicks());
	}

	@Test
	void entriesAutoExpireAfterDurationPlusGrace() {
		FormVisualManager manager = new FormVisualManager();
		manager.accept(start(1L, "zone", "gale", 0, 64, 0, 0, 0, 0, 3.0, 0, 20, 0, 5, 0),
				100L, ClientConfig.VfxDetail.FULL);
		long expiresAt = 100L + 20L + FormVisualManager.GRACE_TICKS;
		assertEquals(expiresAt, manager.activeVisual(1L).expiresAtTick());
		manager.tick(expiresAt - 1L, ClientConfig.VfxDetail.FULL);
		assertNotNull(manager.activeVisual(1L));
		manager.tick(expiresAt, ClientConfig.VfxDetail.FULL);
		assertNull(manager.activeVisual(1L));
		assertEquals(0, manager.activeCount());
	}

	@Test
	void shortLivedFormsAreBoundedAndExpire() {
		FormVisualManager manager = new FormVisualManager();
		manager.accept(start(7L, "beam", "ember", 0, 64, 0, 0, 0, 10.0, 0.0, 0, 6000, 0, 0, 1),
				50L, ClientConfig.VfxDetail.FULL);
		ActiveVisual beam = manager.activeVisual(7L);
		assertNotNull(beam);
		assertEquals(FormVisualManager.MAX_SHORT_DURATION_TICKS, beam.durationTicks());
		assertEquals(50L + FormVisualManager.MAX_SHORT_DURATION_TICKS + FormVisualManager.GRACE_TICKS,
				beam.expiresAtTick());

		manager.accept(start(8L, "cone", "gale", 0, 64, 0, 0, 0, 1.0, 0.0, 120.0, 0, 0, 0, 0),
				50L, ClientConfig.VfxDetail.FULL);
		ActiveVisual cone = manager.activeVisual(8L);
		assertNotNull(cone);
		assertEquals(6, cone.durationTicks());
		assertEquals(4.0, cone.radius());
		assertEquals(90.0, cone.halfAngleDegrees());
	}

	@Test
	void unknownActionsFormsEffectsAndNullPayloadsAreSafe() {
		FormVisualManager manager = new FormVisualManager();
		assertFalse(manager.accept(null, 0L, ClientConfig.VfxDetail.FULL));
		assertFalse(manager.accept(action(1L, FormVisualS2C.Action.UNKNOWN, "zone", "ember",
				0, 0, 0, 1, 0), 0L, ClientConfig.VfxDetail.FULL));
		assertFalse(manager.accept(action(1L, FormVisualS2C.Action.START, "aura", "ember",
				0, 0, 0, 1, 0), 0L, ClientConfig.VfxDetail.FULL));
		assertFalse(manager.accept(action(1L, FormVisualS2C.Action.START, "future_form", "ember",
				0, 0, 0, 1, 0), 0L, ClientConfig.VfxDetail.FULL));
		assertEquals(0, manager.activeCount());

		assertTrue(manager.accept(start(2L, "zone", "future_effect", 0, 64, 0, 0, 0, 0, 3.0, 0, 40, 0, 20, 0),
				0L, ClientConfig.VfxDetail.FULL));
		ActiveVisual visual = manager.activeVisual(2L);
		assertNotNull(visual);
		assertSame(EffectVisualProfiles.FALLBACK, visual.profile());
		assertTrue(manager.accept(action(2L, FormVisualS2C.Action.END, "zone", "future_effect",
				0, 64, 0, 3.0, 0), 5L, ClientConfig.VfxDetail.FULL));
	}

	@Test
	void activeVisualsAreCappedAt64WithRecentAndNearestWinning() {
		FormVisualManager manager = new FormVisualManager();
		for (int i = 1; i <= 64; i++) {
			manager.accept(start(i, "zone", "ember", i * 0.01, 64, 0, 0, 0, 0, 3.0, 0, 100, 0, 20, 0),
					0L, ClientConfig.VfxDetail.FULL);
		}
		assertEquals(FormVisualManager.MAX_ACTIVE_VISUALS, manager.activeCount());
		manager.accept(start(65L, "zone", "ember", 0.5, 64, 0, 0, 0, 0, 3.0, 0, 100, 0, 20, 0),
				1L, ClientConfig.VfxDetail.FULL);
		assertEquals(FormVisualManager.MAX_ACTIVE_VISUALS, manager.activeCount());
		assertNotNull(manager.activeVisual(65L));
		assertNull(manager.activeVisual(1L), "oldest visual should be evicted on overflow without viewer");

		// With a viewer at origin, a new near visual evicts the farthest old one.
		FormVisualManager near = new FormVisualManager();
		for (int i = 1; i <= 64; i++) {
			near.accept(start(i, "zone", "ember", 20.0, 64, 0, 0, 0, 0, 3.0, 0, 100, 0, 20, 0),
					0L, ClientConfig.VfxDetail.FULL, 0.0, 64.0, 0.0);
		}
		near.accept(start(100L, "zone", "ember", 1.0, 64, 0, 0, 0, 0, 3.0, 0, 100, 0, 20, 0),
				1L, ClientConfig.VfxDetail.FULL, 0.0, 64.0, 0.0);
		assertEquals(FormVisualManager.MAX_ACTIVE_VISUALS, near.activeCount());
		assertNotNull(near.activeVisual(100L));
		assertNull(near.activeVisual(1L));

		// A new visual far from the viewer loses to nearer existing visuals.
		FormVisualManager far = new FormVisualManager();
		for (int i = 1; i <= 64; i++) {
			far.accept(start(i, "zone", "ember", 2.0, 64, 0, 0, 0, 0, 3.0, 0, 100, 0, 20, 0),
					0L, ClientConfig.VfxDetail.FULL, 0.0, 64.0, 0.0);
		}
		far.accept(start(200L, "zone", "ember", 500.0, 64, 0, 0, 0, 0, 3.0, 0, 100, 0, 20, 0),
				1L, ClientConfig.VfxDetail.FULL, 0.0, 64.0, 0.0);
		assertEquals(FormVisualManager.MAX_ACTIVE_VISUALS, far.activeCount());
		assertNull(far.activeVisual(200L));
	}

	@Test
	void oneShotsAreCappedAndRecentOnesWin() {
		FormVisualManager manager = new FormVisualManager();
		for (int i = 1; i <= FormVisualManager.MAX_ONE_SHOTS + 12; i++) {
			manager.accept(action(1L, FormVisualS2C.Action.IMPACT, "cone", "shock", i, 64, 0, 4.0, 1),
					i, ClientConfig.VfxDetail.FULL);
		}
		assertEquals(FormVisualManager.MAX_ONE_SHOTS, manager.oneShotCount());
		assertTrue(manager.oneShots().stream().anyMatch(shot -> shot.x() == FormVisualManager.MAX_ONE_SHOTS + 12.0));
		assertFalse(manager.oneShots().stream().anyMatch(shot -> shot.x() == 1.0));
	}

	@Test
	void perTickParticleBudgetsRespectDetailAndOffState() {
		FormVisualManager manager = new FormVisualManager();
		for (int i = 1; i <= 64; i++) {
			manager.accept(start(i, "zone", "ember", i, 64, 0, 0, 0, 0, 3.0, 0, 200, 0, 20, 0),
					0L, ClientConfig.VfxDetail.FULL);
			manager.accept(action(i, FormVisualS2C.Action.IMPACT, "zone", "ember", i, 64, 0, 3.0, 1),
					0L, ClientConfig.VfxDetail.FULL);
		}
		List<FormVisualManager.ParticleSpawn> full = manager.tick(1L, ClientConfig.VfxDetail.FULL);
		assertTrue(full.size() <= FormVisualManager.MAX_PARTICLES_PER_TICK_FULL);
		assertTrue(full.size() > FormVisualManager.MAX_PARTICLES_PER_TICK_REDUCED,
				"full detail should emit more than the reduced cap when saturated");
		assertEquals(FormVisualManager.MAX_PARTICLES_PER_TICK_FULL, full.size());

		FormVisualManager reducedManager = new FormVisualManager();
		for (int i = 1; i <= 10; i++) {
			reducedManager.accept(start(i, "zone", "ember", i, 64, 0, 0, 0, 0, 3.0, 0, 200, 0, 20, 0),
					0L, ClientConfig.VfxDetail.REDUCED);
		}
		List<FormVisualManager.ParticleSpawn> reduced = reducedManager.tick(1L, ClientConfig.VfxDetail.REDUCED);
		assertTrue(reduced.size() <= FormVisualManager.MAX_PARTICLES_PER_TICK_REDUCED);
		assertTrue(reduced.size() > 0);

		assertTrue(manager.tick(2L, ClientConfig.VfxDetail.OFF).isEmpty());
		assertEquals(0, FormVisualManager.maxParticlesPerTick(ClientConfig.VfxDetail.OFF));
		assertTrue(manager.oneShots().size() > 0, "OFF still processes state safely");

		manager.clear();
		assertEquals(0, manager.activeCount());
		assertEquals(0, manager.oneShotCount());
		assertTrue(manager.tick(3L, ClientConfig.VfxDetail.FULL).isEmpty());
	}

	@Test
	void clearResetsTimelineAndEventsContinueSafelyAfterward() {
		FormVisualManager manager = new FormVisualManager();
		manager.accept(start(1L, "sigil", "rime", 1, 64, 1, 0, 0, 0, 2.5, 0, 200, 20, 20, 0),
				50L, ClientConfig.VfxDetail.FULL);
		assertEquals(1, manager.activeCount());
		manager.clear();
		assertEquals(0L, manager.currentTick());
		assertEquals(0, manager.activeCount());
		manager.accept(action(1L, FormVisualS2C.Action.PULSE, "sigil", "rime", 1, 64, 1, 2.5, 0),
				0L, ClientConfig.VfxDetail.FULL);
		assertEquals(1, manager.oneShotCount());
	}
}

package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

import org.junit.jupiter.api.Test;

class FormVisualRoutingTest {
	private static FormVisualS2C start(long id, String form, String effect,
			double dx, double dy, double dz, double radius, int durationTicks) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, form, effect, "",
				0.0, 64.0, 0.0, dx, dy, dz, radius, 0.0, 0.0, durationTicks, 0, 0, 1, 2, 0.0);
	}

	private static FormVisualS2C impact(long id, String form, String effect, double radius) {
		return new FormVisualS2C(id, FormVisualS2C.Action.IMPACT, form, effect, "",
				0.0, 64.0, 0.0, 0.0, 0.0, 0.0, radius, 0.0, 0.0, 0, 0, 0, 0, 2, 0.0);
	}

	@Test
	void beamAndChainRouteExclusivelyToActiveManagerWithoutLegacyDuplicates() {
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();

		assertTrue(FormVisualClient.route(legacy, active,
				start(1L, "beam", "rime", 0, 0, 12, 0, 0), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(2L, "chain", "rime", 4, 1, 0, 0, 0), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				impact(1L, "beam", "rime", 2.0), 2L, VfxDetail.FULL,
				0.0, 64.0, 0.0));

		assertEquals(2, active.activeCount());
		assertEquals(1, active.oneShotCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());
	}

	@Test
	void migratedFormsAreNotMirroredToLegacyPathWhenDetailIsOff() {
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();

		assertFalse(FormVisualClient.route(legacy, active,
				start(10L, "beam", "ember", 0, 0, 12, 0, 0), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(legacy, active,
				start(11L, "chain", "ember", 3, 0, 0, 0, 0), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));

		assertEquals(0, active.activeCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());
	}

	@Test
	void unmigratedFormsStillUseLegacyManager() {
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();

		assertTrue(FormVisualClient.route(legacy, active,
				start(20L, "sigil", "rime", 0, 0, 0, 2.5, 200), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(21L, "zone", "gale", 0, 0, 0, 3.0, 100), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(22L, "cone", "shock", 0, 0, 1, 4.0, 6), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(23L, "skyfall", "quake", 0, 0, 0, 2.0, 40), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));

		assertEquals(4, legacy.activeCount());
		assertEquals(0, active.activeCount());
		assertEquals(0, active.oneShotCount());
	}
}

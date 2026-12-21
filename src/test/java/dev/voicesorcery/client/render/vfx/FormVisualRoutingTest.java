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
		assertFalse(FormVisualClient.route(legacy, active,
				start(12L, "flick", "ember", 0, 0, 12, 2.0, 0), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(legacy, active,
				start(13L, "cone", "rime", 0, 0, 1, 8.0, 0), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(legacy, active,
				start(14L, "split", "ember", 0, 0, 1, 2.0, 0), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(legacy, active,
				start(15L, "pierce", "ember", 0, 0, 1, 2.0, 0), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));

		assertEquals(0, active.activeCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());
	}

	@Test
	void batchAFormsRouteExclusivelyToActiveManager() {
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();

		assertTrue(FormVisualClient.route(legacy, active,
				start(30L, "flick", "ember", 0, 0, 12, 2.0, 0), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(31L, "cone", "rime", 0, 0, 1, 8.0, 0), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(32L, "split", "ember", 0, 0, 1, 2.0, 0), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(33L, "pierce", "ember", 0, 0, 1, 2.0, 0), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));

		assertEquals(4, active.activeCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());
	}

	@Test
	void sigilAndWardRouteExclusivelyToActiveManager() {
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();

		assertTrue(ActiveSpellVfxManager.ownsForm("sigil"));
		assertTrue(ActiveSpellVfxManager.ownsForm("ward"));
		assertTrue(ActiveSpellVfxManager.ownsForm("skyfall"));
		assertTrue(ActiveSpellVfxManager.ownsForm("aura"));
		assertTrue(FormVisualClient.route(legacy, active,
				start(20L, "sigil", "rime", 0, 0, 0, 2.5, 200), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(21L, "ward", "ember", 0, 0, 1, 2.0, 100), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertEquals(2, active.activeCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());

		FormVisualManager offLegacy = new FormVisualManager();
		ActiveSpellVfxManager offActive = new ActiveSpellVfxManager();
		assertFalse(FormVisualClient.route(offLegacy, offActive,
				start(22L, "sigil", "rime", 0, 0, 0, 2.5, 200), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(offLegacy, offActive,
				start(23L, "ward", "ember", 0, 0, 1, 2.0, 100), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertEquals(0, offActive.activeCount());
		assertEquals(0, offLegacy.activeCount());
	}

	@Test
	void skyfallAndAuraRouteExclusivelyToActiveManager() {
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();

		assertTrue(ActiveSpellVfxManager.ownsForm("skyfall"));
		assertTrue(ActiveSpellVfxManager.ownsForm("aura"));
		assertTrue(FormVisualClient.route(legacy, active,
				start(23L, "skyfall", "quake", 0, 0, 0, 2.0, 40), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(24L, "aura", "rime", 0, 0, 0, 3.0, 100), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));

		assertEquals(2, active.activeCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());
		assertEquals(0, active.oneShotCount());

		FormVisualManager offLegacy = new FormVisualManager();
		ActiveSpellVfxManager offActive = new ActiveSpellVfxManager();
		assertFalse(FormVisualClient.route(offLegacy, offActive,
				start(25L, "skyfall", "quake", 0, 0, 0, 2.0, 40), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(offLegacy, offActive,
				start(26L, "aura", "rime", 0, 0, 0, 3.0, 100), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertEquals(0, offActive.activeCount());
		assertEquals(0, offLegacy.activeCount());
	}

	@Test
	void batchBFormsRouteExclusivelyToActiveManagerAndNeverMirrorWhenOff() {
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();

		assertTrue(FormVisualClient.route(legacy, active,
				start(40L, "zone", "gale", 0, 0, 0, 4.0, 100), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				start(41L, "blink", "rime", 8, 0, 0, 2.0, 15), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));
		assertTrue(FormVisualClient.route(legacy, active,
				impact(42L, "detonate", "ember", 6.0), 1L, VfxDetail.FULL,
				0.0, 64.0, 0.0));

		assertEquals(2, active.activeCount());
		assertEquals(1, active.oneShotCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());

		FormVisualManager offLegacy = new FormVisualManager();
		ActiveSpellVfxManager offActive = new ActiveSpellVfxManager();
		assertFalse(FormVisualClient.route(offLegacy, offActive,
				start(50L, "zone", "ember", 0, 0, 0, 3.0, 100), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(offLegacy, offActive,
				start(51L, "blink", "ember", 4, 0, 0, 2.0, 15), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertFalse(FormVisualClient.route(offLegacy, offActive,
				impact(52L, "detonate", "ember", 6.0), 1L, VfxDetail.OFF,
				0.0, 64.0, 0.0));
		assertEquals(0, offActive.activeCount());
		assertEquals(0, offActive.oneShotCount());
		assertEquals(0, offLegacy.activeCount());
		assertEquals(0, offLegacy.oneShotCount());
	}
}

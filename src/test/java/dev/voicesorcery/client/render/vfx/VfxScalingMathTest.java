package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class VfxScalingMathTest {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	@Test
	void weightScaleMatchesSpecClampFormulaAcrossFullRange() {
		for (int weight = 0; weight <= FormVisualS2C.MAX_WEIGHT; weight++) {
			FormVisualS2C payload = new FormVisualS2C(
					1L, FormVisualS2C.Action.START, "beam", "ember", "",
					0.0, 64.0, 0.0, 0.0, 0.0, 4.0, 0.0, 0.0, 0.0,
					0, 0, 0, 1, weight, 0.0);
			float expected = Math.max(0.75f, Math.min(2.25f, 0.75f + 0.12f * weight));
			assertEquals(expected, payload.weightScale(), 1.0E-6f, "weight=" + weight);
		}
	}

	@Test
	void extentDrivesReachAndCullDistanceAcrossSmallAndLargeCasts() {
		double[] lengths = { 2.0, 20.0, 48.0, 64.0 };
		for (double length : lengths) {
			FormVisualS2C payload = new FormVisualS2C(
					2L, FormVisualS2C.Action.START, "beam", "rime", "",
					0.0, 64.0, 0.0, 0.0, 0.0, length, 0.0, 0.0, 0.0,
					6, 0, 0, 1, 3, 0.0);
			assertEquals(length, payload.visualReach(), 1.0E-9);
			assertEquals(Math.max(64.0, length + 16.0),
					ActiveSpellVfxManager.cullDistanceFor(payload.visualReach()), 1.0E-9);

			ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
			manager.accept(payload, 1L, VfxDetail.FULL);
			ActiveSpellVfxManager.ActiveVisual visual = manager.activeVisual(2L);
			assertEquals(length, visual.reach(), 1.0E-9);
			assertEquals(Math.max(64.0, length + 16.0), visual.cullDistance(), 1.0E-9);
			assertEquals(1.11f, visual.weightScale(), 1.0E-6f);
		}
		// Radius is also honored as reach for area-oriented events.
		FormVisualS2C largeRadius = new FormVisualS2C(
				3L, FormVisualS2C.Action.START, "beam", "ember", "",
				0.0, 64.0, 0.0, 0.0, 0.0, 1.0, 64.0, 0.0, 0.0,
				0, 0, 0, 1, 2, 0.0);
		assertEquals(64.0, largeRadius.visualReach(), 1.0E-9);
		assertEquals(80.0, ActiveSpellVfxManager.cullDistanceFor(largeRadius.visualReach()), 1.0E-9);
	}

	@Test
	void visualMagnitudeUsesResolvedValueAndFallsBackToLegacyFormulaAtZero() {
		FormVisualS2C resolved = new FormVisualS2C(
				4L, FormVisualS2C.Action.START, "beam", "shock", "",
				0.0, 64.0, 0.0, 0.0, 0.0, 12.0, 3.0, 0.0, 0.0,
				6, 0, 0, 5, 6, 9.75);
		assertEquals(9.75, resolved.magnitude(), 1.0E-9);

		FormVisualS2C fallback = new FormVisualS2C(
				5L, FormVisualS2C.Action.START, "beam", "shock", "",
				0.0, 64.0, 0.0, 0.0, 0.0, 12.0, 3.0, 0.0, 0.0,
				6, 0, 0, 5, 6, 0.0);
		double countScale = 1.0 + Math.min(16, 5) * 0.02;
		double expectedLegacy = Math.max(1.0, 1.0 + 3.0 * 0.35 * countScale);
		assertEquals(expectedLegacy, fallback.magnitude(), 1.0E-9);

		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		manager.accept(fallback, 1L, VfxDetail.FULL);
		assertEquals(expectedLegacy, manager.activeVisual(5L).magnitude(), 1.0E-9);
	}
}

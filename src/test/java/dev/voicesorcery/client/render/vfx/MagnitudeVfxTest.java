package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;

class MagnitudeVfxTest {
	private static FormVisualS2C detonateImpact(double x, double z, double radius) {
		return new FormVisualS2C(7L, FormVisualS2C.Action.IMPACT, "detonate", "ember", "",
				x, 64.0, z, 0, 0, 0, radius, 0, 0, 0, 0, 0, 0);
	}

	@Test
	void detonateFormIsAcceptedAndBurstParticlesSpanFullRadiusAtEveryQualitySetting() {
		for (ClientConfig.VfxDetail detail : List.of(ClientConfig.VfxDetail.FULL,
				ClientConfig.VfxDetail.REDUCED)) {
			FormVisualManager manager = new FormVisualManager();
			assertTrue(manager.accept(detonateImpact(0.0, 0.0, 20.0), 1L, detail));
			assertEquals(1, manager.oneShotCount());
			List<FormVisualManager.ParticleSpawn> particles = manager.tick(1L, detail);
			assertTrue(!particles.isEmpty());
			assertTrue(particles.size() <= FormVisualManager.maxParticlesPerTick(detail));
			double maxDistance = 0.0;
			for (FormVisualManager.ParticleSpawn spawn : particles) {
				maxDistance = Math.max(maxDistance, Math.hypot(spawn.x(), spawn.z()));
			}
			assertTrue(maxDistance >= 10.0,
					"particle sampling must visibly span the resolved 20-block extent at " + detail
							+ " (max=" + maxDistance + ")");
		}
		FormVisualManager off = new FormVisualManager();
		assertTrue(off.accept(detonateImpact(0.0, 0.0, 20.0), 1L, ClientConfig.VfxDetail.OFF));
		assertTrue(off.tick(1L, ClientConfig.VfxDetail.OFF).isEmpty());
	}

	@Test
	void serverEventCarriesExtentAndFormNameSafely() {
		FormVisualS2C payload = dev.voicesorcery.spell.FormVisualEvents.detonateImpact(
				9L, dev.voicesorcery.word.WordRegistry.EMBER, null,
				new net.minecraft.world.phys.Vec3(1, 2, 3), 20.0);
		assertEquals("detonate", payload.form());
		assertEquals(20.0, payload.radius());
		assertEquals(FormVisualS2C.Action.IMPACT, payload.action());
		assertEquals(VisualForm.DETONATE, VisualForm.fromName("detonate"));
	}
}

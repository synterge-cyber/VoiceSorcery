package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;

class MagnitudeVfxTest {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	private static FormVisualS2C detonateImpact(double x, double z, double radius) {
		return new FormVisualS2C(7L, FormVisualS2C.Action.IMPACT, "detonate", "ember", "",
				x, 64.0, z, 0, 0, 0, radius, 0, 0, 0, 0, 0, 0, 4, 8.0);
	}

	@Test
	void detonateFormIsAcceptedAndBurstParticlesSpanFullRadiusAtEveryQualitySetting() {
		for (ClientConfig.VfxDetail detail : List.of(ClientConfig.VfxDetail.FULL,
				ClientConfig.VfxDetail.REDUCED)) {
			ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
			assertTrue(manager.accept(detonateImpact(0.0, 0.0, 20.0), 1L, detail));
			assertEquals(1, manager.oneShotCount());
			List<ActiveSpellVfxManager.ParticleSpawn> particles = manager.tick(1L, detail);
			assertFalse(particles.isEmpty());
			assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
			double maxDistance = 0.0;
			for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
				maxDistance = Math.max(maxDistance, Math.hypot(spawn.x(), spawn.z()));
			}
			assertTrue(maxDistance >= 10.0,
					"particle sampling must visibly span the resolved 20-block extent at " + detail
							+ " (max=" + maxDistance + ")");
		}
		ActiveSpellVfxManager off = new ActiveSpellVfxManager();
		assertFalse(off.accept(detonateImpact(0.0, 0.0, 20.0), 1L, ClientConfig.VfxDetail.OFF));
		assertEquals(0, off.oneShotCount());
		assertTrue(off.tick(1L, ClientConfig.VfxDetail.OFF).isEmpty());
	}

	@Test
	void detonateParticlesSpanLargeRadiusAndStayWithinBudget() {
		for (ClientConfig.VfxDetail detail : List.of(ClientConfig.VfxDetail.FULL,
				ClientConfig.VfxDetail.REDUCED)) {
			ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
			assertTrue(manager.accept(detonateImpact(0.0, 0.0, 64.0), 1L, detail));
			List<ActiveSpellVfxManager.ParticleSpawn> particles = manager.tick(1L, detail);
			assertFalse(particles.isEmpty());
			assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
			double maxDistance = 0.0;
			for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
				maxDistance = Math.max(maxDistance, Math.hypot(spawn.x(), spawn.z()));
				assertTrue(Double.isFinite(spawn.x()) && Double.isFinite(spawn.y())
						&& Double.isFinite(spawn.z()));
			}
			assertTrue(maxDistance >= 30.0,
					"64-block detonate particles must span the resolved radius at " + detail
							+ " (max=" + maxDistance + ")");
		}
	}

	@Test
	void sizeZeroSixBlockDetonateBurstRuleIsPreserved() {
		FormVisualS2C payload = new FormVisualS2C(9L, FormVisualS2C.Action.IMPACT, "detonate", "ember", "",
				0.0, 64.0, 0.0, 0, 0, 0, 6.0, 0, 0, 0, 0, 0, 0, 3, 5.0);
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(payload, 1L, ClientConfig.VfxDetail.FULL));
		SpellRenderState.Snapshot snapshot = manager.extract(1L, 0.5f,
				ClientConfig.VfxDetail.FULL, 0.0, 64.0, 0.0, 1L);
		assertEquals(1, snapshot.items().size());
		SpellRenderState.Item item = snapshot.items().get(0);
		assertEquals(SpellRenderState.Kind.DETONATE, item.kind());
		assertEquals(6.0, item.radius(), 1.0E-9);
		assertEquals(6.0, DetonateGeometryBuilder.resolvedRadius(item.radius()), 1.0E-9);
		assertEquals(6.0, DetonateGeometryBuilder.resolvedRadius(0.0), 1.0E-9,
				"zero/absent detonate radius defaults to the v0.2.2 6-block size-0 burst");
		List<ActiveSpellVfxManager.ParticleSpawn> particles = manager.tick(1L, ClientConfig.VfxDetail.FULL);
		assertFalse(particles.isEmpty());
		double maxDistance = 0.0;
		for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
			maxDistance = Math.max(maxDistance, Math.hypot(spawn.x(), spawn.z()));
		}
		assertTrue(maxDistance >= 2.5 && maxDistance <= 6.5,
				"6-block detonate particles stay inside/at its resolved extent: " + maxDistance);
	}

	@Test
	void serverEventCarriesExtentWeightMagnitudeAndFormNameSafely() {
		FormVisualS2C payload = dev.voicesorcery.spell.FormVisualEvents.detonateImpact(
				9L, dev.voicesorcery.word.WordRegistry.EMBER, null,
				new net.minecraft.world.phys.Vec3(1, 2, 3), 20.0, 5, 8.25);
		assertEquals("detonate", payload.form());
		assertEquals(20.0, payload.radius());
		assertEquals(FormVisualS2C.Action.IMPACT, payload.action());
		assertEquals(5, payload.weight());
		assertEquals(8.25, payload.visualMagnitude());
		assertEquals(VisualForm.DETONATE, VisualForm.fromName("detonate"));
	}
}

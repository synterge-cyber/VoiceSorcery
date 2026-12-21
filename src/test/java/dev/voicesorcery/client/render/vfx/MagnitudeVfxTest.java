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
	void detonateFormIsAcceptedAndVoxelBurstScalesWithResolvedRadiusAtEveryQualitySetting() {
		for (ClientConfig.VfxDetail detail : List.of(ClientConfig.VfxDetail.FULL,
				ClientConfig.VfxDetail.REDUCED)) {
			ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
			assertTrue(manager.accept(detonateImpact(0.0, 0.0, 20.0), 1L, detail));
			assertEquals(1, manager.oneShotCount());
			assertTrue(manager.tick(1L, detail).isEmpty(),
					"Detonate R4 disables legacy vanilla accent particle spam at " + detail);
			assertTrue(manager.lastTickParticleCount() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));

			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			system.setDetail(detail);
			EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
			float burstRadius = ActiveSpellVfxClient.detonateBurstRadius(20.0);
			int spawned = ActiveSpellVfxClient.emitDetonateVoxels(system, 7L, 1L, ember,
					0.0, 64.0, 0.0, 20.0, 1.35, detail, 64.0);
			assertTrue(spawned > 0);
			long bursts = system.sprites().stream()
					.filter(sprite -> sprite.sheet == SpellVoxelParticleSystem.Sheet.BURST)
					.count();
			assertEquals(1L, bursts, "exactly ONE hero BURST puff per Detonate");
			assertEquals(detail == ClientConfig.VfxDetail.FULL ? 1L : 0L,
					system.sprites().stream()
							.filter(sprite -> sprite.sheet == SpellVoxelParticleSystem.Sheet.SPARK)
							.count(), "SPARK flash pop is FULL-only");
			assertEquals(ActiveSpellVfxClient.detonateBurstVoxelCount(burstRadius, detail),
					system.voxelCount(), "100%-density debris budget at " + detail);
			float sizeFactor = ActiveSpellVfxClient.detonateSizeFactor(1.35);
			SpellVoxelParticleSystem.FlipbookSprite puff = system.sprites().stream()
					.filter(sprite -> sprite.sheet == SpellVoxelParticleSystem.Sheet.BURST)
					.findFirst().orElseThrow();
			assertEquals(burstRadius * 0.95f * sizeFactor, puff.startScale, 1.0E-4f);
			assertEquals(burstRadius * 2.15f * sizeFactor, puff.endScale, 1.0E-4f);
			assertEquals(0.58f, puff.lifetimeSec, 1.0E-6f);
			assertTrue(puff.additive && puff.dissolveTail);
			assertEquals(64.0 + Math.max(0.25, burstRadius * 0.18), puff.y, 1.0E-4);

			// Simulate a short window: debris spreads across a large share of the blast.
			for (int tick = 0; tick < 8; tick++) {
				system.tick(0.05f, detail);
			}
			double maxDistance = 0.0;
			for (SpellVoxelParticleSystem.VoxelParticle particle : system.voxels()) {
				maxDistance = Math.max(maxDistance,
						Math.sqrt(particle.x * particle.x
								+ (particle.y - 64.0) * (particle.y - 64.0)
								+ particle.z * particle.z));
			}
			assertTrue(maxDistance >= burstRadius * 0.55,
					"20-block detonate debris must span the resolved radius at " + detail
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
			assertTrue(manager.tick(1L, detail).isEmpty());
			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			system.setDetail(detail);
			EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
			float burstRadius = ActiveSpellVfxClient.detonateBurstRadius(64.0);
			ActiveSpellVfxClient.emitDetonateVoxels(system, 8L, 1L, ember,
					0.0, 64.0, 0.0, 64.0, 1.0, detail, 80.0);
			assertTrue(system.voxelCount() > 0);
			assertTrue(system.voxelCount() <= SpellVoxelParticleSystem.maxVoxels(detail));
			assertTrue(system.voxelCount()
					== ActiveSpellVfxClient.detonateBurstVoxelCount(burstRadius, detail));
			for (SpellVoxelParticleSystem.VoxelParticle particle : system.voxels()) {
				assertTrue(Double.isFinite(particle.x) && Double.isFinite(particle.y)
						&& Double.isFinite(particle.z));
				assertTrue(particle.baseScale <= 0.1801f,
						"huge detonations never spawn 0.28-block bricks");
			}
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
		assertTrue(manager.tick(1L, ClientConfig.VfxDetail.FULL).isEmpty(),
				"Detonate R4 disables legacy vanilla particle spam");
		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		system.setDetail(ClientConfig.VfxDetail.FULL);
		ActiveSpellVfxClient.emitDetonateVoxels(system, 9L, 1L,
				EffectVfxRegistry.resolvePath("ember"), 0.0, 64.0, 0.0,
				6.0, 1.0, ClientConfig.VfxDetail.FULL, 64.0);
		assertEquals(2, system.spriteCount(), "one hero BURST + one FULL-only SPARK pop");
		assertEquals(1L, system.sprites().stream()
				.filter(sprite -> sprite.sheet == SpellVoxelParticleSystem.Sheet.BURST)
				.count());
		assertEquals(ActiveSpellVfxClient.detonateBurstVoxelCount(6.0f, ClientConfig.VfxDetail.FULL),
				system.voxelCount());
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

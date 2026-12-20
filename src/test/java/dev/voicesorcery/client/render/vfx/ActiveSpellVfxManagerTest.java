package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

import net.minecraft.resources.Identifier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ActiveSpellVfxManagerTest {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	private static FormVisualS2C beam(long id, String effect, double x, double y, double z,
			double dx, double dy, double dz, int weight, double magnitude, int durationTicks) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, "beam", effect, "",
				x, y, z, dx, dy, dz, 0.0, 0.0, 0.0, durationTicks, 0, 0, 1, weight, magnitude);
	}

	private static FormVisualS2C chain(long id, String effect, double x, double y, double z,
			double dx, double dy, double dz, int weight, double magnitude) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, "chain", effect, "",
				x, y, z, dx, dy, dz, 0.0, 0.0, 0.0, 0, 0, 0, 1, weight, magnitude);
	}

	private static FormVisualS2C impact(long id, String form, String effect,
			double x, double y, double z, double radius, int weight, double magnitude) {
		return new FormVisualS2C(id, FormVisualS2C.Action.IMPACT, form, effect, "",
				x, y, z, 0.0, 0.0, 0.0, radius, 0.0, 0.0, 0, 0, 0, 0, weight, magnitude);
	}

	@Test
	void ownsMigratedBeamChainAndBatchAForms() {
		assertTrue(ActiveSpellVfxManager.ownsForm("beam"));
		assertTrue(ActiveSpellVfxManager.ownsForm("chain"));
		assertTrue(ActiveSpellVfxManager.ownsForm("flick"));
		assertTrue(ActiveSpellVfxManager.ownsForm("cone"));
		assertTrue(ActiveSpellVfxManager.ownsForm("split"));
		assertTrue(ActiveSpellVfxManager.ownsForm("pierce"));
		assertTrue(ActiveSpellVfxManager.ownsForm("zone"));
		assertTrue(ActiveSpellVfxManager.ownsForm("blink"));
		assertTrue(ActiveSpellVfxManager.ownsForm("detonate"));
		assertTrue(ActiveSpellVfxManager.ownsForm("voicesorcery:beam"));
		assertFalse(ActiveSpellVfxManager.ownsForm("sigil"));
		assertFalse(ActiveSpellVfxManager.ownsForm("skyfall"));
		assertFalse(ActiveSpellVfxManager.ownsForm("ward"));
		assertFalse(ActiveSpellVfxManager.ownsForm("aura"));
		assertFalse(ActiveSpellVfxManager.ownsForm(null));
		assertTrue(ActiveSpellVfxClient.ownsForm("beam"));
		assertTrue(ActiveSpellVfxClient.ownsForm("voicesorcery:chain"));
		assertTrue(ActiveSpellVfxClient.ownsForm("flick"));
		assertTrue(ActiveSpellVfxClient.ownsForm("cone"));
		assertTrue(ActiveSpellVfxClient.ownsForm("split"));
		assertTrue(ActiveSpellVfxClient.ownsForm("pierce"));
		assertTrue(ActiveSpellVfxClient.ownsForm("zone"));
		assertTrue(ActiveSpellVfxClient.ownsForm("blink"));
		assertTrue(ActiveSpellVfxClient.ownsForm("detonate"));
		assertFalse(ActiveSpellVfxClient.ownsForm("sigil"));
		assertFalse(ActiveSpellVfxClient.ownsForm("skyfall"));

		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		FormVisualS2C cone = new FormVisualS2C(1L, FormVisualS2C.Action.START, "cone", "ember", "",
				0, 64, 0, 0, 0, 1, 4, 30, 0, 6, 0, 0, 1, 2, 1.0);
		assertTrue(manager.accept(cone, 1L, VfxDetail.FULL));
		assertEquals(1, manager.activeCount());
		assertNotNull(manager.activeVisual(1L));
		assertEquals(30.0, manager.activeVisual(1L).halfAngle(), 1.0E-9);
	}

	@Test
	void beamAndChainDurationsUseDefaultsUnlessLongerPayloadProvided() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(beam(10L, "ember", 0, 64, 0, 12, 0, 0, 2, 1.0, 6), 1L, VfxDetail.FULL));
		assertEquals(ActiveSpellVfxManager.BEAM_DEFAULT_DURATION_TICKS,
				manager.activeVisual(10L).durationTicks());

		assertTrue(manager.accept(beam(11L, "ember", 0, 64, 0, 12, 0, 0, 2, 1.0, 40), 1L, VfxDetail.FULL));
		assertEquals(40, manager.activeVisual(11L).durationTicks());

		assertTrue(manager.accept(chain(12L, "shock", 0, 64, 0, 5, 0, 0, 2, 1.0), 1L, VfxDetail.FULL));
		assertEquals(ActiveSpellVfxManager.CHAIN_DEFAULT_DURATION_TICKS,
				manager.activeVisual(12L).durationTicks());

	}

	@Test
	void weightScaleClampsAndCullDistanceScalesWithExtent() {
		assertEquals(0.75f, new FormVisualS2C(1L, FormVisualS2C.Action.START, "beam", "ember", "",
				0, 64, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0.0).weightScale(), 1.0E-6f);
		assertEquals(2.25f, new FormVisualS2C(1L, FormVisualS2C.Action.START, "beam", "ember", "",
				0, 64, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 64, 0.0).weightScale(), 1.0E-6f);
		assertEquals(64.0, ActiveSpellVfxManager.cullDistanceFor(10.0), 1.0E-6);
		assertEquals(80.0, ActiveSpellVfxManager.cullDistanceFor(64.0), 1.0E-6);
		assertEquals(64.0, ActiveSpellVfxManager.cullDistanceFor(48.0), 1.0E-6);

		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		manager.accept(beam(20L, "ember", 0, 64, 0, 20, 0, 0, 2, 1.0, 0), 1L, VfxDetail.FULL);
		ActiveSpellVfxManager.ActiveVisual visual = manager.activeVisual(20L);
		assertNotNull(visual);
		assertEquals(20.0, visual.reach(), 1.0E-6);
		assertEquals(64.0, visual.cullDistance(), 1.0E-6);

		manager.accept(beam(21L, "ember", 0, 64, 0, 64, 0, 0, 2, 1.0, 0), 1L, VfxDetail.FULL);
		assertEquals(80.0, manager.activeVisual(21L).cullDistance(), 1.0E-6);
	}

	@Test
	void activeAndOneShotCapsEvictFarthestAndOldest() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		for (int i = 1; i <= ActiveSpellVfxManager.MAX_ACTIVE_VISUALS + 8; i++) {
			double distance = i;
			manager.accept(beam(i, "ember", distance, 64, 0, 10, 0, 0, 2, 1.0, 0),
					1L, VfxDetail.FULL, 0.0, 64.0, 0.0);
		}
		assertEquals(ActiveSpellVfxManager.MAX_ACTIVE_VISUALS, manager.activeCount());
		// The 8 farthest beams (distances 65..72) are evicted; nearest survives.
		assertNotNull(manager.activeVisual(1L));
		assertNotNull(manager.activeVisual(64L));
		assertNull(manager.activeVisual(72L));

		for (int i = 1; i <= ActiveSpellVfxManager.MAX_ONE_SHOTS + 12; i++) {
			manager.accept(impact(1000L + i, "beam", "ember", i, 64, 0, 0.5, 2, 1.0),
					2L, VfxDetail.FULL);
		}
		assertEquals(ActiveSpellVfxManager.MAX_ONE_SHOTS, manager.oneShotCount());
		assertTrue(manager.oneShots().stream()
				.anyMatch(shot -> shot.visualId() == 1000L + ActiveSpellVfxManager.MAX_ONE_SHOTS + 12));
		assertFalse(manager.oneShots().stream().anyMatch(shot -> shot.visualId() == 1001L));
	}

	@Test
	void detailTiersAndParticleBudgetsAreRespected() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertFalse(manager.accept(beam(1L, "ember", 0, 64, 0, 12, 0, 0, 2, 1.0, 0),
				1L, VfxDetail.OFF));
		assertEquals(0, manager.activeCount());
		assertEquals(0, ActiveSpellVfxManager.maxParticlesPerTick(VfxDetail.OFF));

		ActiveSpellVfxManager full = new ActiveSpellVfxManager();
		for (int i = 1; i <= 20; i++) {
			full.accept(beam(i, "ember", i, 64, 0, 12, 0, 0, 2, 1.0, 0), 1L, VfxDetail.FULL);
		}
		List<ActiveSpellVfxManager.ParticleSpawn> fullParticles = full.tick(1L, VfxDetail.FULL);
		assertTrue(fullParticles.size() <= ActiveSpellVfxManager.MAX_PARTICLES_PER_TICK_FULL);
		assertTrue(fullParticles.size() > ActiveSpellVfxManager.MAX_PARTICLES_PER_TICK_REDUCED);

		ActiveSpellVfxManager reduced = new ActiveSpellVfxManager();
		for (int i = 1; i <= 20; i++) {
			reduced.accept(beam(i, "ember", i, 64, 0, 12, 0, 0, 2, 1.0, 0), 1L, VfxDetail.REDUCED);
		}
		List<ActiveSpellVfxManager.ParticleSpawn> reducedParticles = reduced.tick(1L, VfxDetail.REDUCED);
		assertTrue(reducedParticles.size() <= ActiveSpellVfxManager.MAX_PARTICLES_PER_TICK_REDUCED);
		assertTrue(reduced.tick(1L, VfxDetail.OFF).isEmpty());
	}

	@Test
	void beamParticlesSampleFullLengthAndUseAmbientAndImpactIds() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		manager.accept(beam(5L, "ember", 0, 64, 0, 20, 0, 0, 2, 1.0, 0), 1L, VfxDetail.FULL);
		List<ActiveSpellVfxManager.ParticleSpawn> particles = manager.tick(1L, VfxDetail.FULL);
		assertFalse(particles.isEmpty());
		double minX = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE;
		Set<Identifier> ids = new HashSet<>();
		for (ActiveSpellVfxManager.ParticleSpawn particle : particles) {
			minX = Math.min(minX, particle.x());
			maxX = Math.max(maxX, particle.x());
			ids.add(particle.particleId());
		}
		assertTrue(maxX - minX >= 14.0, "beam particles must span the full resolved length: " + (maxX - minX));
		assertTrue(ids.contains(EffectVfxRegistry.resolvePath("ember").ambientParticle()));
		assertTrue(ids.contains(EffectVfxRegistry.resolvePath("ember").impactParticle()));
		assertTrue(particles.size() <= ActiveSpellVfxManager.MAX_PARTICLES_PER_VISUAL_FULL);
	}

	@Test
	void extractionSnapshotIsImmutableAndCullAware() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		manager.accept(chain(30L, "rime", 0, 64, 0, 6, 2, 0, 3, 1.5), 10L, VfxDetail.FULL);
		SpellRenderState.Snapshot near = manager.extract(12L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 200L);
		assertEquals(1, near.items().size());
		SpellRenderState.Item item = near.items().get(0);
		assertEquals(SpellRenderState.Kind.CHAIN, item.kind());
		assertEquals(2.5f, item.ageTicks(), 1.0E-5f);
		assertEquals(0.125f, item.ageSeconds(), 1.0E-5f);
		assertEquals(3, item.weight());
		assertEquals(1.5, item.magnitude(), 1.0E-6);

		// Culling beyond max(64, reach + 16) omits the item.
		SpellRenderState.Snapshot far = manager.extract(12L, 0.5f, VfxDetail.FULL, 500.0, 64.0, 0.0, 200L);
		assertTrue(far.isEmpty());

		// Old snapshot is unaffected by clearing the manager.
		List<SpellRenderState.Item> snapshotItems = near.items();
		manager.clear();
		assertEquals(1, snapshotItems.size());
		assertEquals(0, manager.activeCount());
		assertTrue(manager.extract(12L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 200L).isEmpty());
	}

	@Test
	void lifecycleCleanupHandlesDisconnectWorldDimensionChangeAndClientStop() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		Object worldA = new Object();
		Object worldB = new Object();
		// Establish initial tracking; transitions clear state accumulated since.
		assertTrue(manager.onWorldOrDimensionChange(worldA, "overworld"));
		acceptBeamAndImpact(manager, 10L);
		assertFalse(manager.onWorldOrDimensionChange(worldA, "overworld"));
		assertEquals(1, manager.activeCount());
		assertEquals(1, manager.oneShotCount());

		assertTrue(manager.onWorldOrDimensionChange(worldA, "the_nether"));
		assertCleared(manager);

		acceptBeamAndImpact(manager, 20L);
		assertTrue(manager.onWorldOrDimensionChange(worldB, "the_nether"));
		assertCleared(manager);

		acceptBeamAndImpact(manager, 30L);
		manager.onDisconnect();
		assertCleared(manager);

		acceptBeamAndImpact(manager, 40L);
		manager.onClientStop();
		assertCleared(manager);

		// A fresh world observation after disconnect is treated as a new session.
		acceptBeamAndImpact(manager, 50L);
		assertTrue(manager.onWorldOrDimensionChange(new Object(), "overworld"));
		assertCleared(manager);
	}

	@Test
	void offDetailProducesNoParticlesOrRenderItemsEvenWithExistingVisuals() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertFalse(manager.accept(beam(1L, "ember", 0, 64, 0, 12, 0, 0, 2, 1.0, 0),
				1L, VfxDetail.OFF));
		assertEquals(0, manager.activeCount());
		assertEquals(0, manager.oneShotCount());
		assertTrue(manager.extract(1L, 0.5f, VfxDetail.OFF, 0.0, 64.0, 0.0, 1L).isEmpty());

		assertTrue(manager.accept(beam(2L, "ember", 0, 64, 0, 12, 0, 0, 2, 1.0, 0),
				1L, VfxDetail.FULL));
		assertTrue(manager.accept(impact(3L, "beam", "ember", 0, 64, 0, 2.0, 2, 1.0),
				1L, VfxDetail.FULL));
		SpellRenderState.Snapshot full = manager.extract(2L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 2L);
		assertFalse(full.isEmpty());
		assertTrue(manager.extract(2L, 0.5f, VfxDetail.OFF, 0.0, 64.0, 0.0, 2L).isEmpty());
		assertTrue(manager.tick(2L, VfxDetail.OFF).isEmpty());
		assertEquals(0L, manager.lastTickParticleCount());
		assertEquals(1, manager.activeCount());
		assertEquals(1, manager.oneShotCount());
	}

	@Test
	void activeCapWithoutViewerEvictsOldestVisual() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		for (int i = 1; i <= ActiveSpellVfxManager.MAX_ACTIVE_VISUALS + 4; i++) {
			assertTrue(manager.accept(beam(i, "ember", i, 64, 0, 10, 0, 0, 2, 1.0, 0),
					1L, VfxDetail.FULL));
		}
		assertEquals(ActiveSpellVfxManager.MAX_ACTIVE_VISUALS, manager.activeCount());
		assertNull(manager.activeVisual(1L));
		assertNull(manager.activeVisual(4L));
		assertNotNull(manager.activeVisual(5L));
		assertNotNull(manager.activeVisual(ActiveSpellVfxManager.MAX_ACTIVE_VISUALS + 4));
	}

	private static void acceptBeamAndImpact(ActiveSpellVfxManager manager, long id) {
		assertTrue(manager.accept(beam(id, "rime", 0, 64, 0, 8, 0, 0, 2, 1.0, 0),
				5L, VfxDetail.FULL));
		assertTrue(manager.accept(impact(id + 100L, "beam", "rime", 0, 64, 0, 2.0, 2, 1.0),
				5L, VfxDetail.FULL));
	}

	private static void assertCleared(ActiveSpellVfxManager manager) {
		assertEquals(0, manager.activeCount());
		assertEquals(0, manager.oneShotCount());
		assertTrue(manager.extract(5L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 5L).isEmpty());
	}

	@Test
	void expiredVisualsAreRemovedAndTimelineClears() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		manager.accept(chain(40L, "shock", 0, 64, 0, 4, 0, 0, 2, 1.0), 10L, VfxDetail.FULL);
		assertEquals(1, manager.activeCount());
		manager.tick(16L, VfxDetail.FULL);
		assertEquals(1, manager.activeCount());
		manager.tick(17L, VfxDetail.FULL);
		assertEquals(0, manager.activeCount());
		manager.accept(beam(41L, "ember", 0, 64, 0, 8, 0, 0, 2, 1.0, 0), 20L, VfxDetail.FULL);
		manager.clear();
		assertEquals(0, manager.activeCount());
		assertEquals(0, manager.oneShotCount());
		assertEquals(0L, manager.currentTick());
	}
}

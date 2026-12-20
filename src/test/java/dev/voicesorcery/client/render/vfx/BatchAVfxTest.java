package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pure-Java Session 8 Batch A scaling, lifecycle, particle and isolation guards. */
class BatchAVfxTest {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	private static FormVisualS2C start(long id, String form, String effect, double x, double y, double z,
			double dx, double dy, double dz, double radius, double halfAngle, int durationTicks,
			int count, int weight, double magnitude) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, form, effect, "",
				x, y, z, dx, dy, dz, radius, halfAngle, 0.0, durationTicks, 0, 0, count,
				weight, magnitude);
	}

	private static FormVisualS2C impact(long id, String form, String effect, double x, double y, double z,
			double radius, int count, int weight, double magnitude) {
		return new FormVisualS2C(id, FormVisualS2C.Action.IMPACT, form, effect, "",
				x, y, z, 0, 0, 0, radius, 0, 0, 0, 0, 0, count, weight, magnitude);
	}

	@Test
	void flickExtentAndWeightScaleOrbTrailAndImpactRing() {
		assertTrue(FlickGeometryBuilder.orbRadius(20.0, 1.0f)
				> FlickGeometryBuilder.orbRadius(2.0, 1.0f));
		assertTrue(FlickGeometryBuilder.orbRadius(4.0, 2.25f)
				> FlickGeometryBuilder.orbRadius(4.0, 0.75f));
		assertTrue(FlickGeometryBuilder.trailLength(20.0, 1.0f)
				> FlickGeometryBuilder.trailLength(2.0, 1.0f));
		assertTrue(FlickGeometryBuilder.trailLength(4.0, 2.25f)
				> FlickGeometryBuilder.trailLength(4.0, 0.75f));
		assertTrue(FlickGeometryBuilder.impactRingRadius(20.0, 1.0f, 0.8f)
				> FlickGeometryBuilder.impactRingRadius(2.0, 1.0f, 0.8f));
		assertTrue(FlickGeometryBuilder.impactRingBandWidth(20.0, 1.5f)
				> FlickGeometryBuilder.impactRingBandWidth(2.0, 1.5f));
	}

	@Test
	void coneExtentApertureWallThicknessAndLifecyclePhasesScaleSmoothly() {
		double narrow = ConeGeometryBuilder.apertureRadius(8.0, 30.0);
		double wide = ConeGeometryBuilder.apertureRadius(8.0, 50.0);
		double longCone = ConeGeometryBuilder.apertureRadius(20.0, 30.0);
		assertTrue(wide > narrow);
		assertTrue(longCone > narrow);
		assertTrue(ConeGeometryBuilder.wallThickness(20.0, 1.0f)
				> ConeGeometryBuilder.wallThickness(2.0, 1.0f));
		assertTrue(ConeGeometryBuilder.wallThickness(6.0, 2.25f)
				> ConeGeometryBuilder.wallThickness(6.0, 0.75f));

		// Snap-In sweeps rapidly forward, Sustain holds full range, Dissolve fades.
		assertTrue(ConeGeometryBuilder.lipSweepPosition(0.0f)
				< ConeGeometryBuilder.lipSweepPosition(0.08f));
		assertEquals(1.0f, ConeGeometryBuilder.lipSweepPosition(0.40f), 1.0E-6f);
		assertTrue(ConeGeometryBuilder.lifecycleDissolve(0.50f) == 0.0f);
		assertTrue(ConeGeometryBuilder.lifecycleDissolve(0.95f) > 0.5f);
		// Dissolve erodes from origin outward: apex gone before far rim.
		assertEquals(0.0f, ConeGeometryBuilder.originErosion(0.05f, 0.5f), 1.0E-6f);
		assertTrue(ConeGeometryBuilder.originErosion(0.90f, 0.5f) > 0.0f);
	}

	@Test
	void splitAndPierceGeometryScaleWithExtentAndWeight() {
		assertTrue(SplitGeometryBuilder.branchLength(20.0) > SplitGeometryBuilder.branchLength(2.0));
		assertTrue(SplitGeometryBuilder.branchOrbRadius(2.0, 2.25f)
				> SplitGeometryBuilder.branchOrbRadius(2.0, 0.75f));
		assertTrue(SplitGeometryBuilder.branchWakeHalfWidth(20.0, 1.0f)
				> SplitGeometryBuilder.branchWakeHalfWidth(2.0, 1.0f));
		assertTrue(SplitGeometryBuilder.divergenceRingRadius(20.0, 1.0f, 0.2f)
				> SplitGeometryBuilder.divergenceRingRadius(2.0, 1.0f, 0.2f));
		assertTrue(SplitGeometryBuilder.divergenceRingThickness(2.25f)
				> SplitGeometryBuilder.divergenceRingThickness(0.75f));

		for (int ring = 0; ring < PierceGeometryBuilder.RING_COUNT; ring++) {
			assertTrue(PierceGeometryBuilder.ringRadius(20.0, 1.0f, ring)
					> PierceGeometryBuilder.ringRadius(2.0, 1.0f, ring));
		}
		assertTrue(PierceGeometryBuilder.ringRadius(8.0, 2.25f, 2)
				> PierceGeometryBuilder.ringRadius(8.0, 0.75f, 2));
		assertTrue(PierceGeometryBuilder.ringBandWidth(8.0, 2.25f)
				> PierceGeometryBuilder.ringBandWidth(8.0, 0.75f));
		assertTrue(PierceGeometryBuilder.lanceLength(20.0, 1.0f)
				> PierceGeometryBuilder.lanceLength(2.0, 1.0f));
		assertTrue(PierceGeometryBuilder.lanceHalfWidth(8.0, 2.25f)
				> PierceGeometryBuilder.lanceHalfWidth(8.0, 0.75f));
	}

	@Test
	void newFormsCarryResolvedEnvelopeAndSubTickAnimationIntoSnapshots() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(start(1L, "flick", "ember", 0, 64, 0,
				0, 0, 12, 4, 0, 16, 1, 5, 9.5), 10L, VfxDetail.FULL));
		assertTrue(manager.accept(start(2L, "cone", "rime", 0, 64, 0,
				0, 0, 1, 8, 40, 6, 0, 4, 12.0), 10L, VfxDetail.FULL));
		assertTrue(manager.accept(start(3L, "split", "shock", 0, 64, 8,
				0, 0, 1, 6, 25, 10, 2, 3, 6.0), 10L, VfxDetail.FULL));
		assertTrue(manager.accept(start(4L, "pierce", "rend", 0, 64, 4,
				0, 0, 1, 3, 0, 6, 1, 2, 5.0), 10L, VfxDetail.FULL));

		ActiveSpellVfxManager.ActiveVisual cone = manager.activeVisual(2L);
		assertNotNull(cone);
		assertEquals(8.0, cone.length(), 1.0E-9);
		assertEquals(8.0, cone.radius(), 1.0E-9);
		assertEquals(40.0, cone.halfAngle(), 1.0E-9);
		assertEquals(ActiveSpellVfxManager.CONE_DEFAULT_DURATION_TICKS >= 6
				? ActiveSpellVfxManager.CONE_DEFAULT_DURATION_TICKS : 6, cone.durationTicks());
		assertEquals(5, manager.activeVisual(1L).weight());
		assertEquals(1.35f, manager.activeVisual(1L).weightScale(), 1.0E-6f);

		SpellRenderState.Snapshot snapshot = manager.extract(12L, 0.25f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 100L);
		assertEquals(4, snapshot.items().size());
		SpellRenderState.Item flick = find(snapshot, SpellRenderState.Kind.FLICK);
		SpellRenderState.Item coneItem = find(snapshot, SpellRenderState.Kind.CONE);
		SpellRenderState.Item split = find(snapshot, SpellRenderState.Kind.SPLIT);
		SpellRenderState.Item pierce = find(snapshot, SpellRenderState.Kind.PIERCE);
		assertEquals(2.25f, flick.ageTicks(), 1.0E-5f);
		assertEquals(2.25f / 20.0f, flick.ageSeconds(), 1.0E-5f);
		assertEquals(12.0, flick.length(), 1.0E-9);
		assertEquals(40.0, coneItem.halfAngle(), 1.0E-9);
		assertEquals(8.0, coneItem.length(), 1.0E-9);
		assertEquals(2, split.count());
		assertEquals(6.0, split.length(), 1.0E-9);
		assertEquals(3.0, pierce.length(), 1.0E-9);
	}

	@Test
	void coneParticlesSampleFullResolvedVolumeAtFullAndReducedButNotOff() {
		for (VfxDetail detail : List.of(VfxDetail.FULL, VfxDetail.REDUCED)) {
			ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
			assertTrue(manager.accept(start(9L, "cone", "gale", 0, 64, 0,
					0, 0, 1, 12, 30, 0, 0, 3, 4.0), 1L, detail));
			double maxAxial = 0.0;
			double maxRadial = 0.0;
			for (long tick = 1L; tick <= 12L; tick++) {
				List<ActiveSpellVfxManager.ParticleSpawn> particles =
						manager.tick(tick, detail);
				assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
				for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
					double axial = spawn.z();
					double radial = Math.hypot(spawn.x(), spawn.y() - 64.0);
					maxAxial = Math.max(maxAxial, axial);
					maxRadial = Math.max(maxRadial, radial);
					assertTrue(Double.isFinite(spawn.x()) && Double.isFinite(spawn.y())
							&& Double.isFinite(spawn.z()));
				}
			}
			assertTrue(maxAxial >= 7.0, "cone particles must reach near resolved range: " + maxAxial);
			assertTrue(maxRadial >= 1.0, "cone particles must fill radial volume: " + maxRadial);
		}
		ActiveSpellVfxManager off = new ActiveSpellVfxManager();
		assertFalse(off.accept(start(10L, "cone", "gale", 0, 64, 0,
				0, 0, 1, 12, 30, 0, 0, 3, 4.0), 1L, VfxDetail.OFF));
		assertTrue(off.tick(1L, VfxDetail.OFF).isEmpty());
	}

	@Test
	void flickImpactParticlesSpanResolvedBurstRadiusAtFullAndReduced() {
		for (VfxDetail detail : List.of(VfxDetail.FULL, VfxDetail.REDUCED)) {
			ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
			assertTrue(manager.accept(impact(20L, "flick", "ember", 0, 64, 0,
					20.0, 4, 2, 8.0), 1L, detail));
			List<ActiveSpellVfxManager.ParticleSpawn> particles = manager.tick(1L, detail);
			assertFalse(particles.isEmpty());
			assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
			double maxDistance = 0.0;
			for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
				maxDistance = Math.max(maxDistance, Math.hypot(spawn.x(), spawn.z()));
			}
			assertTrue(maxDistance >= 10.0,
					"flick impact particles must span resolved 20-block burst at " + detail
							+ " (max=" + maxDistance + ")");
		}
		ActiveSpellVfxManager off = new ActiveSpellVfxManager();
		assertFalse(off.accept(impact(21L, "flick", "ember", 0, 64, 0,
				20.0, 4, 2, 8.0), 1L, VfxDetail.OFF));
		assertEquals(0, off.oneShotCount());
		assertTrue(off.tick(1L, VfxDetail.OFF).isEmpty());
	}

	@Test
	void newFormsParticlesAreBoundedAndFiniteAndExpiredCleanly() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		manager.accept(start(30L, "flick", "ember", 0, 64, 0,
				0, 0, 30, 3, 0, 20, 1, 3, 5.0), 1L, VfxDetail.FULL);
		manager.accept(start(31L, "split", "ember", 0, 64, 0,
				0, 0, 1, 5, 25, 12, 2, 3, 5.0), 1L, VfxDetail.FULL);
		manager.accept(start(32L, "pierce", "ember", 0, 64, 0,
				0, 0, 1, 4, 0, 10, 1, 3, 5.0), 1L, VfxDetail.FULL);
		List<ActiveSpellVfxManager.ParticleSpawn> all = new ArrayList<>();
		for (long tick = 1L; tick <= 6L; tick++) {
			List<ActiveSpellVfxManager.ParticleSpawn> spawns = manager.tick(tick, VfxDetail.FULL);
			assertTrue(spawns.size() <= ActiveSpellVfxManager.MAX_PARTICLES_PER_TICK_FULL);
			for (ActiveSpellVfxManager.ParticleSpawn spawn : spawns) {
				assertTrue(Double.isFinite(spawn.x()) && Double.isFinite(spawn.y())
						&& Double.isFinite(spawn.z()) && spawn.particleId() != null);
				all.add(spawn);
			}
		}
		assertFalse(all.isEmpty());
		manager.tick(40L, VfxDetail.FULL);
		assertEquals(0, manager.activeCount());
		assertEquals(0, manager.oneShotCount());
	}

	@Test
	void batchALifecycleClearsOnWorldDimensionDisconnectAndStop() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		Object world = new Object();
		assertTrue(manager.onWorldOrDimensionChange(world, "overworld"));
		acceptBatchA(manager, 100L);
		assertFalse(manager.onWorldOrDimensionChange(world, "overworld"));
		assertEquals(4, manager.activeCount());
		assertEquals(1, manager.oneShotCount());

		assertTrue(manager.onWorldOrDimensionChange(world, "the_nether"));
		assertCleared(manager);

		acceptBatchA(manager, 200L);
		assertTrue(manager.onWorldOrDimensionChange(new Object(), "the_nether"));
		assertCleared(manager);

		acceptBatchA(manager, 300L);
		manager.onDisconnect();
		assertCleared(manager);

		acceptBatchA(manager, 400L);
		manager.onClientStop();
		assertCleared(manager);
	}

	@Test
	void singleDispatchAndCueMigrationGuardsPreventLegacyDoubleRender() throws Exception {
		for (String form : List.of("flick", "cone", "split", "pierce")) {
			assertTrue(ActiveSpellVfxManager.ownsForm(form));
			assertTrue(ActiveSpellVfxClient.ownsForm(form));
		}
		String managerSource = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxManager.java"));
		assertFalse(managerSource.contains("net.minecraft.client.render"),
				"ActiveSpellVfxManager must stay pure Java with no render imports");
		assertFalse(managerSource.contains("ServerPlayer") || managerSource.contains("ServerLevel"),
				"VFX manager must never reference server gameplay classes");

		String trails = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/ParticleTrails.java"));
		assertFalse(trails.contains("flickTrail"));
		assertFalse(trails.contains("ring(level, ParticleTypes.ENCHANT, center, 4"),
				"flick_cast legacy particle ring must be migrated");
		assertFalse(trails.contains("ring(level, ParticleTypes.SMALL_GUST, center, 8"),
				"cone_cast legacy particle ring must be migrated");
		assertFalse(trails.contains("ring(level, ParticleTypes.END_ROD, center, 6"),
				"beam_cast legacy particle ring must be migrated");
		// Audio hooks remain intact.
		assertTrue(trails.contains("ModSounds.FLICK_CAST"));
		assertTrue(trails.contains("ModSounds.GALE_BURST"));
		assertTrue(trails.contains("impactSound(effect)"));
		String projectileRenderer = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/ProjectileRenderer.java"));
		assertFalse(projectileRenderer.contains("ParticleTrails.flickTrail"));
	}

	private static void acceptBatchA(ActiveSpellVfxManager manager, long id) {
		assertTrue(manager.accept(start(id, "flick", "ember", 0, 64, 0,
				0, 0, 12, 4, 0, 16, 1, 2, 1.0), 5L, VfxDetail.FULL));
		assertTrue(manager.accept(start(id + 1, "cone", "rime", 0, 64, 0,
				0, 0, 1, 8, 35, 0, 0, 2, 1.0), 5L, VfxDetail.FULL));
		assertTrue(manager.accept(start(id + 2, "split", "shock", 0, 64, 0,
				0, 0, 1, 4, 25, 12, 2, 2, 1.0), 5L, VfxDetail.FULL));
		assertTrue(manager.accept(start(id + 3, "pierce", "rend", 0, 64, 0,
				0, 0, 1, 3, 0, 8, 1, 2, 1.0), 5L, VfxDetail.FULL));
		assertTrue(manager.accept(impact(id + 4, "flick", "ember", 0, 64, 0,
				4.0, 1, 2, 1.0), 5L, VfxDetail.FULL));
	}

	private static void assertCleared(ActiveSpellVfxManager manager) {
		assertEquals(0, manager.activeCount());
		assertEquals(0, manager.oneShotCount());
		assertTrue(manager.extract(10L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 10L).isEmpty());
	}

	private static SpellRenderState.Item find(SpellRenderState.Snapshot snapshot,
			SpellRenderState.Kind kind) {
		return snapshot.items().stream().filter(item -> item.kind() == kind).findFirst()
				.orElseThrow(() -> new AssertionError("Missing snapshot item " + kind));
	}
}

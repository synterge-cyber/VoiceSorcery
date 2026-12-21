package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pure-Java Session 9 Batch B scaling, lifecycle, particle and isolation guards. */
class BatchBVfxTest {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
		FormVisualEvents.resetVisualIds();
		FormVisualEvents.resetDiagnostics();
	}

	private static FormVisualS2C start(long id, String form, String effect, double x, double y, double z,
			double dx, double dy, double dz, double radius, int durationTicks, int count, int weight,
			double magnitude) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, form, effect, "",
				x, y, z, dx, dy, dz, radius, 0.0, 0.0, durationTicks, 0, 0, count, weight, magnitude);
	}

	private static FormVisualS2C action(long id, FormVisualS2C.Action action, String form, String effect,
			double x, double y, double z, double radius, int count, int weight, double magnitude) {
		return new FormVisualS2C(id, action, form, effect, "",
				x, y, z, 0, 0, 0, radius, 0.0, 0.0, 0, 0, 0, count, weight, magnitude);
	}

	@Test
	void zoneScalesRadiusSegmentsWallHeightAndLifecycleSmoothly() {
		assertEquals(3.0f, ZoneGeometryBuilder.resolvedRadius(0.0), 1.0E-6f);
		assertEquals(FormVisualS2C.MAX_RADIUS, ZoneGeometryBuilder.resolvedRadius(999.0), 1.0E-6f);
		assertEquals(24, ZoneGeometryBuilder.circularSegments(2.0, VfxDetail.FULL));
		assertEquals(60, ZoneGeometryBuilder.circularSegments(20.0, VfxDetail.FULL));
		assertEquals(30, ZoneGeometryBuilder.circularSegments(20.0, VfxDetail.REDUCED));
		assertEquals(64, ZoneGeometryBuilder.circularSegments(64.0, VfxDetail.FULL));
		assertEquals(32, ZoneGeometryBuilder.circularSegments(64.0, VfxDetail.REDUCED));
		assertEquals(0, ZoneGeometryBuilder.circularSegments(20.0, VfxDetail.OFF));

		assertTrue(ZoneGeometryBuilder.wallHeight(2.25f) > ZoneGeometryBuilder.wallHeight(0.75f));
		assertTrue(ZoneGeometryBuilder.wallHeight(0.75f) >= 0.65f);
		assertTrue(ZoneGeometryBuilder.wallHeight(2.25f) <= 1.10f);
		assertEquals(0.79f, ZoneGeometryBuilder.wallHeight(1.0f), 1.0E-5f,
				"zone perimeter wall height is halved from the original base range");
		assertEquals((float) (Math.PI * 2.0 * 20.0 * 0.25),
				ZoneGeometryBuilder.wallCircumferenceU(20.0), 1.0E-4f);
		assertTrue(ZoneGeometryBuilder.wallCircumferenceU(20.0)
				> ZoneGeometryBuilder.wallCircumferenceU(2.0));
		assertEquals(0.72f * 20.0f, ZoneGeometryBuilder.innerRingRadius(20.0), 1.0E-4f);
		assertTrue(ZoneGeometryBuilder.ringBandWidth(20.0, 1.5f)
				> ZoneGeometryBuilder.ringBandWidth(2.0, 1.5f));
		assertTrue(ZoneGeometryBuilder.ringBandWidth(4.0, 2.25f)
				> ZoneGeometryBuilder.ringBandWidth(4.0, 0.75f));

		assertTrue(ZoneGeometryBuilder.unfurlScale(0.0f)
				< ZoneGeometryBuilder.unfurlScale(0.08f));
		assertEquals(1.0f, ZoneGeometryBuilder.unfurlScale(0.40f), 1.0E-6f);
		assertEquals(0.0f, ZoneGeometryBuilder.lifecycleDissolve(0.50f), 1.0E-6f);
		assertTrue(ZoneGeometryBuilder.lifecycleDissolve(0.95f) > 0.5f);
		assertEquals(20.0f, ZoneGeometryBuilder.pulseRadius(20.0, 1.0f), 1.0E-4f);
		assertTrue(ZoneGeometryBuilder.pulseRadius(20.0, 0.5f)
				> ZoneGeometryBuilder.pulseRadius(20.0, 0.1f));
		assertTrue(ZoneGeometryBuilder.pulseAlpha(0.1f) > ZoneGeometryBuilder.pulseAlpha(0.8f));
	}

	@Test
	void blinkScalesExtentWeightAndLifecycleAndAppliesFirstPersonFade() {
		assertEquals(BlinkGeometryBuilder.DEFAULT_EXTENT,
				BlinkGeometryBuilder.resolvedExtent(0.0), 1.0E-6f);
		assertEquals(FormVisualS2C.MAX_RADIUS,
				BlinkGeometryBuilder.resolvedExtent(999.0), 1.0E-6f);
		assertTrue(BlinkGeometryBuilder.anchorRadius(20.0, 1.0f)
				> BlinkGeometryBuilder.anchorRadius(2.0, 1.0f));
		assertTrue(BlinkGeometryBuilder.anchorRadius(4.0, 2.25f)
				> BlinkGeometryBuilder.anchorRadius(4.0, 0.75f));
		assertEquals(0.72f * 4.0f, BlinkGeometryBuilder.sealInnerRadius(4.0), 1.0E-5f);
		assertEquals(0.86f * 4.0f, BlinkGeometryBuilder.sealOuterRadius(4.0), 1.0E-5f);

		// Departure seal rapidly contracts 1.05 -> 0.15 and Bayer-dissolves 0..1.
		assertEquals(1.05f, BlinkGeometryBuilder.departureSealScale(0.0f), 1.0E-6f);
		assertTrue(BlinkGeometryBuilder.departureSealScale(0.20f)
				< BlinkGeometryBuilder.departureSealScale(0.05f));
		assertEquals(0.15f, BlinkGeometryBuilder.departureSealScale(0.45f), 1.0E-5f);
		assertEquals(0.0f, BlinkGeometryBuilder.departureSealDissolve(0.0f), 1.0E-6f);
		assertEquals(1.0f, BlinkGeometryBuilder.departureSealDissolve(0.45f), 1.0E-6f);

		// Arrival seal snaps open 0.20 -> 1.08 -> 1.00, holds, expands 18% and dissolves.
		assertEquals(0.0f, BlinkGeometryBuilder.arrivalSealScale(0.0f), 1.0E-6f);
		assertEquals(0.20f, BlinkGeometryBuilder.arrivalSealScale(0.08f), 1.0E-5f);
		float arrivalPeak = 0.0f;
		for (float p = 0.08f; p <= 0.25f; p += 0.005f) {
			arrivalPeak = Math.max(arrivalPeak, BlinkGeometryBuilder.arrivalSealScale(p));
		}
		assertEquals(1.08f, arrivalPeak, 0.02f, "arrival seal overshoots to ~1.08");
		assertEquals(1.0f, BlinkGeometryBuilder.arrivalSealScale(0.25f), 1.0E-5f);
		assertEquals(1.0f, BlinkGeometryBuilder.arrivalSealScale(0.55f), 1.0E-5f);
		assertTrue(BlinkGeometryBuilder.arrivalSealScale(0.80f) > 1.0f);
		assertEquals(1.18f, BlinkGeometryBuilder.arrivalSealScale(1.0f), 1.0E-5f,
				"arrival seal expands 18% during dissolve");
		assertEquals(0.0f, BlinkGeometryBuilder.arrivalSealDissolve(0.55f), 1.0E-6f);
		assertEquals(1.0f, BlinkGeometryBuilder.arrivalSealDissolve(1.0f), 1.0E-6f);

		// 5-frame vertical warp half-width pinches from 0.36*extent down to 0.03.
		assertEquals(0.36f * 4.0f, BlinkGeometryBuilder.warpHalfWidth(4.0, 0), 1.0E-5f);
		float prevWidth = Float.MAX_VALUE;
		for (int frame = 0; frame < 5; frame++) {
			float width = BlinkGeometryBuilder.warpHalfWidth(4.0, frame);
			assertTrue(width < prevWidth, "warp step " + frame + " pinches crisply");
			prevWidth = width;
		}
		assertEquals(0.03f, BlinkGeometryBuilder.warpHalfWidth(4.0, 4), 1.0E-6f);
		assertEquals(2.35f * 0.85f, BlinkGeometryBuilder.warpHeight(0.75f), 1.0E-5f);
		assertEquals(2.35f * 1.30f, BlinkGeometryBuilder.warpHeight(2.25f), 1.0E-5f);
		assertTrue(BlinkGeometryBuilder.departureCoreScale(0.0f)
				> BlinkGeometryBuilder.departureCoreScale(0.30f));
		assertEquals(0.0f, BlinkGeometryBuilder.departureCoreScale(0.45f), 1.0E-6f);
		assertEquals(0.0f, BlinkGeometryBuilder.arrivalCoreScale(0.0f), 1.0E-6f);
		assertTrue(BlinkGeometryBuilder.arrivalCoreScale(0.30f) > 0.9f);
		assertTrue(BlinkGeometryBuilder.ringBandWidth(20.0, 1.0f)
				> BlinkGeometryBuilder.ringBandWidth(2.0, 1.0f));
		assertEquals(0.0f, BlinkGeometryBuilder.arrivalCameraFade(0.55), 1.0E-6f);
		assertEquals(0.0f, BlinkGeometryBuilder.arrivalCameraFade(0.30), 1.0E-6f);
		assertEquals(0.45f, BlinkGeometryBuilder.arrivalCameraFade(1.0), 1.0E-5f);
		assertEquals(1.0f, BlinkGeometryBuilder.arrivalCameraFade(2.0), 1.0E-6f);
	}

	@Test
	void detonateScalesToResolvedRadiusWithCrispLayersAndNearCameraSafety() {
		assertEquals(6.0f, DetonateGeometryBuilder.resolvedRadius(0.0), 1.0E-6f);
		assertEquals(0.75f, DetonateGeometryBuilder.resolvedRadius(0.2), 1.0E-6f);
		assertEquals(FormVisualS2C.MAX_RADIUS,
				DetonateGeometryBuilder.resolvedRadius(999.0), 1.0E-6f);
		assertEquals(20.0f * 0.12f, DetonateGeometryBuilder.shockwaveRadius(20.0, 0.0f), 1.0E-4f);
		assertEquals(20.0f, DetonateGeometryBuilder.shockwaveRadius(20.0, 0.88f), 1.0E-4f);
		assertEquals(20.0f, DetonateGeometryBuilder.shockwaveRadius(20.0, 1.0f), 1.0E-4f);
		assertEquals(64.0f, DetonateGeometryBuilder.shockwaveRadius(64.0, 0.88f), 1.0E-4f);
		assertTrue(DetonateGeometryBuilder.shockwaveRadius(20.0, 0.5f)
				> DetonateGeometryBuilder.shockwaveRadius(20.0, 0.2f));
		assertEquals(0.0f, DetonateGeometryBuilder.shockwaveDissolve(0.55f), 1.0E-6f);
		assertTrue(DetonateGeometryBuilder.shockwaveDissolve(0.75f) > 0.0f);
		assertEquals(1.0f, DetonateGeometryBuilder.shockwaveDissolve(0.88f), 1.0E-6f);
		assertEquals(0.0f, DetonateGeometryBuilder.dissolveAt(0.45f), 1.0E-6f);
		assertTrue(DetonateGeometryBuilder.dissolveAt(0.75f) > 0.0f);
		assertTrue(DetonateGeometryBuilder.dissolveAt(0.90f)
				> DetonateGeometryBuilder.dissolveAt(0.75f));
		assertTrue(DetonateGeometryBuilder.hoopBandWidth(64.0, 1.0f)
				> DetonateGeometryBuilder.hoopBandWidth(6.0, 1.0f));
		assertTrue(DetonateGeometryBuilder.hoopBandWidth(6.0, 2.25f)
				> DetonateGeometryBuilder.hoopBandWidth(6.0, 0.75f));
		assertEquals(0.0f, DetonateGeometryBuilder.nearCameraAlpha(0.55), 1.0E-6f);
		assertEquals(0.45f, DetonateGeometryBuilder.nearCameraAlpha(1.0), 1.0E-5f);
		assertEquals(1.0f, DetonateGeometryBuilder.nearCameraAlpha(2.0), 1.0E-6f);
		assertTrue(DetonateGeometryBuilder.shellCameraFade(0.0, 20.0f) < 0.1f,
				"camera inside the expanding shell is attenuated");
		assertEquals(1.0f, DetonateGeometryBuilder.shellCameraFade(30.0, 20.0f), 1.0E-6f);

		// Snappy blocky core: punches in over 0..0.12, shrinks to zero by 0.38.
		assertEquals(0.15f, DetonateGeometryBuilder.coreHalfExtent(6.0f, 1.0f, 0.0f), 1.0E-6f);
		assertTrue(DetonateGeometryBuilder.coreHalfExtent(6.0f, 1.0f, 0.12f) > 2.0f);
		assertTrue(DetonateGeometryBuilder.coreHalfExtent(6.0f, 1.35f, 0.12f)
				> DetonateGeometryBuilder.coreHalfExtent(6.0f, 0.85f, 0.12f));
		assertTrue(DetonateGeometryBuilder.coreHalfExtent(6.0f, 1.0f, 0.25f)
				< DetonateGeometryBuilder.coreHalfExtent(6.0f, 1.0f, 0.12f));
		assertEquals(0.0f, DetonateGeometryBuilder.coreHalfExtent(6.0f, 1.0f, 0.38f), 1.0E-6f);
		assertEquals(0.0f, DetonateGeometryBuilder.coreDissolve(0.05f), 0.0f);
		assertTrue(DetonateGeometryBuilder.coreDissolve(0.25f) > 0.0f);
		assertEquals(1.0f, DetonateGeometryBuilder.coreDissolve(0.38f), 1.0E-6f);

		// Sublinear clamped node gems and stepped scorch/halo fade helpers.
		float nodeSmall = DetonateGeometryBuilder.nodeHalfExtent(2.0, 1.0f);
		float nodeLarge = DetonateGeometryBuilder.nodeHalfExtent(64.0, 1.0f);
		assertTrue(nodeSmall >= 0.04f && nodeLarge <= 0.11f);
		assertTrue(nodeLarge > nodeSmall && nodeLarge - nodeSmall < 0.06f,
				"node gem growth stays modest and sublinear");
		assertTrue(DetonateGeometryBuilder.nodeHalfExtent(6.0, 1.3f)
				> DetonateGeometryBuilder.nodeHalfExtent(6.0, 0.8f));
		assertEquals(1.0f, DetonateGeometryBuilder.scorchFade(0.35f), 1.0E-6f);
		assertTrue(DetonateGeometryBuilder.scorchFade(0.70f) > 0.0f);
		assertEquals(0.0f, DetonateGeometryBuilder.scorchFade(1.0f), 1.0E-6f);
		assertTrue(DetonateGeometryBuilder.haloAlpha(0.0f) <= 0.32f);
		assertTrue(DetonateGeometryBuilder.haloAlpha(0.20f)
				< DetonateGeometryBuilder.haloAlpha(0.0f));
		assertEquals(0.0f, DetonateGeometryBuilder.haloAlpha(0.45f), 1.0E-6f);
		assertEquals(0.99f, DetonateGeometryBuilder.weightScale(2), 1.0E-6f);
	}

	@Test
	void zoneSnapshotPulseAndEndDissolveLifecycleAreSmoothAndBounded() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(start(1L, "zone", "gale", 0, 64, 0,
				0, 0, 0, 20.0, 100, 0, 4, 12.0), 10L, VfxDetail.FULL));
		assertEquals(1, manager.activeCount());
		ActiveSpellVfxManager.ActiveVisual zone = manager.activeVisual(1L);
		assertNotNull(zone);
		assertEquals(20.0, zone.radius(), 1.0E-9);
		assertEquals(4, zone.weight());
		assertEquals(12.0, zone.magnitude(), 1.0E-9);
		assertEquals(ActiveSpellVfxManager.ZONE_DEFAULT_DURATION_TICKS,
				manager.accept(start(2L, "zone", "gale", 0, 64, 0,
						0, 0, 0, 4.0, 0, 0, 2, 4.0), 10L, VfxDetail.FULL)
						? manager.activeVisual(2L).durationTicks() : -1);

		assertTrue(manager.accept(action(1L, FormVisualS2C.Action.PULSE, "zone", "gale",
				0, 64, 0, 20.0, 0, 4, 12.0), 30L, VfxDetail.FULL));
		SpellRenderState.Snapshot snapshot = manager.extract(31L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 31L);
		assertTrue(snapshot.items().stream().anyMatch(item -> item.kind() == SpellRenderState.Kind.ZONE
				&& item.form().equals("zone") && item.radius() == 20.0));
		assertTrue(snapshot.items().stream().anyMatch(item -> item.kind() == SpellRenderState.Kind.ZONE_PULSE));

		assertTrue(manager.accept(action(1L, FormVisualS2C.Action.END, "zone", "gale",
				0, 64, 0, 20.0, 0, 4, 12.0), 40L, VfxDetail.FULL));
		assertEquals(2, manager.activeCount(), "zone remains active during its END dissolve");
		SpellRenderState.Snapshot ending = manager.extract(42L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 42L);
		SpellRenderState.Item endingZone = ending.items().stream()
				.filter(item -> item.kind() == SpellRenderState.Kind.ZONE)
				.findFirst().orElseThrow();
		assertTrue(endingZone.ending(), "END marks the zone for noise dissolve");
		assertTrue(endingZone.progress() > 0.0f && endingZone.progress() < 1.0f);
		manager.tick(50L, VfxDetail.FULL);
		assertNull(manager.activeVisual(1L), "zone expires after the bounded END dissolve window");
	}

	@Test
	void zoneParticlesSampleUniformFullAreaPlusRimAccentAtEveryDetailTier() {
		for (VfxDetail detail : List.of(VfxDetail.FULL, VfxDetail.REDUCED)) {
			ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
			assertTrue(manager.accept(start(3L, "zone", "gale", 0, 64, 0,
					0, 0, 0, 20.0, 200, 0, 3, 8.0), 1L, detail));
			double maxRadial = 0.0;
			int total = 0;
			for (long tick = 1L; tick <= 3L; tick++) {
				List<ActiveSpellVfxManager.ParticleSpawn> particles = manager.tick(tick, detail);
				assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
				total += particles.size();
				for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
					assertTrue(Double.isFinite(spawn.x()) && Double.isFinite(spawn.y())
							&& Double.isFinite(spawn.z()) && spawn.particleId() != null);
					double radial = Math.hypot(spawn.x(), spawn.z());
					assertTrue(radial <= 20.05, "zone particles stay inside resolved radius: " + radial);
					maxRadial = Math.max(maxRadial, radial);
				}
			}
			assertTrue(total > 0, "zone emits particles under " + detail);
			assertTrue(maxRadial >= 17.0,
					"zone rim accent must reach the resolved 20-block radius at " + detail
							+ " (max=" + maxRadial + ")");
		}
		ActiveSpellVfxManager off = new ActiveSpellVfxManager();
		assertFalse(off.accept(start(4L, "zone", "gale", 0, 64, 0,
				0, 0, 0, 20.0, 100, 0, 3, 8.0), 1L, VfxDetail.OFF));
		assertTrue(off.tick(1L, VfxDetail.OFF).isEmpty());
	}

	@Test
	void blinkSnapshotCarriesShortLifeAndBoundedParticles() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(start(5L, "blink", "rime", 0, 64, 0,
				10, 0, 0, 3.0, 0, 0, 5, 7.0), 10L, VfxDetail.FULL));
		ActiveSpellVfxManager.ActiveVisual visual = manager.activeVisual(5L);
		assertNotNull(visual);
		assertEquals(ActiveSpellVfxManager.BLINK_DEFAULT_DURATION_TICKS, visual.durationTicks());
		assertTrue(visual.durationTicks() >= 14 && visual.durationTicks() <= 16);
		assertEquals(1.35f, visual.weightScale(), 1.0E-6f);
		SpellRenderState.Snapshot snapshot = manager.extract(12L, 0.25f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 12L);
		assertEquals(1, snapshot.items().size());
		SpellRenderState.Item item = snapshot.items().get(0);
		assertEquals(SpellRenderState.Kind.BLINK, item.kind());
		assertEquals(10.0, item.dx(), 1.0E-9);
		assertEquals(3.0, item.radius(), 1.0E-9);
		List<ActiveSpellVfxManager.ParticleSpawn> particles = manager.tick(11L, VfxDetail.FULL);
		assertTrue(particles.isEmpty(),
				"Blink R4 owns its silhouette through voxels/flipbooks; no legacy vanilla accent spam");
		assertTrue(manager.lastTickParticleCount() <= ActiveSpellVfxManager.maxParticlesPerTick(VfxDetail.FULL));
		manager.tick(25L, VfxDetail.FULL);
		assertNull(manager.activeVisual(5L));
	}

	@Test
	void detonateImpactUsesLongLifeKindAndSnapshotsResolvedEnvelope() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(action(6L, FormVisualS2C.Action.IMPACT, "detonate", "vortex",
				0, 64, 0, 20.0, 0, 5, 9.5), 1L, VfxDetail.FULL));
		assertEquals(1, manager.oneShotCount());
		SpellRenderState.Snapshot snapshot = manager.extract(3L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 3L);
		assertEquals(1, snapshot.items().size());
		SpellRenderState.Item item = snapshot.items().get(0);
		assertEquals(SpellRenderState.Kind.DETONATE, item.kind());
		assertEquals("detonate", item.form());
		assertEquals(20.0, item.radius(), 1.0E-9);
		assertEquals(5, item.weight());
		assertEquals(9.5, item.magnitude(), 1.0E-6);
		assertEquals(1.35f, item.weightScale(), 1.0E-5f);
		assertTrue(item.ageTicks() > 2.0f);
		manager.tick(18L, VfxDetail.FULL);
		assertEquals(0, manager.oneShotCount());
	}

	@Test
	void emissionBuildersCarryResolvedEnvelopeForZoneBlinkAndDetonate() {
		Vec3 center = new Vec3(3.0, 64.0, -2.0);
		FormVisualS2C zoneStart = FormVisualEvents.anchorStart(11L, "zone", WordRegistry.GALE, null,
				center, 20.0, 120, 0, 20, 0, 6, 15.5);
		assertEquals("zone", zoneStart.form());
		assertEquals(20.0, zoneStart.radius());
		assertEquals(120, zoneStart.durationTicks());
		assertEquals(20, zoneStart.intervalTicks());
		assertEquals(6, zoneStart.weight());
		assertEquals(15.5, zoneStart.visualMagnitude());

		FormVisualS2C zonePulse = FormVisualEvents.anchorPulse(11L, "zone", WordRegistry.QUAKE, null,
				center, 20.0, 20, 6, 15.5);
		assertEquals(FormVisualS2C.Action.PULSE, zonePulse.action());
		assertEquals(6, zonePulse.weight());
		assertEquals(15.5, zonePulse.visualMagnitude());

		FormVisualS2C zoneImpact = FormVisualEvents.anchorImpact(11L, "zone", WordRegistry.GALE, null,
				center, 20.0, 6, 15.5);
		assertEquals(FormVisualS2C.Action.IMPACT, zoneImpact.action());
		assertEquals(6, zoneImpact.weight());

		FormVisualS2C zoneEnd = FormVisualEvents.anchorEnd(11L, "zone", WordRegistry.GALE, null,
				center, 20.0, 6, 15.5);
		assertEquals(FormVisualS2C.Action.END, zoneEnd.action());
		assertEquals(20.0, zoneEnd.radius());

		Vec3 arrival = new Vec3(3.0, 66.0, 14.0);
		FormVisualS2C blink = FormVisualEvents.blink(12L, WordRegistry.RIME, null, center, arrival,
				4.0, 15, 5, 10.0);
		assertEquals("blink", blink.form());
		assertEquals(FormVisualS2C.Action.START, blink.action());
		assertEquals(center.x, blink.x(), 1.0E-9);
		assertEquals(arrival.x - center.x, blink.dx(), 1.0E-9);
		assertEquals(arrival.y - center.y, blink.dy(), 1.0E-9);
		assertEquals(arrival.z - center.z, blink.dz(), 1.0E-9);
		assertEquals(4.0, blink.radius());
		assertEquals(15, blink.durationTicks());
		assertEquals(5, blink.weight());
		assertEquals(10.0, blink.visualMagnitude());

		FormVisualS2C detonate = FormVisualEvents.detonateImpact(13L, WordRegistry.EMBER, null,
				center, 6.0, 5, 9.0);
		assertEquals("detonate", detonate.form());
		assertEquals(6.0, detonate.radius());
		assertEquals(5, detonate.weight());
		assertEquals(9.0, detonate.visualMagnitude());
	}

	@Test
	void singleDispatchAndCueMigrationGuardsPreventLegacyDoubleRender() throws Exception {
		for (String form : List.of("zone", "blink", "detonate")) {
			assertTrue(ActiveSpellVfxManager.ownsForm(form));
			assertTrue(ActiveSpellVfxClient.ownsForm(form));
		}
		for (String migratedC : List.of("sigil", "ward", "skyfall", "aura")) {
			assertTrue(ActiveSpellVfxManager.ownsForm(migratedC));
			assertTrue(ActiveSpellVfxClient.ownsForm(migratedC));
		}
		assertFalse(ActiveSpellVfxManager.ownsForm("future_form"));
		assertFalse(ActiveSpellVfxClient.ownsForm("future_form"));
		String managerSource = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxManager.java"));
		assertFalse(managerSource.contains("net.minecraft.client.render"),
				"ActiveSpellVfxManager must stay pure Java with no render imports");
		assertFalse(managerSource.contains("ServerPlayer") || managerSource.contains("ServerLevel"),
				"VFX manager must never reference server gameplay classes");

		String trails = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/ParticleTrails.java"));
		assertFalse(trails.contains("impactBurst"));
		assertFalse(trails.contains("ring(level, ParticleTypes.REVERSE_PORTAL"),
				"legacy blink particle ring must be migrated");
		assertFalse(trails.contains("ring(level, ParticleTypes.CLOUD, center, 10"),
				"legacy quake_pulse particle ring must be migrated");
		assertFalse(trails.contains("ring(level, ParticleTypes.END_ROD, center.add(0.0, 1.0, 0.0), 4"),
				"legacy blink END_ROD ring must be migrated");
		// Audio hooks remain intact.
		assertTrue(trails.contains("ModSounds.BLINK_ARRIVAL"));
		assertTrue(trails.contains("ModSounds.GALE_BURST"));
		assertTrue(trails.contains("impactSound(effect)"));
	}

	@Test
	void batchBLifecycleClearsOnWorldDimensionDisconnectAndStop() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		Object world = new Object();
		assertTrue(manager.onWorldOrDimensionChange(world, "overworld"));
		acceptBatchB(manager, 100L);
		assertFalse(manager.onWorldOrDimensionChange(world, "overworld"));
		assertEquals(2, manager.activeCount());
		assertEquals(2, manager.oneShotCount());

		assertTrue(manager.onWorldOrDimensionChange(world, "the_nether"));
		assertCleared(manager);

		acceptBatchB(manager, 200L);
		assertTrue(manager.onWorldOrDimensionChange(new Object(), "the_nether"));
		assertCleared(manager);

		acceptBatchB(manager, 300L);
		manager.onDisconnect();
		assertCleared(manager);

		acceptBatchB(manager, 400L);
		manager.onClientStop();
		assertCleared(manager);
	}

	private static void acceptBatchB(ActiveSpellVfxManager manager, long id) {
		assertTrue(manager.accept(start(id, "zone", "gale", 0, 64, 0,
				0, 0, 0, 4.0, 100, 0, 3, 6.0), 5L, VfxDetail.FULL));
		assertTrue(manager.accept(start(id + 1, "blink", "rime", 0, 64, 0,
				8, 0, 0, 2.0, 15, 0, 3, 6.0), 5L, VfxDetail.FULL));
		assertTrue(manager.accept(action(id + 2, FormVisualS2C.Action.PULSE, "zone", "gale",
				0, 64, 0, 4.0, 0, 3, 6.0), 5L, VfxDetail.FULL));
		assertTrue(manager.accept(action(id + 3, FormVisualS2C.Action.IMPACT, "detonate", "ember",
				0, 64, 0, 6.0, 0, 3, 6.0), 5L, VfxDetail.FULL));
	}

	private static void assertCleared(ActiveSpellVfxManager manager) {
		assertEquals(0, manager.activeCount());
		assertEquals(0, manager.oneShotCount());
		assertTrue(manager.extract(10L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 10L).isEmpty());
	}
}

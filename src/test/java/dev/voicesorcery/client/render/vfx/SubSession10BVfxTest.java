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
import dev.voicesorcery.command.vfx.VfxDebugCommand;
import dev.voicesorcery.command.vfx.VfxDebugRegistry;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pure-Java Session 10B Skyfall, Aura, cue migration and debug coverage tests. */
class SubSession10BVfxTest {
	private static final List<String> ALL_EFFECTS = List.of(
			"ember", "gale", "rime", "shock", "rend", "quake", "vortex");
	private static final List<String> ALL_FORMS = List.of(
			"beam", "flick", "cone", "zone", "blink", "sigil", "skyfall", "ward", "aura");
	private static final Vec3 ORIGIN = new Vec3(1.0, 64.0, 2.0);
	private static final Vec3 LOOK = new Vec3(0.0, 0.0, 1.0);

	@BeforeEach
	void setUp() {
		EffectVfxRegistry.reloadFromClasspath();
		FormVisualEvents.resetVisualIds();
		FormVisualEvents.resetDiagnostics();
	}

	private static FormVisualS2C start(long id, String form, String effect, double x, double y, double z,
			double dx, double dy, double dz, double radius, double spacing, int durationTicks,
			int delayTicks, int intervalTicks, int count, int weight, double magnitude) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, form, effect, "",
				x, y, z, dx, dy, dz, radius, 0.0, spacing, durationTicks, delayTicks,
				intervalTicks, count, weight, magnitude);
	}

	// ---------- Skyfall orientation / volley math ----------

	@Test
	void skyfallOrientMinusYAlongVelocityForArbitrarySlants() {
		double[][] velocities = {
				{ 0.0, -1.0, 0.0 },
				{ 0.0, 1.0, 0.0 },
				{ 0.3, -1.0, 0.2 },
				{ -1.0, -0.2, 0.4 },
				{ 0.0, 0.0, -1.0 }
		};
		for (double[] velocity : velocities) {
			double len = Math.sqrt(velocity[0] * velocity[0] + velocity[1] * velocity[1]
					+ velocity[2] * velocity[2]);
			Quaternionf q = SkyfallGeometryBuilder.alignMinusYToVelocity(
					velocity[0], velocity[1], velocity[2]);
			Vector3f rotated = new Vector3f(0.0f, -1.0f, 0.0f).rotate(q);
			assertEquals((float) (velocity[0] / len), rotated.x, 1.0E-4f);
			assertEquals((float) (velocity[1] / len), rotated.y, 1.0E-4f);
			assertEquals((float) (velocity[2] / len), rotated.z, 1.0E-4f);
		}
		Quaternionf fallback = SkyfallGeometryBuilder.alignMinusYToVelocity(0.0, 0.0, 0.0);
		Vector3f down = new Vector3f(0.0f, -1.0f, 0.0f).rotate(fallback);
		assertEquals(0.0f, down.x, 1.0E-5f);
		assertEquals(-1.0f, down.y, 1.0E-5f);
		assertEquals(0.0f, down.z, 1.0E-5f);
	}

	@Test
	void skyfallVolleyTimingTrajectoryAndScaleAreDeterministicAndClamped() {
		assertEquals(SkyfallGeometryBuilder.slantAngleRadians(11L, 2),
				SkyfallGeometryBuilder.slantAngleRadians(11L, 2), 0.0f);
		for (int i = 0; i < 12; i++) {
			double degrees = Math.toDegrees(SkyfallGeometryBuilder.slantAngleRadians(17L, i));
			assertTrue(degrees >= SkyfallGeometryBuilder.MIN_SLANT_DEGREES - 1.0E-4);
			assertTrue(degrees <= SkyfallGeometryBuilder.MAX_SLANT_DEGREES + 1.0E-4);
		}
		for (double extent : List.of(2.0, 20.0, 64.0)) {
			float height = SkyfallGeometryBuilder.spawnHeight(extent);
			assertTrue(height >= SkyfallGeometryBuilder.MIN_SPAWN_HEIGHT);
			assertTrue(height <= SkyfallGeometryBuilder.MAX_SPAWN_HEIGHT);
			double[] spawn = SkyfallGeometryBuilder.meteorSpawnOffset(21L, 1, extent);
			double slant = SkyfallGeometryBuilder.slantAngleRadians(21L, 1);
			double horizontal = Math.hypot(spawn[0], spawn[2]);
			assertEquals(height, spawn[1], 1.0E-4);
			assertEquals(height * Math.tan(slant), horizontal, 1.0E-3);
			assertTrue(SkyfallGeometryBuilder.overheadFlareRadius(extent, 1.0f) < 5.0f);
		}
		assertTrue(SkyfallGeometryBuilder.spawnHeight(64.0)
				> SkyfallGeometryBuilder.spawnHeight(2.0));
		assertTrue(SkyfallGeometryBuilder.spawnHeight(64.0)
				- SkyfallGeometryBuilder.spawnHeight(2.0) <= 4.0f);

		double[] spawn = SkyfallGeometryBuilder.meteorSpawnOffset(31L, 1, 6.0);
		Vec3 impact = dev.voicesorcery.spell.geometry.SkyfallGeometry.impactOffset(1, 4, 3.0);
		double[] atStart = SkyfallGeometryBuilder.meteorNoseOffset(31L, 1, 4, 6.0, 3.0, 0.0f);
		assertEquals(impact.x + spawn[0], atStart[0], 1.0E-6);
		assertEquals(spawn[1], atStart[1], 1.0E-6);
		assertEquals(impact.z + spawn[2], atStart[2], 1.0E-6);
		double[] atImpact = SkyfallGeometryBuilder.meteorNoseOffset(31L, 1, 4, 6.0, 3.0, 1.0f);
		assertEquals(impact.x, atImpact[0], 1.0E-6);
		assertEquals(0.0, atImpact[1], 1.0E-6);
		assertEquals(impact.z, atImpact[2], 1.0E-6);

		assertEquals(8, SkyfallGeometryBuilder.meteorImpactTick(0, 8, 10));
		assertEquals(28, SkyfallGeometryBuilder.meteorImpactTick(2, 8, 10));
		assertEquals(1.0f, SkyfallGeometryBuilder.descentProgress(28.0f, 2, 8, 10), 1.0E-6f);
		float startTick = SkyfallGeometryBuilder.meteorImpactTick(2, 8, 10)
				- SkyfallGeometryBuilder.DESCENT_TICKS;
		assertEquals(0.0f, SkyfallGeometryBuilder.descentProgress(startTick, 2, 8, 10), 1.0E-6f);
		assertEquals(0.0f, SkyfallGeometryBuilder.meteorAgeSeconds(startTick, 2, 8, 10), 1.0E-6f);
		assertEquals(SkyfallGeometryBuilder.DESCENT_TICKS / 20.0f,
				SkyfallGeometryBuilder.meteorAgeSeconds(28.0f, 2, 8, 10), 1.0E-5f);

		float base = (float) (0.75 + 0.25 * Math.sqrt(2.0));
		assertEquals(base, SkyfallGeometryBuilder.modelScale(2.0, 1.0f), 1.0E-5f);
		float large = (float) (0.75 + 0.25 * Math.sqrt(64.0));
		assertEquals(large, SkyfallGeometryBuilder.modelScale(64.0, 1.0f), 1.0E-5f);
		assertEquals(large * 1.5f, SkyfallGeometryBuilder.modelScale(64.0, 2.2f), 1.0E-5f);
		assertEquals(large * 0.75f, SkyfallGeometryBuilder.modelScale(64.0, 0.5f), 1.0E-5f);
		assertTrue(SkyfallGeometryBuilder.modelScale(20.0, 1.0f)
				< SkyfallGeometryBuilder.modelScale(2.0, 1.0f) * 4.0f);
	}

	// ---------- Aura scale / orbit math ----------

	@Test
	void auraShardScaleAndOrbitEnvelopeAreDecoupledAndClamped() throws Exception {
		String renderer = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellGeckoRenderer.java"));
		assertTrue(renderer.contains("shard_1_body\").ifPresent(snapshot ->\n"
				+ "\t\t\t\tsnapshot.setTranslation(snapshot.getTranslateX(), snapshot.getTranslateY(),\n"
				+ "\t\t\t\t\t\tsnapshot.getTranslateZ() + deltaPx)"),
				"shard_1 (+Z) must be pushed outward by +translateZ");
		assertTrue(renderer.contains("shard_2_body\").ifPresent(snapshot ->\n"
				+ "\t\t\t\tsnapshot.setTranslation(snapshot.getTranslateX() + deltaPx, snapshot.getTranslateY(),"),
				"shard_2 (+model X, rendered -X) must be pushed outward by +translateX");
		assertTrue(renderer.contains("shard_3_body\").ifPresent(snapshot ->\n"
				+ "\t\t\t\tsnapshot.setTranslation(snapshot.getTranslateX(), snapshot.getTranslateY(),\n"
				+ "\t\t\t\t\t\tsnapshot.getTranslateZ() - deltaPx)"),
				"shard_3 (-Z) must be pushed outward by -translateZ");
		assertTrue(renderer.contains("shard_4_body\").ifPresent(snapshot ->\n"
				+ "\t\t\t\tsnapshot.setTranslation(snapshot.getTranslateX() - deltaPx, snapshot.getTranslateY(),"),
				"shard_4 (-model X, rendered +X) must be pushed outward by -translateX");
		assertEquals(AuraGeometryBuilder.DEFAULT_EXTENT,
				AuraGeometryBuilder.resolvedExtent(0.0), 1.0E-6f);
		assertEquals(FormVisualS2C.MAX_RADIUS,
				AuraGeometryBuilder.resolvedExtent(999.0), 1.0E-6f);
		float small = (float) (0.75 + 0.15 * Math.sqrt(2.0));
		assertEquals(small, AuraGeometryBuilder.shardScale(2.0, 1.0f), 1.0E-5f);
		float large = (float) (0.75 + 0.15 * Math.sqrt(64.0));
		assertEquals(large, AuraGeometryBuilder.shardScale(64.0, 1.0f), 1.0E-5f);
		assertEquals(large * 1.5f, AuraGeometryBuilder.shardScale(64.0, 2.0f), 1.0E-5f);
		assertEquals(large * 0.75f, AuraGeometryBuilder.shardScale(64.0, 0.5f), 1.0E-5f);
		assertTrue(AuraGeometryBuilder.shardScale(64.0, 1.0f) <= 2.0f + 1.0E-6f);

		float orbit2 = AuraGeometryBuilder.orbitRadius(2.0, 1.0f);
		float orbit20 = AuraGeometryBuilder.orbitRadius(20.0, 1.0f);
		float orbit64 = AuraGeometryBuilder.orbitRadius(64.0, 1.0f);
		assertTrue(orbit20 > orbit2);
		assertTrue(orbit64 > orbit20);
		assertTrue(orbit64 <= 2.6f * 1.04f + 1.0E-4f);
		for (double extent : List.of(2.0, 20.0, 64.0)) {
			for (float weightScale : List.of(0.75f, 1.0f, 1.5f)) {
				float offset = AuraGeometryBuilder.orbitBoneOffset(extent, weightScale);
				assertTrue(Float.isFinite(offset));
				assertTrue(offset >= 0.0f);
			}
		}
		assertTrue(AuraGeometryBuilder.orbitBoneOffset(2.0, 1.0f) > 0.0f,
				"small auras push the shard ring outward beyond the native model orbit");
		assertTrue(AuraGeometryBuilder.ringBandWidth(20.0, 1.0f)
				> AuraGeometryBuilder.ringBandWidth(2.0, 1.0f));
		assertTrue(AuraGeometryBuilder.ringBandWidth(4.0, 1.5f)
				> AuraGeometryBuilder.ringBandWidth(4.0, 0.75f));
	}

	// ---------- Server emission builders ----------

	@Test
	void auraAndResolvedSkyfallAndWardBuildersCarryEnvelopeAndClamp() {
		Vec3 center = new Vec3(4.0, 65.0, -3.0);
		FormVisualS2C start = FormVisualEvents.auraStart(101L, WordRegistry.RIME, null,
				center, 6.5, 120, 20, 5, 12.25);
		assertEquals("aura", start.form());
		assertEquals(FormVisualS2C.Action.START, start.action());
		assertEquals(6.5, start.radius(), 1.0E-9);
		assertEquals(120, start.durationTicks());
		assertEquals(20, start.intervalTicks());
		assertEquals(5, start.weight());
		assertEquals(12.25, start.visualMagnitude());
		assertEquals(center, new Vec3(start.x(), start.y(), start.z()));

		Vec3 moved = center.add(2.0, 0.0, 1.0);
		FormVisualS2C pulse = FormVisualEvents.auraPulse(101L, WordRegistry.RIME, null,
				moved, 6.5, 20, 5, 12.25);
		assertEquals(FormVisualS2C.Action.PULSE, pulse.action());
		assertEquals(moved, new Vec3(pulse.x(), pulse.y(), pulse.z()));
		assertEquals(20, pulse.intervalTicks());
		assertEquals(5, pulse.weight());
		assertEquals(12.25, pulse.visualMagnitude());

		FormVisualS2C impact = FormVisualEvents.auraImpact(101L, WordRegistry.RIME, null,
				moved, 6.5, 2, 5, 12.25);
		assertEquals(FormVisualS2C.Action.IMPACT, impact.action());
		assertEquals(2, impact.count());
		assertEquals(6.5, impact.radius(), 1.0E-9);

		FormVisualS2C end = FormVisualEvents.auraEnd(101L, WordRegistry.RIME, null,
				moved, 6.5, 5, 12.25);
		assertEquals(FormVisualS2C.Action.END, end.action());
		assertEquals(5, end.weight());
		assertEquals(12.25, end.visualMagnitude());

		FormVisualS2C clamped = FormVisualEvents.auraStart(102L, null, null,
				null, 999.0, 999999, 999999, 999, 1.0E9);
		assertEquals(Vec3.ZERO.x(), clamped.x());
		assertEquals(FormVisualS2C.MAX_RADIUS, clamped.radius(), 1.0E-9);
		assertEquals(FormVisualS2C.MAX_DURATION_TICKS, clamped.durationTicks());
		assertEquals(FormVisualS2C.MAX_INTERVAL_TICKS, clamped.intervalTicks());
		assertEquals(FormVisualS2C.MAX_WEIGHT, clamped.weight());
		assertEquals(FormVisualS2C.MAX_VISUAL_MAGNITUDE, clamped.visualMagnitude());

		FormVisualS2C skyfall = FormVisualEvents.skyfallStart(103L, WordRegistry.QUAKE, null,
				center, 20.0, 4.0, 80, 8, 10, 5, 7, 18.5);
		assertEquals("skyfall", skyfall.form());
		assertEquals(20.0, skyfall.radius(), 1.0E-9);
		assertEquals(4.0, skyfall.spacing(), 1.0E-9);
		assertEquals(8, skyfall.delayTicks());
		assertEquals(10, skyfall.intervalTicks());
		assertEquals(5, skyfall.count());
		assertEquals(7, skyfall.weight());
		assertEquals(18.5, skyfall.visualMagnitude());
		FormVisualS2C skyfallImpact = FormVisualEvents.skyfallImpact(103L, WordRegistry.QUAKE, null,
				center, 20.0, 5, 7, 18.5);
		assertEquals("skyfall", skyfallImpact.form());
		assertEquals(FormVisualS2C.Action.IMPACT, skyfallImpact.action());
		assertEquals(7, skyfallImpact.weight());
		assertEquals(18.5, skyfallImpact.visualMagnitude());

		FormVisualS2C ward = FormVisualEvents.wardPulse(104L, WordRegistry.EMBER, null,
				center, new Vec3(0, 0, 2), 8.0, 20, 4, 9.5);
		assertEquals("ward", ward.form());
		assertEquals(1.0, ward.dz(), 1.0E-9);
		assertEquals(8.0, ward.radius(), 1.0E-9);
		assertEquals(4, ward.weight());
		assertEquals(9.5, ward.visualMagnitude());
		assertEquals(FormVisualS2C.MAX_VISUAL_MAGNITUDE,
				FormVisualEvents.wardStart(105L, WordRegistry.EMBER, null, center, null,
						999.0, 999999, 999, 1.0E9).visualMagnitude());
	}

	// ---------- Manager lifecycle, snapshot and particles ----------

	@Test
	void skyfallAndAuraRunFullGeckoLifecycleAndSpanResolvedExtent() {
		assertEquals(GeckoAnimationState.Phase.SPAWN,
				GeckoAnimationState.phaseFor(GeckoAnimationState.MODEL_SKYFALL, 0.0f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.IDLE,
				GeckoAnimationState.phaseFor(GeckoAnimationState.MODEL_SKYFALL, 0.30f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.TRIGGER,
				GeckoAnimationState.phaseFor(GeckoAnimationState.MODEL_SKYFALL, 1.0f, 0.1f, false));
		assertEquals(GeckoAnimationState.Phase.SPAWN,
				GeckoAnimationState.phaseFor(GeckoAnimationState.MODEL_AURA, 0.39f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.IDLE,
				GeckoAnimationState.phaseFor(GeckoAnimationState.MODEL_AURA, 0.40f, -1.0f, false));

		Vec3 center = new Vec3(0.0, 64.0, 0.0);
		for (VfxDetail detail : List.of(VfxDetail.FULL, VfxDetail.REDUCED)) {
			ActiveSpellVfxManager skyfall = new ActiveSpellVfxManager();
			FormVisualS2C skyfallStart = FormVisualEvents.skyfallStart(1L, WordRegistry.SHOCK, null,
					center, 20.0, 3.0, 60, 8, 10, 4, 5, 12.0);
			assertTrue(skyfall.accept(skyfallStart, 1L, detail));
			ActiveSpellVfxManager.ActiveVisual activeSkyfall = skyfall.activeVisual(1L);
			assertNotNull(activeSkyfall);
			assertTrue(activeSkyfall.isSkyfall());
			assertEquals(20.0, activeSkyfall.radius(), 1.0E-9);
			assertEquals(3.0, activeSkyfall.spacing(), 1.0E-9);
			assertEquals(8, activeSkyfall.delayTicks());
			assertEquals(10, activeSkyfall.intervalTicks());
			assertEquals(5, activeSkyfall.weight());
			assertEquals(12.0, activeSkyfall.magnitude(), 1.0E-9);
			SpellRenderState.Snapshot snap = skyfall.extract(2L, 0.5f, detail, 0.0, 64.0, 0.0, 2L);
			SpellRenderState.Item item = snap.items().stream()
					.filter(i -> i.kind() == SpellRenderState.Kind.SKYFALL).findFirst().orElseThrow();
			assertEquals(3.0, item.spacing(), 1.0E-9);
			assertEquals(8, item.delayTicks());
			assertEquals(10, item.intervalTicks());
			double maxRadial = 0.0;
			for (long tick = 1L; tick <= 5L; tick++) {
				List<ActiveSpellVfxManager.ParticleSpawn> particles = skyfall.tick(tick, detail);
				assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
				for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
					double radial = Math.hypot(spawn.x(), spawn.z());
					assertTrue(radial <= 20.05);
					maxRadial = Math.max(maxRadial, radial);
				}
			}
			assertTrue(maxRadial >= 17.0, "skyfall particles span resolved radius at " + detail);
			assertTrue(skyfall.accept(FormVisualEvents.skyfallImpact(1L, WordRegistry.SHOCK, null,
					new Vec3(0.0, 64.0, 0.0), 20.0, 4, 5, 12.0), 10L, detail));
			assertEquals(1, skyfall.oneShotCount());
			List<ActiveSpellVfxManager.ParticleSpawn> impactParticles = skyfall.tick(10L, detail);
			assertTrue(impactParticles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
			boolean reachedRim = impactParticles.stream()
					.anyMatch(p -> Math.hypot(p.x(), p.z()) >= 16.0);
			assertTrue(reachedRim, "skyfall impact particles span the full radius at " + detail);
			assertTrue(skyfall.accept(FormVisualEvents.skyfallImpact(1L, WordRegistry.SHOCK, null,
					center, 20.0, 4, 5, 12.0), 11L, detail));
			assertTrue(skyfall.extract(11L, 0.5f, detail, 0.0, 64.0, 0.0, 11L).items().stream()
					.anyMatch(i -> i.kind() == SpellRenderState.Kind.IMPACT
							&& i.form().equals("skyfall")));
		}

		ActiveSpellVfxManager aura = new ActiveSpellVfxManager();
		assertTrue(aura.accept(FormVisualEvents.auraStart(2L, WordRegistry.RIME, null,
				center, 20.0, 100, 20, 4, 9.0), 1L, VfxDetail.FULL));
		ActiveSpellVfxManager.ActiveVisual activeAura = aura.activeVisual(2L);
		assertNotNull(activeAura);
		assertTrue(activeAura.isAura());
		assertEquals(20.0, activeAura.radius(), 1.0E-9);
		assertEquals(100, activeAura.durationTicks());
		assertEquals(20, activeAura.intervalTicks());
		SpellRenderState.Item auraItem = aura.extract(2L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 2L).items().stream()
				.filter(i -> i.kind() == SpellRenderState.Kind.AURA).findFirst().orElseThrow();
		assertEquals(20.0, auraItem.radius(), 1.0E-9);

		double maxRadial = 0.0;
		for (long tick = 1L; tick <= 5L; tick++) {
			List<ActiveSpellVfxManager.ParticleSpawn> particles = aura.tick(tick, VfxDetail.FULL);
			assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(VfxDetail.FULL));
			for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
				double radial = Math.hypot(spawn.x(), spawn.z());
				assertTrue(radial <= 20.05);
				maxRadial = Math.max(maxRadial, radial);
			}
		}
		assertTrue(maxRadial >= 17.0, "aura particles span the full resolved radius");

		Vec3 moved = center.add(1.0, 0.0, 2.0);
		assertTrue(aura.accept(FormVisualEvents.auraPulse(2L, WordRegistry.RIME, null,
				moved, 20.0, 20, 4, 9.0), 21L, VfxDetail.FULL));
		ActiveSpellVfxManager.ActiveVisual movedAura = aura.activeVisual(2L);
		assertEquals(moved.x, movedAura.x(), 1.0E-9);
		assertEquals(moved.z, movedAura.z(), 1.0E-9);
		SpellRenderState.Snapshot auraTriggered = aura.extract(22L, 0.25f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 22L);
		SpellRenderState.Item triggeredAura = auraTriggered.items().stream()
				.filter(i -> i.kind() == SpellRenderState.Kind.AURA).findFirst().orElseThrow();
		assertTrue(triggeredAura.isTriggered());
		assertEquals(1.25f / 20.0f, triggeredAura.triggerAgeSeconds(), 1.0E-5f);
		assertTrue(auraTriggered.items().stream().anyMatch(i -> i.kind() == SpellRenderState.Kind.IMPACT
				&& i.form().equals("aura")));

		assertTrue(aura.accept(FormVisualEvents.auraEnd(2L, WordRegistry.RIME, null,
				moved, 20.0, 4, 9.0), 30L, VfxDetail.FULL));
		assertNotNull(aura.activeVisual(2L));
		assertTrue(aura.extract(32L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 32L).items().stream()
				.anyMatch(i -> i.kind() == SpellRenderState.Kind.AURA && i.ending()));
		aura.tick(41L, VfxDetail.FULL);
		assertNull(aura.activeVisual(2L));

		ActiveSpellVfxManager off = new ActiveSpellVfxManager();
		assertFalse(off.accept(FormVisualEvents.auraStart(3L, WordRegistry.RIME, null,
				center, 5.0, 100, 20, 2, 4.0), 1L, VfxDetail.OFF));
		assertFalse(off.accept(FormVisualEvents.skyfallStart(4L, WordRegistry.QUAKE, null,
				center, 5.0, 2.0, 40, 0, 10, 3, 2, 4.0), 1L, VfxDetail.OFF));
		assertEquals(0, off.activeCount());
		assertEquals(0, off.oneShotCount());
	}

	// ---------- Single dispatch completeness ----------

	@Test
	void allNineFormsPlusChainAndDetonateAreOwnedExclusivelyWithZeroLegacyDoubling() {
		List<String> owned = List.of("beam", "flick", "cone", "zone", "blink",
				"sigil", "skyfall", "ward", "aura", "chain", "detonate");
		for (String form : owned) {
			assertTrue(ActiveSpellVfxManager.ownsForm(form), form);
			assertTrue(ActiveSpellVfxClient.ownsForm(form), form);
			assertTrue(ActiveSpellVfxClient.ownsForm("voicesorcery:" + form), form);
		}
		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();
		for (int i = 0; i < owned.size(); i++) {
			String form = owned.get(i);
			boolean routed;
			if ("detonate".equals(form)) {
				FormVisualS2C impact = new FormVisualS2C(100L + i, FormVisualS2C.Action.IMPACT,
						form, "ember", "", 0, 64, 0, 0, 0, 0, 6.0, 0, 0, 0, 0, 0, 0, 3, 8.0);
				routed = FormVisualClient.route(legacy, active, impact, 1L,
						VfxDetail.FULL, 0.0, 64.0, 0.0);
			} else if ("chain".equals(form)) {
				FormVisualS2C chain = FormVisualEvents.chain(100L + i, WordRegistry.RIME, null,
						new Vec3(0, 64, 0), new Vec3(0, 64, 4), 1, 3, 8.0);
				routed = FormVisualClient.route(legacy, active, chain, 1L,
						VfxDetail.FULL, 0.0, 64.0, 0.0);
			} else {
				FormVisualS2C start = start(100L + i, form, "ember", 0, 64, 0,
						0, 0, 4, 3.0, 2.0, 100, 0, 20, 1, 3, 8.0);
				routed = FormVisualClient.route(legacy, active, start, 1L,
						VfxDetail.FULL, 0.0, 64.0, 0.0);
			}
			assertTrue(routed, "form should route to ActiveSpellVfxManager: " + form);
		}
		assertEquals(10, active.activeCount());
		assertEquals(1, active.oneShotCount());
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());

		// OFF never mirrors to legacy either.
		for (String form : owned) {
			FormVisualS2C payload = new FormVisualS2C(200L, FormVisualS2C.Action.START,
					form, "ember", "", 0, 64, 0, 0, 0, 4, 3.0, 0, 2.0, 100, 0, 20, 1, 3, 8.0);
			assertFalse(FormVisualClient.route(legacy, active, payload, 1L,
					VfxDetail.OFF, 0.0, 64.0, 0.0), form);
		}
		assertEquals(0, legacy.activeCount());
		assertEquals(0, legacy.oneShotCount());
	}

	@Test
	void shockChainVisualCueMigratesWhileAudioAndSimpleDamageFeedbackRemain() throws Exception {
		String trails = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/ParticleTrails.java"));
		assertFalse(trails.contains("ring(level, ParticleTypes.ELECTRIC_SPARK"),
				"legacy shock_chain particle ring must be migrated to the Chain form visual");
		assertFalse(trails.contains("ParticleTypes.END_ROD, center.add(0.0, 0.9, 0.0)"),
				"legacy ward spawn particles must stay migrated");
		assertTrue(trails.contains("ModSounds.SHOCK_IMPACT"));
		assertTrue(trails.contains("ModSounds.WARD_SHIMMER"));
		assertTrue(trails.contains("ModSounds.WARD_BLOCK"));
		assertTrue(trails.contains("ModSounds.BLINK_ARRIVAL"));
		assertTrue(trails.contains("case \"damage_immune\""),
				"simple damage_immune feedback stays untouched");
		assertTrue(trails.contains("case \"damage_resisted\""),
				"simple damage_resisted feedback stays untouched");
	}

	// ---------- Debug command coverage ----------

	@Test
	void debugCommandCoversAllNineFormsAllEffectsLegalModifiersAndTriggerPreview() {
		for (String form : ALL_FORMS) {
			assertTrue(VfxDebugRegistry.formIds().contains(form), form);
			for (String effect : ALL_EFFECTS) {
				for (String radiusArg : List.of("radius=2", "radius=20")) {
					VfxDebugCommand.PlanResult result = VfxDebugCommand.plan(true, true,
							form, effect, radiusArg + " range=12 weight=4",
							ORIGIN, LOOK, (endpoint, radius, max) -> List.of());
					assertTrue(result.success(), form + "/" + effect + "/" + radiusArg
							+ ": " + result.message());
					assertFalse(result.emissions().isEmpty(), form + "/" + effect);
					FormVisualS2C payload = result.emissions().get(0).payload();
					assertEquals(form, payload.form());
					assertEquals(effect, payload.effect());
					assertEquals(4, payload.weight());
					assertTrue(payload.visualMagnitude() > 0.0);
				}
			}
		}

		for (String form : List.of("sigil", "skyfall", "ward", "aura")) {
			for (String modifier : List.of("chain", "detonate")) {
				VfxDebugCommand.PlanResult legal = VfxDebugCommand.plan(true, true,
						form, "rime", modifier + " radius=6",
						ORIGIN, LOOK, (endpoint, radius, max) -> List.of());
				assertTrue(legal.success(), form + "/" + modifier + ": " + legal.message());
				assertTrue(legal.emissions().size() >= 2, form + "/" + modifier);
				assertTrue(legal.emissions().stream().anyMatch(e ->
						modifier.equals(e.payload().form())), form + "/" + modifier);
			}
			for (String illegal : List.of("split", "pierce")) {
				assertFalse(VfxDebugCommand.plan(true, true, form, "rime", illegal,
						ORIGIN, LOOK, (endpoint, radius, max) -> List.of()).success(),
						form + " must reject " + illegal);
			}
		}

		for (String form : List.of("sigil", "skyfall", "ward", "aura")) {
			VfxDebugCommand.PlanResult triggered = VfxDebugCommand.plan(true, true,
					form, "shock", "radius=6 trigger",
					ORIGIN, LOOK, (endpoint, radius, max) -> List.of());
			assertTrue(triggered.success(), form + "/trigger: " + triggered.message());
			assertTrue(triggered.emissions().size() >= 2, form + " trigger preview");
			assertTrue(triggered.emissions().stream().anyMatch(e ->
					e.payload().form().equals(form)
							&& e.payload().action() == FormVisualS2C.Action.IMPACT),
					form + " trigger preview must emit a trigger action");
		}
		VfxDebugCommand.PlanResult withModifierAndTrigger = VfxDebugCommand.plan(true, true,
				"aura", "vortex", "chain trigger radius=20",
				ORIGIN, LOOK, (endpoint, radius, max) -> List.of());
		assertTrue(withModifierAndTrigger.success(), withModifierAndTrigger.message());
		assertTrue(withModifierAndTrigger.emissions().stream().anyMatch(e ->
				e.payload().form().equals("aura")
						&& e.payload().action() == FormVisualS2C.Action.IMPACT));
		assertFalse(VfxDebugCommand.plan(true, true, "beam", "ember", "trigger",
				ORIGIN, LOOK, (endpoint, radius, max) -> List.of()).success(),
				"trigger preview is limited to hybrid GeckoLib forms");
	}
}

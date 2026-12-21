package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.util.List;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.spell.WardManager;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pure-Java Session 10A GeckoLib infrastructure, Sigil and Ward tests. */
class SubSession10AVfxTest {
	@BeforeEach
	void setUp() {
		EffectVfxRegistry.reloadFromClasspath();
		FormVisualEvents.resetVisualIds();
		FormVisualEvents.resetDiagnostics();
	}

	private static FormVisualS2C start(long id, String form, String effect, double x, double y, double z,
			double dx, double dy, double dz, double radius, int durationTicks, int delayTicks,
			int intervalTicks, int weight, double magnitude) {
		return new FormVisualS2C(id, FormVisualS2C.Action.START, form, effect, "",
				x, y, z, dx, dy, dz, radius, 0.0, 0.0, durationTicks, delayTicks, intervalTicks,
				0, weight, magnitude);
	}

	private static FormVisualS2C action(long id, FormVisualS2C.Action action, String form, String effect,
			double x, double y, double z, double dx, double dy, double dz, double radius,
			int intervalTicks, int count, int weight, double magnitude) {
		return new FormVisualS2C(id, action, form, effect, "",
				x, y, z, dx, dy, dz, radius, 0.0, 0.0, 0, 0, intervalTicks, count, weight, magnitude);
	}

	// ---------- 3-stop remapping + emissive highlight ----------

	@Test
	void additiveBaseRemapUsesThreeStopsAndPreservesAlpha() {
		int edge = 0x7A1A12;
		int mid = 0xFF6B2C;
		int core = 0xFFF0B8;
		int dark = GeckoTextureRemapper.remapBasePixel(0, 200, core, mid, edge, true);
		int middle = GeckoTextureRemapper.remapBasePixel(128, 128, core, mid, edge, true);
		int bright = GeckoTextureRemapper.remapBasePixel(255, 255, core, mid, edge, true);
		assertEquals(200, (dark >>> 24) & 0xFF);
		assertEquals(edge, dark & 0xFFFFFF);
		assertEquals(128, (middle >>> 24) & 0xFF);
		assertEquals(255, (bright >>> 24) & 0xFF);
		assertEquals(core, bright & 0xFFFFFF);
		assertTrue((middle & 0xFFFFFF) != edge && (middle & 0xFFFFFF) != core);
		assertEquals(0, GeckoTextureRemapper.remapBasePixel(255, 0, core, mid, edge, true));
	}

	@Test
	void nonAdditiveRampStaysDarkThrough055ThenRampsIntoCore() {
		int edge = 0x240B3D;
		int mid = 0xA24BFF;
		int core = 0xF1D9FF;
		int dark = GeckoTextureRemapper.remapBasePixel(102, 255, core, mid, edge, false);
		int midPoint = GeckoTextureRemapper.remapBasePixel(140, 255, core, mid, edge, false);
		int bright = GeckoTextureRemapper.remapBasePixel(255, 255, core, mid, edge, false);
		assertEquals(edge, GeckoTextureRemapper.rampRgb(0.0f, core, mid, edge, false));
		assertEquals(mid, GeckoTextureRemapper.rampRgb(0.55f, core, mid, edge, false));
		assertEquals(core, bright & 0xFFFFFF);
		assertTrue(luma(dark) < luma(mid));
		assertTrue(luma(midPoint) < luma(bright));
		// The same luminance maps brighter through an additive Effect's ramp.
		int additiveMid = GeckoTextureRemapper.remapBasePixel(153, 255, core, mid, edge, true);
		assertTrue(luma(additiveMid) > luma(GeckoTextureRemapper.remapBasePixel(153, 255, core, mid, edge, false)));
	}

	@Test
	void emissiveHighlightKeepsOnlyBrightRunesWithProportionalAlpha() {
		int core = 0xFFF0B8;
		int mid = 0xFF6B2C;
		int dark = GeckoTextureRemapper.remapEmissivePixel(180, 255, core, mid);
		assertEquals(GeckoTextureRemapper.TRANSPARENT_HIGHLIGHT, dark);
		assertEquals(0, (dark >>> 24) & 0xFF);
		assertEquals(255, (dark >> 16) & 0xFF);
		int partial = GeckoTextureRemapper.remapEmissivePixel(205, 255, core, mid);
		int full = GeckoTextureRemapper.remapEmissivePixel(255, 255, core, mid);
		int semiTransparentSource = GeckoTextureRemapper.remapEmissivePixel(255, 128, core, mid);
		assertTrue(((partial >>> 24) & 0xFF) > 0);
		assertTrue(((partial >>> 24) & 0xFF) < 255);
		assertEquals(255, (full >>> 24) & 0xFF);
		assertEquals(core, full & 0xFFFFFF);
		assertTrue(luma(partial) > luma(mid) || (partial & 0xFFFFFF) != mid);
		assertEquals(128, (semiTransparentSource >>> 24) & 0xFF);
		assertEquals(GeckoTextureRemapper.TRANSPARENT_HIGHLIGHT,
				GeckoTextureRemapper.remapEmissivePixel(255, 0, core, mid));
	}

	private static int luma(int argb) {
		int r = (argb >> 16) & 0xFF;
		int g = (argb >> 8) & 0xFF;
		int b = argb & 0xFF;
		return r * 299 + g * 587 + b * 114;
	}

	// ---------- Sigil / Ward scaling, orientation and near-camera care ----------

	@Test
	void sigilModelScaleIsSublinearCappedAndWeighted() {
		float small = 0.75f + 0.14f * (float) Math.sqrt(0.1);
		float canonical = 0.75f + 0.14f * (float) Math.sqrt(2.0);
		float large = 0.75f + 0.14f * (float) Math.sqrt(20.0);
		assertEquals(small, SigilGeometryBuilder.modelScale(0.1, 1.0f), 1.0E-5f);
		assertEquals(canonical, SigilGeometryBuilder.modelScale(2.0, 1.0f), 1.0E-5f);
		assertEquals(large, SigilGeometryBuilder.modelScale(20.0, 1.0f), 1.0E-5f);
		assertEquals(1.65f * 1.3f, SigilGeometryBuilder.modelScale(64.0, 2.0f), 1.0E-5f);
		assertEquals(1.65f * 0.8f, SigilGeometryBuilder.modelScale(64.0, 0.5f), 1.0E-5f);
		// Compact centerpiece scaling never inflates linearly with huge footprint radii.
		assertTrue(SigilGeometryBuilder.modelScale(64.0, 1.0f)
				< SigilGeometryBuilder.modelScale(2.0, 1.0f) * 2.0f);
		assertFalse(SigilGeometryBuilder.needsOuterPerimeter(4.0));
		assertTrue(SigilGeometryBuilder.needsOuterPerimeter(4.01));
		assertTrue(SigilGeometryBuilder.needsOuterPerimeter(20.0));
		float armStart = SigilGeometryBuilder.armingRingRadius(20.0, 0.0f);
		float armEnd = SigilGeometryBuilder.armingRingRadius(20.0, 1.0f);
		assertEquals(27.0f, armStart, 1.0E-4f);
		assertEquals(20.0f, armEnd, 1.0E-4f);
		assertTrue(SigilGeometryBuilder.armingRingAlpha(0.0f)
				> SigilGeometryBuilder.armingRingAlpha(0.7f));
		assertEquals(0.0f, SigilGeometryBuilder.armingRingAlpha(1.0f), 1.0E-6f);
	}

	@Test
	void sigilDecalLayersUseCrispPixelSamplingAndSyncedLifecycleMath() {
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(SigilGeometryBuilder.DECAL_OUTER_TEXTURE));
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(SigilGeometryBuilder.DECAL_MID_TEXTURE));
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(SigilGeometryBuilder.DECAL_INNER_TEXTURE));
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(SpellRenderPipelines.RING_MASK_TEXTURE));
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(SpellRenderPipelines.VFX_BURST_SHEET_TEXTURE));
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(SpellRenderPipelines.VFX_RING_PIXEL_TEXTURE));
		assertEquals("textures/spells/masks/alpha/sigil_decal_outer.png",
				SpellRenderPipelines.irisMaskTexture(SigilGeometryBuilder.DECAL_OUTER_TEXTURE).getPath());
		assertEquals(0.05f, SigilGeometryBuilder.spawnOpenScale(0.0f), 1.0E-5f);
		assertEquals(1.0f, SigilGeometryBuilder.spawnOpenScale(0.35f), 1.0E-4f);
		assertTrue(SigilGeometryBuilder.triggerCompressionScale(0.08f) < 0.9f);
		assertTrue(SigilGeometryBuilder.triggerCompressionScale(0.20f) > 1.05f);
		assertEquals(1.0f, SigilGeometryBuilder.triggerCompressionScale(0.40f), 1.0E-5f);
		assertTrue(SigilGeometryBuilder.triggerFlash(0.16f) > SigilGeometryBuilder.triggerFlash(0.38f));
		assertEquals(0.0f, SigilGeometryBuilder.triggerFlash(0.40f), 1.0E-6f);
		assertEquals(2.0f * 0.74f, SigilGeometryBuilder.decalBaseRadius(
				SigilGeometryBuilder.DecalLayer.MID, 2.0), 1.0E-5f);
		assertEquals(2.0f, SigilGeometryBuilder.decalBaseRadius(
				SigilGeometryBuilder.DecalLayer.INNER, 20.0), 1.0E-5f);
		assertEquals(0.65f, SigilGeometryBuilder.decalBaseRadius(
				SigilGeometryBuilder.DecalLayer.INNER, 0.5), 1.0E-5f);
		assertEquals(2.0f * 1.35f, SigilGeometryBuilder.shockwaveRadius(2.0, 1.0f), 1.0E-5f);
		assertEquals(2.0f * 0.20f, SigilGeometryBuilder.shockwaveRadius(2.0, 0.0f), 1.0E-5f);
		assertTrue(SigilGeometryBuilder.veilHeight(2.0, 1.0f) >= 0.55f);
		assertTrue(SigilGeometryBuilder.veilHeight(64.0, 2.0f) <= 0.85f);
	}

	@Test
	void wardModelScaleIsSublinearCappedAndWeighted() {
		float canonical = 0.8f + 0.35f * (float) Math.sqrt(2.0f);
		assertEquals(canonical, WardGeometryBuilder.modelScale(2.0, 1.0f), 1.0E-5f);
		assertTrue(WardGeometryBuilder.modelScale(20.0, 1.0f)
				< WardGeometryBuilder.modelScale(2.0, 1.0f) * 10.0f);
		assertEquals(3.0f, WardGeometryBuilder.modelScale(64.0, 1.0f), 1.0E-5f);
		assertEquals(3.0f * 1.35f, WardGeometryBuilder.modelScale(64.0, 2.0f), 1.0E-5f);
		assertEquals(3.0f * 0.75f, WardGeometryBuilder.modelScale(64.0, 0.5f), 1.0E-5f);
		assertEquals((0.8f + 0.35f * 0.01f) * 0.75f,
				WardGeometryBuilder.modelScale(0.0001, 0.75f), 1.0E-4f);
	}

	@Test
	void wardOrientationAndNearCameraCareAreBounded() {
		assertEquals(0.0f, WardGeometryBuilder.yawRadians(0.0, 0.0, 1.0), 1.0E-6f);
		assertEquals((float) (Math.PI / 2.0), WardGeometryBuilder.yawRadians(1.0, 0.0, 0.0), 1.0E-5f);
		assertEquals(0.0f, WardGeometryBuilder.pitchRadians(0.0, 0.0, 1.0), 1.0E-6f);
		float upPitch = WardGeometryBuilder.pitchRadians(0.0, 1.0, 0.0);
		assertTrue(upPitch < 0.0f);
		assertTrue(Math.abs(upPitch) <= WardGeometryBuilder.GENTLE_PITCH_LIMIT + 1.0E-6f);

		// Local +Z rotated by yaw + gentle pitch points along the outward vector.
		double dx = 1.0;
		double dy = 0.25;
		double dz = 0.5;
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		float yaw = WardGeometryBuilder.yawRadians(dx, dy, dz);
		float pitch = WardGeometryBuilder.pitchRadians(dx, dy, dz);
		org.joml.Vector3f rotated = new org.joml.Vector3f(0.0f, 0.0f, 1.0f)
				.rotate(new org.joml.Quaternionf().rotationY(yaw).rotateX(pitch));
		assertEquals((float) (dx / length), rotated.x, 1.0E-4f);
		assertEquals((float) (dy / length), rotated.y, 1.0E-4f);
		assertEquals((float) (dz / length), rotated.z, 1.0E-4f);

		assertEquals(WardGeometryBuilder.NEAR_ALPHA_FLOOR,
				WardGeometryBuilder.nearCameraAlpha(0.1), 1.0E-6f);
		assertEquals(1.0f, WardGeometryBuilder.nearCameraAlpha(2.5), 1.0E-6f);
		assertTrue(WardGeometryBuilder.nearCameraAlpha(0.9)
				> WardGeometryBuilder.nearCameraAlpha(0.6));
		assertTrue(WardGeometryBuilder.nearCameraDrop(0.8)
				> WardGeometryBuilder.nearCameraDrop(1.6));
		assertEquals(0.0f, WardGeometryBuilder.nearCameraDrop(3.0), 1.0E-6f);
		assertTrue(WardGeometryBuilder.nearCameraPush(0.8)
				> WardGeometryBuilder.nearCameraPush(1.8));
		assertTrue(WardGeometryBuilder.rippleRadius(6.0, 1.0f, 0.0f)
				< WardGeometryBuilder.rippleRadius(6.0, 1.0f, 1.0f));
		assertTrue(WardGeometryBuilder.rippleAlpha(0.1f)
				> WardGeometryBuilder.rippleAlpha(0.8f));
	}

	// ---------- Animation lifecycle mapping ----------

	@Test
	void animationPhasesTransitionSpawnIdleTriggerAndBack() {
		assertEquals(GeckoAnimationState.Phase.SPAWN,
				GeckoAnimationState.phaseFor("sigil_rings", 0.0f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.SPAWN,
				GeckoAnimationState.phaseFor("sigil_rings", 0.34f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.IDLE,
				GeckoAnimationState.phaseFor("sigil_rings", 0.35f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.TRIGGER,
				GeckoAnimationState.phaseFor("sigil_rings", 1.0f, 0.0f, false));
		assertEquals(GeckoAnimationState.Phase.TRIGGER,
				GeckoAnimationState.phaseFor("sigil_rings", 1.0f, 0.39f, false));
		assertEquals(GeckoAnimationState.Phase.IDLE,
				GeckoAnimationState.phaseFor("sigil_rings", 1.0f, 0.40f, false));
		assertEquals(GeckoAnimationState.Phase.SPAWN,
				GeckoAnimationState.phaseFor("ward_plate", 0.29f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.IDLE,
				GeckoAnimationState.phaseFor("ward_plate", 0.30f, -1.0f, false));
		assertEquals(GeckoAnimationState.Phase.TRIGGER,
				GeckoAnimationState.phaseFor("ward_plate", 1.0f, 0.10f, true),
				"Ward block recoil trigger must still play during its END dissolve");
	}

	// ---------- Single dispatch + manager/hybrid lifecycle ----------

	@Test
	void sigilAndWardAreOwnedExclusivelyAndRunFullLifecycle() {
		assertTrue(ActiveSpellVfxManager.ownsForm("sigil"));
		assertTrue(ActiveSpellVfxManager.ownsForm("ward"));
		assertTrue(ActiveSpellVfxClient.ownsForm("voicesorcery:sigil"));
		assertTrue(ActiveSpellVfxClient.ownsForm("ward"));
		assertTrue(ActiveSpellVfxManager.ownsForm("skyfall"));
		assertTrue(ActiveSpellVfxManager.ownsForm("aura"));

		FormVisualManager legacy = new FormVisualManager();
		ActiveSpellVfxManager active = new ActiveSpellVfxManager();
		assertTrue(FormVisualClient.route(legacy, active,
				start(1L, "sigil", "rime", 3, 64, -2, 0, 0, 0, 20.0, 200, 20, 10, 4, 9.0),
				10L, VfxDetail.FULL, 0.0, 64.0, 0.0));
		assertEquals(1, active.activeCount());
		assertEquals(0, legacy.activeCount());
		ActiveSpellVfxManager.ActiveVisual sigil = active.activeVisual(1L);
		assertNotNull(sigil);
		assertTrue(sigil.isSigil());
		assertEquals(20, sigil.delayTicks());
		assertEquals(10, sigil.intervalTicks());
		assertEquals(64.0, sigil.cullDistance(), 1.0E-9);

		SpellRenderState.Snapshot snapshot = active.extract(10L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 10L);
		assertEquals(1, snapshot.items().size());
		SpellRenderState.Item item = snapshot.items().get(0);
		assertEquals(SpellRenderState.Kind.SIGIL, item.kind());
		assertEquals(20, item.delayTicks());
		assertEquals(-1.0f, item.triggerAgeSeconds(), 1.0E-6f);
		float sigilBase = 0.75f + 0.14f * (float) Math.sqrt(20.0);
		assertEquals(SigilGeometryBuilder.modelScale(20.0, item.weightScale()),
				sigilBase * 1.23f, 1.0E-4f);

		// PULSE triggers the GeckoLib trigger clip and emits a bounded ripple one-shot.
		assertTrue(active.accept(action(1L, FormVisualS2C.Action.PULSE, "sigil", "rime",
				3, 64, -2, 0, 0, 0, 20.0, 10, 0, 4, 9.0), 30L, VfxDetail.FULL));
		SpellRenderState.Snapshot triggered = active.extract(31L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 31L);
		SpellRenderState.Item triggeredSigil = triggered.items().stream()
				.filter(i -> i.kind() == SpellRenderState.Kind.SIGIL).findFirst().orElseThrow();
		assertEquals(1.5f / 20.0f, triggeredSigil.triggerAgeSeconds(), 1.0E-5f);
		assertTrue(triggered.items().stream().anyMatch(i -> i.kind() == SpellRenderState.Kind.IMPACT
				&& i.form().equals("sigil")));

		// END keeps the visual through a bounded collapse/fade dissolve.
		assertTrue(active.accept(action(1L, FormVisualS2C.Action.END, "sigil", "rime",
				3, 64, -2, 0, 0, 0, 20.0, 0, 0, 4, 9.0), 40L, VfxDetail.FULL));
		assertEquals(1, active.activeCount());
		SpellRenderState.Snapshot ending = active.extract(42L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 42L);
		SpellRenderState.Item endingSigil = ending.items().stream()
				.filter(i -> i.kind() == SpellRenderState.Kind.SIGIL).findFirst().orElseThrow();
		assertTrue(endingSigil.ending());
		assertTrue(endingSigil.progress() > 0.0f && endingSigil.progress() < 1.0f);
		active.tick(50L, VfxDetail.FULL);
		assertNull(active.activeVisual(1L));
	}

	@Test
	void wardFollowsCasterPositionDirectionAndTriggersBlockRecoil() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(start(7L, "ward", "ember", 0, 64, 0, 1, 0, 0,
				6.0, 100, 0, 20, 3, 8.0), 1L, VfxDetail.FULL));
		ActiveSpellVfxManager.ActiveVisual ward = manager.activeVisual(7L);
		assertNotNull(ward);
		assertTrue(ward.isWard());
		assertEquals(1.0, ward.dx(), 1.0E-9);
		assertEquals(64.0, ward.cullDistance(), 1.0E-9);

		// Ward PULSE updates position/direction and triggers the recoil clip.
		assertTrue(manager.accept(action(7L, FormVisualS2C.Action.PULSE, "ward", "ember",
				5, 64, 2, 0, 0, 1, 6.0, 20, 0, 3, 8.0), 20L, VfxDetail.FULL));
		ward = manager.activeVisual(7L);
		assertNotNull(ward);
		assertEquals(5.0, ward.x(), 1.0E-9);
		assertEquals(2.0, ward.z(), 1.0E-9);
		assertEquals(0.0, ward.dx(), 1.0E-9);
		assertEquals(1.0, ward.dz(), 1.0E-9);

		SpellRenderState.Snapshot snapshot = manager.extract(21L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 21L);
		SpellRenderState.Item wardItem = snapshot.items().stream()
				.filter(i -> i.kind() == SpellRenderState.Kind.WARD).findFirst().orElseThrow();
		assertEquals(1.5f / 20.0f, wardItem.triggerAgeSeconds(), 1.0E-5f);
		SpellRenderState.Item ripple = snapshot.items().stream()
				.filter(i -> i.kind() == SpellRenderState.Kind.IMPACT
						&& i.form().equals("ward")).findFirst().orElseThrow();
		assertEquals(0.0, ripple.dx(), 1.0E-9);
		assertEquals(1.0, ripple.dz(), 1.0E-9);

		// IMPACT updates facing toward the attacker and triggers again.
		assertTrue(manager.accept(action(7L, FormVisualS2C.Action.IMPACT, "ward", "ember",
				5, 64, 2, 1, 0, 0, 6.0, 0, 0, 3, 8.0), 25L, VfxDetail.FULL));
		assertEquals(1.0, manager.activeVisual(7L).dx(), 1.0E-9);
		assertEquals(0.0, manager.activeVisual(7L).dz(), 1.0E-9);
		assertTrue(manager.accept(action(7L, FormVisualS2C.Action.END, "ward", "ember",
				5, 64, 2, 1, 0, 0, 6.0, 0, 0, 3, 8.0), 30L, VfxDetail.FULL));
		assertTrue(manager.extract(34L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 34L)
				.items().stream().anyMatch(i -> i.kind() == SpellRenderState.Kind.WARD && i.ending()));
		manager.tick(41L, VfxDetail.FULL);
		assertNull(manager.activeVisual(7L));
	}

	// ---------- Bounded full-area particles + detail tiers + culling ----------

	@Test
	void sigilAndWardParticlesSpanResolvedExtentAndRespectDetailBudgets() {
		for (VfxDetail detail : List.of(VfxDetail.FULL, VfxDetail.REDUCED)) {
			ActiveSpellVfxManager sigil = new ActiveSpellVfxManager();
			assertTrue(sigil.accept(start(11L, "sigil", "quake", 0, 64, 0, 0, 0, 0,
					20.0, 200, 0, 20, 3, 8.0), 1L, detail));
			double maxRadial = 0.0;
			int total = 0;
			for (long tick = 1L; tick <= 5L; tick++) {
				List<ActiveSpellVfxManager.ParticleSpawn> particles = sigil.tick(tick, detail);
				assertTrue(particles.size() <= ActiveSpellVfxManager.maxParticlesPerTick(detail));
				total += particles.size();
				for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
					double radial = Math.hypot(spawn.x(), spawn.z());
					assertTrue(radial <= 20.05, "sigil particles stay inside resolved radius: " + radial);
					maxRadial = Math.max(maxRadial, radial);
				}
			}
			assertTrue(total > 0, "sigil emits particles under " + detail);
			assertTrue(maxRadial >= 8.0, "sigil particles span full resolved area: " + maxRadial);
		}

		ActiveSpellVfxManager ward = new ActiveSpellVfxManager();
		assertTrue(ward.accept(start(12L, "ward", "rime", 0, 64, 0, 0, 0, 1,
				12.0, 100, 0, 20, 3, 8.0), 1L, VfxDetail.FULL));
		double maxRadial = 0.0;
		for (long tick = 1L; tick <= 8L; tick++) {
			List<ActiveSpellVfxManager.ParticleSpawn> particles = ward.tick(tick, VfxDetail.FULL);
			for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
				double radial = Math.hypot(spawn.x(), spawn.y() - 65.0 - 0.0);
				maxRadial = Math.max(maxRadial, radial);
			}
		}
		assertTrue(maxRadial >= 6.0, "ward particles span resolved extent: " + maxRadial);

		ActiveSpellVfxManager off = new ActiveSpellVfxManager();
		assertFalse(off.accept(start(13L, "ward", "rime", 0, 64, 0, 0, 0, 1,
				12.0, 100, 0, 20, 3, 8.0), 1L, VfxDetail.OFF));
		assertEquals(0, off.activeCount());
		assertEquals(0, ActiveSpellVfxManager.maxParticlesPerTick(VfxDetail.OFF));

		ActiveSpellVfxManager far = new ActiveSpellVfxManager();
		far.accept(start(14L, "sigil", "rime", 0, 64, 0, 0, 0, 0,
				64.0, 200, 0, 20, 2, 8.0), 1L, VfxDetail.FULL);
		assertEquals(80.0, far.activeVisual(14L).cullDistance(), 1.0E-9);
		assertTrue(far.extract(1L, 0.5f, VfxDetail.FULL, 100.0, 64.0, 0.0, 1L).isEmpty(),
				"visual beyond max(64, reach + 16) is culled");
	}

	// ---------- Ward server emission + GeckoLib asset wiring ----------

	@Test
	void wardServerBuildersCarryResolvedEnvelopeAndFacingDirection() {
		Vec3 center = new Vec3(4.0, 65.0, -3.0);
		Vec3 direction = new Vec3(3.0, 0.0, 4.0);
		FormVisualS2C start = FormVisualEvents.wardStart(51L, WordRegistry.EMBER, null,
				center, direction, 7.5, 120, 5, 14.25);
		assertEquals("ward", start.form());
		assertEquals(FormVisualS2C.Action.START, start.action());
		assertEquals(7.5, start.radius(), 1.0E-9);
		assertEquals(120, start.durationTicks());
		assertEquals(5, start.weight());
		assertEquals(14.25, start.visualMagnitude());
		assertEquals(0.6, start.dx(), 1.0E-9);
		assertEquals(0.8, start.dz(), 1.0E-9);

		FormVisualS2C pulse = FormVisualEvents.wardPulse(51L, WordRegistry.RIME, null,
				center, direction, 7.5, 20, 5, 14.25);
		assertEquals(FormVisualS2C.Action.PULSE, pulse.action());
		assertEquals(20, pulse.intervalTicks());
		assertEquals(0.6, pulse.dx(), 1.0E-9);

		FormVisualS2C impact = FormVisualEvents.wardImpact(51L, WordRegistry.RIME, null,
				center, direction, 7.5, 2, 5, 14.25);
		assertEquals(FormVisualS2C.Action.IMPACT, impact.action());
		assertEquals(7.5, impact.radius(), 1.0E-9);
		assertEquals(0.8, impact.dz(), 1.0E-9);

		FormVisualS2C end = FormVisualEvents.wardEnd(51L, WordRegistry.RIME, null,
				center, direction, 7.5, 5, 14.25);
		assertEquals(FormVisualS2C.Action.END, end.action());
		assertEquals(5, end.weight());
		assertEquals(0.6, end.dx(), 1.0E-9);

		FormVisualS2C fallback = FormVisualEvents.wardStart(52L, null, null,
				null, null, 999.0, 999999, 999, 1.0E9);
		assertEquals(0.0, fallback.x(), 1.0E-9);
		assertEquals(1.0, fallback.dz(), 1.0E-9);
		assertEquals(FormVisualS2C.MAX_RADIUS, fallback.radius(), 1.0E-9);
		assertEquals(FormVisualS2C.MAX_DURATION_TICKS, fallback.durationTicks());
		assertEquals(FormVisualS2C.MAX_WEIGHT, fallback.weight());
		assertEquals(FormVisualS2C.MAX_VISUAL_MAGNITUDE, fallback.visualMagnitude());
	}

	@Test
	void wardResolvedExtentFallsBackAndClamps() {
		assertEquals(WardManager.DEFAULT_VISUAL_EXTENT,
				WardManager.resolveVisualExtent(null, null), 1.0E-9);
		dev.voicesorcery.spell.plan.ResolvedOperation small = new dev.voicesorcery.spell.plan.ResolvedOperation(
				"ward", null, null, dev.voicesorcery.program.model.ShapeKind.SELF, 6.5, 6.5,
				0.0, 0.0, 0.0, 0.0, 1, 0.0, 0, 0, 0, 1, 1, 0.0,
				dev.voicesorcery.spell.plan.ResolvedBurst.disabled(), WordRegistry.EMBER, null,
				1.0, 3.0);
		assertEquals(6.5, WardManager.resolveVisualExtent(small, null), 1.0E-9);
		dev.voicesorcery.spell.plan.ResolvedOperation huge = new dev.voicesorcery.spell.plan.ResolvedOperation(
				"ward", null, null, dev.voicesorcery.program.model.ShapeKind.SELF, 999.0, 999.0,
				0.0, 0.0, 0.0, 0.0, 1, 0.0, 0, 0, 0, 1, 1, 0.0,
				dev.voicesorcery.spell.plan.ResolvedBurst.disabled(), WordRegistry.EMBER, null,
				1.0, 3.0);
		assertEquals(FormVisualS2C.MAX_RADIUS, WardManager.resolveVisualExtent(huge, null), 1.0E-9);
	}

	@Test
	void geckoRendererMapsAllFourHybridFormsAndRuntimeAssetsExist() throws Exception {
		assertEquals("sigil_rings", SpellGeckoRenderer.modelIdForForm("sigil"));
		assertEquals("ward_plate", SpellGeckoRenderer.modelIdForForm("voicesorcery:ward"));
		assertEquals("skyfall_meteor", SpellGeckoRenderer.modelIdForForm("skyfall"));
		assertEquals("aura_shards", SpellGeckoRenderer.modelIdForForm("aura"));
		assertNull(SpellGeckoRenderer.modelIdForForm("beam"));
		assertNull(SpellGeckoRenderer.modelIdForForm(null));

		ClassLoader loader = getClass().getClassLoader();
		for (String resource : List.of(
				"assets/voicesorcery/geckolib/models/spells/sigil_rings.geo.json",
				"assets/voicesorcery/geckolib/models/spells/skyfall_meteor.geo.json",
				"assets/voicesorcery/geckolib/models/spells/ward_plate.geo.json",
				"assets/voicesorcery/geckolib/models/spells/aura_shards.geo.json",
				"assets/voicesorcery/geckolib/animations/spells/sigil_rings.animation.json",
				"assets/voicesorcery/geckolib/animations/spells/skyfall_meteor.animation.json",
				"assets/voicesorcery/geckolib/animations/spells/ward_plate.animation.json",
				"assets/voicesorcery/geckolib/animations/spells/aura_shards.animation.json",
				"assets/voicesorcery/textures/spells/models/sigil_rings.png",
				"assets/voicesorcery/textures/spells/models/skyfall_meteor.png",
				"assets/voicesorcery/textures/spells/models/ward_plate.png",
				"assets/voicesorcery/textures/spells/models/aura_shards.png")) {
			try (InputStream input = loader.getResourceAsStream(resource)) {
				assertNotNull(input, "expected GeckoLib runtime asset: " + resource);
				assertTrue(input.read() >= 0);
			}
		}
	}
}

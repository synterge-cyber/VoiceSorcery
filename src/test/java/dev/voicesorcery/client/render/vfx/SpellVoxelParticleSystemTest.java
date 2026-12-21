package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.FlipbookSprite;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.Sheet;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.Tone;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.VoxelParticle;
import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pure-Java invariants for the Phase R2 voxel micro-cube and flipbook pools. */
class SpellVoxelParticleSystemTest {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	private static VoxelParticle voxelAt(double x, Tone tone) {
		VoxelParticle p = new VoxelParticle();
		p.x = x;
		p.y = 64.0;
		p.z = 0.0;
		p.tone = tone;
		p.profile = EffectVfxRegistry.FALLBACK;
		return p;
	}

	private static FlipbookSprite spriteAt(double x) {
		FlipbookSprite s = new FlipbookSprite();
		s.x = x;
		s.y = 64.0;
		s.z = 0.0;
		s.profile = EffectVfxRegistry.FALLBACK;
		return s;
	}

	@Test
	void poolCapsMatchDetailTiersAndEvictOldestCleanly() {
		assertEquals(768, SpellVoxelParticleSystem.MAX_VOXELS);
		assertEquals(256, SpellVoxelParticleSystem.MAX_VOXELS_REDUCED);
		assertEquals(128, SpellVoxelParticleSystem.MAX_SPRITES);
		assertEquals(48, SpellVoxelParticleSystem.MAX_SPRITES_REDUCED);
		assertEquals(768, SpellVoxelParticleSystem.maxVoxels(VfxDetail.FULL));
		assertEquals(256, SpellVoxelParticleSystem.maxVoxels(VfxDetail.REDUCED));
		assertEquals(0, SpellVoxelParticleSystem.maxVoxels(VfxDetail.OFF));
		assertEquals(128, SpellVoxelParticleSystem.maxSprites(VfxDetail.FULL));
		assertEquals(48, SpellVoxelParticleSystem.maxSprites(VfxDetail.REDUCED));
		assertEquals(0, SpellVoxelParticleSystem.maxSprites(VfxDetail.OFF));

		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		system.setDetail(VfxDetail.FULL);
		for (int i = 0; i < 800; i++) {
			assertTrue(system.addVoxel(voxelAt(i, Tone.MID)));
		}
		assertEquals(768, system.voxelCount());
		assertEquals(32.0, system.voxels().get(0).x, 0.0,
				"oldest 32 voxels must be evicted first");
		assertEquals(799.0, system.voxels().get(767).x, 0.0);

		for (int i = 0; i < 200; i++) {
			assertTrue(system.addSprite(spriteAt(i)));
		}
		assertEquals(128, system.spriteCount());
		assertEquals(72.0, system.sprites().get(0).x, 0.0);
		assertEquals(199.0, system.sprites().get(127).x, 0.0);

		// Reducing the tier trims the oldest entries immediately.
		system.setDetail(VfxDetail.REDUCED);
		assertEquals(256, system.voxelCount());
		assertEquals(48, system.spriteCount());
		assertEquals(544.0, system.voxels().get(0).x, 0.0);
		assertEquals(152.0, system.sprites().get(0).x, 0.0);

		// Adding at the cap evicts the new oldest.
		assertTrue(system.addVoxel(voxelAt(1000.0, Tone.CORE)));
		assertEquals(256, system.voxelCount());
		assertEquals(545.0, system.voxels().get(0).x, 0.0);
		assertEquals(1000.0, system.voxels().get(255).x, 0.0);
		assertTrue(system.addSprite(spriteAt(1000.0)));
		assertEquals(48, system.spriteCount());
		assertEquals(153.0, system.sprites().get(0).x, 0.0);

		// OFF caps at zero, clears both pools and rejects new spawns.
		system.setDetail(VfxDetail.OFF);
		assertEquals(0, system.voxelCount());
		assertEquals(0, system.spriteCount());
		assertFalse(system.addVoxel(voxelAt(1.0, Tone.MID)));
		assertFalse(system.addSprite(spriteAt(1.0)));
		assertEquals(0, system.emitBeamHelixVoxels(1L, 1L, EffectVfxRegistry.resolvePath("ember"),
				0, 64, 0, 0, 0, 1, 4, 8, 0.2, 64));
		assertEquals(0, system.emitFlipbook(1L, 1L, EffectVfxRegistry.resolvePath("ember"),
				0, 64, 0, Sheet.SPARK, 1.0f, 0.3f, true, true, 64));
	}

	@Test
	void cullsSpawnsBeyondExtentAwareCullDistance() {
		assertEquals(64.0, SpellVoxelParticleSystem.cullDistanceFor(0.0), 0.0);
		assertEquals(64.0, SpellVoxelParticleSystem.cullDistanceFor(40.0), 0.0);
		assertEquals(116.0, SpellVoxelParticleSystem.cullDistanceFor(100.0), 0.0);

		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		system.setDetail(VfxDetail.FULL);
		system.setViewer(0.0, 64.0, 0.0);
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		assertEquals(0, system.emitFlipbook(1L, 1L, ember,
				64.1, 64.0, 0.0, Sheet.SPARK, 1.0f, 0.3f, true, true, 0.0),
				"spawn beyond max(64, reach+16) must be culled");
		assertEquals(1, system.emitFlipbook(1L, 2L, ember,
				64.0, 64.0, 0.0, Sheet.SPARK, 1.0f, 0.3f, true, true, 0.0),
				"exact boundary is inside cull distance");
		assertEquals(1, system.emitFlipbook(1L, 3L, ember,
				110.0, 64.0, 0.0, Sheet.SPARK, 1.0f, 0.3f, true, true, 100.0),
				"reach 100 extends cull distance to 116");
		assertEquals(0, system.emitFlipbook(1L, 4L, ember,
				120.0, 64.0, 0.0, Sheet.SPARK, 1.0f, 0.3f, true, true, 100.0),
				"spawn beyond reach+16 is culled");
		assertEquals(0, system.emitRadialVoxelBurst(9L, 1L, ember,
				200.0, 64.0, 0.0, 2.0, 20, 0.0),
				"distant burst center culls every voxel");
		// Invalid viewer disables culling.
		system.setViewer(Double.NaN, Double.NaN, Double.NaN);
		assertEquals(1, system.emitFlipbook(1L, 5L, ember,
				500.0, 64.0, 0.0, Sheet.SPARK, 1.0f, 0.3f, true, true, 0.0));
	}

	@Test
	void flipbookSelectionSnapsCrisplyAcrossAllEightFrames() {
		assertEquals(0, FlipbookSprite.frameAt(0.0f));
		assertEquals(0, FlipbookSprite.frameAt(0.03f));
		assertEquals(0, FlipbookSprite.frameAt(0.1249f));
		assertEquals(1, FlipbookSprite.frameAt(0.125f));
		assertEquals(2, FlipbookSprite.frameAt(0.25f));
		assertEquals(4, FlipbookSprite.frameAt(0.5f));
		assertEquals(5, FlipbookSprite.frameAt(0.749f));
		assertEquals(7, FlipbookSprite.frameAt(0.875f));
		assertEquals(7, FlipbookSprite.frameAt(0.99f));
		assertEquals(7, FlipbookSprite.frameAt(1.0f));
		assertEquals(0, FlipbookSprite.frameAt(Float.NaN));
		assertEquals(0, FlipbookSprite.frameAt(-1.0f));
		assertEquals(7, FlipbookSprite.frameAt(9.0f));
		for (int frame = 0; frame < 8; frame++) {
			float lower = frame / 8.0f + 0.0001f;
			float upper = (frame + 1) / 8.0f - 0.0001f;
			assertEquals(frame, FlipbookSprite.frameAt(lower));
			assertEquals(frame, FlipbookSprite.frameAt(upper));
		}
		FlipbookSprite sprite = new FlipbookSprite();
		sprite.ageSec = 0.5f;
		sprite.prevAgeSec = 0.5f;
		sprite.lifetimeSec = 1.0f;
		assertEquals(4, sprite.frame(), "progress 0.5 selects frame 4");
		sprite.prevAgeSec = sprite.ageSec = 0.99f;
		assertEquals(7, sprite.frame(), "progress 0.99 selects frame 7");
		assertEquals(0, sprite.dissolveAt(0.5f), 0.0f);
		assertTrue(sprite.dissolveAt(0.99f) > 0.9f);
		sprite.dissolveTail = false;
		assertEquals(0.0f, sprite.dissolveAt(0.99f), 0.0f);
	}

	@Test
	void scaleEnvelopePopsInHoldsThenShrinksCrisply() {
		assertEquals(0.0f, SpellVoxelParticleSystem.scaleEnvelope(0.0f), 1.0E-6f);
		assertEquals(0.5f, SpellVoxelParticleSystem.scaleEnvelope(0.04f), 1.0E-5f);
		assertEquals(1.0f, SpellVoxelParticleSystem.scaleEnvelope(0.08f), 1.0E-6f);
		assertEquals(1.0f, SpellVoxelParticleSystem.scaleEnvelope(0.30f), 0.0f);
		assertEquals(1.0f, SpellVoxelParticleSystem.scaleEnvelope(0.65f), 1.0E-6f);
		assertEquals(0.5f, SpellVoxelParticleSystem.scaleEnvelope(0.825f), 1.0E-5f);
		assertEquals(0.0f, SpellVoxelParticleSystem.scaleEnvelope(1.0f), 1.0E-6f);
		float previous = -1.0f;
		for (int i = 0; i <= 8; i++) {
			float value = SpellVoxelParticleSystem.scaleEnvelope(i / 100.0f);
			assertTrue(value >= previous, "pop-in envelope must rise monotonically");
			previous = value;
		}
		previous = 1.0f;
		for (int i = 65; i <= 100; i++) {
			float value = SpellVoxelParticleSystem.scaleEnvelope(i / 100.0f);
			assertTrue(value <= previous + 1.0E-6f, "shrink envelope must fall monotonically");
			previous = value;
		}
		VoxelParticle p = new VoxelParticle();
		p.baseScale = 0.20f;
		p.ageSec = 0.5f;
		p.prevAgeSec = 0.5f;
		p.lifetimeSec = 1.0f;
		assertEquals(0.20f, p.currentScale(0.5f), 1.0E-6f);
		p.ageSec = 0.825f;
		p.prevAgeSec = 0.825f;
		assertEquals(0.10f, p.currentScale(0.5f), 1.0E-5f);

		// addVoxel enforces the 0.03..0.28 block scale and drag bounds.
		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		VoxelParticle huge = voxelAt(0, Tone.MID);
		huge.baseScale = 9.0f;
		huge.drag = 2.0;
		system.addVoxel(huge);
		assertEquals(0.28f, huge.baseScale, 1.0E-6f);
		assertEquals(0.98, huge.drag, 1.0E-6);
		VoxelParticle tiny = voxelAt(0, Tone.MID);
		tiny.baseScale = 0.001f;
		tiny.drag = 0.1;
		system.addVoxel(tiny);
		assertEquals(0.03f, tiny.baseScale, 1.0E-6f);
		assertEquals(0.84, tiny.drag, 1.0E-6);
	}

	@Test
	void radialBurstPresetsFollowPerEffectPhysics() {
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		EffectVfxProfile gale = EffectVfxRegistry.resolvePath("gale");
		EffectVfxProfile quake = EffectVfxRegistry.resolvePath("quake");
		EffectVfxProfile rime = EffectVfxRegistry.resolvePath("rime");
		EffectVfxProfile vortex = EffectVfxRegistry.resolvePath("vortex");
		EffectVfxProfile shock = EffectVfxRegistry.resolvePath("shock");
		EffectVfxProfile rend = EffectVfxRegistry.resolvePath("rend");
		assertNotNull(ember);
		assertNotNull(gale);
		assertNotNull(quake);
		assertNotNull(rime);
		assertNotNull(vortex);
		assertNotNull(shock);
		assertNotNull(rend);

		for (EffectVfxProfile buoyant : new EffectVfxProfile[] { ember, gale }) {
			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			int spawned = system.emitRadialVoxelBurst(11L, 21L, buoyant, 0, 64, 0, 3.0, 80, 64.0);
			assertTrue(spawned > 0);
			for (VoxelParticle p : system.voxels()) {
				assertTrue(p.gravity < 0.0, "ember/gale burst must be buoyant");
				assertTrue(p.drag >= 0.84 && p.drag <= 0.98);
			}
		}
		for (EffectVfxProfile dropping : new EffectVfxProfile[] { quake, rime }) {
			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			system.emitRadialVoxelBurst(12L, 22L, dropping, 0, 64, 0, 3.0, 80, 64.0);
			assertFalse(system.voxels().isEmpty());
			for (VoxelParticle p : system.voxels()) {
				assertTrue(p.gravity > 0.0, "quake/rime burst must drop under gravity");
			}
		}

		// Vortex: brief inward swirl then outward snap around the center.
		SpellVoxelParticleSystem vortexSystem = new SpellVoxelParticleSystem();
		vortexSystem.emitRadialVoxelBurst(13L, 23L, vortex, 0, 64, 0, 3.0, 60, 64.0);
		assertFalse(vortexSystem.voxels().isEmpty());
		double initialDistance = 0.0;
		for (VoxelParticle p : vortexSystem.voxels()) {
			assertEquals(0.0, p.gravity, 0.0);
			assertTrue(p.vortexSnapSec > 0.0);
			initialDistance += Math.hypot(p.x, p.z);
		}
		vortexSystem.tick(0.05f, VfxDetail.FULL);
		double inwardDistance = 0.0;
		for (VoxelParticle p : vortexSystem.voxels()) {
			inwardDistance += Math.hypot(p.x, p.z);
			assertFalse(p.isVortexSnapped(), "snap must wait for the inward swirl");
		}
		assertTrue(inwardDistance < initialDistance,
				"vortex cubes must swirl inward before snapping outward");
		for (int i = 0; i < 4; i++) {
			vortexSystem.tick(0.05f, VfxDetail.FULL);
		}
		double snappedDistance = 0.0;
		for (VoxelParticle p : vortexSystem.voxels()) {
			assertTrue(p.isVortexSnapped(), "vortex cubes snap outward by 0.25s");
			snappedDistance += Math.hypot(p.x, p.z);
			double radialDot = p.x * p.vx + p.z * p.vz;
			assertTrue(radialDot > 0.0, "snapped vortex cube velocity points outward");
		}
		assertTrue(snappedDistance > inwardDistance,
				"outward snap must expand beyond the inward swirl radius");
		boolean darkCorePresent = false;
		for (VoxelParticle p : vortexSystem.voxels()) {
			if (p.tone == Tone.DARK_CORE) {
				darkCorePresent = true;
			}
		}
		assertTrue(darkCorePresent, "non-additive vortex burst must include DARK_CORE cubes");

		// Shock: erratic high-speed sparks with rapid tumble.
		SpellVoxelParticleSystem shockSystem = new SpellVoxelParticleSystem();
		shockSystem.emitRadialVoxelBurst(14L, 24L, shock, 0, 64, 0, 3.0, 80, 64.0);
		double maxSpeed = 0.0;
		double maxSpin = 0.0;
		for (VoxelParticle p : shockSystem.voxels()) {
			double speed = Math.sqrt(p.vx * p.vx + p.vy * p.vy + p.vz * p.vz);
			maxSpeed = Math.max(maxSpeed, speed);
			maxSpin = Math.max(maxSpin, Math.max(Math.abs(p.rotSpeedX),
					Math.max(Math.abs(p.rotSpeedY), Math.abs(p.rotSpeedZ))));
		}
		assertTrue(maxSpeed > 8.0, "shock sparks must be high-speed");
		assertTrue(maxSpin > 10.0, "shock sparks must tumble erratically");

		// Rend: flat disc-biased slash debris with dark obsidian cubes.
		SpellVoxelParticleSystem rendSystem = new SpellVoxelParticleSystem();
		rendSystem.emitRadialVoxelBurst(15L, 25L, rend, 0, 64, 0, 3.0, 80, 64.0);
		boolean rendDarkCore = false;
		for (VoxelParticle p : rendSystem.voxels()) {
			assertTrue(Math.abs(p.y - 64.0) <= 0.06 * 3.0 + 1.0E-4,
					"rend debris spawns in a flat disc around the center plane");
			assertTrue(p.gravity > 0.0);
			assertTrue(Math.hypot(p.vx, p.vz) > Math.abs(p.vy),
					"rend velocity is disc-biased horizontally");
			if (p.tone == Tone.DARK_CORE) {
				rendDarkCore = true;
			}
		}
		assertTrue(rendDarkCore, "non-additive rend burst must include DARK_CORE cubes");
	}

	@Test
	void beamHelixUsesToneSplitAndSpiralingOrbit() {
		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		int spawned = system.emitBeamHelixVoxels(42L, 7L, ember,
				0, 64, 0, 0, 0, 1, 4.0, 100, 0.18, 64.0);
		assertEquals(100, spawned);
		Map<Tone, Integer> counts = new EnumMap<>(Tone.class);
		for (VoxelParticle p : system.voxels()) {
			counts.merge(p.tone, 1, Integer::sum);
			assertTrue(p.hasOrbit, "beam helix voxels must use axis-orbit motion");
			assertTrue(p.angularVel != 0.0);
			assertTrue(p.orbitRadius > 0.0 && p.orbitRadius <= 0.18);
			assertTrue(p.baseScale >= 0.03f && p.baseScale <= 0.28f);
			assertTrue(p.drag >= 0.84 && p.drag <= 0.98);
		}
		assertEquals(35, counts.getOrDefault(Tone.EDGE, 0), "~35% vibrant EDGE");
		assertEquals(35, counts.getOrDefault(Tone.MID, 0), "~35% saturated MID");
		assertEquals(30, counts.getOrDefault(Tone.CORE, 0), "~30% hot CORE");
		assertEquals(0, counts.getOrDefault(Tone.DARK_CORE, 0));

		// Orbit motion updates position and tumble rotation over a tick.
		VoxelParticle first = system.voxels().get(0);
		double startX = first.x;
		double startY = first.y;
		double startZ = first.z;
		double startRotX = first.rotX;
		system.tick(0.05f, VfxDetail.FULL);
		assertTrue(Math.abs(first.x - startX) + Math.abs(first.y - startY)
				+ Math.abs(first.z - startZ) > 1.0E-4, "orbit must move cube positions");
		assertTrue(Math.abs(first.rotX - startRotX) > 1.0E-4, "cubes must tumble");

		// Non-additive Effects replace the 35% EDGE slice with DARK_CORE.
		SpellVoxelParticleSystem darkSystem = new SpellVoxelParticleSystem();
		EffectVfxProfile vortex = EffectVfxRegistry.resolvePath("vortex");
		darkSystem.emitBeamHelixVoxels(43L, 7L, vortex,
				0, 64, 0, 0, 0, 1, 4.0, 100, 0.18, 64.0);
		Map<Tone, Integer> darkCounts = new EnumMap<>(Tone.class);
		for (VoxelParticle p : darkSystem.voxels()) {
			darkCounts.merge(p.tone, 1, Integer::sum);
		}
		assertEquals(35, darkCounts.getOrDefault(Tone.DARK_CORE, 0));
		assertEquals(35, darkCounts.getOrDefault(Tone.MID, 0));
		assertEquals(30, darkCounts.getOrDefault(Tone.CORE, 0));
		assertEquals(0, darkCounts.getOrDefault(Tone.EDGE, 0));
	}

	@Test
	void emittersAreDeterministicPerVisualIdAndTick() {
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		SpellVoxelParticleSystem first = new SpellVoxelParticleSystem();
		SpellVoxelParticleSystem second = new SpellVoxelParticleSystem();
		first.emitBeamHelixVoxels(900L, 33L, ember,
				1, 64, 2, 0, 0, 1, 3.0, 24, 0.2, 64.0);
		second.emitBeamHelixVoxels(900L, 33L, ember,
				1, 64, 2, 0, 0, 1, 3.0, 24, 0.2, 64.0);
		assertEquals(first.voxelCount(), second.voxelCount());
		for (int i = 0; i < first.voxelCount(); i++) {
			VoxelParticle a = first.voxels().get(i);
			VoxelParticle b = second.voxels().get(i);
			assertEquals(a.x, b.x, 0.0);
			assertEquals(a.y, b.y, 0.0);
			assertEquals(a.z, b.z, 0.0);
			assertEquals(a.vx, b.vx, 0.0);
			assertEquals(a.vy, b.vy, 0.0);
			assertEquals(a.vz, b.vz, 0.0);
			assertEquals(a.tone, b.tone);
			assertEquals(a.baseScale, b.baseScale, 0.0f);
			assertEquals(a.angularVel, b.angularVel, 0.0);
		}
		// Different tick yields a different deterministic stream.
		SpellVoxelParticleSystem third = new SpellVoxelParticleSystem();
		third.emitBeamHelixVoxels(900L, 34L, ember,
				1, 64, 2, 0, 0, 1, 3.0, 24, 0.2, 64.0);
		assertTrue(Math.abs(first.voxels().get(0).x - third.voxels().get(0).x) > 1.0E-6
				|| Math.abs(first.voxels().get(0).z - third.voxels().get(0).z) > 1.0E-6);
	}

	@Test
	void risingMotesAndFlipbookSpritesTickExpireAndClear() {
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		int perimeterCount = system.emitRisingMotes(71L, 5L, ember,
				0, 64, 0, 2.0, 24, true, 64.0);
		assertEquals(24, perimeterCount);
		for (VoxelParticle p : system.voxels()) {
			double radial = Math.hypot(p.x, p.z);
			assertTrue(radial >= 2.0 * 0.879 && radial <= 2.0 * 1.041,
					"perimeter motes stay on the circular rim");
			assertTrue(p.gravity < 0.0, "motes float upward");
			assertTrue(p.vy > 0.0);
		}
		SpellVoxelParticleSystem areaSystem = new SpellVoxelParticleSystem();
		areaSystem.emitRisingMotes(72L, 5L, ember, 0, 64, 0, 2.0, 40, false, 64.0);
		for (VoxelParticle p : areaSystem.voxels()) {
			assertTrue(Math.hypot(p.x, p.z) <= 2.0 + 1.0E-6,
					"area motes remain inside the circular area");
		}

		assertEquals(1, system.emitFlipbook(71L, 5L, ember, 0.5, 64.5, -0.5,
				Sheet.BURST, 1.2f, 2.4f, 0.40f, 0.35f, true, true, 64.0));
		assertEquals(1, system.spriteCount());
		FlipbookSprite sprite = system.sprites().get(0);
		assertEquals(Sheet.BURST, sprite.sheet);
		assertTrue(sprite.additive);
		assertTrue(sprite.dissolveTail);
		assertEquals(1.2f, sprite.startScale, 0.0f);
		assertEquals(2.4f, sprite.endScale, 0.0f);
		assertEquals(0.35f, sprite.rollRad, 0.0f);
		assertEquals(0.5, sprite.x, 0.0);
		assertEquals(64.5, sprite.y, 0.0);
		assertEquals(-0.5, sprite.z, 0.0);
		assertTrue(system.hasBloomParticles());

		// Advance enough to expire all short-lived particles and the sprite.
		for (int i = 0; i < 80; i++) {
			system.tick(0.05f, VfxDetail.FULL);
		}
		assertEquals(0, system.voxelCount());
		assertEquals(0, system.spriteCount());
		assertFalse(system.isActive());

		// Full cleanup on clear().
		system.emitBeamHelixVoxels(71L, 6L, ember, 0, 64, 0, 0, 0, 1, 3.0, 20, 0.2, 64.0);
		system.emitRadialVoxelBurst(71L, 7L, ember, 0, 64, 0, 2.0, 20, 64.0);
		system.emitFlipbook(71L, 8L, ember, 0, 64, 0, Sheet.SPARK, 1.0f, 0.3f,
				true, true, 64.0);
		assertTrue(system.isActive());
		system.clear();
		assertEquals(0, system.voxelCount());
		assertEquals(0, system.spriteCount());
		assertEquals(0, system.activeCount());
		assertFalse(system.isActive());
		assertFalse(system.hasBloomParticles());
	}

	@Test
	void rendererAndClientWiringUseRequiredPassesAndShaders() throws Exception {
		String renderer = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellVoxelParticleRenderer.java"));
		assertTrue(renderer.contains("FACE_SHADES"));
		assertTrue(renderer.contains("1.00f"));
		assertTrue(renderer.contains("0.88f"));
		assertTrue(renderer.contains("0.82f"));
		assertTrue(renderer.contains("0.72f"));
		assertTrue(renderer.contains("voxelCubeRenderType"));
		assertTrue(renderer.contains("SpellGeometryUtil.SURFACE_FLIPBOOK"));
		assertTrue(renderer.contains("flipbookUv(frame)"));
		assertTrue(renderer.contains("irisFlipbookRenderType"));
		assertTrue(renderer.contains("DARK_CORE"));
		assertTrue(renderer.contains("captureOnly"));

		String pipelines = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellRenderPipelines.java"));
		assertTrue(pipelines.contains("WHITE_TEXTURE"));
		assertTrue(pipelines.contains("customFlipbookRenderType"));
		assertTrue(pipelines.contains("fallbackFlipbookRenderType"));
		assertTrue(pipelines.contains("irisFlipbookRenderType"));
		assertTrue(Files.isRegularFile(Path.of(
				"src/main/resources/assets/voicesorcery/textures/vfx/white.png")));

		String client = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxClient.java"));
		assertTrue(client.contains("SpellVoxelParticleSystem"));
		assertTrue(client.contains("emitBeamHelixVoxels"));
		assertTrue(client.contains("emitRadialVoxelBurst"));
		assertTrue(client.contains("emitRisingMotes"));
		assertTrue(client.contains("emitFlipbook"));
		assertTrue(client.contains("PARTICLES.tick("));
		assertTrue(client.contains("PARTICLES.clear()"));
		assertTrue(client.contains("SpellVoxelParticleRenderer.render("));
	}
}

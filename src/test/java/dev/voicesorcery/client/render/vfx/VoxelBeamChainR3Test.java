package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Pure-Java Phase R3 invariants for the voxel/pixel Beam + Chain rebuild:
 * 14 FPS beam stepping, 12 FPS chain crackle, first-person hand offset with
 * point-blank clamp, 4-sided prism layer separation, detail-tier budgets and
 * ActiveSpellVfxClient voxel/flipbook wiring.
 */
class VoxelBeamChainR3Test {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	private static SpellRenderState.Item item(SpellRenderState.Kind kind, String form,
			String effect, double dx, double dy, double dz, int weight, float ageTicks,
			int durationTicks, double radius) {
		EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		return new SpellRenderState.Item(
				7L, 1L, kind, form, effect, "", profile,
				0.0, 64.0, 0.0, dx, dy, dz, length, 0.0, weight, 4.0,
				BeamGeometryBuilder.weightScale(weight), radius, 1, ageTicks,
				durationTicks, Math.max(0.0f, Math.min(1.0f, ageTicks / durationTicks)),
				ageTicks / 20.0f);
	}

	private static final class CountingConsumer implements VertexConsumer {
		int vertices;
		final Set<Integer> surfaceModes = new HashSet<>();

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			vertices++;
			return this;
		}

		@Override
		public VertexConsumer addVertex(PoseStack.Pose pose, float x, float y, float z) {
			vertices++;
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			surfaceModes.add(v);
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			return this;
		}
	}

	@Test
	void beamWeightScaleSteppingAndLifecycleMatchR3Curves() {
		assertEquals(0.75f, BeamGeometryBuilder.weightScale(0), 1.0E-6f);
		assertEquals(1.35f, BeamGeometryBuilder.weightScale(5), 1.0E-6f);
		assertEquals(2.25f, BeamGeometryBuilder.weightScale(64), 1.0E-6f);
		assertEquals(0.0f, BeamGeometryBuilder.steppedTime(0.0f), 1.0E-6f);
		assertEquals(0.0f, BeamGeometryBuilder.steppedTime(0.05f), 1.0E-6f);
		assertEquals(1.0f / 14.0f, BeamGeometryBuilder.steppedTime(0.08f), 1.0E-6f);
		assertEquals(2.0f / 14.0f, BeamGeometryBuilder.steppedTime(0.15f), 1.0E-6f);
		assertEquals(0.0f, BeamGeometryBuilder.steppedTime(-1.0f), 0.0f);
		assertEquals(0.0f, BeamGeometryBuilder.steppedTime(Float.NaN), 0.0f);

		assertTrue(BeamGeometryBuilder.coreRadiusMul(0.055f, 0.05f) > 1.0f,
				"core prism punches above 1.0 during Snap-In");
		assertEquals(1.0f, BeamGeometryBuilder.coreRadiusMul(0.30f, 0.0f), 1.0E-5f);
		float pulseA = BeamGeometryBuilder.coreRadiusMul(0.30f, 0.01f);
		float pulseB = BeamGeometryBuilder.coreRadiusMul(0.30f, 0.08f);
		assertTrue(pulseA > 1.0f && pulseB > 1.0f && Math.abs(pulseA - pulseB) > 1.0E-3f,
				"sustain pulse stays alive and oscillates within 4%");
		assertEquals(0.0f, BeamGeometryBuilder.coreRadiusMul(1.0f, 0.0f), 1.0E-6f,
				"core prism pinches cleanly to zero");
		assertEquals(0.20f, BeamGeometryBuilder.planeWidthMul(0.0f), 1.0E-5f);
		assertEquals(1.0f, BeamGeometryBuilder.planeWidthMul(0.30f), 1.0E-6f);
		assertEquals(1.15f, BeamGeometryBuilder.planeWidthMul(1.0f), 1.0E-5f,
				"X-planes widen 15% during dissolve");
		assertEquals(0.0f, BeamGeometryBuilder.dissolveAt(0.60f), 1.0E-6f);
		assertEquals(0.5f, BeamGeometryBuilder.dissolveAt(0.80f), 1.0E-5f);
		assertEquals(1.22f, BeamGeometryBuilder.frameScaleAt(1.0f), 1.0E-5f,
				"frames expand 22% during dissolve");
		assertEquals(0.0f, BeamGeometryBuilder.frameAlphaAt(1.0f), 1.0E-6f);
		assertEquals(0.15f, BeamGeometryBuilder.lengthReveal(0.0f, 0.0f), 1.0E-5f);
		assertEquals(1.0f, BeamGeometryBuilder.lengthReveal(0.0f, 0.05f), 1.0E-5f);
	}

	@Test
	void firstPersonBeamSwarmSkipsNearCameraShaftSegment() {
		assertEquals(ActiveSpellVfxClient.FIRST_PERSON_VOXEL_START_TRIM,
				ActiveSpellVfxClient.beamSwarmTrim(12.0, true), 1.0E-9);
		assertEquals(0.0, ActiveSpellVfxClient.beamSwarmTrim(12.0, false), 1.0E-9,
				"world-space beams keep the full shaft stream");
		assertTrue(ActiveSpellVfxClient.beamSwarmTrim(1.0, true) <= 0.35 + 1.0E-9,
				"point-blank first-person beams keep the trim bounded to the shaft");
		assertEquals(0.0, ActiveSpellVfxClient.beamSwarmTrim(0.0, true), 1.0E-9);
	}

	@Test
	void voxelSwarmFirstPersonOwnershipFollowsCasterIdNotBeamAim() {
		Vec3 eye = new Vec3(0.0, 64.0, 0.0);
		assertTrue(ActiveSpellVfxClient.isSelfFirstPersonBeam(42, 42, eye, 0.0, 64.0, 0.0));
		assertTrue(ActiveSpellVfxClient.isSelfFirstPersonBeam(42, 42, eye, 5.0, 60.0, -8.0),
				"auto-aim/seek direction must not flip voxel emission out of first person");
		assertFalse(ActiveSpellVfxClient.isSelfFirstPersonBeam(42, 7, eye, 0.0, 64.0, 0.0));
		assertFalse(ActiveSpellVfxClient.isSelfFirstPersonBeam(42, 42, null, 0.0, 64.0, 0.0));
		assertTrue(ActiveSpellVfxClient.isSelfFirstPersonBeam(-1, 42, eye, 0.5, 64.0, 0.0),
				"legacy payloads without caster identity keep eye-proximity fallback");
		assertFalse(ActiveSpellVfxClient.isSelfFirstPersonBeam(-1, 42, eye, 2.0, 64.0, 0.0));
	}

	@Test
	void firstPersonHandOffsetConvergesAndPointBlankClampNeverInverts() {
		double[] normal = BeamGeometryBuilder.resolveVisualStart(0, 0, 12, 12, false, 1, null);
		assertEquals(0.65, Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1]
				+ normal[2] * normal[2]), 1.0E-6);
		double[] rightArm = BeamGeometryBuilder.resolveVisualStart(0, 0, 12, 12, true, 1, null);
		double[] leftArm = BeamGeometryBuilder.resolveVisualStart(0, 0, 12, 12, true, -1, null);
		assertTrue(rightArm[0] < 0.0 && leftArm[0] > 0.0,
				"main-arm side offsets laterally in opposite directions");
		assertEquals(-rightArm[0], leftArm[0], 1.0E-6);
		assertEquals(rightArm[1], leftArm[1], 1.0E-6);
		assertTrue(rightArm[1] < 0.0, "hand offset drops below the eye line");
		assertTrue(rightArm[2] > 0.0, "hand offset stays forward of the eye");

		double[] cameraBasis = { 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0 };
		double[] rightCam = BeamGeometryBuilder.resolveVisualStart(0, 0, 12, 12,
				true, 1, cameraBasis);
		double[] leftCam = BeamGeometryBuilder.resolveVisualStart(0, 0, 12, 12,
				true, -1, cameraBasis);
		assertTrue(rightCam[0] > 0.0 && leftCam[0] < 0.0,
				"camera basis places the start toward the player's main arm");

		// Point-blank wall cast: start stays strictly before the true endpoint
		// and the visual direction still points forward (never inverts).
		for (double length : new double[]{ 0.03, 0.1, 0.35, 0.8 }) {
			double[] start = BeamGeometryBuilder.resolveVisualStart(0, 0, length, length,
					true, 1, null);
			double forwardProjection = start[2];
			assertTrue(forwardProjection <= length * 0.5 + 1.0E-6,
					"point-blank clamp keeps start before midpoint at length " + length);
			double dirX = -start[0];
			double dirY = -start[1];
			double dirZ = length - start[2];
			double dirLen = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
			assertTrue(dirLen > 1.0E-6);
			assertTrue(dirZ / dirLen > 0.0, "visual direction converges onto true end");
		}
	}

	@Test
	void beamGeometrySeparatesCorePixelPlanesAndFramesByConsumer() {
		PoseStack.Pose pose = new PoseStack().last();
		CountingConsumer shell = new CountingConsumer();
		CountingConsumer core = new CountingConsumer();
		CountingConsumer bounce = new CountingConsumer();
		SpellRenderState.Item full = item(SpellRenderState.Kind.BEAM, "beam", "ember",
				0, 0, 12, 2, 6.0f, 19, 0.0);
		BeamGeometryBuilder.buildBeam(shell, core, null, bounce, pose, full, true, 0, 0,
				0, 64, 0, 0.25, 63.5, VfxDetail.FULL, false, false, 1, null);
		assertTrue(core.vertices > 0, "beacon core + impact crystal vertices emitted");
		assertTrue(shell.vertices > 0, "pixel X-planes + voxel rune frames emitted");
		assertTrue(core.surfaceModes.contains(SpellGeometryUtil.SURFACE_CORE));
		assertFalse(core.surfaceModes.contains(SpellGeometryUtil.SURFACE_PIXEL_ENERGY),
				"outer pixel planes never bleed onto the core consumer");
		assertTrue(shell.surfaceModes.contains(SpellGeometryUtil.SURFACE_PIXEL_ENERGY));
		assertTrue(shell.surfaceModes.contains(SpellGeometryUtil.SURFACE_HOOP));
		assertFalse(shell.surfaceModes.contains(SpellGeometryUtil.SURFACE_CORE),
				"dark/additive core stays on the dedicated core consumer");
		assertEquals(0, bounce.vertices, "beam emits no ground bounce decal");
		assertFalse(bounce.surfaceModes.contains(SpellGeometryUtil.GLOW_MODE_RADIAL));

		CountingConsumer reducedShell = new CountingConsumer();
		CountingConsumer reducedCore = new CountingConsumer();
		SpellRenderState.Item reduced = item(SpellRenderState.Kind.BEAM, "beam", "ember",
				0, 0, 12, 2, 6.0f, 19, 0.0);
		BeamGeometryBuilder.buildBeam(reducedShell, reducedCore, null, null, pose, reduced, true, 0, 0,
				0, 64, 0, Double.NaN, Double.NaN, VfxDetail.REDUCED);
		assertTrue(reducedCore.vertices > 0 && reducedShell.vertices > 0);
		assertTrue(shell.vertices > reducedShell.vertices,
				"FULL adds the second 45-degree counter-rotating X-plane pair");

		CountingConsumer offShell = new CountingConsumer();
		CountingConsumer offCore = new CountingConsumer();
		BeamGeometryBuilder.buildBeam(offShell, offCore, null, null, pose, full, true, 0, 0,
				0, 64, 0, Double.NaN, Double.NaN, VfxDetail.OFF);
		assertEquals(0, offShell.vertices + offCore.vertices,
				"OFF emits zero beam geometry");
	}

	@Test
	void chainGeometryUses12FpsQuantizedElbowsAnd4SidedPrisms() {
		assertEquals(12.0f, ChainGeometryBuilder.CRACKLE_FPS, 0.0f);
		assertEquals(0, ChainGeometryBuilder.segmentCount(12.0, VfxDetail.OFF));
		assertEquals(5, ChainGeometryBuilder.segmentCount(1.0, VfxDetail.FULL));
		assertEquals(9, ChainGeometryBuilder.segmentCount(4.0, VfxDetail.FULL));
		assertEquals(18, ChainGeometryBuilder.segmentCount(20.0, VfxDetail.FULL));
		assertEquals(10, ChainGeometryBuilder.segmentCount(20.0, VfxDetail.REDUCED));
		assertEquals(0.18f, ChainGeometryBuilder.amplitude(0.0), 1.0E-6f);
		assertEquals(0.90f, ChainGeometryBuilder.amplitude(20.0), 1.0E-6f);

		assertEquals(0, ChainGeometryBuilder.crackleStep(0.0f));
		assertEquals(0, ChainGeometryBuilder.crackleStep(0.08f));
		assertEquals(1, ChainGeometryBuilder.crackleStep(0.084f));
		assertEquals(2, ChainGeometryBuilder.crackleStep(0.17f));

		double[] pinnedStart = ChainGeometryBuilder.elbowOffset(7L, 3, 0, 8, 0.5);
		double[] pinnedEnd = ChainGeometryBuilder.elbowOffset(7L, 3, 8, 8, 0.5);
		assertEquals(0.0, pinnedStart[0], 0.0);
		assertEquals(0.0, pinnedStart[1], 0.0);
		assertEquals(0.0, pinnedEnd[0], 0.0);
		assertEquals(0.0, pinnedEnd[1], 0.0);
		for (int i = 1; i < 8; i++) {
			double[] a = ChainGeometryBuilder.elbowOffset(7L, 3, i, 8, 0.5);
			double[] b = ChainGeometryBuilder.elbowOffset(7L, 3, i, 8, 0.5);
			assertEquals(a[0], b[0], 0.0);
			assertEquals(a[1], b[1], 0.0);
			// 45-degree quantized bend directions have equal |x|/|y| or a zero axis.
			assertTrue(Math.abs(a[0]) < 1.0E-9 || Math.abs(a[1]) < 1.0E-9
							|| Math.abs(Math.abs(a[0]) - Math.abs(a[1])) < 1.0E-6,
					"elbow bend must snap to crisp 45-degree angular offsets");
			double radial = Math.hypot(a[0], a[1]);
			assertTrue(radial <= 0.5 + 1.0E-6);
		}
		double[] otherStep = ChainGeometryBuilder.elbowOffset(7L, 4, 3, 8, 0.5);
		double[] baseStep = ChainGeometryBuilder.elbowOffset(7L, 3, 3, 8, 0.5);
		assertTrue(Math.abs(otherStep[0] - baseStep[0]) + Math.abs(otherStep[1] - baseStep[1])
				> 1.0E-6, "crackle elbows must re-seed at the next 12 FPS step");

		assertEquals(0.0f, ChainGeometryBuilder.dissolveAt(0.65f), 1.0E-6f);
		assertTrue(ChainGeometryBuilder.dissolveAt(0.85f) > 0.0f);
		assertEquals(0.30f, ChainGeometryBuilder.snapInScale(0.0f), 1.0E-6f);
		assertEquals(1.0f, ChainGeometryBuilder.snapInScale(0.20f), 1.0E-6f);

		PoseStack.Pose pose = new PoseStack().last();
		CountingConsumer shell = new CountingConsumer();
		CountingConsumer core = new CountingConsumer();
		SpellRenderState.Item full = item(SpellRenderState.Kind.CHAIN, "chain", "ember",
				3, 1, 0, 2, 2.0f, 7, 0.0);
		ChainGeometryBuilder.build(shell, core, pose, full, true, 0, 0,
				0, 64, 0, VfxDetail.FULL);
		assertTrue(core.vertices > 0, "inner 4-sided core prism emitted");
		assertTrue(shell.vertices > 0, "outer pixel prism + FULL micro-forks emitted");
		assertTrue(core.surfaceModes.contains(SpellGeometryUtil.SURFACE_CORE));
		assertTrue(shell.surfaceModes.contains(SpellGeometryUtil.SURFACE_PIXEL_ENERGY));
		assertFalse(shell.surfaceModes.contains(SpellGeometryUtil.SURFACE_CORE),
				"outer chain prism stays on the additive pixel shell");

		CountingConsumer reducedShell = new CountingConsumer();
		CountingConsumer reducedCore = new CountingConsumer();
		ChainGeometryBuilder.build(reducedShell, reducedCore, pose, full, true, 0, 0,
				0, 64, 0, VfxDetail.REDUCED);
		assertTrue(reducedCore.vertices > 0);
		assertEquals(0, reducedShell.vertices, "REDUCED keeps core prisms only");

		CountingConsumer offShell = new CountingConsumer();
		CountingConsumer offCore = new CountingConsumer();
		ChainGeometryBuilder.build(offShell, offCore, pose, full, true, 0, 0,
				0, 64, 0, VfxDetail.OFF);
		assertEquals(0, offShell.vertices + offCore.vertices);
	}

	@Test
	void chainCrackleVoxelsAreTinyFastCOREAndMIDCubesBoundedByPools() {
		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		int spawned = system.emitChainCrackleVoxels(9L, 12L, ember, 1.0, 64.0, 2.0, 2, 64.0);
		assertEquals(2, spawned);
		boolean coreCaptured = false;
		boolean midNotCaptured = false;
		for (SpellVoxelParticleSystem.VoxelParticle p : system.voxels()) {
			assertTrue(p.tone == SpellVoxelParticleSystem.Tone.CORE
					|| p.tone == SpellVoxelParticleSystem.Tone.MID);
			assertTrue(p.baseScale >= 0.05f && p.baseScale <= 0.09f);
			assertTrue(p.lifetimeSec <= 0.32f);
			assertTrue(Math.max(Math.abs(p.rotSpeedX), Math.max(Math.abs(p.rotSpeedY),
					Math.abs(p.rotSpeedZ))) >= 10.0);
			if (p.tone == SpellVoxelParticleSystem.Tone.CORE) {
				coreCaptured |= p.isBloomCaptured();
			} else {
				midNotCaptured |= !p.isBloomCaptured();
			}
		}
		assertTrue(coreCaptured, "CORE crackle cube is additive + bloom-captured");
		assertTrue(midNotCaptured, "MID crackle cube stays non-additive full-bright");
		SpellVoxelParticleSystem off = new SpellVoxelParticleSystem();
		off.setDetail(VfxDetail.OFF);
		assertEquals(0, off.emitChainCrackleVoxels(9L, 12L, ember, 1.0, 64.0, 2.0, 2, 64.0));
	}

	@Test
	void clientWiringTracksStartPopsCrackleStepsAndDetailBudgets() throws Exception {
		assertEquals(46, ActiveSpellVfxClient.beamSpawnSeedCount(12.0, VfxDetail.FULL));
		assertEquals(22, ActiveSpellVfxClient.beamSpawnSeedCount(1.0, VfxDetail.FULL));
		assertEquals(60, ActiveSpellVfxClient.beamSpawnSeedCount(40.0, VfxDetail.FULL));
		int reduced = ActiveSpellVfxClient.beamSpawnSeedCount(12.0, VfxDetail.REDUCED);
		assertTrue(reduced >= 1 && reduced <= 20);
		assertEquals(0, ActiveSpellVfxClient.beamSpawnSeedCount(12.0, VfxDetail.OFF));
		for (long tick = 1; tick <= 40; tick++) {
			int stream = ActiveSpellVfxClient.beamStreamVoxelCount(99L, tick, VfxDetail.FULL);
			assertTrue(stream >= 3 && stream <= 5, "full stream emits ~3-5 cubes/tick");
			int streamReduced = ActiveSpellVfxClient.beamStreamVoxelCount(99L, tick, VfxDetail.REDUCED);
			assertTrue(streamReduced >= 1 && streamReduced <= 2);
			assertEquals(0, ActiveSpellVfxClient.beamStreamVoxelCount(99L, tick, VfxDetail.OFF));
		}
		assertEquals(24, ActiveSpellVfxClient.scaledDetailCount(24, VfxDetail.FULL));
		assertEquals(8, ActiveSpellVfxClient.scaledDetailCount(24, VfxDetail.REDUCED));
		assertEquals(0, ActiveSpellVfxClient.scaledDetailCount(24, VfxDetail.OFF));

		String client = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxClient.java"));
		assertTrue(client.contains("EMITTED_START_VISUALS"));
		assertTrue(client.contains("CHAIN_CRACKLE_STEPS"));
		assertTrue(client.contains("emitBeamOrbitSwarm"));
		assertTrue(client.contains("emitChainCrackleVoxels"));
		assertTrue(client.contains("emitRadialVoxelBurst"));
		assertTrue(client.contains("emitFlipbook"));
		assertTrue(client.contains("SpellVoxelParticleSystem.Sheet.BURST"));
		assertTrue(client.contains("SpellVoxelParticleSystem.Sheet.SPARK"));
		assertTrue(client.contains("ChainGeometryBuilder.crackleStep"));
		assertTrue(client.contains("ChainGeometryBuilder.elbowWorldPosition"));
		assertTrue(client.contains("selfFirstPerson"));
		assertTrue(client.contains("isSelfFirstPersonBeam"));
		assertTrue(client.contains("snapshot.isSelfFirstPersonBeam(item.visualId())"));
		assertTrue(client.contains("BeamGeometryBuilder.resolveVisualStart("));
		assertTrue(client.contains("beamSwarmTrim("));
		assertTrue(client.contains("swarmStartX"));
		assertNotEquals(-1, client.indexOf("if (!selfFirstPerson)"));
		// Fix spawn-frame scale=0 bug: emission must happen BEFORE the particle
		// simulation advance so freshly spawned cubes have ageSec > 0 in render.
		int emitCall = client.indexOf("emitVoxelEffects(client, localTick, detail, vx, vy, vz);");
		int tickCall = client.indexOf("PARTICLES.tick(1.0f / 20.0f, detail);", emitCall);
		assertTrue(emitCall >= 0 && tickCall > emitCall,
				"emitVoxelEffects must run before PARTICLES.tick so spawn scale is non-zero");
	}
}

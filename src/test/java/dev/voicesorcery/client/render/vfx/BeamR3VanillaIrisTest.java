package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.Tone;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.VoxelParticle;
import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Phase R3 fix coverage for the Beam in BOTH vanilla (custom spell_energy
 * shader + fallback) and Iris paths, for Ember and Vortex. Exercises real
 * geometry emission (not just source-string checks): proportions, single
 * X-plane pair, square UV aspect, thin pixel rings + orbiting node cubes,
 * stepped 2-band ground pool, voxel seed/stream density + tone separation,
 * first-frame scale, and sparse tinted masks.
 */
class BeamR3VanillaIrisTest {
	private static final List<String> ALL_EFFECTS = List.of(
			"ember", "gale", "rime", "shock", "rend", "quake", "vortex");

	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	private static SpellRenderState.Item beamItem(String effect, float ageTicks) {
		EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
		double length = 12.0;
		return new SpellRenderState.Item(
				7L, 1L, SpellRenderState.Kind.BEAM, "beam", effect, "", profile,
				0.0, 64.0, 0.0, 0.0, 0.0, length, length, 0.0, 2, 4.0,
				BeamGeometryBuilder.weightScale(2), 0.0, 1, ageTicks,
				19, Math.max(0.0f, Math.min(1.0f, ageTicks / 19.0f)),
				ageTicks / 20.0f);
	}

	private static final class VertexRecord {
		double x;
		double y;
		double z;
		float u;
		float v;
		float nx;
		float ny;
		float nz;
		int r;
		int g;
		int b;
		int a;
		int uv1x;
		int uv1y;
	}

	private static final class CaptureConsumer implements VertexConsumer {
		final List<VertexRecord> vertices = new ArrayList<>();
		private VertexRecord current;

		private VertexRecord next() {
			if (current == null) {
				current = new VertexRecord();
				vertices.add(current);
			}
			return current;
		}

		private void finish() {
			current = null;
		}

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			finish();
			VertexRecord rec = next();
			rec.x = x;
			rec.y = y;
			rec.z = z;
			return this;
		}

		@Override
		public VertexConsumer addVertex(PoseStack.Pose pose, float x, float y, float z) {
			return addVertex(x, y, z);
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			VertexRecord rec = next();
			rec.r = r;
			rec.g = g;
			rec.b = b;
			rec.a = a;
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			VertexRecord rec = next();
			rec.a = (color >> 24) & 0xFF;
			rec.r = (color >> 16) & 0xFF;
			rec.g = (color >> 8) & 0xFF;
			rec.b = color & 0xFF;
			return this;
		}

		@Override
		public VertexConsumer setColor(float r, float g, float b, float a) {
			VertexRecord rec = next();
			rec.r = Math.max(0, Math.min(255, Math.round(r * 255.0f)));
			rec.g = Math.max(0, Math.min(255, Math.round(g * 255.0f)));
			rec.b = Math.max(0, Math.min(255, Math.round(b * 255.0f)));
			rec.a = Math.max(0, Math.min(255, Math.round(a * 255.0f)));
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			VertexRecord rec = next();
			rec.u = u;
			rec.v = v;
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			VertexRecord rec = next();
			rec.uv1x = u;
			rec.uv1y = v;
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			VertexRecord rec = next();
			rec.nx = x;
			rec.ny = y;
			rec.nz = z;
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			return this;
		}

		List<VertexRecord> surface(int surfaceMode) {
			return vertices.stream().filter(rec -> rec.uv1y == surfaceMode).toList();
		}

		boolean surfaceModesContain(int surfaceMode) {
			return vertices.stream().anyMatch(rec -> rec.uv1y == surfaceMode);
		}

		int rgb(VertexRecord rec) {
			return ((rec.r & 0xFF) << 16) | ((rec.g & 0xFF) << 8) | (rec.b & 0xFF);
		}
	}

	private static final class Captured {
		final CaptureConsumer shell = new CaptureConsumer();
		final CaptureConsumer core = new CaptureConsumer();
		final CaptureConsumer bounce = new CaptureConsumer();
	}

	private static Captured build(String effect, boolean shaderMode, boolean irisActive) {
		Captured captured = new Captured();
		PoseStack.Pose pose = new PoseStack().last();
		BeamGeometryBuilder.buildBeam(captured.shell, captured.core, null, captured.bounce, pose,
				beamItem(effect, 6.0f), shaderMode, 0.0f, 0.0f,
				0.0, 64.0, 0.0, 63.5, Double.NaN, VfxDetail.FULL,
				irisActive, false, 1, null);
		return captured;
	}

	/** Every emitted quad group must satisfy (edge1 x edge2) . normal > 0. */
	private static void assertAllQuadsOutwardCcW(CaptureConsumer consumer, String label) {
		List<VertexRecord> vertices = consumer.vertices;
		assertEquals(0, vertices.size() % 4, label + " vertices must be quads");
		for (int base = 0; base < vertices.size(); base += 4) {
			VertexRecord p0 = vertices.get(base);
			VertexRecord p1 = vertices.get(base + 1);
			VertexRecord p2 = vertices.get(base + 2);
			VertexRecord p3 = vertices.get(base + 3);
			double e1x = p1.x - p0.x;
			double e1y = p1.y - p0.y;
			double e1z = p1.z - p0.z;
			double e2x = p2.x - p0.x;
			double e2y = p2.y - p0.y;
			double e2z = p2.z - p0.z;
			double cx = e1y * e2z - e1z * e2y;
			double cy = e1z * e2x - e1x * e2z;
			double cz = e1x * e2y - e1y * e2x;
			double nx = (p0.nx + p1.nx + p2.nx + p3.nx) * 0.25;
			double ny = (p0.ny + p1.ny + p2.ny + p3.ny) * 0.25;
			double nz = (p0.nz + p1.nz + p2.nz + p3.nz) * 0.25;
			double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
			assertTrue(nLen > 0.5, label + " quad " + (base / 4) + " needs a normal");
			double dot = (cx * nx + cy * ny + cz * nz) / nLen;
			assertTrue(dot > 1.0E-9, label + " quad " + (base / 4)
					+ " must be outward CCW (dot=" + dot + ")");
		}
	}

	@Test
	void beamProportionsPlanesUvRingsNodesAndGroundPoolAreUpdatedForAllPaths() {
		for (String path : new String[]{ "vanilla_custom", "vanilla_fallback", "iris" }) {
			boolean shaderMode = "vanilla_custom".equals(path);
			boolean irisActive = "iris".equals(path);
			for (String effect : new String[]{ "ember", "vortex" }) {
				Captured captured = build(effect, shaderMode, irisActive);
				EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
				String label = effect + "/" + path;

				// Slender core prism: 0.052 * weightScale (0.99 for weight 2),
				// with a tiny sustain pulse (<=4%). The dedicated core consumer
				// only holds SURFACE_CORE vertices in every path.
				List<VertexRecord> coreVerts = shaderMode
						? captured.core.surface(SpellGeometryUtil.SURFACE_CORE)
						: captured.core.vertices;
				assertFalse(coreVerts.isEmpty(), label + " core prism emitted");
				double maxCoreRadius = 0.0;
				for (VertexRecord rec : coreVerts) {
					if (rec.z < 10.0) {
						maxCoreRadius = Math.max(maxCoreRadius, Math.hypot(rec.x, rec.y));
					}
				}
				double expectedCore = 0.052 * profileWeightScale();
				assertTrue(maxCoreRadius >= expectedCore - 0.002 && maxCoreRadius <= expectedCore * 1.05 + 0.002,
						label + " slender core radius expected ~" + expectedCore + " got " + maxCoreRadius);
				assertTrue(coreVerts.stream().anyMatch(rec -> rec.z > 11.5),
						label + " impact crystal exists at endpoint");

				// Exactly TWO perpendicular X planes (single pair, no 4-plane stack).
				// Fallback/Iris vertices carry no UV1 surface tag; their pixel
				// planes are the only pure-white-RGB verts (pre-tinted mask path).
				List<VertexRecord> planeVerts;
				if (shaderMode) {
					planeVerts = captured.shell.surface(SpellGeometryUtil.SURFACE_PIXEL_ENERGY);
				} else {
					planeVerts = captured.shell.vertices.stream()
							.filter(rec -> captured.shell.rgb(rec) == 0xFFFFFF).toList();
				}
				assertFalse(planeVerts.isEmpty(), label + " pixel planes emitted");
				int axialSegments = (int) Math.ceil(11.35 / 1.5); // length-start = 11.35
				int sideMultiplier = irisActive ? 2 : 1; // Iris emits front + back winding
				assertEquals(2 * axialSegments * 4 * sideMultiplier, planeVerts.size(),
						label + " must emit exactly a single pair of X planes (double-sided under Iris)");
				float halfWidth = BeamGeometryBuilder.PLANE_HALF_WIDTH_FACTOR * profileWeightScale();
				double maxPerp = 0.0;
				float minU = Float.MAX_VALUE;
				float maxU = -Float.MAX_VALUE;
				float minV = Float.MAX_VALUE;
				float maxV = -Float.MAX_VALUE;
				for (VertexRecord rec : planeVerts) {
					maxPerp = Math.max(maxPerp, Math.hypot(rec.x, rec.y));
					minU = Math.min(minU, rec.u);
					maxU = Math.max(maxU, rec.u);
					minV = Math.min(minV, rec.v);
					maxV = Math.max(maxV, rec.v);
				}
				assertEquals(halfWidth, maxPerp, 0.004, label + " plane halfWidth = 0.34 * ws");
				// u runs ALONG beam length at s / (1.6 * ws); v spans 0..1 ACROSS width.
				float tileLength = BeamGeometryBuilder.planeTileLength(profileWeightScale());
				assertEquals(1.6f * profileWeightScale(), tileLength, 1.0E-5f,
						label + " tileLength = 1.6 * ws");
				float expectedUSpan = (float) ((12.0 - 0.65) / tileLength);
				assertEquals(expectedUSpan, maxU - minU, 0.15f,
						label + " u tiles along beam length at s/(1.6*ws)");
				assertTrue(minV <= 0.01f && maxV >= 0.99f,
						label + " v spans 0..1 across plane width");
				assertTrue(maxU - minU > 5.0f,
						label + " u spans several forward dashes along the beam");
				float firstUOffset = Float.NaN;
				for (VertexRecord rec : planeVerts) {
					float expectedRawU = (float) ((rec.z - 0.65) / tileLength);
					float offset = rec.u - expectedRawU;
					if (Float.isNaN(firstUOffset)) {
						firstUOffset = offset;
					}
					assertEquals(firstUOffset, offset, 0.01f,
							label + " u must follow axial z (constant CPU scroll), not lateral width");
					assertTrue(Math.abs(rec.v) < 1.0E-4f || Math.abs(rec.v - 1.0f) < 1.0E-4f,
							label + " v sits on width edges 0/1");
				}

				// Crisp ring outline + 8-12 orbiting node gem cubes emitted on shell.
				// (Surface-tagged only when shader mode populates UV1; fallback
				// geometry is identical because only vertex attributes change.)
				assertEquals(0.30f, BeamGeometryBuilder.RING_INNER_FACTOR, 1.0E-6f);
				assertEquals(0.365f, BeamGeometryBuilder.RING_OUTER_FACTOR, 1.0E-6f);
				assertEquals(0.008f, BeamGeometryBuilder.RING_THICKNESS_FACTOR, 1.0E-6f);
				assertEquals(0.365f, BeamGeometryBuilder.RING_NODE_RADIUS_FACTOR, 1.0E-6f);
				assertEquals(0.026f, BeamGeometryBuilder.RING_NODE_HALF_EXTENT_FACTOR, 1.0E-6f);
				int nodesPerRing = BeamGeometryBuilder.ringNodeCount(VfxDetail.FULL);
				assertTrue(nodesPerRing >= 8 && nodesPerRing <= 12);
				if (shaderMode) {
					List<VertexRecord> glowNodes =
							captured.shell.surface(SpellGeometryUtil.SURFACE_GLOW_CORE);
					assertFalse(glowNodes.isEmpty(), label + " coreColor node cubes emitted");
					assertEquals((nodesPerRing / 2) * 24, glowNodes.size(),
							label + " alternating CORE node cubes around the single muzzle ring");
					assertTrue(captured.shell.surface(SpellGeometryUtil.SURFACE_HOOP).size() >= 32,
							label + " thin octagonal muzzle ring outline emitted");
				} else {
					Captured reference = build(effect, true, false);
					int expectedTwinVertices = irisActive
							? 8 * 4 + 2 * axialSegments * 4 // single ring outline + pixel planes
							: 0;
					assertEquals(reference.shell.vertices.size() + expectedTwinVertices,
							captured.shell.vertices.size(),
							label + " fallback/Iris mesh matches custom (+ Iris back-face twins)");
				}
				// Culling safety: every quad on every path is outward CCW relative
				// to its emitted normal (including reversed Iris back-face twins).
				assertAllQuadsOutwardCcW(captured.shell, label + " shell");
				assertAllQuadsOutwardCcW(captured.core, label + " core");
				// Beam VFX intentionally emits no ground bounce/light pool.
				assertTrue(captured.bounce.vertices.isEmpty(), label + " no ground pool emitted");
			}
		}
	}

	private static float profileWeightScale() {
		return 0.99f; // weight 2: 0.75 + 0.12 * 2
	}

	private static double groundSearchDepth() {
		try {
			java.lang.reflect.Field field = ActiveSpellVfxClient.class
					.getDeclaredField("GROUND_SEARCH_DEPTH");
			field.setAccessible(true);
			return field.getDouble(null);
		} catch (ReflectiveOperationException exception) {
			throw new AssertionError(exception);
		}
	}

	@Test
	void beamCustomVanillaVsFallbackAndIrisKeepProfileColors() {
		for (String effect : new String[]{ "ember", "vortex" }) {
			EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
			Captured custom = build(effect, true, false);
			assertFalse(custom.shell.vertices.isEmpty());
			assertFalse(custom.core.vertices.isEmpty());

			for (boolean irisActive : new boolean[]{ false, true }) {
				Captured fallback = build(effect, false, irisActive);
				String label = effect + (irisActive ? "/iris" : "/vanilla-fallback");
				// Fallback pixel-plane vertices are white-RGB + alpha: the
				// thresholded pre-tinted RGBA mask copy supplies mid/core colors.
				List<VertexRecord> planes = fallback.shell.vertices.stream()
						.filter(rec -> fallback.shell.rgb(rec) == 0xFFFFFF).toList();
				int planeMultiplier = irisActive ? 2 : 1;
				assertEquals(2 * (int) Math.ceil(11.35 / 1.5) * 4 * planeMultiplier, planes.size(),
						label + " pixel planes emitted on white-RGB pre-tinted mask path");
				for (VertexRecord rec : planes) {
					assertEquals(0xFFFFFF, fallback.shell.rgb(rec),
							label + " pixel plane vertex RGB white (no double tint)");
					assertTrue(rec.a > 0);
				}
				// Core/ring solid geometry carries the profile's own colors.
				List<VertexRecord> cores = fallback.core.vertices;
				assertFalse(cores.isEmpty(), label + " core emitted");
				int firstCoreRgb = fallback.core.rgb(cores.get(0));
				if (profile.additive()) {
					assertEquals(profile.coreColor(), firstCoreRgb,
							label + " additive core uses profile coreColor");
				} else {
					int expectedDark = SpellVoxelParticleSystem.mixRgb(
							profile.edgeColor(), SpellVoxelParticleSystem.DARK_CORE_COLOR, 0.72f);
					assertEquals(expectedDark, firstCoreRgb,
							label + " vortex/rend core uses obsidian dark mix");
				}
				assertEquals(0, fallback.bounce.vertices.size(),
						label + " beam emits no ground pool");
			}
		}
		// No Ember hardcoded fallback color remains in Beam geometry.
		try {
			String beam = Files.readString(Path.of(
					"src/client/java/dev/voicesorcery/client/render/vfx/BeamGeometryBuilder.java"));
			assertFalse(beam.contains("0xFF702F"));
			assertFalse(beam.contains("255, 112, 47"));
		} catch (Exception exception) {
			throw new AssertionError(exception);
		}
	}

	@Test
	void beamSpawnSeedSwarmIsToneBalancedSizeSkewedAndFlowsForward() {
		for (String effect : new String[]{ "ember", "vortex" }) {
			EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
			double ws = 0.99;
			double length = 12.0;
			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			int count = 54;
			int spawned = system.emitBeamOrbitSwarm(77L, 1L, profile,
					0.0, 64.0, 0.0, 0.0, 0.0, length, length, count, ws, true, 64.0);
			assertEquals(count, spawned, effect + " full seed count");
			Map<Tone, Integer> tones = new EnumMap<>(Tone.class);
			int[][] thirdToneCounts = new int[3][3];
			double minProjection = Double.MAX_VALUE;
			double maxProjection = -Double.MAX_VALUE;
			for (VoxelParticle p : system.voxels()) {
				tones.merge(p.tone, 1, Integer::sum);
				assertTrue(p.hasOrbit, effect + " seed cubes orbit the beam axis");
				assertEquals(length, p.maxAxial, 0.0, effect + " cubes cap at beam length");
				assertTrue(p.orbitRadius >= 0.15 * ws - 1.0E-6 && p.orbitRadius <= 0.46 * ws + 1.0E-6,
						effect + " orbitRadius within 0.15..0.46 * ws");
				double minScale;
				double maxScale;
				int toneIndex;
				switch (p.tone) {
					case CORE -> {
						minScale = 0.032;
						maxScale = 0.068;
						toneIndex = 0;
					}
					case MID -> {
						minScale = 0.048;
						maxScale = 0.105;
						toneIndex = 1;
					}
					default -> {
						minScale = 0.055;
						maxScale = 0.115;
						toneIndex = 2;
					}
				}
				assertTrue(p.baseScale >= minScale * ws - 1.0E-6
								&& p.baseScale <= maxScale * ws + 1.0E-6,
						effect + " " + p.tone + " cube size within tone range");
				assertTrue(p.axialSpeed >= 3.2 - 1.0E-6 && p.axialSpeed <= 6.8 + 1.0E-6,
						effect + " cubes race forward at 3.2..6.8 blocks/sec");
				assertTrue(Math.abs(p.angularVel) >= 1.4 - 1.0E-6
								&& Math.abs(p.angularVel) <= 3.0 + 1.0E-6,
						effect + " calm angular speed 1.4..3.0 rad/s");
				assertTrue(p.rotSpeedX != 0.0 || p.rotSpeedY != 0.0 || p.rotSpeedZ != 0.0);
				minProjection = Math.min(minProjection, p.z);
				maxProjection = Math.max(maxProjection, p.z);
				int third = p.z <= 0.0 ? 0
						: Math.min(2, (int) Math.floor(3.0 * p.z / length));
				thirdToneCounts[third][toneIndex]++;
			}
			assertTrue(minProjection < 2.0 && maxProjection > 10.0,
					effect + " seed cubes spread along the entire shaft");
			int core = tones.getOrDefault(Tone.CORE, 0);
			int mid = tones.getOrDefault(Tone.MID, 0);
			Tone edgeTone = profile.additive() ? Tone.EDGE : Tone.DARK_CORE;
			int edge = tones.getOrDefault(edgeTone, 0);
			assertTrue(core >= 20 && core <= 23,
					effect + " ~40% CORE sparks, got " + core);
			assertTrue(mid >= 17 && mid <= 20,
					effect + " ~35% MID cubes, got " + mid);
			assertTrue(edge >= 11 && edge <= 14,
					effect + " ~25% " + edgeTone + " cubes, got " + edge);
			assertEquals(0, tones.getOrDefault(profile.additive() ? Tone.DARK_CORE : Tone.EDGE, 0));
			assertEquals(count, tones.values().stream().mapToInt(Integer::intValue).sum());

			// Tones must mix evenly across first/middle/last shaft thirds — no
			// i/count sequential sorting (old bug put EDGE only near the muzzle).
			for (int third = 0; third < 3; third++) {
				int thirdTotal = thirdToneCounts[third][0]
						+ thirdToneCounts[third][1] + thirdToneCounts[third][2];
				assertEquals(18, thirdTotal, effect + " third " + third + " cube count");
				assertTrue(thirdToneCounts[third][0] >= 6,
						effect + " third " + third + " has CORE sparks");
				assertTrue(thirdToneCounts[third][1] >= 5,
						effect + " third " + third + " has MID cubes");
				assertTrue(thirdToneCounts[third][2] >= 3,
						effect + " third " + third + " has EDGE/DARK_CORE cubes");
				assertTrue(thirdToneCounts[third][0] <= 9
								&& thirdToneCounts[third][1] <= 8
								&& thirdToneCounts[third][2] <= 6,
						effect + " third " + third + " keeps ~40/35/25 mix");
			}

			// Fix spawn-frame scale=0 bug: emitting then ticking means freshly
			// spawned cubes render with progress > 0 and a non-zero scale.
			system.tick(0.05f, VfxDetail.FULL);
			assertFalse(system.voxels().isEmpty());
			for (VoxelParticle p : system.voxels()) {
				assertTrue(p.progress(0.5f) > 0.0f, effect + " progress > 0 after tick");
				assertTrue(p.currentScale(0.5f) > 0.0f, effect + " render scale > 0 on spawn tick");
			}
		}
	}

	@Test
	void beamStreamSpawnsInForwardHalfAndMaxAxialRemovesCubesPastImpact() {
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		double length = 12.0;
		SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
		int spawned = system.emitBeamOrbitSwarm(11L, 22L, ember,
				0.0, 64.0, 0.0, 0.0, 0.0, 1.0, length, 40, 0.99, false, 64.0);
		assertEquals(40, spawned);
		for (VoxelParticle p : system.voxels()) {
			double axial = p.z; // axis +z; radial drift lies in x/y only
			assertTrue(axial >= 0.02 * length - 1.0E-6
							&& axial <= 0.55 * length + 1.0E-6,
					"per-tick stream spawns within first 0.02..0.55 * length");
			assertTrue(p.axialSpeed >= 3.2 && p.axialSpeed <= 6.8);
			assertEquals(length, p.maxAxial, 0.0);
		}

		// A cube whose axial progress passes maxAxial expires on that tick.
		SpellVoxelParticleSystem capped = new SpellVoxelParticleSystem();
		VoxelParticle cube = new VoxelParticle();
		cube.x = 0.0;
		cube.y = 0.0;
		cube.z = 0.9;
		cube.hasOrbit = true;
		cube.axisOriginZ = 0.0;
		cube.axisDirY = 0.0;
		cube.axisDirZ = 1.0;
		cube.orbitRadius = 0.1;
		cube.angularVel = 1.0;
		cube.axialSpeed = 4.0;
		cube.maxAxial = 1.0;
		cube.lifetimeSec = 5.0f;
		cube.tone = Tone.CORE;
		cube.profile = ember;
		assertTrue(capped.addVoxel(cube));
		capped.tick(0.05f, VfxDetail.FULL); // 0.9 + 4 * 0.05 = 1.1 > 1.0
		assertEquals(0, capped.voxelCount(), "cube beyond maxAxial expires immediately");

		SpellVoxelParticleSystem open = new SpellVoxelParticleSystem();
		VoxelParticle free = new VoxelParticle();
		free.x = 0.0;
		free.y = 0.0;
		free.z = 0.9;
		free.hasOrbit = true;
		free.axisOriginZ = 0.0;
		free.axisDirY = 0.0;
		free.axisDirZ = 1.0;
		free.orbitRadius = 0.1;
		free.angularVel = 1.0;
		free.axialSpeed = 4.0;
		free.maxAxial = Double.POSITIVE_INFINITY;
		free.lifetimeSec = 5.0f;
		free.tone = Tone.CORE;
		free.profile = ember;
		assertTrue(open.addVoxel(free));
		open.tick(0.05f, VfxDetail.FULL);
		assertEquals(1, open.voxelCount());
		assertTrue(open.voxels().get(0).z > 1.0, "cube flows forward down the shaft");
	}

	@Test
	void voxelCubeFacesAreOutwardCcwAndOpaquePipelineCullsAndWritesDepth() throws Exception {
		for (int face = 0; face < 6; face++) {
			float[] normal = SpellVoxelParticleRenderer.FACE_NORMALS[face];
			float[] u = SpellVoxelParticleRenderer.FACE_U[face];
			float[] v = SpellVoxelParticleRenderer.FACE_V[face];
			double[][] corners = new double[4][3];
			for (int corner = 0; corner < 4; corner++) {
				int sx = SpellVoxelParticleRenderer.QUAD_SIGNS[corner][0];
				int sy = SpellVoxelParticleRenderer.QUAD_SIGNS[corner][1];
				for (int axis = 0; axis < 3; axis++) {
					corners[corner][axis] = normal[axis] + u[axis] * sx + v[axis] * sy;
				}
			}
			double[] edge1 = new double[3];
			double[] edge2 = new double[3];
			for (int axis = 0; axis < 3; axis++) {
				edge1[axis] = corners[1][axis] - corners[0][axis];
				edge2[axis] = corners[2][axis] - corners[0][axis];
			}
			double cx = edge1[1] * edge2[2] - edge1[2] * edge2[1];
			double cy = edge1[2] * edge2[0] - edge1[0] * edge2[2];
			double cz = edge1[0] * edge2[1] - edge1[1] * edge2[0];
			double dot = cx * normal[0] + cy * normal[1] + cz * normal[2];
			assertTrue(dot > 0.99, "face " + face + " must be outward CCW (dot=" + dot + ")");
		}

		String pipelines = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellRenderPipelines.java"));
		assertTrue(pipelines.contains("solidVoxelOpaquePipeline"));
		assertTrue(pipelines.contains("solidVoxelAdditivePipeline"));
		assertTrue(pipelines.contains("VANILLA_ENTITY_SHADER"));
		assertTrue(pipelines.contains("withCull(true)"));
		assertTrue(pipelines.contains("withDepthWrite(true)"));
		assertTrue(pipelines.contains("withoutBlend()"));
		assertTrue(pipelines.contains("RenderTypes.entitySolid(WHITE_TEXTURE)"));
		assertTrue(pipelines.contains("solidVoxelOpaqueRenderType(irisActive)"));
		assertTrue(pipelines.contains("solidVoxelAdditiveRenderType(irisActive)"));

		String renderer = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellVoxelParticleRenderer.java"));
		assertTrue(renderer.contains("voxelCubeRenderType(additive, irisActive)"));
		// Flipbook billboards must be CCW toward the camera-facing normal under
		// Iris's culling-enabled additive EYES pipeline: tl -> bl -> br -> tr.
		int tl = renderer.indexOf("tlX, tlY, tlZ, u0, v0");
		int bl = renderer.indexOf("blX, blY, blZ, u0, v1", tl);
		int br = renderer.indexOf("brX, brY, brZ, u1, v1", bl);
		int tr = renderer.indexOf("trX, trY, trZ, u1, v0", br);
		assertTrue(tl >= 0 && bl > tl && br > bl && tr > br,
				"flipbook quad winding must be CCW toward camera normal");

		// Beam node/crystal cubes + flat pieces are culling-safe for Iris.
		String beam = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/BeamGeometryBuilder.java"));
		assertTrue(beam.contains("outwardCcw"));
		assertTrue(beam.contains("crossX * nx + crossY * ny + crossZ * nz"));
		assertTrue(beam.contains("if (irisActive)"));
		assertTrue(beam.contains("backOrder"));
		String client = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxClient.java"));
		assertTrue(client.contains("snapshot.detail(), irisActive)"));
	}

	@Test
	void voxelRendererKeepsEdgeAndMidNonAdditiveAndOnlyCoreBlooms() {
		assertTrue(SpellVoxelParticleRenderer.isAdditiveTone(Tone.CORE));
		assertFalse(SpellVoxelParticleRenderer.isAdditiveTone(Tone.MID));
		assertFalse(SpellVoxelParticleRenderer.isAdditiveTone(Tone.EDGE));
		assertFalse(SpellVoxelParticleRenderer.isAdditiveTone(Tone.DARK_CORE));
		assertFalse(SpellVoxelParticleRenderer.isShadedTone(Tone.MID));
		assertTrue(SpellVoxelParticleRenderer.isShadedTone(Tone.EDGE));
		assertTrue(SpellVoxelParticleRenderer.isShadedTone(Tone.DARK_CORE));
		assertTrue(SpellVoxelParticleRenderer.isBloomTone(Tone.CORE));
		assertFalse(SpellVoxelParticleRenderer.isBloomTone(Tone.MID));
		assertFalse(SpellVoxelParticleRenderer.isBloomTone(Tone.EDGE));
		assertFalse(SpellVoxelParticleRenderer.isBloomTone(Tone.DARK_CORE));

		VoxelParticle mid = new VoxelParticle();
		mid.tone = Tone.MID;
		VoxelParticle core = new VoxelParticle();
		core.tone = Tone.CORE;
		assertFalse(mid.isBloomCaptured(), "MID must not be bloom-captured (no washout)");
		assertTrue(core.isBloomCaptured(), "CORE feeds the 0.50 bloom capture");

		// EDGE cubes keep the profile edge hue but are vivid (not muddy brown).
		for (String effect : new String[]{ "ember", "rime" }) {
			EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
			int vivid = SpellVoxelParticleSystem.vividEdgeColor(profile);
			int raw = profile.edgeColor();
			int rawMax = Math.max((raw >> 16) & 0xFF, Math.max((raw >> 8) & 0xFF, raw & 0xFF));
			int vividMax = Math.max((vivid >> 16) & 0xFF, Math.max((vivid >> 8) & 0xFF, vivid & 0xFF));
			assertTrue(rawMax < 140, effect + " authored edgeColor is dark");
			assertEquals(235, vividMax, effect + " vivid edge normalized bright while keeping hue");
		}
		int emberEdge = SpellVoxelParticleSystem.vividEdgeColor(EffectVfxRegistry.resolvePath("ember"));
		assertTrue(((emberEdge >> 16) & 0xFF) > ((emberEdge >> 8) & 0xFF),
				"Ember edge stays crimson-red (R > G) from profile hue");
	}

	@Test
	void allEffectMasksAreSparseAndAlphaCopiesThresholdAndTintEmberVortex() throws Exception {
		Path masks = Path.of("src/main/resources/assets/voicesorcery/textures/spells/masks");
		Path alpha = masks.resolve("alpha");
		Set<Integer> allowedLevels = Set.of(0, 90, 165, 220, 255);
		for (String effect : ALL_EFFECTS) {
			for (String suffix : new String[]{ "_mask.png", "_secondary.png" }) {
				String name = effect + suffix;
				BufferedImage image = ImageIO.read(masks.resolve(name).toFile());
				assertTrue(image != null, "missing mask " + name);
				assertEquals(128, image.getWidth());
				assertEquals(128, image.getHeight());
				int zeros = 0;
				Set<Integer> levels = new HashSet<>();
				for (int y = 0; y < image.getHeight(); y++) {
					for (int x = 0; x < image.getWidth(); x++) {
						int lum = image.getRaster().getSample(x, y, 0);
						levels.add(lum);
						if (lum == 0) {
							zeros++;
						}
					}
				}
				assertTrue(levels.stream().allMatch(allowedLevels::contains), name + " pixel-art levels");
				assertTrue(levels.size() >= 4 && levels.size() <= 5, name + " 4-5 discrete levels");
				double zeroFraction = zeros / (128.0 * 128.0);
				assertTrue(zeroFraction >= 0.80 && zeroFraction <= 0.86,
						name + " must be 80-85% pure black, got " + (zeroFraction * 100.0) + "%");
			}
		}
		for (String effect : new String[]{ "ember", "vortex" }) {
			EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
			BufferedImage mask = ImageIO.read(masks.resolve(effect + "_mask.png").toFile());
			BufferedImage copy = ImageIO.read(alpha.resolve(effect + "_mask.png").toFile());
			assertTrue(mask != null && copy != null);
			boolean sawCutout = false;
			boolean sawMid = false;
			boolean sawCore = false;
			for (int y = 0; y < 128; y++) {
				for (int x = 0; x < 128; x++) {
					int lum = mask.getRaster().getSample(x, y, 0);
					int r = copy.getRaster().getSample(x, y, 0);
					int g = copy.getRaster().getSample(x, y, 1);
					int b = copy.getRaster().getSample(x, y, 2);
					int a = copy.getRaster().getSample(x, y, 3);
					if (lum < 90) {
						sawCutout = true;
						assertEquals(255, r);
						assertEquals(255, g);
						assertEquals(255, b);
						assertEquals(0, a, "Iris cutout below lum 90");
					} else {
						int expectedTint = lum >= 220 ? profile.coreColor() : profile.midColor();
						assertEquals((expectedTint >> 16) & 0xFF, r, "Iris pre-tint R");
						assertEquals((expectedTint >> 8) & 0xFF, g, "Iris pre-tint G");
						assertEquals(expectedTint & 0xFF, b, "Iris pre-tint B");
						assertEquals(217, a, "Iris streak alpha ~0.85");
						sawMid |= expectedTint == profile.midColor();
						sawCore |= expectedTint == profile.coreColor();
					}
				}
			}
			assertTrue(sawCutout && sawMid && sawCore, effect + " alpha copy covers cutout/mid/core");
		}
	}

	@Test
	void primaryEffectMasksUseContinuousHorizontalDashesInSpacedLanes() throws Exception {
		Path masks = Path.of("src/main/resources/assets/voicesorcery/textures/spells/masks");
		for (String effect : ALL_EFFECTS) {
			String name = effect + "_mask.png";
			BufferedImage image = ImageIO.read(masks.resolve(name).toFile());
			assertTrue(image != null, "missing mask " + name);
			boolean[] litRows = new boolean[32];
			for (int y = 0; y < 32; y++) {
				int x = 0;
				while (x < 32) {
					int lum = image.getRaster().getSample(x * 4, y * 4, 0);
					if (lum == 0) {
						x++;
						continue;
					}
					int start = x;
					while (x < 32
							&& image.getRaster().getSample(x * 4, y * 4, 0) != 0) {
						x++;
					}
					int run = x - start;
					assertTrue(run >= 4 && run <= 12,
							name + " row " + y + " dash run must be 4-12 px, got " + run);
					litRows[y] = true;
				}
			}
			int blocks = 0;
			int litRowCount = 0;
			int y = 0;
			while (y < 32) {
				if (!litRows[y]) {
					y++;
					continue;
				}
				int start = y;
				while (y < 32 && litRows[y]) {
					y++;
				}
				int height = y - start;
				assertTrue(height == 1 || height == 2,
						name + " lane at row " + start + " must be 1-2px tall, got " + height);
				litRowCount += height;
				blocks++;
				if (y < 32) {
					int gapStart = y;
					while (y < 32 && !litRows[y]) {
						y++;
					}
					if (y < 32) {
						assertTrue(y - gapStart >= 2,
								name + " parallel lanes must stay well spaced");
					}
				}
			}
			assertTrue(blocks >= 3 && blocks <= 5,
					name + " must have 3-5 spaced horizontal lanes, got " + blocks);
			assertEquals(blocks * 2, litRowCount,
					name + " all lanes are 2px-tall bold horizontal dashes");
			// Every horizontal run >= 4px guarantees zero isolated 1x1 dust.
			assertTrue(litRowCount > 0 && litRowCount <= 10);
		}
	}

	@Test
	void shaderAndClientWiringImplementCutoutSparsityAndIrisSplit() throws Exception {
		String fsh = Files.readString(Path.of(
				"src/main/resources/assets/voicesorcery/shaders/core/spell_energy.fsh"));
		int pixelStart = fsh.indexOf("if (glowMode > 6.5 && glowMode < 7.5)");
		int blockEnd = fsh.indexOf("if (glowMode > 7.5", pixelStart);
		assertTrue(pixelStart >= 0 && blockEnd > pixelStart);
		String pixelBlock = fsh.substring(pixelStart, blockEnd);
		int threshold = pixelBlock.indexOf("if (rawEnergy < 0.35)");
		int coloring = pixelBlock.indexOf("vec3 pixelCol = rawEnergy >= 0.85 ? coreCol");
		assertTrue(threshold >= 0 && coloring > threshold,
				"hard cutout threshold must run BEFORE band coloring");
		assertTrue(pixelBlock.contains("rawEnergy >= 0.52 ? midCol : edgeCol"));
		assertTrue(fsh.contains("min(1.05, 1.0 + emissiveBoost * 0.05)"));
		assertFalse(pixelBlock.contains("* 1.25"), "no excessive pixel-band multiplier");
		assertFalse(pixelBlock.contains("hotPixel"));
		assertFalse(pixelBlock.contains("Sampler1"),
				"glowMode 7 must not sample noisy secondary 1x1 speckles");
		assertTrue(pixelBlock.contains("vec2 laneUv = texCoord0 + vec2(-stepTime * 1.4, 0.0);"),
				"pixel-energy scroll must be purely forward along u");
		assertTrue(pixelBlock.contains("floor(laneUv.x * 32.0)"),
				"u snapped to 32 along-beam texels");
		assertTrue(pixelBlock.contains("floor(texCoord0.y * 16.0)"),
				"v snapped to 16 chunky across-width texels");
		assertTrue(pixelBlock.contains("* 0.90"), "pixel-energy alpha 0.90");
		assertTrue(fsh.contains("float stepTime = floor((GameTime * 1200.0) * 14.0) / 14.0;"),
				"pixel scroll keeps 14 FPS stepping");

		String client = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxClient.java"));
		assertTrue(client.contains("SpellRenderPipelines.solidSurfaceRenderType("));
		assertTrue(client.contains("SpellRenderPipelines.pixelPlaneMaskRenderType("));
		assertTrue(client.contains("pixelPlaneVc"));
		assertTrue(client.contains("BeamGeometryBuilder.buildBeam("));
		assertTrue(client.contains("GROUND_SEARCH_DEPTH = 5.0"));

		String pipelines = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellRenderPipelines.java"));
		assertTrue(pipelines.contains("solidSurfaceRenderType"));
		assertTrue(pipelines.contains("pixelPlaneMaskRenderType"));
		assertTrue(pipelines.contains("irisEmissiveType(profile.primaryMask()"));
		assertTrue(pipelines.contains("RenderPipelines.TRANSLUCENT_PARTICLE"),
				"Iris additive surfaces must route through the translucent particle layer");
		assertFalse(pipelines.contains("RenderTypes.eyes("),
				"Photon 1.21.11 maps EYES to the opaque solid entity gbuffer");
		assertFalse(pipelines.contains("RenderPipelines.ENERGY_SWIRL"),
				"Photon maps ENERGY_SWIRL to non-emissive ENTITIES_CUTOUT");
		assertFalse(pipelines.contains("RenderPipelines.EYES"),
				"Photon 1.21.11 maps EYES to the opaque solid entity gbuffer");
		assertFalse(pipelines.contains("buildIrisDepthWritingEmissiveType"));
		assertTrue(pipelines.contains("irisSoftHaloRenderType"));
		assertTrue(pipelines.contains("ParticleFormatVertexConsumer"));
		String beam = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/BeamGeometryBuilder.java"));
		assertTrue(beam.contains("HALO_RIBBON_HALF_WIDTH_FACTOR = 0.24f"));
		assertTrue(beam.contains("HALO_RIBBON_ALPHA = 0.24f"));
		assertTrue(beam.contains("HALO_RIBBON_END_FADE_BLOCKS = 0.6f"));
		assertTrue(beam.contains("HALO_QUAD_ALPHA = 0.28f"));
		assertTrue(beam.contains("emitIrisSoftHalo"));
		assertFalse(beam.contains("emitPixelGroundPool"));
		assertTrue(beam.contains("ActiveSpellVfxManager.FORM_BEAM.equals(item.form())"));
		String voxels = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellVoxelParticleRenderer.java"));
		assertTrue(voxels.contains("CORE_HALO_SCALE = 2.4f"));
		assertTrue(voxels.contains("CORE_HALO_ALPHA = 0.30f"));
		assertTrue(voxels.contains("tone == Tone.CORE"));
		assertTrue(voxels.contains("irisSoftHaloRenderType"));

		String cache = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/IrisMaskTextureCache.java"));
		assertTrue(cache.contains("LUMINANCE_CUTOFF = 90"));
		assertTrue(cache.contains("STREAK_ALPHA_LEVEL = 217"));
		assertTrue(cache.contains("STREAK_ALPHA"));
	}
}

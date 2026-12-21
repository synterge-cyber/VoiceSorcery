package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.FlipbookSprite;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.Sheet;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.Tone;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.VoxelParticle;
import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Phase R4 invariants for the rebuilt Detonate and Blink voxel/pixel VFX:
 * four-layer Detonate geometry, three-layer Blink geometry, outward CCW
 * winding on every quad, Iris back-face safety, single dynamically scaled hero
 * BURST puff, shuffled radial-burst tones, Blink suction/arrival/breadcrumb
 * emission, detail-tier budgets and zero vanilla particle spam.
 */
class DetonateBlinkR4Test {
	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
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

		boolean hasSurface(int surfaceMode) {
			return vertices.stream().anyMatch(rec -> rec.uv1y == surfaceMode);
		}

		int rgb(VertexRecord rec) {
			return ((rec.r & 0xFF) << 16) | ((rec.g & 0xFF) << 8) | (rec.b & 0xFF);
		}
	}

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

	private static SpellRenderState.Item detonateItem(String effect, double radius,
			int weight, float ageTicks, float durationTicks) {
		EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
		float progress = Math.max(0.0f, Math.min(1.0f, ageTicks / durationTicks));
		return new SpellRenderState.Item(
				7L, 1L, SpellRenderState.Kind.DETONATE, "detonate", effect, "", profile,
				0.0, 64.0, 0.0, 0, 0, 0, 0.0, 0.0, weight, 4.0,
				DetonateGeometryBuilder.weightScale(weight), radius, 0, ageTicks,
				(int) Math.ceil(durationTicks), progress, ageTicks / 20.0f);
	}

	private static SpellRenderState.Item blinkItem(String effect, double dx, double dy, double dz,
			double extent, int weight, float ageTicks, int durationTicks) {
		EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		float progress = Math.max(0.0f, Math.min(1.0f, ageTicks / durationTicks));
		return new SpellRenderState.Item(
				9L, 1L, SpellRenderState.Kind.BLINK, "blink", effect, "", profile,
				0.0, 64.0, 0.0, dx, dy, dz, length, 0.0, weight, 4.0,
				BlinkGeometryBuilder.sanitizeWeightScale(0.75f + 0.12f * weight),
				extent, 0, ageTicks, durationTicks, progress, ageTicks / 20.0f);
	}

	private static final class CapturedDetonate {
		final CaptureConsumer shell = new CaptureConsumer();
		final CaptureConsumer core = new CaptureConsumer();
		final CaptureConsumer bloom = new CaptureConsumer();
		final CaptureConsumer bounce = new CaptureConsumer();
	}

	private static CapturedDetonate buildDetonate(String effect, float ageTicks,
			boolean shaderMode, boolean irisActive, VfxDetail detail) {
		CapturedDetonate captured = new CapturedDetonate();
		PoseStack.Pose pose = new PoseStack().last();
		DetonateGeometryBuilder.buildDetonate(captured.shell, captured.core,
				captured.bloom, captured.bounce, pose,
				detonateItem(effect, 6.0, 2, ageTicks, 16.0f),
				shaderMode, 0.0f, 0.0f, 0.0, 64.0, 0.0, -0.5f, detail,
				irisActive, WardFirstPersonCue.identityBasis());
		return captured;
	}

	private static final class CapturedBlink {
		final CaptureConsumer shell = new CaptureConsumer();
		final CaptureConsumer core = new CaptureConsumer();
		final CaptureConsumer pixel = new CaptureConsumer();
	}

	private static CapturedBlink buildBlink(String effect, double dx,
			float ageTicks, boolean shaderMode, boolean irisActive, VfxDetail detail) {
		CapturedBlink captured = new CapturedBlink();
		PoseStack.Pose pose = new PoseStack().last();
		BlinkGeometryBuilder.buildBlink(captured.shell, captured.core, captured.pixel, pose,
				blinkItem(effect, dx, 0.0, 0.0, 2.0, 2, ageTicks, 15),
				shaderMode, 0.0f, 0.0f, 0.0, 64.0, 0.0, detail, irisActive);
		return captured;
	}

	@Test
	void detonateGeometryUsesCrispLayersSurfacesWindingAndConsumerSeparation() throws Exception {
		for (String path : new String[] { "vanilla_custom", "vanilla_fallback", "iris" }) {
			boolean shaderMode = "vanilla_custom".equals(path);
			boolean irisActive = "iris".equals(path);
			for (String effect : new String[] { "ember", "vortex" }) {
				String label = effect + "/" + path;
				CapturedDetonate det = buildDetonate(effect, 4.0f, shaderMode, irisActive,
						VfxDetail.FULL);
				assertFalse(det.shell.vertices.isEmpty(), label + " shell geometry emitted");
				assertFalse(det.core.vertices.isEmpty(), label + " blocky flash core emitted");
				assertFalse(det.bounce.vertices.isEmpty(),
						label + " stepped pixel scorch pool emitted outside bloom capture");
				if (irisActive) {
					assertTrue(det.bloom.vertices.size() >= 8,
							label + " Iris FULL emits the single soft radial core halo quad");
				} else {
					assertEquals(0, det.bloom.vertices.size(),
							label + " Iris halo must stay off when not Iris");
				}
				if (shaderMode) {
					assertTrue(det.core.hasSurface(SpellGeometryUtil.SURFACE_CORE),
							label + " dual cubes use SURFACE_CORE");
					assertTrue(det.shell.hasSurface(SpellGeometryUtil.SURFACE_HOOP),
							label + " octagonal shockwave rings use SURFACE_HOOP");
					assertTrue(det.shell.hasSurface(SpellGeometryUtil.SURFACE_GLOW_CORE),
							label + " 8 glowing voxel node gems emitted");
					assertFalse(det.shell.hasSurface(SpellGeometryUtil.SURFACE_CORE),
							label + " core cubes never bleed onto the additive shell");
					assertFalse(det.bounce.hasSurface(SpellGeometryUtil.SURFACE_HOOP),
							label + " scorch pixels stay on bounceGlowVc only");
					for (VertexRecord rec : det.bounce.vertices) {
						assertEquals(SpellGeometryUtil.GLOW_MODE_TEXTURED, rec.uv1y,
								label + " scorch pool uses flat glow fill (pure-white glow texture)");
						assertTrue(rec.a > 0);
					}
				}
				assertAllQuadsOutwardCcW(det.shell, label + " shell");
				assertAllQuadsOutwardCcW(det.core, label + " core");
				assertAllQuadsOutwardCcW(det.bounce, label + " bounce");
				if (!det.bloom.vertices.isEmpty()) {
					assertAllQuadsOutwardCcW(det.bloom, label + " bloom halo");
				}

				EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
				if (!shaderMode) {
					List<VertexRecord> coreVerts = det.core.vertices;
					assertFalse(coreVerts.isEmpty());
					int firstCoreRgb = det.core.rgb(coreVerts.get(0));
					if (profile.additive()) {
						assertEquals(profile.coreColor(), firstCoreRgb,
								label + " additive core uses bright coreColor");
					} else {
						int expectedDark = SpellVoxelParticleSystem.mixRgb(
								profile.edgeColor(), SpellVoxelParticleSystem.DARK_CORE_COLOR, 0.72f);
						assertEquals(expectedDark, firstCoreRgb,
								label + " vortex/rend core uses deep obsidian dark core");
					}
				}
			}
		}

		// Iris FULL halo uses pure-white soft glow quad at alpha <= 0.32.
		CapturedDetonate irisHalo = buildDetonate("ember", 1.0f, false, true, VfxDetail.FULL);
		assertTrue(irisHalo.bloom.vertices.size() >= 8,
				"irisActive FULL emits a single halo quad (front + back faces)");
		for (VertexRecord rec : irisHalo.bloom.vertices) {
			assertTrue(rec.a <= Math.round(0.32f * 255.0f) + 1,
					"halo alpha must stay <= 0.32");
		}
		CapturedDetonate irisReduced = buildDetonate("ember", 1.0f, false, true,
				VfxDetail.REDUCED);
		assertEquals(0, irisReduced.bloom.vertices.size(),
				"Iris halo is FULL-detail only");

		// Ground shockwave outer radius reads the exact resolved radius on the floor.
		CapturedDetonate early = buildDetonate("ember", 0.5f, true, false, VfxDetail.FULL);
		CapturedDetonate later = buildDetonate("ember", 8.0f, true, false, VfxDetail.FULL);
		double earlyMax = maxHorizontal(early.shell.surface(SpellGeometryUtil.SURFACE_HOOP));
		double laterMax = maxHorizontal(later.shell.surface(SpellGeometryUtil.SURFACE_HOOP));
		assertTrue(laterMax > earlyMax, "shockwave sweeps outward to the blast edge");
		float expectedAt8 = DetonateGeometryBuilder.shockwaveRadius(6.0, 8.0f / 16.0f);
		assertTrue(laterMax >= expectedAt8 - 0.01 && laterMax <= expectedAt8 + 0.20,
				"shockwave ring reaches expected radius " + expectedAt8 + " got " + laterMax);
		long groundedRingVerts = early.shell.vertices.stream()
				.filter(rec -> Math.abs(rec.y - (-0.5f + 0.04f)) < 1.0E-4)
				.count();
		assertTrue(groundedRingVerts >= 32,
				"ground shockwave snaps to fieldGroundLocalY + 0.04");
		for (VertexRecord rec : early.bounce.vertices) {
			assertTrue(Math.abs(rec.y - (-0.5f + 0.025f)) < 1.0E-4,
					"scorch pool sits at fieldGroundLocalY + 0.025");
		}

		// FULL adds the 0.78x inner echo ring; REDUCED omits it.
		CapturedDetonate full = buildDetonate("ember", 4.0f, true, false, VfxDetail.FULL);
		CapturedDetonate reduced = buildDetonate("ember", 4.0f, true, false, VfxDetail.REDUCED);
		assertTrue(full.shell.vertices.size() > reduced.shell.vertices.size(),
				"FULL adds the secondary 0.78x inner pixel echo ring");
		CapturedDetonate off = buildDetonate("ember", 4.0f, true, false, VfxDetail.OFF);
		assertEquals(0, off.shell.vertices.size() + off.core.vertices.size()
				+ off.bloom.vertices.size() + off.bounce.vertices.size(),
				"OFF emits zero Detonate geometry");

		String detonate = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/DetonateGeometryBuilder.java"));
		assertFalse(detonate.contains("emitDeformedSphere"));
		assertFalse(detonate.contains("emitSphere"));
		assertFalse(detonate.contains("emitFeatheredRing"));
		assertTrue(detonate.contains("SURFACE_CORE"));
		assertTrue(detonate.contains("SURFACE_HOOP"));
		assertTrue(detonate.contains("if (irisActive)"));
        assertTrue(detonate.contains("back"));
		assertTrue(detonate.contains("emitGlowCellVertex"));
		assertTrue(detonate.contains("bounceGlowVc"));
		assertTrue(detonate.contains("SOFT_GLOW_TEXTURE") || detonate.contains("emitHaloQuad"));
	}

	private static double maxHorizontal(List<VertexRecord> vertices) {
		double max = 0.0;
		for (VertexRecord rec : vertices) {
			max = Math.max(max, Math.hypot(rec.x, rec.z));
		}
		return max;
	}

	@Test
	void blinkGeometryUsesOctagonalSealsWarpSlashesAndDualCubeCore() throws Exception {
		for (String path : new String[] { "vanilla_custom", "vanilla_fallback", "iris" }) {
			boolean shaderMode = "vanilla_custom".equals(path);
			boolean irisActive = "iris".equals(path);
			for (String effect : new String[] { "ember", "vortex" }) {
				String label = effect + "/" + path;
				CapturedBlink blink = buildBlink(effect, 8.0, 4.0f, shaderMode, irisActive,
						VfxDetail.FULL);
				assertFalse(blink.shell.vertices.isEmpty(), label + " seals/nodes emitted");
				assertFalse(blink.core.vertices.isEmpty(), label + " flash core cubes emitted");
				assertFalse(blink.pixel.vertices.isEmpty(), label + " warp-tear planes emitted");
				if (shaderMode) {
					assertTrue(blink.pixel.hasSurface(SpellGeometryUtil.SURFACE_PIXEL_ENERGY),
							label + " warp slashes use SURFACE_PIXEL_ENERGY");
					assertTrue(blink.core.hasSurface(SpellGeometryUtil.SURFACE_CORE),
							label + " dual-cube core uses SURFACE_CORE");
					assertTrue(blink.shell.hasSurface(SpellGeometryUtil.SURFACE_HOOP),
							label + " octagonal seals use SURFACE_HOOP");
					assertTrue(blink.shell.hasSurface(SpellGeometryUtil.SURFACE_GLOW_CORE),
							label + " orbital voxel gem nodes emitted");
					assertFalse(blink.shell.hasSurface(SpellGeometryUtil.SURFACE_PIXEL_ENERGY),
							label + " pixel planes never bleed onto the solid seal consumer");
				}
				assertAllQuadsOutwardCcW(blink.shell, label + " shell");
				assertAllQuadsOutwardCcW(blink.core, label + " core");
				assertAllQuadsOutwardCcW(blink.pixel, label + " pixel");
				EffectVfxProfile profile = EffectVfxRegistry.resolvePath(effect);
				if (!shaderMode) {
					int firstCoreRgb = blink.core.rgb(blink.core.vertices.get(0));
					if (profile.additive()) {
						assertEquals(profile.coreColor(), firstCoreRgb,
								label + " additive flash core uses coreColor");
					} else {
						int expectedDark = SpellVoxelParticleSystem.mixRgb(
								profile.edgeColor(), SpellVoxelParticleSystem.DARK_CORE_COLOR, 0.72f);
						assertEquals(expectedDark, firstCoreRgb,
								label + " vortex/rend flash core uses obsidian dark core");
					}
				}
			}
		}

		// Two perpendicular vertical planes: 8 verts single-sided, 16 under Iris.
		CapturedBlink custom = buildBlink("ember", 0.0, 1.0f, true, false, VfxDetail.FULL);
		assertEquals(8, custom.pixel.vertices.size(),
				"two X-crossed vertical warp planes, one quad each");
		CapturedBlink iris = buildBlink("ember", 0.0, 1.0f, true, true, VfxDetail.FULL);
		assertEquals(16, iris.pixel.vertices.size(),
				"Iris emits reversed back-face twin quads for culled pixel planes");
		float warpHeight = BlinkGeometryBuilder.warpHeight(0.99f);
		float tile = BlinkGeometryBuilder.warpTileLength(0.99f);
		for (VertexRecord rec : custom.pixel.vertices) {
			assertTrue(rec.y >= 0.04f - 1.0E-4
					&& rec.y <= 0.04f + warpHeight + 1.0E-4,
					"warp plane spans height = 2.35 * weightScale");
			assertTrue(rec.v <= 1.0E-4f || Math.abs(rec.v - 1.0f) <= 1.0E-4f,
					"v spans plane width edge 0/1");
		}
		float minU = Float.MAX_VALUE;
		float maxU = -Float.MAX_VALUE;
		for (VertexRecord rec : custom.pixel.vertices) {
			minU = Math.min(minU, rec.u);
			maxU = Math.max(maxU, rec.u);
		}
		assertEquals(warpHeight / tile, maxU - minU, 0.02f,
				"u maps along vertical height so mask lanes shoot vertically");
		assertTrue(maxU - minU > 1.0f, "vertical warp spans multiple pixel tiles");

		// Departure seal contracts inward while dissolving; arrival snaps open
		// at t=0.08..0.25, holds then expands 18% and dissolves.
		float extent = BlinkGeometryBuilder.resolvedExtent(2.0);
		float expectedStartOuter = BlinkGeometryBuilder.SEAL_OUTER_FACTOR * extent
				* BlinkGeometryBuilder.departureSealScale(0.0f);
		float expectedMidOuter = BlinkGeometryBuilder.SEAL_OUTER_FACTOR * extent
				* BlinkGeometryBuilder.departureSealScale(0.25f);
		assertTrue(expectedStartOuter > expectedMidOuter);
		CapturedBlink depStart = buildBlink("ember", 0.0, 0.0f, true, false, VfxDetail.FULL);
		CapturedBlink depMid = buildBlink("ember", 0.0, 0.25f * 15.0f, true, false,
				VfxDetail.FULL);
		assertTrue(maxHorizontal(depStart.shell.vertices)
				> maxHorizontal(depMid.shell.vertices),
				"departure seal contracts inward over t=0..0.45");
		CapturedBlink arrivalEarly = buildBlink("ember", 8.0, 0.25f * 15.0f, true, false,
				VfxDetail.FULL);
		assertTrue(arrivalEarly.shell.vertices.size() > 0);
		assertTrue(maxHorizontal(depStart.shell.vertices) > 0.0);
		assertTrue(arrivalEarly.core.vertices.stream().anyMatch(rec -> rec.x > 4.0),
				"arrival core pops open by t=0.25");

		assertEquals(0, buildBlink("ember", 8.0, 0.0f, true, false, VfxDetail.FULL)
				.pixel.vertices.stream().filter(rec -> rec.x > 4.0).count(),
				"arrival warp starts at t=0.08");

		CapturedBlink off = buildBlink("ember", 8.0, 4.0f, true, false, VfxDetail.OFF);
		assertEquals(0, off.shell.vertices.size() + off.core.vertices.size()
				+ off.pixel.vertices.size(), "OFF emits zero Blink geometry");

		String blink = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/BlinkGeometryBuilder.java"));
		assertFalse(blink.contains("emitVerticalCylinder"));
		assertFalse(blink.contains("emitFeatheredRing"));
		assertFalse(blink.contains("emitTaperedRibbon"));
		assertTrue(blink.contains("SURFACE_PIXEL_ENERGY"));
		assertTrue(blink.contains("SURFACE_CORE"));
		assertTrue(blink.contains("SURFACE_HOOP"));
		assertTrue(blink.contains("WARP_FRAMES = 5"));
		assertTrue(blink.contains("steppedTime"));
		assertTrue(blink.contains("if (irisActive)"));
	}

	@Test
	void radialBurstTonesAreShuffledAcrossIndicesAndSizesAreMinecraftScaled() {
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		EffectVfxProfile vortex = EffectVfxRegistry.resolvePath("vortex");
		for (EffectVfxProfile profile : new EffectVfxProfile[] { ember, vortex }) {
			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			int count = 100;
			assertEquals(count, system.emitRadialVoxelBurst(21L, 31L, profile,
					0, 64, 0, 6.0, count, 64.0));
			Map<Tone, Integer> tones = new EnumMap<>(Tone.class);
			Tone[] sequence = new Tone[count];
			int index = 0;
			for (VoxelParticle p : system.voxels()) {
				tones.merge(p.tone, 1, Integer::sum);
				sequence[index++] = p.tone;
			}
			assertEquals(35, tones.getOrDefault(Tone.CORE, 0), "~35% CORE sparks");
			assertEquals(35, tones.getOrDefault(Tone.MID, 0), "~35% MID cubes");
			Tone edgeTone = profile.additive() ? Tone.EDGE : Tone.DARK_CORE;
			assertEquals(30, tones.getOrDefault(edgeTone, 0), "~30% EDGE/DARK_CORE debris");
			assertEquals(0, tones.getOrDefault(profile.additive() ? Tone.DARK_CORE : Tone.EDGE, 0));
			int transitions = 0;
			for (int i = 1; i < sequence.length; i++) {
				if (sequence[i] != sequence[i - 1]) {
					transitions++;
				}
			}
			assertTrue(transitions >= 30,
					"tones must be shuffled independently of loop index (transitions="
							+ transitions + ")");
			// Each third of the sequential list mixes all three tone families.
			for (int third = 0; third < 3; third++) {
				Set<Tone> seen = new HashSet<>();
				for (int i = third * 33; i < Math.min(count, third * 33 + 33); i++) {
					seen.add(sequence[i]);
				}
				assertTrue(seen.size() >= 2, "tone mixing third " + third);
			}
		}

		// Normal radius size range 0.035..0.12; sublinear growth to 0.18 at 12..20.
		for (double radius : new double[] { 3.0, 6.0, 12.0, 20.0, 64.0 }) {
			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			system.emitRadialVoxelBurst(22L, 32L, ember, 0, 64, 0, radius, 160, 80.0);
			float maxExpected = (float) (radius <= 3.0 ? 0.1201 : Math.min(0.1801, 0.12 * SpellVoxelParticleSystem.burstSizeScale(radius) + 1.0E-4));
			float maxSeen = 0.0f;
			for (VoxelParticle p : system.voxels()) {
				assertTrue(p.baseScale >= 0.035f - 1.0E-5 && p.baseScale <= maxExpected,
						"radius " + radius + " cube scale " + p.baseScale
								+ " must stay <= " + maxExpected);
				maxSeen = Math.max(maxSeen, p.baseScale);
			}
			if (radius >= 12.0) {
				assertTrue(maxSeen > 0.145f,
						"radius " + radius + " grows modestly above normal scale");
				assertTrue(maxSeen <= 0.1801f,
						"huge detonations never spawn giant 0.28 bricks");
			}
		}
	}

	@Test
	void detonateSingleHeroPuffDeduplicatesAndScalesMonotonically() {
		EffectVfxProfile ember = EffectVfxRegistry.resolvePath("ember");
		float[] radii = { 3.0f, 6.0f, 12.0f, 20.0f };
		float previousEnd = 0.0f;
		for (float radius : radii) {
			SpellVoxelParticleSystem system = new SpellVoxelParticleSystem();
			Set<Long> emitted = new HashSet<>();
			ActiveSpellVfxClient.emitDetonateVoxelsOnce(emitted, system, 5L, 11L,
					ember, 0.0, 64.0, 0.0, radius, 1.0, VfxDetail.FULL, 64.0);
			assertEquals(1L, system.sprites().stream()
					.filter(sprite -> sprite.sheet == Sheet.BURST).count(),
					"exactly one BURST puff at radius " + radius);
			assertEquals(1L, system.sprites().stream()
					.filter(sprite -> sprite.sheet == Sheet.SPARK).count());
            assertTrue(system.sprites().stream().noneMatch(sprite -> sprite.sheet == Sheet.SLASH));
			FlipbookSprite puff = system.sprites().stream()
					.filter(sprite -> sprite.sheet == Sheet.BURST).findFirst().orElseThrow();
			float burstRadius = ActiveSpellVfxClient.detonateBurstRadius(radius);
			float sizeFactor = ActiveSpellVfxClient.detonateSizeFactor(1.0);
			assertEquals(burstRadius * 0.95f * sizeFactor, puff.startScale, 1.0E-4f);
			assertEquals(burstRadius * 2.15f * sizeFactor, puff.endScale, 1.0E-4f);
			assertTrue(puff.endScale > previousEnd, "puff scales monotonically with radius");
			previousEnd = puff.endScale;
			assertEquals(0.58f, puff.lifetimeSec, 1.0E-6f);
			assertTrue(puff.additive && puff.dissolveTail);
			assertTrue(system.voxels().size() <= 160);
			assertEquals(ActiveSpellVfxClient.detonateBurstVoxelCount(burstRadius,
					VfxDetail.FULL), system.voxelCount());

			// Same visualId never fires twice (START + IMPACT dedupe).
			int spritesBefore = system.spriteCount();
			int voxelsBefore = system.voxelCount();
			assertEquals(0, ActiveSpellVfxClient.emitDetonateVoxelsOnce(emitted, system,
					5L, 12L, ember, 0.0, 64.0, 0.0, radius, 1.0, VfxDetail.FULL, 64.0));
			assertEquals(spritesBefore, system.spriteCount(), "no duplicate hero puff");
			assertEquals(voxelsBefore, system.voxelCount(), "no duplicate debris burst");
		}

		// Size scales monotonically with weightScale.
		SpellVoxelParticleSystem low = new SpellVoxelParticleSystem();
		SpellVoxelParticleSystem high = new SpellVoxelParticleSystem();
		ActiveSpellVfxClient.emitDetonateVoxels(low, 6L, 1L, ember, 0, 64, 0,
				6.0, 0.75, VfxDetail.FULL, 64.0);
		ActiveSpellVfxClient.emitDetonateVoxels(high, 6L, 1L, ember, 0, 64, 0,
				6.0, 2.25, VfxDetail.FULL, 64.0);
		FlipbookSprite lowPuff = low.sprites().stream()
				.filter(sprite -> sprite.sheet == Sheet.BURST).findFirst().orElseThrow();
		FlipbookSprite highPuff = high.sprites().stream()
				.filter(sprite -> sprite.sheet == Sheet.BURST).findFirst().orElseThrow();
		assertTrue(highPuff.endScale > lowPuff.endScale,
				"weightScale scales the single hero puff up");
		assertTrue(ActiveSpellVfxClient.detonateSizeFactor(2.25)
				> ActiveSpellVfxClient.detonateSizeFactor(0.75));

		// Counts: clamp(round(28 + R*12), 48, 160) FULL, ~35% REDUCED, 0 OFF.
		assertEquals(48, ActiveSpellVfxClient.detonateBurstVoxelCount(1.0, VfxDetail.FULL));
		assertEquals(64, ActiveSpellVfxClient.detonateBurstVoxelCount(3.0, VfxDetail.FULL));
		assertEquals(100, ActiveSpellVfxClient.detonateBurstVoxelCount(6.0, VfxDetail.FULL));
		assertEquals(160, ActiveSpellVfxClient.detonateBurstVoxelCount(12.0, VfxDetail.FULL));
		assertEquals(160, ActiveSpellVfxClient.detonateBurstVoxelCount(20.0, VfxDetail.FULL));
		assertEquals(0, ActiveSpellVfxClient.detonateBurstVoxelCount(6.0, VfxDetail.OFF));
		int reduced = ActiveSpellVfxClient.detonateBurstVoxelCount(6.0, VfxDetail.REDUCED);
		assertTrue(reduced >= 33 && reduced <= 37, "REDUCED is ~35% of FULL");
	}

	@Test
	void blinkVoxelEmissionSuctionArrivalBreadcrumbsAndDetailBudgets() {
		EffectVfxProfile rime = EffectVfxRegistry.resolvePath("rime");

		// Suction cubes move inward over the first ticks.
		SpellVoxelParticleSystem suction = new SpellVoxelParticleSystem();
		int spawned = suction.emitInwardVoxelSuction(31L, 4L, rime, 0, 65, 0, 2.0, 24, 64.0);
		assertEquals(24, spawned);
		double before = 0.0;
		for (VoxelParticle p : suction.voxels()) {
			before += Math.sqrt(p.x * p.x + (p.y - 65.0) * (p.y - 65.0) + p.z * p.z);
		}
		suction.tick(0.05f, VfxDetail.FULL);
		suction.tick(0.05f, VfxDetail.FULL);
		double after = 0.0;
		for (VoxelParticle p : suction.voxels()) {
			after += Math.sqrt(p.x * p.x + (p.y - 65.0) * (p.y - 65.0) + p.z * p.z);
		}
		assertTrue(after < before, "departure cubes have inward suction velocity");

		// Breadcrumbs sit along the departure -> arrival travel line with CORE/MID tones.
		SpellVoxelParticleSystem crumbs = new SpellVoxelParticleSystem();
		int crumbCount = 20;
		assertEquals(crumbCount, crumbs.emitBlinkBreadcrumbs(32L, 5L, rime,
				0.0, 65.0, 0.0, 10.0, 65.0, 0.0, crumbCount, 64.0));
		boolean sawCore = false;
		boolean sawMid = false;
		for (VoxelParticle p : crumbs.voxels()) {
			assertTrue(p.tone == Tone.CORE || p.tone == Tone.MID,
					"breadcrumb sparks are CORE/MID only");
			sawCore |= p.tone == Tone.CORE;
			sawMid |= p.tone == Tone.MID;
			assertTrue(p.x >= -0.20 && p.x <= 10.20, "breadcrumb stays on the travel line");
			assertTrue(Math.abs(p.y - 65.0) <= 0.20);
			assertTrue(Math.abs(p.z) <= 0.20);
			assertTrue(p.baseScale >= 0.035f && p.baseScale <= 0.075f);
		}
		assertTrue(sawCore && sawMid, "breadcrumbs mix CORE/MID independently of index");

		// Client blink counts/breadcrumb bounds and detail tiers.
		assertEquals(24, ActiveSpellVfxClient.blinkDepartureCount(VfxDetail.FULL));
		assertEquals(9, ActiveSpellVfxClient.blinkDepartureCount(VfxDetail.REDUCED));
		assertEquals(0, ActiveSpellVfxClient.blinkDepartureCount(VfxDetail.OFF));
		assertEquals(36, ActiveSpellVfxClient.blinkArrivalCount(VfxDetail.FULL));
		assertEquals(12, ActiveSpellVfxClient.blinkArrivalCount(VfxDetail.REDUCED));
		assertEquals(0, ActiveSpellVfxClient.blinkArrivalCount(VfxDetail.OFF));
		assertEquals(0, ActiveSpellVfxClient.blinkBreadcrumbCount(1.5, VfxDetail.FULL));
		assertEquals(6, ActiveSpellVfxClient.blinkBreadcrumbCount(2.0, VfxDetail.FULL));
		assertEquals(20, ActiveSpellVfxClient.blinkBreadcrumbCount(10.0, VfxDetail.FULL));
		assertEquals(20, ActiveSpellVfxClient.blinkBreadcrumbCount(64.0, VfxDetail.FULL));
		assertEquals(0, ActiveSpellVfxClient.blinkBreadcrumbCount(10.0, VfxDetail.REDUCED));
		assertEquals(0, ActiveSpellVfxClient.blinkBreadcrumbCount(10.0, VfxDetail.OFF));

		SpellVoxelParticleSystem full = new SpellVoxelParticleSystem();
		ActiveSpellVfxClient.emitBlinkVoxels(full, 33L, 6L, rime,
				0.0, 64.0, 0.0, 8.0, 0.0, 0.0, 2.0, 0.99, VfxDetail.FULL, 64.0);
		assertEquals(24 + 36 + 16, full.voxelCount(),
				"FULL emits 24 departure + 36 arrival + 16 breadcrumbs for 8 blocks");
		assertEquals(2, full.spriteCount(), "departure + arrival SPARK flipbook pops");
		assertTrue(full.sprites().stream().allMatch(s -> s.sheet == Sheet.SPARK));
		FlipbookSprite arrivalPop = full.sprites().stream()
				.filter(s -> s.x > 4.0).findFirst().orElseThrow();
		float extent = BlinkGeometryBuilder.resolvedExtent(2.0);
		assertEquals(extent * 0.65f, arrivalPop.startScale, 1.0E-4f);
		assertEquals(extent * 1.45f, arrivalPop.endScale, 1.0E-4f);
		assertEquals(0.28f, arrivalPop.lifetimeSec, 1.0E-6f);

		SpellVoxelParticleSystem reduced = new SpellVoxelParticleSystem();
		ActiveSpellVfxClient.emitBlinkVoxels(reduced, 33L, 6L, rime,
				0.0, 64.0, 0.0, 8.0, 0.0, 0.0, 2.0, 0.99, VfxDetail.REDUCED, 64.0);
		assertEquals(9 + 12, reduced.voxelCount(),
				"REDUCED emits 9 departure + 12 arrival cubes with no breadcrumbs");
		assertEquals(2, reduced.spriteCount());

		SpellVoxelParticleSystem off = new SpellVoxelParticleSystem();
		assertEquals(0, ActiveSpellVfxClient.emitBlinkVoxels(off, 33L, 6L, rime,
				0.0, 64.0, 0.0, 8.0, 0.0, 0.0, 2.0, 0.99, VfxDetail.OFF, 64.0));
		assertEquals(0, off.activeCount());
	}

	@Test
	void managerDisablesVanillaParticleSpamAndClientWiringUsesOneHeroPuff() throws Exception {
		ActiveSpellVfxManager detonateManager = new ActiveSpellVfxManager();
		dev.voicesorcery.network.FormVisualS2C detonate = new dev.voicesorcery.network.FormVisualS2C(
				71L, dev.voicesorcery.network.FormVisualS2C.Action.IMPACT,
				"detonate", "ember", "", 0, 64, 0, 0, 0, 0, 6.0,
				0, 0, 0, 0, 0, 0, 3, 8.0);
		assertTrue(detonateManager.accept(detonate, 1L, VfxDetail.FULL));
		assertTrue(detonateManager.tick(1L, VfxDetail.FULL).isEmpty(),
				"Detonate IMPACT emits zero legacy vanilla particles");
		ActiveSpellVfxManager blinkManager = new ActiveSpellVfxManager();
		dev.voicesorcery.network.FormVisualS2C blink = new dev.voicesorcery.network.FormVisualS2C(
				72L, dev.voicesorcery.network.FormVisualS2C.Action.START,
				"blink", "rime", "", 0, 64, 0, 8, 0, 0, 2.0,
				0, 0, 15, 0, 0, 1, 2, 0.0);
		assertTrue(blinkManager.accept(blink, 1L, VfxDetail.FULL));
		assertTrue(blinkManager.tick(1L, VfxDetail.FULL).isEmpty(),
				"Blink START emits zero legacy vanilla particles");
		assertEquals(0L, blinkManager.lastTickParticleCount());

		String manager = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxManager.java"));
		assertTrue(manager.contains("FORM_BEAM.equals(shot.form()) || FORM_DETONATE.equals(shot.form())")
				|| manager.contains("FORM_DETONATE.equals(shot.form())"));
		assertTrue(manager.contains("visual.isBeam() || visual.isDetonate() || visual.isBlink()"));

		String client = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxClient.java"));
		assertTrue(client.contains("EMITTED_DETONATE_VISUAL_IDS"));
		assertTrue(client.contains("emitDetonateVoxelsOnce"));
		assertTrue(client.contains("detonateSizeFactor"));
		assertTrue(client.contains("emitInwardVoxelSuction"));
		assertTrue(client.contains("emitBlinkBreadcrumbs"));
		assertTrue(client.contains("blinkBreadcrumbCount"));
		assertTrue(client.contains("bounceGlowVc"));
		assertTrue(client.contains("detonateScorch"));
		int risingBlock = client.indexOf("FORM_ZONE.equals(form)");
		int detonateBranch = client.indexOf("FORM_DETONATE.equals(form)");
		assertNotEquals(-1, risingBlock);
		assertTrue(detonateBranch > 0);
		String risingMotesBlock = client.substring(client.indexOf("emitRisingMotes("));
		assertTrue(risingMotesBlock.contains("FORM_ZONE.equals(form)"));
		assertFalse(client.substring(risingBlock, client.indexOf("EMITTED_START_VISUALS.retainAll"))
				.contains("FORM_DETONATE.equals(form)"),
				"Detonate removed from rising Zone motes branch");
	}
}

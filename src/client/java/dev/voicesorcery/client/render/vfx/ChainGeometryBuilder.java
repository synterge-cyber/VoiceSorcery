package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

/**
 * Phase R3 procedural chain lightning: crisp 12 FPS stepped 4-sided
 * square-prism jagged bolts between a chain hop's endpoints.
 *
 * <p>The hop {@code A -> B} is subdivided into
 * {@code clamp(round(dist * 2.2), 5, 18)} segments (max 10 under REDUCED),
 * pinned at both endpoints with a {@code sin(pi * u)} amplitude envelope and a
 * {@code clamp(dist * 0.16, 0.18, 0.90)} amplitude. Interior elbow offsets are
 * re-seeded deterministically at 12 FPS and quantized toward crisp 45-degree
 * angular offsets with banded radii, so the bolt reads like sharp blocky
 * lightning rather than a smooth sine ribbon.
 *
 * <p>Each hop segment is extruded as a 4-sided square prism: an inner solid
 * core prism (bright additive coreColor, or dark translucent for vortex/rend)
 * and, at FULL detail, an outer pixel-energy prism sampled through
 * {@code SURFACE_PIXEL_ENERGY} on the always-additive shell pass (4-band
 * quantization + 4x4 Bayer dither dissolve). FULL detail also emits 1-2 short
 * jagged two-segment square-prism micro-forks from interior elbows, tapering
 * to sharp tips.
 *
 * <p>Lifecycle: Snap-In (0.00 -> 0.15), 12 FPS crackle sustain (0.15 -> 0.65)
 * and 4x4 Bayer pixel-dither dissolve (0.65 -> 1.00).
 */
public final class ChainGeometryBuilder {
	public static final float CRACKLE_FPS = 12.0f;
	static final float SEGMENT_DENSITY = 2.2f;
	static final int MIN_SEGMENTS = 5;
	static final int MAX_SEGMENTS_FULL = 18;
	static final int MAX_SEGMENTS_REDUCED = 10;
	static final float AMPLITUDE_FACTOR = 0.16f;
	static final float MIN_AMPLITUDE = 0.18f;
	static final float MAX_AMPLITUDE = 0.90f;
	static final float SNAP_IN_END = 0.15f;
	static final float SUSTAIN_END = 0.65f;
	static final float DISSOLVE_SPAN = 0.35f;
	static final float CORE_RADIUS_FACTOR = 0.042f;
	static final float OUTER_RADIUS_FACTOR = 0.105f;
	static final float FORK_RADIUS_FACTOR = 0.028f;
	static final float FORK_MIN_LENGTH = 0.5f;
	static final float FORK_MAX_LENGTH = 1.1f;
	static final float CORE_ALPHA = 0.94f;
	static final float DARK_CORE_ALPHA = 0.92f;
	static final float OUTER_ALPHA = 0.90f;
	static final float FORK_ALPHA = 0.86f;
	static final float OUTER_RAMP_BAND = 0.72f;
	static final float FORK_RAMP_BAND = 0.80f;
	static final float TEXTURE_FPS = 14.0f;
	static final float UV_LENGTH_SCALE = 0.5f;
	static final float SNAP_START_SCALE = 0.30f;
	static final float SNAP_START_ALPHA = 0.35f;

	private ChainGeometryBuilder() {
	}

	// ------------------------------------------------------------------
	// Public draw entry points
	// ------------------------------------------------------------------

	/** Compatibility overload: renders both passes through one consumer. */
	public static void build(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		build(vc, vc, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, detail);
	}

	/**
	 * Builds the chain hop. {@code shellVc} is always the additive outer pass;
	 * {@code coreVc} is the core pass (additive for additive Effects,
	 * translucent dark for vortex/rend).
	 */
	public static void build(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		if (item == null || pose == null || detail == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		VertexConsumer outer = shellVc != null ? shellVc : coreVc;
		if (core == null) {
			return;
		}
		if (outer == null) {
			outer = core;
		}
		double dx = item.dx();
		double dy = item.dy();
		double dz = item.dz();
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (length < 0.01) {
			return;
		}
		int segments = segmentCount(length, detail);
		if (segments <= 0) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float ws = BeamGeometryBuilder.sanitizeWeightScale(item.weightScale());
		float ageSec = Math.max(0.0f, item.ageSeconds());
		float durationSec = Math.max(0.01f, item.durationSeconds());
		float t = SpellGeometryUtil.clamp01(ageSec / durationSec);
		float amplitude = amplitude(length);
		double[] basis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		int step = (int) Math.floor(ageSec * 12.0f);

		long visualId = item.visualId();
		double[] px = new double[segments + 1];
		double[] py = new double[segments + 1];
		double[] pz = new double[segments + 1];
		px[0] = 0.0;
		py[0] = 0.0;
		pz[0] = 0.0;
		px[segments] = dx;
		py[segments] = dy;
		pz[segments] = dz;
		for (int i = 1; i < segments; i++) {
			double u = i / (double) segments;
			double[] offset = elbowOffset(visualId, step, i, segments, amplitude);
			px[i] = basis[0] * length * u + basis[3] * offset[0] + basis[6] * offset[1];
			py[i] = basis[1] * length * u + basis[4] * offset[0] + basis[7] * offset[1];
			pz[i] = basis[2] * length * u + basis[5] * offset[0] + basis[8] * offset[1];
		}

		float snapScale;
		float alphaMul;
		float dissolve;
		if (t < SNAP_IN_END) {
			float p = SpellGeometryUtil.clamp01(t / SNAP_IN_END);
			snapScale = SpellGeometryUtil.lerp(SNAP_START_SCALE, 1.0f, easeOutCubic(p));
			alphaMul = SpellGeometryUtil.lerp(SNAP_START_ALPHA, 1.0f,
					SpellGeometryUtil.smoothstep(p));
			dissolve = 0.0f;
		} else if (t < SUSTAIN_END) {
			snapScale = 1.0f;
			alphaMul = 1.0f;
			dissolve = 0.0f;
		} else {
			float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
			snapScale = 1.0f;
			alphaMul = 1.0f;
			dissolve = p;
		}

		// 14 FPS snapped texture scrolling while elbow crackle steps at 12 FPS.
		float stepTime = (float) (Math.floor(ageSec * TEXTURE_FPS) / TEXTURE_FPS);
		float steppedScrollU;
		float steppedScrollV;
		if (profile != null) {
			if (shaderMode) {
				steppedScrollU = (float) (profile.scrollU() * stepTime);
				steppedScrollV = (float) (profile.scrollV() * stepTime);
			} else {
				steppedScrollU = (float) ((profile.scrollU() + profile.secondaryScrollU() * 0.6) * stepTime);
				steppedScrollV = (float) ((profile.scrollV() + profile.secondaryScrollV() * 0.6) * stepTime);
			}
		} else {
			steppedScrollU = Float.isFinite(scrollU) ? scrollU : 0.0f;
			steppedScrollV = Float.isFinite(scrollV) ? scrollV : 0.0f;
		}
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		boolean additiveCore = profile != null && profile.additive();
		float coreRadius = CORE_RADIUS_FACTOR * ws * snapScale;
		float outerRadius = OUTER_RADIUS_FACTOR * ws * snapScale;
		float coreAlpha = (additiveCore ? CORE_ALPHA : DARK_CORE_ALPHA) * alphaMul;
		float outerAlpha = OUTER_ALPHA * alphaMul;
		float outerRampU = SpellRenderPipelines.quantizeBand(OUTER_RAMP_BAND);

		double[] p0 = new double[3];
		double cumulative = 0.0;
		for (int i = 0; i < segments; i++) {
			double sx = px[i];
			double sy = py[i];
			double sz = pz[i];
			double ex = px[i + 1];
			double ey = py[i + 1];
			double ez = pz[i + 1];
			double segDx = ex - sx;
			double segDy = ey - sy;
			double segDz = ez - sz;
			double segLen = Math.sqrt(segDx * segDx + segDy * segDy + segDz * segDz);
			if (segLen < 1.0E-5) {
				continue;
			}
			p0[0] = sx;
			p0[1] = sy;
			p0[2] = sz;
			double[] segBasis = SpellGeometryUtil.orthonormalBasis(segDx, segDy, segDz);
			float roll = visualId * 0.13f + i * 0.57f;
			// Inner 4-sided core prism.
			emitSquarePrism(core, pose, p0, segBasis, (float) segLen,
					coreRadius, coreRadius, roll, coreAlpha, shaderMode,
					profile, dissolve, 1.0f, 0.0f, 1.0f, emissive,
					steppedScrollU, steppedScrollV, SpellGeometryUtil.SURFACE_CORE,
					camLocalX, camLocalY, camLocalZ, 0.0f);
			// Outer always-additive pixel-energy prism at FULL detail.
			if (detail == VfxDetail.FULL) {
				emitSquarePrism(outer, pose, p0, segBasis, (float) segLen,
						outerRadius, outerRadius, roll + (float) (Math.PI * 0.25),
						outerAlpha, shaderMode, profile, dissolve,
						outerRampU, 0.0f, 0.0f, emissive,
						steppedScrollU, steppedScrollV,
						SpellGeometryUtil.SURFACE_PIXEL_ENERGY,
						camLocalX, camLocalY, camLocalZ,
						(float) (cumulative * UV_LENGTH_SCALE));
			}
			cumulative += segLen;
		}

		// Secondary micro-forks (FULL detail only), re-seeded at 12 FPS.
		if (detail == VfxDetail.FULL) {
			int forks = forkCount(visualId, step, segments);
			for (int k = 0; k < forks; k++) {
				emitMicroFork(outer, pose, px, py, pz, segments, visualId, step, k,
						ws * snapScale, alphaMul, dissolve, shaderMode, profile,
						emissive, steppedScrollU, steppedScrollV,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	// ------------------------------------------------------------------
	// Pure helpers (unit-testable)
	// ------------------------------------------------------------------

	/** {@code clamp(round(dist * 2.2), 5, 18)}, capped at 10 for REDUCED. */
	public static int segmentCount(double length, VfxDetail detail) {
		if (detail == null || detail == VfxDetail.OFF) {
			return 0;
		}
		double safe = Double.isFinite(length) ? Math.max(0.0, length) : 0.0;
		int segments = (int) Math.round(safe * SEGMENT_DENSITY);
		segments = Math.max(MIN_SEGMENTS, Math.min(MAX_SEGMENTS_FULL, segments));
		if (detail == VfxDetail.REDUCED) {
			segments = Math.min(MAX_SEGMENTS_REDUCED, segments);
		}
		return segments;
	}

	/** {@code clamp(dist * 0.16, 0.18, 0.90)}. */
	static float amplitude(double length) {
		double safe = Double.isFinite(length) ? Math.max(0.0, length) : 0.0;
		return (float) SpellGeometryUtil.clamp(safe * AMPLITUDE_FACTOR, MIN_AMPLITUDE, MAX_AMPLITUDE);
	}

	static int crackleStep(float ageSec) {
		float age = Float.isFinite(ageSec) ? Math.max(0.0f, ageSec) : 0.0f;
		return (int) Math.floor(age * 12.0f);
	}

	/**
	 * Deterministic, angularly quantized elbow offset in the beam's (right, up)
	 * plane. Endpoints stay pinned at zero; interior offsets follow a
	 * {@code sin(pi * u)} envelope and snap their bend direction to 45-degree
	 * increments with banded magnitudes.
	 */
	static double[] elbowOffset(long visualId, int step, int index, int segments, double amplitude) {
		if (index <= 0 || index >= segments || segments <= 1) {
			return new double[]{ 0.0, 0.0 };
		}
		double n1 = SpellGeometryUtil.hashSigned(visualId, step, index, 0x51A7L + 11L);
		double n2 = SpellGeometryUtil.hashSigned(visualId, step, index, 0x51A7L + 29L);
		double angle = Math.atan2(n2, n1);
		double snappedAngle = Math.round(angle / (Math.PI * 0.25)) * (Math.PI * 0.25);
		double rawMag = Math.min(1.0, Math.hypot(n1, n2) * 0.82);
		double band = Math.max(0.35, Math.round(Math.max(0.35, rawMag) * 4.0) / 4.0);
		double u = index / (double) segments;
		double envelope = Math.sin(Math.PI * u);
		double magnitude = amplitude * envelope * band;
		return new double[]{
				Math.cos(snappedAngle) * magnitude,
				Math.sin(snappedAngle) * magnitude
		};
	}

	/**
	 * World-space elbow position for the crackle voxel emitter. Mirrors the
	 * exact quantized path points built by {@link #build}.
	 */
	public static double[] elbowWorldPosition(long visualId, int step, int index, int segments,
			double originX, double originY, double originZ,
			double dx, double dy, double dz, double length) {
		double safeLength = Double.isFinite(length) ? Math.max(0.0, length) : 0.0;
		double[] basis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		if (index <= 0 || index >= segments || segments <= 1) {
			double u = SpellGeometryUtil.clamp(index / (double) Math.max(1, segments), 0.0, 1.0);
			return new double[]{
					originX + dx * u,
					originY + dy * u,
					originZ + dz * u
			};
		}
		double u = index / (double) segments;
		double[] offset = elbowOffset(visualId, step, index, segments, amplitude(safeLength));
		return new double[]{
				originX + basis[0] * safeLength * u + basis[3] * offset[0] + basis[6] * offset[1],
				originY + basis[1] * safeLength * u + basis[4] * offset[0] + basis[7] * offset[1],
				originZ + basis[2] * safeLength * u + basis[5] * offset[0] + basis[8] * offset[1]
		};
	}

	static int forkCount(long visualId, int step, int segments) {
		if (segments < 2) {
			return 0;
		}
		if (segments < 8) {
			return 1;
		}
		double roll = SpellGeometryUtil.hashUnit(visualId, step, 0, 0xF04A17L);
		return 1 + (int) Math.floor(roll * 2.0);
	}

	static float dissolveAt(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= SUSTAIN_END) {
			return 0.0f;
		}
		return SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
	}

	static float snapInScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t >= SNAP_IN_END) {
			return 1.0f;
		}
		return SpellGeometryUtil.lerp(SNAP_START_SCALE, 1.0f,
				easeOutCubic(t / SNAP_IN_END));
	}

	static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	// ------------------------------------------------------------------
	// Geometry emission
	// ------------------------------------------------------------------

	/**
	 * Emits one 4-sided square-prism segment from {@code p0} along {@code basis}
	 * forward for {@code length}, with optional start/end radius taper. Cross
	 * section corners sit at {@code roll + 45 + i*90} degrees so the prism faces
	 * are crisp flat-shaded squares.
	 */
	private static void emitSquarePrism(VertexConsumer vc, PoseStack.Pose pose,
			double[] p0, double[] basis, float length, float radiusStart, float radiusEnd,
			float roll, float alpha, boolean shaderMode, EffectVfxProfile profile,
			float dissolve, float rampU, float fresnelNorm, float coreMix, float emissive,
			float scrollU, float scrollV, int surfaceMode,
			double camLocalX, double camLocalY, double camLocalZ, float uvLengthStart) {
		if (vc == null || length <= 1.0E-5f || alpha <= 0.002f
				|| radiusStart <= 0.0005f || radiusEnd <= 0.0005f) {
			return;
		}
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };
		float fallbackFade = shaderMode ? 1.0f : SpellGeometryUtil.clamp01(1.0f - dissolve);
		double cornerBase = roll + Math.PI * 0.25;
		for (int side = 0; side < 4; side++) {
			double a0 = cornerBase + side * (Math.PI * 0.5);
			double a1 = cornerBase + (side + 1) * (Math.PI * 0.5);
			double cos0 = Math.cos(a0);
			double sin0 = Math.sin(a0);
			double cos1 = Math.cos(a1);
			double sin1 = Math.sin(a1);
			double normalAngle = roll + Math.PI * 0.5 + side * (Math.PI * 0.5);
			double cosN = Math.cos(normalAngle);
			double sinN = Math.sin(normalAngle);
			float nx = (float) (right[0] * cosN + up[0] * sinN);
			float ny = (float) (right[1] * cosN + up[1] * sinN);
			float nz = (float) (right[2] * cosN + up[2] * sinN);
			float u0 = side / 4.0f;
			float u1 = (side + 1) / 4.0f;
			float v0 = uvLengthStart;
			float v1 = uvLengthStart + length * UV_LENGTH_SCALE;
			emitPrismVertex(vc, pose, p0, right, up, forward, 0.0f, radiusStart,
					cos0, sin0, u0, v0, nx, ny, nz, alpha, fallbackFade, shaderMode,
					profile, dissolve, rampU, fresnelNorm, coreMix, emissive,
					scrollU, scrollV, surfaceMode, camLocalX, camLocalY, camLocalZ);
			emitPrismVertex(vc, pose, p0, right, up, forward, 0.0f, radiusStart,
					cos1, sin1, u1, v0, nx, ny, nz, alpha, fallbackFade, shaderMode,
					profile, dissolve, rampU, fresnelNorm, coreMix, emissive,
					scrollU, scrollV, surfaceMode, camLocalX, camLocalY, camLocalZ);
			emitPrismVertex(vc, pose, p0, right, up, forward, length, radiusEnd,
					cos1, sin1, u1, v1, nx, ny, nz, alpha, fallbackFade, shaderMode,
					profile, dissolve, rampU, fresnelNorm, coreMix, emissive,
					scrollU, scrollV, surfaceMode, camLocalX, camLocalY, camLocalZ);
			emitPrismVertex(vc, pose, p0, right, up, forward, length, radiusEnd,
					cos0, sin0, u0, v1, nx, ny, nz, alpha, fallbackFade, shaderMode,
					profile, dissolve, rampU, fresnelNorm, coreMix, emissive,
					scrollU, scrollV, surfaceMode, camLocalX, camLocalY, camLocalZ);
		}
	}

	private static void emitPrismVertex(VertexConsumer vc, PoseStack.Pose pose,
			double[] p0, double[] right, double[] up, double[] forward,
			float s, float radius, double cos, double sin, float u, float v,
			float nx, float ny, float nz, float alpha, float fallbackFade,
			boolean shaderMode, EffectVfxProfile profile, float dissolve,
			float rampU, float fresnelNorm, float coreMix, float emissive,
			float scrollU, float scrollV, int surfaceMode,
			double camLocalX, double camLocalY, double camLocalZ) {
		double rx = right[0] * cos + up[0] * sin;
		double ry = right[1] * cos + up[1] * sin;
		double rz = right[2] * cos + up[2] * sin;
		float x = (float) (p0[0] + forward[0] * s + rx * radius);
		float y = (float) (p0[1] + forward[1] * s + ry * radius);
		float z = (float) (p0[2] + forward[2] * s + rz * radius);
		float camDist = BeamGeometryBuilder.distToCam(x, y, z,
				camLocalX, camLocalY, camLocalZ);
		float camFade = BeamGeometryBuilder.nearCameraAlpha(camDist);
		float vertexAlpha = shaderMode ? alpha * camFade : alpha * fallbackFade * camFade;
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, rampU, dissolve, fresnelNorm, vertexAlpha,
				emissive, scrollU, scrollV, coreMix, surfaceMode);
	}

	private static void emitMicroFork(VertexConsumer vc, PoseStack.Pose pose,
			double[] px, double[] py, double[] pz, int segments,
			long visualId, int step, int forkIndex, float ws, float alphaMul,
			float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float emissive, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || segments < 2) {
			return;
		}
		int interiorCount = segments - 1;
		long h = (long) Math.floor(SpellGeometryUtil.hashUnit(
				visualId, step, forkIndex, 0xF04A01L) * interiorCount * 1000.0);
		int elbowIndex = 1 + (int) Math.floorMod(h, interiorCount);
		double bx = px[elbowIndex];
		double by = py[elbowIndex];
		double bz = pz[elbowIndex];
		double forkLen = SpellGeometryUtil.lerp(FORK_MIN_LENGTH, FORK_MAX_LENGTH,
				(float) SpellGeometryUtil.hashUnit(visualId, step, forkIndex, 0xF04A02L));
		double[] dirA = randomUnitDirection(visualId, step, forkIndex, 0xF04A03L);
		double[] jitter = randomUnitDirection(visualId, step, forkIndex, 0xF04A04L);
		double[] dirB = normalizeOr(
				dirA[0] * 0.72 + jitter[0] * 0.55,
				dirA[1] * 0.72 + jitter[1] * 0.55,
				dirA[2] * 0.72 + jitter[2] * 0.55,
				dirA[0], dirA[1], dirA[2]);
		double[] midDelta = randomUnitDirection(visualId, step, forkIndex, 0xF04A05L);
		double firstLen = forkLen * 0.55;
		double secondLen = forkLen * 0.45;
		double mx = bx + dirA[0] * firstLen + midDelta[0] * forkLen * 0.10;
		double my = by + dirA[1] * firstLen + midDelta[1] * forkLen * 0.10;
		double mz = bz + dirA[2] * firstLen + midDelta[2] * forkLen * 0.10;
		double tx = mx + dirB[0] * secondLen;
		double ty = my + dirB[1] * secondLen;
		double tz = mz + dirB[2] * secondLen;
		float baseRadius = FORK_RADIUS_FACTOR * ws;
		float midRadius = baseRadius * 0.62f;
		float tipRadius = Math.max(0.0015f, baseRadius * 0.12f);
		float rampU = SpellRenderPipelines.quantizeBand(FORK_RAMP_BAND);
		float alpha = FORK_ALPHA * alphaMul;
		double[] p0 = { bx, by, bz };
		double[] p1 = { mx, my, mz };
		emitForkSegment(vc, pose, p0, mx, my, mz, firstLen,
				baseRadius, midRadius, alpha, dissolve, shaderMode, profile,
				rampU, emissive, scrollU, scrollV, 0.0f,
				camLocalX, camLocalY, camLocalZ, visualId + forkIndex * 0.41f);
		emitForkSegment(vc, pose, p1, tx, ty, tz, secondLen,
				midRadius, tipRadius, alpha * 0.88f, dissolve, shaderMode, profile,
				rampU, emissive, scrollU, scrollV, (float) (firstLen * UV_LENGTH_SCALE),
				camLocalX, camLocalY, camLocalZ, visualId + forkIndex * 0.41f + 0.7f);
	}

	private static void emitForkSegment(VertexConsumer vc, PoseStack.Pose pose,
			double[] p0, double ex, double ey, double ez, double length,
			float rStart, float rEnd, float alpha, float dissolve,
			boolean shaderMode, EffectVfxProfile profile, float rampU, float emissive,
			float scrollU, float scrollV, float uvStart,
			double camLocalX, double camLocalY, double camLocalZ, float roll) {
		double dx = ex - p0[0];
		double dy = ey - p0[1];
		double dz = ez - p0[2];
		double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1.0E-5) {
			return;
		}
		double[] segBasis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		// Outer additive prism always; fork outer pixel surface uses crisp fade fallback.
		emitSquarePrism(vc, pose, p0, segBasis, (float) len, rStart, rEnd, roll,
				alpha, shaderMode, profile, dissolve, rampU, 0.0f, 0.0f,
				emissive, scrollU, scrollV, SpellGeometryUtil.SURFACE_PIXEL_ENERGY,
				camLocalX, camLocalY, camLocalZ, uvStart);
	}

	private static double[] randomUnitDirection(long visualId, int step, int index, long salt) {
		double z = SpellGeometryUtil.hashSigned(visualId, step, index, salt) * 0.85;
		double angle = SpellGeometryUtil.hashUnit(visualId, step, index, salt + 37L) * Math.PI * 2.0;
		double r = Math.sqrt(Math.max(0.0, 1.0 - z * z));
		return new double[]{ Math.cos(angle) * r, z, Math.sin(angle) * r };
	}

	private static double[] normalizeOr(double x, double y, double z,
			double fallbackX, double fallbackY, double fallbackZ) {
		double length = Math.sqrt(x * x + y * y + z * z);
		if (!Double.isFinite(length) || length < 1.0E-8) {
			double fLen = Math.sqrt(fallbackX * fallbackX + fallbackY * fallbackY
					+ fallbackZ * fallbackZ);
			if (!Double.isFinite(fLen) || fLen < 1.0E-8) {
				return new double[]{ 1.0, 0.0, 0.0 };
			}
			return new double[]{ fallbackX / fLen, fallbackY / fLen, fallbackZ / fLen };
		}
		return new double[]{ x / length, y / length, z / length };
	}
}

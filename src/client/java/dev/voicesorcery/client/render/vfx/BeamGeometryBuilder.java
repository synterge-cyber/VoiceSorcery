package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

/**
 * Procedural 3D beam geometry matching the tight beam concept:
 * <ol>
 *   <li>a laser-straight inner core cylinder (unmasked solid coreColor for
 *       additive Effects, deep dark edgeColor for translucent Effects),</li>
 *   <li>a laser-straight outer Fresnel glass sleeve with outward radial
 *       normals,</li>
 *   <li>two symmetrical 180-degree-out-of-phase double-helix ribbons orbiting
 *       the sleeve,</li>
 *   <li>a subtle camera-facing atmospheric bloom ribbon, and</li>
 *   <li>world-oriented 3D polygonal muzzle and impact hoops perpendicular to
 *       the beam's forward axis (never camera-facing billboards).</li>
 * </ol>
 * Coordinates are local to the beam origin (already translated into
 * camera-relative pose space by the draw phase).
 */
public final class BeamGeometryBuilder {
	static final float CORE_RADIUS_FACTOR = 0.085f;
	static final float SLEEVE_RADIUS_FACTOR = 0.24f;
	static final float BLOOM_HALF_WIDTH_FACTOR = 0.48f;
	static final float HELIX_HALF_WIDTH_FACTOR = 0.055f;
	static final float HELIX_RADIUS_FACTOR = 1.16f;
	static final double HELIX_TURNS_PER_BLOCK = 1.0 / 2.6;
	static final double HELIX_SPIN_RAD_PER_SEC = Math.toRadians(160.0);
	static final float MUZZLE_OFFSET_BLOCKS = 0.65f;
	static final float HOOP_INNER_FACTOR = 1.12f;
	static final float HOOP_OUTER_FACTOR = 1.38f;
	static final float INNER_RING_INNER_FACTOR = 1.35f;
	static final float INNER_RING_OUTER_FACTOR = 1.75f;
	static final float IMPACT_ORB_FACTOR = 0.95f;
	static final float HOOP_THICKNESS_FACTOR = 0.045f;
	static final float CORE_ALPHA = 0.88f;
	static final float HELIX_ALPHA = 0.50f;
	static final float BLOOM_ALPHA = 0.28f;
	static final float BOUNCE_GLOW_ALPHA = 0.16f;
	static final float BOUNCE_GLOW_Y_OFFSET = 0.03f;
	static final float BOUNCE_GLOW_RADIUS_FACTOR = 3.0f;
	static final float SNAP_IN_END = 0.11f;
	static final float SUSTAIN_END = 0.60f;
	static final float DISSOLVE_SPAN = 0.40f;
	static final float LENGTH_EXTEND_SECONDS = 0.05f;
	static final float MUZZLE_POP_START = 0.15f;
	static final float MUZZLE_POP_PEAK = 1.12f;
	static final float CORE_PUNCH_START = 0.20f;
	static final float CORE_PUNCH_PEAK = 1.18f;
	private static final float SLEEVE_FADE_IN_BLOCKS = 0.30f;
	private static final float SLEEVE_FADE_OUT_BLOCKS = 0.22f;

	private BeamGeometryBuilder() {
	}

	public static void buildBeam(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildBeam(vc, vc, vc, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, detail);
	}

	public static void buildBeam(VertexConsumer shellVc, VertexConsumer coreVc, VertexConsumer bloomGlowVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildBeam(shellVc, coreVc, bloomGlowVc, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, Double.NaN, Double.NaN, detail);
	}

	public static void buildBeam(VertexConsumer shellVc, VertexConsumer coreVc, VertexConsumer bloomGlowVc,
			VertexConsumer bounceGlowVc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			double midpointGroundY, double impactGroundY, VfxDetail detail) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		double dx = item.dx();
		double dy = item.dy();
		double dz = item.dz();
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (length < 0.02) {
			return;
		}
		VertexConsumer coreConsumer = coreVc != null ? coreVc : shellVc;
		double[] basis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnel = SpellGeometryUtil.fresnelNorm(profile);

		// Sub-tick animation time: ageSec already includes the render partialTick.
		float durationSec = Math.max(0.01f, item.durationSeconds());
		float ageSec = item.ageSeconds();
		float t = SpellGeometryUtil.clamp01(ageSec / durationSec);

		float dissolve;
		float coreRadiusMul;
		float sleeveRadiusMul;
		float hoopScale;
		float hoopAlpha;
		float helixWidthMul;
		float lengthReveal;
		if (t < SNAP_IN_END) {
			// Snap-In (0.00 -> 0.11): rapid beam extension, muzzle pop, helix reveal.
			float p = SpellGeometryUtil.clamp01(t / SNAP_IN_END);
			float lengthP = SpellGeometryUtil.clamp01(ageSec / LENGTH_EXTEND_SECONDS);
			lengthReveal = SpellGeometryUtil.lerp(0.15f, 1.0f, easeOutCubic(lengthP));
			coreRadiusMul = easeOutBack(p, CORE_PUNCH_START, CORE_PUNCH_PEAK, 1.0f);
			sleeveRadiusMul = SpellGeometryUtil.lerp(0.15f, 1.0f, easeOutCubic(p));
			hoopScale = easeOutBack(p, MUZZLE_POP_START, MUZZLE_POP_PEAK, 1.0f);
			hoopAlpha = SpellGeometryUtil.lerp(0.35f, 1.0f, SpellGeometryUtil.smoothstep(p));
			helixWidthMul = SpellGeometryUtil.smoothstep(p);
			dissolve = 0.0f;
		} else if (t < SUSTAIN_END) {
			// Peak Sustain (0.11 -> 0.60): crisp pulse, full helix spin, no dissolve.
			lengthReveal = 1.0f;
			coreRadiusMul = 1.0f + 0.04f * (float) Math.sin(ageSec * 28.0);
			sleeveRadiusMul = 1.0f;
			hoopScale = 1.0f;
			hoopAlpha = 1.0f;
			helixWidthMul = 1.0f;
			dissolve = 0.0f;
		} else {
			// Noise Dissolve (0.60 -> 1.00): core pinches away, sleeve widens 12%,
			// noise gaps erode the sleeve/helix, hoops expand 22% and fade out.
			float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
			lengthReveal = 1.0f;
			coreRadiusMul = 1.0f - easeInCubic(p);
			sleeveRadiusMul = 1.0f + 0.12f * p;
			dissolve = p;
			hoopScale = 1.0f + 0.22f * p;
			hoopAlpha = SpellGeometryUtil.clamp01(1.0f - p);
			helixWidthMul = 1.0f;
		}

		float beamLength = (float) (length * lengthReveal);
		// The beam emerges from the 3D muzzle hoop ~0.65 blocks ahead of the
		// eye instead of piercing out of the caster's head behind the hoop.
		float visualStart = Math.min(MUZZLE_OFFSET_BLOCKS, (float) length * 0.5f);
		float activeLength = Math.max(0.05f, beamLength - visualStart);
		float baseCoreRadius = CORE_RADIUS_FACTOR * ws;
		float baseSleeveRadius = SLEEVE_RADIUS_FACTOR * ws;
		float coreRadius = baseCoreRadius * coreRadiusMul;
		float sleeveRadius = baseSleeveRadius * sleeveRadiusMul;
		int coreSides = detail == VfxDetail.REDUCED ? 6 : 12;
		int sleeveSides = detail == VfxDetail.REDUCED ? 8 : 16;
		int coreAxial = detail == VfxDetail.REDUCED ? 1 : 2;
		int sleeveAxial = axialSegments(activeLength, detail == VfxDetail.REDUCED ? 3.0 : 1.5,
				detail == VfxDetail.REDUCED ? 10 : 24);
		String effectId = profile == null ? "" : profile.id();
		boolean shockOnlyJitter = "shock".equalsIgnoreCase(effectId);

		// Layer 4: very subtle additive atmospheric bloom behind the sleeve.
		if (bloomGlowVc != null) {
			float bloomAlpha = BLOOM_ALPHA;
			if (helixWidthMul < 1.0f) {
				bloomAlpha *= 0.45f + 0.55f * helixWidthMul;
			}
			bloomAlpha *= SpellGeometryUtil.clamp01(1.0f - dissolve);
			emitBloomRibbon(bloomGlowVc, pose, basis, visualStart, activeLength, baseSleeveRadius,
					camLocalX, camLocalY, camLocalZ, profile, shaderMode, bloomAlpha);
		}

		// Layer 2: outer Fresnel glass sleeve. Laser-straight except subtle
		// jitter for the electric shock Effect only.
		emitCylinder(shellVc, pose, sleeveSides, activeLength, visualStart, sleeveRadius, basis,
				shockOnlyJitter, profile, ws, item.visualId(), ageSec,
				shaderMode, profile, 0.55f, fresnel, dissolve, 1.0f,
				emissive, scrollU, scrollV, 2.0f, 0.5f, sleeveAxial,
				-ageSec * 7.0f, SLEEVE_FADE_IN_BLOCKS, SLEEVE_FADE_OUT_BLOCKS, 0.0f,
				SpellGeometryUtil.SURFACE_SLEEVE);

		// Layer 1: unmasked solid inner core cylinder. For additive Effects the
		// additive shell pipeline renders bright coreColor; for non-additive
		// Effects coreConsumer is the translucent pipeline and renders near-black.
		if (coreRadius > 0.0015f) {
			emitCylinder(coreConsumer, pose, coreSides, activeLength, visualStart, coreRadius, basis,
					false, profile, ws, item.visualId(), ageSec,
					shaderMode, profile, 1.0f, 0.0f, dissolve, CORE_ALPHA,
					emissive, 0.0f, 0.0f, 2.0f, 0.5f, coreAxial,
					0.0f, 0.0f, 0.0f, 1.0f, SpellGeometryUtil.SURFACE_CORE);
		}

		// Layer 3: symmetrical double-helix ribbons orbiting just outside the sleeve.
		if (detail != VfxDetail.OFF) {
			float helixRadius = sleeveRadius * HELIX_RADIUS_FACTOR;
			emitHelixRibbons(shellVc, pose, basis, visualStart, activeLength, ws, helixRadius, 2,
					item, profile, shaderMode, scrollU, scrollV,
					camLocalX, camLocalY, camLocalZ, ageSec, dissolve,
					helixWidthMul, emissive, fresnel);
		}

		// World-oriented 3D muzzle hoops: outer 16-sided beveled hoop + nested
		// counter-rotating octagonal ring, both in the beam's (right, up) plane.
		// Placed ~0.65 blocks ahead of start along forward (visualStart).
		float mx = (float) (basis[0] * visualStart);
		float my = (float) (basis[1] * visualStart);
		float mz = (float) (basis[2] * visualStart);
		emitMuzzleHoops(shellVc, pose, basis, mx, my, mz, baseSleeveRadius, baseCoreRadius,
				hoopScale, ageSec, item.visualId(), profile, shaderMode, scrollU, scrollV,
				dissolve, hoopAlpha * 0.95f, emissive, ws);

		// Impact endpoint: matching perpendicular 3D hoop + crisp glowing orb.
		float ex = (float) dx;
		float ey = (float) dy;
		float ez = (float) dz;
		float rOuter = baseSleeveRadius * hoopScale;
		float impactSpin = ageSec * 0.35f + item.visualId() * 0.43f;
		emitHoop(shellVc, pose, ex, ey, ez, basis,
				rOuter * HOOP_INNER_FACTOR, rOuter * HOOP_OUTER_FACTOR,
				16, impactSpin, HOOP_THICKNESS_FACTOR * ws, hoopAlpha * 0.95f,
				dissolve, profile, shaderMode, scrollU, scrollV, emissive);
		float orbRadius = baseSleeveRadius * IMPACT_ORB_FACTOR * hoopScale;
		// Impact core orb shares the inner-core pipeline: additive Effects get
		// a bright core, while vortex/rend get a crisp dark translucent void.
		emitOrb(coreConsumer, pose, ex, ey, ez, basis, orbRadius, hoopAlpha * 0.95f,
				dissolve, profile, shaderMode, scrollU, scrollV, emissive);

		// Subtle environment bounce decals on the floor beneath the beam
		// midpoint and impact endpoint so nearby dark stone catches the spell's
		// midColor light even without dynamic lights.
		if (bounceGlowVc != null) {
			int bounceColor = profile == null ? 0xFF702F : profile.midColor();
			float bounceRadius = Math.max(0.75f, baseSleeveRadius * BOUNCE_GLOW_RADIUS_FACTOR);
			float bounceAlpha = BOUNCE_GLOW_ALPHA * SpellGeometryUtil.clamp01(1.0f - dissolve);
			if (Double.isFinite(midpointGroundY)) {
				emitGroundBounceGlow(bounceGlowVc, pose,
						(float) (dx * 0.5), (float) (midpointGroundY + BOUNCE_GLOW_Y_OFFSET - item.y()),
						(float) (dz * 0.5), bounceRadius, bounceColor, shaderMode, bounceAlpha);
			}
			if (Double.isFinite(impactGroundY)) {
				emitGroundBounceGlow(bounceGlowVc, pose,
						(float) dx, (float) (impactGroundY + BOUNCE_GLOW_Y_OFFSET - item.y()),
						(float) dz, bounceRadius * 1.15f, bounceColor, shaderMode, bounceAlpha);
			}
		}
	}

	/**
	 * Draws a one-shot impact/pulse flare at the item origin (pose must already
	 * be translated to the impact point and camera-relative).
	 */
	public static void buildImpactFlare(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildImpactFlare(vc, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, detail);
	}

	public static void buildImpactFlare(VertexConsumer vc, VertexConsumer ringGlowVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildImpactFlare(vc, vc, ringGlowVc, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, Double.NaN, detail);
	}

	public static void buildImpactFlare(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer ringGlowVc, VertexConsumer bounceGlowVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, double groundY, VfxDetail detail) {
		if (item == null || (shellVc == null && coreVc == null) || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer shell = shellVc != null ? shellVc : coreVc;
		VertexConsumer core = coreVc != null ? coreVc : shell;
		EffectVfxProfile profile = item.profile();
		float t = item.progress();
		float dissolve = SpellGeometryUtil.smoothstep(t);
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnel = SpellGeometryUtil.fresnelNorm(profile);
		// World-oriented shockwave hoop (horizontal plane around world up) is
		// still readable for one-shots without a beam forward axis.
		double[] basis = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		float fx = (float) basis[0];
		float fy = (float) basis[1];
		float fz = (float) basis[2];
		float baseRadius = item.radius() > 0.05 ? (float) item.radius() : 0.55f * ws;
		float coreRadius = Math.max(0.22f * ws, baseRadius * 0.25f);
		emitFlare(shell, core, ringGlowVc, pose, 0.0f, 0.0f, 0.0f, basis, fx, fy, fz,
				baseRadius, t, dissolve, coreRadius, true, ws, item.ageSeconds(),
				item.visualId(), profile, shaderMode, scrollU, scrollV, emissive, fresnel,
				camLocalX, camLocalY, camLocalZ);
		if (bounceGlowVc != null && Double.isFinite(groundY)) {
			int bounceColor = profile == null ? 0xFF702F : profile.midColor();
			float bounceRadius = Math.max(0.75f, baseRadius * 1.35f);
			emitGroundBounceGlow(bounceGlowVc, pose, 0.0f,
					(float) (groundY + BOUNCE_GLOW_Y_OFFSET - item.y()), 0.0f,
					bounceRadius, bounceColor, shaderMode,
					BOUNCE_GLOW_ALPHA * SpellGeometryUtil.clamp01(1.0f - dissolve));
		}
	}

	private static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	private static float easeInCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		return k * k * k;
	}

	/**
	 * easeOutBack-style snap curve: fast rise from {@code start} to an
	 * overshooting {@code peak} (~55% through), then settles smoothly to
	 * {@code end} at p=1.
	 */
	private static float easeOutBack(float p, float start, float peak, float end) {
		float k = SpellGeometryUtil.clamp01(p);
		float peakAt = 0.55f;
		if (k <= peakAt) {
			float u = k / peakAt;
			return start + (peak - start) * easeOutCubic(u);
		}
		float u = (k - peakAt) / (1.0f - peakAt);
		return peak + (end - peak) * SpellGeometryUtil.smoothstep(u);
	}

	private static int axialSegments(double length, double spacing, int max) {
		int segments = (int) Math.ceil(length / Math.max(0.25, spacing));
		segments = Math.max(1, Math.min(max, segments));
		if (length > 0.8 && segments < 2) {
			segments = 2;
		}
		return segments;
	}

	/**
	 * Soft camera-facing additive atmospheric bloom ribbon running from
	 * {@code startOffset} to end, mapped with {@code beam_gradient.png} and
	 * tinted saturated midColor at additive alpha with near-camera fade so
	 * first-person casts stay clean.
	 */
	private static void emitBloomRibbon(VertexConsumer glowVc, PoseStack.Pose pose, double[] basis,
			float startOffset, double length, float outerRadius,
			double camLocalX, double camLocalY, double camLocalZ,
			EffectVfxProfile profile, boolean shaderMode, float alpha) {
		if (glowVc == null || alpha <= 0.002f || length <= 1.0E-4) {
			return;
		}
		// Saturated midColor only; no darkening toward edgeColor.
		int rgb = profile == null ? 0xFF702F : profile.midColor();
		// halfWidth = rOuter * 2.0 (BLOOM_HALF_WIDTH_FACTOR * weightScale).
		float halfWidth = outerRadius * 2.0f;
		int segments = (int) Math.ceil(length);
		segments = Math.max(6, Math.min(24, segments));
		for (int i = 0; i < segments; i++) {
			double s0 = length * (i / (double) segments);
			double s1 = length * ((i + 1) / (double) segments);
			double sm = (s0 + s1) * 0.5;
			double cx = basis[0] * (startOffset + sm);
			double cy = basis[1] * (startOffset + sm);
			double cz = basis[2] * (startOffset + sm);
			double vx = camLocalX - cx;
			double vy = camLocalY - cy;
			double vz = camLocalZ - cz;
			double sx = basis[1] * vz - basis[2] * vy;
			double sy = basis[2] * vx - basis[0] * vz;
			double sz = basis[0] * vy - basis[1] * vx;
			double sLen = Math.sqrt(sx * sx + sy * sy + sz * sz);
			if (sLen < 1.0E-6) {
				sx = basis[3];
				sy = basis[4];
				sz = basis[5];
				sLen = 1.0;
			}
			sx = sx / sLen * halfWidth;
			sy = sy / sLen * halfWidth;
			sz = sz / sLen * halfWidth;
			float distToCam = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
			// Fade the bloom right next to the first-person camera eye.
			float camAlpha = SpellGeometryUtil.clamp01((distToCam - 0.45f) / 1.15f);
			float segmentAlpha = alpha * camAlpha;
			float nx = distToCam > 1.0E-5 ? (float) (vx / distToCam) : (float) basis[0];
			float ny = distToCam > 1.0E-5 ? (float) (vy / distToCam) : (float) basis[1];
			float nz = distToCam > 1.0E-5 ? (float) (vz / distToCam) : (float) basis[2];
			float x0 = (float) (basis[0] * (startOffset + s0));
			float y0 = (float) (basis[1] * (startOffset + s0));
			float z0 = (float) (basis[2] * (startOffset + s0));
			float x1 = (float) (basis[0] * (startOffset + s1));
			float y1 = (float) (basis[1] * (startOffset + s1));
			float z1 = (float) (basis[2] * (startOffset + s1));
			float vCoord0 = (float) (s0 * 0.5);
			float vCoord1 = (float) (s1 * 0.5);
			SpellGeometryUtil.glowVertex(glowVc, pose,
					x0 - (float) sx, y0 - (float) sy, z0 - (float) sz,
					0.0f, vCoord0, nx, ny, nz, shaderMode, false, rgb, segmentAlpha);
			SpellGeometryUtil.glowVertex(glowVc, pose,
					x0 + (float) sx, y0 + (float) sy, z0 + (float) sz,
					1.0f, vCoord0, nx, ny, nz, shaderMode, false, rgb, segmentAlpha);
			SpellGeometryUtil.glowVertex(glowVc, pose,
					x1 + (float) sx, y1 + (float) sy, z1 + (float) sz,
					1.0f, vCoord1, nx, ny, nz, shaderMode, false, rgb, segmentAlpha);
			SpellGeometryUtil.glowVertex(glowVc, pose,
					x1 - (float) sx, y1 - (float) sy, z1 - (float) sz,
					0.0f, vCoord1, nx, ny, nz, shaderMode, false, rgb, segmentAlpha);
		}
	}

	/**
	 * Emits a horizontal, soft radial additive glow decal on the floor
	 * (caller already applied {@code y + 0.03}) using procedural glowMode 2.
	 */
	static void emitGroundBounceGlow(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float radius, int rgb,
			boolean shaderMode, float alpha) {
		if (vc == null || radius <= 0.001f || alpha <= 0.002f) {
			return;
		}
		float x0 = cx - radius;
		float x1 = cx + radius;
		float z0 = cz - radius;
		float z1 = cz + radius;
		SpellGeometryUtil.glowVertex(vc, pose, x0, cy, z0, 0.0f, 1.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
		SpellGeometryUtil.glowVertex(vc, pose, x1, cy, z0, 1.0f, 1.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
		SpellGeometryUtil.glowVertex(vc, pose, x1, cy, z1, 1.0f, 0.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
		SpellGeometryUtil.glowVertex(vc, pose, x0, cy, z1, 0.0f, 0.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
	}

	private static void emitMuzzleHoops(VertexConsumer vc, PoseStack.Pose pose, double[] basis,
			float cx, float cy, float cz, float baseSleeveRadius, float baseCoreRadius,
			float scale, float ageSec, long visualId,
			EffectVfxProfile profile, boolean shaderMode, float scrollU, float scrollV,
			float dissolve, float alpha, float emissive, float ws) {
		float rOuter = baseSleeveRadius * scale;
		float outerInner = rOuter * HOOP_INNER_FACTOR;
		float outerOuter = rOuter * HOOP_OUTER_FACTOR;
		// Outer 16-sided beveled/thickened hoop, slow positive spin.
		float outerSpin = ageSec * 0.35f + visualId * 0.61f;
		emitHoop(vc, pose, cx, cy, cz, basis, outerInner, outerOuter,
				16, outerSpin, HOOP_THICKNESS_FACTOR * ws, alpha,
				dissolve, profile, shaderMode, scrollU, scrollV, emissive);
		// Inner nested octagonal ring, counter-rotating slowly around forward.
		float rCore = baseCoreRadius * scale;
		float innerSpin = -ageSec * 0.62f - visualId * 0.37f;
		emitHoop(vc, pose, cx, cy, cz, basis,
				rCore * INNER_RING_INNER_FACTOR, rCore * INNER_RING_OUTER_FACTOR,
				8, innerSpin, HOOP_THICKNESS_FACTOR * ws * 0.65f, alpha * 0.88f,
				dissolve, profile, shaderMode, scrollU, scrollV, emissive);
	}

	/**
	 * Emits a true 3D polygonal hoop strip in the plane spanned by the basis
	 * right/up vectors (so its axis is the beam forward vector, never the
	 * camera view vector). Thickness is added along forward as a bevelled band.
	 */
	private static void emitHoop(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] basis,
			float innerR, float outerR, int sides, float spin, float thickness,
			float alpha, float dissolve, EffectVfxProfile profile, boolean shaderMode,
			float scrollU, float scrollV, float emissive) {
		if (vc == null || alpha <= 0.002f || sides < 3 || innerR <= 0.001f
				|| outerR <= innerR || dissolve >= 0.999f) {
			return;
		}
		float halfT = Math.max(0.003f, thickness * 0.5f);
		float fwdX = (float) basis[0];
		float fwdY = (float) basis[1];
		float fwdZ = (float) basis[2];
		for (int i = 0; i < sides; i++) {
			double a0 = spin + (Math.PI * 2.0 * i) / sides;
			double a1 = spin + (Math.PI * 2.0 * (i + 1)) / sides;
			float u0 = (i / (float) sides) * 2.0f;
			float u1 = ((i + 1) / (float) sides) * 2.0f;
			// Front face (+forward).
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, innerR, halfT, u0, 0.0f,
					fwdX, fwdY, fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, outerR, halfT, u0, 1.0f,
					fwdX, fwdY, fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, outerR, halfT, u1, 1.0f,
					fwdX, fwdY, fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, innerR, halfT, u1, 0.0f,
					fwdX, fwdY, fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			// Back face (-forward).
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, innerR, -halfT, u0, 0.0f,
					-fwdX, -fwdY, -fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, innerR, -halfT, u1, 0.0f,
					-fwdX, -fwdY, -fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, outerR, -halfT, u1, 1.0f,
					-fwdX, -fwdY, -fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, outerR, -halfT, u0, 1.0f,
					-fwdX, -fwdY, -fwdZ, shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			// Outer rim wall.
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, outerR, -halfT, u0, 0.0f,
					radialX(basis, a0), radialY(basis, a0), radialZ(basis, a0),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, outerR, halfT, u0, 1.0f,
					radialX(basis, a0), radialY(basis, a0), radialZ(basis, a0),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, outerR, halfT, u1, 1.0f,
					radialX(basis, a1), radialY(basis, a1), radialZ(basis, a1),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, outerR, -halfT, u1, 0.0f,
					radialX(basis, a1), radialY(basis, a1), radialZ(basis, a1),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			// Inner rim wall.
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, innerR, halfT, u0, 0.0f,
					-radialX(basis, a0), -radialY(basis, a0), -radialZ(basis, a0),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a0, innerR, -halfT, u0, 1.0f,
					-radialX(basis, a0), -radialY(basis, a0), -radialZ(basis, a0),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, innerR, -halfT, u1, 1.0f,
					-radialX(basis, a1), -radialY(basis, a1), -radialZ(basis, a1),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
			 emitHoopVertex(vc, pose, cx, cy, cz, basis, a1, innerR, halfT, u1, 0.0f,
					-radialX(basis, a1), -radialY(basis, a1), -radialZ(basis, a1),
					shaderMode, profile, dissolve, alpha, emissive, scrollU, scrollV);
		}
	}

	private static float radialX(double[] basis, double angle) {
		return (float) (basis[3] * Math.cos(angle) + basis[6] * Math.sin(angle));
	}

	private static float radialY(double[] basis, double angle) {
		return (float) (basis[4] * Math.cos(angle) + basis[7] * Math.sin(angle));
	}

	private static float radialZ(double[] basis, double angle) {
		return (float) (basis[5] * Math.cos(angle) + basis[8] * Math.sin(angle));
	}

	private static void emitHoopVertex(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] basis,
			double angle, float radius, float axialOffset,
			float u, float v, float nx, float ny, float nz,
			boolean shaderMode, EffectVfxProfile profile, float dissolve,
			float alpha, float emissive, float scrollU, float scrollV) {
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		float rx = (float) (basis[3] * cos + basis[6] * sin);
		float ry = (float) (basis[4] * cos + basis[7] * sin);
		float rz = (float) (basis[5] * cos + basis[8] * sin);
		float x = cx + rx * radius + (float) basis[0] * axialOffset;
		float y = cy + ry * radius + (float) basis[1] * axialOffset;
		float z = cz + rz * radius + (float) basis[2] * axialOffset;
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, 0.66f, dissolve, 0.0f, alpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_HOOP);
	}

	private static void emitOrb(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] basis,
			float radius, float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive) {
		if (vc == null || alpha <= 0.002f || radius <= 0.002f || dissolve >= 0.999f) {
			return;
		}
		int sides = 12;
		int rings = 6;
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };
		for (int ring = 0; ring < rings; ring++) {
			double theta0 = Math.PI * ring / rings;
			double theta1 = Math.PI * (ring + 1) / rings;
			for (int i = 0; i < sides; i++) {
				double phi0 = Math.PI * 2.0 * i / sides;
				double phi1 = Math.PI * 2.0 * (i + 1) / sides;
				emitOrbVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta0, phi0, radius, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, 0.0f, 1.0f);
				emitOrbVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta1, phi0, radius, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, 0.0f, 0.0f);
				emitOrbVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta1, phi1, radius, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, 1.0f, 0.0f);
				emitOrbVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta0, phi1, radius, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, 1.0f, 1.0f);
			}
		}
	}

	private static void emitOrbVertex(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] right, double[] up, double[] forward,
			double theta, double phi, float radius, float alpha, float dissolve,
			EffectVfxProfile profile, boolean shaderMode,
			float scrollU, float scrollV, float emissive, float u, float v) {
		double sinT = Math.sin(theta);
		double cosT = Math.cos(theta);
		double cosP = Math.cos(phi);
		double sinP = Math.sin(phi);
		double nx = sinT * cosP;
		double ny = sinT * sinP;
		double nz = cosT;
		double dxN = right[0] * nx + up[0] * ny + forward[0] * nz;
		double dyN = right[1] * nx + up[1] * ny + forward[1] * nz;
		double dzN = right[2] * nx + up[2] * ny + forward[2] * nz;
		float x = cx + (float) dxN * radius;
		float y = cy + (float) dyN * radius;
		float z = cz + (float) dzN * radius;
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v,
				(float) dxN, (float) dyN, (float) dzN,
				shaderMode, profile, 1.0f, dissolve, 0.0f, alpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_CORE);
	}

	private static void emitCylinder(VertexConsumer vc, PoseStack.Pose pose,
			int sides, double length, float startOffset, float radius, double[] basis,
			boolean jitter, EffectVfxProfile profile, float ws, long visualId, float ageSec,
			boolean shaderMode, EffectVfxProfile visualProfile, float rampU, float fresnelNorm,
			float dissolve, float alpha, float emissive, float scrollU, float scrollV,
			float uTile, float vScale, int axialSegments, float angularPhase,
			float fadeInLength, float fadeOutLength, float coreMix) {
		emitCylinder(vc, pose, sides, length, startOffset, radius, basis, jitter, profile, ws, visualId, ageSec,
				shaderMode, visualProfile, rampU, fresnelNorm, dissolve, alpha, emissive,
				scrollU, scrollV, uTile, vScale, axialSegments, angularPhase,
				fadeInLength, fadeOutLength, coreMix, SpellGeometryUtil.SURFACE_STANDARD);
	}

	private static void emitCylinder(VertexConsumer vc, PoseStack.Pose pose,
			int sides, double length, float startOffset, float radius, double[] basis,
			boolean jitter, EffectVfxProfile profile, float ws, long visualId, float ageSec,
			boolean shaderMode, EffectVfxProfile visualProfile, float rampU, float fresnelNorm,
			float dissolve, float alpha, float emissive, float scrollU, float scrollV,
			float uTile, float vScale, int axialSegments, float angularPhase,
			float fadeInLength, float fadeOutLength, float coreMix, int surfaceMode) {
		if (vc == null || radius <= 0.0015f || length <= 1.0E-4 || sides < 3) {
			return;
		}
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		float vertexJitter = (float) (profile == null ? 0.0 : profile.vertexJitter());
		for (int seg = 0; seg < axialSegments; seg++) {
			double s0 = length * (seg / (double) axialSegments);
			double s1 = length * ((seg + 1) / (double) axialSegments);
			float alpha0 = alpha * axialFade(s0, length, fadeInLength, fadeOutLength);
			float alpha1 = alpha * axialFade(s1, length, fadeInLength, fadeOutLength);
			for (int i = 0; i < sides; i++) {
				int i1 = (i + 1) % sides;
				double a0 = angularPhase + (Math.PI * 2.0 * i) / sides;
				double a1 = angularPhase + (Math.PI * 2.0 * i1) / sides;
				float u0 = (i / (float) sides) * uTile;
				float u1 = ((i + 1) / (float) sides) * uTile;
				float v0 = (float) (s0 * vScale);
				float v1 = (float) (s1 * vScale);
				// Ring 0 side i, ring 0 side i1, ring 1 side i1, ring 1 side i.
				emitCylinderCorner(vc, pose, basis, right, up, startOffset, s0, a0, u0, v0,
						radius, i, seg, axialSegments, jitter, vertexJitter, ws,
						visualId, ageSec, shaderMode, visualProfile, rampU,
						fresnelNorm, dissolve, alpha0, emissive, scrollU, scrollV, coreMix, surfaceMode);
				emitCylinderCorner(vc, pose, basis, right, up, startOffset, s0, a1, u1, v0,
						radius, i1, seg, axialSegments, jitter, vertexJitter, ws,
						visualId, ageSec, shaderMode, visualProfile, rampU,
						fresnelNorm, dissolve, alpha0, emissive, scrollU, scrollV, coreMix, surfaceMode);
				emitCylinderCorner(vc, pose, basis, right, up, startOffset, s1, a1, u1, v1,
						radius, i1, seg + 1, axialSegments, jitter, vertexJitter, ws,
						visualId, ageSec, shaderMode, visualProfile, rampU,
						fresnelNorm, dissolve, alpha1, emissive, scrollU, scrollV, coreMix, surfaceMode);
				emitCylinderCorner(vc, pose, basis, right, up, startOffset, s1, a0, u0, v1,
						radius, i, seg + 1, axialSegments, jitter, vertexJitter, ws,
						visualId, ageSec, shaderMode, visualProfile, rampU,
						fresnelNorm, dissolve, alpha1, emissive, scrollU, scrollV, coreMix, surfaceMode);
			}
		}
	}

	private static float axialFade(double axialPos, double length,
			float fadeInLength, float fadeOutLength) {
		float fade = 1.0f;
		if (fadeInLength > 0.0f) {
			fade *= SpellGeometryUtil.smoothstep((float) (axialPos / fadeInLength));
		}
		if (fadeOutLength > 0.0f) {
			fade *= SpellGeometryUtil.smoothstep((float) ((length - axialPos) / fadeOutLength));
		}
		return fade;
	}

	private static void emitCylinderCorner(VertexConsumer vc, PoseStack.Pose pose,
			double[] basis, double[] right, double[] up,
			double startOffset, double axialPos, double angle, float u, float v, float baseRadius,
			int sideIndex, int ringIndex, int axialSegments, boolean jitter, float vertexJitter,
			float ws, long visualId, float ageSec,
			boolean shaderMode, EffectVfxProfile profile, float rampU,
			float fresnelNorm, float dissolve, float alpha, float emissive,
			float scrollU, float scrollV, float coreMix, int surfaceMode) {
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		float rx = (float) (right[0] * cos + up[0] * sin);
		float ry = (float) (right[1] * cos + up[1] * sin);
		float rz = (float) (right[2] * cos + up[2] * sin);
		float r = baseRadius;
		if (jitter && vertexJitter > 0.0f && ringIndex > 0 && ringIndex < axialSegments) {
			double n1 = Math.sin(ageSec * 9.0 + ringIndex * 1.7 + sideIndex * 2.3 + visualId * 0.31);
			double n2 = Math.sin(ageSec * 6.1 - ringIndex * 2.4 + sideIndex * 1.1 + visualId * 0.13);
			double jitterAmt = vertexJitter * ws * (n1 * 0.6 + n2 * 0.4);
			r = Math.max(0.0f, baseRadius + (float) jitterAmt);
		}
		double forwardPos = startOffset + axialPos;
		float x = (float) (basis[0] * forwardPos) + rx * r;
		float y = (float) (basis[1] * forwardPos) + ry * r;
		float z = (float) (basis[2] * forwardPos) + rz * r;
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, rx, ry, rz,
				shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
				emissive, scrollU, scrollV, coreMix, surfaceMode);
	}

	private static void emitHelixRibbons(VertexConsumer vc, PoseStack.Pose pose, double[] basis,
			float startOffset, double length, float ws, float helixRadius, int ribbons,
			SpellRenderState.Item item, EffectVfxProfile profile, boolean shaderMode,
			float scrollU, float scrollV, double camLocalX, double camLocalY, double camLocalZ,
			float ageSec, float dissolve, float helixWidthMul, float emissive, float fresnel) {
		// One full turn per 2.6 blocks with >= 20 segments per turn, max 96.
		double turnPerBlock = (Math.PI * 2.0) * HELIX_TURNS_PER_BLOCK;
		int steps = (int) Math.ceil(length * HELIX_TURNS_PER_BLOCK * 20.0);
		steps = Math.max(20, Math.min(96, steps));
		float maxHalfWidth = HELIX_HALF_WIDTH_FACTOR * ws * helixWidthMul;
		if (maxHalfWidth <= 1.0E-4f) {
			return;
		}
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		int ribbonCount = Math.max(1, ribbons);
		for (int ribbon = 0; ribbon < ribbonCount; ribbon++) {
			double phase = ribbon * Math.PI + ageSec * HELIX_SPIN_RAD_PER_SEC
					+ item.visualId() * 0.37;
			double prevX = 0.0;
			double prevY = 0.0;
			double prevZ = 0.0;
			double prevRadX = 0.0;
			double prevRadY = 0.0;
			double prevRadZ = 0.0;
			double prevFraction = 0.0;
			double prevS = 0.0;
			boolean hasPrev = false;
			for (int k = 0; k <= steps; k++) {
				double fraction = k / (double) steps;
				double s = length * fraction;
				double theta = phase + s * turnPerBlock;
				double cos = Math.cos(theta);
				double sin = Math.sin(theta);
				double radX = right[0] * cos + up[0] * sin;
				double radY = right[1] * cos + up[1] * sin;
				double radZ = right[2] * cos + up[2] * sin;
				double forwardS = startOffset + s;
				double x = basis[0] * forwardS + radX * helixRadius;
				double y = basis[1] * forwardS + radY * helixRadius;
				double z = basis[2] * forwardS + radZ * helixRadius;
				if (hasPrev) {
					double tx = x - prevX;
					double ty = y - prevY;
					double tz = z - prevZ;
					double midX = (x + prevX) * 0.5;
					double midY = (y + prevY) * 0.5;
					double midZ = (z + prevZ) * 0.5;
					double vx = camLocalX - midX;
					double vy = camLocalY - midY;
					double vz = camLocalZ - midZ;
					double sx = ty * vz - tz * vy;
					double sy = tz * vx - tx * vz;
					double sz = tx * vy - ty * vx;
					double sLen = Math.sqrt(sx * sx + sy * sy + sz * sz);
					if (sLen < 1.0E-7) {
						sx = ty * up[2] - tz * up[1];
						sy = tz * up[0] - tx * up[2];
						sz = tx * up[1] - ty * up[0];
						sLen = Math.sqrt(sx * sx + sy * sy + sz * sz);
					}
					if (sLen > 1.0E-7) {
						sx /= sLen;
						sy /= sLen;
						sz /= sLen;
						// Constant sleek width, tapered only on first/last 6%.
						float tapePrev = ribbonEndTaper(prevFraction);
						float tapeCurr = ribbonEndTaper(fraction);
						float widthPrev = maxHalfWidth * tapePrev;
						float widthCurr = maxHalfWidth * tapeCurr;
						float u0 = (float) (prevS * 0.5);
						float u1 = (float) (s * 0.5);
						SpellGeometryUtil.vertex(vc, pose,
								(float) (prevX + sx * widthPrev),
								(float) (prevY + sy * widthPrev),
								(float) (prevZ + sz * widthPrev),
								u0, 0.0f, (float) prevRadX, (float) prevRadY, (float) prevRadZ,
								shaderMode, profile, 0.55f, dissolve, 0.0f, HELIX_ALPHA,
								emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_HELIX);
						SpellGeometryUtil.vertex(vc, pose,
								(float) (prevX - sx * widthPrev),
								(float) (prevY - sy * widthPrev),
								(float) (prevZ - sz * widthPrev),
								u0, 1.0f, (float) prevRadX, (float) prevRadY, (float) prevRadZ,
								shaderMode, profile, 0.55f, dissolve, 0.0f, HELIX_ALPHA,
								emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_HELIX);
						SpellGeometryUtil.vertex(vc, pose,
								(float) (x - sx * widthCurr),
								(float) (y - sy * widthCurr),
								(float) (z - sz * widthCurr),
								u1, 1.0f, (float) radX, (float) radY, (float) radZ,
								shaderMode, profile, 0.55f, dissolve, 0.0f, HELIX_ALPHA,
								emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_HELIX);
						SpellGeometryUtil.vertex(vc, pose,
								(float) (x + sx * widthCurr),
								(float) (y + sy * widthCurr),
								(float) (z + sz * widthCurr),
								u1, 0.0f, (float) radX, (float) radY, (float) radZ,
								shaderMode, profile, 0.55f, dissolve, 0.0f, HELIX_ALPHA,
								emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_HELIX);
					}
				}
				prevX = x;
				prevY = y;
				prevZ = z;
				prevRadX = radX;
				prevRadY = radY;
				prevRadZ = radZ;
				prevFraction = fraction;
				prevS = s;
				hasPrev = true;
			}
		}
	}

	private static float ribbonEndTaper(double fraction) {
		double edge = Math.min(fraction, 1.0 - fraction);
		return SpellGeometryUtil.smoothstep((float) (edge / 0.06));
	}

	private static void emitFlare(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer glowVc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] basis, float fx, float fy, float fz,
			float shockBaseRadius, float t, float dissolve, float coreBaseRadius,
			boolean impactOneShot, float ws, float ageSec, long visualId,
			EffectVfxProfile profile, boolean shaderMode, float scrollU, float scrollV,
			float emissive, float fresnel, double camRelX, double camRelY, double camRelZ) {
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		VertexConsumer ringVc = shellVc != null ? shellVc : coreVc;
		VertexConsumer orbVc = coreVc != null ? coreVc : shellVc;

		// Subtle one-shot glow billboards: soft coreColor fill, midColor halo,
		// never oversized white bullseyes.
		if (glowVc != null) {
			double[] glowBasis = SpellGeometryUtil.orthonormalBasis(camRelX, camRelY, camRelZ);
			float fade = SpellGeometryUtil.clamp01(1.0f - 0.85f * dissolve);
			float expand = impactOneShot ? (0.70f + 0.65f * t) : (1.0f + 0.12f * t);
			float outerR = shockBaseRadius * 1.25f * expand;
			float coreR = Math.max(coreBaseRadius, shockBaseRadius * 0.55f) * expand;
			int coreColor = profile == null ? 0xFFFFFF : profile.coreColor();
			int midColor = profile == null ? 0xB0B8E8 : profile.midColor();
			emitGlowBillboard(glowVc, pose, cx, cy, cz, glowBasis,
					outerR * 1.20f, midColor, 0.18f * fade, true, shaderMode);
			emitGlowBillboard(glowVc, pose, cx, cy, cz, glowBasis,
					outerR, midColor, 0.34f * fade, false, shaderMode);
			emitGlowBillboard(glowVc, pose, cx, cy, cz, glowBasis,
					coreR, coreColor, 0.58f * fade, true, shaderMode);
		}

		// Expanding 16-sided shockwave ring (world-oriented hoop).
		float outerR = shockBaseRadius * (0.7f + 0.6f * t);
		if (outerR > 0.002f) {
			float innerR = outerR * 0.72f;
			float spin = ageSec * 0.9f + visualId * 0.43f;
			float ringAlpha = 0.72f * SpellGeometryUtil.clamp01(1.0f - dissolve);
			int sides = 16;
			for (int i = 0; i < sides; i++) {
				double a0 = spin + (Math.PI * 2.0 * i) / sides;
				double a1 = spin + (Math.PI * 2.0 * (i + 1)) / sides;
				float u0 = (i / (float) sides) * 2.0f;
				float u1 = ((i + 1) / (float) sides) * 2.0f;
				emitRingCorner(ringVc, pose, cx, cy, cz, right, up, a0, innerR, u0, 0.15f,
						fx, fy, fz, shaderMode, profile, 0.78f, dissolve, 0.0f, ringAlpha, emissive,
						scrollU, scrollV);
				emitRingCorner(ringVc, pose, cx, cy, cz, right, up, a0, outerR, u0, 0.85f,
						fx, fy, fz, shaderMode, profile, 0.78f, dissolve, 0.0f, ringAlpha, emissive,
						scrollU, scrollV);
				emitRingCorner(ringVc, pose, cx, cy, cz, right, up, a1, outerR, u1, 0.85f,
						fx, fy, fz, shaderMode, profile, 0.78f, dissolve, 0.0f, ringAlpha, emissive,
						scrollU, scrollV);
				emitRingCorner(ringVc, pose, cx, cy, cz, right, up, a1, innerR, u1, 0.15f,
						fx, fy, fz, shaderMode, profile, 0.78f, dissolve, 0.0f, ringAlpha, emissive,
						scrollU, scrollV);
			}
		}
		// Glowing core sphere / octahedron.
		float coreRadius = coreBaseRadius * (1.0f - 0.7f * dissolve);
		if (coreRadius <= 0.015f) {
			return;
		}
		double[] axes = new double[18];
		for (int axis = 0; axis < 3; axis++) {
			double vx;
			double vy;
			double vz;
			if (axis == 0) {
				vx = right[0];
				vy = right[1];
				vz = right[2];
			} else if (axis == 1) {
				vx = up[0];
				vy = up[1];
				vz = up[2];
			} else {
				vx = fx;
				vy = fy;
				vz = fz;
			}
			int basePos = (axis * 2) * 3;
			axes[basePos] = cx + vx * coreRadius;
			axes[basePos + 1] = cy + vy * coreRadius;
			axes[basePos + 2] = cz + vz * coreRadius;
			int baseNeg = (axis * 2 + 1) * 3;
			axes[baseNeg] = cx - vx * coreRadius;
			axes[baseNeg + 1] = cy - vy * coreRadius;
			axes[baseNeg + 2] = cz - vz * coreRadius;
		}
		int[][] faces = {
				{ 0, 2, 4 }, { 2, 1, 4 }, { 1, 3, 4 }, { 3, 0, 4 },
				{ 2, 0, 5 }, { 1, 2, 5 }, { 3, 1, 5 }, { 0, 3, 5 }
		};
		boolean additiveCore = profile != null && profile.additive();
		float coreMix = additiveCore ? 1.0f : 0.0f;
		float coreAlpha = (additiveCore ? CORE_ALPHA : 1.0f) * SpellGeometryUtil.clamp01(1.0f - dissolve);
		for (int[] face : faces) {
			emitOctaVertex(orbVc, pose, axes, face[0], cx, cy, cz, right, up, basis,
					coreRadius, shaderMode, profile, dissolve, emissive, scrollU, scrollV,
					coreMix, coreAlpha);
			emitOctaVertex(orbVc, pose, axes, face[1], cx, cy, cz, right, up, basis,
					coreRadius, shaderMode, profile, dissolve, emissive, scrollU, scrollV,
					coreMix, coreAlpha);
			emitOctaVertex(orbVc, pose, axes, face[2], cx, cy, cz, right, up, basis,
					coreRadius, shaderMode, profile, dissolve, emissive, scrollU, scrollV,
					coreMix, coreAlpha);
			emitOctaVertex(orbVc, pose, axes, face[2], cx, cy, cz, right, up, basis,
					coreRadius, shaderMode, profile, dissolve, emissive, scrollU, scrollV,
					coreMix, coreAlpha);
		}
	}

	private static void emitRingCorner(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] right, double[] up, double angle, float radius,
			float u, float v, float nx, float ny, float nz,
			boolean shaderMode, EffectVfxProfile profile, float rampU,
			float dissolve, float fresnelNorm, float alpha, float emissive,
			float scrollU, float scrollV) {
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		float rx = (float) (right[0] * cos + up[0] * sin);
		float ry = (float) (right[1] * cos + up[1] * sin);
		float rz = (float) (right[2] * cos + up[2] * sin);
		SpellGeometryUtil.vertex(vc, pose,
				cx + rx * radius, cy + ry * radius, cz + rz * radius,
				u, v, nx, ny, nz,
				shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_HOOP);
	}

	private static void emitGlowBillboard(VertexConsumer glowVc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] glowBasis, float radius,
			int rgb, float alpha, boolean proceduralRadial, boolean shaderMode) {
		if (glowVc == null || radius <= 0.002f || alpha <= 0.002f) {
			return;
		}
		double rx = glowBasis[3];
		double ry = glowBasis[4];
		double rz = glowBasis[5];
		double ux = glowBasis[6];
		double uy = glowBasis[7];
		double uz = glowBasis[8];
		float nx = (float) glowBasis[0];
		float ny = (float) glowBasis[1];
		float nz = (float) glowBasis[2];
		float r = radius;
		float x00 = cx - (float) (rx * r + ux * r);
		float y00 = cy - (float) (ry * r + uy * r);
		float z00 = cz - (float) (rz * r + uz * r);
		float x10 = cx + (float) (rx * r - ux * r);
		float y10 = cy + (float) (ry * r - uy * r);
		float z10 = cz + (float) (rz * r - uz * r);
		float x11 = cx + (float) (rx * r + ux * r);
		float y11 = cy + (float) (ry * r + uy * r);
		float z11 = cz + (float) (rz * r + uz * r);
		float x01 = cx - (float) (rx * r - ux * r);
		float y01 = cy - (float) (ry * r - uy * r);
		float z01 = cz - (float) (rz * r - uz * r);
		SpellGeometryUtil.glowVertex(glowVc, pose, x00, y00, z00, 0.0f, 1.0f,
				nx, ny, nz, shaderMode, proceduralRadial, rgb, alpha);
		SpellGeometryUtil.glowVertex(glowVc, pose, x10, y10, z10, 1.0f, 1.0f,
				nx, ny, nz, shaderMode, proceduralRadial, rgb, alpha);
		SpellGeometryUtil.glowVertex(glowVc, pose, x11, y11, z11, 1.0f, 0.0f,
				nx, ny, nz, shaderMode, proceduralRadial, rgb, alpha);
		SpellGeometryUtil.glowVertex(glowVc, pose, x01, y01, z01, 0.0f, 0.0f,
				nx, ny, nz, shaderMode, proceduralRadial, rgb, alpha);
	}

	private static void emitOctaVertex(VertexConsumer vc, PoseStack.Pose pose,
			double[] axes, int vertexIndex, float cx, float cy, float cz,
			double[] right, double[] up, double[] basis,
			float coreRadius, boolean shaderMode, EffectVfxProfile profile,
			float dissolve, float emissive, float scrollU, float scrollV,
			float coreMix, float coreAlpha) {
		int offset = vertexIndex * 3;
		float x = (float) axes[offset];
		float y = (float) axes[offset + 1];
		float z = (float) axes[offset + 2];
		double ox = x - cx;
		double oy = y - cy;
		double oz = z - cz;
		double inv = coreRadius > 1.0E-5 ? 1.0 / coreRadius : 0.0;
		double nx = ox * inv;
		double ny = oy * inv;
		double nz = oz * inv;
		float u = 0.5f + (float) ((nx * right[0] + ny * right[1] + nz * right[2]) * 0.35);
		float v = 0.5f + (float) ((nx * up[0] + ny * up[1] + nz * up[2]) * 0.35);
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v,
				(float) nx, (float) ny, (float) nz,
				shaderMode, profile, 1.0f, dissolve, 0.0f, coreAlpha,
				emissive, scrollU, scrollV, coreMix, SpellGeometryUtil.SURFACE_CORE);
	}
}

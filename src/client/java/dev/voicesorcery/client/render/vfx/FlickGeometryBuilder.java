package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Effect-driven Flick projectile geometry: a 3D core orb with an additive
 * Fresnel rim, a feathered camera-facing tapered wake ribbon trailing behind
 * the resolved projectile path, and subtle swirling accent sparks. The impact
 * burst renders an expanding 3D shockwave ring plus a crisp additive flare.
 *
 * <p>All motion is derived from the sub-tick {@code item.progress()} and
 * {@code item.ageSeconds()} values captured during extraction. For
 * non-additive Effects the dark core orb stays on the translucent core
 * consumer while the wake, outer shell, sparks, flare and ring stay additive.
 */
public final class FlickGeometryBuilder {
	static final float DEFAULT_EXTENT = 1.0f;
	static final float ORB_RADIUS_BASE = 0.14f;
	static final float ORB_RADIUS_EXTENT_FACTOR = 0.050f;
	static final float ORB_RADIUS_MAX = 0.75f;
	static final float TRAIL_LENGTH_BASE = 1.40f;
	static final float TRAIL_LENGTH_EXTENT_FACTOR = 0.22f;
	static final float TRAIL_LENGTH_MAX = 4.80f;
	static final float WAKE_HALF_WIDTH_FACTOR = 0.62f;
	static final float ORB_SHELL_RADIUS_FACTOR = 1.34f;
	static final float CORE_ALPHA = 0.92f;
	static final float WAKE_ALPHA = 0.84f;
	static final float ORB_SHELL_ALPHA = 0.40f;
	static final float SPARK_ALPHA = 0.72f;
	static final float IMPACT_RING_ALPHA = 0.92f;
	static final float IMPACT_FLARE_ALPHA = 0.96f;
	static final float BOUNCE_GLOW_ALPHA = 0.16f;
	static final float BOUNCE_GLOW_Y_OFFSET = 0.03f;

	private FlickGeometryBuilder() {
	}

	/** Resolved extent clamped to the technical radius ceiling, defaulting for legacy zero. */
	static float resolvedExtent(double extent) {
		if (!Double.isFinite(extent) || extent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, extent);
	}

	static float orbRadius(double extent, float weightScale) {
		float e = resolvedExtent(extent);
		float ws = clampWeight(weightScale);
		float radius = ORB_RADIUS_BASE + ORB_RADIUS_EXTENT_FACTOR * (float) Math.sqrt(e);
		return clamp(radius, 0.15f, ORB_RADIUS_MAX) * ws;
	}

	static float trailLength(double extent, float weightScale) {
		float e = resolvedExtent(extent);
		float ws = clampWeight(weightScale);
		float length = TRAIL_LENGTH_BASE + TRAIL_LENGTH_EXTENT_FACTOR * (float) Math.sqrt(e);
		return clamp(length, TRAIL_LENGTH_BASE, TRAIL_LENGTH_MAX) * ws;
	}

	static float wakeHalfWidth(double extent, float weightScale) {
		return orbRadius(extent, weightScale) * WAKE_HALF_WIDTH_FACTOR;
	}

	static float impactRingRadius(double resolvedBurstRadius, float weightScale, float progress) {
		float base = resolvedBurstRadius > 0.05 ? (float) resolvedBurstRadius : 0.85f * clampWeight(weightScale);
		float t = SpellGeometryUtil.clamp01(progress);
		float expansion = 0.22f + 0.88f * easeOutCubic(t);
		return base * expansion;
	}

	static float impactRingBandWidth(double resolvedBurstRadius, float weightScale) {
		float base = resolvedBurstRadius > 0.05 ? (float) resolvedBurstRadius : 0.85f * clampWeight(weightScale);
		return clamp(base * 0.14f, 0.07f, 1.20f) * clampWeight(weightScale);
	}

	public static void buildFlick(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		double dx = item.dx();
		double dy = item.dy();
		double dz = item.dz();
		double pathLength = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (pathLength < 0.005) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = item.ageSeconds();
		float grow = t < 0.08f ? SpellGeometryUtil.lerp(0.35f, 1.0f, easeOutCubic(t / 0.08f)) : 1.0f;
		float endFade = 1.0f - 0.25f * SpellGeometryUtil.smoothstep((t - 0.82f) / 0.18f);
		float orbR = Math.min(orbRadius(item.radius(), ws) * grow,
				Math.max(0.08f, (float) pathLength * 0.35f));
		double[] basis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };

		float headFrac = t;
		double ox = dx * headFrac;
		double oy = dy * headFrac;
		double oz = dz * headFrac;

		// Feathered tapered wake trailing behind the orb along the resolved path.
		double traveled = pathLength * headFrac;
		float maxTrail = trailLength(item.radius(), ws);
		float wakeLen = (float) Math.min(maxTrail, Math.max(0.0, traveled + orbR * 0.25));
		if (wakeLen > 0.03f) {
			int wakePoints = detail == VfxDetail.REDUCED ? 7 : 14;
			double[] px = new double[wakePoints];
			double[] py = new double[wakePoints];
			double[] pz = new double[wakePoints];
			double headOffset = orbR * 0.12;
			for (int i = 0; i < wakePoints; i++) {
				float f = i / (float) (wakePoints - 1);
				double back = headOffset + wakeLen * f;
				px[i] = ox - forward[0] * back;
				py[i] = oy - forward[1] * back;
				pz[i] = oz - forward[2] * back;
			}
			float halfWidth = wakeHalfWidth(item.radius(), ws) * (0.65f + 0.35f * grow);
			float wakeAlpha = WAKE_ALPHA * endFade * (0.72f + 0.28f * grow);
			SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, px, py, pz, wakePoints,
					halfWidth, 0.015f * ws, camLocalX, camLocalY, camLocalZ,
					profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
					wakeAlpha, 0.0f, 0.62f, 0.32f);
		}

		// Subtle swirling accent sparks orbiting the orb, trailing tiny streaks.
		int sparkCount = detail == VfxDetail.REDUCED ? 1 : 3;
		for (int i = 0; i < sparkCount; i++) {
			double angle = ageSec * 4.2 + i * (Math.PI * 2.0 / sparkCount) + item.visualId() * 0.73;
			double orbit = orbR * (1.15 + 0.18 * Math.sin(ageSec * 6.0 + i * 1.7));
			double axial = orbR * 0.25 + Math.cos(ageSec * 3.4 + i * 1.3) * orbR * 0.55;
			double sx = ox + right[0] * Math.cos(angle) * orbit + up[0] * Math.sin(angle) * orbit
					+ forward[0] * axial;
			double sy = oy + right[1] * Math.cos(angle) * orbit + up[1] * Math.sin(angle) * orbit
					+ forward[1] * axial;
			double sz = oz + right[2] * Math.cos(angle) * orbit + up[2] * Math.sin(angle) * orbit
					+ forward[2] * axial;
			float sparkR = Math.max(0.02f, orbR * 0.16f);
			SpellFxMeshUtil.emitSphere(shellVc, pose, sx, sy, sz, right, up, forward,
					sparkR, SPARK_ALPHA * endFade, 0.0f, profile, shaderMode,
					scrollU, scrollV, emissive, SpellGeometryUtil.SURFACE_GLOW_CORE,
					camLocalX, camLocalY, camLocalZ);
			if (detail != VfxDetail.REDUCED) {
				double tx = sx - forward[0] * Math.min(0.55f * maxTrail, 0.45f + orbR * 0.8);
				double ty = sy - forward[1] * Math.min(0.55f * maxTrail, 0.45f + orbR * 0.8);
				double tz = sz - forward[2] * Math.min(0.55f * maxTrail, 0.45f + orbR * 0.8);
				SpellFxMeshUtil.emitRibbonSegment(shellVc, pose, sx, sy, sz, tx, ty, tz,
						sparkR * 0.75f, 0.004f, camLocalX, camLocalY, camLocalZ,
						profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
						SPARK_ALPHA * 0.55f * endFade, 0.0f, 0.55f, 0.0f, 0.35f);
			}
		}

		// Inner core orb on the core consumer (dark for non-additive Effects).
		SpellFxMeshUtil.emitSphere(core, pose, ox, oy, oz, right, up, forward,
				orbR, CORE_ALPHA * endFade, 0.0f, profile, shaderMode,
				scrollU, scrollV, emissive, SpellGeometryUtil.SURFACE_CORE,
				camLocalX, camLocalY, camLocalZ);
		// Additive Fresnel rim shell around the orb so non-additive cores glow
		// without smudging black.
		SpellFxMeshUtil.emitSphere(shellVc, pose, ox, oy, oz, right, up, forward,
				orbR * ORB_SHELL_RADIUS_FACTOR, ORB_SHELL_ALPHA * endFade, 0.0f,
				profile, shaderMode, scrollU, scrollV, emissive,
				SpellGeometryUtil.SURFACE_SLEEVE, camLocalX, camLocalY, camLocalZ);
	}

	public static void buildImpactBurst(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer ringGlowVc, VertexConsumer bounceGlowVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			double groundY, VfxDetail detail, boolean irisActive) {
		if (item == null || (shellVc == null && coreVc == null) || pose == null
				|| detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer shell = shellVc != null ? shellVc : coreVc;
		EffectVfxProfile profile = item.profile();
		float t = SpellGeometryUtil.clamp01(item.progress());
		float dissolve = SpellGeometryUtil.smoothstep(t);
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fade = SpellGeometryUtil.clamp01(1.0f - dissolve);
		float baseRadius = item.radius() > 0.05 ? (float) item.radius() : 0.85f * ws;
		double[] axisBasis = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		double[] right = { axisBasis[3], axisBasis[4], axisBasis[5] };
		double[] up = { axisBasis[6], axisBasis[7], axisBasis[8] };
		double[] forward = { axisBasis[0], axisBasis[1], axisBasis[2] };

		// Expanding 3D shockwave ring spanning the resolved burst radius.
		float ringR = impactRingRadius(item.radius(), ws, t);
		float band = impactRingBandWidth(item.radius(), ws);
		float ringAlpha = IMPACT_RING_ALPHA * fade;
		int sides = detail == VfxDetail.REDUCED ? 16 : 32;
		float spin = item.ageSeconds() * 0.65f + item.visualId() * 0.47f;
		SpellFxMeshUtil.emitFeatheredRing(shell, pose, 0.0f, 0.0f, 0.0f, axisBasis,
				Math.max(0.04f, ringR - band * 0.5f), ringR + band * 0.5f,
				band * 0.55f, sides, spin, ringAlpha, dissolve, profile,
				shaderMode, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		if (detail != VfxDetail.REDUCED && baseRadius > 0.45f) {
			float innerR = ringR * 0.64f;
			SpellFxMeshUtil.emitFeatheredRing(shell, pose, 0.0f, 0.0f, 0.0f, axisBasis,
					Math.max(0.03f, innerR - band * 0.28f), innerR + band * 0.28f,
					band * 0.32f, 16, -spin * 1.4f, ringAlpha * 0.62f, dissolve,
					profile, shaderMode, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}

		// Crisp additive impact flare: bright core orb + screen-plane tapered rays.
		float flareR = clamp(0.16f + baseRadius * 0.12f, 0.20f, 1.25f) * ws;
		float flareAlpha = IMPACT_FLARE_ALPHA * fade;
		SpellFxMeshUtil.emitSphere(shell, pose, 0.0, 0.0, 0.0, right, up, forward,
				flareR, flareAlpha, 0.0f, profile, shaderMode, scrollU, scrollV,
				emissive, SpellGeometryUtil.SURFACE_GLOW_CORE,
				camLocalX, camLocalY, camLocalZ);
		SpellFxMeshUtil.emitSphere(shell, pose, 0.0, 0.0, 0.0, right, up, forward,
				flareR * 1.75f, 0.42f * fade, 0.0f, profile, shaderMode,
				scrollU, scrollV, emissive, SpellGeometryUtil.SURFACE_SLEEVE,
				camLocalX, camLocalY, camLocalZ);
		double[] camBasis = SpellGeometryUtil.orthonormalBasis(camLocalX, camLocalY, camLocalZ);
		double crx = camBasis[3];
		double cry = camBasis[4];
		double crz = camBasis[5];
		double cux = camBasis[6];
		double cuy = camBasis[7];
		double cuz = camBasis[8];
		float rayLength = flareR * (2.0f + 1.5f * t);
		float rayAlpha = 0.78f * flareAlpha;
		for (int ray = 0; ray < 4; ray++) {
			double sx = ray == 0 ? 1.0 : ray == 1 ? -1.0 : 0.0;
			double sy = ray == 2 ? 1.0 : ray == 3 ? -1.0 : 0.0;
			double ex = (crx * sx + cux * sy) * rayLength;
			double ey = (cry * sx + cuy * sy) * rayLength;
			double ez = (crz * sx + cuz * sy) * rayLength;
			double[] px = { 0.0, ex };
			double[] py = { 0.0, ey };
			double[] pz = { 0.0, ez };
			SpellFxMeshUtil.emitTaperedRibbon(shell, pose, px, py, pz, 2,
					flareR * 0.42f, 0.0f, camLocalX, camLocalY, camLocalZ,
					profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
					rayAlpha, 0.0f, 0.65f, 0.0f);
		}

		if (!irisActive && bounceGlowVc != null && Double.isFinite(groundY)) {
			int bounceColor = profile == null ? 0xFF702F : profile.midColor();
			float bounceRadius = Math.max(0.75f, baseRadius * 1.35f);
			BeamGeometryBuilder.emitGroundBounceGlow(bounceGlowVc, pose, 0.0f,
					(float) (groundY + BOUNCE_GLOW_Y_OFFSET - item.y()), 0.0f,
					bounceRadius, bounceColor, shaderMode, BOUNCE_GLOW_ALPHA * fade);
		}
	}

	private static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	private static float clampWeight(float weightScale) {
		return Math.max(0.75f, Math.min(2.25f, Float.isFinite(weightScale) ? weightScale : 1.0f));
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}

package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Grounded volumetric Zone field geometry driven by the resolved radius,
 * duration/pulses, weight scale and visual magnitude:
 * <ol>
 *   <li>a softly feathered grounded energy field at {@code y + 0.04} with
 *       world-tiled scrolling Effect-mask UVs (crisp from 2 to 64 blocks),
 *   <li>a rising 3D cylindrical perimeter curtain at the resolved radius with
 *       outward radial normals, weight-scaled height and smoothly faded top
 *       and bottom edges,
 *   <li>a crisp beveled perimeter rim hoop at {@code y + 0.08}, an inner
 *       counter-rotating ring at {@code 0.72 * radius}, and an expanding
 *       ground ripple for PULSE events,
 *   <li>non-additive Effects (vortex/rend) keep only the subtle dark inner
 *       field/cylinders on the translucent core consumer while every outer
 *       wall, ring and hoop is rendered additively.
 * </ol>
 *
 * <p>The lifecycle uses sub-tick progress: Snap-In radial unfurl -> sustained
 * pulsing/scrolling -> noise dissolve on expiry/END.
 */
public final class ZoneGeometryBuilder {
	static final float DEFAULT_RADIUS = 3.0f;
	static final float SNAP_IN_END = 0.18f;
	static final float SUSTAIN_END = 0.78f;
	static final float DISSOLVE_SPAN = 0.22f;
	static final float GROUND_FIELD_Y = 0.04f;
	static final float HOOP_Y = 0.08f;
	static final float PULSE_Y = 0.10f;
	static final float WALL_HEIGHT_BASE = 0.58f;
	static final float WALL_HEIGHT_WEIGHT = 0.21f;
	static final float WALL_HEIGHT_MIN = 0.65f;
	static final float WALL_HEIGHT_MAX = 1.10f;
	static final float WALL_BOTTOM_FADE = 0.16f;
	static final float WALL_TOP_GRADIENT = 0.85f;
	static final float WALL_CIRCUMFERENCE_UV_FACTOR = 0.25f;
	static final float GROUND_UV_WORLD_SCALE = 0.25f;
	static final float INNER_RING_FACTOR = 0.72f;
	static final float GROUND_FIELD_ALPHA = 0.62f;
	static final float DARK_FIELD_ALPHA = 0.34f;
	static final float WALL_ALPHA = 0.70f;
	static final float DARK_WALL_ALPHA = 0.22f;
	static final float HOOP_ALPHA = 0.94f;
	static final float INNER_RING_ALPHA = 0.72f;
	static final float PULSE_ALPHA = 0.92f;

	private ZoneGeometryBuilder() {
	}

	/** Resolved radius clamped to the technical ceiling, defaulting legacy zero. */
	static float resolvedRadius(double rawRadius) {
		if (!Double.isFinite(rawRadius) || rawRadius <= 0.0) {
			return DEFAULT_RADIUS;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, rawRadius);
	}

	/**
	 * Dynamic circular segment count: {@code clamp(round(radius * 3), 24, 64)}
	 * in FULL, halved in REDUCED, zero under OFF.
	 */
	static int circularSegments(double rawRadius, VfxDetail detail) {
		if (detail == null || detail == VfxDetail.OFF) {
			return 0;
		}
		float radius = resolvedRadius(rawRadius);
		int full = (int) Math.max(24, Math.min(64, Math.round(radius * 3.0f)));
		if (detail == VfxDetail.REDUCED) {
			return Math.max(8, full / 2);
		}
		return full;
	}

	static float wallHeight(float weightScale) {
		float ws = clampWeight(weightScale);
		return clamp(WALL_HEIGHT_BASE + WALL_HEIGHT_WEIGHT * ws,
				WALL_HEIGHT_MIN, WALL_HEIGHT_MAX);
	}

	/** UV.u extent around the perimeter: circumference * 0.25 tiles. */
	static float wallCircumferenceU(double rawRadius) {
		float radius = resolvedRadius(rawRadius);
		return (float) (Math.PI * 2.0 * radius * WALL_CIRCUMFERENCE_UV_FACTOR);
	}

	static float groundUv(float localX, float localZ) {
		return localX * GROUND_UV_WORLD_SCALE + localZ * GROUND_UV_WORLD_SCALE;
	}

	static float unfurlScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t >= SNAP_IN_END) {
			return 1.0f;
		}
		float p = SpellGeometryUtil.clamp01(t / SNAP_IN_END);
		return SpellGeometryUtil.lerp(0.10f, 1.0f, easeOutCubic(p));
	}

	static float lifecycleDissolve(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= SUSTAIN_END) {
			return 0.0f;
		}
		return SpellGeometryUtil.smoothstep((t - SUSTAIN_END) / DISSOLVE_SPAN);
	}

	static float ringBandWidth(double rawRadius, float weightScale) {
		float radius = resolvedRadius(rawRadius);
		float ws = clampWeight(weightScale);
		return clamp(0.05f + radius * 0.008f, 0.05f, 0.32f) * ws;
	}

	static float innerRingRadius(double rawRadius) {
		return resolvedRadius(rawRadius) * INNER_RING_FACTOR;
	}

	static float pulseRadius(double rawRadius, float progress) {
		float radius = resolvedRadius(rawRadius);
		float t = SpellGeometryUtil.clamp01(progress);
		return radius * SpellGeometryUtil.lerp(0.18f, 1.0f, easeOutCubic(t));
	}

	static float pulseAlpha(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return PULSE_ALPHA * (1.0f - t) * (1.0f - t);
	}

	public static void buildZone(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			float groundLocalY, VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		EffectVfxProfile profile = item.profile();
		float baseRadius = resolvedRadius(item.radius());
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = item.ageSeconds();
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnel = SpellGeometryUtil.fresnelNorm(profile);
		float radius = item.ending() ? baseRadius : baseRadius * unfurlScale(t);
		float dissolve = item.ending() ? SpellGeometryUtil.smoothstep(t) : lifecycleDissolve(t);
		if (radius <= 0.02f || dissolve >= 0.999f) {
			return;
		}
		int sides = circularSegments(item.radius(), detail);
		if (sides < 3) {
			return;
		}
		float groundY = finiteOr(groundLocalY, 0.0f) + GROUND_FIELD_Y;
		float hour = ageSec;

		// Ground Energy Field: softly feathered disc/annulus with world-tiled
		// scrolling Effect-mask UVs so large zones stay crisp rather than blurry.
		if (!profile.additive()) {
			// Non-additive vortex/rend: subtle dark translucent interior core.
			SpellFxMeshUtil.emitGroundField(core, pose, 0.0f, groundY, 0.0f,
					0.0f, radius * 0.88f, sides, detail == VfxDetail.FULL ? 4 : 2,
					GROUND_UV_WORLD_SCALE, DARK_FIELD_ALPHA * (1.0f - 0.35f * dissolve),
					0.0f, dissolve, 0.0f, profile, shaderMode, scrollU, scrollV,
					emissive, camLocalX, camLocalY, camLocalZ);
			// Additive outer ground energy rings so dark cores never smudge black.
			emitGroundHoop(shellVc, pose, groundY, radius * 0.70f,
					ringBandWidth(baseRadius, ws) * 0.70f, sides, hour * 0.28f,
					0.52f * (1.0f - 0.45f * dissolve), dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
			emitGroundHoop(shellVc, pose, groundY, radius * 0.99f,
					ringBandWidth(baseRadius, ws), sides, -hour * 0.42f,
					0.82f * (1.0f - 0.35f * dissolve), dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		} else {
			SpellFxMeshUtil.emitGroundField(shellVc, pose, 0.0f, groundY, 0.0f,
					0.0f, radius, sides, detail == VfxDetail.FULL ? 5 : 3,
					GROUND_UV_WORLD_SCALE, GROUND_FIELD_ALPHA, 0.0f, dissolve,
					fresnel * 0.55f, profile, shaderMode, scrollU, scrollV,
					emissive, camLocalX, camLocalY, camLocalZ);
			emitGroundHoop(shellVc, pose, groundY, radius * 0.99f,
					ringBandWidth(baseRadius, ws), sides, hour * 0.30f,
					0.58f * (1.0f - 0.4f * dissolve), dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		}

		// Volumetric Perimeter Energy Wall at r = resolvedRadius.
		float height = wallHeight(ws);
		float uTile = wallCircumferenceU(radius);
		float vScale = height * 0.5f;
		if (!profile.additive()) {
			// Dark translucent inner core cylinder only; outer wall stays additive.
			SpellFxMeshUtil.emitVerticalCylinder(core, pose, 0.0f,
					finiteOr(groundLocalY, 0.0f), 0.0f, radius * 0.86f, height * 0.78f,
					Math.max(12, sides / 2), detail == VfxDetail.FULL ? 4 : 2,
					uTile * 0.86f, vScale * 0.78f,
					DARK_WALL_ALPHA * (1.0f - 0.30f * dissolve), true, true,
					WALL_BOTTOM_FADE, WALL_TOP_GRADIENT,
					0.0f, dissolve, true, profile, shaderMode, scrollU, scrollV,
					emissive, 0.0f, SpellGeometryUtil.SURFACE_STANDARD,
					camLocalX, camLocalY, camLocalZ, 0.45f, 1.15f);
		}
		SpellFxMeshUtil.emitVerticalCylinder(shellVc, pose, 0.0f,
				finiteOr(groundLocalY, 0.0f), 0.0f, radius, height,
				sides, detail == VfxDetail.FULL ? 6 : 3, uTile, vScale,
				WALL_ALPHA * (0.85f + 0.15f * pulseBreath(ageSec)), true, true,
				WALL_BOTTOM_FADE, WALL_TOP_GRADIENT,
				0.0f, dissolve, true, profile, shaderMode, scrollU, scrollV,
				emissive, Math.max(0.22f, fresnel), SpellGeometryUtil.SURFACE_STANDARD,
				camLocalX, camLocalY, camLocalZ, 0.45f, 1.15f);

		// 3D Perimeter Rim Hoop (beveled) + inner counter-rotating ring (FULL).
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		float hoopY = finiteOr(groundLocalY, 0.0f) + HOOP_Y;
		float band = ringBandWidth(baseRadius, ws);
		float breath = 0.86f + 0.14f * pulseBreath(ageSec + 0.35f);
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, hoopY, 0.0f, horizontal,
				Math.max(0.02f, radius - band), radius + band,
				Math.max(0.025f, band * 0.65f), sides, hour * 0.35f + item.visualId() * 0.37f,
				HOOP_ALPHA * breath * (1.0f - 0.25f * dissolve), dissolve, profile,
				shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
		if (detail == VfxDetail.FULL) {
			float innerR = radius * INNER_RING_FACTOR;
			float innerBand = Math.max(0.025f, band * 0.62f);
			SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, hoopY, 0.0f, horizontal,
					Math.max(0.015f, innerR - innerBand), innerR + innerBand,
					Math.max(0.02f, innerBand * 0.55f), Math.max(16, sides / 2),
					-hour * 0.58f + item.visualId() * 0.19f,
					INNER_RING_ALPHA * breath * (1.0f - 0.25f * dissolve), dissolve,
					profile, shaderMode, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}
	}

	/** Builds the expanding ground ripple emitted by a Zone PULSE event. */
	public static void buildPulse(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			float groundLocalY, VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		float baseRadius = resolvedRadius(item.radius());
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ws = item.weightScale();
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		int sides = circularSegments(item.radius(), detail);
		if (sides < 3) {
			return;
		}
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		float y = finiteOr(groundLocalY, 0.0f) + PULSE_Y;
		float ringR = pulseRadius(baseRadius, t);
		float band = ringBandWidth(baseRadius, ws) * (0.75f + 0.55f * t);
		float alpha = pulseAlpha(t);
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, y, 0.0f, horizontal,
				Math.max(0.02f, ringR - band), ringR + band,
				Math.max(0.025f, band * 0.55f), sides, item.visualId() * 0.41f + t * 0.8f,
				alpha, 0.15f * t, profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
		if (detail == VfxDetail.FULL && t > 0.08f) {
			float trailR = ringR * 0.78f;
			SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, y, 0.0f, horizontal,
					Math.max(0.02f, trailR - band * 0.6f), trailR + band * 0.6f,
					Math.max(0.02f, band * 0.35f), Math.max(16, sides / 2),
					-item.visualId() * 0.27f - t * 0.5f, alpha * 0.45f, 0.15f * t,
					profile, shaderMode, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}
	}

	private static void emitGroundHoop(VertexConsumer vc, PoseStack.Pose pose,
			float y, float ringRadius, float band, int sides, float spin, float alpha,
			float dissolve, EffectVfxProfile profile, boolean shaderMode, float scrollU,
			float scrollV, float emissive, double camLocalX, double camLocalY, double camLocalZ) {
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		SpellFxMeshUtil.emitFeatheredRing(vc, pose, 0.0f, y, 0.0f, horizontal,
				Math.max(0.02f, ringRadius - band), ringRadius + band,
				Math.max(0.018f, band * 0.45f), sides, spin, alpha, dissolve,
				profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
	}

	private static float pulseBreath(float ageSec) {
		return 0.5f + 0.5f * (float) Math.sin(ageSec * 3.6);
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

	private static float finiteOr(float value, float fallback) {
		return Float.isFinite(value) ? value : fallback;
	}
}

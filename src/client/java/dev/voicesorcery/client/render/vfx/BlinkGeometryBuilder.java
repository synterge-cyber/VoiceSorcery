package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Short-lived Effect-driven Blink Departure + Arrival geometry:
 * <ol>
 *   <li>Departure anchor: a rapidly collapsing horizontal ring plus a briefly
 *       imploding vertical Fresnel energy column,
 *   <li>Arrival anchor: an expanding horizontal shockwave hoop at
 *       {@code y + 0.08}, a rising vertical Fresnel flash cylinder that
 *       dissolves upward, and crisp FULL-detail additive radial burst accents,
 *   <li>Optional FULL-detail feathered slipstream ribbon between departure and
 *       arrival that dissolves over ~0.25 seconds.
 * </ol>
 *
 * <p>First-person safety: arrival flash/core vertices apply
 * {@code clamp((distToCam - 0.55) / 1.0, 0, 1)} so teleporting in first person
 * frames the screen edges without white-blinding the player. Non-additive
 * Effects keep only the inner core geometry on the dark translucent consumer;
 * all outer rings, columns, slips and burst accents render additively.
 */
public final class BlinkGeometryBuilder {
	static final float DEFAULT_EXTENT = 1.25f;
	static final float DEPARTURE_PHASE = 0.42f;
	static final float SLIPSTREAM_LIFE_SECONDS = 0.25f;
	static final double SLIPSTREAM_MAX_DISTANCE = 64.0;
	static final float ARRIVAL_NEAR_START = 0.55f;
	static final float ARRIVAL_NEAR_SPAN = 1.0f;
	static final float DEPARTURE_RING_ALPHA = 0.90f;
	static final float ARRIVAL_RING_ALPHA = 0.94f;
	static final float COLUMN_ALPHA = 0.72f;
	static final float ANCHOR_GROUND_LIFT = 0.02f;
	static final float BURST_ORIGIN_BASE = 0.20f;
	static final float BURST_ORIGIN_WEIGHT = 0.10f;
	static final float ARRIVAL_FLASH_HEIGHT_FACTOR = 0.5f;
	static final float ARRIVAL_FLASH_BOTTOM_FADE = 0.12f;
	static final float ARRIVAL_FLASH_TOP_GRADIENT = 0.85f;
	static final float ARRIVAL_FLASH_ALPHA = 0.95f;
	static final float CORE_ALPHA = 0.42f;
	static final float SLIPSTREAM_ALPHA = 0.86f;

	private BlinkGeometryBuilder() {
	}

	static float resolvedExtent(double rawExtent) {
		if (!Double.isFinite(rawExtent) || rawExtent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, rawExtent);
	}

	static float anchorRadius(double rawExtent, float weightScale) {
		return resolvedExtent(rawExtent) * clampWeight(weightScale);
	}

	static float departureRingRadius(double rawExtent, float weightScale, float progress) {
		float base = anchorRadius(rawExtent, weightScale);
		float p = SpellGeometryUtil.clamp01(progress / DEPARTURE_PHASE);
		return base * (1.0f - easeOutCubic(p));
	}

	static float arrivalRingRadius(double rawExtent, float weightScale, float progress) {
		float base = anchorRadius(rawExtent, weightScale);
		float t = SpellGeometryUtil.clamp01(progress);
		return base * (0.14f + 0.86f * easeOutCubic(t));
	}

	static float cylinderHeight(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		float ws = clampWeight(weightScale);
		float base = clamp(1.25f + 0.10f * (float) Math.sqrt(extent), 1.25f, 2.60f);
		return base * clamp(0.75f + 0.25f * ws, 0.75f, 1.55f);
	}

	/** Height of the arrival rising/dissolving flash cylinder (half the base column). */
	static float arrivalFlashHeight(double rawExtent, float weightScale, float rise) {
		float r = SpellGeometryUtil.clamp01(rise);
		return cylinderHeight(rawExtent, weightScale) * ARRIVAL_FLASH_HEIGHT_FACTOR
				* (0.90f + 0.25f * r);
	}

	static float ringBandWidth(double rawExtent, float weightScale) {
		float base = resolvedExtent(rawExtent);
		return clamp(0.05f + base * 0.025f, 0.05f, 0.45f) * clampWeight(weightScale);
	}

	static float slipstreamAlpha(float ageSeconds) {
		float t = SpellGeometryUtil.clamp01(ageSeconds / SLIPSTREAM_LIFE_SECONDS);
		return 1.0f - t * t * (3.0f - 2.0f * t);
	}

	/** First-person safe arrival flash/core near-camera attenuation. */
	static float arrivalCameraFade(double distToCam) {
		return SpellGeometryUtil.clamp01((float) ((distToCam - ARRIVAL_NEAR_START) / ARRIVAL_NEAR_SPAN));
	}

	public static void buildBlink(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float ws = item.weightScale();
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = item.ageSeconds();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnel = SpellGeometryUtil.fresnelNorm(profile);
		float baseRadius = anchorRadius(item.radius(), ws);
		float band = ringBandWidth(item.radius(), ws);
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		double arrivalX = item.dx();
		double arrivalY = item.dy();
		double arrivalZ = item.dz();
		double distance = Math.sqrt(arrivalX * arrivalX + arrivalY * arrivalY + arrivalZ * arrivalZ);
		boolean hasArrival = distance > 0.05;
		float overallDissolve = SpellGeometryUtil.smoothstep(t);
		float endFade = 1.0f - SpellGeometryUtil.smoothstep((t - 0.72f) / 0.28f);

		// ---------- Departure anchor ----------
		float departurePhase = SpellGeometryUtil.clamp01(t / DEPARTURE_PHASE);
		float departureAlpha = (1.0f - SpellGeometryUtil.smoothstep(departurePhase));
		if (departureAlpha > 0.002f) {
			float ringR = departureRingRadius(item.radius(), ws, t);
			if (ringR > 0.02f) {
				SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, 0.08f, 0.0f,
						horizontal, Math.max(0.015f, ringR - band), ringR + band,
						Math.max(0.02f, band * 0.55f),
						detail == VfxDetail.REDUCED ? 16 : 28,
						ageSec * 5.0f + item.visualId() * 0.31f,
						DEPARTURE_RING_ALPHA * departureAlpha, 0.25f * departurePhase,
						profile, shaderMode, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
			// Briefly imploding vertical Fresnel energy column at the origin.
			float collapse = easeOutCubic(departurePhase);
			float columnRadius = Math.max(0.03f, baseRadius * (0.76f - 0.68f * collapse));
			float columnHeight = cylinderHeight(item.radius(), ws) * (1.0f - 0.25f * collapse);
			float columnAlpha = COLUMN_ALPHA * departureAlpha;
			if (columnRadius > 0.03f && columnHeight > 0.05f && columnAlpha > 0.002f) {
				SpellFxMeshUtil.emitVerticalCylinder(shellVc, pose, 0.0f, ANCHOR_GROUND_LIFT, 0.0f,
						columnRadius, columnHeight,
						detail == VfxDetail.REDUCED ? 12 : 24, detail == VfxDetail.FULL ? 5 : 3,
						Math.max(1.0f, (float) (Math.PI * 2.0 * columnRadius * 0.25)),
						columnHeight * 0.5f, columnAlpha, true, true, 0.20f, 0.20f,
						0.0f, overallDissolve, true, profile, shaderMode, scrollU, scrollV,
						emissive, fresnel, SpellGeometryUtil.SURFACE_STANDARD,
						camLocalX, camLocalY, camLocalZ, 0.45f, 1.15f);
			}
		}

		// ---------- Arrival anchor ----------
		if (hasArrival) {
			float arrivalAlpha = endFade;
			float ringR = arrivalRingRadius(item.radius(), ws, t);
			if (ringR > 0.02f && arrivalAlpha > 0.002f) {
				SpellFxMeshUtil.emitFeatheredRing(shellVc, pose,
						(float) arrivalX, (float) arrivalY + 0.08f, (float) arrivalZ,
						horizontal, Math.max(0.015f, ringR - band), ringR + band,
						Math.max(0.02f, band * 0.55f),
						detail == VfxDetail.REDUCED ? 16 : 32,
						-ageSec * 1.1f + item.visualId() * 0.47f,
						ARRIVAL_RING_ALPHA * arrivalAlpha, overallDissolve,
						profile, shaderMode, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
			float rise = easeOutCubic(t);
			float flashHeight = arrivalFlashHeight(item.radius(), ws, rise);
			float flashRadius = Math.max(0.06f, baseRadius * (0.54f + 0.20f * rise));
			float flashAlpha = COLUMN_ALPHA * endFade;
			float topDissolve = SpellGeometryUtil.clamp01(0.30f * t + 0.45f * rise);
			if (flashRadius > 0.02f && flashHeight > 0.05f && flashAlpha > 0.002f) {
				SpellFxMeshUtil.emitVerticalCylinder(shellVc, pose,
						(float) arrivalX, (float) arrivalY + ANCHOR_GROUND_LIFT, (float) arrivalZ,
						flashRadius, flashHeight,
						detail == VfxDetail.REDUCED ? 14 : 28, detail == VfxDetail.FULL ? 6 : 3,
						Math.max(1.0f, (float) (Math.PI * 2.0 * flashRadius * 0.25)),
						flashHeight * 0.5f, flashAlpha, true, true,
						ARRIVAL_FLASH_BOTTOM_FADE, ARRIVAL_FLASH_TOP_GRADIENT,
						0.0f, topDissolve, true, profile, shaderMode, scrollU, scrollV,
						emissive, fresnel, SpellGeometryUtil.SURFACE_STANDARD,
						camLocalX, camLocalY, camLocalZ,
						ARRIVAL_NEAR_START, ARRIVAL_NEAR_SPAN);
			}
			double flashCenterY = arrivalY + BURST_ORIGIN_BASE + BURST_ORIGIN_WEIGHT * ws;
			// Crisp additive radial burst accents in FULL detail.
			if (detail == VfxDetail.FULL) {
				float burstFade = 1.0f - SpellGeometryUtil.smoothstep(t / 0.42f);
				if (burstFade > 0.002f) {
					double[] viewBasis = SpellGeometryUtil.orthonormalBasis(
							camLocalX - arrivalX, camLocalY - flashCenterY, camLocalZ - arrivalZ);
					double rx = viewBasis[3];
					double ry = viewBasis[4];
					double rz = viewBasis[5];
					double ux = viewBasis[6];
					double uy = viewBasis[7];
					double uz = viewBasis[8];
					float rayLength = Math.max(0.35f, baseRadius * (0.75f + 0.95f * rise));
					float rayWidth = Math.max(0.025f, baseRadius * 0.055f);
					int rays = 4;
					for (int ray = 0; ray < rays; ray++) {
						double angle = Math.PI * 0.25 + ray * (Math.PI * 2.0 / rays);
						double dxr = rx * Math.cos(angle) + ux * Math.sin(angle);
						double dyr = ry * Math.cos(angle) + uy * Math.sin(angle);
						double dzr = rz * Math.cos(angle) + uz * Math.sin(angle);
						double[] px = { arrivalX, arrivalX + dxr * rayLength };
						double[] py = { flashCenterY, flashCenterY + dyr * rayLength };
						double[] pz = { arrivalZ, arrivalZ + dzr * rayLength };
						SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, px, py, pz, 2,
								rayWidth, 0.004f, camLocalX, camLocalY, camLocalZ,
								profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
								0.78f * burstFade, 0.0f, 0.62f, 0.35f);
					}
				}
			}
		}

		// ---------- Optional FULL slipstream between departure & arrival ----------
		if (detail == VfxDetail.FULL && hasArrival && distance <= SLIPSTREAM_MAX_DISTANCE) {
			float slipAlpha = slipstreamAlpha(ageSec);
			if (slipAlpha > 0.002f) {
				int points = 10;
				double[] px = new double[points];
				double[] py = new double[points];
				double[] pz = new double[points];
				double arc = Math.min(0.45, distance * 0.04) * ws;
				for (int i = 0; i < points; i++) {
					float f = i / (float) (points - 1);
					double k = 1.0 - f;
					px[i] = arrivalX * k;
					py[i] = arrivalY * k + Math.sin(Math.PI * f) * arc;
					pz[i] = arrivalZ * k;
				}
				float headWidth = Math.max(0.025f, 0.075f * ws + baseRadius * 0.015f);
				SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, px, py, pz, points,
						headWidth, 0.008f, camLocalX, camLocalY, camLocalZ,
						profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
						SLIPSTREAM_ALPHA * slipAlpha, 0.15f * slipAlpha, 0.58f, 0.42f);
				SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, px, py, pz, points,
						headWidth * 0.34f, 0.004f, camLocalX, camLocalY, camLocalZ,
						profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
						0.72f * slipAlpha, 0.08f * slipAlpha, 0.82f, 0.42f);
			}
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

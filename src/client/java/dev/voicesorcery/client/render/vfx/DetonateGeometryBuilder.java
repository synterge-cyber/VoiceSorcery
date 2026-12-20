package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Volumetric 3D Detonate blast geometry driven by the resolved detonate radius
 * (including the preserved 6-block size-0 rule) and weight scale. Instead of a
 * single uniform sphere, the blast is built as a layered billowing fireball:
 * <ol>
 *   <li>A thin, fast, highly transparent irregular shock envelope that erodes
 *       away early,
 *   <li>An irregular noise-deformed main fireball body, center-opaque and
 *       silhouette-transparent, expanding from {@code 0.15R} to {@code 1.0R}
 *       with noise dissolve across the second half,
 *   <li>FULL detail adds staggered offset billow lobes (fewer in REDUCED) that
 *       drift slightly upward to break the circular silhouette, plus a brief
 *       center core-flash with radial burst accents,
 *   <li>non-additive vortex/rend keeps only a small deformed dark translucent
 *       inner core on the core consumer while the outer shells stay additive.
 * </ol>
 *
 * <p>Near-camera alpha attenuation ({@code clamp((dist - 0.55) / 1.0, 0, 1)})
 * is applied to shell/flash geometry so standing on or inside the expanding
 * blast never white-blinds the player.
 */
public final class DetonateGeometryBuilder {
	static final float DEFAULT_RADIUS = 6.0f;
	static final float DOMAIN_START_SCALE = 0.15f;
	static final float DISSOLVE_START = 0.45f;
	static final float DISSOLVE_SPAN = 0.55f;
	static final float NEAR_CAMERA_START = 0.55f;
	static final float NEAR_CAMERA_SPAN = 1.0f;
	static final float HOOP_ALPHA = 0.96f;
	static final float CORE_FLASH_ALPHA = 0.97f;

	/** Layered billowing-fireball opacity, tuned roughly 50% transparent. */
	static final float FIREBALL_ALPHA = 0.32f;
	static final float LOBE_ALPHA = 0.20f;
	static final float SHOCK_ENVELOPE_ALPHA = 0.11f;
	static final float INNER_CORE_ALPHA = 0.17f;

	static final float FIREBALL_VIEW_EDGE_FADE = 1.55f;
	static final float LOBE_VIEW_EDGE_FADE = 1.40f;
	static final float SHOCK_VIEW_EDGE_FADE = 1.85f;
	static final float INNER_CORE_VIEW_EDGE_FADE = 1.35f;

	static final float MAIN_BODY_SCALE = 0.68f;
	static final float MAIN_BODY_GROW = 0.05f;
	static final float MAIN_NOISE_BASE = 0.22f;
	static final float MAIN_NOISE_GROW = 0.14f;
	static final float MAIN_VERTICAL_STRETCH = 1.16f;
	static final float LOBE_CENTER_BASE = 0.16f;
	static final float LOBE_CENTER_GROW = 0.18f;
	static final float LOBE_NOISE_BASE = 0.20f;
	static final float LOBE_NOISE_GROW = 0.12f;

	/** Asymmetric lobe directions around the main body (local X, Y-up, Z). */
	private static final double[][] LOBE_DIRECTIONS = {
			{ 0.60, 0.36, 0.28 },
			{ -0.52, 0.42, 0.42 },
			{ 0.30, 0.58, -0.44 },
			{ -0.34, -0.26, 0.62 }
	};
	private static final float[] LOBE_SIZES = { 0.40f, 0.37f, 0.38f, 0.34f };
	private static final float[] LOBE_DELAYS = { 0.00f, 0.04f, 0.07f, 0.03f };
	private static final float[] LOBE_STRETCH = { 1.12f, 1.10f, 1.24f, 0.96f };

	private DetonateGeometryBuilder() {
	}

	/** Resolved detonate radius; zero falls back to the 6-block size-0 rule. */
	static float resolvedRadius(double rawRadius) {
		if (!Double.isFinite(rawRadius) || rawRadius <= 0.0) {
			return DEFAULT_RADIUS;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, rawRadius);
	}

	static float expansionScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return DOMAIN_START_SCALE + (1.0f - DOMAIN_START_SCALE) * easeOutCubic(t);
	}

	static float shockwaveRadius(double rawRadius, float progress) {
		return resolvedRadius(rawRadius) * expansionScale(progress);
	}

	static float dissolveAt(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= DISSOLVE_START) {
			return 0.0f;
		}
		return SpellGeometryUtil.smoothstep((t - DISSOLVE_START) / DISSOLVE_SPAN);
	}

	/** Regular billowing radius for the main fireball body. */
	static float mainBodyRadius(float shockRadius, float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return shockRadius * (MAIN_BODY_SCALE + MAIN_BODY_GROW * easeOutCubic(t));
	}

	/** Radial deformation amplitude for the main fireball body (grows as it billows). */
	static float billowAmplitude(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return MAIN_NOISE_BASE + MAIN_NOISE_GROW * easeOutCubic(t);
	}

	/** Radial deformation amplitude for offset billow lobes. */
	static float lobeAmplitude(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return LOBE_NOISE_BASE + LOBE_NOISE_GROW * easeOutCubic(t);
	}

	/** Thin shock envelope opacity; erodes away early in the blast. */
	static float shockEnvelopeAlpha(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return SHOCK_ENVELOPE_ALPHA
				* (1.0f - SpellGeometryUtil.smoothstep((t - 0.20f) / 0.42f));
	}

	static int lobeCount(VfxDetail detail) {
		if (detail == VfxDetail.FULL) {
			return LOBE_DIRECTIONS.length;
		}
		return detail == VfxDetail.REDUCED ? 2 : 0;
	}

	private static int lobeIndex(VfxDetail detail, int slot) {
		if (detail == VfxDetail.REDUCED) {
			return slot == 0 ? 0 : 3;
		}
		return slot;
	}

	static float hoopBandWidth(double rawRadius, float weightScale) {
		float radius = resolvedRadius(rawRadius);
		return clamp(0.06f + radius * 0.012f, 0.06f, 0.60f) * clampWeight(weightScale);
	}

	static float nearCameraAlpha(double distToCam) {
		return SpellGeometryUtil.clamp01((float) ((distToCam - NEAR_CAMERA_START) / NEAR_CAMERA_SPAN));
	}

	/** Attenuates the shell smoothly when the camera is on or inside it. */
	static float shellCameraFade(double camDistToCenter, float shellRadius) {
		float denominator = Math.max(1.0f, shellRadius);
		return SpellGeometryUtil.clamp01((float) ((camDistToCenter - NEAR_CAMERA_START) / denominator));
	}

	public static void buildDetonate(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			float groundLocalY, VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		EffectVfxProfile profile = item.profile();
		float ws = item.weightScale();
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = item.ageSeconds();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float baseRadius = resolvedRadius(item.radius());
		float radius = shockwaveRadius(item.radius(), t);
		float grow = easeOutCubic(t);
		float dissolve = dissolveAt(t);
		float expansionFade = 1.0f - SpellGeometryUtil.smoothstep((t - 0.72f) / 0.28f);
		double camDistCenter = Math.sqrt(camLocalX * camLocalX + camLocalY * camLocalY
				+ camLocalZ * camLocalZ);
		float insideFade = shellCameraFade(camDistCenter, radius);
		float seedBase = (float) (item.visualId() * 0.173) + 0.37f;
		double[] right = { 1.0, 0.0, 0.0 };
		double[] up = { 0.0, 0.0, 1.0 };
		double[] forward = { 0.0, 1.0, 0.0 };
		int mainSides = blobSides(baseRadius, detail, false);
		int mainRings = blobRings(detail, mainSides);

		// ---------- Fast, thin irregular shock envelope ----------
		float envelopeAlpha = shockEnvelopeAlpha(t) * insideFade;
		if (envelopeAlpha > 0.002f && radius > 0.03f) {
			float envelopeRadius = radius * (1.0f + 0.03f * t);
			float envelopeDissolve = Math.max(dissolve,
					SpellGeometryUtil.smoothstep((t - 0.22f) / 0.50f) * 0.72f);
			SpellFxMeshUtil.emitDeformedSphere(shellVc, pose,
					0.0, 0.03f * radius * grow, 0.0, right, up, forward,
					envelopeRadius, 0.10f + 0.06f * grow,
					ageSec * 1.1f + 0.4f, seedBase + 4.7f, 1.04f,
					mainSides, mainRings,
					envelopeAlpha, envelopeDissolve, profile, shaderMode, scrollU, scrollV,
					emissive, SpellGeometryUtil.SURFACE_STANDARD,
					camLocalX, camLocalY, camLocalZ,
					NEAR_CAMERA_START, NEAR_CAMERA_SPAN, SHOCK_VIEW_EDGE_FADE);
		}

		// ---------- Billowing main fireball body ----------
		float fireballAlpha = FIREBALL_ALPHA * expansionFade * insideFade;
		if (fireballAlpha > 0.002f && radius > 0.03f) {
			float mainRadius = mainBodyRadius(radius, t);
			SpellFxMeshUtil.emitDeformedSphere(shellVc, pose,
					0.0, 0.07f * radius * grow, 0.0, right, up, forward,
					mainRadius, billowAmplitude(t),
					ageSec * 1.35f + t * 1.6f, seedBase, MAIN_VERTICAL_STRETCH,
					mainSides, mainRings,
					fireballAlpha, dissolve, profile, shaderMode, scrollU, scrollV,
					emissive, SpellGeometryUtil.SURFACE_STANDARD,
					camLocalX, camLocalY, camLocalZ,
					NEAR_CAMERA_START, NEAR_CAMERA_SPAN, FIREBALL_VIEW_EDGE_FADE);
		}

		// ---------- Staggered offset billow lobes ----------
		int lobes = lobeCount(detail);
		float lobeAlpha = LOBE_ALPHA * expansionFade * insideFade;
		if (lobes > 0 && lobeAlpha > 0.002f && radius > 0.03f) {
			int lobeSides = blobSides(baseRadius, detail, true);
			int lobeRings = blobRings(detail, lobeSides);
			for (int slot = 0; slot < lobes; slot++) {
				int idx = lobeIndex(detail, slot);
				double[] rawDir = LOBE_DIRECTIONS[idx];
				double dirLen = Math.sqrt(rawDir[0] * rawDir[0] + rawDir[1] * rawDir[1]
						+ rawDir[2] * rawDir[2]);
				if (dirLen < 1.0E-5) {
					dirLen = 1.0;
				}
				double dirX = rawDir[0] / dirLen;
				double dirY = rawDir[1] / dirLen;
				double dirZ = rawDir[2] / dirLen;
				float delay = LOBE_DELAYS[idx];
				float localT = SpellGeometryUtil.clamp01((t - delay)
						/ Math.max(0.001f, 1.0f - delay));
				float lobeGrow = easeOutCubic(localT);
				float lobeRadius = radius * LOBE_SIZES[idx]
						* (0.55f + 0.45f * lobeGrow);
				float offset = radius * (LOBE_CENTER_BASE + LOBE_CENTER_GROW * lobeGrow);
				float driftY = 0.10f * radius * grow;
				double cx = dirX * offset;
				double cy = dirY * offset + driftY;
				double cz = dirZ * offset;
				float noiseTime = ageSec * (1.2f + 0.12f * idx) + t * 2.0f + idx * 0.9f;
				float seed = seedBase + idx * 2.41f + 0.9f;
				SpellFxMeshUtil.emitDeformedSphere(shellVc, pose,
						cx, cy, cz, right, up, forward,
						lobeRadius, lobeAmplitude(localT), noiseTime, seed,
						LOBE_STRETCH[idx], lobeSides, lobeRings,
						lobeAlpha, dissolve, profile, shaderMode, scrollU, scrollV,
						emissive, SpellGeometryUtil.SURFACE_STANDARD,
						camLocalX, camLocalY, camLocalZ,
						NEAR_CAMERA_START, NEAR_CAMERA_SPAN, LOBE_VIEW_EDGE_FADE);
			}
		}

		// ---------- Brief deformed dark inner core (non-additive Effects only) ----------
		if (!profile.additive() && core != null) {
			float innerAlpha = INNER_CORE_ALPHA
					* (1.0f - SpellGeometryUtil.smoothstep(t / 0.55f)) * insideFade;
			if (innerAlpha > 0.002f && radius > 0.03f) {
				float innerRadius = radius * (0.44f + 0.04f * grow);
				int coreSides = Math.min(mainSides, 28);
				int coreRings = Math.min(mainRings, 14);
				SpellFxMeshUtil.emitDeformedSphere(core, pose,
						0.0, 0.04f * radius * grow, 0.0, right, up, forward,
						innerRadius, 0.22f + 0.06f * grow,
						ageSec * 0.9f + t * 1.2f, seedBase + 8.3f, 1.08f,
						coreSides, coreRings,
						innerAlpha, 0.20f * t, profile, shaderMode, scrollU, scrollV,
						emissive, SpellGeometryUtil.SURFACE_CORE,
						camLocalX, camLocalY, camLocalZ,
						NEAR_CAMERA_START, NEAR_CAMERA_SPAN, INNER_CORE_VIEW_EDGE_FADE);
			}
		}

		// ---------- Center core flash & radial bursts (FULL) ----------
		if (detail == VfxDetail.FULL) {
			float flashFade = CORE_FLASH_ALPHA
					* (1.0f - SpellGeometryUtil.smoothstep(t / 0.30f)) * insideFade;
			if (flashFade > 0.002f) {
				float flashRadius = clamp(0.22f + baseRadius * 0.035f, 0.22f, 1.80f) * ws;
				SpellFxMeshUtil.emitSphere(shellVc, pose, 0.0, 0.0, 0.0,
						right, up, forward, flashRadius,
						flashFade, 0.0f, profile, shaderMode, scrollU, scrollV,
						emissive, SpellGeometryUtil.SURFACE_GLOW_CORE,
						camLocalX, camLocalY, camLocalZ,
						NEAR_CAMERA_START, NEAR_CAMERA_SPAN);
				SpellFxMeshUtil.emitSphere(shellVc, pose, 0.0, 0.0, 0.0,
						right, up, forward, flashRadius * 1.85f,
						0.44f * flashFade, 0.0f, profile, shaderMode, scrollU, scrollV,
						emissive, SpellGeometryUtil.SURFACE_SLEEVE,
						camLocalX, camLocalY, camLocalZ,
						NEAR_CAMERA_START, NEAR_CAMERA_SPAN);
				// Crisp additive radial burst accents.
				double[] camBasis = SpellGeometryUtil.orthonormalBasis(camLocalX, camLocalY, camLocalZ);
				double crx = camBasis[3];
				double cry = camBasis[4];
				double crz = camBasis[5];
				double cux = camBasis[6];
				double cuy = camBasis[7];
				double cuz = camBasis[8];
				float rayLength = clamp(baseRadius * (0.50f + 0.35f * t), 0.55f, 8.0f);
				float rayWidth = Math.max(0.025f, flashRadius * 0.36f);
				for (int ray = 0; ray < 4; ray++) {
					double sx = ray == 0 ? 1.0 : ray == 1 ? -1.0 : 0.0;
					double sy = ray == 2 ? 1.0 : ray == 3 ? -1.0 : 0.0;
					double ex = (crx * sx + cux * sy) * rayLength;
					double ey = (cry * sx + cuy * sy) * rayLength;
					double ez = (crz * sx + cuz * sy) * rayLength;
					double[] px = { 0.0, ex };
					double[] py = { 0.0, ey };
					double[] pz = { 0.0, ez };
					SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, px, py, pz, 2,
							rayWidth, 0.005f, camLocalX, camLocalY, camLocalZ,
							profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
							0.72f * flashFade, 0.0f, 0.65f, 0.40f);
				}
			}
		}
	}

	private static int blobSides(float baseRadius, VfxDetail detail, boolean secondary) {
		if (detail == VfxDetail.REDUCED) {
			return secondary ? 14 : (baseRadius >= 8.0f ? 20 : 16);
		}
		if (secondary) {
			return baseRadius >= 8.0f ? 22 : 16;
		}
		return baseRadius >= 8.0f ? 36 : baseRadius >= 4.0f ? 28 : 20;
	}

	private static int blobRings(VfxDetail detail, int sides) {
		return Math.max(4, sides / 2);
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

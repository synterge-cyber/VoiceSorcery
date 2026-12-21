package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Hybrid Aura support: sublinear/capped shard mesh scaling for
 * {@code aura_shards}, a separate extent-driven radial orbit offset applied to
 * the shard bones, and full-extent procedural ground energy/pulse rings.
 */
public final class AuraGeometryBuilder {
	static final float DEFAULT_EXTENT = 3.0f;
	public static final float MODEL_CENTER_Y = 1.0f;
	static final float NATIVE_ORBIT_RADIUS = 15.0f / 16.0f;
	static final float GROUND_RING_Y = 0.07f;

	private AuraGeometryBuilder() {
	}

	static float resolvedExtent(double rawExtent) {
		if (!Double.isFinite(rawExtent) || rawExtent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, rawExtent);
	}

	/** {@code clamp(0.75 + 0.15 * sqrt(extent), 0.75, 2.0) * clamp(weightScale, 0.75, 1.5)}. */
	public static float shardScale(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		float base = clamp(0.75f + 0.15f * (float) Math.sqrt(extent), 0.75f, 2.0f);
		return base * clampWeight(weightScale, 0.75f, 1.5f);
	}

	/**
	 * Readable shard-ring orbit envelope driven by extent; the procedural ground
	 * ring is what marks the full resolved extent beyond this envelope.
	 */
	public static float orbitRadius(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		float base = clamp(1.0f + 0.16f * (float) Math.sqrt(extent), 1.0f, 2.6f);
		float weight = clampWeight(weightScale, 0.75f, 1.5f);
		return base * (0.92f + 0.08f * weight);
	}

	/**
	 * Extra radial bone translation (in model-space blocks before mesh scale)
	 * needed on {@code shard_1_body..4_body} so the orbit follows the extent
	 * envelope without inflating the individual shard mesh. Zero when the
	 * shard scale already reaches the target orbit.
	 */
	public static float orbitBoneOffset(double rawExtent, float weightScale) {
		float scale = shardScale(rawExtent, weightScale);
		float target = orbitRadius(rawExtent, weightScale);
		float nativeOrbit = NATIVE_ORBIT_RADIUS * scale;
		float extraWorld = Math.max(0.0f, target - nativeOrbit);
		return extraWorld / Math.max(0.01f, scale);
	}

	public static float ringBandWidth(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		return clamp(0.05f + extent * 0.011f, 0.05f, 0.30f)
				* clampWeight(weightScale, 0.75f, 1.5f);
	}

	/** Subtle breathing procedural ground ring spanning the full resolved extent. */
	public static void buildGroundRing(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, float groundLocalY, boolean shaderMode,
			float scrollU, float scrollV, double camLocalX, double camLocalY,
			double camLocalZ, VfxDetail detail, boolean irisActive) {
		if (shellVc == null || pose == null || item == null || detail == VfxDetail.OFF) {
			return;
		}
		float endingFade = item.ending()
				? 1.0f - SpellGeometryUtil.smoothstep(item.progress()) : 1.0f;
		if (endingFade <= 0.002f) {
			return;
		}
		int sides = detail == VfxDetail.REDUCED ? 28 : 56;
		if (sides < 3) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float extent = resolvedExtent(item.radius());
		float ws = item.weightScale();
		float band = ringBandWidth(item.radius(), ws);
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		float y = groundLocalY + GROUND_RING_Y;
		float breath = 0.82f + 0.18f * (float) Math.sin(item.ageSeconds() * 2.2 + extent * 0.15);
		float alpha = 0.58f * SpellGeometryUtil.clamp01(breath) * endingFade;
		float spin = item.visualId() * 0.11f + item.ageSeconds() * 0.20f;
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, y, 0.0f, horizontal,
				Math.max(0.02f, extent - band), extent + band,
				Math.max(0.022f, band * 0.50f), sides, spin, alpha, 0.0f,
				profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
		if (detail == VfxDetail.FULL) {
			float inner = Math.max(0.25f, extent * 0.78f);
			float innerBand = Math.max(0.02f, band * 0.50f);
			SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, y + 0.012f, 0.0f, horizontal,
					Math.max(0.02f, inner - innerBand), inner + innerBand,
					Math.max(0.018f, innerBand * 0.40f), Math.max(18, sides / 2),
					-spin * 1.35f, alpha * 0.36f, 0.0f, profile, shaderMode,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		}
		// Three rotating arc markers make the ring rotation readable at large extents.
		int markers = detail == VfxDetail.REDUCED ? 2 : 3;
		float markerBand = Math.max(0.04f, band * 1.15f);
		float markerAlpha = alpha * 1.15f;
		for (int i = 0; i < markers; i++) {
			double start = spin * 1.6 + i * (Math.PI * 2.0 / markers);
			SpellFxMeshUtil.emitFeatheredArcRing(shellVc, pose, 0.0f, y + 0.022f, 0.0f, horizontal,
					Math.max(0.02f, extent - markerBand), extent + markerBand,
					Math.max(0.02f, markerBand * 0.42f), start, 0.44, Math.max(4, sides / 12),
					markerAlpha, 0.0f, profile, shaderMode, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}
	}

	/** Expanding outward pulse ring emitted on Aura PULSE/IMPACT events. */
	public static void buildPulseRing(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, float groundLocalY, boolean shaderMode,
			float scrollU, float scrollV, double camLocalX, double camLocalY,
			double camLocalZ, VfxDetail detail, boolean irisActive) {
		if (shellVc == null || pose == null || item == null || detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float extent = resolvedExtent(item.radius());
		float ws = item.weightScale();
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ringR = extent * (0.12f + 0.88f * easeOutCubic(t));
		float band = ringBandWidth(item.radius(), ws) * (0.85f + 0.85f * t);
		float alpha = 0.86f * (1.0f - SpellGeometryUtil.smoothstep(t));
		if (alpha <= 0.002f || ringR <= 0.02f) {
			return;
		}
		int sides = detail == VfxDetail.REDUCED ? 24 : 48;
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		float y = groundLocalY + GROUND_RING_Y + 0.03f;
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, y, 0.0f, horizontal,
				Math.max(0.015f, ringR - band), ringR + band,
				Math.max(0.022f, band * 0.48f), sides,
				item.visualId() * 0.43f + t * 1.2f, alpha, 0.10f * t,
				profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
	}

	private static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	private static float clampWeight(float weightScale, float min, float max) {
		return clamp(Float.isFinite(weightScale) ? weightScale : 1.0f, min, max);
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}

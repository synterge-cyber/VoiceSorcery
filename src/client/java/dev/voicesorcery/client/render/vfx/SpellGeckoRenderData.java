package dev.voicesorcery.client.render.vfx;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

import org.joml.Quaternionf;

/**
 * Immutable per-frame GeckoLib render payload attached to {@code GeoRenderState}
 * for the base model, emissive highlight layer and transform pipeline.
 */
record SpellGeckoRenderData(
		String modelId,
		EffectVfxProfile profile,
		String mutation,
		VfxDetail detail,
		boolean irisActive,
		boolean captureOnly,
		boolean ending,
		float ageSeconds,
		float triggerAgeSeconds,
		float alpha,
		float modelScale,
		float yawRadians,
		float pitchRadians,
		float offsetY,
		float offsetZ,
		boolean pivotCenterY,
		Quaternionf rotation,
		float orbitOffsetBlocks
) {
	SpellGeckoRenderData {
		modelId = modelId == null ? "" : modelId;
		profile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		mutation = mutation == null ? "" : mutation;
		detail = detail == null ? VfxDetail.FULL : detail;
		ageSeconds = Float.isFinite(ageSeconds) ? Math.max(0.0f, ageSeconds) : 0.0f;
		triggerAgeSeconds = Float.isFinite(triggerAgeSeconds) ? triggerAgeSeconds : -1.0f;
		alpha = Float.isFinite(alpha) ? SpellGeometryUtil.clamp01(alpha) : 1.0f;
		modelScale = Float.isFinite(modelScale) && modelScale > 0.0f ? modelScale : 1.0f;
		yawRadians = Float.isFinite(yawRadians) ? yawRadians : 0.0f;
		pitchRadians = Float.isFinite(pitchRadians) ? pitchRadians : 0.0f;
		offsetY = Float.isFinite(offsetY) ? offsetY : 0.0f;
		offsetZ = Float.isFinite(offsetZ) ? offsetZ : 0.0f;
		orbitOffsetBlocks = Float.isFinite(orbitOffsetBlocks) ? Math.max(0.0f, orbitOffsetBlocks) : 0.0f;
		if (rotation == null) {
			rotation = new Quaternionf();
		} else {
			rotation = new Quaternionf(rotation);
			if (!Float.isFinite(rotation.x) || !Float.isFinite(rotation.y)
					|| !Float.isFinite(rotation.z) || !Float.isFinite(rotation.w)) {
				rotation = new Quaternionf();
			} else if (rotation.x == 0.0f && rotation.y == 0.0f && rotation.z == 0.0f && rotation.w == 0.0f) {
				rotation = new Quaternionf();
			} else {
				rotation.normalize();
			}
		}
	}

	static SpellGeckoRenderData empty(String modelId) {
		return new SpellGeckoRenderData(modelId, EffectVfxRegistry.FALLBACK, "", VfxDetail.FULL,
				false, false, false, 0.0f, -1.0f, 1.0f, 1.0f, 0.0f, 0.0f, 0.0f, 0.0f, false,
				new Quaternionf(), 0.0f);
	}
}

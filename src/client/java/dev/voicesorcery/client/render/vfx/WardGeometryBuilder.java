package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Hybrid Ward support: sublinear/capped mesh scaling for {@code ward_plate},
 * horizontal yaw + gentle pitch alignment of local {@code +Z} along the
 * outward direction, first-person near-camera alpha/offset care, and the
 * additive block-recoil ripple ring.
 */
public final class WardGeometryBuilder {
	static final float DEFAULT_EXTENT = 2.0f;
	static final float MODEL_CENTER_Y = 1.0f;
	static final float FORWARD_OFFSET = 0.55f;
	static final float NEAR_ALPHA_FLOOR = 0.35f;
	static final float NEAR_DISTANCE_START = 0.45f;
	static final float NEAR_DISTANCE_SPAN = 1.15f;
	static final float NEAR_DROP_MAX = 0.62f;
	static final float NEAR_PUSH_MAX = 0.12f;
	static final float GENTLE_PITCH_LIMIT = 0.38f;
	static final float RIPPLE_BASE_RADIUS = 0.65f;
	static final float RIPPLE_EXPAND_SPAN = 0.85f;

	private WardGeometryBuilder() {
	}

	static float resolvedExtent(double rawExtent) {
		if (!Double.isFinite(rawExtent) || rawExtent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, rawExtent);
	}

	/** {@code clamp(0.8 + 0.35 * sqrt(extent), 0.8, 3.0) * clamp(weightScale, 0.75, 1.35)}. */
	public static float modelScale(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		float base = clamp(0.8f + 0.35f * (float) Math.sqrt(extent), 0.8f, 3.0f);
		return base * clampWeight(weightScale, 0.75f, 1.35f);
	}

	/** Horizontal yaw so local +Z points along the normalized (dx, dz) direction. */
	public static float yawRadians(double dx, double dy, double dz) {
		if (!Double.isFinite(dx) || !Double.isFinite(dz)
				|| (Math.abs(dx) < 1.0E-8 && Math.abs(dz) < 1.0E-8)) {
			return 0.0f;
		}
		return (float) Math.atan2(dx, dz);
	}

	/** Gentle pitch follow (clamped to roughly +/-22 degrees) for local +Z. */
	public static float pitchRadians(double dx, double dy, double dz) {
		if (!Double.isFinite(dy)) {
			return 0.0f;
		}
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (!Double.isFinite(length) || length < 1.0E-8) {
			return 0.0f;
		}
		float pitch = (float) -Math.asin(clamp((float) (dy / length), -1.0f, 1.0f));
		return clamp(pitch, -GENTLE_PITCH_LIMIT, GENTLE_PITCH_LIMIT);
	}

	/** Gentle first-person alpha attenuation when the camera is near the ward. */
	public static float nearCameraAlpha(double distance) {
		float t = SpellGeometryUtil.clamp01((float) ((distance - NEAR_DISTANCE_START)
				/ NEAR_DISTANCE_SPAN));
		return NEAR_ALPHA_FLOOR + (1.0f - NEAR_ALPHA_FLOOR) * SpellGeometryUtil.smoothstep(t);
	}

	/** First-person downward drop so the shield frames the lower view, not the crosshair. */
	public static float nearCameraDrop(double distance) {
		return NEAR_DROP_MAX * nearProximity(distance);
	}

	/** Small outward push for extra separation when viewed in first person. */
	public static float nearCameraPush(double distance) {
		return NEAR_PUSH_MAX * nearProximity(distance);
	}

	static float forwardOffset() {
		return FORWARD_OFFSET;
	}

	static float rippleRadius(double rawExtent, float weightScale, float progress) {
		float scale = modelScale(rawExtent, weightScale);
		float t = SpellGeometryUtil.clamp01(progress);
		float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
		return scale * (RIPPLE_BASE_RADIUS + RIPPLE_EXPAND_SPAN * ease);
	}

	static float rippleAlpha(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return 0.88f * (1.0f - SpellGeometryUtil.smoothstep(t));
	}

	private static float nearProximity(double distance) {
		float t = SpellGeometryUtil.clamp01((float) ((distance - NEAR_DISTANCE_START)
				/ (NEAR_DISTANCE_SPAN + 0.20f)));
		return 1.0f - SpellGeometryUtil.smoothstep(t);
	}

	/** Brief additive block-recoil ripple ring in the Ward plate plane. */
	public static void buildImpactRipple(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail,
			boolean irisActive) {
		if (shellVc == null || pose == null || item == null || detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float t = SpellGeometryUtil.clamp01(item.progress());
		float alpha = rippleAlpha(t);
		if (alpha <= 0.002f) {
			return;
		}
		double dx = item.dx();
		double dy = item.dy();
		double dz = item.dz();
		if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 1.0E-8) {
			dx = 0.0;
			dy = 0.0;
			dz = 1.0;
		}
		double[] basis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		double[] dir = normalizedDirection(dx, dy, dz);
		double baseCx = dir[0] * FORWARD_OFFSET;
		double baseCy = MODEL_CENTER_Y + dir[1] * FORWARD_OFFSET;
		double baseCz = dir[2] * FORWARD_OFFSET;
		double camDx = camLocalX - baseCx;
		double camDy = camLocalY - baseCy;
		double camDz = camLocalZ - baseCz;
		double cameraDistance = Math.sqrt(camDx * camDx + camDy * camDy + camDz * camDz);
		float nearDrop = nearCameraDrop(cameraDistance);
		float nearPush = nearCameraPush(cameraDistance);
		alpha *= nearCameraAlpha(cameraDistance);
		if (alpha <= 0.002f) {
			return;
		}
		double shoulder = FORWARD_OFFSET + nearPush;
		float cx = (float) (dir[0] * shoulder);
		float cy = (float) (MODEL_CENTER_Y - nearDrop + dir[1] * shoulder);
		float cz = (float) (dir[2] * shoulder);
		float scale = modelScale(item.radius(), item.weightScale());
		float ringR = rippleRadius(item.radius(), item.weightScale(), t);
		float band = clamp(0.09f * scale * (0.85f + 0.65f * t), 0.05f, 0.55f);
		int sides = detail == VfxDetail.REDUCED ? 20 : 40;
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose,
				cx, cy, cz, basis,
				Math.max(0.02f, ringR - band), ringR + band,
				Math.max(0.025f, band * 0.42f), sides,
				item.visualId() * 0.37f + t * 1.1f, alpha, 0.14f * t,
				profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
	}

	private static double[] normalizedDirection(double dx, double dy, double dz) {
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (!Double.isFinite(length) || length < 1.0E-8) {
			return new double[]{ 0.0, 0.0, 1.0 };
		}
		return new double[]{ dx / length, dy / length, dz / length };
	}

	private static float clampWeight(float weightScale, float min, float max) {
		return clamp(Float.isFinite(weightScale) ? weightScale : 1.0f, min, max);
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}

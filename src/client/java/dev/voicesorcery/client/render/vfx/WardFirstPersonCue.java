package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

/**
 * Compact first-person Ward presentation for the casting player. Instead of
 * placing the full world-space {@code ward_plate} in front of the camera, this
 * emits a subtle effect-tinted arc near the lower edge of the view that follows
 * the camera orientation and pulses briefly on PULSE/IMPACT triggers.
 *
 * <p>All geometry is expressed in camera-local space using the camera basis
 * {@code [fx,fy,fz, rx,ry,rz, ux,uy,uz]} (forward/right/up), at a fixed short
 * radius in front of the eye. The arc sits well below the crosshair and is only
 * emitted for the live view (never into the bloom capture pass).
 */
public final class WardFirstPersonCue {
	/** Distance from the eye in blocks; well outside the near plane. */
	public static final float CUE_RADIUS = 0.85f;
	/** Centre of the arc, measured below the horizontal view direction (radians). */
	public static final float CENTER_ELEVATION_RADIANS = -0.56f;
	/** Half of the horizontal angular span of the arc (radians, ~45 degrees). */
	public static final float HALF_SPAN_RADIANS = 0.78f;
	/** Half-thickness of the base arc band in elevation radians. */
	public static final float BASE_HALF_THICKNESS_RADIANS = 0.030f;
	/** Extra thickness during a block-recoil flash (FULL detail). */
	public static final float FLASH_HALF_THICKNESS_RADIANS = 0.020f;
	/** Duration of the trigger flash in seconds. */
	public static final float FLASH_DURATION_SECONDS = 0.50f;
	public static final float BASE_ALPHA_FULL = 0.32f;
	public static final float BASE_ALPHA_REDUCED = 0.24f;
	public static final float FLASH_ALPHA = 0.42f;

	private WardFirstPersonCue() {
	}

	/** Base arc opacity by detail tier and cast weight. OFF emits nothing. */
	public static float baseAlpha(VfxDetail detail, float weightScale) {
		if (detail == null || detail == VfxDetail.OFF) {
			return 0.0f;
		}
		float weight = Float.isFinite(weightScale)
				? Math.max(0.80f, Math.min(1.25f, weightScale)) : 1.0f;
		float base = detail == VfxDetail.REDUCED ? BASE_ALPHA_REDUCED : BASE_ALPHA_FULL;
		return base * weight;
	}

	/** Short trigger pulse strength in [0, 1]; only FULL detail flashes. */
	public static float flashStrength(float triggerAgeSeconds, VfxDetail detail) {
		if (detail != VfxDetail.FULL || !Float.isFinite(triggerAgeSeconds)
				|| triggerAgeSeconds < 0.0f || triggerAgeSeconds >= FLASH_DURATION_SECONDS) {
			return 0.0f;
		}
		float t = triggerAgeSeconds / FLASH_DURATION_SECONDS;
		float inv = 1.0f - t;
		return inv * inv;
	}

	/** Total arc half-thickness in elevation radians. */
	public static float halfThickness(VfxDetail detail, float flash) {
		if (detail == null || detail == VfxDetail.OFF) {
			return 0.0f;
		}
		float base = BASE_HALF_THICKNESS_RADIANS;
		return detail == VfxDetail.FULL ? base + FLASH_HALF_THICKNESS_RADIANS * flash : base;
	}

	/** End taper so the arc fades softly at both horizontal extremities. */
	public static float endFade(double yaw, float halfSpan) {
		if (!Double.isFinite(yaw) || halfSpan <= 1.0E-5f) {
			return 0.0f;
		}
		float u = SpellGeometryUtil.clamp01(1.0f - (float) (Math.abs(yaw) / halfSpan));
		return SpellGeometryUtil.smoothstep(u);
	}

	/**
	 * Camera-local offset and outward direction for one arc point:
	 * {@code [ox,oy,oz, dx,dy,dz]}. Elevation is negative below the view centre.
	 */
	public static double[] cuePoint(double[] cameraBasis, double yaw, double elevation, float radius) {
		double[] basis = cameraBasis == null ? identityBasis() : cameraBasis;
		double cosE = Math.cos(elevation);
		double sinE = Math.sin(elevation);
		double cosY = Math.cos(yaw);
		double sinY = Math.sin(yaw);
		double dirX = basis[0] * cosE * cosY + basis[3] * cosE * sinY + basis[6] * sinE;
		double dirY = basis[1] * cosE * cosY + basis[4] * cosE * sinY + basis[7] * sinE;
		double dirZ = basis[2] * cosE * cosY + basis[5] * cosE * sinY + basis[8] * sinE;
		double length = Math.sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
		if (length > 1.0E-9) {
			dirX /= length;
			dirY /= length;
			dirZ /= length;
		}
		return new double[]{
				dirX * radius, dirY * radius, dirZ * radius,
				dirX, dirY, dirZ
		};
	}

	static double[] identityBasis() {
		// forward -Z, right +X, up +Y (matches the camera default orientation).
		return new double[]{
				0.0, 0.0, -1.0,
				1.0, 0.0, 0.0,
				0.0, 1.0, 0.0
		};
	}

	/** Emits the lower-edge arc for a self-first-person Ward item. */
	public static void build(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			double[] cameraBasis, boolean shaderMode, float scrollU, float scrollV, VfxDetail detail,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || pose == null || item == null || detail == null || detail == VfxDetail.OFF) {
			return;
		}
		float flash = flashStrength(item.triggerAgeSeconds(), detail);
		float endingFade = item.ending()
				? 1.0f - SpellGeometryUtil.smoothstep(item.progress()) : 1.0f;
		float alpha = SpellGeometryUtil.clamp01(baseAlpha(detail, item.weightScale())
				+ FLASH_ALPHA * flash) * endingFade;
		if (alpha <= 0.002f) {
			return;
		}
		float thickness = halfThickness(detail, flash);
		if (thickness <= 1.0E-4f) {
			return;
		}
		float radius = CUE_RADIUS - 0.025f * flash;
		int sides = detail == VfxDetail.FULL ? 28 : 14;
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float rampU = 0.72f;
		double[] basis = cameraBasis == null ? identityBasis() : cameraBasis;
		// Pose is translated to the Ward anchor (item - camera); the camera itself
		// sits at (camLocalX, camLocalY, camLocalZ) in that local frame, so the arc
		// is emitted in camera-local space around the eye at the fixed cue radius.
		for (int i = 0; i < sides; i++) {
			double yaw0 = -HALF_SPAN_RADIANS + (2.0 * HALF_SPAN_RADIANS * i) / sides;
			double yaw1 = -HALF_SPAN_RADIANS + (2.0 * HALF_SPAN_RADIANS * (i + 1)) / sides;
			float u0 = (i / (float) sides) * 2.0f;
			float u1 = ((i + 1) / (float) sides) * 2.0f;
			emitArcVertex(vc, pose, item, basis, camLocalX, camLocalY, camLocalZ,
					yaw0, -thickness, radius, u0, 0.0f,
					alpha * endFade(yaw0, HALF_SPAN_RADIANS), profile, shaderMode,
					scrollU, scrollV, emissive, rampU);
			emitArcVertex(vc, pose, item, basis, camLocalX, camLocalY, camLocalZ,
					yaw0, thickness, radius, u0, 1.0f,
					alpha * endFade(yaw0, HALF_SPAN_RADIANS), profile, shaderMode,
					scrollU, scrollV, emissive, rampU);
			emitArcVertex(vc, pose, item, basis, camLocalX, camLocalY, camLocalZ,
					yaw1, thickness, radius, u1, 1.0f,
					alpha * endFade(yaw1, HALF_SPAN_RADIANS), profile, shaderMode,
					scrollU, scrollV, emissive, rampU);
			emitArcVertex(vc, pose, item, basis, camLocalX, camLocalY, camLocalZ,
					yaw1, -thickness, radius, u1, 0.0f,
					alpha * endFade(yaw1, HALF_SPAN_RADIANS), profile, shaderMode,
					scrollU, scrollV, emissive, rampU);
		}
	}

	private static void emitArcVertex(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			double[] basis, double camLocalX, double camLocalY, double camLocalZ,
			double yaw, double elevationOffset, float radius, float u, float v,
			float alpha, EffectVfxProfile profile, boolean shaderMode,
			float scrollU, float scrollV, float emissive, float rampU) {
		double elevation = CENTER_ELEVATION_RADIANS + elevationOffset;
		double[] point = cuePoint(basis, yaw, elevation, radius);
		float x = (float) (camLocalX + point[0]);
		float y = (float) (camLocalY + point[1]);
		float z = (float) (camLocalZ + point[2]);
		// Face the camera: normal points opposite the outward cue direction.
		float nx = (float) -point[3];
		float ny = (float) -point[4];
		float nz = (float) -point[5];
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, rampU, 0.0f, 0.0f, alpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_RIBBON);
	}
}

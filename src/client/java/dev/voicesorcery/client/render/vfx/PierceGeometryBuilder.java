package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Pierce modifier directional penetration geometry: concentric sharp 3D
 * breakthrough rings perpendicular to the resolved trajectory (like Beam
 * hoops) plus tapered directional lance-streak accents. Non-additive Effects
 * keep only the tiny inner core shard on the translucent core consumer; rings
 * and lance streaks stay additive.
 */
public final class PierceGeometryBuilder {
	static final float DEFAULT_EXTENT = 1.2f;
	static final float[] RING_FACTORS = { 0.34f, 0.62f, 0.90f };
	static final float RING_ALPHA = 0.94f;
	static final float LANCE_ALPHA = 0.82f;
	static final float CORE_ALPHA = 0.88f;
	static final int RING_COUNT = 3;

	private PierceGeometryBuilder() {
	}

	static float resolvedExtent(double extent) {
		if (!Double.isFinite(extent) || extent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, extent);
	}

	static float ringRadius(double resolvedExtent, float weightScale, int ringIndex) {
		float e = resolvedExtent(resolvedExtent);
		float ws = clampWeight(weightScale);
		int index = Math.max(0, Math.min(RING_FACTORS.length - 1, ringIndex));
		return e * RING_FACTORS[index] * (0.86f + 0.14f * ws);
	}

	static float ringBandWidth(double resolvedExtent, float weightScale) {
		float e = resolvedExtent(resolvedExtent);
		float ws = clampWeight(weightScale);
		return clamp(0.045f + 0.035f * (float) Math.sqrt(e), 0.04f, 0.35f) * ws;
	}

	static float lanceLength(double resolvedExtent, float weightScale) {
		float e = resolvedExtent(resolvedExtent);
		float ws = clampWeight(weightScale);
		return clamp(0.90f + 0.42f * (float) Math.sqrt(e), 0.95f, 3.60f) * ws;
	}

	static float lanceHalfWidth(double resolvedExtent, float weightScale) {
		float e = resolvedExtent(resolvedExtent);
		float ws = clampWeight(weightScale);
		return clamp(0.055f + 0.020f * (float) Math.sqrt(e), 0.06f, 0.22f) * ws;
	}

	public static void buildPierce(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		EffectVfxProfile profile = item.profile();
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = item.ageSeconds();
		float fade = SpellGeometryUtil.clamp01(1.0f - SpellGeometryUtil.smoothstep(t));
		float expand = 0.72f + 0.38f * easeOutCubic(t);
		double resolvedExtent = item.radius() > 0.0 ? item.radius()
				: item.length() > 0.0 ? item.length() : 0.0;
		float extent = resolvedExtent(resolvedExtent);
		double[] axisBasis = SpellGeometryUtil.orthonormalBasis(item.dx(), item.dy(), item.dz());
		double[] forward = { axisBasis[0], axisBasis[1], axisBasis[2] };
		double[] right = { axisBasis[3], axisBasis[4], axisBasis[5] };
		double[] up = { axisBasis[6], axisBasis[7], axisBasis[8] };

		// Sharp concentric 3D breakthrough rings perpendicular to trajectory.
		float band = ringBandWidth(resolvedExtent, ws);
		int sides = detail == VfxDetail.REDUCED ? 16 : 28;
		int rings = detail == VfxDetail.REDUCED ? 2 : RING_COUNT;
		for (int ring = 0; ring < rings; ring++) {
			float ringR = ringRadius(resolvedExtent, ws, ring) * expand;
			if (ringR <= 0.01f) {
				continue;
			}
			float halfBand = band * (ring == 0 ? 1.0f : ring == 1 ? 0.80f : 0.62f);
			float innerR = Math.max(0.008f, ringR - halfBand);
			float outerR = ringR + halfBand;
			float spin = ageSec * (0.9f + ring * 0.35f) + item.visualId() * 0.41f
					+ ring * 1.15f;
			float alpha = RING_ALPHA * fade * (1.0f - 0.16f * ring);
			SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, 0.0f, 0.0f,
					axisBasis, innerR, outerR, Math.max(0.02f, halfBand * 0.72f),
					sides, spin, alpha, 0.22f * t, profile, shaderMode,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		}

		// Tapered directional lance-streak accents along the trajectory.
		float lanceLen = lanceLength(resolvedExtent, ws);
		float lanceWidth = lanceHalfWidth(resolvedExtent, ws);
		float forwardLen = lanceLen * 0.68f;
		float backwardLen = lanceLen * 0.36f;
		float lanceAlpha = LANCE_ALPHA * fade;
		int streakCount = detail == VfxDetail.REDUCED ? 1 : 3;
		for (int streak = 0; streak < streakCount; streak++) {
			double offsetSide = streak == 0 ? 0.0 : (streak == 1 ? 1.0 : -1.0);
			double offX = up[0] * offsetSide * lanceWidth * 1.15;
			double offY = up[1] * offsetSide * lanceWidth * 1.15;
			double offZ = up[2] * offsetSide * lanceWidth * 1.15;
			float width = streak == 0 ? lanceWidth : lanceWidth * 0.52f;
			float alpha = streak == 0 ? lanceAlpha : lanceAlpha * 0.48f;
			// Forward taper from penetration point to tip.
			int forwardPoints = detail == VfxDetail.REDUCED ? 2 : 4;
			double[] fx = new double[forwardPoints];
			double[] fy = new double[forwardPoints];
			double[] fz = new double[forwardPoints];
			for (int k = 0; k < forwardPoints; k++) {
				double d = forwardLen * (k / (double) (forwardPoints - 1));
				fx[k] = offX + forward[0] * d;
				fy[k] = offY + forward[1] * d;
				fz[k] = offZ + forward[2] * d;
			}
			SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, fx, fy, fz,
					forwardPoints, width, 0.0f, camLocalX, camLocalY, camLocalZ,
					profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
					alpha, 0.0f, 0.62f, 0.36f);
			// Shorter trailing taper behind the breakthrough point.
			int backwardPoints = detail == VfxDetail.REDUCED ? 2 : 3;
			double[] bx = new double[backwardPoints];
			double[] by = new double[backwardPoints];
			double[] bz = new double[backwardPoints];
			for (int k = 0; k < backwardPoints; k++) {
				double d = backwardLen * (k / (double) (backwardPoints - 1));
				bx[k] = offX - forward[0] * d;
				by[k] = offY - forward[1] * d;
				bz[k] = offZ - forward[2] * d;
			}
			SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, bx, by, bz,
					backwardPoints, width * 0.72f, 0.0f, camLocalX, camLocalY,
					camLocalZ, profile, shaderMode, scrollU, scrollV, emissive, 0.0f,
					alpha * 0.75f, 0.0f, 0.60f, 0.34f);
		}

		// Tiny inner core shard on the core consumer (dark for non-additive).
		float coreR = Math.max(0.03f, lanceWidth * 0.85f) * (0.65f + 0.35f * fade);
		if (coreR > 0.002f && fade > 0.002f) {
			SpellFxMeshUtil.emitSphere(core, pose, 0.0, 0.0, 0.0, right, up, forward,
					coreR, CORE_ALPHA * fade, 0.0f, profile, shaderMode,
					scrollU, scrollV, emissive, SpellGeometryUtil.SURFACE_CORE,
					camLocalX, camLocalY, camLocalZ);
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

package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Split modifier geometry: multiple resolved child projectile branches with
 * effect-driven core orbs, additive Fresnel rims and feathered tapered wakes,
 * plus a brief crisp additive divergence ring/flare at the split point.
 *
 * <p>Child branch geometry stays bounded to the resolved split extent and
 * count; non-additive Effects keep only the inner branch core orbs on the
 * translucent core consumer while branches, wakes and divergence flare stay
 * additive.
 */
public final class SplitGeometryBuilder {
	static final float DEFAULT_SPREAD_DEGREES = 25.0f;
	static final float MAX_SPREAD_DEGREES = 80.0f;
	static final float DEFAULT_BRANCH_LENGTH = 2.0f;
	static final float BRANCH_ORB_BASE = 0.12f;
	static final float BRANCH_ORB_EXTENT_FACTOR = 0.035f;
	static final float BRANCH_ORB_MAX = 0.55f;
	static final float BRANCH_WAKE_WIDTH_FACTOR = 0.60f;
	static final float BRANCH_WAKE_LENGTH_FACTOR = 1.55f;
	static final float BRANCH_CORE_ALPHA = 0.90f;
	static final float BRANCH_SHELL_ALPHA = 0.38f;
	static final float BRANCH_WAKE_ALPHA = 0.80f;
	static final float DIVERGENCE_ALPHA = 0.95f;
	static final float DIVERGENCE_PHASE = 0.35f;
	static final int MAX_BRANCHES = 4;

	private SplitGeometryBuilder() {
	}

	static float branchLength(double resolvedExtent) {
		if (!Double.isFinite(resolvedExtent) || resolvedExtent <= 0.0) {
			return DEFAULT_BRANCH_LENGTH;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, resolvedExtent);
	}

	static float branchOrbRadius(double resolvedExtent, float weightScale) {
		float e = branchLength(resolvedExtent);
		float ws = clampWeight(weightScale);
		return clamp(BRANCH_ORB_BASE + BRANCH_ORB_EXTENT_FACTOR * (float) Math.sqrt(e),
				0.12f, BRANCH_ORB_MAX) * ws;
	}

	static float branchWakeHalfWidth(double resolvedExtent, float weightScale) {
		return branchOrbRadius(resolvedExtent, weightScale) * BRANCH_WAKE_WIDTH_FACTOR;
	}

	static float branchWakeLength(double resolvedExtent) {
		return branchLength(resolvedExtent) * BRANCH_WAKE_LENGTH_FACTOR;
	}

	static float divergenceRingRadius(double resolvedExtent, float weightScale, float progress) {
		float e = branchLength(resolvedExtent);
		float ws = clampWeight(weightScale);
		float base = clamp(e * 0.20f, 0.28f, 2.40f) * ws;
		float t = SpellGeometryUtil.clamp01(progress / DIVERGENCE_PHASE);
		return base * (0.35f + 0.85f * easeOutCubic(t));
	}

	static float divergenceRingThickness(float weightScale) {
		return Math.max(0.04f, 0.075f * clampWeight(weightScale));
	}

	static float divergenceFlareRadius(double resolvedExtent, float weightScale) {
		float e = branchLength(resolvedExtent);
		float ws = clampWeight(weightScale);
		return clamp(0.14f + e * 0.045f, 0.16f, 0.90f) * ws;
	}

	public static void buildBranches(VertexConsumer shellVc, VertexConsumer coreVc,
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
		double[] baseBasis = SpellGeometryUtil.orthonormalBasis(item.dx(), item.dy(), item.dz());
		double bx = baseBasis[0];
		double by = baseBasis[1];
		double bz = baseBasis[2];
		double resolvedExtent = item.length() > 0.0 ? item.length()
				: item.radius() > 0.0 ? item.radius() : 0.0;
		float branchLen = branchLength(resolvedExtent);
		int branches = Math.max(1, Math.min(MAX_BRANCHES, item.count() > 0 ? item.count() : 2));
		double spreadDegrees = item.halfAngle() > 0.0
				? Math.min(MAX_SPREAD_DEGREES, item.halfAngle()) : DEFAULT_SPREAD_DEGREES;
		double spreadRadians = Math.toRadians(spreadDegrees);
		float orbR = branchOrbRadius(resolvedExtent, ws);
		float endFade = 1.0f - 0.30f * SpellGeometryUtil.smoothstep((t - 0.80f) / 0.20f);

		// Brief divergence ring/flare anchored at the split point.
		float flareFade = t >= DIVERGENCE_PHASE ? 0.0f
				: 1.0f - SpellGeometryUtil.smoothstep(t / DIVERGENCE_PHASE);
		if (flareFade > 0.002f) {
			float ringR = divergenceRingRadius(resolvedExtent, ws, t);
			float thickness = divergenceRingThickness(ws);
			float spin = ageSec * 1.4f + item.visualId() * 0.37f;
			SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, 0.0f, 0.0f, baseBasis,
					Math.max(0.02f, ringR - thickness), ringR + thickness,
					thickness * 0.75f, detail == VfxDetail.REDUCED ? 16 : 28,
					spin, DIVERGENCE_ALPHA * flareFade, 0.0f, profile, shaderMode,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
			float flareR = divergenceFlareRadius(resolvedExtent, ws)
					* (0.65f + 0.50f * (1.0f - flareFade));
			SpellFxMeshUtil.emitSphere(shellVc, pose, 0.0, 0.0, 0.0,
					new double[]{ baseBasis[3], baseBasis[4], baseBasis[5] },
					new double[]{ baseBasis[6], baseBasis[7], baseBasis[8] },
					new double[]{ bx, by, bz }, flareR, flareFade,
					0.0f, profile, shaderMode, scrollU, scrollV, emissive,
					SpellGeometryUtil.SURFACE_GLOW_CORE, camLocalX, camLocalY, camLocalZ);
		}

		int wakePoints = detail == VfxDetail.REDUCED ? 6 : 10;
		float maxWake = branchWakeLength(resolvedExtent);
		for (int i = 0; i < branches; i++) {
			double angle = branches == 1 ? 0.0
					: spreadRadians * ((2.0 * i / (branches - 1.0)) - 1.0);
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double dx = bx * cos - bz * sin;
			double dy = by;
			double dz = bx * sin + bz * cos;
			double dirLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (dirLen < 1.0E-8) {
				dx = bx;
				dy = by;
				dz = bz;
				dirLen = 1.0;
			}
			dx /= dirLen;
			dy /= dirLen;
			dz /= dirLen;
			double[] branchBasis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
			double[] right = { branchBasis[3], branchBasis[4], branchBasis[5] };
			double[] up = { branchBasis[6], branchBasis[7], branchBasis[8] };
			double[] forward = { branchBasis[0], branchBasis[1], branchBasis[2] };
			float traveled = branchLen * t;
			double ox = dx * traveled;
			double oy = dy * traveled;
			double oz = dz * traveled;
			float wakeLen = Math.min(maxWake, Math.max(0.0f, traveled + orbR * 0.25f));
			if (wakeLen > 0.025f) {
				double[] px = new double[wakePoints];
				double[] py = new double[wakePoints];
				double[] pz = new double[wakePoints];
				for (int k = 0; k < wakePoints; k++) {
					float f = k / (float) (wakePoints - 1);
					double back = orbR * 0.10 + wakeLen * f;
					px[k] = ox - forward[0] * back;
					py[k] = oy - forward[1] * back;
					pz[k] = oz - forward[2] * back;
				}
				SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, px, py, pz, wakePoints,
						branchWakeHalfWidth(resolvedExtent, ws), 0.012f * ws,
						camLocalX, camLocalY, camLocalZ, profile, shaderMode,
						scrollU, scrollV, emissive, 0.0f,
						BRANCH_WAKE_ALPHA * endFade, 0.0f, 0.60f, 0.34f);
			}
			SpellFxMeshUtil.emitSphere(core, pose, ox, oy, oz, right, up, forward,
					orbR, BRANCH_CORE_ALPHA * endFade, 0.0f, profile, shaderMode,
					scrollU, scrollV, emissive, SpellGeometryUtil.SURFACE_CORE,
					camLocalX, camLocalY, camLocalZ);
			SpellFxMeshUtil.emitSphere(shellVc, pose, ox, oy, oz, right, up, forward,
					orbR * 1.32f, BRANCH_SHELL_ALPHA * endFade, 0.0f, profile,
					shaderMode, scrollU, scrollV, emissive,
					SpellGeometryUtil.SURFACE_SLEEVE, camLocalX, camLocalY, camLocalZ);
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

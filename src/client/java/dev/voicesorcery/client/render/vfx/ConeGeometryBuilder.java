package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Procedural 3D hollow cone/frustum mesh for the Cone Form:
 * <ol>
 *   <li>outer Fresnel shell and inner shell wall with outward/inward radial
 *       normals, wall thickness scaled by {@code weightScale},</li>
 *   <li>near and far rim annuli showing the hollow wall rim,</li>
 *   <li>a bright expanding 3D shockwave lip ring sweeping origin to range,</li>
 *   <li>subtle feathered interior radial energy ribs in FULL detail, and</li>
 *   <li>a compact apex core orb on the core consumer.</li>
 * </ol>
 *
 * <p>The lifecycle uses a smooth sub-tick three-phase curve: Snap-In (rapid
 * forward sweep) -> Peak Sustain -> Noise Dissolve eroding from origin
 * outward. Like Beam, geometry starts at a first-person hand offset and fades
 * alpha near the camera eye so casting Cone never blinds the viewport.
 */
public final class ConeGeometryBuilder {
	static final float MUZZLE_OFFSET_BLOCKS = 0.65f;
	static final float SNAP_IN_END = 0.16f;
	static final float SUSTAIN_END = 0.62f;
	static final float DISSOLVE_SPAN = 0.38f;
	static final float DEFAULT_HALF_ANGLE_DEGREES = 30.0f;
	static final float MAX_HALF_ANGLE_DEGREES = 85.0f;
	static final float SHELL_ALPHA = 0.78f;
	static final float INNER_SHELL_ALPHA = 0.34f;
	static final float RIM_ALPHA = 0.66f;
	static final float LIP_ALPHA = 0.95f;
	static final float RIB_ALPHA = 0.26f;
	static final float CORE_ALPHA = 0.86f;
	static final float WALL_THICKNESS_BASE = 0.06f;
	static final float WALL_THICKNESS_RANGE_FACTOR = 0.035f;
	static final float WALL_THICKNESS_MAX = 0.55f;
	static final float NEAR_CAMERA_START = 0.45f;
	static final float NEAR_CAMERA_SPAN = 1.15f;
	static final int NORTH_RIBS = 4;

	private ConeGeometryBuilder() {
	}

	static float resolvedRange(double range) {
		if (!Double.isFinite(range) || range <= 0.0) {
			return 1.0f;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, range);
	}

	static float resolvedHalfAngle(double halfAngleDegrees) {
		if (!Double.isFinite(halfAngleDegrees) || halfAngleDegrees <= 0.0) {
			return DEFAULT_HALF_ANGLE_DEGREES;
		}
		return (float) Math.max(0.5, Math.min(MAX_HALF_ANGLE_DEGREES, halfAngleDegrees));
	}

	static float apertureRadius(double range, double halfAngleDegrees) {
		float r = resolvedRange(range);
		float angle = resolvedHalfAngle(halfAngleDegrees);
		return r * (float) Math.tan(Math.toRadians(angle));
	}

	static float wallThickness(double range, float weightScale) {
		float r = resolvedRange(range);
		float ws = clampWeight(weightScale);
		float thickness = WALL_THICKNESS_BASE
				+ WALL_THICKNESS_RANGE_FACTOR * (float) Math.sqrt(r);
		return Math.max(0.05f, Math.min(WALL_THICKNESS_MAX, thickness)) * ws;
	}

	static float lipSweepPosition(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < SNAP_IN_END) {
			return easeOutCubic(t / SNAP_IN_END);
		}
		if (t < SUSTAIN_END) {
			return 1.0f;
		}
		float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
		return 1.0f + 0.04f * p;
	}

	static float lifecycleDissolve(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= SUSTAIN_END) {
			return 0.0f;
		}
		return SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
	}

	static float originErosion(float axialFraction, float dissolve) {
		float d = SpellGeometryUtil.clamp01(dissolve);
		if (d <= 0.001f) {
			return 1.0f;
		}
		float axial = SpellGeometryUtil.clamp01(axialFraction);
		return SpellGeometryUtil.smoothstep((axial - d * 1.08f + 0.06f) / 0.22f);
	}

	public static void buildCone(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		EffectVfxProfile profile = item.profile();
		double[] dirBasis = SpellGeometryUtil.orthonormalBasis(item.dx(), item.dy(), item.dz());
		double[] forward = { dirBasis[0], dirBasis[1], dirBasis[2] };
		double[] right = { dirBasis[3], dirBasis[4], dirBasis[5] };
		double[] up = { dirBasis[6], dirBasis[7], dirBasis[8] };
		float range = resolvedRange(item.radius() > 0.0 ? item.radius() : item.length());
		float halfAngleDegrees = resolvedHalfAngle(item.halfAngle());
		float tanHalf = (float) Math.tan(Math.toRadians(halfAngleDegrees));
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnel = SpellGeometryUtil.fresnelNorm(profile);
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = item.ageSeconds();
		float dissolve = lifecycleDissolve(t);

		float visualStart = Math.min(MUZZLE_OFFSET_BLOCKS, range * 0.5f);
		float lengthReveal;
		float shellAlphaMul;
		float lipAlphaMul;
		float ribReveal;
		float lipSweep;
		if (t < SNAP_IN_END) {
			float p = SpellGeometryUtil.clamp01(t / SNAP_IN_END);
			lengthReveal = SpellGeometryUtil.lerp(0.14f, 1.0f, easeOutCubic(p));
			shellAlphaMul = SpellGeometryUtil.lerp(0.55f, 1.0f, SpellGeometryUtil.smoothstep(p));
			lipAlphaMul = SpellGeometryUtil.lerp(0.35f, 1.0f, SpellGeometryUtil.smoothstep(p));
			ribReveal = SpellGeometryUtil.smoothstep(p);
			lipSweep = easeOutCubic(p);
		} else if (t < SUSTAIN_END) {
			lengthReveal = 1.0f;
			shellAlphaMul = 1.0f;
			lipAlphaMul = 0.82f + 0.12f * (float) Math.sin(ageSec * 24.0);
			ribReveal = 1.0f;
			lipSweep = 1.0f;
		} else {
			float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
			lengthReveal = 1.0f;
			shellAlphaMul = 1.0f;
			lipAlphaMul = SpellGeometryUtil.clamp01(1.0f - p);
			ribReveal = SpellGeometryUtil.clamp01(1.0f - p);
			lipSweep = 1.0f + 0.04f * p;
		}
		float revealedRange = Math.max(visualStart + 0.08f, range * lengthReveal);
		revealedRange = Math.min(range, revealedRange);
		float activeLength = Math.max(0.06f, revealedRange - visualStart);
		float wallThickness = wallThickness(range, ws);
		int sides = detail == VfxDetail.REDUCED ? 12 : 24;
		int axialSegments = detail == VfxDetail.REDUCED ? 4 : 8;
		float spin = ageSec * 0.55f + item.visualId() * 0.31f;

		// Apex core orb on the core consumer (dark for non-additive Effects).
		float coreScale = 1.0f - dissolve;
		float coreRadius = Math.max(0.07f, Math.min(0.42f, range * 0.035f)) * ws * coreScale;
		if (coreRadius > 0.002f) {
			SpellFxMeshUtil.emitSphere(core, pose,
					forward[0] * visualStart, forward[1] * visualStart, forward[2] * visualStart,
					right, up, forward, coreRadius, CORE_ALPHA * shellAlphaMul * coreScale,
					dissolve * 0.5f, profile, shaderMode, scrollU, scrollV, emissive,
					SpellGeometryUtil.SURFACE_CORE, camLocalX, camLocalY, camLocalZ);
		}

		// Outer and inner hollow frustum walls.
		emitShell(shellVc, pose, forward, right, up, visualStart, activeLength, tanHalf,
				wallThickness, sides, axialSegments, spin, false, shellAlphaMul,
				dissolve, profile, shaderMode, scrollU, scrollV, emissive, fresnel,
				camLocalX, camLocalY, camLocalZ);
		emitShell(shellVc, pose, forward, right, up, visualStart, activeLength, tanHalf,
				wallThickness, sides, axialSegments, spin, true, shellAlphaMul,
				dissolve, profile, shaderMode, scrollU, scrollV, emissive, fresnel,
				camLocalX, camLocalY, camLocalZ);

		// Near and far rim annuli expose the hollow wall rim thickness.
		float nearR = visualStart * tanHalf;
		if (nearR > wallThickness + 0.004f) {
			float erosion = originErosion(0.04f, dissolve);
			if (erosion > 0.002f) {
				SpellFxMeshUtil.emitFeatheredRing(shellVc, pose,
						(float) (forward[0] * visualStart), (float) (forward[1] * visualStart),
						(float) (forward[2] * visualStart), dirBasis,
						Math.max(0.002f, nearR - wallThickness), nearR,
						Math.max(0.015f, wallThickness * 0.6f), sides,
						-spin * 0.7f, RIM_ALPHA * 0.55f * shellAlphaMul * erosion,
						dissolve, profile, shaderMode, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
		}
		float farR = revealedRange * tanHalf;
		if (farR > wallThickness + 0.004f) {
			float erosion = originErosion(1.0f, dissolve);
			if (erosion > 0.002f) {
				SpellFxMeshUtil.emitFeatheredRing(shellVc, pose,
						(float) (forward[0] * revealedRange), (float) (forward[1] * revealedRange),
						(float) (forward[2] * revealedRange), dirBasis,
						Math.max(0.002f, farR - wallThickness), farR,
						Math.max(0.02f, wallThickness * 0.7f), sides,
						spin * 0.6f, RIM_ALPHA * shellAlphaMul * erosion,
						dissolve, profile, shaderMode, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
		}

		// Bright expanding 3D shockwave lip ring sweeping origin -> range.
		float lipAxial = Math.min(range, visualStart + (revealedRange - visualStart)
				* SpellGeometryUtil.clamp01(lipSweep));
		float lipRadius = lipAxial * tanHalf;
		float lipBand = Math.max(0.05f, Math.min(
				Math.max(0.08f, lipRadius * 0.55f),
				wallThickness * (0.85f + 0.45f * SpellGeometryUtil.clamp01(lipSweep))));
		if (lipRadius > 0.01f && lipAlphaMul > 0.002f) {
			float lipInner = Math.max(0.002f, lipRadius - lipBand * 0.5f);
			float lipOuter = lipRadius + lipBand * 0.5f;
			SpellFxMeshUtil.emitFeatheredRing(shellVc, pose,
					(float) (forward[0] * lipAxial), (float) (forward[1] * lipAxial),
					(float) (forward[2] * lipAxial), dirBasis,
					lipInner, lipOuter, Math.max(0.025f, lipBand * 0.55f),
					detail == VfxDetail.REDUCED ? 16 : 32,
					-spin * 1.2f, LIP_ALPHA * shellAlphaMul * lipAlphaMul,
					0.25f * dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}

		// Subtle interior radial energy ribs in FULL detail.
		if (detail == VfxDetail.FULL && ribReveal > 0.01f && activeLength > 0.25f) {
			emitInteriorRibs(shellVc, pose, forward, right, up, visualStart, activeLength,
					tanHalf, wallThickness, ws, ribReveal, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, fresnel, camLocalX, camLocalY, camLocalZ);
		}
	}

	private static void emitShell(VertexConsumer vc, PoseStack.Pose pose,
			double[] forward, double[] right, double[] up,
			float visualStart, float activeLength, float tanHalf, float wallThickness,
			int sides, int axialSegments, float spin, boolean inner,
			float shellAlphaMul, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			float fresnel, double camLocalX, double camLocalY, double camLocalZ) {
		float baseAlpha = inner ? INNER_SHELL_ALPHA : SHELL_ALPHA;
		for (int seg = 0; seg < axialSegments; seg++) {
			float f0 = seg / (float) axialSegments;
			float f1 = (seg + 1) / (float) axialSegments;
			float s0 = visualStart + activeLength * f0;
			float s1 = visualStart + activeLength * f1;
			float r0Outer = s0 * tanHalf;
			float r1Outer = s1 * tanHalf;
			float r0 = inner ? Math.max(0.002f, r0Outer - wallThickness) : r0Outer;
			float r1 = inner ? Math.max(0.002f, r1Outer - wallThickness) : r1Outer;
			float alpha0 = baseAlpha * shellAlphaMul * originErosion(f0, dissolve);
			float alpha1 = baseAlpha * shellAlphaMul * originErosion(f1, dissolve);
			if (alpha0 <= 0.002f && alpha1 <= 0.002f) {
				continue;
			}
			float v0 = s0 * 0.5f;
			float v1 = s1 * 0.5f;
			for (int i = 0; i < sides; i++) {
				int i1 = (i + 1) % sides;
				double a0 = spin + (Math.PI * 2.0 * i) / sides;
				double a1 = spin + (Math.PI * 2.0 * i1) / sides;
				float u0 = (i / (float) sides) * 2.0f;
				float u1 = ((i + 1) / (float) sides) * 2.0f;
				emitShellVertex(vc, pose, forward, right, up, s0, r0, a0, u0, v0,
						alpha0, inner, dissolve, profile, shaderMode, scrollU, scrollV,
						emissive, fresnel, camLocalX, camLocalY, camLocalZ);
				emitShellVertex(vc, pose, forward, right, up, s0, r0, a1, u1, v0,
						alpha0, inner, dissolve, profile, shaderMode, scrollU, scrollV,
						emissive, fresnel, camLocalX, camLocalY, camLocalZ);
				emitShellVertex(vc, pose, forward, right, up, s1, r1, a1, u1, v1,
						alpha1, inner, dissolve, profile, shaderMode, scrollU, scrollV,
						emissive, fresnel, camLocalX, camLocalY, camLocalZ);
				emitShellVertex(vc, pose, forward, right, up, s1, r1, a0, u0, v1,
						alpha1, inner, dissolve, profile, shaderMode, scrollU, scrollV,
						emissive, fresnel, camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static void emitShellVertex(VertexConsumer vc, PoseStack.Pose pose,
			double[] forward, double[] right, double[] up,
			float axial, float radius, double angle, float u, float v,
			float alpha, boolean inner, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			float fresnel, double camLocalX, double camLocalY, double camLocalZ) {
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		float rx = (float) (right[0] * cos + up[0] * sin);
		float ry = (float) (right[1] * cos + up[1] * sin);
		float rz = (float) (right[2] * cos + up[2] * sin);
		float x = (float) (forward[0] * axial) + rx * radius;
		float y = (float) (forward[1] * axial) + ry * radius;
		float z = (float) (forward[2] * axial) + rz * radius;
		float vAlpha = alpha * nearCameraFade(x, y, z, camLocalX, camLocalY, camLocalZ);
		float nx = inner ? -rx : rx;
		float ny = inner ? -ry : ry;
		float nz = inner ? -rz : rz;
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, 0.55f, dissolve, fresnel, vAlpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_SLEEVE);
	}

	private static void emitInteriorRibs(VertexConsumer vc, PoseStack.Pose pose,
			double[] forward, double[] right, double[] up,
			float visualStart, float activeLength, float tanHalf, float wallThickness,
			float ws, float ribReveal, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			float fresnel, double camLocalX, double camLocalY, double camLocalZ) {
		int axialSteps = 6;
		float ribHalfWidth = Math.max(0.015f, wallThickness * 0.26f);
		float ribLength = activeLength * 0.86f * ribReveal;
		float ribStart = visualStart + activeLength * 0.08f;
		for (int rib = 0; rib < NORTH_RIBS; rib++) {
			double phi = Math.PI * 0.25 + rib * (Math.PI * 2.0 / NORTH_RIBS)
					+ 0.22 * Math.sin(rib * 1.7);
			double cos = Math.cos(phi);
			double sin = Math.sin(phi);
			double radialX = right[0] * cos + up[0] * sin;
			double radialY = right[1] * cos + up[1] * sin;
			double radialZ = right[2] * cos + up[2] * sin;
			double circX = -right[0] * sin + up[0] * cos;
			double circY = -right[1] * sin + up[1] * cos;
			double circZ = -right[2] * sin + up[2] * cos;
			for (int step = 0; step < axialSteps; step++) {
				float f0 = step / (float) axialSteps;
				float f1 = (step + 1) / (float) axialSteps;
				float s0 = ribStart + ribLength * f0;
				float s1 = ribStart + ribLength * f1;
				float axialNorm0 = s0 / Math.max(0.001f, visualStart + activeLength);
				float axialNorm1 = s1 / Math.max(0.001f, visualStart + activeLength);
				float r0 = Math.max(0.002f, s0 * tanHalf - wallThickness * 0.78f);
				float r1 = Math.max(0.002f, s1 * tanHalf - wallThickness * 0.78f);
				float alpha0 = RIB_ALPHA * ribReveal * originErosion(axialNorm0, dissolve);
				float alpha1 = RIB_ALPHA * ribReveal * originErosion(axialNorm1, dissolve);
				if (alpha0 <= 0.002f && alpha1 <= 0.002f) {
					continue;
				}
				// Taper rib ends softly along the axial direction.
				float width0 = ribHalfWidth * (0.35f + 0.65f * (float) Math.sin(Math.PI * f0));
				float width1 = ribHalfWidth * (0.35f + 0.65f * (float) Math.sin(Math.PI * f1));
				emitRibVertex(vc, pose, forward, radialX, radialY, radialZ,
						circX, circY, circZ, s0, r0, width0, -1.0f,
						0.0f, s0 * 0.5f, alpha0, 0.0f, profile, shaderMode,
						scrollU, scrollV, emissive, fresnel, camLocalX, camLocalY, camLocalZ);
				emitRibVertex(vc, pose, forward, radialX, radialY, radialZ,
						circX, circY, circZ, s0, r0, width0, 1.0f,
						1.0f, s0 * 0.5f, alpha0, 0.0f, profile, shaderMode,
						scrollU, scrollV, emissive, fresnel, camLocalX, camLocalY, camLocalZ);
				emitRibVertex(vc, pose, forward, radialX, radialY, radialZ,
						circX, circY, circZ, s1, r1, width1, 1.0f,
						1.0f, s1 * 0.5f, alpha1, 0.0f, profile, shaderMode,
						scrollU, scrollV, emissive, fresnel, camLocalX, camLocalY, camLocalZ);
				emitRibVertex(vc, pose, forward, radialX, radialY, radialZ,
						circX, circY, circZ, s1, r1, width1, -1.0f,
						0.0f, s1 * 0.5f, alpha1, 0.0f, profile, shaderMode,
						scrollU, scrollV, emissive, fresnel, camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static void emitRibVertex(VertexConsumer vc, PoseStack.Pose pose,
			double[] forward, double radialX, double radialY, double radialZ,
			double circX, double circY, double circZ,
			float axial, float radius, float halfWidth, float sideSign,
			float u, float v, float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			float fresnel, double camLocalX, double camLocalY, double camLocalZ) {
		double side = halfWidth * sideSign;
		float x = (float) (forward[0] * axial + radialX * radius + circX * side);
		float y = (float) (forward[1] * axial + radialY * radius + circY * side);
		float z = (float) (forward[2] * axial + radialZ * radius + circZ * side);
		float vAlpha = alpha * nearCameraFade(x, y, z, camLocalX, camLocalY, camLocalZ);
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v,
				(float) radialX, (float) radialY, (float) radialZ,
				shaderMode, profile, 0.55f, dissolve, fresnel, vAlpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_RIBBON);
	}

	private static float nearCameraFade(double vx, double vy, double vz,
			double camLocalX, double camLocalY, double camLocalZ) {
		double dx = camLocalX - vx;
		double dy = camLocalY - vy;
		double dz = camLocalZ - vz;
		float distToCam = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		return SpellGeometryUtil.clamp01((distToCam - 0.45f) / 1.15f);
	}

	private static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	private static float clampWeight(float weightScale) {
		return Math.max(0.75f, Math.min(2.25f, Float.isFinite(weightScale) ? weightScale : 1.0f));
	}
}

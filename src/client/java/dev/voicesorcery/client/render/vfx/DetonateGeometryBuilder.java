package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Phase R4 Detonate blast geometry in the crisp Minecraft Dungeons / Vanilla+
 * voxel and pixel-art style. Every smooth dome, deformed sphere, lobe and soft
 * shell ring is gone; the blast is assembled from four Minecraft-native layers:
 * <ol>
 *   <li>a snappy blocky flash core: dual nested 45-degree-offset rotating 3D
 *       cubes ({@code SURFACE_CORE}) that punch in with {@code easeOutBack}
 *       over {@code t = 0.00..0.12} and then shrink + Bayer-dissolve to zero
 *       by {@code t = 0.38}. Additive Effects get a bright incandescent
 *       bloomed coreColor; {@code vortex}/{@code rend} get a deep obsidian
 *       dark core that punches through the bright outer puff and is never
 *       bloom-captured,</li>
 *   <li>an expanding crisp pixel-art octagonal ground shockwave at
 *       {@code y = fieldGroundLocalY + 0.04} sweeping from {@code 0.12R} to
 *       exactly {@code 1.00R} ({@code easeOutCubic}), with a thinner FULL-only
 *       {@code 0.78x} inner echo ring and 8 glowing 3D voxel node gems riding
 *       the primary ring corners. Bayer-dissolves over {@code t = 0.55..0.88},</li>
 *   <li>a stepped 2-band pixelated ground scorch / bounce pool at
 *       {@code y = fieldGroundLocalY + 0.025}: crisp flat quantized pixel-cell
 *       discs (outer {@code vividEdgeColor} at {@code 0.95R}, inner
 *       {@code midColor} at {@code 0.55R}) fading over {@code t = 0.35..1.00}
 *       on the dedicated {@code bounceGlowVc} consumer so it never enters the
 *       {@code captureOnly} bloom pass, and</li>
 *   <li>an Iris-safe single soft radial core halo quad on
 *       {@code irisActive && detail == FULL} using the pure-white-RGB
 *       {@code SOFT_GLOW_TEXTURE} at {@code alpha <= 0.32}, fading rapidly
 *       over {@code t = 0.00..0.45}.</li>
 * </ol>
 *
 * <p>All flat ground bands are emitted with outward CCW winding (+Y) and, when
 * {@code irisActive} is true on cull-enabled pipelines, reversed-winding
 * back-faces. Near-camera alpha attenuation keeps standing inside a blast from
 * white-blinding the player.
 */
public final class DetonateGeometryBuilder {
	static final float DEFAULT_RADIUS = 6.0f;
	static final float CORE_START_HALF_EXTENT = 0.15f;
	static final float CORE_TARGET_FACTOR = 0.42f;
	static final float CORE_PUNCH_END = 0.12f;
	static final float CORE_END = 0.38f;
	static final float CORE_CENTER_Y_FACTOR = 0.12f;
	static final float CORE_CENTER_Y_MIN = 0.25f;
	static final float CORE_INNER_SCALE = 0.68f;
	static final float CORE_ALPHA_ADDITIVE = 0.97f;
	static final float CORE_ALPHA_DARK = 0.95f;

	static final float SHOCKWAVE_START_FACTOR = 0.12f;
	static final float SHOCKWAVE_END = 0.88f;
	static final float SHOCKWAVE_DISSOLVE_START = 0.55f;
	static final float SHOCKWAVE_DISSOLVE_END = 0.88f;
	static final float SHOCKWAVE_Y_OFFSET = 0.04f;
	static final float SHOCKWAVE_ECHO_FACTOR = 0.78f;
	static final float SHOCKWAVE_ECHO_WIDTH_MUL = 0.60f;
	static final int SHOCKWAVE_SIDES = 8;
	static final int SHOCKWAVE_NODE_COUNT = 8;
	static final float SHOCKWAVE_RING_ALPHA = 0.96f;
	static final float SHOCKWAVE_ECHO_ALPHA = 0.78f;
	static final float NODE_BASE = 0.035f;
	static final float NODE_SQRT_FACTOR = 0.015f;
	static final float NODE_MIN = 0.04f;
	static final float NODE_MAX = 0.11f;
	static final float NODE_WEIGHT_MIN = 0.80f;
	static final float NODE_WEIGHT_MAX = 1.30f;
	static final float NODE_SPIN_RAD_PER_SEC = 1.35f;

	static final float SCORCH_OUTER_FACTOR = 0.95f;
	static final float SCORCH_INNER_FACTOR = 0.55f;
	static final float SCORCH_Y_OFFSET = 0.025f;
	static final float SCORCH_ALPHA = 0.48f;
	static final float SCORCH_FADE_START = 0.35f;
	static final float SCORCH_FADE_END = 1.00f;
	static final float SCORCH_PIXEL_FLOOR = 0.22f;
	static final int SCORCH_PIXELS_PER_RADIUS = 14;

	// Layer 4 halo consumer is bound to SpellRenderPipelines.SOFT_GLOW_TEXTURE
	// (cleaned pure-white-RGB radial RGBA textures/vfx/glow.png).
	static final float HALO_ALPHA_MAX = 0.30f;
	static final float HALO_END = 0.45f;
	static final float HALO_HALF_SIZE_BASE = 0.75f;
	static final float HALO_HALF_SIZE_FACTOR = 0.36f;
	static final float HALO_HALF_SIZE_MAX = 5.5f;

	static final float NEAR_CAMERA_START = 0.55f;
	static final float NEAR_CAMERA_SPAN = 1.0f;

	private DetonateGeometryBuilder() {
	}

	/** Weight scale formula preserved from the VFX contract. */
	static float weightScale(int weight) {
		return clamp(0.75f + 0.12f * Math.max(0, weight), 0.75f, 2.25f);
	}

	static float sanitizeWeightScale(float weightScale) {
		if (!Float.isFinite(weightScale)) {
			return 1.0f;
		}
		return clamp(weightScale, 0.75f, 2.25f);
	}

	/** Resolved detonate radius; zero falls back to the 6-block size-0 rule. */
	static float resolvedRadius(double rawRadius) {
		if (!Double.isFinite(rawRadius) || rawRadius <= 0.0) {
			return DEFAULT_RADIUS;
		}
		return (float) Math.max(0.75, Math.min(FormVisualS2C.MAX_RADIUS, rawRadius));
	}

	static float coreCenterY(float resolvedRadius) {
		return Math.max(CORE_CENTER_Y_MIN, resolvedRadius * CORE_CENTER_Y_FACTOR);
	}

	/** Snappy dual-cube half extent: punches 0.15 -> 0.42R with easeOutBack, then shrinks to 0 by t=0.38. */
	static float coreHalfExtent(float resolvedRadius, float weightScale, float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		float target = CORE_TARGET_FACTOR * resolvedRadius
				* clamp(sanitizeWeightScale(weightScale), 0.85f, 1.35f);
		if (t <= 0.0f) {
			return CORE_START_HALF_EXTENT;
		}
		if (t < CORE_PUNCH_END) {
			float p = t / CORE_PUNCH_END;
			return SpellGeometryUtil.lerp(CORE_START_HALF_EXTENT, target, easeOutBack(p));
		}
		if (t >= CORE_END) {
			return 0.0f;
		}
		float p = (t - CORE_PUNCH_END) / (CORE_END - CORE_PUNCH_END);
		return target * (1.0f - easeInCubic(p));
	}

	/** Bayer pixel-dither amount for the blocky flash core (0 -> 1 by t=0.38). */
	static float coreDissolve(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= CORE_PUNCH_END) {
			return 0.0f;
		}
		if (t >= CORE_END) {
			return 1.0f;
		}
		return (t - CORE_PUNCH_END) / (CORE_END - CORE_PUNCH_END);
	}

	/** Normalized shockwave radius factor 0.12 -> 1.00 over t=0.00..0.88 (easeOutCubic). */
	static float shockwaveScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		float p = SpellGeometryUtil.clamp01(t / SHOCKWAVE_END);
		return SHOCKWAVE_START_FACTOR
				+ (1.0f - SHOCKWAVE_START_FACTOR) * easeOutCubic(p);
	}

	static float shockwaveRadius(double rawRadius, float progress) {
		return resolvedRadius(rawRadius) * shockwaveScale(progress);
	}

	/** Bayer pixel-dither over t=0.55 -> 0.88 for the ground shockwave rings. */
	static float shockwaveDissolve(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= SHOCKWAVE_DISSOLVE_START) {
			return 0.0f;
		}
		return SpellGeometryUtil.clamp01(
				(t - SHOCKWAVE_DISSOLVE_START) / (SHOCKWAVE_DISSOLVE_END - SHOCKWAVE_DISSOLVE_START));
	}

	static float dissolveAt(float progress) {
		return shockwaveDissolve(progress);
	}

	static float hoopBandWidth(double rawRadius, float weightScale) {
		float radius = resolvedRadius(rawRadius);
		return clamp(0.06f + radius * 0.012f, 0.06f, 0.60f)
				* clamp(sanitizeWeightScale(weightScale), 0.75f, 2.25f);
	}

	/** Clamped sublinear node gem half-extent riding the 8 shockwave corners. */
	static float nodeHalfExtent(double rawRadius, float weightScale) {
		float radius = resolvedRadius(rawRadius);
		float base = clamp(NODE_BASE + NODE_SQRT_FACTOR * (float) Math.sqrt(radius),
				NODE_MIN, NODE_MAX);
		return base * clamp(sanitizeWeightScale(weightScale), NODE_WEIGHT_MIN, NODE_WEIGHT_MAX);
	}

	/** Ground scorch / bounce pool opacity: full until t=0.35 then fades to 0 at t=1.00. */
	static float scorchFade(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= SCORCH_FADE_START) {
			return 1.0f;
		}
		return 1.0f - SpellGeometryUtil.smoothstep(
				(t - SCORCH_FADE_START) / (SCORCH_FADE_END - SCORCH_FADE_START));
	}

	/** Iris soft radial halo alpha, capped at 0.32 and gone by t=0.45. */
	static float haloAlpha(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		float fade = 1.0f - SpellGeometryUtil.smoothstep(t / HALO_END);
		return Math.min(0.32f, HALO_ALPHA_MAX * SpellGeometryUtil.clamp01(fade));
	}

	static float nearCameraAlpha(double distToCam) {
		return SpellGeometryUtil.clamp01((float) ((distToCam - NEAR_CAMERA_START) / NEAR_CAMERA_SPAN));
	}

	/** Attenuates the blast smoothly when the camera is on or inside it. */
	static float shellCameraFade(double camDistToCenter, float shellRadius) {
		float denominator = Math.max(1.0f, shellRadius);
		return SpellGeometryUtil.clamp01((float) ((camDistToCenter - NEAR_CAMERA_START) / denominator));
	}

	static float steppedTime(float ageSec) {
		if (!Float.isFinite(ageSec) || ageSec < 0.0f) {
			ageSec = 0.0f;
		}
		return (float) (Math.floor(ageSec * 14.0) / 14.0);
	}

	// ------------------------------------------------------------------
	// Entry points
	// ------------------------------------------------------------------

	public static void buildDetonate(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			float groundLocalY, VfxDetail detail, boolean irisActive) {
		buildDetonate(shellVc, coreVc, null, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, groundLocalY, detail, irisActive, null);
	}

	public static void buildDetonate(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer bloomGlowVc, VertexConsumer bounceGlowVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			float groundLocalY, VfxDetail detail, boolean irisActive) {
		buildDetonate(shellVc, coreVc, bloomGlowVc, bounceGlowVc, pose, item,
				shaderMode, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
				groundLocalY, detail, irisActive, null);
	}

	/**
	 * Full Phase R4 entry point. {@code bloomGlowVc} is the Iris-only soft
	 * radial halo consumer (pure-white {@code SOFT_GLOW_TEXTURE}) and
	 * {@code bounceGlowVc} is the non-bloomed additive overlay consumer used by
	 * the crisp pixel-cell ground scorch pool.
	 */
	public static void buildDetonate(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer bloomGlowVc, VertexConsumer bounceGlowVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			float groundLocalY, VfxDetail detail, boolean irisActive,
			double[] cameraBasis) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		EffectVfxProfile profile = item.profile() == null
				? EffectVfxRegistry.FALLBACK : item.profile();
		float ws = sanitizeWeightScale(item.weightScale());
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = Math.max(0.0f, item.ageSeconds());
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float radius = resolvedRadius(item.radius());
		boolean additive = profile.additive();
		float stepTime = steppedTime(ageSec);
		float steppedScrollU;
		float steppedScrollV;
		if (shaderMode) {
			steppedScrollU = (float) (profile.scrollU() * stepTime);
			steppedScrollV = (float) (profile.scrollV() * stepTime);
		} else {
			steppedScrollU = (float) ((profile.scrollU() + profile.secondaryScrollU() * 0.6) * stepTime);
			steppedScrollV = (float) ((profile.scrollV() + profile.secondaryScrollV() * 0.6) * stepTime);
		}
		float coreY = coreCenterY(radius);
		float seed = (float) (item.visualId() % 997L) * 0.173f + 0.37f;

		// ---------- Layer 1: snappy blocky flash core (frames 0-6, t 0.00..0.38) ----------
		float coreHalf = coreHalfExtent(radius, ws, t);
		if (coreHalf > 0.0015f) {
			float coreDiss = coreDissolve(t);
			float coreAlpha = additive ? CORE_ALPHA_ADDITIVE : CORE_ALPHA_DARK;
			double yaw = ageSec * 2.6 + seed;
			double pitch = ageSec * 1.7 + 0.55;
			emitDualCube(core, pose, 0.0, coreY, 0.0, coreHalf, yaw, pitch,
					coreAlpha, coreDiss, shaderMode, profile, steppedScrollU, steppedScrollV,
					emissive, camLocalX, camLocalY, camLocalZ);
		}

		// ---------- Layer 2: crisp pixel-art octagonal ground shockwave (t 0.00..0.88) ----------
		float shockDiss = shockwaveDissolve(t);
		if (t < SHOCKWAVE_END && shockDiss < 0.999f) {
			float shockR = shockwaveRadius(item.radius(), t);
			float band = hoopBandWidth(item.radius(), ws);
			float spin = steppedTime(ageSec) * 0.60f + seed;
			float shockAlpha = SHOCKWAVE_RING_ALPHA;
			double shockY = groundLocalY + SHOCKWAVE_Y_OFFSET;
			if (shockR > 0.02f) {
				emitOctagonalBand(shellVc, pose, 0.0, shockY, 0.0,
						Math.max(0.004f, shockR - band), shockR,
						SHOCKWAVE_SIDES, spin, shockAlpha, shockDiss,
						shaderMode, profile, steppedScrollU, steppedScrollV, emissive,
						camLocalX, camLocalY, camLocalZ, irisActive);
				if (detail == VfxDetail.FULL) {
					float echoR = shockR * SHOCKWAVE_ECHO_FACTOR;
					float echoBand = Math.max(0.02f, band * SHOCKWAVE_ECHO_WIDTH_MUL);
					emitOctagonalBand(shellVc, pose, 0.0, shockY, 0.0,
							Math.max(0.004f, echoR - echoBand), echoR,
							SHOCKWAVE_SIDES, -spin * 0.75f + 0.3927f,
							SHOCKWAVE_ECHO_ALPHA, shockDiss,
							shaderMode, profile, steppedScrollU, steppedScrollV, emissive,
							camLocalX, camLocalY, camLocalZ, irisActive);
				}
				float nodeHalf = nodeHalfExtent(item.radius(), ws);
				emitNodeCubes(shellVc, pose, 0.0, shockY, 0.0, shockR, nodeHalf,
						SHOCKWAVE_NODE_COUNT, spin, ageSec, item.visualId(),
						shockAlpha, shockDiss, shaderMode, profile,
						steppedScrollU, steppedScrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
		}

		// ---------- Layer 3: stepped 2-band pixelated ground scorch / bounce pool ----------
		if (bounceGlowVc != null) {
			float scorch = scorchFade(t);
			if (scorch > 0.002f) {
				emitPixelScorchPool(bounceGlowVc, pose, 0.0f, groundLocalY + SCORCH_Y_OFFSET, 0.0f,
						radius, profile, scorch, shaderMode, irisActive);
			}
		}

		// ---------- Layer 4: Iris-safe soft radial core halo (FULL only) ----------
		if (irisActive && detail == VfxDetail.FULL && bloomGlowVc != null) {
			float halo = haloAlpha(t);
			if (halo > 0.001f) {
				double[] basis = cameraBasis != null && cameraBasis.length >= 9
						? cameraBasis
						: SpellGeometryUtil.orthonormalBasis(camLocalX, camLocalY + coreY, camLocalZ);
				float halfSize = clamp(HALO_HALF_SIZE_BASE + radius * HALO_HALF_SIZE_FACTOR,
						HALO_HALF_SIZE_BASE, HALO_HALF_SIZE_MAX)
						* clamp(ws, 0.90f, 1.25f);
				float centerFade = nearCameraAlpha(distToCam(0.0f, coreY, 0.0f,
						camLocalX, camLocalY, camLocalZ));
				emitHaloQuad(bloomGlowVc, pose, 0.0f, coreY, 0.0f, halfSize,
						profile.coreColor(), halo * centerFade, basis, shaderMode);
			}
		}
	}

	// ------------------------------------------------------------------
	// Layer 1: dual nested 45-degree-offset rotating 3D cubes
	// ------------------------------------------------------------------

	private static void emitDualCube(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, float halfExtent, double yaw, double pitch,
			float alpha, float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || halfExtent <= 0.0015f || alpha <= 0.002f) {
			return;
		}
		double[][] outer = rotatedAxes(yaw, pitch, 0.35);
		emitCube(vc, pose, cx, cy, cz, outer[0], outer[1], outer[2], halfExtent,
				alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ, SpellGeometryUtil.SURFACE_CORE);
		double[][] inner = rotatedAxes(yaw + Math.PI * 0.25, pitch + Math.PI * 0.25, -0.45);
		emitCube(vc, pose, cx, cy, cz, inner[0], inner[1], inner[2],
				halfExtent * CORE_INNER_SCALE, alpha * 0.92f, dissolve,
				shaderMode, profile, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ, SpellGeometryUtil.SURFACE_CORE);
	}

	private static double[][] rotatedAxes(double yaw, double pitch, double roll) {
		double cy = Math.cos(yaw);
		double sy = Math.sin(yaw);
		double cp = Math.cos(pitch);
		double sp = Math.sin(pitch);
		double cr = Math.cos(roll);
		double sr = Math.sin(roll);
		double[] ax = rotateVec(1.0, 0.0, 0.0, cp, sp, cy, sy, cr, sr);
		double[] ay = rotateVec(0.0, 1.0, 0.0, cp, sp, cy, sy, cr, sr);
		double[] az = rotateVec(0.0, 0.0, 1.0, cp, sp, cy, sy, cr, sr);
		return new double[][] { ax, ay, az };
	}

	private static double[] rotateVec(double x, double y, double z,
			double cp, double sp, double cy, double sy, double cr, double sr) {
		double y1 = y * cp - z * sp;
		double z1 = y * sp + z * cp;
		double x2 = x * cy + z1 * sy;
		double z2 = -x * sy + z1 * cy;
		double x3 = x2 * cr - y1 * sr;
		double y3 = x2 * sr + y1 * cr;
		return new double[] { x3, y3, z2 };
	}

	// ------------------------------------------------------------------
	// Layer 2: octagonal pixel shockwave + 3D voxel node gems
	// ------------------------------------------------------------------

	private static void emitOctagonalBand(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, float innerR, float outerR,
			int sides, float spin, float alpha, float dissolve,
			boolean shaderMode, EffectVfxProfile profile, float scrollU, float scrollV,
			float emissive, double camLocalX, double camLocalY, double camLocalZ,
			boolean irisActive) {
		if (vc == null || alpha <= 0.002f || innerR <= 0.001f || outerR <= innerR) {
			return;
		}
		for (int side = 0; side < sides; side++) {
			double theta0 = spin + (Math.PI * 2.0 * side) / sides;
			double theta1 = spin + (Math.PI * 2.0 * (side + 1)) / sides;
			double c0 = Math.cos(theta0);
			double s0 = Math.sin(theta0);
			double c1 = Math.cos(theta1);
			double s1 = Math.sin(theta1);
			float[][] corners = {
					{ (float) (cx + c0 * innerR), (float) cy, (float) (cz + s0 * innerR) },
					{ (float) (cx + c1 * innerR), (float) cy, (float) (cz + s1 * innerR) },
					{ (float) (cx + c1 * outerR), (float) cy, (float) (cz + s1 * outerR) },
					{ (float) (cx + c0 * outerR), (float) cy, (float) (cz + s0 * outerR) }
			};
			float u0 = side / (float) sides;
			float u1 = (side + 1) / (float) sides;
			float[] us = { u0, u1, u1, u0 };
			emitBandVertex(vc, pose, corners[0], us[0], 0.5f, 0.0f, 1.0f, 0.0f,
					alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
			emitBandVertex(vc, pose, corners[1], us[1], 0.5f, 0.0f, 1.0f, 0.0f,
					alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
			emitBandVertex(vc, pose, corners[2], us[2], 0.5f, 0.0f, 1.0f, 0.0f,
					alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
			emitBandVertex(vc, pose, corners[3], us[3], 0.5f, 0.0f, 1.0f, 0.0f,
					alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
			if (irisActive) {
				// Reversed-winding back face with flipped normal so flat ground
				// bands survive backface-culled Iris particle pipelines.
				emitBandVertex(vc, pose, corners[0], us[0], 0.5f, 0.0f, -1.0f, 0.0f,
						alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
				emitBandVertex(vc, pose, corners[3], us[3], 0.5f, 0.0f, -1.0f, 0.0f,
						alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
				emitBandVertex(vc, pose, corners[2], us[2], 0.5f, 0.0f, -1.0f, 0.0f,
						alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
				emitBandVertex(vc, pose, corners[1], us[1], 0.5f, 0.0f, -1.0f, 0.0f,
						alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static void emitBandVertex(VertexConsumer vc, PoseStack.Pose pose,
			float[] corner, float u, float v, float nx, float ny, float nz,
			float alpha, float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		float camFade = nearCameraAlpha(distToCam(corner[0], corner[1], corner[2],
				camLocalX, camLocalY, camLocalZ));
		SpellGeometryUtil.vertex(vc, pose, corner[0], corner[1], corner[2], u, v,
				nx, ny, nz, shaderMode, profile, 0.62f, dissolve, 0.0f,
				alpha * camFade, emissive, scrollU, scrollV, 0.0f,
				SpellGeometryUtil.SURFACE_HOOP);
	}

	private static void emitNodeCubes(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, float ringRadius, float halfExtent,
			int count, float ringSpin, float ageSec, long seedId,
			float alpha, float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || count <= 0 || halfExtent <= 0.0015f || alpha <= 0.002f) {
			return;
		}
		for (int i = 0; i < count; i++) {
			double angle = ringSpin + (Math.PI * 2.0 * i) / count;
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double nodeX = cx + cos * ringRadius;
			double nodeZ = cz + sin * ringRadius;
			double yaw = ageSec * NODE_SPIN_RAD_PER_SEC + i * 0.75 + seedId * 0.11;
			double pitch = ageSec * 0.9 + i * 0.4;
			double[][] axes = rotatedAxes(yaw, pitch, i * 0.5);
			int surfaceMode = (i & 1) == 0
					? SpellGeometryUtil.SURFACE_GLOW_CORE : SpellGeometryUtil.SURFACE_HOOP;
			emitCube(vc, pose, nodeX, cy, nodeZ, axes[0], axes[1], axes[2],
					halfExtent, alpha, dissolve, shaderMode, profile,
					scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ, surfaceMode);
		}
	}

	// ------------------------------------------------------------------
	// Layer 3: crisp flat quantized pixel-cell scorch pool
	// ------------------------------------------------------------------

	private static void emitPixelScorchPool(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float radius, EffectVfxProfile profile,
			float fade, boolean shaderMode, boolean irisActive) {
		if (vc == null || radius <= 0.01f || fade <= 0.002f) {
			return;
		}
		float outerRadius = radius * SCORCH_OUTER_FACTOR;
		float innerRadius = radius * SCORCH_INNER_FACTOR;
		float cell = Math.max(SCORCH_PIXEL_FLOOR, radius / SCORCH_PIXELS_PER_RADIUS);
		int extent = (int) Math.ceil(outerRadius / cell);
		int outerRgb = SpellVoxelParticleSystem.vividEdgeColor(profile);
		int innerRgb = profile.midColor();
		for (int ix = -extent; ix < extent; ix++) {
			double x0 = ix * cell;
			double x1 = (ix + 1) * cell;
			double maxX = Math.max(Math.abs(x0), Math.abs(x1));
			for (int iz = -extent; iz < extent; iz++) {
				double z0 = iz * cell;
				double z1 = (iz + 1) * cell;
				double maxZ = Math.max(Math.abs(z0), Math.abs(z1));
				double farDist = Math.hypot(maxX, maxZ);
				if (farDist > outerRadius + 1.0E-6) {
					continue;
				}
				double centerDist = Math.hypot((x0 + x1) * 0.5, (z0 + z1) * 0.5);
				boolean inner = farDist <= innerRadius + 1.0E-6;
				int rgb = inner ? innerRgb : outerRgb;
				float radial = 1.0f - (float) (centerDist / outerRadius);
				float band = SpellRenderPipelines.quantizeBand(0.20f + 0.80f * radial);
				float alpha = SCORCH_ALPHA * fade * (0.35f + 0.65f * band);
				if (alpha <= 0.002f) {
					continue;
				}
				float fx0 = (float) (cx + x0);
				float fx1 = (float) (cx + x1);
				float fz0 = (float) (cz + z0);
				float fz1 = (float) (cz + z1);
				// Upward (+Y) CCW winding: (x0,z0) -> (x0,z1) -> (x1,z1) -> (x1,z0).
				emitGlowCellVertex(vc, pose, fx0, cy, fz0, 0.5f, 0.5f, 0.0f, 1.0f, 0.0f,
						rgb, alpha, shaderMode);
				emitGlowCellVertex(vc, pose, fx0, cy, fz1, 0.5f, 0.5f, 0.0f, 1.0f, 0.0f,
						rgb, alpha, shaderMode);
				emitGlowCellVertex(vc, pose, fx1, cy, fz1, 0.5f, 0.5f, 0.0f, 1.0f, 0.0f,
						rgb, alpha, shaderMode);
				emitGlowCellVertex(vc, pose, fx1, cy, fz0, 0.5f, 0.5f, 0.0f, 1.0f, 0.0f,
						rgb, alpha, shaderMode);
				if (irisActive) {
					emitGlowCellVertex(vc, pose, fx0, cy, fz0, 0.5f, 0.5f, 0.0f, -1.0f, 0.0f,
							rgb, alpha, shaderMode);
					emitGlowCellVertex(vc, pose, fx1, cy, fz0, 0.5f, 0.5f, 0.0f, -1.0f, 0.0f,
							rgb, alpha, shaderMode);
					emitGlowCellVertex(vc, pose, fx1, cy, fz1, 0.5f, 0.5f, 0.0f, -1.0f, 0.0f,
							rgb, alpha, shaderMode);
					emitGlowCellVertex(vc, pose, fx0, cy, fz1, 0.5f, 0.5f, 0.0f, -1.0f, 0.0f,
							rgb, alpha, shaderMode);
				}
			}
		}
	}

	private static void emitGlowCellVertex(VertexConsumer vc, PoseStack.Pose pose,
			float x, float y, float z, float u, float v,
			float nx, float ny, float nz, int rgb, float alpha, boolean shaderMode) {
		SpellGeometryUtil.glowVertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, false, rgb, alpha);
	}

	// ------------------------------------------------------------------
	// Layer 4: Iris soft radial halo
	// ------------------------------------------------------------------

	private static void emitHaloQuad(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float halfSize, int rgb, float alpha,
			double[] basis, boolean shaderMode) {
		if (vc == null || halfSize <= 0.001f || alpha <= 0.001f) {
			return;
		}
		double rx = basis[3];
		double ry = basis[4];
		double rz = basis[5];
		double ux = basis[6];
		double uy = basis[7];
		double uz = basis[8];
		double nx = ry * uz - rz * uy;
		double ny = rz * ux - rx * uz;
		double nz = rx * uy - ry * ux;
		double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (nLen > 1.0E-8) {
			nx /= nLen;
			ny /= nLen;
			nz /= nLen;
		} else {
			nx = 0.0;
			ny = 1.0;
			nz = 0.0;
		}
		float[][] corners = {
				{ cx - (float) (rx * halfSize) - (float) (ux * halfSize),
						cy - (float) (ry * halfSize) - (float) (uy * halfSize),
						cz - (float) (rz * halfSize) - (float) (uz * halfSize), 0.0f, 1.0f },
				{ cx + (float) (rx * halfSize) - (float) (ux * halfSize),
						cy + (float) (ry * halfSize) - (float) (uy * halfSize),
						cz + (float) (rz * halfSize) - (float) (uz * halfSize), 1.0f, 1.0f },
				{ cx + (float) (rx * halfSize) + (float) (ux * halfSize),
						cy + (float) (ry * halfSize) + (float) (uy * halfSize),
						cz + (float) (rz * halfSize) + (float) (uz * halfSize), 1.0f, 0.0f },
				{ cx - (float) (rx * halfSize) + (float) (ux * halfSize),
						cy - (float) (ry * halfSize) + (float) (uy * halfSize),
						cz - (float) (rz * halfSize) + (float) (uz * halfSize), 0.0f, 0.0f }
		};
		for (int i = 0; i < 4; i++) {
			SpellGeometryUtil.glowVertex(vc, pose, corners[i][0], corners[i][1], corners[i][2],
					corners[i][3], corners[i][4], (float) nx, (float) ny, (float) nz,
					shaderMode, true, rgb, alpha);
		}
		for (int i : new int[] { 0, 3, 2, 1 }) {
			SpellGeometryUtil.glowVertex(vc, pose, corners[i][0], corners[i][1], corners[i][2],
					corners[i][3], corners[i][4], (float) -nx, (float) -ny, (float) -nz,
					shaderMode, true, rgb, alpha);
		}
	}

	// ------------------------------------------------------------------
	// Shared cube emitter (outward CCW faces, both Signs/Handedness)
	// ------------------------------------------------------------------

	private static void emitCube(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] ax, double[] ay, double[] az,
			float half, float alpha, float dissolve, boolean shaderMode,
			EffectVfxProfile profile, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ, int surfaceMode) {
		double[][] axes = { ax, ay, az };
		for (int face = 0; face < 6; face++) {
			int normalAxis = face / 2;
			double sign = (face & 1) == 0 ? 1.0 : -1.0;
			int uAxis = (normalAxis + 1) % 3;
			int vAxis = (normalAxis + 2) % 3;
			double[] n = axes[normalAxis];
			double[] u = axes[uAxis];
			double[] v = axes[vAxis];
			double nx = n[0] * sign;
			double ny = n[1] * sign;
			double nz = n[2] * sign;
			double ox = cx + nx * half;
			double oy = cy + ny * half;
			double oz = cz + nz * half;
			// Keep every face outward CCW: (edge1 x edge2) . outwardNormal > 0.
			double crossX = u[1] * v[2] - u[2] * v[1];
			double crossY = u[2] * v[0] - u[0] * v[2];
			double crossZ = u[0] * v[1] - u[1] * v[0];
			boolean outwardCcw = crossX * nx + crossY * ny + crossZ * nz >= 0.0;
			float[][] signs = outwardCcw
					? new float[][] { { -1, -1 }, { 1, -1 }, { 1, 1 }, { -1, 1 } }
					: new float[][] { { -1, -1 }, { -1, 1 }, { 1, 1 }, { 1, -1 } };
			for (int corner = 0; corner < 4; corner++) {
				double su = signs[corner][0] * half;
				double sv = signs[corner][1] * half;
				float x = (float) (ox + u[0] * su + v[0] * sv);
				float y = (float) (oy + u[1] * su + v[1] * sv);
				float z = (float) (oz + u[2] * su + v[2] * sv);
				float camFade = nearCameraAlpha(distToCam(x, y, z, camLocalX, camLocalY, camLocalZ));
				SpellGeometryUtil.vertex(vc, pose, x, y, z, 0.5f, 0.5f,
						(float) nx, (float) ny, (float) nz,
						shaderMode, profile, 1.0f, dissolve, 0.0f, alpha * camFade,
						emissive, scrollU, scrollV, 1.0f, surfaceMode);
			}
		}
	}

	static float distToCam(float x, float y, float z,
			double camLocalX, double camLocalY, double camLocalZ) {
		double dx = x - camLocalX;
		double dy = y - camLocalY;
		double dz = z - camLocalZ;
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	private static float easeInCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		return k * k * k;
	}

	private static float easeOutBack(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float c1 = 1.70158f;
		float c3 = c1 + 1.0f;
		float x = k - 1.0f;
		return 1.0f + c3 * x * x * x + c1 * x * x;
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}

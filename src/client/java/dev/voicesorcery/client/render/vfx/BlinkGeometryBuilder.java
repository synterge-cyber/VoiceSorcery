package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

/**
 * Phase R4 Blink Departure + Arrival geometry in the crisp Minecraft Dungeons /
 * Vanilla+ voxel and pixel-art style. The old smooth feathered ring / Fresnel
 * cylinder columns and slipstream ribbon are gone; Blink is assembled from
 * three Minecraft-native layers at the departure {@code (0,0,0)} and arrival
 * {@code (dx,dy,dz)} anchors:
 * <ol>
 *   <li>crisp flat 8-sided pixelated ground seals at {@code y + 0.04} with
 *       {@code innerR = 0.72 * extent}, {@code outerR = 0.86 * extent} and 8
 *       tiny orbiting 3D voxel gem nodes. The departure seal contracts
 *       {@code 1.05 -> 0.15} while Bayer-dissolving over {@code t = 0.00..0.45};
 *       the arrival seal snaps open with {@code easeOutBack}
 *       {@code 0.20 -> 1.08 -> 1.00} over {@code t = 0.08..0.25}, holds, then
 *       expands 18% while Bayer-dissolving over {@code t = 0.55..1.00},</li>
 *   <li>a crisp 5-frame vertical pixel-art warp-tear slash built from two
 *       narrow perpendicular vertical {@code SURFACE_PIXEL_ENERGY} planes
 *       ({@code height = 2.35 * clamp(weightScale, 0.85, 1.3)},
 *       {@code halfWidth = 0.36 * extent} pinching to {@code 0.03} across five
 *       crisp stepped 14 FPS frames, {@code u} mapped along vertical height),
 *       paired with a compact rotating faceted dual-cube flash core at waist
 *       height ({@code y + 1.0}) that pinches shut at departure and pops open
 *       at arrival (deep obsidian dark core for {@code vortex}/{@code rend}),</li>
 *   <li>Iris cull-safety: every flat seal band emits a reversed-winding
 *       back-face twin under {@code irisActive}, and the crossed vertical warp
 *       planes emit reversed-winding back faces with flipped normals.</li>
 * </ol>
 */
public final class BlinkGeometryBuilder {
	static final float DEFAULT_EXTENT = 1.25f;
	static final float ANCHOR_GROUND_Y_OFFSET = 0.04f;
	static final float WAIST_HEIGHT = 1.0f;
	static final float DEPARTURE_SEAL_END_T = 0.45f;
	static final float DEPARTURE_SEAL_START_SCALE = 1.05f;
	static final float DEPARTURE_SEAL_END_SCALE = 0.15f;
	static final float ARRIVAL_SEAL_START_T = 0.08f;
	static final float ARRIVAL_SEAL_OPEN_END_T = 0.25f;
	static final float ARRIVAL_SEAL_SNAP_START = 0.20f;
	static final float ARRIVAL_SEAL_SNAP_PEAK = 1.08f;
	static final float ARRIVAL_SEAL_SNAP_END = 1.00f;
	static final float ARRIVAL_SEAL_HOLD_END_T = 0.55f;
	static final float ARRIVAL_SEAL_EXPAND_GROWTH = 0.18f;
	static final float ARRIVAL_DISSOLVE_START_T = 0.55f;

	static final float SEAL_INNER_FACTOR = 0.72f;
	static final float SEAL_OUTER_FACTOR = 0.86f;
	static final int SEAL_SIDES = 8;
	static final int SEAL_NODE_COUNT = 8;
	static final float SEAL_ALPHA = 0.95f;
	static final float SEAL_NODE_BASE = 0.032f;
	static final float SEAL_NODE_EXTENT_FACTOR = 0.018f;
	static final float SEAL_NODE_MIN = 0.035f;
	static final float SEAL_NODE_MAX = 0.11f;
	static final float SEAL_NODE_WEIGHT_MIN = 0.80f;
	static final float SEAL_NODE_WEIGHT_MAX = 1.30f;
	static final float SEAL_NODE_ORBIT_RAD_PER_SEC = 1.10f;
	static final float SEAL_NODE_SPIN_RAD_PER_SEC = 1.35f;

	static final float WARP_HEIGHT_FACTOR = 2.35f;
	static final float WARP_WEIGHT_MIN = 0.85f;
	static final float WARP_WEIGHT_MAX = 1.30f;
	static final float WARP_HALF_WIDTH_FACTOR = 0.36f;
	static final float WARP_MIN_HALF_WIDTH = 0.03f;
	static final int WARP_FRAMES = 5;
	static final float WARP_TILE_LENGTH_FACTOR = 1.2f;
	static final float[] WARP_FRAME_WIDTH_MUL = { 1.00f, 0.68f, 0.42f, 0.20f, 0.0f };
	static final float WARP_SPIN_RAD_PER_SEC = 1.6f;
	static final float WARP_PLANE_ALPHA = 1.0f;

	static final float WARP_CORE_HALF_FACTOR = 0.26f;
	static final float WARP_CORE_INNER_SCALE = 0.68f;
	static final float CORE_ALPHA_ADDITIVE = 0.95f;
	static final float CORE_ALPHA_DARK = 0.93f;

	static final float ARRIVAL_NEAR_START = 0.55f;
	static final float ARRIVAL_NEAR_SPAN = 1.0f;

	private BlinkGeometryBuilder() {
	}

	// ------------------------------------------------------------------
	// Pure helpers (unit-testable)
	// ------------------------------------------------------------------

	static float resolvedExtent(double rawExtent) {
		if (!Double.isFinite(rawExtent) || rawExtent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.max(0.75, Math.min(FormVisualS2C.MAX_RADIUS, rawExtent));
	}

	static float sanitizeWeightScale(float weightScale) {
		if (!Float.isFinite(weightScale)) {
			return 1.0f;
		}
		return clamp(weightScale, 0.75f, 2.25f);
	}

	/** Extent including weight scale (legacy helper kept for scaling tests). */
	static float anchorRadius(double rawExtent, float weightScale) {
		return resolvedExtent(rawExtent) * sanitizeWeightScale(weightScale);
	}

	static float sealInnerRadius(double rawExtent) {
		return SEAL_INNER_FACTOR * resolvedExtent(rawExtent);
	}

	static float sealOuterRadius(double rawExtent) {
		return SEAL_OUTER_FACTOR * resolvedExtent(rawExtent);
	}

	static float departureSealScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		float p = SpellGeometryUtil.clamp01(t / DEPARTURE_SEAL_END_T);
		return SpellGeometryUtil.lerp(DEPARTURE_SEAL_START_SCALE, DEPARTURE_SEAL_END_SCALE,
				easeOutCubic(p));
	}

	static float departureSealDissolve(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		return SpellGeometryUtil.clamp01(t / DEPARTURE_SEAL_END_T);
	}

	/**
	 * Arrival seal radius factor: hidden before t=0.08, snaps open with
	 * easeOutBack 0.20 -> 1.08 -> 1.00 over t=0.08..0.25, holds until 0.55,
	 * then expands 18% through t=1.00 while dissolving.
	 */
	static float arrivalSealScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < ARRIVAL_SEAL_START_T) {
			return 0.0f;
		}
		if (t < ARRIVAL_SEAL_OPEN_END_T) {
			float p = (t - ARRIVAL_SEAL_START_T)
					/ (ARRIVAL_SEAL_OPEN_END_T - ARRIVAL_SEAL_START_T);
			return easeOutBack(p, ARRIVAL_SEAL_SNAP_START,
					ARRIVAL_SEAL_SNAP_PEAK, ARRIVAL_SEAL_SNAP_END);
		}
		if (t < ARRIVAL_SEAL_HOLD_END_T) {
			return 1.0f;
		}
		float p = (t - ARRIVAL_SEAL_HOLD_END_T)
				/ (1.0f - ARRIVAL_SEAL_HOLD_END_T);
		return 1.0f + ARRIVAL_SEAL_EXPAND_GROWTH * easeOutCubic(p);
	}

	static float arrivalSealDissolve(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= ARRIVAL_DISSOLVE_START_T) {
			return 0.0f;
		}
		return SpellGeometryUtil.clamp01(
				(t - ARRIVAL_DISSOLVE_START_T) / (1.0f - ARRIVAL_DISSOLVE_START_T));
	}

	/** Departure flash-core shrink factor: pinches shut over t=0..0.45. */
	static float departureCoreScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress / DEPARTURE_SEAL_END_T);
		return 1.0f - easeInCubic(t);
	}

	/** Arrival flash-core pop-open factor: pops in over t=0.08..0.25, holds, then shrinks. */
	static float arrivalCoreScale(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < ARRIVAL_SEAL_START_T) {
			return 0.0f;
		}
		if (t < ARRIVAL_SEAL_OPEN_END_T) {
			float p = (t - ARRIVAL_SEAL_START_T)
					/ (ARRIVAL_SEAL_OPEN_END_T - ARRIVAL_SEAL_START_T);
			return easeOutBack(p, ARRIVAL_SEAL_SNAP_START,
					ARRIVAL_SEAL_SNAP_PEAK, ARRIVAL_SEAL_SNAP_END);
		}
		if (t < ARRIVAL_DISSOLVE_START_T) {
			return 1.0f;
		}
		float p = (t - ARRIVAL_DISSOLVE_START_T) / (1.0f - ARRIVAL_DISSOLVE_START_T);
		return Math.max(0.0f, 1.0f - easeInCubic(p));
	}

	static float warpHalfWidth(double rawExtent, int frameIndex) {
		float base = WARP_HALF_WIDTH_FACTOR * resolvedExtent(rawExtent);
		int frame = Math.max(0, Math.min(WARP_FRAMES - 1, frameIndex));
		if (frame >= WARP_FRAMES - 1) {
			return WARP_MIN_HALF_WIDTH;
		}
		return Math.max(WARP_MIN_HALF_WIDTH, base * WARP_FRAME_WIDTH_MUL[frame]);
	}

	static float warpHeight(float weightScale) {
		return WARP_HEIGHT_FACTOR
				* clamp(sanitizeWeightScale(weightScale), WARP_WEIGHT_MIN, WARP_WEIGHT_MAX);
	}

	static float warpTileLength(float weightScale) {
		return WARP_TILE_LENGTH_FACTOR
				* clamp(sanitizeWeightScale(weightScale), WARP_WEIGHT_MIN, WARP_WEIGHT_MAX);
	}

	static float sealNodeHalfExtent(double rawExtent, float weightScale) {
		float base = clamp(SEAL_NODE_BASE + SEAL_NODE_EXTENT_FACTOR * resolvedExtent(rawExtent),
				SEAL_NODE_MIN, SEAL_NODE_MAX);
		return base * clamp(sanitizeWeightScale(weightScale),
				SEAL_NODE_WEIGHT_MIN, SEAL_NODE_WEIGHT_MAX);
	}

	static float warpCoreHalfExtent(double rawExtent, float weightScale) {
		return WARP_CORE_HALF_FACTOR * resolvedExtent(rawExtent)
				* clamp(sanitizeWeightScale(weightScale), WARP_WEIGHT_MIN, WARP_WEIGHT_MAX);
	}

	static float ringBandWidth(double rawExtent, float weightScale) {
		float base = resolvedExtent(rawExtent);
		return clamp(0.05f + base * 0.025f, 0.05f, 0.45f)
				* clamp(sanitizeWeightScale(weightScale), 0.75f, 2.25f);
	}

	/** First-person safe arrival flash/core near-camera attenuation. */
	static float arrivalCameraFade(double distToCam) {
		return SpellGeometryUtil.clamp01((float) ((distToCam - ARRIVAL_NEAR_START) / ARRIVAL_NEAR_SPAN));
	}

	static float steppedTime(float ageSec) {
		if (!Float.isFinite(ageSec) || ageSec < 0.0f) {
			ageSec = 0.0f;
		}
		return (float) (Math.floor(ageSec * 14.0) / 14.0);
	}

	static int departureWarpFrame(float ageSec) {
		return Math.min(WARP_FRAMES - 1,
				Math.max(0, (int) Math.floor(steppedTime(ageSec) * 14.0f)));
	}

	static int arrivalWarpFrame(float ageSec, float durationSec) {
		float startSec = ARRIVAL_SEAL_START_T * Math.max(0.01f, durationSec);
		int frame = (int) Math.floor((steppedTime(ageSec) - startSec) * 14.0f);
		return Math.max(0, Math.min(WARP_FRAMES - 1, frame));
	}

	static float departureWarpDissolve(float progress) {
		return departureSealDissolve(progress);
	}

	static float arrivalWarpDissolve(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= ARRIVAL_SEAL_START_T) {
			return 0.0f;
		}
		return SpellGeometryUtil.clamp01(
				(t - ARRIVAL_SEAL_START_T) / (ARRIVAL_SEAL_HOLD_END_T - ARRIVAL_SEAL_START_T));
	}

	// ------------------------------------------------------------------
	// Entry points
	// ------------------------------------------------------------------

	public static void buildBlink(VertexConsumer shellVc, VertexConsumer coreVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			VfxDetail detail, boolean irisActive) {
		buildBlink(shellVc, coreVc, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, detail, irisActive);
	}

	/**
	 * Full Phase R4 entry point with an explicit pixel-plane consumer for the
	 * Iris/fallback split pass (thresholded pre-tinted RGBA mask copy on the
	 * crossed vertical warp-tear planes while seals/node gems/cores use the
	 * clean solid surface).
	 */
	public static void buildBlink(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer pixelPlaneVc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			VfxDetail detail, boolean irisActive) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer core = coreVc != null ? coreVc : shellVc;
		VertexConsumer pixelVc = pixelPlaneVc != null ? pixelPlaneVc : shellVc;
		EffectVfxProfile profile = item.profile() == null
				? EffectVfxRegistry.FALLBACK : item.profile();
		float ws = sanitizeWeightScale(item.weightScale());
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ageSec = Math.max(0.0f, item.ageSeconds());
		float durationSec = Math.max(0.01f, item.durationSeconds());
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float extent = resolvedExtent(item.radius());
		double arrivalX = item.dx();
		double arrivalY = item.dy();
		double arrivalZ = item.dz();
		double distance = Math.sqrt(arrivalX * arrivalX + arrivalY * arrivalY + arrivalZ * arrivalZ);
		boolean hasArrival = distance > 0.05;
		float seed = (float) (item.visualId() % 997L) * 0.173f + 0.37f;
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
		// SURFACE_PIXEL_ENERGY maps u along vertical height; the fragment shader
		// scrolls forward along u in custom mode, fallback CPU-steps the same.
		float pixelScrollU = shaderMode ? 0.0f : steppedScrollU - 1.4f * stepTime;
		float pixelScrollV = 0.0f;

		// ---------- Departure anchor ----------
		float depDissolve = departureSealDissolve(t);
		float depSealScale = departureSealScale(t);
		if (t < DEPARTURE_SEAL_END_T && depSealScale > 0.001f) {
			emitSeal(shellVc, pose, 0.0, ANCHOR_GROUND_Y_OFFSET, 0.0, extent, ws,
					depSealScale, SEAL_ALPHA, depDissolve, ageSec, item.visualId(),
					shaderMode, profile, steppedScrollU, steppedScrollV, emissive,
					camLocalX, camLocalY, camLocalZ, irisActive);
		}
		float depWarpDissolve = departureWarpDissolve(t);
		if (t < DEPARTURE_SEAL_END_T && depWarpDissolve < 0.999f) {
			int frame = departureWarpFrame(ageSec);
			float halfWidth = warpHalfWidth(item.radius(), frame);
			emitWarpSlash(pixelVc, pose, 0.0, ANCHOR_GROUND_Y_OFFSET, 0.0,
					extent, ws, halfWidth, warpHeight(ws),
					steppedTime(ageSec) * WARP_SPIN_RAD_PER_SEC + seed,
					WARP_PLANE_ALPHA, depWarpDissolve, shaderMode, profile,
					pixelScrollU, pixelScrollV, emissive,
					camLocalX, camLocalY, camLocalZ, irisActive);
		}
		float depCoreScale = departureCoreScale(t);
		if (t < DEPARTURE_SEAL_END_T && depCoreScale > 0.002f) {
			float half = warpCoreHalfExtent(item.radius(), ws) * depCoreScale;
			float coreAlpha = additive ? CORE_ALPHA_ADDITIVE : CORE_ALPHA_DARK;
			double yaw = ageSec * 3.2 + seed;
			double pitch = ageSec * 2.1 + 0.5;
			emitDualCube(core, pose, 0.0, WAIST_HEIGHT, 0.0, half, yaw, pitch,
					coreAlpha, depDissolve, shaderMode, profile,
					steppedScrollU, steppedScrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}

		// ---------- Arrival anchor ----------
		if (hasArrival) {
			float arrivalDissolve = arrivalSealDissolve(t);
			float arrivalSeal = arrivalSealScale(t);
			if (arrivalSeal > 0.001f && arrivalDissolve < 0.999f) {
				emitSeal(shellVc, pose, (float) arrivalX,
						(float) arrivalY + ANCHOR_GROUND_Y_OFFSET, (float) arrivalZ,
						extent, ws, arrivalSeal, SEAL_ALPHA, arrivalDissolve,
						-ageSec + 0.4f, item.visualId() + 0x51A7L,
						shaderMode, profile, steppedScrollU, steppedScrollV, emissive,
						camLocalX, camLocalY, camLocalZ, irisActive);
			}
			float arrWarpDissolve = arrivalWarpDissolve(t);
			if (t >= ARRIVAL_SEAL_START_T && t < ARRIVAL_SEAL_HOLD_END_T
					&& arrWarpDissolve < 0.999f) {
				int frame = arrivalWarpFrame(ageSec, durationSec);
				float halfWidth = warpHalfWidth(item.radius(), frame);
				emitWarpSlash(pixelVc, pose, (float) arrivalX,
						(float) arrivalY + ANCHOR_GROUND_Y_OFFSET, (float) arrivalZ,
						extent, ws, halfWidth, warpHeight(ws),
						-steppedTime(ageSec) * WARP_SPIN_RAD_PER_SEC + seed + 0.7f,
						WARP_PLANE_ALPHA, arrWarpDissolve, shaderMode, profile,
						pixelScrollU, pixelScrollV, emissive,
						camLocalX, camLocalY, camLocalZ, irisActive);
			}
			float arrivalCore = arrivalCoreScale(t);
			if (arrivalCore > 0.002f) {
				float half = warpCoreHalfExtent(item.radius(), ws) * arrivalCore;
				float coreAlpha = additive ? CORE_ALPHA_ADDITIVE : CORE_ALPHA_DARK;
				double yaw = -ageSec * 3.2 + seed + 0.8;
				double pitch = ageSec * 2.1 + 0.9;
				emitDualCube(core, pose, arrivalX, arrivalY + WAIST_HEIGHT, arrivalZ,
						half, yaw, pitch, coreAlpha, arrivalDissolve,
						shaderMode, profile, steppedScrollU, steppedScrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	// ------------------------------------------------------------------
	// Layer 1: octagonal pixel-art ground seals + orbiting voxel nodes
	// ------------------------------------------------------------------

	private static void emitSeal(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, float extent, float weightScale,
			float sealScale, float alpha, float dissolve, float ageSec, long seedId,
			boolean shaderMode, EffectVfxProfile profile, float scrollU, float scrollV,
			float emissive, double camLocalX, double camLocalY, double camLocalZ,
			boolean irisActive) {
		if (vc == null || alpha <= 0.002f || sealScale <= 0.001f) {
			return;
		}
		float innerR = SEAL_INNER_FACTOR * extent * sealScale;
		float outerR = SEAL_OUTER_FACTOR * extent * sealScale;
		if (outerR <= innerR + 0.001f) {
			return;
		}
		float spin = steppedTime(ageSec) * 0.45f + seedId * 0.21f;
		emitOctagonalSealBand(vc, pose, cx, cy, cz, innerR, outerR,
				SEAL_SIDES, spin, alpha, dissolve, shaderMode, profile,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ, irisActive);
		float nodeHalf = sealNodeHalfExtent(extent, weightScale)
				* clamp(sealScale, 0.60f, 1.15f);
		emitSealNodeCubes(vc, pose, cx, cy, cz, outerR, nodeHalf,
				SEAL_NODE_COUNT, spin, ageSec, seedId,
				alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
	}

	private static void emitOctagonalSealBand(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, float innerR, float outerR,
			int sides, float spin, float alpha, float dissolve,
			boolean shaderMode, EffectVfxProfile profile, float scrollU, float scrollV,
			float emissive, double camLocalX, double camLocalY, double camLocalZ,
			boolean irisActive) {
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
			for (int corner = 0; corner < 4; corner++) {
				emitSealVertex(vc, pose, corners[corner], us[corner], 0.5f,
						0.0f, 1.0f, 0.0f, alpha, dissolve, shaderMode, profile,
						scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
			}
			if (irisActive) {
				int[] backOrder = { 0, 3, 2, 1 };
				for (int corner : backOrder) {
					emitSealVertex(vc, pose, corners[corner], us[corner], 0.5f,
							0.0f, -1.0f, 0.0f, alpha, dissolve, shaderMode, profile,
							scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
				}
			}
		}
	}

	private static void emitSealVertex(VertexConsumer vc, PoseStack.Pose pose,
			float[] corner, float u, float v, float nx, float ny, float nz,
			float alpha, float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		float camFade = arrivalCameraFade(distToCam(corner[0], corner[1], corner[2],
				camLocalX, camLocalY, camLocalZ));
		SpellGeometryUtil.vertex(vc, pose, corner[0], corner[1], corner[2], u, v,
				nx, ny, nz, shaderMode, profile, 0.62f, dissolve, 0.0f,
				alpha * camFade, emissive, scrollU, scrollV, 0.0f,
				SpellGeometryUtil.SURFACE_HOOP);
	}

	private static void emitSealNodeCubes(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, float ringRadius, float halfExtent,
			int count, float baseSpin, float ageSec, long seedId,
			float alpha, float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || count <= 0 || halfExtent <= 0.0015f || alpha <= 0.002f) {
			return;
		}
		for (int i = 0; i < count; i++) {
			double angle = baseSpin + ageSec * SEAL_NODE_ORBIT_RAD_PER_SEC
					+ (Math.PI * 2.0 * i) / count;
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double nodeX = cx + cos * ringRadius;
			double nodeZ = cz + sin * ringRadius;
			double yaw = ageSec * SEAL_NODE_SPIN_RAD_PER_SEC + i * 0.7 + seedId * 0.11;
			double pitch = ageSec * 0.9 + i * 0.35;
			double[][] axes = rotatedAxes(yaw, pitch, i * 0.45);
			int surfaceMode = (i & 1) == 0
					? SpellGeometryUtil.SURFACE_GLOW_CORE : SpellGeometryUtil.SURFACE_HOOP;
			emitCube(vc, pose, nodeX, cy, nodeZ, axes[0], axes[1], axes[2],
					halfExtent, alpha, dissolve, shaderMode, profile,
					scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ, surfaceMode);
		}
	}

	// ------------------------------------------------------------------
	// Layer 2: 5-frame vertical pixel-art warp-tear slash
	// ------------------------------------------------------------------

	private static void emitWarpSlash(VertexConsumer vc, PoseStack.Pose pose,
			double cx, float bottomY, double cz, float extent, float weightScale,
			float halfWidth, float height, float spin, float baseAlpha,
			float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ,
			boolean irisActive) {
		if (vc == null || halfWidth <= 0.001f || height <= 0.002f || baseAlpha <= 0.002f) {
			return;
		}
		float topY = bottomY + height;
		float tileLength = warpTileLength(weightScale);
		float uTop = height / tileLength;
		// Two perpendicular narrow vertical planes crossed along the Y axis.
		emitWarpPlane(vc, pose, cx, bottomY, topY, cz, spin, halfWidth, uTop, baseAlpha,
				dissolve, shaderMode, profile, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ, irisActive);
		emitWarpPlane(vc, pose, cx, bottomY, topY, cz, spin + (float) (Math.PI * 0.5),
				halfWidth, uTop, baseAlpha, dissolve, shaderMode, profile,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ, irisActive);
	}

	private static void emitWarpPlane(VertexConsumer vc, PoseStack.Pose pose,
			double cx, float bottomY, float topY, double cz, float spin,
			float halfWidth, float uTop, float baseAlpha, float dissolve,
			boolean shaderMode, EffectVfxProfile profile, float scrollU, float scrollV,
			float emissive, double camLocalX, double camLocalY, double camLocalZ,
			boolean irisActive) {
		double wx = Math.cos(spin);
		double wz = Math.sin(spin);
		// Normal = width x up for the vertical plane; CCW corners below.
		double nx = wz;
		double ny = 0.0;
		double nz = -wx;
		float lx = (float) (cx - wx * halfWidth);
		float lz = (float) (cz - wz * halfWidth);
		float rx = (float) (cx + wx * halfWidth);
		float rz = (float) (cz + wz * halfWidth);
		float fNx = (float) nx;
		float fNy = 0.0f;
		float fNz = (float) nz;
		emitWarpVertex(vc, pose, lx, bottomY, lz, 0.0f, 0.0f,
				fNx, fNy, fNz, baseAlpha, dissolve, shaderMode, profile,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		emitWarpVertex(vc, pose, lx, topY, lz, uTop, 0.0f,
				fNx, fNy, fNz, baseAlpha, dissolve, shaderMode, profile,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		emitWarpVertex(vc, pose, rx, topY, rz, uTop, 1.0f,
				fNx, fNy, fNz, baseAlpha, dissolve, shaderMode, profile,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		emitWarpVertex(vc, pose, rx, bottomY, rz, 0.0f, 1.0f,
				fNx, fNy, fNz, baseAlpha, dissolve, shaderMode, profile,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		if (irisActive) {
			// Reversed-winding back face with flipped normal so the crossed
			// vertical planes survive backface-culled Iris particle pipelines.
			emitWarpVertex(vc, pose, lx, bottomY, lz, 0.0f, 0.0f,
					-fNx, -fNy, -fNz, baseAlpha, dissolve, shaderMode, profile,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
			emitWarpVertex(vc, pose, rx, bottomY, rz, 0.0f, 1.0f,
					-fNx, -fNy, -fNz, baseAlpha, dissolve, shaderMode, profile,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
			emitWarpVertex(vc, pose, rx, topY, rz, uTop, 1.0f,
					-fNx, -fNy, -fNz, baseAlpha, dissolve, shaderMode, profile,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
			emitWarpVertex(vc, pose, lx, topY, lz, uTop, 0.0f,
					-fNx, -fNy, -fNz, baseAlpha, dissolve, shaderMode, profile,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		}
	}

	private static void emitWarpVertex(VertexConsumer vc, PoseStack.Pose pose,
			float x, float y, float z, float u, float v,
			float nx, float ny, float nz, float alpha, float dissolve,
			boolean shaderMode, EffectVfxProfile profile, float scrollU, float scrollV,
			float emissive, double camLocalX, double camLocalY, double camLocalZ) {
		float camFade = arrivalCameraFade(distToCam(x, y, z, camLocalX, camLocalY, camLocalZ));
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, 0.0f, dissolve, 0.0f, alpha * camFade,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_PIXEL_ENERGY);
	}

	// ------------------------------------------------------------------
	// Compact rotating faceted dual-cube flash core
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
				halfExtent * WARP_CORE_INNER_SCALE, alpha * 0.92f, dissolve,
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
				float camFade = arrivalCameraFade(distToCam(x, y, z,
						camLocalX, camLocalY, camLocalZ));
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

	private static float easeOutBack(float p, float start, float peak, float end) {
		float k = SpellGeometryUtil.clamp01(p);
		float peakAt = 0.55f;
		if (k <= peakAt) {
			float u = k / peakAt;
			return start + (peak - start) * easeOutCubic(u);
		}
		float u = (k - peakAt) / (1.0f - peakAt);
		return peak + (end - peak) * SpellGeometryUtil.smoothstep(u);
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}

package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

/**
 * Procedural Phase R3 Beam geometry in the crisp Minecraft Dungeons / Vanilla+
 * voxel and pixel-art style. Every smooth cylinder, helix ribbon and UV sphere
 * from the old beam is gone; the beam is assembled from five crisp layers:
 * <ol>
 *   <li>a slender {@code 0.052 * weightScale} 4-sided beacon core prism with a
 *       soft muzzle taper (pure incandescent coreColor for additive Effects,
 *       or a razor-sharp obsidian void core for vortex/rend),</li>
 *   <li>a SINGLE pair of perpendicular rotating {@code X}-crossed
 *       {@code SURFACE_PIXEL_ENERGY} planes at {@code halfWidth = 0.34 *
 *       weightScale} (no 4-plane stack): {@code u} runs along beam length
 *       ({@code s / (1.6 * ws)}) so horizontal mask lanes become long 0.4-1.0
 *       block energy dashes and {@code v} spans {@code 0..1} across width
 *       (snapped to 16 chunky texels), 14 FPS stepped, always additive,
 *       sparse hard-cut dashes with Bayer dissolve,</li>
 *   <li>a crisp pixelated octagonal muzzle ring
 *       ({@code innerR = 0.30*ws}, {@code outerR = 0.365*ws}, visible band
 *       {@code ~0.057*ws} blocks ~1 vanilla pixel, downscaled 0.50x in first
 *       person) carrying 8-12 tiny glowing 3D voxel gem nodes
 *       ({@code halfExtent = 0.026*ws}) evenly pinned at {@code r = 0.365*ws}
 *       and slowly orbiting around {@code forward}, alternating coreColor and
 *       midColor, and</li>
 *   <li>a faceted rotating nested-cube impact crystal / starburst at the
 *       endpoint (no UV sphere). There is no duplicate impact ring and no
 *       floor bounce pool.</li>
 * </ol>
 *
 * <p>The geometry keeps the singularity-safe orthonormal beam basis, the
 * {@code clamp(0.75 + 0.12 * weight, 0.75, 2.25)} weight scale and the
 * first-person client-side hand offset: in first person the visual start is
 * shifted to the caster's main arm and the visual direction converges onto
 * the true endpoint, with a point-blank clamp so wall casts never invert.
 * Near-camera alpha attenuation keeps first-person casting from blinding the
 * viewport. Sub-tick 3D motion stays smooth while texture scrolling snaps at
 * 14 FPS.
 */
public final class BeamGeometryBuilder {
	// ----- Layer 1: slender 4-sided beacon core prism -----
	static final float CORE_RADIUS_FACTOR = 0.052f;
	static final float CORE_ALPHA = 0.94f;
	static final float DARK_CORE_ALPHA = 0.92f;
	static final float CORE_SPIN_DEGREES_PER_SEC = 220.0f;
	static final float CORE_MUZZLE_TAPER_START = 0.35f;
	static final float CORE_MUZZLE_TAPER_LENGTH = 0.7f;
	static final float CORE_MUZZLE_TAPER_END = 1.0f;

	// ----- Layer 2: single pair of rotating X-crossed pixel-energy planes -----
	static final float PLANE_HALF_WIDTH_FACTOR = 0.34f;
	static final float PLANE_TILE_LENGTH_FACTOR = 1.6f;
	static final float PLANE_PRIMARY_ALPHA = 1.0f;
	static final float PLANE_SPIN_RAD_PER_SEC = (float) Math.toRadians(75.0);
	static final float PLANE_WIDTH_START = 0.20f;
	static final float PLANE_DISSOLVE_GROWTH = 0.15f;
	static final float PLANE_PIXEL_RESOLUTION = 32.0f;
	static final float PLANE_V_TEXEL_RESOLUTION = 16.0f;

	// ----- Layer 3: crisp pixel rings + orbiting 3D voxel node gems -----
	static final float RING_INNER_FACTOR = 0.30f;
	static final float RING_OUTER_FACTOR = 0.365f;
	static final float RING_THICKNESS_FACTOR = 0.008f;
	static final float RING_NODE_RADIUS_FACTOR = 0.365f;
	static final float RING_NODE_HALF_EXTENT_FACTOR = 0.026f;
	static final int RING_NODE_COUNT_FULL = 10;
	static final int RING_NODE_COUNT_REDUCED = 8;
	static final float RING_NODE_ORBIT_RAD_PER_SEC = 0.85f;
	static final float RING_NODE_SPIN_RAD_PER_SEC = 1.35f;
	static final float RING_DISSOLVE_GROWTH = 0.22f;
	static final float FRAME_ALPHA = 0.95f;
	static final float FIRST_PERSON_WEIGHT_CAP = 1.35f;
	static final float FIRST_PERSON_FRAME_SCALE = 0.50f;

	// ----- Layer 4: faceted dual-cube impact crystal -----
	static final float IMPACT_CRYSTAL_HALF_EXTENT_FACTOR = 0.20f;
	static final float IMPACT_CRYSTAL_INNER_SCALE = 0.68f;

	// ----- Iris soft RGBA halo (pure-white radial textures/vfx/glow.png) -----
	static final float HALO_RIBBON_HALF_WIDTH_FACTOR = 0.24f;
	static final float HALO_RIBBON_ALPHA = 0.24f;
	static final float HALO_RIBBON_END_FADE_BLOCKS = 0.6f;
	static final float HALO_QUAD_HALF_SIZE_FACTOR = 0.72f;
	static final float HALO_QUAD_ALPHA = 0.28f;

	// ----- First-person hand offset + near-camera safety -----
	static final float MUZZLE_OFFSET_BLOCKS = 0.65f;
	static final float FIRST_PERSON_FORWARD_OFFSET = 0.55f;
	static final float FIRST_PERSON_ARM_RIGHT_OFFSET = 0.32f;
	static final float FIRST_PERSON_ARM_DOWN_OFFSET = 0.24f;
	static final float FIRST_PERSON_POINT_BLANK_SPAN = 1.25f;
	static final float FIRST_PERSON_CAMERA_RADIUS = 1.0f;
	static final float NEAR_CAMERA_START = 0.45f;
	static final float NEAR_CAMERA_SPAN = 1.15f;

	// ----- 3-phase sub-tick lifecycle -----
	static final float SNAP_IN_END = 0.11f;
	static final float SUSTAIN_END = 0.60f;
	static final float DISSOLVE_SPAN = 0.40f;
	static final float LENGTH_EXTEND_SECONDS = 0.05f;
	static final float LENGTH_EXTEND_START = 0.15f;
	static final float MUZZLE_POP_START = 0.15f;
	static final float MUZZLE_POP_PEAK = 1.12f;
	static final float CORE_PUNCH_START = 0.25f;
	static final float CORE_PUNCH_PEAK = 1.18f;
	static final float SUSTAIN_PULSE_AMOUNT = 0.04f;
	static final float SUSTAIN_PULSE_FREQUENCY = 28.0f;
	static final float TEXTURE_FPS = 14.0f;
	static final float PLANE_RAMP_BAND = 0.72f;

	private BeamGeometryBuilder() {
	}

	// ------------------------------------------------------------------
	// Public draw entry points (legacy overloads kept compatible)
	// ------------------------------------------------------------------

	public static void buildBeam(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildBeam(vc, vc, null, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, Double.NaN, Double.NaN, detail);
	}

	public static void buildBeam(VertexConsumer shellVc, VertexConsumer coreVc, VertexConsumer bloomGlowVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildBeam(shellVc, coreVc, bloomGlowVc, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, Double.NaN, Double.NaN, detail);
	}

	public static void buildBeam(VertexConsumer shellVc, VertexConsumer coreVc, VertexConsumer bloomGlowVc,
			VertexConsumer bounceGlowVc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			double midpointGroundY, double impactGroundY, VfxDetail detail) {
		boolean firstPersonSelf = isFirstPersonCameraLocal(camLocalX, camLocalY, camLocalZ);
		buildBeam(shellVc, coreVc, bloomGlowVc, bounceGlowVc, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, midpointGroundY, impactGroundY, detail,
				false, firstPersonSelf, 1, null);
	}

	/**
	 * Full Phase R3 entry point. In vanilla mode {@code bloomGlowVc} stays
	 * unused (the offscreen SpellBloomRenderer capture owns bloom). When
	 * {@code irisActive} and {@code detail == FULL}, {@code bloomGlowVc} carries
	 * the dedicated soft RGBA halo consumer bound to pure-white radial
	 * {@code textures/vfx/glow.png} through the translucent particle route.
	 */
	public static void buildBeam(VertexConsumer shellVc, VertexConsumer coreVc, VertexConsumer bloomGlowVc,
			VertexConsumer bounceGlowVc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			double midpointGroundY, double impactGroundY, VfxDetail detail,
			boolean irisActive, boolean firstPersonSelf, int mainArmSide, double[] cameraBasis) {
		buildBeam(shellVc, coreVc, bloomGlowVc, bounceGlowVc, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, midpointGroundY, impactGroundY, detail,
				irisActive, firstPersonSelf, mainArmSide, cameraBasis, shellVc);
	}

	/**
	 * Full Phase R3 entry point with an explicit pixel-plane consumer for the
	 * Iris/fallback split pass (thresholded pre-tinted RGBA mask copy while
	 * solid core/ring/flare geometry uses the clean white surface).
	 */
	public static void buildBeam(VertexConsumer shellVc, VertexConsumer coreVc, VertexConsumer bloomGlowVc,
			VertexConsumer bounceGlowVc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ,
			double midpointGroundY, double impactGroundY, VfxDetail detail,
			boolean irisActive, boolean firstPersonSelf, int mainArmSide, double[] cameraBasis,
			VertexConsumer pixelPlaneVc) {
		if (item == null || shellVc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile() == null
				? EffectVfxRegistry.FALLBACK : item.profile();
		VertexConsumer safePixelPlaneVc = pixelPlaneVc != null ? pixelPlaneVc : shellVc;
		double dx = item.dx();
		double dy = item.dy();
		double dz = item.dz();
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (length < 0.02) {
			return;
		}
		VertexConsumer coreConsumer = coreVc != null ? coreVc : shellVc;
		VertexConsumer outerConsumer = shellVc;
		float ws = sanitizeWeightScale(item.weightScale());
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float durationSec = Math.max(0.01f, item.durationSeconds());
		float ageSec = Math.max(0.0f, item.ageSeconds());
		float t = SpellGeometryUtil.clamp01(ageSec / durationSec);
		boolean additiveCore = profile != null && profile.additive();

		// Texture scrolling snaps at 14 FPS while geometry keeps smooth sub-tick motion.
		float stepTime = steppedTime(ageSec);
		float steppedScrollU;
		float steppedScrollV;
		if (profile != null) {
			if (shaderMode) {
				steppedScrollU = (float) (profile.scrollU() * stepTime);
				steppedScrollV = (float) (profile.scrollV() * stepTime);
			} else {
				// Vanilla/Iris fallback has one sampler: CPU-step its combined scroll.
				steppedScrollU = (float) ((profile.scrollU() + profile.secondaryScrollU() * 0.6) * stepTime);
				steppedScrollV = (float) ((profile.scrollV() + profile.secondaryScrollV() * 0.6) * stepTime);
			}
		} else {
			steppedScrollU = Float.isFinite(scrollU) ? scrollU : 0.0f;
			steppedScrollV = Float.isFinite(scrollV) ? scrollV : 0.0f;
		}
		// Pixel-energy planes now map u along the beam length and v across the
		// width. Custom-shader mode scrolls purely forward along u in the
		// fragment shader (vec2(-stepTime * 1.4, 0.0)); fallback/Iris modes
		// CPU-step the same forward-only shift with zero sideways lane drift.
		float pixelPlaneScrollU = shaderMode ? 0.0f : steppedScrollU - 1.4f * stepTime;
		float pixelPlaneScrollV = 0.0f;

		// First-person hand offset converging onto the true endpoint.
		double[] startOffset = resolveVisualStart(dx, dy, dz, length,
				firstPersonSelf, mainArmSide, cameraBasis);
		double sx = startOffset[0];
		double sy = startOffset[1];
		double sz = startOffset[2];
		double vx = dx - sx;
		double vy = dy - sy;
		double vz = dz - sz;
		double visualLength = Math.sqrt(vx * vx + vy * vy + vz * vz);
		if (visualLength < 1.0E-4) {
			sx = sy = sz = 0.0;
			vx = dx;
			vy = dy;
			vz = dz;
			visualLength = length;
		}
		double[] visualBasis = SpellGeometryUtil.orthonormalBasis(vx, vy, vz);

		float lengthReveal;
		float coreRadiusMul;
		float planeWidthMul;
		float dissolve;
		float frameScale;
		float frameAlpha;
		if (t < SNAP_IN_END) {
			float p = SpellGeometryUtil.clamp01(t / SNAP_IN_END);
			float lengthP = SpellGeometryUtil.clamp01(ageSec / LENGTH_EXTEND_SECONDS);
			lengthReveal = SpellGeometryUtil.lerp(LENGTH_EXTEND_START, 1.0f, easeOutCubic(lengthP));
			coreRadiusMul = easeOutBack(p, CORE_PUNCH_START, CORE_PUNCH_PEAK, 1.0f);
			planeWidthMul = SpellGeometryUtil.lerp(PLANE_WIDTH_START, 1.0f,
					SpellGeometryUtil.smoothstep(p));
			frameScale = easeOutBack(p, MUZZLE_POP_START, MUZZLE_POP_PEAK, 1.0f);
			frameAlpha = SpellGeometryUtil.lerp(0.35f, 1.0f, SpellGeometryUtil.smoothstep(p));
			dissolve = 0.0f;
		} else if (t < SUSTAIN_END) {
			lengthReveal = 1.0f;
			// Subtle crisp sustain pulse: 1.0 + 0.04 * sin(ageSec * 28.0).
			coreRadiusMul = 1.0f + SUSTAIN_PULSE_AMOUNT
					* (float) Math.sin(ageSec * SUSTAIN_PULSE_FREQUENCY);
			planeWidthMul = 1.0f;
			frameScale = 1.0f;
			frameAlpha = 1.0f;
			dissolve = 0.0f;
		} else {
			float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
			lengthReveal = 1.0f;
			coreRadiusMul = 1.0f - easeInCubic(p);
			planeWidthMul = 1.0f + PLANE_DISSOLVE_GROWTH * p;
			dissolve = p;
			frameScale = 1.0f + RING_DISSOLVE_GROWTH * p;
			frameAlpha = SpellGeometryUtil.clamp01(1.0f - p);
		}

		float currentLength = Math.max(0.001f, (float) (visualLength * lengthReveal));
		float rCore = CORE_RADIUS_FACTOR * ws * coreRadiusMul;
		int visualIdSalt = (int) (item.visualId() & 0xFFFFL);

		// Layer 1: 4-sided beacon core prism with gentle muzzle taper.
		if (rCore > 0.0012f) {
			float coreAlpha = additiveCore ? CORE_ALPHA : DARK_CORE_ALPHA;
			float coreSpin = ageSec * (float) Math.toRadians(CORE_SPIN_DEGREES_PER_SEC)
					+ item.visualId() * 0.27f;
			emitCorePrism(coreConsumer, pose, sx, sy, sz, visualBasis, currentLength, rCore,
					coreSpin, coreAlpha, shaderMode, profile, steppedScrollU, steppedScrollV,
					emissive, camLocalX, camLocalY, camLocalZ);
		}

		// Layer 2: a SINGLE pair of perpendicular rotating X-crossed pixel-energy
		// planes (no 4-plane double stack). Always additive, even for vortex/rend.
		// u runs along the beam length and v across the plane width so mask
		// horizontal lanes render as crisp forward-flowing pixel dashes.
		// In Iris/fallback mode (shaderMode == false), the split pass binds the
		// thresholded pre-tinted RGBA mask copy on the dedicated pixelPlaneVc and
		// this geometry supplies CPU-stepped 14 FPS forward-only UVs.
		emitPixelXPlanes(safePixelPlaneVc, pose, sx, sy, sz, visualBasis, currentLength, ws,
				planeWidthMul, ageSec, item.visualId(), visualIdSalt, profile, shaderMode,
				dissolve, pixelPlaneScrollU, pixelPlaneScrollV, emissive,
				camLocalX, camLocalY, camLocalZ, detail, irisActive);

		// Layer 3: crisp pixelated octagonal muzzle ring + orbiting 3D voxel
		// node gems. The beam intentionally carries only the start/muzzle ring;
		// no duplicate ring is emitted at the endpoint.
		float muzzleWs = firstPersonSelf
				? Math.min(ws, FIRST_PERSON_WEIGHT_CAP) * FIRST_PERSON_FRAME_SCALE
				: ws;
		muzzleWs *= frameScale;
		emitRingAssembly(outerConsumer, pose, sx, sy, sz, visualBasis, muzzleWs,
				ageSec, item.visualId(), frameAlpha, dissolve, shaderMode, profile,
				steppedScrollU, steppedScrollV, emissive,
				camLocalX, camLocalY, camLocalZ, detail, irisActive);
		float impactWs = ws * frameScale;

		// Layer 4: faceted dual-cube voxel impact crystal (no UV sphere).
		float crystalScale = 1.0f - 0.65f * dissolve;
		float crystalHalfExtent = IMPACT_CRYSTAL_HALF_EXTENT_FACTOR * ws * crystalScale;
		if (crystalHalfExtent > 0.0015f) {
			float crystalAlpha = (additiveCore ? CORE_ALPHA : DARK_CORE_ALPHA)
					* SpellGeometryUtil.clamp01(1.0f - dissolve);
			float crystalSpin = ageSec * 2.4f + item.visualId() * 0.37f;
			emitVoxelCrystal(coreConsumer, pose, dx, dy, dz, visualBasis,
					crystalHalfExtent, crystalSpin, crystalAlpha, dissolve, shaderMode,
					profile, steppedScrollU, steppedScrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}

		// Iris-only guaranteed soft halo pass: crossed ribbon along the shaft
		// plus radial quads around the muzzle ring and impact crystal. This
		// survives shaderpacks whose bloom threshold is above 1.0 LDR and uses
		// only the pure-white-RGB radial glow.png (zero black boxes).
		if (irisActive && detail == VfxDetail.FULL && bloomGlowVc != null) {
			emitIrisSoftHalo(bloomGlowVc, pose, sx, sy, sz, dx, dy, dz,
					visualBasis, currentLength, ws, muzzleWs, impactWs,
					frameAlpha, dissolve, profile, camLocalX, camLocalY, camLocalZ,
					cameraBasis, shaderMode);
		}

		// Ground bounce pools are intentionally omitted: the beam VFX has no
		// distracting floor light in either vanilla or Iris mode.
	}

	/**
	 * Draws a one-shot impact/pulse flare at the item origin (pose must already
	 * be translated to the impact point and camera-relative). Rebuilt with the
	 * Phase R3 crisp vocabulary: chunky beveled voxel rune frames and a nested
	 * dual-cube crystal instead of smooth rings / glow billboards.
	 */
	public static void buildImpactFlare(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildImpactFlare(vc, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, detail);
	}

	public static void buildImpactFlare(VertexConsumer vc, VertexConsumer ringGlowVc,
			PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		buildImpactFlare(vc, vc, ringGlowVc, null, pose, item, shaderMode, scrollU, scrollV,
				camLocalX, camLocalY, camLocalZ, Double.NaN, detail);
	}

	public static void buildImpactFlare(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer ringGlowVc, VertexConsumer bounceGlowVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, double groundY, VfxDetail detail) {
		buildImpactFlare(shellVc, coreVc, ringGlowVc, bounceGlowVc, pose, item,
				shaderMode, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
				groundY, detail, false);
	}

	/**
	 * Full Phase R3 impact flare overload with Iris cull-safety flag: when
	 * {@code irisActive} is true the flat ring band is emitted double-sided so
	 * backface-culled Iris pipelines still show both ring faces.
	 */
	public static void buildImpactFlare(VertexConsumer shellVc, VertexConsumer coreVc,
			VertexConsumer ringGlowVc, VertexConsumer bounceGlowVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, double groundY,
			VfxDetail detail, boolean irisActive) {
		if (item == null || (shellVc == null && coreVc == null) || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		VertexConsumer shell = shellVc != null ? shellVc : coreVc;
		VertexConsumer core = coreVc != null ? coreVc : shell;
		EffectVfxProfile profile = item.profile() == null
				? EffectVfxRegistry.FALLBACK : item.profile();
		float t = SpellGeometryUtil.clamp01(item.progress());
		float dissolve = SpellGeometryUtil.smoothstep(t);
		float ws = sanitizeWeightScale(item.weightScale());
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float ageSec = item.ageSeconds();
		double[] basis = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		float baseRadius = item.radius() > 0.05 ? (float) item.radius() : 0.55f * ws;
		float coreRadius = Math.max(0.22f * ws, baseRadius * 0.25f);
		float frameScale = 0.70f + 0.60f * easeOutCubic(t);
		float frameAlpha = SpellGeometryUtil.clamp01(1.0f - dissolve) * FRAME_ALPHA;

		float stepTime = steppedTime(ageSec);
		float steppedScrollU = profile == null ? 0.0f
				: (float) ((shaderMode ? profile.scrollU()
						: profile.scrollU() + profile.secondaryScrollU() * 0.6) * stepTime);
		float steppedScrollV = profile == null ? 0.0f
				: (float) ((shaderMode ? profile.scrollV()
						: profile.scrollV() + profile.secondaryScrollV() * 0.6) * stepTime);

		// Beam-form impacts intentionally omit the endpoint ring so a beam only
		// shows its muzzle ring; other forms keep their impact flare ring.
		if (!ActiveSpellVfxManager.FORM_BEAM.equals(item.form())) {
			float outerR = Math.max(0.05f, baseRadius * frameScale);
			float ringWs = outerR / RING_OUTER_FACTOR;
			emitRingAssembly(shell, pose, 0.0, 0.0, 0.0, basis, ringWs,
					ageSec, item.visualId() + 0x51A7L, frameAlpha, dissolve,
					shaderMode, profile, steppedScrollU, steppedScrollV, emissive,
					camLocalX, camLocalY, camLocalZ, detail, irisActive);
		}

		// Faceted rotating impact crystal (pixel starburst flare).
		float crystalRadius = coreRadius * (1.0f - 0.65f * dissolve);
		if (crystalRadius > 0.015f) {
			boolean additiveCore = profile.additive();
			float crystalAlpha = (additiveCore ? CORE_ALPHA : DARK_CORE_ALPHA)
					* SpellGeometryUtil.clamp01(1.0f - dissolve);
			emitVoxelCrystal(core, pose, 0.0, 0.0, 0.0, basis, crystalRadius,
					ageSec * 2.1f + item.visualId() * 0.31f, crystalAlpha, dissolve,
					shaderMode, profile, steppedScrollU, steppedScrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}
	}

	// ------------------------------------------------------------------
	// Pure helpers (unit-testable)
	// ------------------------------------------------------------------

	/** Weight scale formula preserved from the VFX contract. */
	static float weightScale(int weight) {
		return Math.max(0.75f, Math.min(2.25f, 0.75f + 0.12f * Math.max(0, weight)));
	}

	static float sanitizeWeightScale(float weightScale) {
		if (!Float.isFinite(weightScale)) {
			return 1.0f;
		}
		return Math.max(0.75f, Math.min(2.25f, weightScale));
	}

	/** 14 FPS snapped texture scroll time, with smooth 3D motion kept separate. */
	static float steppedTime(float ageSec) {
		if (!Float.isFinite(ageSec) || ageSec < 0.0f) {
			ageSec = 0.0f;
		}
		float stepTime = (float) (Math.floor(ageSec * 14.0) / 14.0);
		return stepTime;
	}

	static boolean isFirstPersonCameraLocal(double camLocalX, double camLocalY, double camLocalZ) {
		double distSq = camLocalX * camLocalX + camLocalY * camLocalY + camLocalZ * camLocalZ;
		return Double.isFinite(distSq) && distSq <= FIRST_PERSON_CAMERA_RADIUS * FIRST_PERSON_CAMERA_RADIUS;
	}

	/**
	 * Resolves the local-space visual start point (relative to the beam origin)
	 * before convergence onto the true endpoint {@code (dx,dy,dz)}.
	 *
	 * <p>Non-first-person casts start at {@code min(0.65, length * 0.5)} along
	 * the beam. First-person casts shift the start toward the player's main arm
	 * (positive {@code mainArmSide} is right, negative is left) and clamp it so
	 * point-blank wall casts never place the start past the endpoint.
	 */
	static double[] resolveVisualStart(double dx, double dy, double dz, double length,
			boolean firstPersonSelf, int mainArmSide, double[] cameraBasis) {
		double[] base = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		double safeLength = Double.isFinite(length) ? Math.max(0.0, length) : 0.0;
		if (!firstPersonSelf) {
			double dist = Math.min(MUZZLE_OFFSET_BLOCKS, safeLength * 0.5);
			return new double[]{ base[0] * dist, base[1] * dist, base[2] * dist };
		}
		double pointBlank = SpellGeometryUtil.clamp01(
				(float) (safeLength / FIRST_PERSON_POINT_BLANK_SPAN));
		double forwardOff = Math.min(FIRST_PERSON_FORWARD_OFFSET, safeLength * 0.5);
		double side = mainArmSide < 0 ? -1.0 : 1.0;
		double lateral = side * FIRST_PERSON_ARM_RIGHT_OFFSET * pointBlank;
		double drop = FIRST_PERSON_ARM_DOWN_OFFSET * pointBlank;
		double[] cam = cameraBasis != null && cameraBasis.length >= 9 ? cameraBasis : base;
		double ox = base[0] * forwardOff + cam[3] * lateral - cam[6] * drop;
		double oy = base[1] * forwardOff + cam[4] * lateral - cam[7] * drop;
		double oz = base[2] * forwardOff + cam[5] * lateral - cam[8] * drop;
		// Point-blank clamp: keep the shifted start strictly before the midpoint
		// along the true beam direction so wall casts never invert.
		double maxForward = Math.max(0.0, safeLength * 0.5 - 0.01);
		double projection = ox * base[0] + oy * base[1] + oz * base[2];
		if (projection > maxForward && projection > 1.0E-6) {
			double scale = maxForward / projection;
			ox *= scale;
			oy *= scale;
			oz *= scale;
		}
		return new double[]{ ox, oy, oz };
	}

	static float lengthReveal(float progress, float ageSec) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < SNAP_IN_END) {
			return SpellGeometryUtil.lerp(LENGTH_EXTEND_START, 1.0f,
					easeOutCubic(SpellGeometryUtil.clamp01(ageSec / LENGTH_EXTEND_SECONDS)));
		}
		return 1.0f;
	}

	static float coreRadiusMul(float progress, float ageSec) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < SNAP_IN_END) {
			return easeOutBack(SpellGeometryUtil.clamp01(t / SNAP_IN_END),
					CORE_PUNCH_START, CORE_PUNCH_PEAK, 1.0f);
		}
		if (t < SUSTAIN_END) {
			return 1.0f + SUSTAIN_PULSE_AMOUNT
					* (float) Math.sin(ageSec * SUSTAIN_PULSE_FREQUENCY);
		}
		float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
		return 1.0f - easeInCubic(p);
	}

	static float planeWidthMul(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < SNAP_IN_END) {
			return SpellGeometryUtil.lerp(PLANE_WIDTH_START, 1.0f,
					SpellGeometryUtil.smoothstep(SpellGeometryUtil.clamp01(t / SNAP_IN_END)));
		}
		if (t < SUSTAIN_END) {
			return 1.0f;
		}
		float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
		return 1.0f + PLANE_DISSOLVE_GROWTH * p;
	}

	static float dissolveAt(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t <= SUSTAIN_END) {
			return 0.0f;
		}
		return SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
	}

	static float frameScaleAt(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < SNAP_IN_END) {
			return easeOutBack(SpellGeometryUtil.clamp01(t / SNAP_IN_END),
					MUZZLE_POP_START, MUZZLE_POP_PEAK, 1.0f);
		}
		if (t < SUSTAIN_END) {
			return 1.0f;
		}
		float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
		return 1.0f + RING_DISSOLVE_GROWTH * p;
	}

	static float frameAlphaAt(float progress) {
		float t = SpellGeometryUtil.clamp01(progress);
		if (t < SNAP_IN_END) {
			return SpellGeometryUtil.lerp(0.35f, 1.0f,
					SpellGeometryUtil.smoothstep(SpellGeometryUtil.clamp01(t / SNAP_IN_END)));
		}
		if (t < SUSTAIN_END) {
			return 1.0f;
		}
		float p = SpellGeometryUtil.clamp01((t - SUSTAIN_END) / DISSOLVE_SPAN);
		return SpellGeometryUtil.clamp01(1.0f - p);
	}

	static float nearCameraAlpha(float distToCam) {
		return SpellGeometryUtil.clamp01((distToCam - 0.45f) / 1.15f);
	}

	/**
	 * 4-sided square prism material helper used by the beacon core. Corners are
	 * rotated around the forward axis with a gentle muzzle taper over the first
	 * 0.7 blocks.
	 */
	private static void emitCorePrism(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz, double[] basis, float length, float radius,
			float spin, float baseAlpha, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || radius <= 0.0012f || length <= 1.0E-4f) {
			return;
		}
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };
		float taperEnd = Math.min(CORE_MUZZLE_TAPER_LENGTH, length);
		float[] ringS;
		float[] ringR;
		if (length > taperEnd + 1.0E-4f) {
			ringS = new float[]{ 0.0f, taperEnd, length };
			ringR = new float[]{ radius * CORE_MUZZLE_TAPER_START, radius, radius };
		} else {
			ringS = new float[]{ 0.0f, length };
			float taper = SpellGeometryUtil.lerp(CORE_MUZZLE_TAPER_START, CORE_MUZZLE_TAPER_END,
					SpellGeometryUtil.clamp01(length / CORE_MUZZLE_TAPER_LENGTH));
			ringR = new float[]{ radius * CORE_MUZZLE_TAPER_START, radius * taper };
		}
		double cornerBase = spin + Math.PI * 0.25;
		for (int ring = 0; ring + 1 < ringS.length; ring++) {
			float s0 = ringS[ring];
			float s1 = ringS[ring + 1];
			float r0 = ringR[ring];
			float r1 = ringR[ring + 1];
			if (Math.abs(s1 - s0) <= 1.0E-5f) {
				continue;
			}
			for (int side = 0; side < 4; side++) {
				double a0 = cornerBase + side * (Math.PI * 0.5);
				double a1 = cornerBase + (side + 1) * (Math.PI * 0.5);
				emitCoreSideQuad(vc, pose, sx, sy, sz, right, up, forward,
						s0, s1, r0, r1, a0, a1, side,
						spin + Math.PI * 0.5 + side * (Math.PI * 0.5),
						baseAlpha, shaderMode, profile, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static void emitCoreSideQuad(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz,
			double[] right, double[] up, double[] forward,
			float s0, float s1, float r0, float r1, double a0, double a1,
			int side, double normalAngle,
			float baseAlpha, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		double cosN = Math.cos(normalAngle);
		double sinN = Math.sin(normalAngle);
		float nx = (float) (right[0] * cosN + up[0] * sinN);
		float ny = (float) (right[1] * cosN + up[1] * sinN);
		float nz = (float) (right[2] * cosN + up[2] * sinN);
		double cos0 = Math.cos(a0);
		double sin0 = Math.sin(a0);
		double cos1 = Math.cos(a1);
		double sin1 = Math.sin(a1);
		float u0 = side / 4.0f;
		float u1 = (side + 1) / 4.0f;
		float v0 = s0 * 0.5f;
		float v1 = s1 * 0.5f;
		// Outward CCW winding: (edge1 x edge2) . outwardNormal > 0 so the
		// prism renders correctly under backface-culled Iris pipelines too.
		emitCoreVertex(vc, pose, sx, sy, sz, right, up, forward,
				s0, r0, cos0, sin0, u0, v0, nx, ny, nz, baseAlpha, shaderMode,
				profile, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		emitCoreVertex(vc, pose, sx, sy, sz, right, up, forward,
				s1, r1, cos0, sin0, u0, v1, nx, ny, nz, baseAlpha, shaderMode,
				profile, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		emitCoreVertex(vc, pose, sx, sy, sz, right, up, forward,
				s1, r1, cos1, sin1, u1, v1, nx, ny, nz, baseAlpha, shaderMode,
				profile, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		emitCoreVertex(vc, pose, sx, sy, sz, right, up, forward,
				s0, r0, cos1, sin1, u1, v0, nx, ny, nz, baseAlpha, shaderMode,
				profile, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
	}

	private static void emitCoreVertex(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz,
			double[] right, double[] up, double[] forward,
			float s, float radius, double cos, double sin, float u, float v,
			float nx, float ny, float nz, float baseAlpha, boolean shaderMode,
			EffectVfxProfile profile, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		double rx = right[0] * cos + up[0] * sin;
		double ry = right[1] * cos + up[1] * sin;
		double rz = right[2] * cos + up[2] * sin;
		float x = (float) (sx + forward[0] * s + rx * radius);
		float y = (float) (sy + forward[1] * s + ry * radius);
		float z = (float) (sz + forward[2] * s + rz * radius);
		float alpha = baseAlpha * nearCameraAlpha(distToCam(x, y, z, camLocalX, camLocalY, camLocalZ));
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, 1.0f, 0.0f, 0.0f, alpha,
				emissive, scrollU, scrollV, 1.0f, SpellGeometryUtil.SURFACE_CORE);
	}

	/**
	 * Rotating single pair of perpendicular X-crossed pixel-energy planes.
	 * Emits exactly two intersecting quads (+ / X), half-width
	 * {@code 0.34 * weightScale}; never stacks a second 45\u00b0 plane pair.
	 */
	private static void emitPixelXPlanes(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz, double[] basis, float length, float ws,
			float widthMul, float ageSec, long visualId, int visualIdSalt,
			EffectVfxProfile profile, boolean shaderMode, float dissolve,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ,
			VfxDetail detail, boolean irisActive) {
		if (vc == null || length <= 1.0E-4f) {
			return;
		}
		int axialSegments = detail == VfxDetail.FULL
				? Math.max(1, Math.min(16, (int) Math.ceil(length / 1.5f)))
				: Math.max(1, Math.min(8, (int) Math.ceil(length / 2.5f)));
		float primarySpin = ageSec * PLANE_SPIN_RAD_PER_SEC + visualId * 0.37f;
		float tileLength = planeTileLength(ws);
		emitPixelPair(vc, pose, sx, sy, sz, basis, length, axialSegments,
				PLANE_HALF_WIDTH_FACTOR * ws * widthMul, tileLength, primarySpin,
				PLANE_PRIMARY_ALPHA, profile, shaderMode, dissolve, scrollU, scrollV,
				emissive, camLocalX, camLocalY, camLocalZ, irisActive);
	}

	/**
	 * Along-beam tile length for the 32x32 mask: one logical horizontal tile
	 * spans {@code 1.6 * weightScale} blocks, so 4-12 logical-px dashes become
	 * crisp 0.4-1.0 block energy streaks instead of sub-pixel TV static.
	 */
	static float planeTileLength(float weightScale) {
		float safeWs = sanitizeWeightScale(weightScale);
		return Math.max(0.05f, PLANE_TILE_LENGTH_FACTOR * safeWs);
	}

	private static void emitPixelPair(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz, double[] basis, float length, int axialSegments,
			float halfWidth, float tileLength, float spin, float baseAlpha,
			EffectVfxProfile profile, boolean shaderMode, float dissolve,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ, boolean irisActive) {
		if (halfWidth <= 0.002f || baseAlpha <= 0.002f) {
			return;
		}
		emitPixelPlane(vc, pose, sx, sy, sz, basis, length, axialSegments,
				halfWidth, tileLength, spin, baseAlpha, profile, shaderMode, dissolve,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ, irisActive);
		emitPixelPlane(vc, pose, sx, sy, sz, basis, length, axialSegments,
				halfWidth, tileLength, spin + (float) (Math.PI * 0.5), baseAlpha, profile,
				shaderMode, dissolve, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ, irisActive);
	}

	private static void emitPixelPlane(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz, double[] basis, float length, int axialSegments,
			float halfWidth, float tileLength, float spin, float baseAlpha,
			EffectVfxProfile profile, boolean shaderMode, float dissolve,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ, boolean irisActive) {
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };
		double cos = Math.cos(spin);
		double sin = Math.sin(spin);
		double wx = right[0] * cos + up[0] * sin;
		double wy = right[1] * cos + up[1] * sin;
		double wz = right[2] * cos + up[2] * sin;
		// Plane normal = forward x width direction.
		double nx = forward[1] * wz - forward[2] * wy;
		double ny = forward[2] * wx - forward[0] * wz;
		double nz = forward[0] * wy - forward[1] * wx;
		double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (nLen > 1.0E-8) {
			nx /= nLen;
			ny /= nLen;
			nz /= nLen;
		} else {
			nx = right[0];
			ny = right[1];
			nz = right[2];
		}
		float rampU = SpellRenderPipelines.quantizeBand(PLANE_RAMP_BAND);
		float fallbackFade = shaderMode ? 1.0f : SpellGeometryUtil.clamp01(1.0f - dissolve);
		float fallbackAlpha = baseAlpha * fallbackFade;
		// u runs ALONG the beam length (s / tileLength) so horizontal mask lanes
		// draw long forward-flowing energy dashes; v spans 0..1 across the plane
		// width (shader snaps it to 16 chunky texels, no sideways lane drift).
		for (int seg = 0; seg < axialSegments; seg++) {
			float s0 = length * (seg / (float) axialSegments);
			float s1 = length * ((seg + 1) / (float) axialSegments);
			float u0 = s0 / tileLength;
			float u1 = s1 / tileLength;
			float cx0 = (float) (sx + forward[0] * s0);
			float cy0 = (float) (sy + forward[1] * s0);
			float cz0 = (float) (sz + forward[2] * s0);
			float cx1 = (float) (sx + forward[0] * s1);
			float cy1 = (float) (sy + forward[1] * s1);
			float cz1 = (float) (sz + forward[2] * s1);
			float w0x = (float) (wx * halfWidth);
			float w0y = (float) (wy * halfWidth);
			float w0z = (float) (wz * halfWidth);
			// Outward CCW relative to +normal: left(s0) -> left(s1) -> right(s1)
			// -> right(s0). Compute both corner sets once for optional twin.
			float l0x = cx0 - w0x, l0y = cy0 - w0y, l0z = cz0 - w0z;
			float l1x = cx1 - w0x, l1y = cy1 - w0y, l1z = cz1 - w0z;
			float r1x = cx1 + w0x, r1y = cy1 + w0y, r1z = cz1 + w0z;
			float r0x = cx0 + w0x, r0y = cy0 + w0y, r0z = cz0 + w0z;
			emitPixelVertex(vc, pose, l0x, l0y, l0z, u0, 0.0f,
					(float) nx, (float) ny, (float) nz, shaderMode, profile, rampU,
					dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
					camLocalX, camLocalY, camLocalZ);
			emitPixelVertex(vc, pose, l1x, l1y, l1z, u1, 0.0f,
					(float) nx, (float) ny, (float) nz, shaderMode, profile, rampU,
					dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
					camLocalX, camLocalY, camLocalZ);
			emitPixelVertex(vc, pose, r1x, r1y, r1z, u1, 1.0f,
					(float) nx, (float) ny, (float) nz, shaderMode, profile, rampU,
					dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
					camLocalX, camLocalY, camLocalZ);
			emitPixelVertex(vc, pose, r0x, r0y, r0z, u0, 1.0f,
					(float) nx, (float) ny, (float) nz, shaderMode, profile, rampU,
					dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
					camLocalX, camLocalY, camLocalZ);
			if (irisActive) {
				// The vanilla-recognized iris particle pipeline has backface
				// culling enabled. Emit the reversed-winding back face with
				// flipped normal: exactly one side survives culling and the
				// rotating X-planes never vanish from either viewing hemisphere.
				emitPixelVertex(vc, pose, l0x, l0y, l0z, u0, 0.0f,
						(float) -nx, (float) -ny, (float) -nz, shaderMode, profile, rampU,
						dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
						camLocalX, camLocalY, camLocalZ);
				emitPixelVertex(vc, pose, r0x, r0y, r0z, u0, 1.0f,
						(float) -nx, (float) -ny, (float) -nz, shaderMode, profile, rampU,
						dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
						camLocalX, camLocalY, camLocalZ);
				emitPixelVertex(vc, pose, r1x, r1y, r1z, u1, 1.0f,
						(float) -nx, (float) -ny, (float) -nz, shaderMode, profile, rampU,
						dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
						camLocalX, camLocalY, camLocalZ);
				emitPixelVertex(vc, pose, l1x, l1y, l1z, u1, 0.0f,
						(float) -nx, (float) -ny, (float) -nz, shaderMode, profile, rampU,
						dissolve, baseAlpha, fallbackAlpha, emissive, scrollU, scrollV,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static void emitPixelVertex(VertexConsumer vc, PoseStack.Pose pose,
			float x, float y, float z, float u, float v,
			float nx, float ny, float nz, boolean shaderMode, EffectVfxProfile profile,
			float rampU, float dissolve, float shaderAlpha, float fallbackAlpha,
			float emissive, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ) {
		float camFade = nearCameraAlpha(distToCam(x, y, z, camLocalX, camLocalY, camLocalZ));
		float alpha = shaderMode ? shaderAlpha * camFade : fallbackAlpha * camFade;
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, rampU, dissolve, 0.0f, alpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_PIXEL_ENERGY);
	}

	static int ringNodeCount(VfxDetail detail) {
		return detail == VfxDetail.REDUCED ? RING_NODE_COUNT_REDUCED : RING_NODE_COUNT_FULL;
	}

	static double ringNodeAngle(float ageSec, long seedId, int index, int count) {
		double base = ageSec * RING_NODE_ORBIT_RAD_PER_SEC + seedId * 0.17;
		return base + (Math.PI * 2.0 * index) / Math.max(1, count);
	}

	/**
	 * Crisp pixelated octagonal ring (innerR = 0.30 * ringWs, outerR = 0.365 *
	 * ringWs, visible band ~0.057 * ringWs blocks = ~1 vanilla pixel,
	 * perpendicular to the basis forward axis) plus 8-12 tiny glowing 3D voxel
	 * node gems pinned evenly around its perimeter at r = 0.365 * ringWs,
	 * alternating bright coreColor/midColor and orbiting slowly around forward.
	 */
	private static void emitRingAssembly(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] basis, float ringWs,
			float ageSec, long seedId, float alpha, float dissolve, boolean shaderMode,
			EffectVfxProfile profile, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail,
			boolean irisActive) {
		if (vc == null || ringWs <= 0.001f || alpha <= 0.002f) {
			return;
		}
		float innerR = RING_INNER_FACTOR * ringWs;
		float outerR = RING_OUTER_FACTOR * ringWs;
		float thickness = Math.max(0.006f, RING_THICKNESS_FACTOR * ringWs);
		emitPixelRingOutline(vc, pose, cx, cy, cz, basis, innerR, outerR, thickness,
				ageSec, seedId, alpha * FRAME_ALPHA, dissolve, shaderMode, profile,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ, irisActive);
		int nodeCount = ringNodeCount(detail);
		float nodeRadius = RING_NODE_RADIUS_FACTOR * ringWs;
		float nodeHalfExtent = RING_NODE_HALF_EXTENT_FACTOR * ringWs;
		emitRingNodeCubes(vc, pose, cx, cy, cz, basis, nodeRadius, nodeHalfExtent,
				nodeCount, ageSec, seedId, alpha * FRAME_ALPHA, dissolve, shaderMode,
				profile, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
	}

	private static void emitPixelRingOutline(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] basis, float innerR, float outerR,
			float thickness, float ageSec, long seedId, float alpha, float dissolve,
			boolean shaderMode, EffectVfxProfile profile, float scrollU, float scrollV,
			float emissive, double camLocalX, double camLocalY, double camLocalZ,
			boolean irisActive) {
		if (vc == null || alpha <= 0.002f || innerR <= 0.001f || outerR <= innerR) {
			return;
		}
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };
		float spin = ageSec * 0.55f + seedId * 0.23f;
		float fallbackFade = shaderMode ? 1.0f : SpellGeometryUtil.clamp01(1.0f - dissolve);
		int sides = 8;
		for (int side = 0; side < sides; side++) {
			double theta0 = spin + (Math.PI * 2.0 * side) / sides;
			double theta1 = spin + (Math.PI * 2.0 * (side + 1)) / sides;
			double c0 = Math.cos(theta0);
			double s0 = Math.sin(theta0);
			double c1 = Math.cos(theta1);
			double s1 = Math.sin(theta1);
			double r0x = right[0] * c0 + up[0] * s0;
			double r0y = right[1] * c0 + up[1] * s0;
			double r0z = right[2] * c0 + up[2] * s0;
			double r1x = right[0] * c1 + up[0] * s1;
			double r1y = right[1] * c1 + up[1] * s1;
			double r1z = right[2] * c1 + up[2] * s1;
			double inset = thickness * 0.5;
			double i0 = Math.max(0.001, innerR + inset);
			double o0 = Math.max(i0 + 0.002, outerR - inset);
			// Thin flat band with outward CCW front face (+forward normal).
			// Under Iris (culling enabled on the particle pipeline) also emit
			// the reversed-winding back face with -forward normal so the ring is
			// visible from both sides; only one orientation passes culling.
			double[][] corners = {
					{ cx + r0x * i0, cy + r0y * i0, cz + r0z * i0 },
					{ cx + r1x * i0, cy + r1y * i0, cz + r1z * i0 },
					{ cx + r1x * o0, cy + r1y * o0, cz + r1z * o0 },
					{ cx + r0x * o0, cy + r0y * o0, cz + r0z * o0 }
			};
			float u0 = side / (float) sides;
			float u1 = (side + 1) / (float) sides;
			float[] us = { u0, u1, u1, u0 };
			int[] frontOrder = { 0, 1, 2, 3 };
			int[] backOrder = { 0, 3, 2, 1 };
			for (int corner = 0; corner < 4; corner++) {
				double[] p = corners[frontOrder[corner]];
				emitRingVertex(vc, pose, p[0], p[1], p[2], us[frontOrder[corner]], 0.5f,
						forward[0], forward[1], forward[2], shaderMode, profile,
						dissolve, alpha, fallbackFade, emissive, scrollU, scrollV,
						camLocalX, camLocalY, camLocalZ, SpellGeometryUtil.SURFACE_HOOP);
			}
			if (irisActive) {
				for (int corner = 0; corner < 4; corner++) {
					double[] p = corners[backOrder[corner]];
					emitRingVertex(vc, pose, p[0], p[1], p[2], us[backOrder[corner]], 0.5f,
							-forward[0], -forward[1], -forward[2], shaderMode, profile,
							dissolve, alpha, fallbackFade, emissive, scrollU, scrollV,
							camLocalX, camLocalY, camLocalZ, SpellGeometryUtil.SURFACE_HOOP);
				}
			}
		}
	}

	private static void emitRingNodeCubes(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] basis, float ringRadius,
			float halfExtent, int count, float ageSec, long seedId, float alpha,
			float dissolve, boolean shaderMode, EffectVfxProfile profile,
			float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || count <= 0 || halfExtent <= 0.0015f || alpha <= 0.002f) {
			return;
		}
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };
		for (int i = 0; i < count; i++) {
			double angle = ringNodeAngle(ageSec, seedId, i, count);
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double nodeX = cx + (right[0] * cos + up[0] * sin) * ringRadius;
			double nodeY = cy + (right[1] * cos + up[1] * sin) * ringRadius;
			double nodeZ = cz + (right[2] * cos + up[2] * sin) * ringRadius;
			double spin = ageSec * RING_NODE_SPIN_RAD_PER_SEC + i * 0.7 + seedId * 0.11;
			double sc = Math.cos(spin);
			double ss = Math.sin(spin);
			double[] axisA = {
					right[0] * sc + up[0] * ss,
					right[1] * sc + up[1] * ss,
					right[2] * sc + up[2] * ss
			};
			double[] axisB = {
					-right[0] * ss + up[0] * sc,
					-right[1] * ss + up[1] * sc,
					-right[2] * ss + up[2] * sc
			};
			double[] axisC = { forward[0], forward[1], forward[2] };
			int surfaceMode = (i & 1) == 0
					? SpellGeometryUtil.SURFACE_GLOW_CORE : SpellGeometryUtil.SURFACE_HOOP;
			emitCube(vc, pose, nodeX, nodeY, nodeZ, axisA, axisB, axisC,
					halfExtent, alpha, dissolve, shaderMode, profile, scrollU, scrollV,
					emissive, camLocalX, camLocalY, camLocalZ, surfaceMode);
		}
	}

	private static void emitRingVertex(VertexConsumer vc, PoseStack.Pose pose,
			double x, double y, double z, float u, float v,
			double nx, double ny, double nz, boolean shaderMode, EffectVfxProfile profile,
			float dissolve, float alpha, float fallbackFade, float emissive,
			float scrollU, float scrollV, double camLocalX, double camLocalY,
			double camLocalZ, int surfaceMode) {
		float fx = (float) x;
		float fy = (float) y;
		float fz = (float) z;
		float camFade = nearCameraAlpha(distToCam(fx, fy, fz, camLocalX, camLocalY, camLocalZ));
		float finalAlpha = shaderMode ? alpha * camFade : alpha * fallbackFade * camFade;
		SpellGeometryUtil.vertex(vc, pose, fx, fy, fz, u, v,
				(float) nx, (float) ny, (float) nz,
				shaderMode, profile, 0.62f, dissolve, 0.0f, finalAlpha,
				emissive, scrollU, scrollV, 0.0f, surfaceMode);
	}

	/**
	 * Faceted voxel impact crystal: a rotating outer cube with a nested
	 * 45-degree-offset counter-rotated inner cube. Uses SURFACE_CORE so
	 * additive Effects are bright coreColor/captured by bloom while vortex/rend
	 * stay deep dark translucent cores that punch through the outer energy.
	 */
	private static void emitVoxelCrystal(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] basis, float halfExtent,
			float spin, float alpha, float dissolve, boolean shaderMode,
			EffectVfxProfile profile, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || halfExtent <= 0.0015f || alpha <= 0.002f) {
			return;
		}
		double[] right = { basis[3], basis[4], basis[5] };
		double[] up = { basis[6], basis[7], basis[8] };
		double[] forward = { basis[0], basis[1], basis[2] };
		double cos = Math.cos(spin);
		double sin = Math.sin(spin);
		double[] axisA = {
				right[0] * cos + up[0] * sin,
				right[1] * cos + up[1] * sin,
				right[2] * cos + up[2] * sin
		};
		double[] axisB = {
				-right[0] * sin + up[0] * cos,
				-right[1] * sin + up[1] * cos,
				-right[2] * sin + up[2] * cos
		};
		double[] axisC = { forward[0], forward[1], forward[2] };
		emitCube(vc, pose, cx, cy, cz, axisA, axisB, axisC, halfExtent,
				alpha, dissolve, shaderMode, profile, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ, SpellGeometryUtil.SURFACE_CORE);

		// Nested counter-rotated cube offset by 45 degrees around forward and
		// tilted 45 degrees around its rotated right axis for a dual-crystal look.
		double diag = Math.toRadians(45.0);
		double spin2 = spin + diag;
		double c2 = Math.cos(spin2);
		double s2 = Math.sin(spin2);
		double[] innerA = {
				right[0] * c2 + up[0] * s2,
				right[1] * c2 + up[1] * s2,
				right[2] * c2 + up[2] * s2
		};
		double[] innerRawB = {
				-right[0] * s2 + up[0] * c2,
				-right[1] * s2 + up[1] * c2,
				-right[2] * s2 + up[2] * c2
		};
		double tiltCos = Math.cos(diag);
		double tiltSin = Math.sin(diag);
		double[] innerB = {
				innerRawB[0] * tiltCos + forward[0] * tiltSin,
				innerRawB[1] * tiltCos + forward[1] * tiltSin,
				innerRawB[2] * tiltCos + forward[2] * tiltSin
		};
		double[] innerC = {
				-innerRawB[0] * tiltSin + forward[0] * tiltCos,
				-innerRawB[1] * tiltSin + forward[1] * tiltCos,
				-innerRawB[2] * tiltSin + forward[2] * tiltCos
		};
		emitCube(vc, pose, cx, cy, cz, innerA, innerB, innerC,
				halfExtent * IMPACT_CRYSTAL_INNER_SCALE, alpha * 0.92f, dissolve,
				shaderMode, profile, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ, SpellGeometryUtil.SURFACE_CORE);
	}

	private static void emitCube(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] ax, double[] ay, double[] az,
			float half, float alpha, float dissolve, boolean shaderMode,
			EffectVfxProfile profile, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ, int surfaceMode) {
		double[][] axes = { ax, ay, az };
		float fallbackFade = shaderMode ? 1.0f : SpellGeometryUtil.clamp01(1.0f - dissolve);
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
			// This handles both face signs regardless of the local axis triple's
			// handedness (the beam basis is left-handed), fixing culled faces.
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
				float vertexAlpha = shaderMode
						? alpha * camFade
						: alpha * fallbackFade * camFade;
				SpellGeometryUtil.vertex(vc, pose, x, y, z, 0.5f, 0.5f,
						(float) nx, (float) ny, (float) nz,
						shaderMode, profile, 1.0f, dissolve, 0.0f, vertexAlpha,
						emissive, scrollU, scrollV, 1.0f, surfaceMode);
			}
		}
	}

	/**
	 * Iris-only soft RGBA halo pass bound to {@code SOFT_GLOW_TEXTURE}
	 * ({@code textures/vfx/glow.png}). Emits a crossed ribbon along the beam
	 * shaft (half-width {@code 0.24 * ws}, midColor, {@code 0.24 *
	 * nearCameraAlpha}, fading to zero over the first/last {@code 0.6} blocks)
	 * plus camera-facing radial halo quads at the muzzle ring (already 0.50x
	 * scaled in first person via {@code muzzleWs}) and the impact crystal.
	 */
	private static void emitIrisSoftHalo(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz, double dx, double dy, double dz,
			double[] visualBasis, float length, float ws, float muzzleWs, float impactWs,
			float frameAlpha, float dissolve, EffectVfxProfile profile,
			double camLocalX, double camLocalY, double camLocalZ,
			double[] cameraBasis, boolean shaderMode) {
		if (vc == null || length <= 1.0E-4f) {
			return;
		}
		double[] billboardBasis = cameraBasis != null && cameraBasis.length >= 9
				? cameraBasis : visualBasis;
		float halfWidth = HALO_RIBBON_HALF_WIDTH_FACTOR * ws;
		int ribbonRgb = profile.midColor();
		emitHaloRibbonPlane(vc, pose, sx, sy, sz, visualBasis, 3, length, halfWidth,
				ribbonRgb, dissolve, camLocalX, camLocalY, camLocalZ, shaderMode);
		emitHaloRibbonPlane(vc, pose, sx, sy, sz, visualBasis, 6, length, halfWidth,
				ribbonRgb, dissolve, camLocalX, camLocalY, camLocalZ, shaderMode);

		float radialFade = SpellGeometryUtil.clamp01(frameAlpha)
				* SpellGeometryUtil.clamp01(1.0f - dissolve);
		float muzzleHalfSize = HALO_QUAD_HALF_SIZE_FACTOR * muzzleWs;
		float impactHalfSize = HALO_QUAD_HALF_SIZE_FACTOR * impactWs;
		emitHaloQuad(vc, pose, (float) sx, (float) sy, (float) sz, muzzleHalfSize,
				profile.midColor(), HALO_QUAD_ALPHA * radialFade, billboardBasis,
				shaderMode);
		emitHaloQuad(vc, pose, (float) dx, (float) dy, (float) dz, impactHalfSize,
				profile.coreColor(), HALO_QUAD_ALPHA * radialFade, billboardBasis,
				shaderMode);
	}

	private static void emitHaloRibbonPlane(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz, double[] basis, int widthOffset,
			float length, float halfWidth, int rgb, float dissolve,
			double camLocalX, double camLocalY, double camLocalZ, boolean shaderMode) {
		if (halfWidth <= 0.001f || length <= 1.0E-4f) {
			return;
		}
		double fx = basis[0];
		double fy = basis[1];
		double fz = basis[2];
		double wx = basis[widthOffset];
		double wy = basis[widthOffset + 1];
		double wz = basis[widthOffset + 2];
		double nx = wy * fz - wz * fy;
		double ny = wz * fx - wx * fz;
		double nz = wx * fy - wy * fx;
		double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (nLen > 1.0E-8) {
			nx /= nLen;
			ny /= nLen;
			nz /= nLen;
		} else {
			nx = 0.0;
			ny = 0.0;
			nz = 1.0;
		}
		float lifecycleFade = SpellGeometryUtil.clamp01(1.0f - dissolve);
		float fadeSpan = Math.min(HALO_RIBBON_END_FADE_BLOCKS, length * 0.5f);
		int segments = Math.max(2, Math.min(32, (int) Math.ceil(length / 0.4f)));
		for (int seg = 0; seg < segments; seg++) {
			float s0 = length * (seg / (float) segments);
			float s1 = length * ((seg + 1) / (float) segments);
			float endFade0 = fadeSpan > 1.0E-5f
					? SpellGeometryUtil.smoothstep(Math.min(s0, length - s0) / fadeSpan)
					: 1.0f;
			float endFade1 = fadeSpan > 1.0E-5f
					? SpellGeometryUtil.smoothstep(Math.min(s1, length - s1) / fadeSpan)
					: 1.0f;
			float a0 = HALO_RIBBON_ALPHA * lifecycleFade * endFade0;
			float a1 = HALO_RIBBON_ALPHA * lifecycleFade * endFade1;
			// Front face: left(s0) -> right(s0) -> right(s1) -> left(s1).
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s0, -1.0, halfWidth, 0.5f, 0.0f, nx, ny, nz, rgb, a0,
					camLocalX, camLocalY, camLocalZ, shaderMode);
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s0, 1.0, halfWidth, 0.5f, 1.0f, nx, ny, nz, rgb, a0,
					camLocalX, camLocalY, camLocalZ, shaderMode);
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s1, 1.0, halfWidth, 0.5f, 1.0f, nx, ny, nz, rgb, a1,
					camLocalX, camLocalY, camLocalZ, shaderMode);
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s1, -1.0, halfWidth, 0.5f, 0.0f, nx, ny, nz, rgb, a1,
					camLocalX, camLocalY, camLocalZ, shaderMode);
			// Back face for Iris EYES culling: reversed winding with -normal.
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s0, -1.0, halfWidth, 0.5f, 0.0f, -nx, -ny, -nz, rgb, a0,
					camLocalX, camLocalY, camLocalZ, shaderMode);
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s1, -1.0, halfWidth, 0.5f, 0.0f, -nx, -ny, -nz, rgb, a1,
					camLocalX, camLocalY, camLocalZ, shaderMode);
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s1, 1.0, halfWidth, 0.5f, 1.0f, -nx, -ny, -nz, rgb, a1,
					camLocalX, camLocalY, camLocalZ, shaderMode);
			emitHaloRibbonVertex(vc, pose, sx, sy, sz, fx, fy, fz, wx, wy, wz,
					s0, 1.0, halfWidth, 0.5f, 1.0f, -nx, -ny, -nz, rgb, a0,
					camLocalX, camLocalY, camLocalZ, shaderMode);
		}
	}

	private static void emitHaloRibbonVertex(VertexConsumer vc, PoseStack.Pose pose,
			double sx, double sy, double sz, double fx, double fy, double fz,
			double wx, double wy, double wz, float s, double side, float halfWidth,
			float v, float u, double nx, double ny, double nz, int rgb, float alpha,
			double camLocalX, double camLocalY, double camLocalZ, boolean shaderMode) {
		float x = (float) (sx + fx * s + wx * side * halfWidth);
		float y = (float) (sy + fy * s + wy * side * halfWidth);
		float z = (float) (sz + fz * s + wz * side * halfWidth);
		float finalAlpha = alpha
				* nearCameraAlpha(distToCam(x, y, z, camLocalX, camLocalY, camLocalZ));
		SpellGeometryUtil.glowVertex(vc, pose, x, y, z, u, v,
				(float) nx, (float) ny, (float) nz,
				shaderMode, true, rgb, finalAlpha);
	}

	private static void emitHaloQuad(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float halfSize, int rgb, float alpha,
			double[] basis, boolean shaderMode) {
		if (halfSize <= 0.001f || alpha <= 0.001f) {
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
			emitHaloQuadVertex(vc, pose, corners[i], (float) nx, (float) ny, (float) nz,
					rgb, alpha, shaderMode);
		}
		for (int i : new int[] { 0, 3, 2, 1 }) {
			emitHaloQuadVertex(vc, pose, corners[i], (float) -nx, (float) -ny, (float) -nz,
					rgb, alpha, shaderMode);
		}
	}

	private static void emitHaloQuadVertex(VertexConsumer vc, PoseStack.Pose pose,
			float[] corner, float nx, float ny, float nz, int rgb, float alpha,
			boolean shaderMode) {
		SpellGeometryUtil.glowVertex(vc, pose, corner[0], corner[1], corner[2],
				corner[3], corner[4], nx, ny, nz, shaderMode, true, rgb, alpha);
	}

	/**
	 * Legacy smooth soft-radial floor bounce still used by Flick's impact
	 * flare (Flick stays on the pre-R4 vocabulary). Beam intentionally emits
	 * no ground glow.
	 */
	static void emitGroundBounceGlow(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float radius, int rgb,
			boolean shaderMode, float alpha) {
		if (vc == null || radius <= 0.001f || alpha <= 0.002f) {
			return;
		}
		float x0 = cx - radius;
		float x1 = cx + radius;
		float z0 = cz - radius;
		float z1 = cz + radius;
		// Upward (+Y) CCW winding so legacy floor glow is cull-safe under Iris.
		SpellGeometryUtil.glowVertex(vc, pose, x0, cy, z0, 0.0f, 1.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
		SpellGeometryUtil.glowVertex(vc, pose, x0, cy, z1, 0.0f, 0.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
		SpellGeometryUtil.glowVertex(vc, pose, x1, cy, z1, 1.0f, 0.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
		SpellGeometryUtil.glowVertex(vc, pose, x1, cy, z0, 1.0f, 1.0f,
				0.0f, 1.0f, 0.0f, shaderMode, true, rgb, alpha);
	}

	static float distToCam(float x, float y, float z,
			double camLocalX, double camLocalY, double camLocalZ) {
		double dx = x - camLocalX;
		double dy = y - camLocalY;
		double dz = z - camLocalZ;
		return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	static float easeInCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		return k * k * k;
	}

	static float easeOutBack(float p, float start, float peak, float end) {
		float k = SpellGeometryUtil.clamp01(p);
		float peakAt = 0.55f;
		if (k <= peakAt) {
			float u = k / peakAt;
			return start + (peak - start) * easeOutCubic(u);
		}
		float u = (k - peakAt) / (1.0f - peakAt);
		return peak + (end - peak) * SpellGeometryUtil.smoothstep(u);
	}
}

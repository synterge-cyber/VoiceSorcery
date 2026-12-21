package dev.voicesorcery.client.render.vfx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import dev.voicesorcery.client.voice.ClientConfig;

/**
 * Pure-Java bounded particle simulation for the Phase R2 3D voxel micro-cube
 * and 8-frame pixel-art flipbook system. Deliberately references no Minecraft
 * render classes so JUnit 5 can drive the pools, caps, eviction, emitters,
 * envelopes and lifecycle directly.
 *
 * <p>Pools are strictly bounded per detail tier:
 * <ul>
 *   <li>{@link #MAX_VOXELS}: {@code 768} FULL, {@code 256} REDUCED, {@code 0} OFF.</li>
 *   <li>{@link #MAX_SPRITES}: {@code 128} FULL, {@code 48} REDUCED, {@code 0} OFF.</li>
 * </ul>
 * When a pool is full the oldest entry (index 0) is evicted cleanly.
 */
public final class SpellVoxelParticleSystem {
	public static final int MAX_VOXELS = 768;
	public static final int MAX_VOXELS_REDUCED = 256;
	public static final int MAX_SPRITES = 128;
	public static final int MAX_SPRITES_REDUCED = 48;

	public static final float POP_IN_FRACTION = 0.08f;
	public static final float SHRINK_FRACTION = 0.35f;
	public static final float HOLD_END_FRACTION = 1.0f - SHRINK_FRACTION;
	public static final int FLIPBOOK_FRAMES = 8;
	public static final float MIN_VOXEL_SCALE = 0.03f;
	public static final float MAX_VOXEL_SCALE = 0.28f;
	public static final float MIN_DRAG = 0.84f;
	public static final float MAX_DRAG = 0.98f;
	public static final double BASE_CULL_DISTANCE = 64.0;
	public static final double CULL_EXTENT_MARGIN = 16.0;
	public static final int DARK_CORE_COLOR = 0x080410;

	private final List<VoxelParticle> voxels = new ArrayList<>();
	private final List<FlipbookSprite> sprites = new ArrayList<>();
	private ClientConfig.VfxDetail detail = ClientConfig.VfxDetail.FULL;
	private double viewerX = Double.NaN;
	private double viewerY = Double.NaN;
	private double viewerZ = Double.NaN;
	private boolean viewerValid;

	public enum Tone {
		/** Pure bright coreColor, additive/emissive full-bright, captured into 0.50 bloom. */
		CORE,
		/** Saturated midColor, non-additive full-bright, never bloom-captured (no washout). */
		MID,
		/** Rich edgeColor with directional face shading, non-additive, never bloom-captured. */
		EDGE,
		/** Deep obsidian/void dark contrast with face shading, never bloom-captured. */
		DARK_CORE
	}

	public enum Sheet {
		BURST,
		SLASH,
		SPARK
	}

	/**
	 * A single 3D voxel micro-cube with sub-tick interpolation state, optional
	 * axis-orbit motion for spiraling beam/vortex streams, 3-axis Euler tumble
	 * and a scale pop-in/shrink envelope over its lifetime.
	 */
	public static final class VoxelParticle {
		public double prevX;
		public double prevY;
		public double prevZ;
		public double x;
		public double y;
		public double z;
		public double vx;
		public double vy;
		public double vz;
		public double drag = 0.92;
		/** Positive sinks, negative floats upward (blocks/second^2). */
		public double gravity;

		/** Optional axis-orbit motion used by spiraling beam streams. */
		public boolean hasOrbit;
		public double axisOriginX;
		public double axisOriginY;
		public double axisOriginZ;
		public double axisDirX;
		public double axisDirY = 1.0;
		public double axisDirZ;
		public double orbitRadius;
		public double angularVel;
		public double axialSpeed;
		/**
		 * Maximum axial progress along the orbit axis before a beam-orbit cube
		 * expires (set to the owning beam's length); non-finite/<= 0 disables.
		 */
		public double maxAxial = Double.POSITIVE_INFINITY;

		/**
		 * Optional vortex burst snap: when {@code >= 0}, the cube swirls inward
		 * until this age, then snaps radially outward with {@link #vortexSnapSpeed}.
		 */
		public double vortexSnapSec = -1.0;
		public double vortexSnapSpeed;
		private boolean vortexSnapped;

		public double prevRotX;
		public double prevRotY;
		public double prevRotZ;
		public double rotX;
		public double rotY;
		public double rotZ;
		public double rotSpeedX;
		public double rotSpeedY;
		public double rotSpeedZ;

		public float baseScale = 0.10f;
		public float prevAgeSec;
		public float ageSec;
		public float lifetimeSec = 0.8f;
		public EffectVfxProfile profile = EffectVfxRegistry.FALLBACK;
		public Tone tone = Tone.MID;

		public VoxelParticle() {
		}

		public float progress() {
			return progress(1.0f);
		}

		/** Interpolated lifetime progress in [0, 1]. */
		public float progress(float partialTick) {
			if (!Float.isFinite(lifetimeSec) || lifetimeSec <= 0.0f) {
				return 1.0f;
			}
			float t = Float.isFinite(partialTick)
					? Math.max(0.0f, Math.min(1.0f, partialTick)) : 0.0f;
			float age = prevAgeSec + (ageSec - prevAgeSec) * t;
			return clamp01(age / lifetimeSec);
		}

		public float scaleEnvelope() {
			return SpellVoxelParticleSystem.scaleEnvelope(progress());
		}

		/** Current visual scale in blocks (baseScale * envelope). */
		public float currentScale(float partialTick) {
			return baseScale * SpellVoxelParticleSystem.scaleEnvelope(progress(partialTick));
		}

		public double interpolatedX(float partialTick) {
			float t = lerpT(partialTick);
			return prevX + (x - prevX) * t;
		}

		public double interpolatedY(float partialTick) {
			float t = lerpT(partialTick);
			return prevY + (y - prevY) * t;
		}

		public double interpolatedZ(float partialTick) {
			float t = lerpT(partialTick);
			return prevZ + (z - prevZ) * t;
		}

		public double interpolatedRotX(float partialTick) {
			float t = lerpT(partialTick);
			return prevRotX + (rotX - prevRotX) * t;
		}

		public double interpolatedRotY(float partialTick) {
			float t = lerpT(partialTick);
			return prevRotY + (rotY - prevRotY) * t;
		}

		public double interpolatedRotZ(float partialTick) {
			float t = lerpT(partialTick);
			return prevRotZ + (rotZ - prevRotZ) * t;
		}

		public boolean isVortexSnapped() {
			return vortexSnapped;
		}

		/** Direct vertex tint color for this tone (before face shading). */
		public int baseColor() {
			EffectVfxProfile safe = profile == null ? EffectVfxRegistry.FALLBACK : profile;
			return switch (tone == null ? Tone.MID : tone) {
				case CORE -> safe.coreColor();
				case MID -> safe.midColor();
				case EDGE -> vividEdgeColor(safe);
				case DARK_CORE -> mixRgb(safe.edgeColor(), DARK_CORE_COLOR, 0.72f);
			};
		}

		public boolean isBloomCaptured() {
			// Only hot core cubes are additive/emissive and captured into the
			// 0.50 offscreen bloom; MID stays non-additive full-bright and EDGE
			// stays directionally shaded non-additive so colors never bleach.
			return tone == Tone.CORE;
		}
	}

	/**
	 * A single camera-facing 8-frame pixel-art flipbook sprite. Frame selection
	 * is discrete: the atlas never cross-fades between frames.
	 */
	public static final class FlipbookSprite {
		public double prevX;
		public double prevY;
		public double prevZ;
		public double x;
		public double y;
		public double z;
		public double vx;
		public double vy;
		public double vz;
		public double drag = 0.92;
		public float startScale = 1.0f;
		public float endScale = 1.0f;
		public float rollRad;
		public float prevAgeSec;
		public float ageSec;
		public float lifetimeSec = 0.4f;
		public Sheet sheet = Sheet.BURST;
		public EffectVfxProfile profile = EffectVfxRegistry.FALLBACK;
		public boolean additive = true;
		public boolean dissolveTail = true;

		public FlipbookSprite() {
		}

		public float progress() {
			return progress(1.0f);
		}

		public float progress(float partialTick) {
			if (!Float.isFinite(lifetimeSec) || lifetimeSec <= 0.0f) {
				return 1.0f;
			}
			float t = Float.isFinite(partialTick)
					? Math.max(0.0f, Math.min(1.0f, partialTick)) : 0.0f;
			float age = prevAgeSec + (ageSec - prevAgeSec) * t;
			return clamp01(age / lifetimeSec);
		}

		/** Exact discrete 8-frame stepping formula from the R2 spec. */
		public static int frameAt(float progress) {
			if (!Float.isFinite(progress)) {
				return 0;
			}
			int frame = Math.min(7, Math.max(0, (int) Math.floor(progress * 8.0f)));
			return frame;
		}

		public int frame() {
			return frameAt(progress());
		}

		public float scaleAt(float progress) {
			float p = clamp01(progress);
			return startScale + (endScale - startScale) * p;
		}

		public float currentScale(float partialTick) {
			return scaleAt(progress(partialTick));
		}

		/** Bayer dissolve amount driven by the tail of the lifetime. */
		public float dissolveAt(float progress) {
			if (!dissolveTail) {
				return 0.0f;
			}
			float p = clamp01(progress);
			return clamp01((p - 0.60f) / 0.40f);
		}

		public float currentDissolve(float partialTick) {
			return dissolveAt(progress(partialTick));
		}

		public double interpolatedX(float partialTick) {
			float t = lerpT(partialTick);
			return prevX + (x - prevX) * t;
		}

		public double interpolatedY(float partialTick) {
			float t = lerpT(partialTick);
			return prevY + (y - prevY) * t;
		}

		public double interpolatedZ(float partialTick) {
			float t = lerpT(partialTick);
			return prevZ + (z - prevZ) * t;
		}
	}

	public static int maxVoxels(ClientConfig.VfxDetail detail) {
		if (detail == ClientConfig.VfxDetail.FULL) {
			return MAX_VOXELS;
		}
		if (detail == ClientConfig.VfxDetail.REDUCED) {
			return MAX_VOXELS_REDUCED;
		}
		return 0;
	}

	public static int maxSprites(ClientConfig.VfxDetail detail) {
		if (detail == ClientConfig.VfxDetail.FULL) {
			return MAX_SPRITES;
		}
		if (detail == ClientConfig.VfxDetail.REDUCED) {
			return MAX_SPRITES_REDUCED;
		}
		return 0;
	}

	public static double cullDistanceFor(double reach) {
		double safeReach = Double.isFinite(reach) ? Math.max(0.0, reach) : 0.0;
		return Math.max(BASE_CULL_DISTANCE, safeReach + CULL_EXTENT_MARGIN);
	}

	/**
	 * Scale envelope: rapid pop-in (0 -> 1 over first 8% of life), full hold,
	 * then crisp shrink (1 -> 0 over final 35% of life).
	 */
	public static float scaleEnvelope(float progress) {
		float p = clamp01(progress);
		if (p <= 0.0f) {
			return 0.0f;
		}
		if (p < POP_IN_FRACTION) {
			return p / POP_IN_FRACTION;
		}
		if (p <= HOLD_END_FRACTION) {
			return 1.0f;
		}
		if (p >= 1.0f) {
			return 0.0f;
		}
		return (1.0f - p) / SHRINK_FRACTION;
	}

	public static int flipbookFrame(float progress) {
		return FlipbookSprite.frameAt(progress);
	}

	public ClientConfig.VfxDetail detail() {
		return detail;
	}

	/** Applies the detail tier cap immediately, trimming oldest entries. */
	public void setDetail(ClientConfig.VfxDetail detail) {
		this.detail = detail == null ? ClientConfig.VfxDetail.OFF : detail;
		int capVoxels = maxVoxels(this.detail);
		int capSprites = maxSprites(this.detail);
		if (capVoxels <= 0) {
			voxels.clear();
		} else {
			while (voxels.size() > capVoxels) {
				voxels.remove(0);
			}
		}
		if (capSprites <= 0) {
			sprites.clear();
		} else {
			while (sprites.size() > capSprites) {
				sprites.remove(0);
			}
		}
	}

	public void setViewer(double x, double y, double z) {
		if (Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)) {
			viewerX = x;
			viewerY = y;
			viewerZ = z;
			viewerValid = true;
		} else {
			viewerX = Double.NaN;
			viewerY = Double.NaN;
			viewerZ = Double.NaN;
			viewerValid = false;
		}
	}

	public void clearViewer() {
		setViewer(Double.NaN, Double.NaN, Double.NaN);
	}

	public int voxelCount() {
		return voxels.size();
	}

	public int spriteCount() {
		return sprites.size();
	}

	public int activeCount() {
		return voxels.size() + sprites.size();
	}

	public boolean isActive() {
		return !voxels.isEmpty() || !sprites.isEmpty();
	}

	public boolean hasBloomParticles() {
		for (VoxelParticle particle : voxels) {
			if (particle != null && particle.isBloomCaptured()) {
				return true;
			}
		}
		for (FlipbookSprite sprite : sprites) {
			if (sprite != null && sprite.additive) {
				return true;
			}
		}
		return false;
	}

	public List<VoxelParticle> voxels() {
		return Collections.unmodifiableList(voxels);
	}

	public List<FlipbookSprite> sprites() {
		return Collections.unmodifiableList(sprites);
	}

	/** Adds a cube, evicting the oldest entry when the current tier pool is full. */
	public boolean addVoxel(VoxelParticle particle) {
		if (particle == null) {
			return false;
		}
		int cap = maxVoxels(detail);
		if (cap <= 0) {
			return false;
		}
		normalizeVoxel(particle);
		if (voxels.size() >= cap) {
			int overflow = voxels.size() - cap + 1;
			for (int i = 0; i < overflow; i++) {
				voxels.remove(0);
			}
		}
		voxels.add(particle);
		return true;
	}

	/** Adds a sprite, evicting the oldest entry when the current tier pool is full. */
	public boolean addSprite(FlipbookSprite sprite) {
		if (sprite == null) {
			return false;
		}
		int cap = maxSprites(detail);
		if (cap <= 0) {
			return false;
		}
		normalizeSprite(sprite);
		if (sprites.size() >= cap) {
			int overflow = sprites.size() - cap + 1;
			for (int i = 0; i < overflow; i++) {
				sprites.remove(0);
			}
		}
		sprites.add(sprite);
		return true;
	}

	private static void normalizeVoxel(VoxelParticle p) {
		if (!Double.isFinite(p.x)) {
			p.x = 0.0;
		}
		if (!Double.isFinite(p.y)) {
			p.y = 0.0;
		}
		if (!Double.isFinite(p.z)) {
			p.z = 0.0;
		}
		p.prevX = p.x;
		p.prevY = p.y;
		p.prevZ = p.z;
		if (!Double.isFinite(p.vx)) {
			p.vx = 0.0;
		}
		if (!Double.isFinite(p.vy)) {
			p.vy = 0.0;
		}
		if (!Double.isFinite(p.vz)) {
			p.vz = 0.0;
		}
		p.drag = Double.isFinite(p.drag)
				? Math.max(MIN_DRAG, Math.min(MAX_DRAG, p.drag)) : 0.92;
		if (!Double.isFinite(p.gravity)) {
			p.gravity = 0.0;
		}
		p.baseScale = Float.isFinite(p.baseScale)
				? Math.max(MIN_VOXEL_SCALE, Math.min(MAX_VOXEL_SCALE, p.baseScale)) : 0.10f;
		if (!Float.isFinite(p.lifetimeSec) || p.lifetimeSec <= 0.0f) {
			p.lifetimeSec = 0.8f;
		}
		if (!Float.isFinite(p.ageSec) || p.ageSec < 0.0f) {
			p.ageSec = 0.0f;
		}
		p.prevAgeSec = p.ageSec;
		if (!Double.isFinite(p.prevRotX)) {
			p.prevRotX = p.rotX;
		}
		if (!Double.isFinite(p.prevRotY)) {
			p.prevRotY = p.rotY;
		}
		if (!Double.isFinite(p.prevRotZ)) {
			p.prevRotZ = p.rotZ;
		}
		if (p.profile == null) {
			p.profile = EffectVfxRegistry.FALLBACK;
		}
		if (p.tone == null) {
			p.tone = Tone.MID;
		}
		if (Double.isNaN(p.maxAxial)) {
			p.maxAxial = Double.POSITIVE_INFINITY;
		}
	}

	private static void normalizeSprite(FlipbookSprite s) {
		if (!Double.isFinite(s.x)) {
			s.x = 0.0;
		}
		if (!Double.isFinite(s.y)) {
			s.y = 0.0;
		}
		if (!Double.isFinite(s.z)) {
			s.z = 0.0;
		}
		s.prevX = s.x;
		s.prevY = s.y;
		s.prevZ = s.z;
		if (!Double.isFinite(s.vx)) {
			s.vx = 0.0;
		}
		if (!Double.isFinite(s.vy)) {
			s.vy = 0.0;
		}
		if (!Double.isFinite(s.vz)) {
			s.vz = 0.0;
		}
		s.drag = Double.isFinite(s.drag)
				? Math.max(MIN_DRAG, Math.min(MAX_DRAG, s.drag)) : 0.92;
		if (!Float.isFinite(s.startScale) || s.startScale <= 0.0f) {
			s.startScale = 1.0f;
		}
		if (!Float.isFinite(s.endScale) || s.endScale <= 0.0f) {
			s.endScale = s.startScale;
		}
		if (!Float.isFinite(s.lifetimeSec) || s.lifetimeSec <= 0.0f) {
			s.lifetimeSec = 0.4f;
		}
		if (!Float.isFinite(s.ageSec) || s.ageSec < 0.0f) {
			s.ageSec = 0.0f;
		}
		s.prevAgeSec = s.ageSec;
		if (s.sheet == null) {
			s.sheet = Sheet.BURST;
		}
		if (s.profile == null) {
			s.profile = EffectVfxRegistry.FALLBACK;
		}
	}

	/**
	 * Advances the simulation in lockstep with the client tick. Handles pool
	 * trimming, expiry, gravity/drag, axis-orbit motion, vortex snap and tumble.
	 */
	public void tick(float dtSeconds, ClientConfig.VfxDetail detail) {
		setDetail(detail);
		if (this.detail == ClientConfig.VfxDetail.OFF) {
			return;
		}
		float dt = Float.isFinite(dtSeconds)
				? Math.max(0.0f, Math.min(0.25f, dtSeconds)) : 0.0f;
		if (dt <= 0.0f) {
			return;
		}
		for (Iterator<VoxelParticle> iterator = voxels.iterator(); iterator.hasNext(); ) {
			VoxelParticle p = iterator.next();
			p.prevX = p.x;
			p.prevY = p.y;
			p.prevZ = p.z;
			p.prevRotX = p.rotX;
			p.prevRotY = p.rotY;
			p.prevRotZ = p.rotZ;
			p.prevAgeSec = p.ageSec;
			p.ageSec += dt;
			if (p.ageSec >= p.lifetimeSec) {
				iterator.remove();
				continue;
			}
			integrateVoxel(p, dt);
			if (p.ageSec >= p.lifetimeSec) {
				// integrateOrbit may expire a cube whose axial progress passed
				// its beam length (maxAxial) on this step.
				iterator.remove();
			}
		}
		for (Iterator<FlipbookSprite> iterator = sprites.iterator(); iterator.hasNext(); ) {
			FlipbookSprite s = iterator.next();
			s.prevX = s.x;
			s.prevY = s.y;
			s.prevZ = s.z;
			s.prevAgeSec = s.ageSec;
			s.ageSec += dt;
			if (s.ageSec >= s.lifetimeSec) {
				iterator.remove();
				continue;
			}
			double damp = Math.pow(clampDrag(s.drag), dt * 20.0);
			s.vx *= damp;
			s.vy *= damp;
			s.vz *= damp;
			s.x += s.vx * dt;
			s.y += s.vy * dt;
			s.z += s.vz * dt;
		}
	}

	private static void integrateVoxel(VoxelParticle p, float dt) {
		if (p.hasOrbit) {
			integrateOrbit(p, dt);
		} else {
			if (p.vortexSnapSec >= 0.0 && !p.vortexSnapped && p.ageSec >= p.vortexSnapSec) {
				applyVortexSnap(p);
			}
			p.vy -= p.gravity * dt;
			double damp = Math.pow(clampDrag(p.drag), dt * 20.0);
			p.vx *= damp;
			p.vy *= damp;
			p.vz *= damp;
			p.x += p.vx * dt;
			p.y += p.vy * dt;
			p.z += p.vz * dt;
		}
		p.rotX += p.rotSpeedX * dt;
		p.rotY += p.rotSpeedY * dt;
		p.rotZ += p.rotSpeedZ * dt;
	}

	private static void integrateOrbit(VoxelParticle p, float dt) {
		double ax = p.axisDirX;
		double ay = p.axisDirY;
		double az = p.axisDirZ;
		double aLen = Math.sqrt(ax * ax + ay * ay + az * az);
		if (aLen < 1.0E-8 || !Double.isFinite(aLen)) {
			return;
		}
		ax /= aLen;
		ay /= aLen;
		az /= aLen;
		double ox = p.x - p.axisOriginX;
		double oy = p.y - p.axisOriginY;
		double oz = p.z - p.axisOriginZ;
		double angle = p.angularVel * dt;
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		double dot = ox * ax + oy * ay + oz * az;
		// Rodrigues rotation around the normalized axis.
		double cx = ay * oz - az * oy;
		double cy = az * ox - ax * oz;
		double cz = ax * oy - ay * ox;
		double rx = ox * cos + cx * sin + ax * dot * (1.0 - cos);
		double ry = oy * cos + cy * sin + ay * dot * (1.0 - cos);
		double rz = oz * cos + cz * sin + az * dot * (1.0 - cos);
		double axialStep = p.axialSpeed * dt;
		double nx = p.axisOriginX + rx + ax * axialStep;
		double ny = p.axisOriginY + ry + ay * axialStep;
		double nz = p.axisOriginZ + rz + az * axialStep;
		p.vx = (nx - p.x) / dt;
		p.vy = (ny - p.y) / dt;
		p.vz = (nz - p.z) / dt;
		p.x = nx;
		p.y = ny;
		p.z = nz;
		if (Double.isFinite(p.maxAxial) && p.maxAxial > 0.0
				&& dot + axialStep >= p.maxAxial) {
			// Cube streamed past the beam's impact endpoint: expire it now so
			// it never hovers or floats behind the impact.
			p.ageSec = p.lifetimeSec;
			return;
		}
		if (p.vortexSnapSec >= 0.0 && !p.vortexSnapped && p.ageSec >= p.vortexSnapSec) {
			applyVortexSnap(p);
			p.hasOrbit = false;
		}
	}

	private static void applyVortexSnap(VoxelParticle p) {
		p.vortexSnapped = true;
		double ax = p.axisDirX;
		double ay = p.axisDirY;
		double az = p.axisDirZ;
		double aLen = Math.sqrt(ax * ax + ay * ay + az * az);
		double ox = p.x - p.axisOriginX;
		double oy = p.y - p.axisOriginY;
		double oz = p.z - p.axisOriginZ;
		if (aLen > 1.0E-8) {
			ax /= aLen;
			ay /= aLen;
			az /= aLen;
			double dot = ox * ax + oy * ay + oz * az;
			ox -= ax * dot;
			oy -= ay * dot;
			oz -= az * dot;
		}
		double len = Math.sqrt(ox * ox + oy * oy + oz * oz);
		if (len < 1.0E-5) {
			double angle = p.rotY + p.rotX * 0.5;
			ox = Math.cos(angle);
			oy = 0.12;
			oz = Math.sin(angle);
			len = Math.sqrt(ox * ox + oy * oy + oz * oz);
		}
		double speed = Math.max(1.0, p.vortexSnapSpeed);
		p.vx = ox / len * speed;
		p.vy = oy / len * speed + 0.25;
		p.vz = oz / len * speed;
	}

	/** Resets all pools and viewer state completely. */
	public void clear() {
		voxels.clear();
		sprites.clear();
		clearViewer();
	}

	// ------------------------------------------------------------------
	// Deterministic emitter presets
	// ------------------------------------------------------------------

	/**
	 * Spawns a lively orbiting 3D voxel swarm flowing down a beam shaft. Used
	 * for the Beam R3 spawn seed and per-tick stream: cubes span gentle drift
	 * radii {@code 0.15..0.46 * weightScale}, race forward at
	 * {@code 3.2..6.8} blocks/sec with calm {@code 1.4..3.0} rad/s orbit, and
	 * expire once their axial progress passes the beam length ({@code maxAxial}).
	 * Sizes are skewed like lively sparks: CORE {@code 0.032..0.068 * ws},
	 * MID {@code 0.048..0.105 * ws}, EDGE/DARK_CORE {@code 0.055..0.115 * ws}.
	 * Seed cubing spans the whole shaft; stream cubing spawns mostly within
	 * the first {@code 0.02..0.55 * length}.
	 *
	 * <p>Tone allocation is ~40% CORE, ~35% MID and ~25% EDGE (or DARK_CORE
	 * for non-additive Effects such as vortex/rend), independently shuffled
	 * and stratified across the first/middle/last thirds so tones never track
	 * the sequential spawn index.
	 */
	public int emitBeamOrbitSwarm(long visualId, long tickSeed, EffectVfxProfile profile,
			double startX, double startY, double startZ,
			double dirX, double dirY, double dirZ, double length,
			int count, double weightScale, boolean evenSpacing, double reach) {
		if (count <= 0 || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		double[] axis = normalizeOr(dirX, dirY, dirZ, 0.0, 0.0, 1.0);
		if (!(length > 0.0) || !Double.isFinite(length)) {
			return 0;
		}
		double ws = Double.isFinite(weightScale)
				? Math.max(0.75, Math.min(2.25, weightScale)) : 1.0;
		double[] basis = orthonormalBasis(axis[0], axis[1], axis[2]);
		double rightX = basis[3];
		double rightY = basis[4];
		double rightZ = basis[5];
		double upX = basis[6];
		double upY = basis[7];
		double upZ = basis[8];
		Random random = seededRandom(visualId, tickSeed, 0x5EA4B0L);
		boolean additive = safeProfile.additive();
		Tone[] tones = beamOrbitTones(count, additive, random);
		double orbitDirection = ((visualId & 1L) == 0L) ? 1.0 : -1.0;
		int spawned = 0;
		for (int i = 0; i < count; i++) {
			Tone tone = tones[i];
			double fraction = evenSpacing
					? clamp01((i + 0.15 + random.nextDouble() * 0.70) / count)
					: 0.02 + random.nextDouble() * 0.53;
			double axial = fraction * length;
			double angle = random.nextDouble() * Math.PI * 2.0;
			double radial = ws * (0.15 + random.nextDouble() * 0.31);
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double x = startX + axis[0] * axial
					+ (rightX * cos + upX * sin) * radial;
			double y = startY + axis[1] * axial
					+ (rightY * cos + upY * sin) * radial;
			double z = startZ + axis[2] * axial
					+ (rightZ * cos + upZ * sin) * radial;
			if (!passesCull(x, y, z, reach)) {
				continue;
			}
			VoxelParticle p = new VoxelParticle();
			p.x = x;
			p.y = y;
			p.z = z;
			p.hasOrbit = true;
			p.axisOriginX = startX;
			p.axisOriginY = startY;
			p.axisOriginZ = startZ;
			p.axisDirX = axis[0];
			p.axisDirY = axis[1];
			p.axisDirZ = axis[2];
			p.orbitRadius = radial;
			p.angularVel = orbitDirection * (1.4 + random.nextDouble() * 1.6);
			p.axialSpeed = 3.2 + random.nextDouble() * 3.6;
			p.maxAxial = length;
			p.vx = axis[0] * p.axialSpeed;
			p.vy = axis[1] * p.axialSpeed;
			p.vz = axis[2] * p.axialSpeed;
			p.drag = 0.92 + random.nextDouble() * 0.05;
			p.gravity = 0.0;
			p.lifetimeSec = 0.65f + random.nextFloat() * 0.55f;
			p.baseScale = beamOrbitScale(random, tone, ws);
			p.profile = safeProfile;
			p.tone = tone;
			p.rotX = random.nextDouble() * Math.PI * 2.0;
			p.rotY = random.nextDouble() * Math.PI * 2.0;
			p.rotZ = random.nextDouble() * Math.PI * 2.0;
			p.rotSpeedX = signed(random, 10.5);
			p.rotSpeedY = signed(random, 10.5);
			p.rotSpeedZ = signed(random, 10.5);
			if (addVoxel(p)) {
				spawned++;
			}
		}
		return spawned;
	}

	/**
	 * Builds an exact-count ~40% CORE / ~35% MID / ~25% EDGE (or DARK_CORE)
	 * tone list, distributing every tone evenly across the first, middle and
	 * last thirds of the beam and shuffling within each third so tone never
	 * correlates with sequential spawn position.
	 */
	private static Tone[] beamOrbitTones(int count, boolean additive, Random random) {
		Tone edgeTone = additive ? Tone.EDGE : Tone.DARK_CORE;
		Tone[] kinds = { Tone.CORE, Tone.MID, edgeTone };
		int[] totals = {
				Math.round(count * 0.40f),
				Math.round(count * 0.35f),
				0
		};
		totals[2] = count - totals[0] - totals[1];
		int firstEnd = count / 3;
		int secondEnd = (count * 2) / 3;
		int[] capacity = { firstEnd, secondEnd - firstEnd, count - secondEnd };
		List<List<Tone>> thirds = new ArrayList<>(3);
		for (int third = 0; third < 3; third++) {
			thirds.add(new ArrayList<>());
		}
		int offset = 0;
		for (int kind = 0; kind < 3; kind++) {
			for (int k = 0; k < totals[kind]; k++) {
				int chosen = -1;
				for (int step = 0; step < 3; step++) {
					int third = (k + offset + step) % 3;
					if (capacity[third] > 0) {
						chosen = third;
						break;
					}
				}
				if (chosen < 0) {
					chosen = 0;
				}
				thirds.get(chosen).add(kinds[kind]);
				capacity[chosen]--;
			}
			offset = (offset + 1) % 3;
		}
		Tone[] result = new Tone[count];
		int index = 0;
		for (int third = 0; third < 3; third++) {
			List<Tone> bucket = thirds.get(third);
			for (int i = bucket.size() - 1; i > 0; i--) {
				int j = random.nextInt(i + 1);
				Tone tmp = bucket.get(i);
				bucket.set(i, bucket.get(j));
				bucket.set(j, tmp);
			}
			for (Tone tone : bucket) {
				if (index < count) {
					result[index++] = tone;
				}
			}
		}
		while (index < count) {
			result[index++] = Tone.MID;
		}
		return result;
	}

	private static float beamOrbitScale(Random random, Tone tone, double ws) {
		double min;
		double span;
		switch (tone == null ? Tone.MID : tone) {
			case CORE -> {
				min = 0.032;
				span = 0.036;
			}
			case MID -> {
				min = 0.048;
				span = 0.057;
			}
			case EDGE, DARK_CORE -> {
				min = 0.055;
				span = 0.060;
			}
			default -> {
				min = 0.048;
				span = 0.057;
			}
		}
		return clampScale((float) (ws * (min + random.nextDouble() * span)));
	}

	/**
	 * Spawns tumbling micro-cubes spiraling down a beam axis (used by the
	 * compact Cone/Split/Pierce streams). Tone allocation is ~35% EDGE (or
	 * DARK_CORE for non-additive Effects), ~35% MID and ~30% CORE.
	 */
	public int emitBeamHelixVoxels(long visualId, long tickSeed, EffectVfxProfile profile,
			double startX, double startY, double startZ,
			double dirX, double dirY, double dirZ, double length,
			int count, double helixRadius, double reach) {
		if (count <= 0 || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		double[] axis = normalizeOr(dirX, dirY, dirZ, 0.0, 0.0, 1.0);
		if (length <= 0.0 || !Double.isFinite(length)) {
			return 0;
		}
		double radius = Double.isFinite(helixRadius)
				? Math.max(0.02, Math.min(2.5, helixRadius)) : 0.16;
		double[] basis = orthonormalBasis(axis[0], axis[1], axis[2]);
		double rightX = basis[3];
		double rightY = basis[4];
		double rightZ = basis[5];
		double upX = basis[6];
		double upY = basis[7];
		double upZ = basis[8];
		Random random = seededRandom(visualId, tickSeed, 0x51A7E1L);
		boolean additive = safeProfile.additive();
		int spawned = 0;
		for (int i = 0; i < count; i++) {
			Tone tone = beamTone(i, count, additive);
			double fraction = clamp01((i + random.nextDouble()) / count);
			double axial = fraction * length;
			double angle = fraction * Math.PI * 2.0 * 1.75
					+ (random.nextDouble() - 0.5) * 0.65;
			double radial = radius * (0.55 + random.nextDouble() * 0.45);
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double x = startX + axis[0] * axial
					+ (rightX * cos + upX * sin) * radial;
			double y = startY + axis[1] * axial
					+ (rightY * cos + upY * sin) * radial;
			double z = startZ + axis[2] * axial
					+ (rightZ * cos + upZ * sin) * radial;
			if (!passesCull(x, y, z, reach)) {
				continue;
			}
			VoxelParticle p = new VoxelParticle();
			p.x = x;
			p.y = y;
			p.z = z;
			p.hasOrbit = true;
			p.axisOriginX = startX;
			p.axisOriginY = startY;
			p.axisOriginZ = startZ;
			p.axisDirX = axis[0];
			p.axisDirY = axis[1];
			p.axisDirZ = axis[2];
			p.orbitRadius = radial;
			double direction = ((visualId & 1L) == 0L) ? 1.0 : -1.0;
			p.angularVel = direction * (4.2 + random.nextDouble() * 3.4);
			p.axialSpeed = 0.55 + length * 0.12 + random.nextDouble() * 1.2;
			p.vx = axis[0] * p.axialSpeed;
			p.vy = axis[1] * p.axialSpeed;
			p.vz = axis[2] * p.axialSpeed;
			p.drag = 0.90 + random.nextDouble() * 0.06;
			p.gravity = 0.0;
			p.lifetimeSec = 0.45f + random.nextFloat() * 0.50f;
			p.baseScale = scaleForTone(random, tone) * 0.92f;
			p.profile = safeProfile;
			p.tone = tone;
			p.rotX = random.nextDouble() * Math.PI * 2.0;
			p.rotY = random.nextDouble() * Math.PI * 2.0;
			p.rotZ = random.nextDouble() * Math.PI * 2.0;
			p.rotSpeedX = signed(random, 7.0);
			p.rotSpeedY = signed(random, 7.0);
			p.rotSpeedZ = signed(random, 7.0);
			if (addVoxel(p)) {
				spawned++;
			}
		}
		return spawned;
	}

	/**
	 * Spawns an energetic 3D radial explosion of tumbling cubes spanning
	 * {@code radius}, with per-Effect physics presets.
	 */
	public int emitRadialVoxelBurst(long visualId, long tickSeed, EffectVfxProfile profile,
			double centerX, double centerY, double centerZ,
			double radius, int count, double reach) {
		if (count <= 0 || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		double safeRadius = Double.isFinite(radius) && radius > 0.05 ? radius : 1.0;
		String effect = effectKey(safeProfile);
		boolean additive = safeProfile.additive();
		Random random = seededRandom(visualId, tickSeed, 0xB1257L);
		Tone[] tones = burstTones(count, additive, random);
		int spawned = 0;
		for (int i = 0; i < count; i++) {
			Tone tone = tones[i];
			double px;
			double py;
			double pz;
			double vx;
			double vy;
			double vz;
			double drag;
			double gravity;
			float lifetime;
			float scaleFactor = 1.0f;
			double snapSec = -1.0;
			double snapSpeed = 0.0;

			if (effect.contains("ember") || effect.contains("gale")) {
				// Buoyant rising drag: floats upward with light drag.
				lifetime = 0.65f + random.nextFloat() * 0.50f;
				drag = 0.90 + random.nextDouble() * 0.04;
				gravity = effect.contains("gale")
						? -(2.0 + random.nextDouble() * 1.6)
						: -(1.4 + random.nextDouble() * 1.4);
				double[] dir = randomUnitVector(random);
				double dist = safeRadius * (0.06 + random.nextDouble() * 0.18);
				px = centerX + dir[0] * dist;
				py = centerY + dir[1] * dist;
				pz = centerZ + dir[2] * dist;
				double speed = safeRadius * (0.75 + random.nextDouble() * 0.85)
						/ Math.max(0.3, lifetime);
				vx = dir[0] * speed;
				vy = dir[1] * speed + 0.65 + random.nextDouble() * 1.35;
				vz = dir[2] * speed;
			} else if (effect.contains("quake") || effect.contains("rime")) {
				// Gravity drop: heavy downward pull.
				lifetime = 0.55f + random.nextFloat() * 0.40f;
				drag = 0.95 + random.nextDouble() * 0.03;
				gravity = effect.contains("quake")
						? (3.0 + random.nextDouble() * 2.0)
						: (2.0 + random.nextDouble() * 1.8);
				double[] dir = randomUnitVector(random);
				double dist = safeRadius * (0.06 + random.nextDouble() * 0.16);
				px = centerX + dir[0] * dist;
				py = centerY + dir[1] * dist;
				pz = centerZ + dir[2] * dist;
				double speed = safeRadius * (0.70 + random.nextDouble() * 0.80)
						/ Math.max(0.3, lifetime);
				vx = dir[0] * speed;
				vy = dir[1] * speed + 0.55 + random.nextDouble() * 0.85;
				vz = dir[2] * speed;
				scaleFactor = effect.contains("quake") ? 1.08f : 1.0f;
			} else if (effect.contains("vortex")) {
				// Brief inward swirl, then an outward snap around the vertical axis.
				lifetime = 0.55f + random.nextFloat() * 0.45f;
				drag = 0.84 + random.nextDouble() * 0.03;
				gravity = 0.0;
				double angle = random.nextDouble() * Math.PI * 2.0;
				double dist = safeRadius * (0.28 + random.nextDouble() * 0.30);
				double cos = Math.cos(angle);
				double sin = Math.sin(angle);
				px = centerX + cos * dist;
				py = centerY + (random.nextDouble() - 0.5) * safeRadius * 0.12;
				pz = centerZ + sin * dist;
				double inward = 2.0 + random.nextDouble() * 1.2;
				double tangent = 1.0 + random.nextDouble() * 0.9;
				vx = -cos * inward - sin * tangent;
				vy = signed(random, 0.35);
				vz = -sin * inward + cos * tangent;
				snapSec = 0.10 + random.nextDouble() * 0.12;
				snapSpeed = Math.max(1.6, safeRadius * (0.85 + random.nextDouble() * 0.75));
				scaleFactor = 1.08f;
			} else if (effect.contains("shock")) {
				// Erratic high-speed sparks.
				lifetime = 0.25f + random.nextFloat() * 0.30f;
				drag = 0.84 + random.nextDouble() * 0.04;
				gravity = signed(random, 0.75);
				double[] dir = randomUnitVector(random);
				double dist = safeRadius * (0.04 + random.nextDouble() * 0.12);
				px = centerX + dir[0] * dist;
				py = centerY + dir[1] * dist;
				pz = centerZ + dir[2] * dist;
				double speed = safeRadius * (1.45 + random.nextDouble() * 1.05)
						/ Math.max(0.20, lifetime);
				vx = dir[0] * speed + signed(random, 0.9);
				vy = dir[1] * speed + signed(random, 0.9);
				vz = dir[2] * speed + signed(random, 0.9);
				scaleFactor = 0.82f;
			} else if (effect.contains("rend")) {
				// Flat disc-biased slash debris.
				lifetime = 0.45f + random.nextFloat() * 0.40f;
				drag = 0.94 + random.nextDouble() * 0.03;
				gravity = 1.4 + random.nextDouble() * 1.1;
				double angle = random.nextDouble() * Math.PI * 2.0;
				double dist = safeRadius * (0.12 + random.nextDouble() * 0.36);
				double cos = Math.cos(angle);
				double sin = Math.sin(angle);
				px = centerX + cos * dist;
				py = centerY + signed(random, 0.06) * safeRadius;
				pz = centerZ + sin * dist;
				double speed = safeRadius * (0.95 + random.nextDouble() * 0.95)
						/ Math.max(0.3, lifetime);
				double tangent = signed(random, 0.55) * speed;
				vx = cos * speed - sin * tangent;
				vy = signed(random, 0.45);
				vz = sin * speed + cos * tangent;
				scaleFactor = 1.18f;
			} else {
				lifetime = 0.60f + random.nextFloat() * 0.40f;
				drag = 0.92 + random.nextDouble() * 0.04;
				gravity = random.nextBoolean() ? -0.9 : 0.7;
				double[] dir = randomUnitVector(random);
				double dist = safeRadius * (0.05 + random.nextDouble() * 0.16);
				px = centerX + dir[0] * dist;
				py = centerY + dir[1] * dist;
				pz = centerZ + dir[2] * dist;
				double speed = safeRadius * (0.85 + random.nextDouble() * 0.85)
						/ Math.max(0.3, lifetime);
				vx = dir[0] * speed;
				vy = dir[1] * speed + 0.35;
				vz = dir[2] * speed;
			}
			if (!passesCull(px, py, pz, reach)) {
				continue;
			}
			VoxelParticle p = new VoxelParticle();
			p.x = px;
			p.y = py;
			p.z = pz;
			p.vx = vx;
			p.vy = vy;
			p.vz = vz;
			p.drag = drag;
			p.gravity = gravity;
			p.lifetimeSec = lifetime;
			float burstSize = burstScaleForTone(random, tone, safeRadius) * scaleFactor;
			p.baseScale = clampBurstScale(burstSize, safeRadius);
			p.profile = safeProfile;
			p.tone = tone;
			p.axisOriginX = centerX;
			p.axisOriginY = centerY;
			p.axisOriginZ = centerZ;
			p.axisDirX = 0.0;
			p.axisDirY = 1.0;
			p.axisDirZ = 0.0;
			p.vortexSnapSec = snapSec;
			p.vortexSnapSpeed = snapSpeed;
			p.rotX = random.nextDouble() * Math.PI * 2.0;
			p.rotY = random.nextDouble() * Math.PI * 2.0;
			p.rotZ = random.nextDouble() * Math.PI * 2.0;
			double spin = effect.contains("shock") ? 15.0 : 8.0;
			p.rotSpeedX = signed(random, spin);
			p.rotSpeedY = signed(random, spin);
			p.rotSpeedZ = signed(random, spin);
			if (addVoxel(p)) {
				spawned++;
			}
		}
		return spawned;
	}

	/**
	 * Spawns Blink departure suction cubes around a waist-height anchor.
	 * Cubes start on a shell around the anchor with a brief inward velocity
	 * (plus slight tangential swirl) before shrinking away. Tones are shuffled
	 * independently of loop index (~35% CORE, ~35% MID, ~30% EDGE/DARK_CORE).
	 */
	public int emitInwardVoxelSuction(long visualId, long tickSeed, EffectVfxProfile profile,
			double cx, double cy, double cz, double extent, int count, double reach) {
		if (count <= 0 || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		if (!Double.isFinite(cx) || !Double.isFinite(cy) || !Double.isFinite(cz)) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		double safeExtent = Double.isFinite(extent) && extent > 0.05
				? Math.max(0.25, Math.min(8.0, extent)) : 1.25;
		Random random = seededRandom(visualId, tickSeed, 0x1A5C7L);
		boolean additive = safeProfile.additive();
		Tone[] tones = burstTones(count, additive, random);
		int spawned = 0;
		for (int i = 0; i < count; i++) {
			Tone tone = tones[i];
			double[] dir = randomUnitVector(random);
			double shellRadius = safeExtent * (0.35 + random.nextDouble() * 0.60);
			double px = cx + dir[0] * shellRadius;
			double py = cy + dir[1] * shellRadius * 0.72;
			double pz = cz + dir[2] * shellRadius;
			if (!passesCull(px, py, pz, reach)) {
				continue;
			}
			double ox = px - cx;
			double oy = py - cy;
			double oz = pz - cz;
			double len = Math.sqrt(ox * ox + oy * oy + oz * oz);
			if (len < 1.0E-5) {
				ox = dir[0];
				oy = dir[1];
				oz = dir[2];
				len = 1.0;
			}
			double ux = ox / len;
			double uy = oy / len;
			double uz = oz / len;
			double inward = Math.max(0.9, safeExtent * 1.55)
					* (0.70 + random.nextDouble() * 0.75);
			double tangent = 0.22 + random.nextDouble() * 0.40;
			double tx = -uz;
			double tz = ux;
			double tLen = Math.sqrt(tx * tx + tz * tz);
			if (tLen > 1.0E-5) {
				tx /= tLen;
				tz /= tLen;
			} else {
				tx = 1.0;
				tz = 0.0;
			}
			VoxelParticle p = new VoxelParticle();
			p.x = px;
			p.y = py;
			p.z = pz;
			p.vx = -ux * inward + tx * tangent;
			p.vy = -uy * inward * 0.70 + signed(random, 0.14) + 0.06;
			p.vz = -uz * inward + tz * tangent;
			p.drag = 0.94 + random.nextDouble() * 0.03;
			p.gravity = 0.0;
			p.lifetimeSec = 0.20f + random.nextFloat() * 0.18f;
			float size = 0.040f + random.nextFloat() * 0.055f;
			p.baseScale = Math.max(MIN_VOXEL_SCALE, Math.min(0.115f, size));
			p.profile = safeProfile;
			p.tone = tone;
			p.rotX = random.nextDouble() * Math.PI * 2.0;
			p.rotY = random.nextDouble() * Math.PI * 2.0;
			p.rotZ = random.nextDouble() * Math.PI * 2.0;
			p.rotSpeedX = signed(random, 11.0);
			p.rotSpeedY = signed(random, 11.0);
			p.rotSpeedZ = signed(random, 11.0);
			if (addVoxel(p)) {
				spawned++;
			}
		}
		return spawned;
	}

	/**
	 * Scatters tiny CORE/MID voxel breadcrumb sparks along the travel line
	 * from departure to arrival for long Blinks. Tones are shuffled
	 * independently of loop index.
	 */
	public int emitBlinkBreadcrumbs(long visualId, long tickSeed, EffectVfxProfile profile,
			double ax, double ay, double az, double bx, double by, double bz,
			int count, double reach) {
		if (count <= 0 || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		if (!Double.isFinite(ax) || !Double.isFinite(ay) || !Double.isFinite(az)
				|| !Double.isFinite(bx) || !Double.isFinite(by) || !Double.isFinite(bz)) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		Random random = seededRandom(visualId, tickSeed, 0xB2EADL);
		Tone[] tones = new Tone[count];
		int coreCount = (count + 1) / 2;
		for (int i = 0; i < count; i++) {
			tones[i] = i < coreCount ? Tone.CORE : Tone.MID;
		}
		for (int i = count - 1; i > 0; i--) {
			int j = random.nextInt(i + 1);
			Tone tmp = tones[i];
			tones[i] = tones[j];
			tones[j] = tmp;
		}
		double dirX = bx - ax;
		double dirY = by - ay;
		double dirZ = bz - az;
		int spawned = 0;
		for (int i = 0; i < count; i++) {
			double frac = (i + 0.5 + (random.nextDouble() - 0.5) * 0.40) / count;
			frac = clamp01(frac);
			double px = ax + dirX * frac + signed(random, 0.05);
			double py = ay + dirY * frac + signed(random, 0.05);
			double pz = az + dirZ * frac + signed(random, 0.05);
			if (!passesCull(px, py, pz, reach)) {
				continue;
			}
			VoxelParticle p = new VoxelParticle();
			p.x = px;
			p.y = py;
			p.z = pz;
			p.vx = signed(random, 0.16);
			p.vy = 0.03 + random.nextDouble() * 0.10;
			p.vz = signed(random, 0.16);
			p.drag = 0.92 + random.nextDouble() * 0.04;
			p.gravity = -(0.12 + random.nextDouble() * 0.18);
			p.lifetimeSec = 0.35f + random.nextFloat() * 0.35f;
			p.baseScale = 0.038f + random.nextFloat() * 0.032f;
			p.profile = safeProfile;
			p.tone = tones[i];
			p.rotX = random.nextDouble() * Math.PI * 2.0;
			p.rotY = random.nextDouble() * Math.PI * 2.0;
			p.rotZ = random.nextDouble() * Math.PI * 2.0;
			p.rotSpeedX = signed(random, 10.0);
			p.rotSpeedY = signed(random, 10.0);
			p.rotSpeedZ = signed(random, 10.0);
			if (addVoxel(p)) {
				spawned++;
			}
		}
		return spawned;
	}

	/**
	 * Spawns 1-2 tiny, fast-tumbling CORE/MID voxel sparks off a chain
	 * lightning elbow on a 12 FPS crackle step. Fully bounded by the normal
	 * voxel pool caps and cull distance.
	 */
	public int emitChainCrackleVoxels(long visualId, long tickSeed, EffectVfxProfile profile,
			double x, double y, double z, int count) {
		return emitChainCrackleVoxels(visualId, tickSeed, profile, x, y, z, count, 0.0);
	}

	public int emitChainCrackleVoxels(long visualId, long tickSeed, EffectVfxProfile profile,
			double x, double y, double z, int count, double reach) {
		if (count <= 0 || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		Random random = seededRandom(visualId, tickSeed, 0xC4A7C1E5L);
		int spawned = 0;
		for (int i = 0; i < count; i++) {
			Tone tone = ((visualId + tickSeed + i) & 1L) == 0L ? Tone.CORE : Tone.MID;
			double[] dir = randomUnitVector(random);
			double speed = 1.4 + random.nextDouble() * 1.7;
			double px = x + dir[0] * 0.05;
			double py = y + dir[1] * 0.05;
			double pz = z + dir[2] * 0.05;
			if (!passesCull(px, py, pz, reach)) {
				continue;
			}
			VoxelParticle p = new VoxelParticle();
			p.x = px;
			p.y = py;
			p.z = pz;
			p.vx = dir[0] * speed;
			p.vy = dir[1] * speed + 0.25;
			p.vz = dir[2] * speed;
			p.drag = 0.84 + random.nextDouble() * 0.04;
			p.gravity = 0.7 + random.nextDouble() * 0.6;
			p.lifetimeSec = 0.16f + random.nextFloat() * 0.16f;
			p.baseScale = 0.05f + random.nextFloat() * 0.035f;
			p.profile = safeProfile;
			p.tone = tone;
			p.rotX = random.nextDouble() * Math.PI * 2.0;
			p.rotY = random.nextDouble() * Math.PI * 2.0;
			p.rotZ = random.nextDouble() * Math.PI * 2.0;
			p.rotSpeedX = signed(random, 18.0);
			p.rotSpeedY = signed(random, 18.0);
			p.rotSpeedZ = signed(random, 18.0);
			if (addVoxel(p)) {
				spawned++;
			}
		}
		return spawned;
	}

	/**
	 * Spawns slowly rising tumbling cubes around a circular perimeter or area
	 * for Zone, Sigil, Aura and Blink forms.
	 */
	public int emitRisingMotes(long visualId, long tickSeed, EffectVfxProfile profile,
			double centerX, double centerY, double centerZ,
			double radius, int count, boolean perimeterOnly, double reach) {
		if (count <= 0 || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		double safeRadius = Double.isFinite(radius) && radius > 0.05 ? radius : 1.0;
		boolean additive = safeProfile.additive();
		Random random = seededRandom(visualId, tickSeed, 0x8191A7L);
		int spawned = 0;
		for (int i = 0; i < count; i++) {
			Tone tone = moteTone(i, count, additive);
			double angle = random.nextDouble() * Math.PI * 2.0;
			double r;
			if (perimeterOnly) {
				r = safeRadius * (0.88 + random.nextDouble() * 0.16);
			} else {
				r = safeRadius * Math.sqrt(random.nextDouble());
			}
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double x = centerX + cos * r;
			double y = centerY + random.nextDouble() * 0.28;
			double z = centerZ + sin * r;
			if (!passesCull(x, y, z, reach)) {
				continue;
			}
			VoxelParticle p = new VoxelParticle();
			p.x = x;
			p.y = y;
			p.z = z;
			double drift = 0.10 + random.nextDouble() * 0.16;
			p.vx = -sin * drift + cos * signed(random, 0.08);
			p.vy = 0.18 + random.nextDouble() * 0.45;
			p.vz = cos * drift + sin * signed(random, 0.08);
			p.drag = 0.92 + random.nextDouble() * 0.05;
			p.gravity = -(0.25 + random.nextDouble() * 0.55);
			p.lifetimeSec = 1.0f + random.nextFloat() * 1.2f;
			p.baseScale = clampScale(scaleForTone(random, tone) * 0.82f);
			p.profile = safeProfile;
			p.tone = tone;
			p.rotX = random.nextDouble() * Math.PI * 2.0;
			p.rotY = random.nextDouble() * Math.PI * 2.0;
			p.rotZ = random.nextDouble() * Math.PI * 2.0;
			p.rotSpeedX = signed(random, 4.5);
			p.rotSpeedY = signed(random, 4.5);
			p.rotSpeedZ = signed(random, 4.5);
			if (addVoxel(p)) {
				spawned++;
			}
		}
		return spawned;
	}

	public int emitBeamHelixVoxels(long visualId, long tickSeed, EffectVfxProfile profile,
			double startX, double startY, double startZ,
			double dirX, double dirY, double dirZ, double length,
			int count, double helixRadius) {
		return emitBeamHelixVoxels(visualId, tickSeed, profile,
				startX, startY, startZ, dirX, dirY, dirZ, length, count, helixRadius, 0.0);
	}

	public int emitRadialVoxelBurst(long visualId, long tickSeed, EffectVfxProfile profile,
			double centerX, double centerY, double centerZ, double radius, int count) {
		return emitRadialVoxelBurst(visualId, tickSeed, profile,
				centerX, centerY, centerZ, radius, count, 0.0);
	}

	public int emitRisingMotes(long visualId, long tickSeed, EffectVfxProfile profile,
			double centerX, double centerY, double centerZ,
			double radius, int count, double reach) {
		return emitRisingMotes(visualId, tickSeed, profile, centerX, centerY, centerZ,
				radius, count, true, reach);
	}

	public int emitRisingMotes(long visualId, long tickSeed, EffectVfxProfile profile,
			double centerX, double centerY, double centerZ,
			double radius, int count, boolean perimeterOnly) {
		return emitRisingMotes(visualId, tickSeed, profile, centerX, centerY, centerZ,
				radius, count, perimeterOnly, 0.0);
	}

	/**
	 * Spawns a single centered or offset 8-frame pixel-art flipbook sprite.
	 * Returns 1 when spawned, 0 when culled/OFF/invalid.
	 */
	public int emitFlipbook(long visualId, long tickSeed, EffectVfxProfile profile,
			double x, double y, double z, Sheet sheet,
			float startScale, float endScale, float lifetimeSec, float rollRad,
			boolean additive, boolean dissolveTail, double reach) {
		if (detail == ClientConfig.VfxDetail.OFF || sheet == null) {
			return 0;
		}
		if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
			return 0;
		}
		if (!passesCull(x, y, z, reach)) {
			return 0;
		}
		EffectVfxProfile safeProfile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		Random random = seededRandom(visualId, tickSeed, 0xF11B00C5L);
		FlipbookSprite sprite = new FlipbookSprite();
		sprite.x = x;
		sprite.y = y;
		sprite.z = z;
		sprite.vx = signed(random, 0.08);
		sprite.vy = 0.06 + random.nextDouble() * 0.10;
		sprite.vz = signed(random, 0.08);
		sprite.drag = 0.90 + random.nextDouble() * 0.06;
		if (!Float.isFinite(startScale) || startScale <= 0.0f) {
			startScale = 1.0f;
		}
		if (!Float.isFinite(endScale) || endScale <= 0.0f) {
			endScale = startScale;
		}
		sprite.startScale = startScale;
		sprite.endScale = endScale;
		sprite.lifetimeSec = Float.isFinite(lifetimeSec) && lifetimeSec > 0.0f
				? Math.max(0.08f, Math.min(5.0f, lifetimeSec)) : 0.4f;
		sprite.rollRad = Float.isFinite(rollRad) ? rollRad : 0.0f;
		sprite.sheet = sheet;
		sprite.profile = safeProfile;
		sprite.additive = additive;
		sprite.dissolveTail = dissolveTail;
		return addSprite(sprite) ? 1 : 0;
	}

	public int emitFlipbook(long visualId, long tickSeed, EffectVfxProfile profile,
			double x, double y, double z, Sheet sheet,
			float scale, float lifetimeSec, boolean additive, boolean dissolveTail, double reach) {
		return emitFlipbook(visualId, tickSeed, profile, x, y, z, sheet,
				scale, scale * 1.15f, lifetimeSec, 0.0f, additive, dissolveTail, reach);
	}

	public int emitFlipbook(long visualId, long tickSeed, EffectVfxProfile profile,
			double x, double y, double z, Sheet sheet,
			float startScale, float endScale, float lifetimeSec,
			boolean additive, boolean dissolveTail, double reach) {
		return emitFlipbook(visualId, tickSeed, profile, x, y, z, sheet,
				startScale, endScale, lifetimeSec, 0.0f, additive, dissolveTail, reach);
	}

	public int emitFlipbook(long visualId, long tickSeed, EffectVfxProfile profile,
			double x, double y, double z, Sheet sheet,
			float startScale, float endScale, float lifetimeSec, float rollRad,
			boolean additive, boolean dissolveTail) {
		return emitFlipbook(visualId, tickSeed, profile, x, y, z, sheet,
				startScale, endScale, lifetimeSec, rollRad, additive, dissolveTail, 0.0);
	}

	public int emitFlipbook(long visualId, long tickSeed, EffectVfxProfile profile,
			double x, double y, double z, Sheet sheet,
			float scale, float lifetimeSec, boolean additive, boolean dissolveTail) {
		return emitFlipbook(visualId, tickSeed, profile, x, y, z, sheet,
				scale, scale * 1.15f, lifetimeSec, 0.0f, additive, dissolveTail, 0.0);
	}

	// ------------------------------------------------------------------
	// Internal helpers
	// ------------------------------------------------------------------

	private boolean passesCull(double x, double y, double z, double reach) {
		if (!viewerValid) {
			return true;
		}
		double dx = x - viewerX;
		double dy = y - viewerY;
		double dz = z - viewerZ;
		double limit = cullDistanceFor(reach);
		return dx * dx + dy * dy + dz * dz <= limit * limit;
	}

	private static Tone beamTone(int index, int count, boolean additive) {
		double fraction = count <= 0 ? 0.5 : (index + 0.5) / count;
		if (fraction < 0.35) {
			return additive ? Tone.EDGE : Tone.DARK_CORE;
		}
		if (fraction < 0.70) {
			return Tone.MID;
		}
		return Tone.CORE;
	}

	/**
	 * Exact-count ~35% CORE / ~35% MID / ~30% EDGE (additive) or DARK_CORE
	 * (non-additive) tone list, Fisher-Yates shuffled independently of loop
	 * index so bright sparks and saturated/dark debris mix evenly in all
	 * directions instead of clustering by spawn index.
	 */
	static Tone[] burstTones(int count, boolean additive, Random random) {
		int safeCount = Math.max(0, count);
		Tone[] result = new Tone[safeCount];
		if (safeCount == 0) {
			return result;
		}
		int core = Math.round(safeCount * 0.35f);
		int mid = Math.round(safeCount * 0.35f);
		int edge = safeCount - core - mid;
		Tone edgeTone = additive ? Tone.EDGE : Tone.DARK_CORE;
		int index = 0;
		for (int i = 0; i < core; i++) {
			result[index++] = Tone.CORE;
		}
		for (int i = 0; i < mid; i++) {
			result[index++] = Tone.MID;
		}
		for (int i = 0; i < edge; i++) {
			result[index++] = edgeTone;
		}
		Random rng = random == null ? new Random(0L) : random;
		for (int i = result.length - 1; i > 0; i--) {
			int j = rng.nextInt(i + 1);
			Tone tmp = result[i];
			result[i] = result[j];
			result[j] = tmp;
		}
		return result;
	}

	/**
	 * Sublinear radial-burst cube size growth: 1.0 at radius &lt;= 3, rising
	 * to 1.5 at radius 12 (so the 0.035..0.12 normal range grows modestly to
	 * a 0.18 ceiling and huge detonations never spawn 0.28 bricks).
	 */
	public static float burstSizeScale(double radius) {
		float r = Double.isFinite(radius) ? (float) Math.max(0.0, Math.min(64.0, radius)) : 1.0f;
		float norm = clamp01((r - 3.0f) / 9.0f);
		return 1.0f + 0.5f * (float) Math.sqrt(norm);
	}

	static float burstMaxScale(double radius) {
		return Math.min(0.18f, 0.12f * burstSizeScale(radius));
	}

	static float burstMinScale(double radius) {
		return Math.min(0.06f, 0.035f * burstSizeScale(radius));
	}

	private static float burstScaleForTone(Random random, Tone tone, double radius) {
		float min = burstMinScale(radius);
		float max = burstMaxScale(radius);
		float t = random.nextFloat();
		float fraction = switch (tone == null ? Tone.MID : tone) {
			case CORE -> 0.05f + t * 0.55f;
			case MID -> 0.20f + t * 0.70f;
			case EDGE -> 0.40f + t * 0.60f;
			case DARK_CORE -> 0.55f + t * 0.45f;
		};
		return min + (max - min) * fraction;
	}

	private static float clampBurstScale(float scale, double radius) {
		float max = burstMaxScale(radius);
		if (!Float.isFinite(scale)) {
			return Math.min(max, 0.08f);
		}
		return Math.max(0.035f, Math.min(max, scale));
	}

	private static Tone moteTone(int index, int count, boolean additive) {
		double fraction = count <= 0 ? 0.5 : (index + 0.5) / count;
		if (additive) {
			if (fraction < 0.20) {
				return Tone.CORE;
			}
			if (fraction < 0.75) {
				return Tone.MID;
			}
			return Tone.EDGE;
		}
		if (fraction < 0.15) {
			return Tone.CORE;
		}
		if (fraction < 0.45) {
			return Tone.MID;
		}
		if (fraction < 0.70) {
			return Tone.EDGE;
		}
		return Tone.DARK_CORE;
	}

	private static float scaleForTone(Random random, Tone tone) {
		float base = 0.05f + random.nextFloat() * 0.09f;
		return switch (tone) {
			case CORE -> Math.max(0.05f, base * 0.72f);
			case MID -> base;
			case EDGE -> Math.max(0.05f, base * 1.12f);
			case DARK_CORE -> 0.11f + random.nextFloat() * 0.08f;
		};
	}

	private static float clampScale(float scale) {
		if (!Float.isFinite(scale)) {
			return 0.10f;
		}
		return Math.max(MIN_VOXEL_SCALE, Math.min(MAX_VOXEL_SCALE, scale));
	}

	private static double clampDrag(double drag) {
		if (!Double.isFinite(drag)) {
			return 0.92;
		}
		return Math.max(MIN_DRAG, Math.min(MAX_DRAG, drag));
	}

	private static double clamp01(double value) {
		if (!Double.isFinite(value)) {
			return 0.0;
		}
		return value < 0.0 ? 0.0 : Math.min(value, 1.0);
	}

	private static float clamp01(float value) {
		if (!Float.isFinite(value)) {
			return 0.0f;
		}
		return value < 0.0f ? 0.0f : Math.min(value, 1.0f);
	}

	private static float lerpT(float partialTick) {
		if (!Float.isFinite(partialTick)) {
			return 0.0f;
		}
		return Math.max(0.0f, Math.min(1.0f, partialTick));
	}

	private static double signed(Random random, double magnitude) {
		return (random.nextDouble() * 2.0 - 1.0) * magnitude;
	}

	private static double[] randomUnitVector(Random random) {
		double z = random.nextDouble() * 2.0 - 1.0;
		double angle = random.nextDouble() * Math.PI * 2.0;
		double r = Math.sqrt(Math.max(0.0, 1.0 - z * z));
		return new double[] { Math.cos(angle) * r, z, Math.sin(angle) * r };
	}

	private static double[] normalizeOr(double x, double y, double z,
			double fallbackX, double fallbackY, double fallbackZ) {
		double length = Math.sqrt(x * x + y * y + z * z);
		if (!Double.isFinite(length) || length < 1.0E-8) {
			return new double[] { fallbackX, fallbackY, fallbackZ };
		}
		return new double[] { x / length, y / length, z / length };
	}

	/** Returns [fx,fy,fz, rx,ry,rz, ux,uy,uz] for an axis, singularity-safe. */
	private static double[] orthonormalBasis(double dx, double dy, double dz) {
		double[] f = normalizeOr(dx, dy, dz, 0.0, 0.0, 1.0);
		double fx = f[0];
		double fy = f[1];
		double fz = f[2];
		double brx;
		double bry;
		double brz;
		if (Math.abs(fy) > 0.95) {
			brx = 0.0;
			bry = fz;
			brz = -fy;
		} else {
			brx = -fz;
			bry = 0.0;
			brz = fx;
		}
		double brLen = Math.sqrt(brx * brx + bry * bry + brz * brz);
		if (brLen < 1.0E-8) {
			brx = 1.0;
			bry = 0.0;
			brz = 0.0;
		} else {
			brx /= brLen;
			bry /= brLen;
			brz /= brLen;
		}
		double ux = bry * fz - brz * fy;
		double uy = brz * fx - brx * fz;
		double uz = brx * fy - bry * fx;
		double upLen = Math.sqrt(ux * ux + uy * uy + uz * uz);
		if (upLen < 1.0E-8) {
			ux = 0.0;
			uy = 1.0;
			uz = 0.0;
		} else {
			ux /= upLen;
			uy /= upLen;
			uz /= upLen;
		}
		return new double[] { fx, fy, fz, brx, bry, brz, ux, uy, uz };
	}

	private static String effectKey(EffectVfxProfile profile) {
		String id = profile == null || profile.id() == null ? "" : profile.id();
		String lower = id.trim().toLowerCase(Locale.ROOT);
		int colon = lower.indexOf(':');
		if (colon >= 0) {
			lower = lower.substring(colon + 1);
		}
		int slash = lower.lastIndexOf('/');
		if (slash >= 0) {
			lower = lower.substring(slash + 1);
		}
		if (lower.endsWith(".json")) {
			lower = lower.substring(0, lower.length() - ".json".length());
		}
		return lower;
	}

	private static Random seededRandom(long visualId, long tickSeed, long salt) {
		long seed = visualId * 0x9E3779B97F4A7C15L
				^ tickSeed * 0xBF58476D1CE4E5B9L
				^ salt * 0x94D049BB133111EBL
				^ 0xD1B54A32D192ED03L;
		seed ^= seed >>> 30;
		seed *= 0xBF58476D1CE4E5B9L;
		seed ^= seed >>> 27;
		seed *= 0x94D049BB133111EBL;
		seed ^= seed >>> 31;
		return new Random(seed);
	}

	/**
	 * Profile-driven bright edge tone for non-additive, non-bloomed EDGE cubes:
	 * keeps the active Effect's exact edgeColor hue but normalizes its brightest
	 * channel to ~235 so dark authored edge stops (e.g. Ember's #7A1A12 crimson
	 * or Rime's #1F3F7A ice-blue) read as bold saturated cubes instead of muddy
	 * brown/black blocks. Never hardcodes any Effect color.
	 */
	public static int vividEdgeColor(EffectVfxProfile profile) {
		EffectVfxProfile safe = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		int rgb = safe.edgeColor() & 0xFFFFFF;
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		int max = Math.max(r, Math.max(g, b));
		if (max <= 0) {
			return safe.midColor();
		}
		float scale = Math.min(4.0f, 235.0f / max);
		if (max >= 210) {
			scale = 1.0f;
		}
		int outR = Math.min(255, Math.round(r * scale));
		int outG = Math.min(255, Math.round(g * scale));
		int outB = Math.min(255, Math.round(b * scale));
		return ((outR & 0xFF) << 16) | ((outG & 0xFF) << 8) | (outB & 0xFF);
	}

	/** Linear RGB mix helper used for the DARK_CORE obsidian tint. */
	public static int mixRgb(int fromRgb, int toRgb, float t) {
		float k = clamp01(t);
		int fr = (fromRgb >> 16) & 0xFF;
		int fg = (fromRgb >> 8) & 0xFF;
		int fb = fromRgb & 0xFF;
		int tr = (toRgb >> 16) & 0xFF;
		int tg = (toRgb >> 8) & 0xFF;
		int tb = toRgb & 0xFF;
		int r = Math.round(fr + (tr - fr) * k);
		int g = Math.round(fg + (tg - fg) * k);
		int b = Math.round(fb + (tb - fb) * k);
		return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
	}
}

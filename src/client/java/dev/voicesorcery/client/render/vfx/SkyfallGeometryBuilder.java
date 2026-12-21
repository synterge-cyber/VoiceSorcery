package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.geometry.SkyfallGeometry;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Hybrid Skyfall support: resolved-extent ground telegraph + overhead
 * convergence flare, deterministic slanted meteor trajectories, {@code -Y}
 * velocity alignment for {@code skyfall_meteor}, sublinear/capped meteor mesh
 * scale, feathered additive wakes, and impact shockwave rings.
 */
public final class SkyfallGeometryBuilder {
	static final float DEFAULT_EXTENT = 2.0f;
	public static final float MIN_SPAWN_HEIGHT = 16.0f;
	public static final float MAX_SPAWN_HEIGHT = 24.0f;
	public static final int DESCENT_TICKS = 14;
	public static final int DEFAULT_INTERVAL_TICKS = SkyfallGeometry.IMPACT_INTERVAL_TICKS;
	public static final double MIN_SLANT_DEGREES = 10.0;
	public static final double MAX_SLANT_DEGREES = 16.0;
	static final float GROUND_RING_Y = 0.06f;

	private SkyfallGeometryBuilder() {
	}

	static float resolvedExtent(double rawExtent) {
		if (!Double.isFinite(rawExtent) || rawExtent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, rawExtent);
	}

	/** {@code clamp(0.75 + 0.25 * sqrt(extent), 0.75, 3.0) * clamp(weightScale, 0.75, 1.5)}. */
	public static float modelScale(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		float base = clamp(0.75f + 0.25f * (float) Math.sqrt(extent), 0.75f, 3.0f);
		return base * clampWeight(weightScale, 0.75f, 1.5f);
	}

	/** Meteor spawn height above the impact point: 16-24 blocks, scaling modestly with extent. */
	public static float spawnHeight(double rawExtent) {
		float extent = resolvedExtent(rawExtent);
		return clamp(18.0f + 0.5f * (float) Math.sqrt(extent), MIN_SPAWN_HEIGHT, MAX_SPAWN_HEIGHT);
	}

	/** Subtle overhead convergence flare radius; intentionally much smaller than the extent. */
	public static float overheadFlareRadius(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		return clamp(0.9f + 0.35f * (float) Math.sqrt(extent), 0.9f, 3.4f)
				* clampWeight(weightScale, 0.75f, 1.25f);
	}

	/** Deterministic per-meteor slant off-vertical in 10-16 degrees. */
	public static float slantAngleRadians(long visualId, int index) {
		double t = hash01(visualId * 0x9E3779B97F4A7C15L + index * 0xC2B2AE3D27D4EB4FL
				+ 0x165667B19E3779F9L);
		double degrees = MIN_SLANT_DEGREES + (MAX_SLANT_DEGREES - MIN_SLANT_DEGREES) * t;
		return (float) Math.toRadians(degrees);
	}

	/** Deterministic per-meteor approach azimuth. */
	public static float azimuthRadians(long visualId, int index) {
		double t = hash01(visualId * 0xD6E8FEB86659FD93L + index * 0x94D049BB133111EBL
				+ 0x7F4A7C159E3779B9L);
		return (float) (t * Math.PI * 2.0);
	}

	/**
	 * Spawn offset relative to the impact point: lateral displacement from the
	 * deterministic slant plus vertical height. Velocity is the negation of this
	 * vector so the nose touches the impact point exactly at progress 1.
	 */
	public static double[] meteorSpawnOffset(long visualId, int index, double rawExtent) {
		float height = spawnHeight(rawExtent);
		float slant = slantAngleRadians(visualId, index);
		float azimuth = azimuthRadians(visualId, index);
		double horizontal = height * Math.tan(slant);
		return new double[] {
				Math.cos(azimuth) * horizontal,
				height,
				Math.sin(azimuth) * horizontal
		};
	}

	/** Nose position relative to the volley center at descent progress in [0, 1]. */
	public static double[] meteorNoseOffset(long visualId, int index, int count, double rawExtent,
			double spacing, float progress) {
		Vec3 impact = SkyfallGeometry.impactOffset(index, count, spacing);
		double[] spawn = meteorSpawnOffset(visualId, index, rawExtent);
		double remaining = 1.0 - SpellGeometryUtil.clamp01(progress);
		return new double[] {
				impact.x + spawn[0] * remaining,
				impact.y + spawn[1] * remaining,
				impact.z + spawn[2] * remaining
		};
	}

	/**
	 * Quaternion rotating the model's local {@code -Y} travel axis onto the
	 * normalized velocity vector. Degenerate input falls back to straight down.
	 */
	public static Quaternionf alignMinusYToVelocity(double vx, double vy, double vz) {
		double length = Math.sqrt(vx * vx + vy * vy + vz * vz);
		if (!Double.isFinite(length) || length < 1.0E-8) {
			return new Quaternionf();
		}
		double dx = vx / length;
		double dy = vy / length;
		double dz = vz / length;
		Vector3f from = new Vector3f(0.0f, -1.0f, 0.0f);
		Vector3f to = new Vector3f((float) dx, (float) dy, (float) dz);
		return new Quaternionf().rotateTo(from, to);
	}

	public static int meteorImpactTick(int index, int delayTicks, int intervalTicks) {
		int safeIndex = Math.max(0, index);
		int safeDelay = Math.max(0, delayTicks);
		int step = intervalTicks > 0 ? intervalTicks : DEFAULT_INTERVAL_TICKS;
		return safeDelay + safeIndex * step;
	}

	/** Descent progress in [0, 1]; reaches exactly 1 on the scheduled impact tick. */
	public static float descentProgress(float ageTicks, int index, int delayTicks, int intervalTicks) {
		int impactTick = meteorImpactTick(index, delayTicks, intervalTicks);
		float startTick = impactTick - DESCENT_TICKS;
		float age = Float.isFinite(ageTicks) ? Math.max(0.0f, ageTicks) : 0.0f;
		return SpellGeometryUtil.clamp01((age - startTick) / DESCENT_TICKS);
	}

	/** Seconds since this staggered meteor entered its descent (drives spawn then idle). */
	public static float meteorAgeSeconds(float ageTicks, int index, int delayTicks, int intervalTicks) {
		int impactTick = meteorImpactTick(index, delayTicks, intervalTicks);
		float startTick = impactTick - DESCENT_TICKS;
		float age = Float.isFinite(ageTicks) ? Math.max(0.0f, ageTicks) : 0.0f;
		return Math.max(0.0f, age - startTick) / 20.0f;
	}

	/** Crisp rotating ground warning ring (full resolved radius) + overhead convergence flare. */
	public static void buildAccents(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail,
			boolean irisActive) {
		if (shellVc == null || pose == null || item == null || detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float extent = resolvedExtent(item.radius());
		float ws = item.weightScale();
		float endingFade = item.ending()
				? 1.0f - SpellGeometryUtil.smoothstep(item.progress()) : 1.0f;
		if (endingFade <= 0.002f) {
			return;
		}
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		float band = clamp(0.06f + extent * 0.012f, 0.06f, 0.36f)
				* clampWeight(ws, 0.75f, 1.5f);
		int sides = extent > 12.0f
				? (detail == VfxDetail.REDUCED ? 32 : 64)
				: (detail == VfxDetail.REDUCED ? 20 : 44);
		float spin = item.ageSeconds() * 1.05f + item.visualId() * 0.17f;
		float breath = 0.84f + 0.16f * (float) Math.sin(item.ageSeconds() * 2.6 + extent * 0.13);
		float ringAlpha = 0.80f * breath * endingFade;
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, GROUND_RING_Y, 0.0f, horizontal,
				Math.max(0.02f, extent - band), extent + band,
				Math.max(0.024f, band * 0.52f), sides, spin, ringAlpha, 0.0f,
				profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
		if (detail == VfxDetail.FULL) {
			float inner = Math.max(0.25f, extent * 0.82f);
			float innerBand = Math.max(0.02f, band * 0.45f);
			SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, GROUND_RING_Y + 0.010f, 0.0f,
					horizontal, Math.max(0.02f, inner - innerBand), inner + innerBand,
					Math.max(0.018f, innerBand * 0.38f), Math.max(18, sides / 2),
					-spin * 1.35f, ringAlpha * 0.34f, 0.0f, profile, shaderMode,
					scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		}
		int markers = detail == VfxDetail.REDUCED ? 3 : 4;
		float markerBand = Math.max(0.05f, band * 1.35f);
		for (int i = 0; i < markers; i++) {
			double start = spin * 1.45 + i * (Math.PI * 2.0 / markers);
			SpellFxMeshUtil.emitFeatheredArcRing(shellVc, pose, 0.0f, GROUND_RING_Y + 0.020f, 0.0f,
					horizontal, Math.max(0.02f, extent - markerBand), extent + markerBand,
					Math.max(0.024f, markerBand * 0.42f), start, 0.52, Math.max(4, sides / 10),
					ringAlpha * 0.95f, 0.0f, profile, shaderMode, scrollU, scrollV, emissive,
					camLocalX, camLocalY, camLocalZ);
		}

		// Subtle overhead convergence flare at the meteor spawn height.
		float height = spawnHeight(item.radius());
		float flareRadius = overheadFlareRadius(item.radius(), ws);
		float flareBand = clamp(0.05f + flareRadius * 0.22f, 0.08f, 0.45f);
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, height + 0.02f, 0.0f, horizontal,
				Math.max(0.02f, flareRadius - flareBand), flareRadius + flareBand,
				Math.max(0.03f, flareBand * 0.40f), detail == VfxDetail.REDUCED ? 20 : 32,
				-spin * 0.75f, 0.38f * endingFade, 0.0f, profile, shaderMode,
				scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, height + 0.03f, 0.0f, horizontal,
				Math.max(0.02f, flareRadius * 0.45f), Math.max(0.05f, flareRadius * 0.68f),
				0.025f, detail == VfxDetail.REDUCED ? 16 : 24, spin * 1.1f,
				0.24f * endingFade, 0.0f, profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
	}

	/** Feathered additive wakes trailing behind every currently-descending meteor. */
	public static void buildMeteorWakes(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail,
			boolean irisActive) {
		if (shellVc == null || pose == null || item == null || detail == VfxDetail.OFF) {
			return;
		}
		int count = Math.max(1, item.count());
		float scale = modelScale(item.radius(), item.weightScale());
		float endingFade = item.ending()
				? 1.0f - SpellGeometryUtil.smoothstep(item.progress()) : 1.0f;
		if (endingFade <= 0.002f) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float tailLength = 1.95f * scale;
		float wakeLength = 2.8f + 1.8f * scale;
		int points = detail == VfxDetail.REDUCED ? 5 : 7;
		for (int i = 0; i < count; i++) {
			float progress = descentProgress(item.ageTicks(), i, item.delayTicks(), item.intervalTicks());
			if (progress <= 0.0f || progress >= 1.0f) {
				continue;
			}
			double[] nose = meteorNoseOffset(item.visualId(), i, count, item.radius(),
					item.spacing(), progress);
			double[] spawn = meteorSpawnOffset(item.visualId(), i, item.radius());
			double spawnLen = Math.sqrt(spawn[0] * spawn[0] + spawn[1] * spawn[1] + spawn[2] * spawn[2]);
			if (spawnLen < 1.0E-6) {
				continue;
			}
			double tx = spawn[0] / spawnLen;
			double ty = spawn[1] / spawnLen;
			double tz = spawn[2] / spawnLen;
			double sx = nose[0] + tx * tailLength;
			double sy = nose[1] + ty * tailLength;
			double sz = nose[2] + tz * tailLength;
			double[] side = perpendicular(tx, ty, tz);
			double[] px = new double[points];
			double[] py = new double[points];
			double[] pz = new double[points];
			double waveSeed = item.visualId() * 0.37 + i * 1.71 + item.ageSeconds() * 2.4;
			for (int p = 0; p < points; p++) {
				double u = p / (double) (points - 1);
				double along = wakeLength * u;
				double wave = Math.sin(waveSeed + u * 4.2) * 0.10 * scale * u;
				px[p] = sx + tx * along + side[0] * wave;
				py[p] = sy + ty * along + side[1] * wave;
				pz[p] = sz + tz * along + side[2] * wave;
			}
			float headWidth = clamp(0.20f * scale, 0.14f, 0.62f);
			float headAlpha = 0.58f * endingFade;
			SpellFxMeshUtil.emitTaperedRibbon(shellVc, pose, px, py, pz, points,
					headWidth, 0.015f, camLocalX, camLocalY, camLocalZ,
					profile, shaderMode, scrollU, scrollV, emissive,
					0.0f, headAlpha, 0.0f, 0.62f, 1.15f);
		}
	}

	/** Expanding impact shockwave ring spanning the resolved extent. */
	public static void buildImpactRipple(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail,
			boolean irisActive) {
		if (shellVc == null || pose == null || item == null || detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float extent = resolvedExtent(item.radius());
		float ws = item.weightScale();
		float t = SpellGeometryUtil.clamp01(item.progress());
		float ringR = extent * (0.14f + 0.91f * easeOutCubic(t));
		float band = clamp(0.07f + extent * 0.012f, 0.07f, 0.38f)
				* clampWeight(ws, 0.75f, 1.5f) * (0.80f + 0.70f * t);
		float alpha = 0.92f * (1.0f - SpellGeometryUtil.smoothstep(t));
		if (alpha <= 0.002f || ringR <= 0.02f) {
			return;
		}
		int sides = detail == VfxDetail.REDUCED ? 24 : (extent > 12.0f ? 64 : 44);
		double[] horizontal = SpellGeometryUtil.orthonormalBasis(0.0, 1.0, 0.0);
		SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, GROUND_RING_Y + 0.03f, 0.0f,
				horizontal, Math.max(0.015f, ringR - band), ringR + band,
				Math.max(0.024f, band * 0.48f), sides,
				item.visualId() * 0.41f + t * 1.4f, alpha, 0.12f * t,
				profile, shaderMode, scrollU, scrollV, emissive,
				camLocalX, camLocalY, camLocalZ);
		if (detail == VfxDetail.FULL && item.count() > 1) {
			float innerR = ringR * 0.66f;
			float innerBand = Math.max(0.02f, band * 0.42f);
			if (innerR > 0.06f) {
				SpellFxMeshUtil.emitFeatheredRing(shellVc, pose, 0.0f, GROUND_RING_Y + 0.038f, 0.0f,
						horizontal, Math.max(0.015f, innerR - innerBand), innerR + innerBand,
						Math.max(0.018f, innerBand * 0.38f), Math.max(18, sides / 2),
						-item.visualId() * 0.27f - t * 1.1f, alpha * 0.40f, 0.10f * t,
						profile, shaderMode, scrollU, scrollV, emissive,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static double[] perpendicular(double tx, double ty, double tz) {
		double ax = 0.0;
		double ay = 0.0;
		double az = 1.0;
		if (Math.abs(tz) > 0.92) {
			ax = 1.0;
			az = 0.0;
		}
		double cx = ty * az - tz * ay;
		double cy = tz * ax - tx * az;
		double cz = tx * ay - ty * ax;
		double len = Math.sqrt(cx * cx + cy * cy + cz * cz);
		if (len < 1.0E-6) {
			return new double[]{ 1.0, 0.0, 0.0 };
		}
		return new double[]{ cx / len, cy / len, cz / len };
	}

	private static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	private static double hash01(long seed) {
		long z = seed * 0x9E3779B97F4A7C15L + 0x632BE59BD9B4E019L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		z = z ^ (z >>> 31);
		return (z >>> 11) * 0x1.0p-53;
	}

	private static float clampWeight(float weightScale, float min, float max) {
		return clamp(Float.isFinite(weightScale) ? weightScale : 1.0f, min, max);
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}

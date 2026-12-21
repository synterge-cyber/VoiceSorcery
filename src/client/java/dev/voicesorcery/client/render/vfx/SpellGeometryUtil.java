package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * Shared vertex emission, ramp/color parameter and math helpers for the
 * procedural spell geometry builders.
 *
 * <p>In custom-shader mode vertices encode {@code (dissolve, emissiveBoost,
 * fresnelNorm, alpha)} into the NEW_ENTITY Color attribute, matching
 * {@code spell_energy.fsh}. UV1 is repurposed as two integer shader channels:
 * {@code UV1.x = coreMix * 255} (unmasked incandescent core) and
 * {@code UV1.y = glowMode} stored as a raw 16-bit integer, never normalized:
 * {@code 0} standard energy mesh, {@code 1} textured additive glow, {@code 2}
 * procedural soft radial glow, {@code 3} Fresnel sleeve, {@code 4} helix
 * ribbon, {@code 5} 3D hoop, {@code 6} solid core / orb, {@code 7} pixel-energy
 * plane, {@code 8} flipbook sheet, {@code 9} ribbon, {@code 10} ring band,
 * {@code 11} additive glow core. The vertex shader converts this directly
 * with {@code float(UV1.y)} so raw modes reach the fragment shader unclamped.
 * UV2 always carries {@link LightTexture#FULL_BRIGHT}. In Iris
 * fallback mode vertices carry direct RGBA color sampled from the active Effect
 * ramp (or a glow tint) for vanilla emissive rendering, with no directional
 * shading or dark lightmap.
 */
final class SpellGeometryUtil {
	static final int GLOW_MODE_TEXTURED = 1;
	static final int GLOW_MODE_RADIAL = 2;
	/** Standard masked energy mesh (chain, legacy beams). */
	static final int SURFACE_STANDARD = 0;
	/** Fresnel glass sleeve: low center alpha, bright silhouette rim. */
	static final int SURFACE_SLEEVE = 3;
	/** Saturated additive double-helix ribbon. */
	static final int SURFACE_HELIX = 4;
	/** World-oriented 3D hoop strip. */
	static final int SURFACE_HOOP = 5;
	/** Unmasked solid core / orb (bright coreColor additive, near-black translucent). */
	static final int SURFACE_CORE = 6;
	/** High-contrast 32x32 snapped dual-mask pixel-energy plane (Phase R1). */
	static final int SURFACE_PIXEL_ENERGY = 7;
	/** Eight-frame 4x2 flipbook atlas surface (Phase R1). */
	static final int SURFACE_FLIPBOOK = 8;
	/** Feathered camera-facing ribbon / tapered wake / lance streak. */
	static final int SURFACE_RIBBON = 9;
	/** Feathered 3D ring band (shockwave / breakthrough / cone lip). */
	static final int SURFACE_RING = 10;
	/** Additive-only unmasked glow core / flare / spark (never dark on shells). */
	static final int SURFACE_GLOW_CORE = 11;

	private SpellGeometryUtil() {
	}

	static void vertex(VertexConsumer consumer, PoseStack.Pose pose,
			float x, float y, float z, float u, float v,
			float nx, float ny, float nz,
			boolean shaderMode, EffectVfxProfile profile, float rampU,
			float dissolve, float fresnelNorm, float alpha,
			float emissive, float scrollU, float scrollV) {
		vertex(consumer, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
				emissive, scrollU, scrollV, 0.0f, SURFACE_STANDARD);
	}

	static void vertex(VertexConsumer consumer, PoseStack.Pose pose,
			float x, float y, float z, float u, float v,
			float nx, float ny, float nz,
			boolean shaderMode, EffectVfxProfile profile, float rampU,
			float dissolve, float fresnelNorm, float alpha,
			float emissive, float scrollU, float scrollV, float coreMix) {
		vertex(consumer, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
				emissive, scrollU, scrollV, coreMix, SURFACE_STANDARD);
	}

	static void vertex(VertexConsumer consumer, PoseStack.Pose pose,
			float x, float y, float z, float u, float v,
			float nx, float ny, float nz,
			boolean shaderMode, EffectVfxProfile profile, float rampU,
			float dissolve, float fresnelNorm, float alpha,
			float emissive, float scrollU, float scrollV, float coreMix, int surfaceMode) {
		float ds = clamp01(dissolve);
		float a = clamp01(alpha);
		if (shaderMode) {
			int coreByte = Math.round(clamp01(coreMix) * 255.0f);
			// UV1.y carries the raw surface/glow mode integer (0..6), never a
			// normalized 0..1 value: BufferBuilder writes both channels as
			// 16-bit integers and the vertex shader reads float(UV1.y).
			consumer.addVertex(pose, x, y, z)
					.setColor(ds, clamp01(emissive), clamp01(fresnelNorm), a)
					.setUv(u + scrollU, v + scrollV)
					.setUv1(coreByte, surfaceMode)
					.setLight(LightTexture.FULL_BRIGHT)
					.setNormal(pose, nx, ny, nz);
		} else {
			float fallbackAlpha = clamp01(a * (1.0f - 0.72f * ds));
			int argb;
			if (surfaceMode == SURFACE_GLOW_CORE) {
				fallbackAlpha = a;
				argb = EffectRampLutManager.rampArgb(profile, 1.0f, fallbackAlpha);
			} else if (surfaceMode == SURFACE_CORE) {
				fallbackAlpha = a;
				if (profile != null && profile.additive()) {
					argb = EffectRampLutManager.rampArgb(profile, 1.0f, fallbackAlpha);
				} else {
					// Non-additive dark core: deep edgeColor mixed toward #080410.
					argb = EffectRampLutManager.rampArgb(profile, 0.0f, fallbackAlpha);
					int dark = 0x080410;
					int rgb = argb & 0xFFFFFF;
					int mixed = blendRgb(rgb, dark, 0.72f);
					argb = (Math.round(fallbackAlpha * 255.0f) << 24) | mixed;
				}
			} else if (surfaceMode == SURFACE_SLEEVE) {
				argb = EffectRampLutManager.rampArgb(profile, 0.42f, clamp01(a * 0.72f));
			} else if (surfaceMode == SURFACE_HELIX) {
				argb = EffectRampLutManager.rampArgb(profile, 0.45f, fallbackAlpha);
			} else if (surfaceMode == SURFACE_HOOP) {
				argb = EffectRampLutManager.rampArgb(profile, 0.62f, fallbackAlpha);
			} else if (surfaceMode == SURFACE_RIBBON) {
				argb = EffectRampLutManager.rampArgb(profile, 0.55f, fallbackAlpha);
			} else if (surfaceMode == SURFACE_RING) {
				argb = EffectRampLutManager.rampArgb(profile, 0.68f, fallbackAlpha);
			} else if (surfaceMode == SURFACE_PIXEL_ENERGY) {
				// Fallback/Iris pixel planes bind the pre-tinted thresholded
				// RGBA mask copy (mid/core streak colors + alpha ~0.85), so
				// vertex RGB stays white and only carries plane alpha/fade.
				argb = (Math.round(fallbackAlpha * 255.0f) << 24) | 0xFFFFFF;
			} else if (surfaceMode == SURFACE_FLIPBOOK) {
				argb = EffectRampLutManager.rampArgb(profile,
						SpellRenderPipelines.quantizeBand(clamp01(rampU)), fallbackAlpha);
			} else if (coreMix > 0.5f) {
				fallbackAlpha = a;
				argb = EffectRampLutManager.rampArgb(profile, 1.0f, fallbackAlpha);
			} else if (profile != null && profile.additive()) {
				// Match the shader's lifted luminance floor so fallback additive
				// streaks stay bright against dark backgrounds.
				float fallbackRamp = clamp01(Math.max(rampU, 0.35f) + 0.12f);
				argb = EffectRampLutManager.rampArgb(profile, fallbackRamp, fallbackAlpha);
			} else {
				argb = EffectRampLutManager.rampArgb(profile, rampU, fallbackAlpha);
			}
			consumer.addVertex(pose, x, y, z)
					.setColor(argb)
					.setUv(u + scrollU, v + scrollV)
					.setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightTexture.FULL_BRIGHT)
					.setNormal(pose, nx, ny, nz);
		}
	}

	private static int blendRgb(int from, int to, float t) {
		float k = clamp01(t);
		int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * k);
		int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * k);
		int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * k);
		return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
	}

	/**
	 * Emits an additive glow vertex: the vertex color is an actual RGB tint
	 * plus alpha (not shader params). In custom-shader mode raw {@code glowMode}
	 * selects textured ({@code 1}, {@code beam_gradient}/{@code ring_mask}) or
	 * procedural radial falloff ({@code 2}); in fallback mode the tinted RGBA is
	 * consumed by the vanilla emissive additive pipeline and the bound mask
	 * supplies falloff.
	 */
	static void glowVertex(VertexConsumer consumer, PoseStack.Pose pose,
			float x, float y, float z, float u, float v,
			float nx, float ny, float nz,
			boolean shaderMode, boolean proceduralRadial, int rgb, float alpha) {
		float a = clamp01(alpha);
		if (shaderMode) {
			float r = ((rgb >> 16) & 0xFF) / 255.0f;
			float g = ((rgb >> 8) & 0xFF) / 255.0f;
			float b = (rgb & 0xFF) / 255.0f;
			int glowMode = proceduralRadial ? GLOW_MODE_RADIAL : GLOW_MODE_TEXTURED;
			consumer.addVertex(pose, x, y, z)
					.setColor(r, g, b, a)
					.setUv(u, v)
					.setUv1(0, glowMode)
					.setLight(LightTexture.FULL_BRIGHT)
					.setNormal(pose, nx, ny, nz);
		} else {
			int argb = ((Math.round(a * 255.0f) & 0xFF) << 24) | (rgb & 0xFFFFFF);
			consumer.addVertex(pose, x, y, z)
					.setColor(argb)
					.setUv(u, v)
					.setOverlay(OverlayTexture.NO_OVERLAY)
					.setLight(LightTexture.FULL_BRIGHT)
					.setNormal(pose, nx, ny, nz);
		}
	}

	static float emissiveBoost(EffectVfxProfile profile, double magnitude) {
		if (profile == null) {
			return 0.5f;
		}
		double light = profile.dynamicLightLevel() / 15.0;
		double mag = clamp(magnitude, 0.5, 4.0) / 2.0;
		return clamp01((float) (light * (0.55 + 0.30 * Math.min(1.5, mag))));
	}

	static float fresnelNorm(EffectVfxProfile profile) {
		if (profile == null) {
			return 0.25f;
		}
		// Shader mixes fresnel exponent from 0.5 to 6.0 using fresnelNorm.
		return clamp01((float) ((profile.fresnelPower() - 0.5) / 5.5));
	}

	/** Returns {@code [fx,fy,fz, rx,ry,rz, ux,uy,uz]} for a direction, singularity-safe. */
	static double[] orthonormalBasis(double dx, double dy, double dz) {
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		double fx;
		double fy;
		double fz;
		if (length < 1.0E-8) {
			fx = 0.0;
			fy = 0.0;
			fz = 1.0;
		} else {
			fx = dx / length;
			fy = dy / length;
			fz = dz / length;
		}
		double brx;
		double bry;
		double brz;
		if (Math.abs(fy) > 0.95) {
			// Vertical cast: cross(forward, (1, 0, 0)) = (0, fz, -fy).
			brx = 0.0;
			bry = fz;
			brz = -fy;
		} else {
			// Regular cast: cross(forward, (0, 1, 0)) = (-fz, 0, fx).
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
		return new double[]{ fx, fy, fz, brx, bry, brz, ux, uy, uz };
	}

	static float clamp01(float value) {
		if (!Float.isFinite(value)) {
			return 0.0f;
		}
		return value < 0.0f ? 0.0f : value > 1.0f ? 1.0f : value;
	}

	static float smoothstep(float t) {
		float k = clamp01(t);
		return k * k * (3.0f - 2.0f * k);
	}

	static float lerp(float a, float b, float t) {
		return a + (b - a) * clamp01(t);
	}

	static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}

	static double hashUnit(long a, long b, long c, long salt) {
		long z = a * 0x9E3779B97F4A7C15L ^ b * 0xBF58476D1CE4E5B9L
				^ c * 0x94D049BB133111EBL ^ salt * 0xD6E8FEB86659FD93L;
		z ^= z >>> 30;
		z *= 0xBF58476D1CE4E5B9L;
		z ^= z >>> 27;
		z *= 0x94D049BB133111EBL;
		z ^= z >>> 31;
		return (z >>> 11) * 0x1.0p-53;
	}

	static double hashSigned(long a, long b, long c, long salt) {
		return hashUnit(a, b, c, salt) * 2.0 - 1.0;
	}
}

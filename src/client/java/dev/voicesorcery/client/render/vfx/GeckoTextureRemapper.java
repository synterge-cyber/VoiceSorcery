package dev.voicesorcery.client.render.vfx;

/**
 * Pure-Java luminance remapping used by {@link GeckoEffectTextureCache}.
 * GeckoLib model textures are strictly neutral grayscale ({@code R == G == B});
 * this helper maps each pixel's luminance through an Effect's 3-stop
 * {@code edge -> mid -> core} color ramp and builds a bright emissive highlight
 * mask for bloom. No Minecraft classes are referenced so unit tests can verify
 * the ramp/emissive math without booting the client.
 */
public final class GeckoTextureRemapper {
	/** Grayscale luminance where the emissive highlight begins to appear. */
	public static final int EMISSIVE_FLOOR = 190;
	/** Grayscale luminance where the emissive highlight reaches full intensity. */
	public static final int EMISSIVE_CEILING = 220;
	/** Luminance that maps to full {@code coreColor} in the emissive highlight. */
	public static final int EMISSIVE_CORE_LUMINANCE = 255;
	/** Non-additive Effects keep 0..0.55 on the dark edge -> mid ramp. */
	public static final float NON_ADDITIVE_SPLIT = 0.55f;
	/** Transparent highlight pixels use white RGB with zero alpha. */
	public static final int TRANSPARENT_HIGHLIGHT = 0x00FFFFFF;

	private GeckoTextureRemapper() {
	}

	/**
	 * Remaps one opaque/alpha model pixel into a tinted base ARGB pixel.
	 * Transparent pixels stay fully transparent; for {@code alpha > 0} the
	 * grayscale luminance is mapped through the Effect's 3-stop ramp while
	 * preserving the source alpha.
	 */
	public static int remapBasePixel(int gray, int alpha, int core, int mid, int edge, boolean additive) {
		int a = clampByte(alpha);
		if (a <= 0) {
			return 0;
		}
		float luminance = clamp01(clampByte(gray) / 255.0f);
		int rgb = rampRgb(luminance, core, mid, edge, additive);
		return (a << 24) | rgb;
	}

	/**
	 * Builds the emissive highlight pixel: dark structural faces become
	 * transparent white {@code (255,255,255,0)} while bright rune/core pixels
	 * (smoothly ramped from 190..220) emit bright {@code midColor -> coreColor}
	 * with alpha proportional to highlight intensity.
	 */
	public static int remapEmissivePixel(int gray, int alpha, int core, int mid) {
		int a = clampByte(alpha);
		int g = clampByte(gray);
		if (a <= 0 || g <= EMISSIVE_FLOOR) {
			return TRANSPARENT_HIGHLIGHT;
		}
		float intensity = smoothstep((g - EMISSIVE_FLOOR) / (float) (EMISSIVE_CEILING - EMISSIVE_FLOOR));
		if (intensity <= 0.001f) {
			return TRANSPARENT_HIGHLIGHT;
		}
		float highlight = clamp01((g - EMISSIVE_FLOOR)
				/ (float) (EMISSIVE_CORE_LUMINANCE - EMISSIVE_FLOOR));
		int rgb = lerpRgb(mid, core, smoothstep(highlight));
		int outAlpha = Math.round(a * intensity);
		if (outAlpha <= 0) {
			return TRANSPARENT_HIGHLIGHT;
		}
		return (clampByte(outAlpha) << 24) | rgb;
	}

	/**
	 * Samples the 3-stop ramp at {@code t} in [0, 1], returning packed RGB.
	 * Additive Effects traverse edge -> mid -> core smoothly; non-additive
	 * Effects stay on the dark edge -> mid segment through 0.55 and ramp
	 * sharply into the bright core on 0.55..1.0.
	 */
	public static int rampRgb(float t, int core, int mid, int edge, boolean additive) {
		float u = clamp01(t);
		int safeCore = core & 0xFFFFFF;
		int safeMid = mid & 0xFFFFFF;
		int safeEdge = edge & 0xFFFFFF;
		if (additive) {
			if (u <= 0.45f) {
				return lerpRgb(safeEdge, safeMid, smoothstep(u / 0.45f));
			}
			if (u <= 0.85f) {
				return lerpRgb(safeMid, safeCore, smoothstep((u - 0.45f) / 0.40f));
			}
			return safeCore;
		}
		if (u <= NON_ADDITIVE_SPLIT) {
			return lerpRgb(safeEdge, safeMid, u / NON_ADDITIVE_SPLIT);
		}
		return lerpRgb(safeMid, safeCore,
				smoothstep((u - NON_ADDITIVE_SPLIT) / (1.0f - NON_ADDITIVE_SPLIT)));
	}

	private static int lerpRgb(int from, int to, float t) {
		float k = clamp01(t);
		int fromR = (from >> 16) & 0xFF;
		int fromG = (from >> 8) & 0xFF;
		int fromB = from & 0xFF;
		int toR = (to >> 16) & 0xFF;
		int toG = (to >> 8) & 0xFF;
		int toB = to & 0xFF;
		int r = Math.round(fromR + (toR - fromR) * k);
		int g = Math.round(fromG + (toG - fromG) * k);
		int b = Math.round(fromB + (toB - fromB) * k);
		return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
	}

	private static float smoothstep(float t) {
		float k = clamp01(t);
		return k * k * (3.0f - 2.0f * k);
	}

	private static int clampByte(int value) {
		return Math.max(0, Math.min(255, value));
	}

	private static float clamp01(float value) {
		if (!Float.isFinite(value)) {
			return 0.0f;
		}
		return value < 0.0f ? 0.0f : Math.min(1.0f, value);
	}
}

package dev.voicesorcery.client.render.vfx;

import java.util.Set;

import com.mojang.blaze3d.textures.FilterMode;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Iris shaderpacks can replace the entity shader and ignore vertex alpha. The
 * bundled grayscale L-mode masks therefore have RGBA copies under
 * {@code textures/spells/masks/alpha/} generated with a strict hard cutout:
 * every pixel with luminance below {@link #LUMINANCE_CUTOFF} becomes fully
 * transparent white {@code (255, 255, 255, 0)} so mask backgrounds never render
 * as dark brown/white slabs. Effect-mask streak pixels stay pre-tinted from
 * their Effect profile ({@code midColor} for 90/165, {@code coreColor} for
 * 220/255) at alpha {@code ~0.85} ({@link #STREAK_ALPHA_LEVEL}); shared shape
 * masks, flipbook sheets and sigil decals remain white-RGB with luminance
 * alpha (cut off below 90). This tiny cache maps mask identifiers to those
 * pre-generated copies (non-mask RGBA textures such as {@code glow.png} pass
 * through unchanged).
 *
 * <p>Every bundled spell mask, flipbook sheet and RGBA alpha copy is crisp
 * pixel art and requires strict nearest-neighbor filtering
 * ({@link FilterMode#NEAREST} / {@code blur = false}) in both vanilla and Iris
 * render types so pixels never blur under a shaderpack.
 */
public final class IrisMaskTextureCache {
	/** Required sampling filter for every RGBA DynamicTexture/mask copy. */
	public static final FilterMode REQUIRED_FILTER = FilterMode.NEAREST;
	/** Hard cutout threshold: Iris mask pixels with lum &lt; 90 are fully invisible. */
	public static final int LUMINANCE_CUTOFF = 90;
	/** Target alpha (0.85 * 255) for surviving effect-mask streak pixels. */
	public static final int STREAK_ALPHA_LEVEL = 217;
	public static final float STREAK_ALPHA = STREAK_ALPHA_LEVEL / 255.0f;
	private static final String MASK_DIR_PREFIX = "textures/spells/masks/";
	private static final String IRIS_ALPHA_MASK_PREFIX = MASK_DIR_PREFIX + "alpha/";
	private static final Set<String> IRIS_ALPHA_MASKS = Set.of(
			"ember_mask.png", "gale_mask.png", "rime_mask.png", "shock_mask.png",
			"rend_mask.png", "quake_mask.png", "vortex_mask.png",
			"ember_secondary.png", "gale_secondary.png", "rime_secondary.png",
			"shock_secondary.png", "rend_secondary.png", "quake_secondary.png",
			"vortex_secondary.png", "beam_gradient.png", "ring_mask.png", "slash_mask.png",
			"sigil_decal_outer.png", "sigil_decal_mid.png", "sigil_decal_inner.png",
			"vfx_burst_sheet.png", "vfx_slash_sheet.png", "vfx_spark_sheet.png",
			"vfx_ring_pixel.png");

	private IrisMaskTextureCache() {
	}

	public static @Nullable Identifier resolve(@Nullable Identifier texture) {
		if (texture == null || !"voicesorcery".equals(texture.getNamespace())) {
			return texture;
		}
		String path = texture.getPath();
		if (!path.startsWith(MASK_DIR_PREFIX) || !IRIS_ALPHA_MASKS.contains(
				path.substring(MASK_DIR_PREFIX.length()))) {
			return texture;
		}
		String name = path.substring(MASK_DIR_PREFIX.length());
		return Identifier.fromNamespaceAndPath(texture.getNamespace(), IRIS_ALPHA_MASK_PREFIX + name);
	}

	/** Explicitly documents that mask textures never enable blur/mipmap softening. */
	public static boolean blurEnabled() {
		return false;
	}

	/** True when a sourced mask luminance survives the Iris hard cutout. */
	public static boolean keepsStreakPixel(int luminance) {
		return luminance >= LUMINANCE_CUTOFF;
	}

	/** Iris alpha byte for a sourced mask luminance after the hard cutout. */
	public static int irisAlpha(int luminance, boolean effectStreakMask) {
		if (!keepsStreakPixel(luminance)) {
			return 0;
		}
		return effectStreakMask ? STREAK_ALPHA_LEVEL : Math.min(255, luminance);
	}

	/**
	 * True for every bundled pixel-art spell mask, flipbook sheet, shape mask
	 * and alpha copy, which must be sampled with {@link FilterMode#NEAREST}
	 * ({@code blur = false}) in both vanilla and Iris render types.
	 */
	public static boolean requiresNearestSampler(@Nullable Identifier texture) {
		if (texture == null || !"voicesorcery".equals(texture.getNamespace())) {
			return false;
		}
		String path = texture.getPath();
		if (!path.startsWith(MASK_DIR_PREFIX)) {
			return false;
		}
		String name = path.substring(MASK_DIR_PREFIX.length());
		if (name.startsWith("alpha/")) {
			name = name.substring("alpha/".length());
		}
		return name.endsWith(".png");
	}
}

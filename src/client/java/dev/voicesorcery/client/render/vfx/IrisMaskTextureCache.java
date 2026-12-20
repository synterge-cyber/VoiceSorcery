package dev.voicesorcery.client.render.vfx;

import java.util.Set;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Iris shaderpacks can replace the entity shader and ignore vertex alpha. The
 * bundled grayscale L-mode masks therefore have RGBA copies under
 * {@code textures/spells/masks/alpha/} whose RGB is white and whose alpha is
 * the mask luminance, so transparency survives the pack. This tiny cache maps
 * mask identifiers to those pre-generated white-RGB/luminance-alpha copies
 * (non-mask RGBA textures such as {@code glow.png} pass through unchanged).
 */
public final class IrisMaskTextureCache {
	private static final String MASK_DIR_PREFIX = "textures/spells/masks/";
	private static final String IRIS_ALPHA_MASK_PREFIX = MASK_DIR_PREFIX + "alpha/";
	private static final Set<String> IRIS_ALPHA_MASKS = Set.of(
			"ember_mask.png", "gale_mask.png", "rime_mask.png", "shock_mask.png",
			"rend_mask.png", "quake_mask.png", "vortex_mask.png",
			"ember_secondary.png", "gale_secondary.png", "rime_secondary.png",
			"shock_secondary.png", "rend_secondary.png", "quake_secondary.png",
			"vortex_secondary.png", "beam_gradient.png", "ring_mask.png", "slash_mask.png");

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
}

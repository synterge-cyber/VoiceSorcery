package dev.voicesorcery.client.render.vfx;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Builds and registers one 64x1 RGBA color-ramp lookup texture per Effect
 * (the seven JSON profiles plus the built-in {@code arcane} fallback).
 *
 * <p>Additive Effects map {@code u = 0..1} through
 * {@code edge -> mid -> core}. Non-additive Effects ({@code vortex},
 * {@code rend}) keep {@code u = 0..0.55} dark ({@code edge -> mid}) and ramp
 * sharply to {@code core} on {@code u = 0.55..1.0}, so the interior stays dark
 * while Fresnel rims blaze. All texture creation/upload happens on the render
 * thread; resource-reload callbacks just mark the LUTs dirty and schedule a
 * rebuild.
 */
public final class EffectRampLutManager {
	public static final int LUT_WIDTH = 64;
	public static final int LUT_HEIGHT = 1;
	public static final float NON_ADDITIVE_SPLIT = 0.55f;
	private static final String LUT_PATH_PREFIX = "vfx_lut/";

	private static final Set<String> built = new LinkedHashSet<>();
	private static volatile boolean dirty = true;
	private static boolean rebuilding;

	private EffectRampLutManager() {
	}

	public static Identifier lutIdentifier(@Nullable String effectId) {
		String id = normalize(effectId);
		return Identifier.fromNamespaceAndPath("voicesorcery", LUT_PATH_PREFIX + id);
	}

	public static boolean isBuilt(@Nullable String effectId) {
		return built.contains(normalize(effectId));
	}

	/** Marks all LUTs dirty after a resource reload and schedules a rebuild. */
	public static void onEffectsReloaded() {
		dirty = true;
		built.clear();
		SpellRenderPipelines.clearRenderTypeCache();
		Minecraft client = Minecraft.getInstance();
		if (client != null) {
			client.execute(() -> {
				if (RenderSystem.isOnRenderThread()) {
					ensureBuilt();
				}
			});
		}
	}

	/** Ensures every bundled Effect and the arcane fallback has a LUT texture. */
	public static void ensureBuilt() {
		if (!dirty || rebuilding) {
			return;
		}
		if (!RenderSystem.isOnRenderThread()) {
			Minecraft client = Minecraft.getInstance();
			if (client != null) {
				client.execute(() -> {
					if (RenderSystem.isOnRenderThread()) {
						ensureBuilt();
					}
				});
			}
			return;
		}
		rebuildAll();
	}

	/** Ensures one profile's LUT exists (used lazily by the render path). */
	public static void ensureEffect(@Nullable EffectVfxProfile profile) {
		if (profile == null) {
			return;
		}
		if (!dirty && isBuilt(profile.id())) {
			return;
		}
		if (!RenderSystem.isOnRenderThread()) {
			dirty = true;
			ensureBuilt();
			return;
		}
		buildLut(profile);
		// If every expected profile is now present, clear the dirty flag.
		if (allExpectedBuilt()) {
			dirty = false;
		}
	}

	private static void rebuildAll() {
		rebuilding = true;
		try {
			Set<String> ids = new LinkedHashSet<>(EffectVfxRegistry.BUNDLED_IDS);
			ids.add(EffectVfxRegistry.FALLBACK_ID);
			for (EffectVfxProfile loaded : EffectVfxRegistry.all().values()) {
				if (loaded != null && loaded.id() != null && !loaded.id().isBlank()) {
					ids.add(loaded.id());
				}
			}
			for (String id : ids) {
				EffectVfxProfile profile = EffectVfxRegistry.FALLBACK_ID.equals(id)
						? EffectVfxRegistry.FALLBACK
						: EffectVfxRegistry.resolvePath(id);
				if (profile == null) {
					continue;
				}
				buildLut(profile);
			}
			dirty = false;
		} finally {
			rebuilding = false;
		}
	}

	private static boolean allExpectedBuilt() {
		if (!built.contains(EffectVfxRegistry.FALLBACK_ID)) {
			return false;
		}
		for (EffectVfxProfile loaded : EffectVfxRegistry.all().values()) {
			if (loaded != null && !built.contains(loaded.id())) {
				return false;
			}
		}
		return !built.isEmpty();
	}

	private static void buildLut(EffectVfxProfile profile) {
		Minecraft client = Minecraft.getInstance();
		if (client == null) {
			return;
		}
		TextureManager textures = client.getTextureManager();
		if (textures == null) {
			return;
		}
		NativeImage image = new NativeImage(LUT_WIDTH, LUT_HEIGHT, false);
		for (int x = 0; x < LUT_WIDTH; x++) {
			float u = x / (float) (LUT_WIDTH - 1);
			image.setPixel(x, 0, 0xFF000000 | rampRgb(profile, u));
		}
		DynamicTexture texture = new DynamicTexture(
				() -> "voicesorcery_vfx_lut_" + profile.id(), image);
		textures.register(lutIdentifier(profile.id()), texture);
		built.add(profile.id());
	}

	/**
	 * Samples the pure 3-stop ramp at {@code u} in [0, 1] and returns packed
	 * RGB ({@code 0xRRGGBB}).
	 */
	public static int rampRgb(@Nullable EffectVfxProfile profile, float u) {
		if (profile == null) {
			profile = EffectVfxRegistry.FALLBACK;
		}
		float t = clamp01(u);
		EffectVfxProfile.Colors colors = profile.colors();
		if (profile.additive()) {
			// edge -> mid -> core with the core plateau reached before 1.0 so
			// the fragment shader's 0..0.65 energy response stays bright.
			if (t <= 0.42f) {
				return lerpRgb(colors.edge(), colors.mid(), t / 0.42f);
			}
			if (t <= 0.78f) {
				float k = (t - 0.42f) / 0.36f;
				return lerpRgb(colors.mid(), colors.core(), k * k * (3.0f - 2.0f * k));
			}
			return colors.core();
		}
		// Non-additive: dark interior stays on edge -> mid through 0..0.55,
		// then a sharp smoothstep ramp to the bright core for Fresnel rims.
		if (t <= NON_ADDITIVE_SPLIT) {
			return lerpRgb(colors.edge(), colors.mid(), t / NON_ADDITIVE_SPLIT);
		}
		float k = (t - NON_ADDITIVE_SPLIT) / (1.0f - NON_ADDITIVE_SPLIT);
		k = k * k * (3.0f - 2.0f * k);
		return lerpRgb(colors.mid(), colors.core(), k);
	}

	public static int rampArgb(@Nullable EffectVfxProfile profile, float u, float alpha) {
		int a = Math.round(clamp01(alpha) * 255.0f) & 0xFF;
		return (a << 24) | rampRgb(profile, u);
	}

	/** Resets cached GPU state for tests or resource packs that failed to reload. */
	public static void clearForReload() {
		dirty = true;
		built.clear();
	}

	private static int lerpRgb(int from, int to, float t) {
		float k = clamp01(t);
		int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * k);
		int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * k);
		int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * k);
		return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
	}

	private static String normalize(@Nullable String raw) {
		if (raw == null) {
			return EffectVfxRegistry.FALLBACK_ID;
		}
		String value = raw.trim().toLowerCase(Locale.ROOT);
		int colon = value.indexOf(':');
		if (colon >= 0) {
			value = value.substring(colon + 1);
		}
		int slash = value.lastIndexOf('/');
		if (slash >= 0) {
			value = value.substring(slash + 1);
		}
		if (value.endsWith(".json")) {
			value = value.substring(0, value.length() - ".json".length());
		}
		return value.isBlank() ? EffectVfxRegistry.FALLBACK_ID : value;
	}

	private static float clamp01(float v) {
		return v < 0.0f ? 0.0f : v > 1.0f ? 1.0f : v;
	}
}

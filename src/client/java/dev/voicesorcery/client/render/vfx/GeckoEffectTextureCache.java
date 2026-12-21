package dev.voicesorcery.client.render.vfx;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lazily generates and caches two 128x128 RGBA {@link DynamicTexture}s per
 * {@code (modelId, effectId)} pair:
 * <ul>
 *   <li>a base model texture with every non-transparent pixel's luminance
 *       remapped through the Effect's {@code edge -> mid -> core} ramp, and</li>
 *   <li>an emissive highlight texture keeping only bright rune/core pixels in
 *       bright {@code coreColor}/{@code midColor} for {@link SpellEmissiveGeoLayer}
 *       and bloom capture; dark structural faces become transparent.</li>
 * </ul>
 * All texture creation/upload happens lazily on the render thread. Resource
 * reload and client stop clear the cache and release the GPU textures.
 */
public final class GeckoEffectTextureCache {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery-vfx");
	public static final String TEXTURE_PATH_PREFIX = "vfx_gecko/";
	private static final Object LOCK = new Object();
	private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
	private static final Set<Identifier> REGISTERED = new LinkedHashSet<>();

	private record Entry(Identifier baseId, @Nullable Identifier emissiveId) {
	}

	private GeckoEffectTextureCache() {
	}

	/** Returns the remapped base texture identifier for a model/effect pair. */
	public static Identifier baseTexture(String modelId, @Nullable EffectVfxProfile profile) {
		Entry entry = ensure(modelId, profile);
		if (entry != null) {
			return entry.baseId();
		}
		return sourceTexture(safeModel(modelId));
	}

	/** Returns the emissive highlight texture identifier, or null if unavailable. */
	public static @Nullable Identifier emissiveTexture(String modelId, @Nullable EffectVfxProfile profile) {
		Entry entry = ensure(modelId, profile);
		return entry == null ? null : entry.emissiveId();
	}

	public static Identifier sourceTexture(@Nullable String modelId) {
		return Identifier.fromNamespaceAndPath("voicesorcery",
				"textures/spells/models/" + safeModel(modelId) + ".png");
	}

	public static int cachedPairCount() {
		synchronized (LOCK) {
			int count = 0;
			for (Entry entry : ENTRIES.values()) {
				if (entry.emissiveId() != null) {
					count++;
				}
			}
			return count;
		}
	}

	private static @Nullable Entry ensure(String rawModelId, @Nullable EffectVfxProfile profile) {
		String modelId = safeModel(rawModelId);
		EffectVfxProfile resolved = profile == null ? EffectVfxRegistry.FALLBACK : profile;
		String effectId = safeToken(resolved.id());
		String key = modelId + "|" + effectId;
		synchronized (LOCK) {
			Entry cached = ENTRIES.get(key);
			if (cached != null) {
				return cached;
			}
		}
		if (!RenderSystem.isOnRenderThread()) {
			// Do not create GPU textures from a worker/resource thread.
			return null;
		}
		Minecraft client;
		try {
			client = Minecraft.getInstance();
		} catch (Throwable failure) {
			return null;
		}
		if (client == null) {
			return null;
		}
		TextureManager textures = client.getTextureManager();
		if (textures == null) {
			return null;
		}
		Identifier sourceId = sourceTexture(modelId);
		NativeImage source = loadSource(client.getResourceManager(), sourceId);
		if (source == null) {
			synchronized (LOCK) {
				Entry failed = new Entry(sourceId, null);
				ENTRIES.put(key, failed);
				return failed;
			}
		}
		int width = source.getWidth();
		int height = source.getHeight();
		if (width <= 0 || height <= 0) {
			source.close();
			return null;
		}
		NativeImage baseImage = null;
		NativeImage emissiveImage = null;
		Identifier baseId = null;
		Identifier emissiveId = null;
		try {
			baseImage = new NativeImage(width, height, false);
			emissiveImage = new NativeImage(width, height, false);
			int core = resolved.coreColor();
			int mid = resolved.midColor();
			int edge = resolved.edgeColor();
			boolean additive = resolved.additive();
			int[] sourcePixels = source.getPixels();
			for (int y = 0; y < height; y++) {
				int row = y * width;
				for (int x = 0; x < width; x++) {
					int argb = sourcePixels[row + x];
					int alpha = (argb >>> 24) & 0xFF;
					int gray = (argb >> 16) & 0xFF;
					baseImage.setPixel(x, y,
							GeckoTextureRemapper.remapBasePixel(gray, alpha, core, mid, edge, additive));
					emissiveImage.setPixel(x, y,
							GeckoTextureRemapper.remapEmissivePixel(gray, alpha, core, mid));
				}
			}
			String effectToken = safeToken(resolved.id());
			baseId = Identifier.fromNamespaceAndPath("voicesorcery",
					TEXTURE_PATH_PREFIX + modelId + "/" + effectToken + "_base");
			emissiveId = Identifier.fromNamespaceAndPath("voicesorcery",
					TEXTURE_PATH_PREFIX + modelId + "/" + effectToken + "_emissive");
			DynamicTexture baseTexture = new DynamicTexture(
					() -> "voicesorcery_gecko_" + modelId + "_" + effectToken + "_base", baseImage);
			textures.register(baseId, baseTexture);
			DynamicTexture emissiveTexture = new DynamicTexture(
					() -> "voicesorcery_gecko_" + modelId + "_" + effectToken + "_emissive", emissiveImage);
			textures.register(emissiveId, emissiveTexture);
			synchronized (LOCK) {
				REGISTERED.add(baseId);
				REGISTERED.add(emissiveId);
				Entry built = new Entry(baseId, emissiveId);
				ENTRIES.put(key, built);
				return built;
			}
		} catch (Throwable failure) {
			LOGGER.warn("Could not build GeckoLib VFX texture for {} / {}: {}",
					modelId, effectId, failure.toString());
			if (baseImage != null) {
				closeQuietly(baseImage);
			}
			if (emissiveImage != null) {
				closeQuietly(emissiveImage);
			}
			if (baseId != null) {
				releaseQuietly(textures, baseId);
			}
			if (emissiveId != null) {
				releaseQuietly(textures, emissiveId);
			}
			synchronized (LOCK) {
				Entry failed = new Entry(sourceId, null);
				ENTRIES.put(key, failed);
				return failed;
			}
		} finally {
			source.close();
		}
	}

	private static @Nullable NativeImage loadSource(@Nullable ResourceManager manager, Identifier sourceId) {
		if (manager == null) {
			return null;
		}
		try {
			Resource resource = manager.getResource(sourceId).orElse(null);
			if (resource == null) {
				LOGGER.debug("GeckoLib VFX source texture missing: {}", sourceId);
				return null;
			}
			try (InputStream input = resource.open()) {
				return NativeImage.read(input);
			}
		} catch (Throwable failure) {
			LOGGER.debug("Could not read GeckoLib VFX source texture {}: {}", sourceId, failure.toString());
			return null;
		}
	}

	/**
	 * Clears the cache and closes/releases all generated GPU textures. Safe to
	 * call from resource reload or client stop; schedules on the render thread
	 * when invoked from another thread.
	 */
	public static void clear() {
		synchronized (LOCK) {
			if (ENTRIES.isEmpty() && REGISTERED.isEmpty()) {
				return;
			}
		}
		Minecraft client = null;
		try {
			client = Minecraft.getInstance();
		} catch (Throwable ignored) {
			client = null;
		}
		if (client != null && !RenderSystem.isOnRenderThread()) {
			try {
				client.execute(GeckoEffectTextureCache::clearNow);
				return;
			} catch (Throwable ignored) {
				// Fall through to direct cleanup.
			}
		}
		clearNow();
	}

	private static void clearNow() {
		Set<Identifier> ids;
		synchronized (LOCK) {
			ids = new LinkedHashSet<>(REGISTERED);
			REGISTERED.clear();
			ENTRIES.clear();
		}
		TextureManager textures = null;
		try {
			Minecraft client = Minecraft.getInstance();
			if (client != null) {
				textures = client.getTextureManager();
			}
		} catch (Throwable ignored) {
			textures = null;
		}
		if (textures == null) {
			return;
		}
		for (Identifier id : ids) {
			releaseQuietly(textures, id);
		}
	}

	private static void releaseQuietly(TextureManager textures, Identifier id) {
		try {
			textures.release(id);
		} catch (Throwable failure) {
			LOGGER.debug("Could not release GeckoLib VFX texture {}: {}", id, failure.toString());
		}
	}

	private static void closeQuietly(NativeImage image) {
		try {
			image.close();
		} catch (Throwable ignored) {
			// Best-effort cleanup.
		}
	}

	private static String safeModel(@Nullable String modelId) {
		String token = safeToken(modelId);
		return token.isBlank() ? "unknown" : token;
	}

	private static String safeToken(@Nullable String raw) {
		if (raw == null) {
			return "";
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
		if (value.endsWith(".png")) {
			value = value.substring(0, value.length() - ".png".length());
		}
		return value.replaceAll("[^a-z0-9_]", "_");
	}
}

package dev.voicesorcery.client.render.vfx;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pure-Java parser/cache for the seven Effect JSON profiles under
 * {@code assets/voicesorcery/spell_vfx/effects/}. The Fabric resource-reload
 * hook ({@link EffectVfxReloadListener}) feeds this registry on resource
 * reloads; unit tests can feed JSON maps directly or reload from the classpath.
 *
 * <p>Unknown, missing, or corrupt effect ids resolve to the built-in
 * {@code arcane} fallback so rendering never fails. All numeric values are
 * defensively clamped to the documented spec ranges.
 */
public final class EffectVfxRegistry {
	public static final String FALLBACK_ID = "arcane";
	public static final String EFFECTS_DIRECTORY = "assets/voicesorcery/spell_vfx/effects/";
	public static final List<String> BUNDLED_IDS = List.of(
			"ember", "gale", "rime", "shock", "rend", "quake", "vortex");

	public static final double MIN_SCROLL = -4.0;
	public static final double MAX_SCROLL = 4.0;
	public static final double MIN_FRESNEL = 0.5;
	public static final double MAX_FRESNEL = 8.0;
	public static final double MIN_DISSOLVE = 0.5;
	public static final double MAX_DISSOLVE = 16.0;
	public static final double MIN_JITTER = 0.0;
	public static final double MAX_JITTER = 0.25;
	public static final int MIN_LIGHT_LEVEL = 0;
	public static final int MAX_LIGHT_LEVEL = 15;
	public static final double MIN_DENSITY = 0.1;
	public static final double MAX_DENSITY = 3.0;

	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery-vfx");
	private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

	private static final String DEFAULT_PRIMARY_MASK = "textures/spells/masks/ring_mask.png";
	private static final String DEFAULT_SECONDARY_MASK = "textures/spells/masks/slash_mask.png";
	private static final Identifier DEFAULT_AMBIENT_PARTICLE = Identifier.parse("minecraft:enchant");
	private static final Identifier DEFAULT_IMPACT_PARTICLE = Identifier.parse("minecraft:end_rod");

	public static final EffectVfxProfile FALLBACK = buildFallback();
	/** Alias kept for callers that refer to the fallback by its id. */
	public static final EffectVfxProfile ARCANE = FALLBACK;

	private static volatile Map<String, EffectVfxProfile> profiles = Map.of();

	static {
		try {
			reloadFromClasspath();
		} catch (RuntimeException exception) {
			LOGGER.warn("Could not load bundled Effect VFX profiles: {}", exception.toString());
			reload(Map.of());
		}
	}

	private EffectVfxRegistry() {
	}

	/** Replaces the cached profiles from a map of filename/key to raw JSON text. */
	public static synchronized void reload(@Nullable Map<String, String> jsonByKey) {
		Map<String, EffectVfxProfile> parsed = new LinkedHashMap<>();
		if (jsonByKey != null) {
			Map<String, String> ordered = new TreeMap<>(jsonByKey);
			for (Map.Entry<String, String> entry : ordered.entrySet()) {
				String key = entry.getKey();
				try {
					EffectVfxProfile profile = parseProfile(key, entry.getValue());
					if (profile != null && !profile.id().isBlank()) {
						parsed.put(profile.id(), profile);
					}
				} catch (RuntimeException exception) {
					LOGGER.warn("Skipping malformed Effect VFX profile '{}': {}", key, exception.toString());
				}
			}
		}
		profiles = Collections.unmodifiableMap(new LinkedHashMap<>(new TreeMap<>(parsed)));
	}

	/** Reloads the seven bundled profiles using the classloader resource paths. */
	public static synchronized int reloadFromClasspath() {
		ClassLoader loader = EffectVfxRegistry.class.getClassLoader();
		if (loader == null) {
			loader = Thread.currentThread().getContextClassLoader();
		}
		Map<String, String> files = new LinkedHashMap<>();
		for (String id : BUNDLED_IDS) {
			String resource = EFFECTS_DIRECTORY + id + ".json";
			InputStream stream = loader == null ? null : loader.getResourceAsStream(resource);
			if (stream == null) {
				ClassLoader context = Thread.currentThread().getContextClassLoader();
				if (context != null && context != loader) {
					stream = context.getResourceAsStream(resource);
				}
			}
			if (stream == null) {
				continue;
			}
			try (InputStream input = stream) {
				files.put(id, new String(input.readAllBytes(), StandardCharsets.UTF_8));
			} catch (Exception exception) {
				LOGGER.warn("Could not read bundled Effect VFX profile '{}': {}", id, exception.toString());
			}
		}
		reload(files);
		return profiles.size();
	}

	/** Alias for tests/tools that want an explicit classpath load. */
	public static int loadBundledFromClasspath() {
		return reloadFromClasspath();
	}

	public static List<EffectVfxProfile> loadAllFromClasspath() {
		reloadFromClasspath();
		return new ArrayList<>(profiles.values());
	}

	/** Returns the profile for an effect id, or the arcane fallback when unknown/null. */
	public static EffectVfxProfile resolve(@Nullable Identifier effectId) {
		return resolvePath(effectId == null ? null : effectId.getPath());
	}

	public static EffectVfxProfile resolve(@Nullable String effectId) {
		return resolvePath(effectId);
	}

	public static EffectVfxProfile resolvePath(@Nullable String effectPath) {
		String key = normalizePath(effectPath);
		if (key.isEmpty()) {
			return FALLBACK;
		}
		EffectVfxProfile profile = profiles.get(key);
		return profile == null ? FALLBACK : profile;
	}

	public static EffectVfxProfile profile(@Nullable String effectPath) {
		return resolvePath(effectPath);
	}

	public static EffectVfxProfile get(@Nullable String effectPath) {
		return resolvePath(effectPath);
	}

	public static boolean isFallback(@Nullable EffectVfxProfile profile) {
		return profile == null || FALLBACK_ID.equals(profile.id());
	}

	/** All loaded JSON profiles in deterministic id order (excludes the fallback). */
	public static Map<String, EffectVfxProfile> all() {
		return profiles;
	}

	public static Map<String, EffectVfxProfile> profiles() {
		return profiles;
	}

	public static int loadedCount() {
		return profiles.size();
	}

	/** Parses one JSON file; returns {@code null} only when the root is unusable. */
	public static @Nullable EffectVfxProfile parseProfile(@Nullable String key, @Nullable String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		JsonElement parsed;
		try {
			parsed = JsonParser.parseString(json);
		} catch (RuntimeException exception) {
			return null;
		}
		if (parsed == null || !parsed.isJsonObject()) {
			return null;
		}
		JsonObject root = parsed.getAsJsonObject();
		String id = readString(root, "id", "");
		if (id.isBlank()) {
			return null;
		}
		id = normalizePath(id);
		if (id.isEmpty() || "arcane".equals(id)) {
			return null;
		}
		int weight = clamp(readInt(root, "weight", FALLBACK.weight()), 0, 64);

		JsonObject colorsObject = object(root, "colors");
		EffectVfxProfile.Colors fallbackColors = FALLBACK.colors();
		int core = parseHex(string(colorsObject, "core", ""), fallbackColors.core());
		int mid = parseHex(string(colorsObject, "mid", ""), fallbackColors.mid());
		int edge = parseHex(string(colorsObject, "edge", ""), fallbackColors.edge());
		EffectVfxProfile.Colors colors = new EffectVfxProfile.Colors(core, mid, edge);

		JsonObject texturesObject = object(root, "textures");
		Identifier primaryMask = parseAssetIdentifier(
				string(texturesObject, "primary_mask", DEFAULT_PRIMARY_MASK), DEFAULT_PRIMARY_MASK);
		Identifier secondaryMask = parseAssetIdentifier(
				string(texturesObject, "secondary_mask", DEFAULT_SECONDARY_MASK), DEFAULT_SECONDARY_MASK);
		EffectVfxProfile.Masks textures = new EffectVfxProfile.Masks(primaryMask, secondaryMask);

		JsonObject shaderObject = object(root, "shader");
		EffectVfxProfile.Shader fallbackShader = FALLBACK.shader();
		double scrollU = readClampedDouble(shaderObject, "scroll_u", MIN_SCROLL, MAX_SCROLL,
				fallbackShader.scrollU());
		double scrollV = readClampedDouble(shaderObject, "scroll_v", MIN_SCROLL, MAX_SCROLL,
				fallbackShader.scrollV());
		double secondaryScrollU = readClampedDouble(shaderObject, "secondary_scroll_u", MIN_SCROLL, MAX_SCROLL,
				fallbackShader.secondaryScrollU());
		double secondaryScrollV = readClampedDouble(shaderObject, "secondary_scroll_v", MIN_SCROLL, MAX_SCROLL,
				fallbackShader.secondaryScrollV());
		double fresnelPower = readClampedDouble(shaderObject, "fresnel_power", MIN_FRESNEL, MAX_FRESNEL,
				fallbackShader.fresnelPower());
		double dissolveSharpness = readClampedDouble(shaderObject, "dissolve_sharpness",
				MIN_DISSOLVE, MAX_DISSOLVE, fallbackShader.dissolveSharpness());
		double vertexJitter = readClampedDouble(shaderObject, "vertex_jitter", MIN_JITTER, MAX_JITTER,
				fallbackShader.vertexJitter());
		boolean additive = readBoolean(shaderObject, "additive", fallbackShader.additive());
		EffectVfxProfile.Shader shader = new EffectVfxProfile.Shader(
				scrollU, scrollV, secondaryScrollU, secondaryScrollV,
				fresnelPower, dissolveSharpness, vertexJitter, additive);

		JsonObject lightingObject = object(root, "lighting");
		int lightLevel = clamp(readInt(lightingObject, "dynamic_light_level",
				FALLBACK.dynamicLightLevel()), MIN_LIGHT_LEVEL, MAX_LIGHT_LEVEL);

		JsonObject particlesObject = object(root, "particles");
		EffectVfxProfile.Particles fallbackParticles = FALLBACK.particles();
		Identifier ambient = parseIdentifier(
				string(particlesObject, "ambient", fallbackParticles.ambient().toString()),
				fallbackParticles.ambient());
		Identifier impact = parseIdentifier(
				string(particlesObject, "impact", fallbackParticles.impact().toString()),
				fallbackParticles.impact());
		double densityMultiplier = readClampedDouble(particlesObject, "density_multiplier",
				MIN_DENSITY, MAX_DENSITY, fallbackParticles.densityMultiplier());
		EffectVfxProfile.Particles particles = new EffectVfxProfile.Particles(
				ambient, impact, densityMultiplier);

		Identifier impactSound = readOptionalIdentifier(root, "impact_sound");

		Map<String, Integer> accents = new LinkedHashMap<>();
		JsonObject accentsObject = object(root, "mutation_accents");
		if (accentsObject != null) {
			for (Map.Entry<String, JsonElement> entry : accentsObject.entrySet()) {
				if (entry.getKey() == null || entry.getKey().isBlank()) {
					continue;
				}
				String raw = primitiveString(entry.getValue());
				if (raw == null || !HEX_COLOR.matcher(raw.trim()).matches()) {
					continue;
				}
				accents.put(entry.getKey().trim().toLowerCase(Locale.ROOT), parseHex(raw.trim(), 0));
			}
		}

		return new EffectVfxProfile(id, weight, colors, textures, shader, lightLevel,
				particles, impactSound, accents);
	}

	private static EffectVfxProfile buildFallback() {
		EffectVfxProfile.Colors colors = new EffectVfxProfile.Colors(0xFAF8FF, 0x8FA8FF, 0x2B2F6B);
		EffectVfxProfile.Masks masks = new EffectVfxProfile.Masks(
				parseAssetIdentifier(DEFAULT_PRIMARY_MASK, DEFAULT_PRIMARY_MASK),
				parseAssetIdentifier(DEFAULT_SECONDARY_MASK, DEFAULT_SECONDARY_MASK));
		EffectVfxProfile.Shader shader = new EffectVfxProfile.Shader(
				0.0, 0.08, -0.04, -0.06, 2.0, 4.0, 0.02, true);
		EffectVfxProfile.Particles particles = new EffectVfxProfile.Particles(
				DEFAULT_AMBIENT_PARTICLE, DEFAULT_IMPACT_PARTICLE, 1.0);
		return new EffectVfxProfile(
				FALLBACK_ID,
				2,
				colors,
				masks,
				shader,
				10,
				particles,
				parseIdentifier("voicesorcery:flick_impact", null),
				Map.of());
	}

	private static String normalizePath(@Nullable String raw) {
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
		return value;
	}

	private static @Nullable JsonObject object(@Nullable JsonObject parent, String key) {
		if (parent == null) {
			return null;
		}
		JsonElement element = parent.get(key);
		return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
	}

	private static String string(@Nullable JsonObject parent, String key, String fallback) {
		if (parent == null) {
			return fallback;
		}
		String value = primitiveString(parent.get(key));
		return value == null ? fallback : value;
	}

	private static @Nullable String primitiveString(@Nullable JsonElement element) {
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return null;
		}
		JsonPrimitive primitive = element.getAsJsonPrimitive();
		if (!primitive.isString()) {
			return null;
		}
		try {
			return primitive.getAsString();
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private static String readString(JsonObject parent, String key, String fallback) {
		return string(parent, key, fallback);
	}

	private static int readInt(@Nullable JsonObject parent, String key, int fallback) {
		Double value = readNumber(parent, key);
		if (value == null || !Double.isFinite(value)) {
			return fallback;
		}
		return (int) Math.round(Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, value)));
	}

	private static double readClampedDouble(@Nullable JsonObject parent, String key,
			double min, double max, double fallback) {
		Double value = readNumber(parent, key);
		if (value == null || !Double.isFinite(value)) {
			return clamp(fallback, min, max);
		}
		return clamp(value, min, max);
	}

	private static @Nullable Double readNumber(@Nullable JsonObject parent, String key) {
		if (parent == null) {
			return null;
		}
		JsonElement element = parent.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return null;
		}
		JsonPrimitive primitive = element.getAsJsonPrimitive();
		if (!primitive.isNumber()) {
			return null;
		}
		try {
			return primitive.getAsDouble();
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private static boolean readBoolean(@Nullable JsonObject parent, String key, boolean fallback) {
		if (parent == null) {
			return fallback;
		}
		JsonElement element = parent.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return fallback;
		}
		JsonPrimitive primitive = element.getAsJsonPrimitive();
		if (!primitive.isBoolean()) {
			return fallback;
		}
		try {
			return primitive.getAsBoolean();
		} catch (RuntimeException exception) {
			return fallback;
		}
	}

	private static int parseHex(@Nullable String raw, int fallback) {
		if (raw == null) {
			return fallback & 0xFFFFFF;
		}
		String value = raw.trim();
		if (!HEX_COLOR.matcher(value).matches()) {
			return fallback & 0xFFFFFF;
		}
		return Integer.parseInt(value.substring(1), 16) & 0xFFFFFF;
	}

	private static Identifier parseAssetIdentifier(String raw, String fallbackPath) {
		Identifier fallback = Identifier.fromNamespaceAndPath("voicesorcery", fallbackPath);
		if (raw == null || raw.isBlank()) {
			return fallback;
		}
		String value = raw.trim().replace('\\', '/');
		if (value.contains("..") || value.startsWith("/")) {
			return fallback;
		}
		try {
			if (value.contains(":")) {
				Identifier parsed = Identifier.tryParse(value);
				return parsed == null ? fallback : parsed;
			}
			return Identifier.fromNamespaceAndPath("voicesorcery", value);
		} catch (RuntimeException exception) {
			return fallback;
		}
	}

	private static Identifier parseIdentifier(String raw, @Nullable Identifier fallback) {
		if (raw == null || raw.isBlank()) {
			return fallback == null ? DEFAULT_AMBIENT_PARTICLE : fallback;
		}
		Identifier parsed = Identifier.tryParse(raw.trim());
		if (parsed != null) {
			return parsed;
		}
		return fallback == null ? DEFAULT_AMBIENT_PARTICLE : fallback;
	}

	private static @Nullable Identifier readOptionalIdentifier(JsonObject root, String key) {
		String raw = string(root, key, "");
		if (raw.isBlank()) {
			return null;
		}
		return Identifier.tryParse(raw.trim());
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}

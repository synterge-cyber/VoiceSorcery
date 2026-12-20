package dev.voicesorcery.vfx;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import dev.voicesorcery.word.WordRegistry;
import dev.voicesorcery.vfx.EffectVisualProfile.AccentParticle;
import dev.voicesorcery.vfx.EffectVisualProfile.EmblemMotif;
import dev.voicesorcery.vfx.EffectVisualProfile.ImpactSound;
import dev.voicesorcery.vfx.EffectVisualProfile.MotionSignature;
import dev.voicesorcery.vfx.EffectVisualProfile.StreakStyle;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Registry-driven visual profiles for every Effect Word plus an arcane/default
 * fallback. Resolution is by path string from the server (bounded and
 * unknown-safe). Adding a new Effect Word requires adding a profile here; a
 * missing profile safely falls back instead of producing no visual.
 */
public final class EffectVisualProfiles {
	public static final String FALLBACK_ID = "arcane";

	public static final EffectVisualProfile FALLBACK = new EffectVisualProfile(
			FALLBACK_ID,
			0x8FA8FF,
			0xFAF8FF,
			AccentParticle.ENCHANT,
			AccentParticle.END_ROD,
			MotionSignature.ARCANE_ORBIT,
			EmblemMotif.STAR,
			StreakStyle.ARCANE_RIBBON,
			ImpactSound.ARCANE,
			EffectVisualProfile.NO_MUTATION_ACCENT
	);

	private static final Map<String, EffectVisualProfile> BY_PATH;
	private static final Map<String, Integer> MUTATION_ACCENTS;

	static {
		Map<String, EffectVisualProfile> profiles = new LinkedHashMap<>();
		register(profiles, WordRegistry.EMBER, new EffectVisualProfile(
				"ember", 0xFF6B2C, 0xFFF0B8,
				AccentParticle.FLAME, AccentParticle.LAVA,
				MotionSignature.RISE_CURL, EmblemMotif.FLAME, StreakStyle.FIRE_TRAIL, ImpactSound.EMBER, 0));
		register(profiles, WordRegistry.GALE, new EffectVisualProfile(
				"gale", 0x7CE8C8, 0xF0FFFA,
				AccentParticle.WIND_GUST, AccentParticle.CLOUD,
				MotionSignature.DRIFT_SWIRL, EmblemMotif.GUST, StreakStyle.WIND_RIBBON, ImpactSound.GALE, 0));
		register(profiles, WordRegistry.RIME, new EffectVisualProfile(
				"rime", 0x6FB7FF, 0xEAF8FF,
				AccentParticle.SNOWFLAKE, AccentParticle.SNOWBALL,
				MotionSignature.FALL_CRYSTAL, EmblemMotif.SNOWFLAKE, StreakStyle.CRYSTAL_SHARD, ImpactSound.RIME, 0));
		register(profiles, WordRegistry.SHOCK, new EffectVisualProfile(
				"shock", 0xFFD447, 0xFFFFF0,
				AccentParticle.ELECTRIC_SPARK, AccentParticle.END_ROD,
				MotionSignature.SHARP_JAGGED, EmblemMotif.BOLT, StreakStyle.JAGGED_ARC, ImpactSound.SHOCK, 0));
		register(profiles, WordRegistry.REND, new EffectVisualProfile(
				"rend", 0xE23A55, 0xFFD8E0,
				AccentParticle.CRIT, AccentParticle.ENCHANTED_HIT,
				MotionSignature.SLASH_STREAK, EmblemMotif.SLASH, StreakStyle.RAZOR_EDGE, ImpactSound.REND, 0));
		register(profiles, WordRegistry.QUAKE, new EffectVisualProfile(
				"quake", 0xB0864C, 0xFFE3B0,
				AccentParticle.CLOUD, AccentParticle.CRIT,
				MotionSignature.TREMOR_RISE, EmblemMotif.SEISMIC, StreakStyle.QUAKE_BEAM, ImpactSound.QUAKE, 0));
		register(profiles, WordRegistry.VORTEX, new EffectVisualProfile(
				"vortex", 0xA24BFF, 0xF1D9FF,
				AccentParticle.PORTAL, AccentParticle.ENCHANT,
				MotionSignature.INWARD_PULL, EmblemMotif.VORTEX, StreakStyle.SPIRAL_RIBBON, ImpactSound.ARCANE, 0));
		BY_PATH = Collections.unmodifiableMap(profiles);

		Map<String, Integer> accents = new LinkedHashMap<>();
		accents.put("cinder", 0xFFB347);
		accents.put("flare", 0xFFE066);
		accents.put("gust", 0xC8FFF0);
		accents.put("updraft", 0xE0FFF8);
		accents.put("deep_chill", 0xB8E8FF);
		accents.put("frostbite", 0xDFF6FF);
		accents.put("shock_chain", 0xFFF07A);
		accents.put("overload", 0xFFF7B0);
		accents.put("deep_cut", 0xFF8A9A);
		accents.put("sunder", 0xFFC0C8);
		accents.put("aftershock", 0xD9B878);
		accents.put("concussion", 0xF0CC90);
		accents.put("collapse", 0xC79AFF);
		accents.put("crush", 0xDBB8FF);
		MUTATION_ACCENTS = Collections.unmodifiableMap(accents);
	}

	private EffectVisualProfiles() {
	}

	private static void register(Map<String, EffectVisualProfile> profiles, Identifier effectId,
			EffectVisualProfile profile) {
		profiles.put(effectId.getPath(), profile);
	}

	/** Returns the profile for an effect id path, or the arcane fallback. */
	public static EffectVisualProfile resolvePath(@Nullable String effectPath) {
		return resolvePath(effectPath, null);
	}

	/** Returns the profile for an effect id path with an optional mutation accent. */
	public static EffectVisualProfile resolvePath(@Nullable String effectPath, @Nullable String mutationPath) {
		String key = normalizePath(effectPath);
		EffectVisualProfile base = BY_PATH.getOrDefault(key, FALLBACK);
		String mutationKey = normalizePath(mutationPath);
		Integer accent = mutationKey.isEmpty() ? null : MUTATION_ACCENTS.get(mutationKey);
		return accent == null ? base : base.withMutationAccent(accent);
	}

	public static EffectVisualProfile resolve(@Nullable Identifier effectId) {
		return resolve(effectId, null);
	}

	public static EffectVisualProfile resolve(@Nullable Identifier effectId, @Nullable Identifier mutationId) {
		return resolvePath(effectId == null ? null : effectId.getPath(),
				mutationId == null ? null : mutationId.getPath());
	}

	public static boolean isFallback(EffectVisualProfile profile) {
		return profile == null || FALLBACK_ID.equals(profile.id());
	}

	/** All registered non-fallback profiles in registry order. */
	public static Map<String, EffectVisualProfile> all() {
		return BY_PATH;
	}

	public static @Nullable Integer mutationAccent(@Nullable String mutationPath) {
		String key = normalizePath(mutationPath);
		return key.isEmpty() ? null : MUTATION_ACCENTS.get(key);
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
		return value;
	}
}

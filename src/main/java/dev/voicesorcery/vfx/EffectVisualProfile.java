package dev.voicesorcery.vfx;

import java.util.Objects;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure, registry-driven cosmetic profile for one Effect Word. Renderers and
 * particle wrappers consume this on the client; nothing here reads gameplay
 * state or loads client-only classes, so it is safe on a dedicated server.
 */
public record EffectVisualProfile(
		String id,
		int primaryColor,
		int brightCoreColor,
		AccentParticle primaryParticle,
		AccentParticle secondaryParticle,
		MotionSignature motion,
		EmblemMotif motif,
		StreakStyle streakStyle,
		ImpactSound impactSound,
		int mutationAccentColor
) {
	public static final int NO_MUTATION_ACCENT = 0;

	/** Vanilla particle families mapped to concrete ParticleTypes in the client VFX layer. */
	public enum AccentParticle {
		FLAME,
		LAVA,
		WIND_GUST,
		CLOUD,
		SNOWFLAKE,
		SNOWBALL,
		ELECTRIC_SPARK,
		END_ROD,
		CRIT,
		ENCHANTED_HIT,
		PORTAL,
		ENCHANT
	}

	public enum MotionSignature {
		RISE_CURL,
		DRIFT_SWIRL,
		FALL_CRYSTAL,
		SHARP_JAGGED,
		SLASH_STREAK,
		TREMOR_RISE,
		INWARD_PULL,
		ARCANE_ORBIT
	}

	/** Maps one-to-one to the 4x2 cells of {@code textures/vfx/glyph_atlas.png}. */
	public enum EmblemMotif {
		FLAME(0),
		GUST(1),
		SNOWFLAKE(2),
		BOLT(3),
		SLASH(4),
		SEISMIC(5),
		VORTEX(6),
		STAR(7);

		private final int atlasIndex;

		EmblemMotif(int atlasIndex) {
			this.atlasIndex = atlasIndex;
		}

		public int atlasIndex() {
			return atlasIndex;
		}
	}

	public enum StreakStyle {
		FIRE_TRAIL,
		WIND_RIBBON,
		CRYSTAL_SHARD,
		JAGGED_ARC,
		RAZOR_EDGE,
		QUAKE_BEAM,
		SPIRAL_RIBBON,
		ARCANE_RIBBON
	}

	/** Reuses existing {@code ModSounds} hooks through the client feedback layer. */
	public enum ImpactSound {
		EMBER,
		GALE,
		RIME,
		SHOCK,
		REND,
		QUAKE,
		ARCANE
	}

	public EffectVisualProfile {
		id = id == null ? "" : id.trim().toLowerCase(java.util.Locale.ROOT);
		Objects.requireNonNull(primaryParticle, "primaryParticle");
		Objects.requireNonNull(secondaryParticle, "secondaryParticle");
		Objects.requireNonNull(motion, "motion");
		Objects.requireNonNull(motif, "motif");
		Objects.requireNonNull(streakStyle, "streakStyle");
		Objects.requireNonNull(impactSound, "impactSound");
		primaryColor &= 0xFFFFFF;
		brightCoreColor &= 0xFFFFFF;
		mutationAccentColor &= 0xFFFFFF;
	}

	public boolean hasMutationAccent() {
		return mutationAccentColor != NO_MUTATION_ACCENT;
	}

	/** Returns a copy carrying the optional mutation accent color. */
	public EffectVisualProfile withMutationAccent(int accentRgb) {
		return new EffectVisualProfile(id, primaryColor, brightCoreColor, primaryParticle, secondaryParticle,
				motion, motif, streakStyle, impactSound, accentRgb & 0xFFFFFF);
	}

	/** Primary color with an 8-bit alpha channel packed as ARGB. */
	public int primaryArgb(int alpha) {
		return ((alpha & 0xFF) << 24) | primaryColor;
	}

	/** Bright core color with an 8-bit alpha channel packed as ARGB. */
	public int coreArgb(int alpha) {
		return ((alpha & 0xFF) << 24) | brightCoreColor;
	}

	public int accentArgb(int alpha) {
		int rgb = hasMutationAccent() ? mutationAccentColor : primaryColor;
		return ((alpha & 0xFF) << 24) | (rgb & 0xFFFFFF);
	}

	/** Resolves this profile against an unknown-safe effect id path. */
	public static EffectVisualProfile resolve(@Nullable Identifier effectId, @Nullable Identifier mutationId) {
		return EffectVisualProfiles.resolve(effectId, mutationId);
	}
}

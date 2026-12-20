package dev.voicesorcery.client.render.vfx;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable client-side visual profile for one Effect, parsed from
 * {@code assets/voicesorcery/spell_vfx/effects/<id>.json} (or built in for the
 * {@code arcane} fallback). All numeric fields are already defensively clamped
 * to the ranges documented in {@code docs/vfx_spec.md}.
 */
public record EffectVfxProfile(
		String id,
		int weight,
		Colors colors,
		Masks textures,
		Shader shader,
		int dynamicLightLevel,
		Particles particles,
		@Nullable Identifier impactSound,
		Map<String, Integer> mutationAccents
) {
	public EffectVfxProfile {
		id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
		weight = Math.max(0, Math.min(64, weight));
		Objects.requireNonNull(colors, "colors");
		Objects.requireNonNull(textures, "textures");
		Objects.requireNonNull(shader, "shader");
		dynamicLightLevel = Math.max(0, Math.min(15, dynamicLightLevel));
		Objects.requireNonNull(particles, "particles");
		Map<String, Integer> accents = new LinkedHashMap<>();
		if (mutationAccents != null) {
			for (Map.Entry<String, Integer> entry : mutationAccents.entrySet()) {
				if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) {
					continue;
				}
				accents.put(entry.getKey().trim().toLowerCase(Locale.ROOT), entry.getValue() & 0xFFFFFF);
			}
		}
		mutationAccents = Collections.unmodifiableMap(accents);
	}

	public boolean isFallback() {
		return EffectVfxRegistry.FALLBACK_ID.equals(id);
	}

	// ---------- Convenience accessors used by the renderer ----------

	public int coreColor() {
		return colors.core();
	}

	public int midColor() {
		return colors.mid();
	}

	public int edgeColor() {
		return colors.edge();
	}

	public Identifier primaryMask() {
		return textures.primary();
	}

	public Identifier secondaryMask() {
		return textures.secondary();
	}

	public String primaryMaskPath() {
		return textures.primaryPath();
	}

	public String secondaryMaskPath() {
		return textures.secondaryPath();
	}

	public double scrollU() {
		return shader.scrollU();
	}

	public double scrollV() {
		return shader.scrollV();
	}

	public double secondaryScrollU() {
		return shader.secondaryScrollU();
	}

	public double secondaryScrollV() {
		return shader.secondaryScrollV();
	}

	public double fresnelPower() {
		return shader.fresnelPower();
	}

	public double dissolveSharpness() {
		return shader.dissolveSharpness();
	}

	public double vertexJitter() {
		return shader.vertexJitter();
	}

	public boolean additive() {
		return shader.additive();
	}

	/** Snake-case alias matching the JSON field name. */
	public int dynamic_light_level() {
		return dynamicLightLevel;
	}

	public Identifier ambientParticle() {
		return particles.ambient();
	}

	public Identifier impactParticle() {
		return particles.impact();
	}

	public double particleDensityMultiplier() {
		return particles.densityMultiplier();
	}

	public @Nullable Identifier impactSound() {
		return impactSound;
	}

	public @Nullable Integer mutationAccent(@Nullable String mutationPath) {
		if (mutationPath == null) {
			return null;
		}
		String key = mutationPath.trim().toLowerCase(Locale.ROOT);
		int colon = key.indexOf(':');
		if (colon >= 0) {
			key = key.substring(colon + 1);
		}
		return mutationAccents.get(key);
	}

	public boolean hasMutationAccent(@Nullable String mutationPath) {
		return mutationAccent(mutationPath) != null;
	}

	/** 3-stop color ramp, packed 0xRRGGBB. */
	public record Colors(int core, int mid, int edge) {
		public Colors {
			core &= 0xFFFFFF;
			mid &= 0xFFFFFF;
			edge &= 0xFFFFFF;
		}

		public int coreArgb(int alpha) {
			return ((alpha & 0xFF) << 24) | core;
		}

		public int midArgb(int alpha) {
			return ((alpha & 0xFF) << 24) | mid;
		}

		public int edgeArgb(int alpha) {
			return ((alpha & 0xFF) << 24) | edge;
		}
	}

	/** Resolved mask resource identifiers plus their relative asset paths. */
	public record Masks(Identifier primary, Identifier secondary) {
		public Masks {
			Objects.requireNonNull(primary, "primary");
			Objects.requireNonNull(secondary, "secondary");
		}

		public String primaryPath() {
			return primary.getPath();
		}

		public String secondaryPath() {
			return secondary.getPath();
		}
	}

	/** Bounded shader motion/response parameters. */
	public record Shader(
			double scrollU,
			double scrollV,
			double secondaryScrollU,
			double secondaryScrollV,
			double fresnelPower,
			double dissolveSharpness,
			double vertexJitter,
			boolean additive
	) {
	}

	/** Particle ids and density multiplier. */
	public record Particles(Identifier ambient, Identifier impact, double densityMultiplier) {
		public Particles {
			Objects.requireNonNull(ambient, "ambient");
			Objects.requireNonNull(impact, "impact");
		}
	}
}

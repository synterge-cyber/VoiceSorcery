package dev.voicesorcery.program;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.recipe.SpellRecipeCatalog;

/**
 * Non-normative Advanced Forge templates built strictly from ordinary typed
 * nodes through the pure recipe catalog. Names/descriptions are UI labels only
 * and never read by validation, compilation, preview, persistence, or runtime.
 * Embedded Trail remains deferred because PERSIST is not a valid PROJECTILE
 * timing composition in the settled grammar (no special case is added to
 * validation).
 */
public final class SpellcraftTemplates {
	public record Template(
			String id,
			String displayName,
			String description,
			boolean starter,
			boolean requiresMasters,
			Supplier<SpellProgram> builder
	) {
		public SpellProgram build() {
			return builder.get();
		}

		/** Sorted, deduplicated Word ids required to inscribe this template. */
		public List<net.minecraft.resources.Identifier> requiredWords() {
			return SpellWordUsage.requiredWords(build());
		}

		/** Minimum authoring tier metadata for badges; server preview remains authoritative. */
		public String requiredTier() {
			if (requiresMasters) {
				return WandTier.MASTERS.id();
			}
			return SpellRecipeCatalog.requiredTier(id);
		}

		public List<net.minecraft.resources.Identifier> missingWords(Set<net.minecraft.resources.Identifier> knownWords) {
			return SpellWordUsage.missingWords(build(), knownWords);
		}
	}

	private SpellcraftTemplates() {
	}

	private static Supplier<SpellProgram> recipeBuilder(String recipeId) {
		return () -> SpellRecipeCatalog.buildDefaults(recipeId);
	}

	public static List<Template> starters() {
		return List.of(
				new Template("starter_fire_dart", "Fire Dart",
						"Simple Flick projectile with Ember.", true, false,
						recipeBuilder("starter_fire_dart")),
				new Template("starter_gust_cone", "Gust Cone",
						"Short Cone blast with Gale.", true, false,
						recipeBuilder("starter_gust_cone"))
		);
	}

	public static List<Template> reference() {
		return List.of(
				new Template("meteor_storm", "Meteor Storm",
						"Persistent zone calls deterministic Skyfall volleys with Ember impacts.",
						false, true, recipeBuilder("meteor_storm")),
				new Template("charged_beam", "Charged Beam",
						"Charged beam with pierce and Shock.", false, false,
						recipeBuilder("charged_beam")),
				new Template("toll_sanctum", "Toll Sanctum",
						"Owner aura pulses Rime at a bounded health toll.", false, false,
						recipeBuilder("toll_sanctum")),
				new Template("frost_trap", "Frost Trap",
						"Delayed Sigil trap applies Rime on entry.", false, false,
						recipeBuilder("frost_trap")),
				new Template("vortex_crucible", "Vortex Crucible",
						"Persistent zone pulses Vortex and Quake control.", false, false,
						recipeBuilder("vortex_crucible")),
				new Template("seeking_arc", "Seeking Arc",
						"Seek-locked projectile with Shock and Chain.", false, false,
						recipeBuilder("seeking_arc")),
				new Template("thorn_ward", "Thorn Ward",
						"Persistent owner trigger retaliates with a chained Shock projectile.",
						false, false, recipeBuilder("thorn_ward")),
				new Template("cluster_shard", "Cluster Shard",
						"Split Rend projectile with Detonate burst.", false, false,
						recipeBuilder("cluster_shard")),
				new Template("tempest_cone", "Tempest Cone",
						"Charged Cone blast with Gale; Shout widens the cone with extra cost.",
						false, false, recipeBuilder("tempest_cone"))
		);
	}

	public static List<Template> all() {
		List<Template> all = new java.util.ArrayList<>(starters());
		all.addAll(reference());
		return List.copyOf(all);
	}

	public static Template find(String id) {
		if (id == null) {
			return null;
		}
		for (Template template : all()) {
			if (template.id().equals(id)) {
				return template;
			}
		}
		return null;
	}
}

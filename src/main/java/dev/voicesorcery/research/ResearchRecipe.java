package dev.voicesorcery.research;

import java.util.List;
import java.util.Objects;

import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

/** Deterministic material research recipe from section 6.5 of the plan. */
public record ResearchRecipe(
		Identifier wordId,
		Identifier parentWordId,
		List<ItemCost> materials,
		int aetherCost
) {
	public ResearchRecipe {
		Objects.requireNonNull(wordId, "wordId");
		Objects.requireNonNull(parentWordId, "parentWordId");
		materials = List.copyOf(Objects.requireNonNull(materials, "materials"));
		if (aetherCost < 0) {
			throw new IllegalArgumentException("Aether cost must be non-negative");
		}
	}

	public String translationKey() {
		return "voicesorcery.research." + wordId.getPath();
	}

	public static List<ResearchRecipe> defaults() {
		return List.of(
				new ResearchRecipe(
						WordRegistry.RIME,
						WordRegistry.EMBER,
						List.of(
								new ItemCost(Items.POWDER_SNOW_BUCKET, 1),
								new ItemCost(Items.LAPIS_LAZULI, 1)
						),
						20
				),
				new ResearchRecipe(
						WordRegistry.SPLIT,
						WordRegistry.FLICK,
						List.of(
								new ItemCost(Items.SLIME_BALL, 1),
								new ItemCost(Items.AMETHYST_SHARD, 1)
						),
						20
				),
				new ResearchRecipe(
						WordRegistry.BLINK,
						WordRegistry.WARD,
						List.of(
								new ItemCost(Items.ENDER_PEARL, 1),
								new ItemCost(Items.PHANTOM_MEMBRANE, 1)
						),
						20
				),
				new ResearchRecipe(
						WordRegistry.SHOCK,
						WordRegistry.GALE,
						List.of(
								new ItemCost(Items.LIGHTNING_ROD, 1),
								new ItemCost(Items.AMETHYST_SHARD, 2)
						),
						25
				),
				new ResearchRecipe(
						WordRegistry.REND,
						WordRegistry.FLICK,
						List.of(
								new ItemCost(Items.IRON_INGOT, 1),
								new ItemCost(Items.FLINT, 2)
						),
						25
				)
		);
	}
}

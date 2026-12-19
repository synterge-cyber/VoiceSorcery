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
				),
				new ResearchRecipe(
						WordRegistry.BEAM,
						WordRegistry.FLICK,
						List.of(
								new ItemCost(Items.SPYGLASS, 1),
								new ItemCost(Items.PRISMARINE_CRYSTALS, 2)
						),
						25
				),
				new ResearchRecipe(
						WordRegistry.CONE,
						WordRegistry.GALE,
						List.of(
								new ItemCost(Items.WIND_CHARGE, 1),
								new ItemCost(Items.FEATHER, 2)
						),
						25
				),
				new ResearchRecipe(
						WordRegistry.QUAKE,
						WordRegistry.REND,
						List.of(
								new ItemCost(Items.IRON_INGOT, 2),
								new ItemCost(Items.GUNPOWDER, 2)
						),
						30
				),
				new ResearchRecipe(
						WordRegistry.CHAIN,
						WordRegistry.SHOCK,
						List.of(
								new ItemCost(Items.IRON_CHAIN, 1),
								new ItemCost(Items.AMETHYST_SHARD, 2)
						),
						25
				),
				new ResearchRecipe(
						WordRegistry.PIERCE,
						WordRegistry.FLICK,
						List.of(
								new ItemCost(Items.ARROW, 2),
								new ItemCost(Items.IRON_INGOT, 1)
						),
						20
				),
				new ResearchRecipe(
						WordRegistry.DETONATE,
						WordRegistry.EMBER,
						List.of(
								new ItemCost(Items.GUNPOWDER, 2),
								new ItemCost(Items.FIRE_CHARGE, 1)
						),
						25
				),
				new ResearchRecipe(
						WordRegistry.AURA,
						WordRegistry.WARD,
						List.of(
								new ItemCost(Items.PHANTOM_MEMBRANE, 1),
								new ItemCost(Items.AMETHYST_SHARD, 2)
						),
						25
				),
				new ResearchRecipe(
						WordRegistry.ZONE,
						WordRegistry.EMBER,
						List.of(
								new ItemCost(Items.REDSTONE, 2),
								new ItemCost(Items.GLOWSTONE_DUST, 1)
						),
						25
				),
				new ResearchRecipe(
						WordRegistry.SIGIL,
						WordRegistry.RIME,
						List.of(
								new ItemCost(Items.REDSTONE, 2),
								new ItemCost(Items.GLOWSTONE_DUST, 2)
						),
						30
				),
				new ResearchRecipe(
						WordRegistry.SKYFALL,
						WordRegistry.GALE,
						List.of(
								new ItemCost(Items.ARROW, 3),
								new ItemCost(Items.FEATHER, 2)
						),
						30
				),
				new ResearchRecipe(
						WordRegistry.VORTEX,
						WordRegistry.GALE,
						List.of(
								new ItemCost(Items.WIND_CHARGE, 2),
								new ItemCost(Items.AMETHYST_SHARD, 2)
						),
						25
				)
		);
	}
}

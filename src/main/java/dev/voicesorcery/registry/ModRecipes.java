package dev.voicesorcery.registry;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.table.ArcaneUpgradeRecipe;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

/** Registers the non-craftable Arcane Table upgrade recipe data type. */
public final class ModRecipes {
	private ModRecipes() {
	}

	public static void init() {
		// Accessing the static fields triggers registration with the vanilla registries.
		ArcaneUpgradeRecipe.init();
		Registry.register(BuiltInRegistries.RECIPE_TYPE, VoiceSorcery.id("arcane_upgrade"), ArcaneUpgradeRecipe.TYPE);
		Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, VoiceSorcery.id("arcane_upgrade"),
				ArcaneUpgradeRecipe.SERIALIZER);
	}
}

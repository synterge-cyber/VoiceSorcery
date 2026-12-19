package dev.voicesorcery.research;

import java.util.List;

import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** Server-side deterministic research: checks parent Word, items and Aether atomically. */
public final class ResearchService {
	private static final List<ResearchRecipe> RECIPES = ResearchRecipe.defaults();

	private ResearchService() {
	}

	public static List<ResearchRecipe> recipes() {
		return RECIPES;
	}

	public static ResearchRecipe recipeFor(Identifier wordId) {
		if (wordId == null) {
			return null;
		}
		for (ResearchRecipe recipe : RECIPES) {
			if (recipe.wordId().equals(wordId)) {
				return recipe;
			}
		}
		return null;
	}

	public static ProgressionService.Result research(ServerPlayer player, Identifier wordId) {
		if (player == null) {
			return ProgressionService.failure("player_required");
		}
		PlayerProgress progress = ProgressionService.progress(player);
		if (progress.isBlocked()) {
			return ProgressionService.failure("progress_unavailable");
		}
		if (!progress.firstAttunementComplete()) {
			return ProgressionService.failure("not_attuned");
		}
		ResearchRecipe recipe = recipeFor(wordId);
		if (recipe == null) {
			return ProgressionService.failure("unknown_recipe");
		}
		if (progress.knowsWord(wordId)) {
			return ProgressionService.failure("already_known");
		}
		if (!progress.knowsWord(recipe.parentWordId())) {
			return ProgressionService.failure("parent_not_known");
		}
		if (progress.aether() < recipe.aetherCost()) {
			return ProgressionService.failure("insufficient_aether");
		}
		if (!ProgressionService.hasItems(player, recipe.materials())) {
			return ProgressionService.failure("insufficient_materials");
		}
		// All checks passed; consume atomically and learn the Word.
		if (!progress.spendAether(recipe.aetherCost())) {
			return ProgressionService.failure("insufficient_aether");
		}
		ProgressionService.consumeItems(player, recipe.materials());
		progress.addKnownWord(wordId);
		ProgressionService.sync(player);
		return ProgressionService.success("learned", wordId.toString());
	}
}

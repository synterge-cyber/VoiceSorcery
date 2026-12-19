package dev.voicesorcery.progression;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.server.level.ServerPlayer;

/** Derives proficiency budgets from existing progress records without mutating saves. */
public final class ProficiencyService {
	private ProficiencyService() {
	}

	public static ProficiencyProfile profile(
			ServerPlayer player,
			WandTier heldTier,
			PlayerProgress progress,
			ServerConfig config
	) {
		WandTier tier = heldTier == null ? WandTier.APPRENTICE : heldTier;
		int researched = 0;
		int completed = 0;
		if (progress != null && !progress.isBlocked()) {
			for (Word word : WordRegistry.all()) {
				if (word.source() == Word.Source.RESEARCH && progress.knowsWord(word.id())) {
					researched++;
				}
			}
			for (GrimoirePage page : progress.pages().values()) {
				if (page.hasCompletedTrialRequirement()) {
					completed++;
				}
			}
		}
		return profile(tier, researched, completed, config);
	}

	public static ProficiencyProfile profile(WandTier tier, int researchedWords, int completedPages,
			ServerConfig config) {
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		WandTier actualTier = tier == null ? WandTier.APPRENTICE : tier;
		ServerConfig.BalanceData balance = cfg.balance == null ? ServerConfig.BalanceData.defaults() : cfg.balance;
		int baseComplexity = switch (actualTier) {
			case APPRENTICE -> balance.apprenticeBaseComplexity;
			case ADEPT -> balance.adeptBaseComplexity;
			case MASTERS -> balance.mastersBaseComplexity;
		};
		int basePower = switch (actualTier) {
			case APPRENTICE -> balance.apprenticeBasePower;
			case ADEPT -> balance.adeptBasePower;
			case MASTERS -> balance.mastersBasePower;
		};
		int cappedResearch = Math.max(0, Math.min(Math.max(0, researchedWords),
				Math.max(0, balance.researchComplexityBonusMax)));
		int cappedPages = Math.max(0, Math.min(Math.max(0, completedPages),
				Math.max(0, balance.completedPagePowerBonusMax)));
		int complexity = baseComplexity + cappedResearch;
		int power = basePower + cappedPages * Math.max(0, balance.completedPagePowerBonus);
		return new ProficiencyProfile(actualTier, cappedResearch, cappedPages,
				Math.max(0, complexity), Math.max(0, power));
	}
}

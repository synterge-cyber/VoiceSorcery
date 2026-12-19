package dev.voicesorcery.progression;

import java.util.Objects;

import dev.voicesorcery.balance.WandTier;

/**
 * Deterministic spellcraft proficiency derived from held wand tier plus
 * existing research and completed-page progression. Never persisted.
 */
public record ProficiencyProfile(
		WandTier tier,
		int researchedWords,
		int completedPages,
		int complexityBudget,
		int powerBudget
) {
	public ProficiencyProfile {
		Objects.requireNonNull(tier, "tier");
		researchedWords = Math.max(0, researchedWords);
		completedPages = Math.max(0, completedPages);
		complexityBudget = Math.max(0, complexityBudget);
		powerBudget = Math.max(0, powerBudget);
	}
}

package dev.voicesorcery.progression;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.word.WordRegistry;

class ProficiencyServiceTest {
	@Test
	void derivesBudgetsFromTierResearchAndCompletedPages() {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile apprentice = ProficiencyService.profile(WandTier.APPRENTICE, 0, 0, config);
		assertEquals(10, apprentice.complexityBudget());
		assertEquals(8, apprentice.powerBudget());
		ProficiencyProfile adept = ProficiencyService.profile(WandTier.ADEPT, 3, 2, config);
		assertEquals(23, adept.complexityBudget());
		assertEquals(20, adept.powerBudget());
		ProficiencyProfile masters = ProficiencyService.profile(WandTier.MASTERS, 99, 99, config);
		assertEquals(36 + 8, masters.complexityBudget());
		assertEquals(28 + 4 * 2, masters.powerBudget());
		assertEquals(8, masters.researchedWords(), "research bonus is bounded");
		assertEquals(4, masters.completedPages(), "completed page bonus is bounded");
	}

	@Test
	void derivesFromExistingProgressRecordsWithoutPersistentMutation() {
		PlayerProgress progress = new PlayerProgress();
		progress.addKnownWords(java.util.List.of(WordRegistry.FLICK, WordRegistry.EMBER,
				WordRegistry.RIME, WordRegistry.BEAM, WordRegistry.VORTEX));
		java.util.UUID first = java.util.UUID.randomUUID();
		java.util.UUID second = java.util.UUID.randomUUID();
		GrimoirePage page = new GrimoirePage(first,
				dev.voicesorcery.blueprint.Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER),
				null, "Test", 0,
				java.util.List.of(TrialDefinition.AFFECT_HOSTILE.id(), TrialDefinition.CAST_LOW_HEALTH.id(),
						TrialDefinition.CAST_IN_NEW_BIOME.id()),
				java.util.Set.of(), null, null, 1L);
		page.markTrialCompleted(TrialDefinition.AFFECT_HOSTILE.id());
		page.markTrialCompleted(TrialDefinition.CAST_LOW_HEALTH.id());
		progress.addPage(page);
		int knownBefore = progress.knownWords().size();
		ProficiencyProfile profile = ProficiencyService.profile(WandTier.ADEPT, 2, 1, new ServerConfig());
		assertEquals(22, profile.complexityBudget());
		assertEquals(18, profile.powerBudget());
		assertEquals(knownBefore, progress.knownWords().size());
	}

	@Test
	void tierBaseDefaultsAreConfigurableAndClampAdditively() {
		ServerConfig config = new ServerConfig();
		config.balance.adeptBaseComplexity = 25;
		config.balance.adeptBasePower = 18;
		config.balance.completedPagePowerBonus = 3;
		ProficiencyProfile profile = ProficiencyService.profile(WandTier.ADEPT, 2, 3, config);
		assertEquals(27, profile.complexityBudget());
		assertEquals(18 + 3 * 3, profile.powerBudget());
	}
}

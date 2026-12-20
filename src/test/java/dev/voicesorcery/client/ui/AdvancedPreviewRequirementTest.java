package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.client.ui.widgets.AdvancedPreviewPanel;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;

class AdvancedPreviewRequirementTest {
	private static AdvancedForgePreviewS2C preview(boolean available, boolean canInscribe, boolean tierOk,
			String requiredTier, String heldTier, List<String> missingWords,
			List<AdvancedForgePreviewS2C.PreviewError> errors) {
		return new AdvancedForgePreviewS2C(
				1, available, errors, "", "", "", "", 4, 15, 22, 40, 10, 30, 2.0,
				3, 12.5, 20.0, "summary", "note", 10, 20, 8, 16, 16, 2, 3, true,
				false, 2, 10, 1, 100, true, canInscribe, true, true, tierOk, true, true,
				requiredTier, "adept", 1.0, 1.5, 1, true, "", 23, 50, 22, 19.5, 20.0,
				List.of(), 18, 32, "", heldTier, missingWords);
	}

	@Test
	void tierRequirementAndPrimaryBlockerUseStructuredFields() {
		assertTrue(AdvancedPreviewPanel.tierRequirementMet(
				preview(true, true, true, "adept", "adept", List.of(), List.of())));
		assertTrue(AdvancedPreviewPanel.tierRequirementMet(
				preview(true, true, true, "adept", "masters", List.of(), List.of())));
		assertFalse(AdvancedPreviewPanel.tierRequirementMet(
				preview(false, false, true, "masters", "adept", List.of(), List.of())));
		assertTrue(AdvancedPreviewPanel.tierRequirementMet(
				preview(true, true, true, "masters", "masters", List.of(), List.of())));

		AdvancedForgePreviewS2C mastersBlocked = preview(false, false, true, "masters", "adept",
				List.of("voicesorcery:skyfall", "voicesorcery:zone"),
				List.of(new AdvancedForgePreviewS2C.PreviewError("masters_required", "requiredTier=masters",
						"voicesorcery.table.reason.masters_required")));
		assertNotNull(AdvancedPreviewPanel.primaryBlocker(mastersBlocked));

		AdvancedForgePreviewS2C ready = preview(true, true, true, "adept", "adept", List.of(), List.of());
		assertNull(AdvancedPreviewPanel.primaryBlocker(ready));

		List<String> longMissing = IntStream.range(0, 24)
				.mapToObj(i -> String.format("voicesorcery:missing_word_%02d", i))
				.collect(Collectors.toList());
		AdvancedForgePreviewS2C longPreview = preview(false, false, true, "masters", "masters",
				longMissing, List.of(new AdvancedForgePreviewS2C.PreviewError("word_not_known",
						"word=voicesorcery:missing_word_00", "voicesorcery.program.error.word_not_known")));
		assertNotNull(AdvancedPreviewPanel.primaryBlocker(longPreview));
		String names = AdvancedPreviewPanel.missingWordNames(longPreview);
		assertFalse(names.isBlank());
		assertEquals(24, names.split(", ").length);
		assertEquals("", AdvancedPreviewPanel.missingWordNames(ready));
	}
}

package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.network.SpellArchitectResultS2C;
import dev.voicesorcery.network.SpellArchitectResultS2C.CandidateView;
import dev.voicesorcery.network.SpellArchitectResultS2C.Status;
import dev.voicesorcery.network.SpellArchitectStatusS2C;
import dev.voicesorcery.recipe.SpellRecipeSelection;

class SpellArchitectClientStateTest {
	private static CandidateView candidate() {
		return new CandidateView("flick", Map.of("effect", "voicesorcery:rime", "radius", 2.0), "Frost Dart",
				List.of("Slow means Rime."), List.of());
	}

	@Test
	void statusHandshakeControlsGenerateReadinessAndDisabledClearsWork() {
		SpellArchitectClientState state = new SpellArchitectClientState();
		assertFalse(state.statusKnown());
		assertFalse(state.canGenerate());
		state.applyStatus(new SpellArchitectStatusS2C(true, false, true, "voicesorcery.spellcraft.detail.offline"));
		assertTrue(state.statusKnown());
		assertTrue(state.isEnabled());
		assertFalse(state.isReachable());
		state.setPrompt("A frost trap");
		assertFalse(state.canGenerate());
		assertEquals(-1, state.beginGenerate("A frost trap"));
		state.applyStatus(new SpellArchitectStatusS2C(true, true, true, "voicesorcery.spellcraft.detail.ready"));
		assertTrue(state.canGenerate());
		int requestId = state.beginGenerate("A frost trap");
		assertTrue(requestId > 0);
		assertTrue(state.isWaiting());
		assertEquals(-1, state.beginGenerate("Another prompt"), "only one in-flight request per player");
		state.applyStatus(new SpellArchitectStatusS2C(false, false, true, "voicesorcery.spellcraft.detail.disabled"));
		assertFalse(state.isWaiting());
		assertFalse(state.canGenerate());
	}

	@Test
	void resultMatchingRejectsStaleAndUnknownKeysAndSelfHealsStatus() {
		SpellArchitectClientState state = new SpellArchitectClientState();
		state.applyStatus(new SpellArchitectStatusS2C(true, true, true, ""));
		int requestId = state.beginGenerate("A frost trap");
		SpellArchitectResultS2C stale = new SpellArchitectResultS2C(requestId + 1, Status.SUCCESS,
				"voicesorcery.spellcraft.result.success", List.of(candidate()), "");
		assertFalse(state.acceptResult(stale));
		assertTrue(state.isWaiting());
		SpellArchitectResultS2C duplicateAfter = new SpellArchitectResultS2C(requestId, Status.UNAVAILABLE,
				"not-a-key", List.of(), "voicesorcery.spellcraft.detail.disabled");
		assertTrue(state.acceptResult(duplicateAfter));
		assertFalse(state.isReachable(), "UNAVAILABLE result self-heals availability to offline");
		assertEquals(Status.UNAVAILABLE, state.lastStatus());
		assertEquals(sequenceKey(Status.UNAVAILABLE), state.lastMessageKey());
		assertFalse(state.acceptResult(duplicateAfter), "duplicate result is ignored");

		state.applyStatus(new SpellArchitectStatusS2C(true, true, true, ""));
		int next = state.beginGenerate("A frost trap");
		SpellArchitectResultS2C success = new SpellArchitectResultS2C(next, Status.SUCCESS,
				"voicesorcery.spellcraft.result.success", List.of(candidate()), "");
		assertTrue(state.acceptResult(success));
		assertTrue(state.isReachable());
		assertTrue(state.hasCandidates());
		assertEquals(0, state.selectedCandidateIndex());
		assertNotNull(state.selectedCandidate());
		CandidateView selected = state.selectCandidate(0);
		assertNotNull(selected);
		SpellRecipeSelection selection = SpellArchitectClientState.selectionFor(selected);
		assertNotNull(selection);
		assertEquals("flick", selection.recipeId());
		assertEquals("Frost Dart", SpellArchitectClientState.candidateName(selected));
		assertNull(state.selectCandidate(5));
	}

	@Test
	void cancelPromptBoundsAndCandidateLocalValidation() {
		SpellArchitectClientState state = new SpellArchitectClientState();
		state.applyStatus(new SpellArchitectStatusS2C(true, true, true, ""));
		state.setPrompt("\u0001" + "a".repeat(SpellArchitectClientState.MAX_PROMPT_CHARS + 100));
		assertEquals(SpellArchitectClientState.MAX_PROMPT_CHARS, state.prompt().length());
		assertFalse(state.prompt().contains("\u0001"));
		int requestId = state.beginGenerate("A frost trap");
		assertTrue(state.isWaiting());
		state.cancelLocal();
		assertFalse(state.isWaiting());
		assertEquals(Status.CANCELLED, state.lastStatus());
		assertFalse(state.acceptResult(new SpellArchitectResultS2C(requestId, Status.SUCCESS,
				"voicesorcery.spellcraft.result.success", List.of(candidate()), "")));

		CandidateView unknownRecipe = new CandidateView("missing_recipe", Map.of(), "X", List.of(), List.of());
		assertNull(SpellArchitectClientState.selectionFor(unknownRecipe));
		assertEquals("Spell", SpellArchitectClientState.candidateName(new CandidateView("missing", Map.of(),
				"", List.of(), List.of())));
	}

	private static String sequenceKey(Status status) {
		return status.messageKey();
	}
}

package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellShareCode;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.recipe.SpellRecipeSelection;
import dev.voicesorcery.word.WordRegistry;

class GuidedForgeTest {
	private static AdvancedForgePreviewS2C preview(int requestId, boolean available, boolean canInscribe,
			String shareCode) {
		return new AdvancedForgePreviewS2C(
				requestId, available, List.of(), "", available ? "{\"schema\":2}" : "", shareCode,
				available ? "sig" : "", 4, 15, 22, 40, 10, 30, 2.0, 3, 12.5, 20.0,
				"summary", "note", 10, 20, 8, 16, 16, 2, 3, true, false,
				2, 10, 1, 100, true, canInscribe, true, true, true, true, true, "adept",
				"adept", 1.0, 1.5, 1, true, "", 23, 50, 22, 19.5, 20.0,
				List.of("voicesorcery:affect_hostile"), 18, 32, available ? "{\"schema\":2}" : "");
	}

	@Test
	void advancedTabDefaultsToGuidedRecipeDraftAndServerPreviewContract() {
		AdvancedForgeState state = new AdvancedForgeState();
		assertEquals(AdvancedForgeState.Mode.GUIDED, state.mode());
		assertTrue(state.isGuidedMode());
		assertEquals(SpellRecipeCatalog.DEFAULT_RECIPE_ID, state.guidedSelection().recipeId());
		assertEquals("Fire Dart", state.name());
		assertEquals(SpellcraftTemplates.find("starter_fire_dart").build(), state.draft().toProgram());
		assertFalse(state.isCustomGraph());
		assertFalse(state.guidedEdited());

		SpellProgram built = state.guidedRecipe().build(state.guidedSelection());
		assertEquals(SpellProgramCodec.encodeCanonical(built), state.draft().canonicalJsonOrEmpty());

		String before = state.draft().canonicalJsonOrEmpty();
		assertTrue(state.setGuidedKnob("speed", 2.5));
		assertTrue(state.guidedEdited());
		assertFalse(before.equals(state.draft().canonicalJsonOrEmpty()));
		assertEquals(SpellProgramCodec.encodeCanonical(
				state.guidedRecipe().build(state.guidedSelection())), state.draft().canonicalJsonOrEmpty());
		assertNull(state.preview());
		assertEquals(-1, state.pendingRequestId());

		int requestId = state.beginPreviewRequest();
		assertFalse(state.acceptPreview(preview(requestId + 1, true, true, "VS2-stale")));
		assertNull(state.preview());
		assertFalse(state.canInscribe());
		assertTrue(state.acceptPreview(preview(requestId, true, true, "VS2-fresh")));
		assertTrue(state.canInscribe());
		assertEquals("VS2-fresh", state.exportCode());

		// Guided knobs remain bounded and deterministic; invalid choices reject without mutation.
		assertTrue(state.setGuidedKnob("speed", 99.0));
		assertEquals(3.0, state.guidedSelection().number("speed", 0.0), 1.0E-9);
		assertTrue(state.setGuidedKnob("targets", 999));
		assertEquals(64, state.guidedSelection().integer("targets", 0));
		SpellRecipeSelection rejected = state.guidedSelection();
		assertFalse(state.setGuidedKnob("unknown_knob", 1));
		assertFalse(state.setGuidedKnob("effect", "not an id"));
		assertFalse(state.setGuidedKnob("mutation", "voicesorcery:not_a_mutation"));
		assertEquals(rejected, state.guidedSelection());
	}

	@Test
	void guidedKnobChangesHonorEffectMutationCompatibilityAndConditionalKnobs() {
		AdvancedForgeState state = new AdvancedForgeState();
		assertTrue(state.setGuidedKnob("effect", WordRegistry.RIME.toString()));
		assertTrue(state.setGuidedKnob("mutation", MutationRegistry.DEEP_CHILL.toString()));
		assertEquals(MutationRegistry.DEEP_CHILL.toString(), state.guidedSelection().mutationId());
		// Changing the effect clears an incompatible mutation deterministically.
		assertTrue(state.setGuidedKnob("effect", WordRegistry.EMBER.toString()));
		assertEquals(WordRegistry.EMBER, state.guidedSelection().effect());
		assertEquals("", state.guidedSelection().mutationId());
		// Incompatible mutation is rejected while the effect stays fixed.
		assertFalse(state.setGuidedKnob("mutation", MutationRegistry.DEEP_CHILL.toString()));
		assertEquals("", state.guidedSelection().mutationId());

		assertTrue(state.selectGuidedRecipe("flick"));
		assertEquals("Flick Projectile", state.name());
		assertEquals("flick", state.guidedSelection().recipeId());
		RecipeFixtureHelper.assertHasKnob(state, "seek");
		assertFalse(state.setGuidedKnob("seek_range", 12.0),
				"hidden conditional knob edit must be rejected while Seek is off");
		assertTrue(state.setGuidedKnob("seek", true));
		assertTrue(state.setGuidedKnob("seek_range", 12.0));
		assertEquals(12.0, state.guidedSelection().number("seek_range", 0.0), 1.0E-9);
		assertTrue(state.setGuidedKnob("seek", false));
		assertEquals(24.0, state.guidedSelection().number("seek_range", 0.0), 1.0E-9,
				"hiding a conditional knob resets it to its default");
		assertTrue(state.setGuidedKnob("repeat", true));
		assertTrue(state.setGuidedKnob("repeat_count", 3));
		assertEquals(3, state.guidedSelection().integer("repeat_count", 0));
	}

	@Test
	void guidedToExpertAndBackIsLosslessWhenUnedited() {
		AdvancedForgeState state = new AdvancedForgeState();
		assertTrue(state.selectGuidedRecipe("beam"));
		assertTrue(state.setGuidedKnob("charge", 12));
		assertTrue(state.setGuidedKnob("range", 18.5));
		state.setName("Arc Beam");
		int requestId = state.beginPreviewRequest();
		assertTrue(state.acceptPreview(preview(requestId, true, true, "VS2-arc")));

		SpellRecipeSelection selectionBefore = state.guidedSelection();
		String canonicalBefore = state.draft().canonicalJsonOrEmpty();
		assertTrue(state.switchToExpert());
		assertEquals(AdvancedForgeState.Mode.EXPERT, state.mode());
		assertEquals(canonicalBefore, state.draft().canonicalJsonOrEmpty());
		assertFalse(state.customGraphNotice());

		// Expert name edits alone do not alter the draft graph and stay lossless.
		state.setName("Arc Beam II");
		assertEquals(canonicalBefore, state.draft().canonicalJsonOrEmpty());
		assertTrue(state.switchToGuided());
		assertEquals(AdvancedForgeState.Mode.GUIDED, state.mode());
		assertEquals(selectionBefore, state.guidedSelection());
		assertEquals("Arc Beam II", state.name());
		assertEquals(canonicalBefore, state.draft().canonicalJsonOrEmpty());
		assertNotNull(state.preview(), "unedited mode round-trip keeps the same draft preview");
	}

	@Test
	void expertEditsOrTemplateLoadsBecomeCustomAndNeverSilentlyRewrite() {
		AdvancedForgeState state = new AdvancedForgeState();
		assertTrue(state.selectGuidedRecipe("flick"));
		SpellRecipe recipe = state.guidedRecipe();
		SpellRecipeSelection guidedBefore = state.guidedSelection();
		assertTrue(state.switchToExpert());
		assertTrue(state.draft().setParam("projectile", "speed", 2.75));
		state.markDraftEdited();
		assertTrue(state.isCustomGraph());
		String customCanonical = state.draft().canonicalJsonOrEmpty();
		assertFalse(state.draft().canonicalJsonOrEmpty().isEmpty());

		assertFalse(state.switchToGuided(), "custom graph must not be silently reverse-engineered");
		assertEquals(AdvancedForgeState.Mode.EXPERT, state.mode());
		assertTrue(state.customGraphNotice());
		assertEquals(guidedBefore, state.guidedSelection(), "Guided selection is preserved untouched");
		assertEquals(customCanonical, state.draft().canonicalJsonOrEmpty(), "custom draft is preserved untouched");

		state.dismissCustomGraphNotice();
		assertFalse(state.customGraphNotice());
		assertFalse(state.switchToGuided());
		assertTrue(state.customGraphNotice());

		// Explicit Start over discards the custom graph and returns to the recipe-backed draft.
		assertTrue(state.startOverInGuided());
		assertEquals(AdvancedForgeState.Mode.GUIDED, state.mode());
		assertFalse(state.customGraphNotice());
		assertFalse(state.isCustomGraph());
		assertEquals(SpellProgramCodec.encodeCanonical(recipe.build(guidedBefore)),
				state.draft().canonicalJsonOrEmpty());
		assertNull(state.preview());

		// Adding a structural node in Expert also marks the draft custom.
		assertTrue(state.switchToExpert());
		String added = state.draft().addDefaultNode(dev.voicesorcery.program.model.NodeCategory.COST,
				"AETHER", null, null);
		assertNotNull(added);
		state.markDraftEdited();
		assertTrue(state.isCustomGraph());
		assertFalse(state.switchToGuided());
		assertEquals(AdvancedForgeState.Mode.EXPERT, state.mode());
		assertTrue(state.draft().hasNode(added));

		// Raw template loading in Expert changes into a custom graph unless it matches Guided exactly.
		AdvancedForgeState other = new AdvancedForgeState();
		assertTrue(other.selectGuidedRecipe("flick"));
		assertTrue(other.switchToExpert());
		assertTrue(other.selectTemplate("charged_beam"));
		assertEquals(AdvancedForgeState.Mode.EXPERT, other.mode());
		assertEquals("Charged Beam", other.name());
		assertTrue(other.isCustomGraph());
		assertEquals(SpellProgramCodec.encodeCanonical(SpellcraftTemplates.find("charged_beam").build()),
				other.draft().canonicalJsonOrEmpty());
		assertFalse(other.switchToGuided());
		assertEquals(AdvancedForgeState.Mode.EXPERT, other.mode());
		assertTrue(other.customGraphNotice());
		assertEquals("flick", other.guidedSelection().recipeId());
	}

	@Test
	void shareCodeImportsOpenAsCustomExpertUnlessTheyMatchTheGuidedSelectionExactly() {
		AdvancedForgeState state = new AdvancedForgeState();
		assertTrue(state.selectGuidedRecipe("flick"));
		assertTrue(state.setGuidedKnob("speed", 2.1));
		String guidedCanonical = state.draft().canonicalJsonOrEmpty();
		SpellRecipeSelection guidedSelection = state.guidedSelection();
		String matchingCode = SpellShareCode.encode(state.draft().toProgram());

		// An arbitrary imported graph opens as custom Expert and is not rewritten.
		String foreignCode = SpellShareCode.encode(SpellcraftTemplates.find("meteor_storm").build());
		assertTrue(state.switchToExpert());
		assertTrue(state.importDraft(foreignCode));
		assertEquals(AdvancedForgeState.Mode.EXPERT, state.mode());
		assertTrue(state.isCustomGraph());
		assertEquals(SpellProgramCodec.encodeCanonical(SpellcraftTemplates.find("meteor_storm").build()),
				state.draft().canonicalJsonOrEmpty());
		assertFalse(state.switchToGuided());
		assertEquals(AdvancedForgeState.Mode.EXPERT, state.mode());
		assertTrue(state.customGraphNotice());
		assertEquals(guidedSelection, state.guidedSelection());
		assertEquals(guidedCanonical,
				SpellProgramCodec.encodeCanonical(state.guidedRecipe().build(guidedSelection)));
		assertTrue(state.draft().shareCodeOrEmpty().startsWith(SpellShareCode.PREFIX));

		// A share code matching the current recipe-backed Guided selection stays non-custom Guided.
		assertTrue(state.importDraft(matchingCode));
		assertEquals(AdvancedForgeState.Mode.GUIDED, state.mode());
		assertFalse(state.isCustomGraph());
		assertFalse(state.customGraphNotice());
		assertEquals(guidedSelection, state.guidedSelection());
		assertEquals(guidedCanonical, state.draft().canonicalJsonOrEmpty());
		assertNull(state.preview());
	}

	@Test
	void applyRecipeSelectionLoadsValidatedCandidatesAndKeepsInvalidOnesOut() {
		AdvancedForgeState state = new AdvancedForgeState();
		SpellRecipeSelection candidate = new SpellRecipeSelection("flick", Map.of(
				"effect", WordRegistry.RIME.toString(),
				"mutation", MutationRegistry.FROSTBITE.toString(),
				"seek", true,
				"seek_range", 12.0,
				"toll", 1.5));
		assertTrue(state.applyRecipeSelection(candidate, "Frost Seeker"));
		assertEquals(AdvancedForgeState.Mode.GUIDED, state.mode());
		assertEquals("Frost Seeker", state.name());
		assertEquals(WordRegistry.RIME, state.guidedSelection().effect());
		assertEquals(MutationRegistry.FROSTBITE, state.guidedSelection().mutation());
		assertTrue(state.guidedEdited());
		assertTrue(state.preview() == null);
		assertEquals(SpellProgramCodec.encodeCanonical(state.guidedRecipe().build(state.guidedSelection())),
				state.draft().canonicalJsonOrEmpty());

		SpellRecipeSelection before = state.guidedSelection();
		String beforeDraft = state.draft().canonicalJsonOrEmpty();
		String beforeName = state.name();
		assertFalse(state.applyRecipeSelection(new SpellRecipeSelection("flick", Map.of("speed", 99.0)),
				"Broken"));
		assertEquals(before, state.guidedSelection());
		assertEquals(beforeDraft, state.draft().canonicalJsonOrEmpty());
		assertEquals(beforeName, state.name());
		assertFalse(state.applyRecipeSelection(new SpellRecipeSelection("missing_recipe", Map.of()), "Broken"));
		assertEquals(before, state.guidedSelection());

		// Null name preserves the current name when staying on the same recipe, and defaults when switching.
		SpellRecipeSelection tweaked = before.with("speed", 2.0);
		assertTrue(state.applyRecipeSelection(tweaked, null));
		assertEquals(beforeName, state.name());
		SpellRecipeSelection zone = SpellRecipeCatalog.defaultSelection("zone");
		assertTrue(state.applyRecipeSelection(zone, null));
		assertEquals(SpellRecipeCatalog.find("zone").displayName(), state.name());
		assertEquals("zone", state.guidedSelection().recipeId());

		// Pure GuidedForgeState seam behaves independently and deterministically.
		GuidedForgeState guided = new GuidedForgeState();
		assertEquals(SpellRecipeCatalog.DEFAULT_RECIPE_ID, guided.recipeId());
		assertEquals("Fire Dart", guided.name());
		assertTrue(guided.setKnob("effect", WordRegistry.GALE.toString()));
		assertEquals(WordRegistry.GALE, guided.selection().effect());
		SpellProgram first = guided.buildProgram();
		SpellProgram second = guided.buildProgram();
		assertEquals(SpellProgramCodec.encodeCanonical(first), SpellProgramCodec.encodeCanonical(second));
		GuidedForgeState copy = guided.copy();
		assertEquals(guided.selection(), copy.selection());
		assertTrue(copy.setKnob("speed", 1.0));
		assertFalse(copy.selection().equals(guided.selection()));
		GuidedForgeState.of(candidate, "Copy").setName("x");
		assertEquals("Frost Seeker", GuidedForgeState.of(candidate, "Frost Seeker").name());
		GuidedForgeState loaded = GuidedForgeState.of(candidate, "Frost Seeker");
		loaded.setName("Renamed");
		assertEquals("Renamed", loaded.name());
	}

	@Test
	void nameValidationAndClearDraftSemanticsRemainIntact() {
		AdvancedForgeState state = new AdvancedForgeState();
		assertTrue(state.setGuidedKnob("speed", 2.0));
		state.setName("A\u0001B\u0007C");
		assertEquals("ABC", state.name());
		state.setName("x".repeat(40));
		assertEquals(32, state.name().length());
		state.setName("");
		assertEquals("", state.name());

		state.setName("Kept");
		assertTrue(state.setGuidedKnob("speed", 2.25));
		state.clearDraft();
		assertEquals(AdvancedForgeState.Mode.GUIDED, state.mode());
		assertEquals("Fire Dart", state.name());
		assertEquals(SpellRecipeCatalog.DEFAULT_RECIPE_ID, state.guidedSelection().recipeId());
		assertFalse(state.isCustomGraph());
		assertFalse(state.canInscribe());
		assertNull(state.preview());

		// Expert template selection/debug fixtures still resolve through pinned templates.
		assertTrue(state.selectTemplate("missing_template") == false);
		assertFalse(state.lastImportSucceeded());
	}

	private static final class RecipeFixtureHelper {
		static void assertHasKnob(AdvancedForgeState state, String knobId) {
			assertNotNull(state.guidedRecipe().knob(knobId), "missing knob " + knobId);
		}
	}
}

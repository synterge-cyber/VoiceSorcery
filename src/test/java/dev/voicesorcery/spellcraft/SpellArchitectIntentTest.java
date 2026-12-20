package dev.voicesorcery.spellcraft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.table.AdvancedPreviewEvaluator;
import dev.voicesorcery.word.WordRegistry;

class SpellArchitectIntentTest {
	private static SpellArchitectPlayerSnapshot snapshot(WandTier tier, Set<net.minecraft.resources.Identifier> known,
			Set<String> existingNames) {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile profile = ProficiencyService.profile(tier, 6, 3, config);
		return new SpellArchitectPlayerSnapshot(tier, known, Set.of(), profile, config, true, false, true,
				99, 999, 20.0, 20.0, existingNames);
	}

	private static Set<net.minecraft.resources.Identifier> allWords() {
		return WordRegistry.allIds();
	}

	@Test
	void parserAcceptsBoundedStructuredIntentAndBoundedNotes() {
		String json = """
				{
				  "candidates": [
				    {
				      "recipeId": "flick",
				      "name": "Frost Dart",
				      "knobs": {
				        "effect": "voicesorcery:rime",
				        "radius": 2.0,
				        "targets": 2,
				        "seek": true
				      },
				      "assumptions": ["Interprets slow as Rime."],
				      "unsupportedRequests": ["No permanent freezing."]
				    }
				  ]
				}
				""";
		SpellArchitectIntent.ParseResult result = SpellArchitectIntent.parseResponse(json, 2);
		assertTrue(result.success(), result.errorSummary());
		assertEquals(1, result.candidates().size());
		SpellArchitectIntent intent = result.candidates().get(0);
		assertEquals("flick", intent.recipeId());
		assertEquals("Frost Dart", intent.name());
		assertEquals("voicesorcery:rime", intent.knobs().get("effect"));
		assertEquals(2.0, intent.knobs().get("radius"));
		assertEquals(2, intent.knobs().get("targets"));
		assertEquals(true, intent.knobs().get("seek"));
		assertEquals(List.of("Interprets slow as Rime."), intent.assumptions());
		assertEquals(List.of("No permanent freezing."), intent.unsupportedRequests());
		assertTrue(intent.toJson().contains("\"recipeId\":\"flick\""));

		SpellArchitectIntent.ParseResult second = SpellArchitectIntent.parseResponse(intent.toJson().replace(
				"\"recipeId\"", "\"candidates\":[{\"recipeId\"").replace("\"unsupportedRequests\"",
				"\"unsupportedRequests\""), 2);
		// toJson encodes a single candidate object, not the root wrapper; ensure malformed wrapper rejected.
		assertFalse(second.success());
	}

	@Test
	void parserRejectsUnknownFieldsWrongTypesAndExcessiveLimits() {
		String freeform = """
				{"candidates":[{"recipeId":"flick","graph":{"nodes":[]},"code":"evil()"}]}
				""";
		var graph = SpellArchitectIntent.parseResponse(freeform, 2);
		assertFalse(graph.success());
		assertTrue(graph.errors().stream().anyMatch(error -> error.code().equals("unknown_field")
				&& error.path().contains("graph")));
		assertTrue(graph.errorSummary().contains("unknown_field"));

		String wrongTypes = """
				{"candidates":[{"recipeId":7,"name":false,"knobs":[],"assumptions":"nope","unsupportedRequests":[1]}]}
				""";
		assertFalse(SpellArchitectIntent.parseResponse(wrongTypes, 2).success());

		String unknownRoot = """
				{"candidates":[],"extra":true}
				""";
		assertFalse(SpellArchitectIntent.parseResponse(unknownRoot, 2).success());

		String tooMany = """
				{"candidates":[{"recipeId":"flick"},{"recipeId":"flick"},{"recipeId":"flick"},{"recipeId":"flick"}]}
				""";
		var excess = SpellArchitectIntent.parseResponse(tooMany, 2);
		assertFalse(excess.success());
		assertTrue(excess.errors().stream().anyMatch(error -> error.code().equals("too_many_items")));

		String longNotes = "{\"candidates\":[{\"recipeId\":\"flick\",\"assumptions\":[\""
				+ "a".repeat(SpellArchitectIntent.MAX_NOTE_CHARS + 5) + "\"]}]}";
		var notes = SpellArchitectIntent.parseResponse(longNotes, 2);
		assertFalse(notes.success());
		assertTrue(notes.errors().stream().anyMatch(error -> error.code().equals("string_too_long")));

		assertFalse(SpellArchitectIntent.parseResponse("{not json", 2).success());
		assertFalse(SpellArchitectIntent.parseResponse("", 2).success());

		var unknownRecipe = SpellArchitectIntent.parseResponse(
				"{\"candidates\":[{\"recipeId\":\"missing_recipe\"}]}", 2);
		assertFalse(unknownRecipe.success());
		assertTrue(unknownRecipe.errorSummary().contains("recipeId:unknown_recipe"));
		var unknownKnob = SpellArchitectIntent.parseResponse(
				"{\"candidates\":[{\"recipeId\":\"flick\",\"knobs\":{\"bogus\":1}}]}", 2);
		assertFalse(unknownKnob.success());
		assertTrue(unknownKnob.errorSummary().contains("bogus:unknown_knob"));
		var outOfRange = SpellArchitectIntent.parseResponse(
				"{\"candidates\":[{\"recipeId\":\"flick\",\"knobs\":{\"radius\":99.0}}]}", 2);
		assertFalse(outOfRange.success());
		assertTrue(outOfRange.errorSummary().contains("radius:out_of_range"));
	}

	@Test
	void acceptedIntentBuildsOrdinaryDraftAndPreviewsThroughSharedEvaluator() {
		SpellArchitectIntent intent = new SpellArchitectIntent("flick",
				Map.of("effect", "voicesorcery:rime", "radius", 2.0, "targets", 2, "seek", true,
						"seek_range", 12.0),
				"Frost Dart", List.of("Slow means Rime."), List.of("Cannot freeze permanently."));
		SpellArchitectPlayerSnapshot snapshot = snapshot(WandTier.ADEPT, allWords(), Set.of());
		SpellArchitectExpander.ExpansionResult expansion = SpellArchitectExpander.expand(intent, snapshot);
		assertTrue(expansion.success(), expansion.errorStrings().toString());
		assertNotNull(expansion.program());
		assertNotNull(expansion.selection());
		assertEquals(SpellProgram.CURRENT_SCHEMA, expansion.program().schema());
		assertEquals("Frost Dart", expansion.name());
		AdvancedForgePreviewS2C preview = expansion.preview();
		assertNotNull(preview);
		assertTrue(preview.previewAvailable(), preview.errors().toString());
		assertTrue(preview.errors().isEmpty(), preview.errors().toString());
		assertTrue(preview.canInscribe());

		String canonical = SpellProgramCodec.encodeCanonical(expansion.program());
		assertEquals(canonical, preview.canonicalDocumentJson());
		assertFalse(canonical.contains("recipeId"));
		assertFalse(canonical.contains("Frost Dart"));

		AdvancedForgePreviewS2C direct = AdvancedPreviewEvaluator.evaluate(new AdvancedPreviewEvaluator.Input(
				0, canonical, snapshot.heldTier(), snapshot.knownWords(), snapshot.knownSignatures(),
				snapshot.profile(), snapshot.config(), true, false, true, "",
				snapshot.paperHave(), snapshot.aetherHave(), snapshot.casterMaxHealth(),
				snapshot.availableHealth()));
		assertEquals(direct, preview, "expander must use the shared deterministic evaluator");

		// A selection payload round-trips through the trusted local catalog builder.
		SpellArchitectExpander.ExpansionResult defaults = SpellArchitectExpander.expand(
				new SpellArchitectIntent("starter_fire_dart", Map.of(), "", List.of(), List.of()), snapshot);
		assertTrue(defaults.success(), defaults.errorStrings().toString());
		assertEquals("Fire Dart", defaults.name(), "empty name uses deterministic recipe fallback");
	}

	@Test
	void invalidRecipeKnobAndPreviewErrorsBecomeStructuredRepairIssues() {
		SpellArchitectPlayerSnapshot snapshot = snapshot(WandTier.ADEPT, allWords(), Set.of());
		SpellArchitectExpander.ExpansionResult unknownRecipe = SpellArchitectExpander.expand(
				new SpellArchitectIntent("missing_recipe", Map.of(), "", List.of(), List.of()), snapshot);
		assertFalse(unknownRecipe.success());
		assertTrue(unknownRecipe.errorStrings().stream().anyMatch(text -> text.contains("recipeId:unknown_recipe")));

		SpellArchitectExpander.ExpansionResult unknownKnob = SpellArchitectExpander.expand(
				new SpellArchitectIntent("flick", Map.of("bogus", 1), "", List.of(), List.of()), snapshot);
		assertFalse(unknownKnob.success());
		assertTrue(unknownKnob.errorStrings().stream().anyMatch(text -> text.contains("bogus:unknown_knob")));

		SpellArchitectExpander.ExpansionResult outOfRange = SpellArchitectExpander.expand(
				new SpellArchitectIntent("flick", Map.of("radius", 99.0), "", List.of(), List.of()), snapshot);
		assertFalse(outOfRange.success());
		assertTrue(outOfRange.errorStrings().stream().anyMatch(text -> text.contains("radius:out_of_range")));

		SpellArchitectExpander.ExpansionResult wrongType = SpellArchitectExpander.expand(
				new SpellArchitectIntent("flick", Map.of("seek", "yes"), "", List.of(), List.of()), snapshot);
		assertFalse(wrongType.success());
		assertTrue(wrongType.errorStrings().stream().anyMatch(text -> text.contains("seek:invalid_type")));

		SpellArchitectExpander.ExpansionResult tierError = SpellArchitectExpander.expand(
				new SpellArchitectIntent("meteor_storm", Map.of(), "", List.of(), List.of()), snapshot);
		assertFalse(tierError.success());
		assertTrue(tierError.errorStrings().stream().anyMatch(text -> text.contains("preview:masters_required")),
				tierError.errorStrings().toString());
		assertTrue(tierError.limitSummary().contains("requiredTier=masters"), tierError.limitSummary());
		assertTrue(tierError.limitSummary().contains("complexity="));
	}

	@Test
	void invalidNameUsesFallbackAndShowsExistingNameValidationAsUsual() {
		SpellArchitectPlayerSnapshot snapshot = snapshot(WandTier.ADEPT, allWords(), Set.of("Flick Projectile"));
		SpellArchitectExpander.ExpansionResult expansion = SpellArchitectExpander.expand(
				new SpellArchitectIntent("flick", Map.of("effect", "voicesorcery:ember"), "", List.of(), List.of()),
				snapshot);
		assertTrue(expansion.success(), expansion.errorStrings().toString());
		assertEquals("Flick Projectile", expansion.name());
		assertEquals("name_taken", expansion.preview().nameError());
		assertFalse(expansion.preview().canInscribe());

		SpellArchitectExpander.ExpansionResult tooLong = SpellArchitectExpander.expand(
				new SpellArchitectIntent("flick", Map.of("effect", "voicesorcery:ember"),
						"x".repeat(80), List.of("  ", "note", "a".repeat(300)), List.of()),
				snapshot);
		assertTrue(tooLong.success(), tooLong.errorStrings().toString());
		assertEquals("Flick Projectile", tooLong.name());
	}
}

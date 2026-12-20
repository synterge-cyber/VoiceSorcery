package dev.voicesorcery.spellcraft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.word.WordRegistry;

class NuclearEmberAuthoringTest {
	private static SpellArchitectPlayerSnapshot snapshot(WandTier tier, ServerConfig config) {
		ProficiencyProfile profile = ProficiencyService.profile(tier, 8, 4, config);
		return new SpellArchitectPlayerSnapshot(tier, WordRegistry.allIds(), Set.of(), profile, config,
				true, false, true, 99, 999, 20.0, 20.0, Set.of());
	}

	@Test
	void nuclearEmberRecipeIntentSurvivesValidationAndPreviewUnchanged() {
		ServerConfig config = new ServerConfig();
		String response = "{\"candidates\":[{\"recipeId\":\"flick\",\"name\":\"Nuclear Ember\","
				+ "\"knobs\":{\"effect\":\"voicesorcery:ember\",\"radius\":24.0,\"detonate_radius\":20.0},"
				+ "\"assumptions\":[],\"unsupportedRequests\":[]}]}";
		SpellArchitectIntent.ParseResult parsed = SpellArchitectIntent.parseResponse(response, 2);
		assertTrue(parsed.success(), parsed.errorSummary());
		SpellArchitectIntent intent = parsed.candidates().get(0);
		assertEquals(24.0, intent.knobs().get("radius"));
		assertEquals(20.0, intent.knobs().get("detonate_radius"));
		SpellArchitectExpander.ExpansionResult expansion = SpellArchitectExpander.expand(intent,
				snapshot(WandTier.ADEPT, config));
		assertTrue(expansion.success(), expansion.errorStrings().toString());
		assertTrue(expansion.preview().previewAvailable());
		assertTrue(expansion.preview().canInscribe());
		assertTrue(expansion.preview().effectSummary().contains("radius 24 blocks"),
				expansion.preview().effectSummary());
		assertTrue(expansion.preview().effectSummary().contains("Impact burst: 20 blocks"),
				expansion.preview().effectSummary());
		assertTrue(expansion.preview().effectSummary().contains("cast cost: aether"));
		boolean foundRadius = expansion.program().nodes().stream()
				.filter(ShapeNode.class::isInstance).map(ShapeNode.class::cast)
				.anyMatch(shape -> Math.abs(shape.radius() - 24.0) < 1.0E-9);
		boolean foundBurst = expansion.program().nodes().stream()
				.filter(EmitterNode.class::isInstance).map(EmitterNode.class::cast)
				.anyMatch(emitter -> Math.abs(emitter.detonateRadius() - 20.0) < 1.0E-9);
		assertTrue(foundRadius, "radius 24 survives validation unchanged");
		assertTrue(foundBurst, "detonateRadius 20 survives validation unchanged");
	}

	@Test
	void directVs2DocumentProposalIsValidatedAndEditableBeforeInscribing() {
		ServerConfig config = new ServerConfig();
		SpellProgram proposal = SpellProgramBuilder.program()
				.entryEmitter(SpellProgramBuilder.Kind.PROJECTILE)
				.shape(new ShapeNode("shape", ShapeKind.SPHERE, 22.0, 0.0, 0.0, 0.0, 0.0, "aim"))
				.withParam("projectile", "detonateRadius", 18.0)
				.effect(WordRegistry.EMBER)
				.build();
		String canonical = SpellProgramCodec.encodeCanonical(proposal);
		String response = "{\"candidates\":[{\"name\":\"Nuclear Ember\",\"documentJson\":"
				+ new com.google.gson.Gson().toJson(canonical)
				+ ",\"assumptions\":[],\"unsupportedRequests\":[]}]}";
		SpellArchitectIntent.ParseResult parsed = SpellArchitectIntent.parseResponse(response, 2);
		assertTrue(parsed.success(), parsed.errorSummary());
		SpellArchitectExpander.ExpansionResult expansion = SpellArchitectExpander.expandDocument(
				parsed.candidates().get(0), snapshot(WandTier.MASTERS, config));
		assertTrue(expansion.success(), expansion.errorStrings().toString());
		assertTrue(expansion.preview().previewAvailable());
		assertTrue(expansion.preview().canInscribe());
		assertTrue(expansion.preview().effectSummary().contains("radius 22 blocks"),
				expansion.preview().effectSummary());
		assertTrue(expansion.preview().effectSummary().contains("Impact burst: 18 blocks"));
		assertEquals(canonical, expansion.preview().canonicalDocumentJson());
	}

	@Test
	void aboveTechnicalLimitProposalReportsNamedErrorInsteadOfSilentlyDownsizing() {
		ServerConfig config = new ServerConfig();
		SpellArchitectExpander.ExpansionResult recipe = SpellArchitectExpander.expand(
				new SpellArchitectIntent("flick", Map.of("radius", 100.0), "", List.of(), List.of()),
				snapshot(WandTier.MASTERS, config));
		assertFalse(recipe.success());
		assertTrue(recipe.errorStrings().stream().anyMatch(text -> text.contains("radius:out_of_range")),
				recipe.errorStrings().toString());

		SpellProgram oversized = SpellProgramBuilder.program()
				.entryEmitter(SpellProgramBuilder.Kind.PROJECTILE)
				.shape(new ShapeNode("shape", ShapeKind.SPHERE, 100.0, 0.0, 0.0, 0.0, 0.0, "aim"))
				.effect(WordRegistry.EMBER)
				.build();
		String response = "{\"candidates\":[{\"documentJson\":"
				+ new com.google.gson.Gson().toJson(SpellProgramCodec.encodeCanonical(oversized))
				+ "}]}";
		SpellArchitectIntent.ParseResult parsed = SpellArchitectIntent.parseResponse(response, 1);
		assertTrue(parsed.success(), parsed.errorSummary());
		SpellArchitectExpander.ExpansionResult direct = SpellArchitectExpander.expandDocument(
				parsed.candidates().get(0), snapshot(WandTier.MASTERS, config));
		assertFalse(direct.success());
		assertTrue(direct.errorStrings().stream().anyMatch(text -> text.contains("parameter_out_of_range")),
				direct.errorStrings().toString());
	}
}

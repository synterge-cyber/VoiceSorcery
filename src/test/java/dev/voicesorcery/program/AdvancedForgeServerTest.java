package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.AdvancedForgeConfirmC2S;
import dev.voicesorcery.network.AdvancedForgeDraftC2S;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.table.AdvancedPreviewEvaluator;
import dev.voicesorcery.table.TableRequestHandler;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class AdvancedForgeServerTest {
	@Test
	void rawDraftEncodingKeepsLocalIdsAndValidationReportsStructuredErrors() {
		SpellProgram orphanGraph = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE).effect(WordRegistry.SHOCK).build();
		String raw = SpellProgramCodec.encodeRaw(orphanGraph);
		assertTrue(raw.contains("\"entry\":\"beam\""));
		assertEquals(SpellProgramCodec.encodeCanonical(orphanGraph), SpellProgramCodec.encodeCanonical(
				ProgramCanonicalizer.canonicalize(SpellProgramCodec.decode(raw))));

		SpellProgram unknownWord = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
				.effect(Identifier.parse("voicesorcery:unknown_word_for_test")).build();
		ServerConfig config = new ServerConfig();
		ProficiencyProfile masters = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
		ProgramValidator.Result unknown = ProgramValidator.validate(unknownWord,
				new ProgramValidator.ValidationContext(config).withBudget(masters, WordRegistry.allIds()));
		assertFalse(unknown.valid());
		assertTrue(unknown.has(ProgramError.UNKNOWN_WORD), unknown.errorCodes().toString());

		SpellProgram ownedButUnknown = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE).effect(WordRegistry.SHOCK).build();
		ProgramValidator.Result ownership = ProgramValidator.validate(ownedButUnknown,
				new ProgramValidator.ValidationContext(config).withBudget(masters,
						Set.of(WordRegistry.FLICK, WordRegistry.EMBER)));
		assertFalse(ownership.valid());
		assertTrue(ownership.has(ProgramError.WORD_NOT_KNOWN), ownership.errorCodes().toString());
	}

	@Test
	void shareCodeBoundsAndServerPreconditionsFailClosed() {
		SpellProgram program = SpellcraftTemplates.find("charged_beam").build();
		String code = SpellShareCode.encode(program);
		assertEquals(SpellProgramCodec.encodeCanonical(program),
				SpellProgramCodec.encodeCanonical(SpellShareCode.decode(code)));
		assertTrue(ProgressionService.safeShareCode(program).equals(code));
		assertFalse(SpellShareCode.looksLikeShareCode(phaseCode()));
		assertTrue(SpellShareCode.looksLikeShareCode(code));
		AdvancedForgePreviewS2C nullPlayer = TableRequestHandler.handleAdvancedForgeDraft(null,
				new AdvancedForgeDraftC2S(7, "Name", code));
		assertFalse(nullPlayer.previewAvailable());
		assertEquals(7, nullPlayer.requestId());
		assertNull(TableRequestHandler.handleAdvancedForgeConfirm(null,
				new AdvancedForgeConfirmC2S(7, "Name", SpellProgramCodec.encodeCanonical(program), "sig")));
		var noPlayer = ProgressionService.inscribeProgram(null, "Name",
				SpellProgramCodec.encodeCanonical(program), "sig");
		assertFalse(noPlayer.success());
		assertEquals("player_required", noPlayer.reason());
		AdvancedForgePreviewS2C invalid = AdvancedForgePreviewS2C.invalid(3, "invalid_program", "bad");
		assertNotNull(invalid.errors());
		assertFalse(invalid.previewAvailable());
	}

	@Test
	void adeptMastersTemplateReportsMastersRequirementAndMissingWords() {
		SpellProgram meteor = SpellcraftTemplates.find("meteor_storm").build();
		String document = SpellProgramCodec.encodeCanonical(meteor);
		Set<Identifier> starterKnown = Set.of(WordRegistry.FLICK, WordRegistry.EMBER, WordRegistry.GALE);

		AdvancedForgePreviewS2C preview = evaluate(document, WandTier.ADEPT, starterKnown);
		assertEquals(WandTier.MASTERS.id(), preview.requiredTier());
		assertEquals(WandTier.ADEPT.id(), preview.heldTier());
		assertTrue(preview.tierOk());
		assertEquals("voicesorcery.table.reason.masters_required",
				preview.errors().stream()
						.filter(error -> error.code().equals("masters_required"))
						.findFirst()
						.map(AdvancedForgePreviewS2C.PreviewError::translationKey)
						.orElse(""));
		assertTrue(preview.errors().stream().anyMatch(error -> error.code().equals("masters_required")),
				preview.errors().toString());
		assertTrue(preview.errors().stream().noneMatch(error -> error.code().equals("adept_required")),
				"Adept holding an Adept's Wand must not receive the contradictory Adept message: "
						+ preview.errors());
		assertFalse(preview.canInscribe());
		assertEquals(List.of("voicesorcery:skyfall", "voicesorcery:zone"), preview.missingWords());

		AdvancedForgePreviewS2C researched = evaluate(document, WandTier.ADEPT,
				Set.of(WordRegistry.FLICK, WordRegistry.EMBER, WordRegistry.GALE,
						WordRegistry.SKYFALL, WordRegistry.ZONE));
		assertTrue(researched.missingWords().isEmpty());
		assertTrue(researched.errors().stream().noneMatch(error -> error.code().equals("word_not_known")),
				researched.errors().toString());
		assertTrue(researched.ownershipOk());
	}

	@Test
	void tierRequirementMatrixMatchesHeldWandAndTemplateEligibility() {
		Set<Identifier> allKnown = WordRegistry.allIds();
		SpellProgram beam = SpellcraftTemplates.find("charged_beam").build();
		String beamDocument = SpellProgramCodec.encodeCanonical(beam);
		AdvancedForgePreviewS2C adeptBeam = evaluate(beamDocument, WandTier.ADEPT, allKnown);
		assertEquals(WandTier.ADEPT.id(), adeptBeam.requiredTier());
		assertEquals(WandTier.ADEPT.id(), adeptBeam.heldTier());
		assertTrue(adeptBeam.tierOk());
		assertTrue(adeptBeam.errors().stream().noneMatch(error -> error.code().equals("masters_required")
				|| error.code().equals("adept_required")), adeptBeam.errors().toString());
		assertTrue(adeptBeam.previewAvailable());
		assertTrue(adeptBeam.canInscribe());

		AdvancedForgePreviewS2C apprenticeBeam = evaluate(beamDocument, WandTier.APPRENTICE, allKnown);
		assertFalse(apprenticeBeam.tierOk());
		assertEquals(WandTier.APPRENTICE.id(), apprenticeBeam.heldTier());
		assertTrue(apprenticeBeam.errors().stream().anyMatch(error -> error.code().equals("adept_required")
				&& error.translationKey().equals("voicesorcery.table.reason.adept_required")),
				apprenticeBeam.errors().toString());
		assertTrue(apprenticeBeam.errors().stream().noneMatch(error -> error.code().equals("masters_required")));
		assertFalse(apprenticeBeam.canInscribe());

		SpellProgram meteor = SpellcraftTemplates.find("meteor_storm").build();
		String meteorDocument = SpellProgramCodec.encodeCanonical(meteor);
		AdvancedForgePreviewS2C mastersMeteor = evaluate(meteorDocument, WandTier.MASTERS, allKnown);
		assertEquals(WandTier.MASTERS.id(), mastersMeteor.requiredTier());
		assertEquals(WandTier.MASTERS.id(), mastersMeteor.heldTier());
		assertTrue(mastersMeteor.tierOk());
		assertTrue(mastersMeteor.missingWords().isEmpty());
		assertTrue(mastersMeteor.errors().stream().noneMatch(error -> error.code().equals("masters_required")
				|| error.code().equals("adept_required")), mastersMeteor.errors().toString());
		assertTrue(mastersMeteor.previewAvailable(), mastersMeteor.errors().toString());
		assertTrue(mastersMeteor.canInscribe());
	}

	private static AdvancedForgePreviewS2C evaluate(String document, WandTier tier, Set<Identifier> knownWords) {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile profile = ProficiencyService.profile(tier, 8, 4, config);
		return AdvancedPreviewEvaluator.evaluate(new AdvancedPreviewEvaluator.Input(
				21, document, tier, knownWords, Set.of(), profile, config,
				true, false, true, "", 99, 999, 20.0, 20.0));
	}

	private static String phaseCode() {
		return "VS1-invalid";
	}
}

package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

	private static String phaseCode() {
		return "VS1-invalid";
	}
}

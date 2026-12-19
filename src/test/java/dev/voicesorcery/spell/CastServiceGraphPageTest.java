package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class CastServiceGraphPageTest {
	@Test
	void castModeAndGraphPagesSeparateLegacyFromPlayerRules() {
		assertEquals(CastMode.NORMAL, CastMode.fromNullable(null));
		assertEquals(CastMode.SHOUT, CastMode.fromNullable(CastMode.SHOUT));
		assertNotEquals(CastMode.NORMAL, CastMode.SHOUT);
		SpellProgram program = SpellProgramBuilder.program().entryEmitter(Kind.BEAM)
				.shape(ShapeKind.LINE).effect(WordRegistry.SHOCK).build();
		UUID oldId = UUID.fromString("00000000-0000-4000-8000-00000000aa01");
		UUID newId = UUID.fromString("00000000-0000-4000-8000-00000000aa02");
		GrimoirePage oldDebug = GrimoirePage.createDocument(oldId, program, "Old Debug",
				TrialService.selectTrials(oldId, program), null, 1L);
		GrimoirePage playerPage = GrimoirePage.createDocument(newId, program, "Player Graph",
				TrialService.selectTrials(newId, program), null, 1L, 1);
		assertFalse(oldDebug.isPlayerGraph());
		assertTrue(playerPage.isPlayerGraph());
		PlayerProgress progress = new PlayerProgress();
		progress.addPage(oldDebug);
		progress.addPage(playerPage);
		progress.addAttuned(oldId);
		progress.addAttuned(newId);
		assertEquals(oldDebug, progress.resolveCastablePage(oldId));
		assertEquals(playerPage, progress.resolveCastablePage(newId));
		assertEquals(3, playerPage.trials().size());
	}

	@Test
	void resolvedShoutChangesGeometryCostNotSignatureOrGraphBytes() {
		ServerConfig config = new ServerConfig();
		SpellProgram program = SpellcraftTemplates.find("tempest_cone").build();
		CompiledSpell compiled = SpellCompiler.compile(program,
				new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
		ShoutRules.Resolution resolution = ShoutRules.resolve(compiled, config, WandTier.ADEPT);
		assertTrue(resolution.profile().supported());
		assertFalse(resolution.resolved() == null);
		assertEquals(compiled.sourceSignature(), resolution.resolved().sourceSignature());
		assertEquals(compiled.canonicalDocumentJson(), resolution.resolved().canonicalDocumentJson());
		assertEquals(SpellSignature.of(program), resolution.resolved().sourceSignature());
		assertTrue(resolution.profile().shoutAetherCost() >= resolution.profile().baseAetherCost());
		assertEquals(resolution.profile().normalExpectedDamage(),
				resolution.profile().shoutExpectedDamage(), 1.0E-9);
		assertEquals(SpellProgramCodec.encodeCanonical(program), program.canonicalJson());
		assertFalse(spellProgramHasShoutFields(program));
	}

	private static boolean spellProgramHasShoutFields(SpellProgram program) {
		return SpellProgramCodec.encodeCanonical(program).toLowerCase(java.util.Locale.ROOT).contains("shout");
	}
}

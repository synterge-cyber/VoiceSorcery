package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.debug.ProgramFixtures;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

class ProgramCompositionMatrixTest {
	@Test
	void allValidFixturesValidateAndCompile() {
		for (ProgramFixtures.Fixture fixture : ProgramFixtures.all()) {
			var result = SpellCompiler.compile(fixture.document(), CompileContext.defaults());
			assertTrue(result.success(), fixture.name() + " -> " + result.errors());
			assertFalse(result.orThrow().inspectionLines().isEmpty());
		}
		for (ProgramFixtures.Fixture fixture : ProgramFixtures.allInvalid()) {
			var result = SpellCompiler.compile(fixture.document(), CompileContext.defaults());
			assertFalse(result.success(), fixture.name() + " should be rejected");
			assertFalse(result.errors().isEmpty());
		}
	}

	@Test
	void categoryMatrixConstructsProgramsProgrammatically() {
		List<SpellProgram> programs = List.of(
				SpellProgramBuilder.program().entryEmitter(Kind.PROJECTILE).shape(ShapeKind.POINT)
						.effect(WordRegistry.EMBER).build(),
				SpellProgramBuilder.program().entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
						.effect(WordRegistry.SHOCK, MutationRegistry.OVERLOAD).build(),
				SpellProgramBuilder.program().entryEmitter(Kind.CONE).shape(ShapeKind.CONE)
						.effect(WordRegistry.RIME, MutationRegistry.DEEP_CHILL).build(),
				SpellProgramBuilder.program().entryEmitter(Kind.SKYFALL).shape(ShapeKind.SPHERE)
						.effect(WordRegistry.REND, MutationRegistry.SUNDER).build(),
				SpellProgramBuilder.program().entryEmitter(Kind.ZONE).shape(ShapeKind.ZONE)
						.select("zone").timing(Timing.persist(40, 10)).select("zone")
						.trigger(TriggerKind.ON_ENTER, 3).effect(WordRegistry.GALE).build(),
				SpellProgramBuilder.program().entryTiming(Timing.persist(40, 10))
						.trigger(TriggerKind.ON_DAMAGE_TAKEN, 1, 40, 4.0)
						.effect(WordRegistry.EMBER).cost(Cost.healthToll(1.0)).build(),
				SpellProgramBuilder.program().entryEmitter(Kind.BEAM).timing(Timing.charge(5))
						.timing(Timing.delay(5)).effect(WordRegistry.EMBER)
						.cost(Cost.aether(2)).cost(Cost.cooldown(5)).cost(Cost.chargeTime(5)).build(),
				SpellProgramBuilder.program().entryEmitter(Kind.TELEPORT).shape(ShapeKind.SELF)
						.timing(Timing.delay(1)).effect(WordRegistry.GALE, MutationRegistry.UPDRAFT).build());
		for (SpellProgram program : programs) {
			var result = SpellCompiler.compile(program, CompileContext.defaults());
			assertTrue(result.success(), result.errors().toString());
		}
	}

	@Test
	void swappingEffectsAndParamsChangesSignatureAndCompiledOps() {
		SpellProgram base = SpellProgramBuilder.program().entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
				.effect(WordRegistry.EMBER).build();
		SpellProgram gale = SpellProgramBuilder.program().entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
				.effect(WordRegistry.GALE).build();
		SpellProgram changedParam = SpellProgramBuilder.from(base).withParam("beam", "maxTargets", 3).build();
		assertNotEquals(base.canonicalJson(), gale.canonicalJson());
		assertNotEquals(base.canonicalJson(), changedParam.canonicalJson());
		assertNotEquals(SpellSignature.of(base), SpellSignature.of(gale));
		assertNotEquals(SpellSignature.of(base), SpellSignature.of(changedParam));
	}

	@Test
	void builderMutatorsReplaceNodesAndEffects() {
		SpellProgram base = SpellProgramBuilder.program().entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
				.effect(WordRegistry.EMBER).build();
		SpellProgram replacedEffect = SpellProgramBuilder.from(base)
				.withEffect("effect", WordRegistry.SHOCK, MutationRegistry.OVERLOAD)
				.withParam("shape", "width", 1.2)
				.build();
		assertTrue(SpellCompiler.compile(replacedEffect, CompileContext.defaults()).success());
		assertTrue(replacedEffect.canonicalJson().contains("voicesorcery:shock"));
		assertEquals(base.canonicalJson(), SpellProgramBuilder.from(base).build().canonicalJson());
	}
}

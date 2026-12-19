package dev.voicesorcery.spell.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.word.WordRegistry;

class ProgramTollTest {
	@Test
	void tollIsSeparateFromAetherAndPreviewedExactly() {
		ServerConfig config = new ServerConfig();
		CompiledSpell compiled = SpellCompiler.compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).effect(WordRegistry.EMBER)
				.cost(Cost.aether(3)).cost(Cost.healthToll(3.0)).build(),
				new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
		CostPlan plan = compiled.costPlan();
		// BEAM3 + EMBER2 + toll surcharge ceil(3/2)=2 = 7 weight
		assertEquals(7, plan.weight());
		assertEquals(7 * 5 + 3, plan.aetherCost());
		assertEquals(3.0, plan.healthToll());
		assertTrue(plan.hasHealthToll());
	}

	@Test
	void validatorRejectsTollAboveLimitOrBelowHealthFloor() {
		var program = (dev.voicesorcery.program.SpellProgram) SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).effect(WordRegistry.EMBER).cost(Cost.healthToll(4.0)).build();
		ServerConfig config = new ServerConfig();
		var ok = ProgramValidator.validate(program, new ProgramValidator.ValidationContext(
				BalanceDefaults.defaults(), config, 20.0, 10.0));
		assertTrue(ok.valid(), ok.errors().toString());
		var low = ProgramValidator.validate(program, new ProgramValidator.ValidationContext(
				BalanceDefaults.defaults(), config, 20.0, 4.5));
		assertFalse(low.valid());
		assertTrue(low.has(ProgramError.TOLL_EXCEEDS_HEALTH_FLOOR));
		var tooMuch = SpellProgramBuilder.program().entryEmitter(Kind.BEAM).effect(WordRegistry.EMBER)
				.cost(Cost.healthToll(11.0)).build();
		var limit = ProgramValidator.validate((dev.voicesorcery.program.SpellProgram) tooMuch,
				new ProgramValidator.ValidationContext(BalanceDefaults.defaults(), config));
		assertFalse(limit.valid());
		assertTrue(limit.has(ProgramError.TOLL_LIMIT_EXCEEDED));
	}
}

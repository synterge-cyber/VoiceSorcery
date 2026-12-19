package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.BudgetUsage;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.ProficiencyRules;
import dev.voicesorcery.program.compile.ProgramCostRules;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.word.WordRegistry;

class ProficiencyRulesTest {
	private static SpellProgram beamEmber() {
		return SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.shape(ShapeKind.LINE)
				.effect(WordRegistry.EMBER)
				.build();
	}

	@Test
	void complexityAndPowerAreDeterministicAndPinned() {
		ServerConfig config = new ServerConfig();
		SpellProgram program = beamEmber();
		CostPlan costPlan = ProgramCostRules.plan(program.nodes(), config.toBalanceDefaults(), config);
		ProficiencyProfile profile = ProficiencyService.profile(WandTier.ADEPT, 0, 0, config);
		BudgetUsage usage = ProficiencyRules.compute(program, costPlan, config, profile);
		assertEquals(usage, ProficiencyRules.compute(program, costPlan, config, profile));
		assertEquals(9, usage.complexityUsed());
		assertEquals(20, usage.complexityLimit());
		assertEquals(6, usage.powerUsed());
		assertEquals(16, usage.basePowerLimit());
		assertEquals(16, usage.powerLimit());
		assertTrue(usage.withinComplexity());
		assertTrue(usage.withinPower());
		assertEquals(0, usage.chargeAllowance());
		assertEquals(0, usage.tollAllowance());
	}

	@Test
	void chargeAndTollAddBoundedPowerAllowances() {
		ServerConfig config = new ServerConfig();
		SpellProgram program = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.timing(Timing.charge(20))
				.effect(WordRegistry.EMBER)
				.cost(Cost.healthToll(2.0))
				.build();
		CostPlan costPlan = ProgramCostRules.plan(program.nodes(), config.toBalanceDefaults(), config);
		ProficiencyProfile profile = new ProficiencyProfile(WandTier.APPRENTICE, 0, 0, 100, 2);
		BudgetUsage usage = ProficiencyRules.compute(program, costPlan, config, profile);
		assertEquals(5, usage.chargeAllowance());
		assertEquals(6, usage.tollAllowance());
		assertEquals(2 + 5 + 6, usage.powerLimit());
		assertEquals(5, usage.powerUsed());
		assertTrue(usage.withinPower());
	}

	@Test
	void validatorEmitsOwnershipAndBudgetErrorsWithoutRepair() {
		ServerConfig config = new ServerConfig();
		SpellProgram program = beamEmber();
		ProficiencyProfile tiny = new ProficiencyProfile(WandTier.APPRENTICE, 0, 0, 1, 0);
		ProgramValidator.Result budget = ProgramValidator.validate(program,
				new ProgramValidator.ValidationContext(config).withBudget(tiny, null));
		assertFalse(budget.valid());
		assertTrue(budget.has(ProgramError.COMPLEXITY_BUDGET_EXCEEDED), budget.errorCodes().toString());
		assertTrue(budget.has(ProgramError.POWER_BUDGET_EXCEEDED), budget.errorCodes().toString());

		ProgramValidator.Result ownership = ProgramValidator.validate(program,
				new ProgramValidator.ValidationContext(config).withBudget(
						ProficiencyService.profile(WandTier.ADEPT, 0, 0, config),
						Set.of(WordRegistry.FLICK)));
		assertFalse(ownership.valid());
		assertTrue(ownership.has(ProgramError.WORD_NOT_KNOWN), ownership.errorCodes().toString());
		assertTrue(ownership.errors().stream().anyMatch(error -> error.detail().contains("beam")));
	}

	@Test
	void adeptLegalAndMastersRequiredReferenceProof() {
		ServerConfig config = new ServerConfig();
		SpellProgram chargedBeam = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.shape(ShapeKind.LINE)
				.timing(Timing.charge(20))
				.effect(WordRegistry.SHOCK)
				.build();
		ProficiencyProfile adeptMax = ProficiencyService.profile(WandTier.ADEPT, 8, 4, config);
		CostPlan chargePlan = ProgramCostRules.plan(chargedBeam.nodes(), config.toBalanceDefaults(), config);
		BudgetUsage adeptUsage = ProficiencyRules.compute(chargedBeam, chargePlan, config, adeptMax);
		assertTrue(adeptUsage.withinBudget(), adeptUsage.toString());
		ProgramValidator.Result adeptValidation = ProgramValidator.validate(chargedBeam,
				new ProgramValidator.ValidationContext(config).withBudget(
						adeptMax, WordRegistry.allIds()));
		assertTrue(adeptValidation.valid(), adeptValidation.errors().toString());

		SpellProgram mastersRequired = SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE)
				.node(new ShapeNode("shape", ShapeKind.SPHERE, 2.0, 0.0, 0.0, 0.0, 0.0, "aim"))
				.node(new TimingNode("persist", TimingKind.PERSIST, 0, 200, 100, 1))
				.node(new TriggerNode("tick", TriggerKind.EACH_TICK, 1, 0, 0.0))
				.node(new EffectNode("quake", WordRegistry.QUAKE, null, 1.0, true))
				.node(new EffectNode("ember", WordRegistry.EMBER, null, 1.0, false))
				.node(new EffectNode("shock", WordRegistry.SHOCK, null, 1.0, false))
				.node(new EffectNode("rend", WordRegistry.REND, null, 1.0, false))
				.edge("zone", ProgramPort.SHAPE, "shape")
				.edge("zone", ProgramPort.TIMING, "persist")
				.edge("zone", ProgramPort.TRIGGER, "tick")
				.edge("tick", ProgramPort.ACTION, "quake")
				.edge("quake", ProgramPort.ACTION, "ember")
				.edge("ember", ProgramPort.ACTION, "shock")
				.edge("shock", ProgramPort.ACTION, "rend")
				.build();
		CostPlan mastersPlan = ProgramCostRules.plan(mastersRequired.nodes(), config.toBalanceDefaults(), config);
		BudgetUsage adeptOfMasters = ProficiencyRules.compute(mastersRequired, mastersPlan, config, adeptMax);
		assertFalse(adeptOfMasters.withinBudget(), "Master's proof must exceed max Adept budgets: " + adeptOfMasters);
		ProgramValidator.Result mastersValidation = ProgramValidator.validate(mastersRequired,
				new ProgramValidator.ValidationContext(config).withBudget(adeptMax, WordRegistry.allIds()));
		assertTrue(mastersValidation.has(ProgramError.COMPLEXITY_BUDGET_EXCEEDED)
						|| mastersValidation.has(ProgramError.POWER_BUDGET_EXCEEDED),
				mastersValidation.errorCodes().toString());
		ProficiencyProfile mastersMax = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
		BudgetUsage mastersUsage = ProficiencyRules.compute(mastersRequired, mastersPlan, config, mastersMax);
		assertTrue(mastersUsage.withinBudget(), "Master's proof must fit max Master's budget: " + mastersUsage);
		ProgramValidator.Result validMasters = ProgramValidator.validate(mastersRequired,
				new ProgramValidator.ValidationContext(config).withBudget(mastersMax, WordRegistry.allIds()));
		assertTrue(validMasters.valid(), validMasters.errors().toString());
	}
}

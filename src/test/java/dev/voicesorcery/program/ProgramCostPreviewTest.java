package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.word.WordRegistry;

class ProgramCostPreviewTest {
	private final ServerConfig config = new ServerConfig();

	private CompiledSpell compile(SpellDocument document) {
		return SpellCompiler.compile(document, new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
	}

	@Test
	void schema2WeightAetherChannelCooldownFormulaIsPinned() {
		SpellDocument flickEmber = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE).shape(ShapeKind.POINT).effect(WordRegistry.EMBER).build();
		CostPlan plan = compile(flickEmber).costPlan();
		// PROJECTILE 1 + POINT 0 + EMBER 2 = 3
		assertEquals(3, plan.weight());
		assertEquals(15, plan.aetherCost());
		assertEquals(19, plan.channelTicks());
		assertEquals(35, plan.cooldownTicks());
		assertEquals(0.0, plan.healthToll());

		SpellDocument zone = SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE).shape(ShapeKind.SPHERE)
				.timing(Timing.persist(40, 10))
				.select("zone").trigger(TriggerKind.ON_ENTER, 3)
				.effect(WordRegistry.EMBER)
				.cost(Cost.aether(4)).cost(Cost.cooldown(7))
				.build();
		CostPlan zonePlan = compile(zone).costPlan();
		// ZONE 3 + SPHERE 2 + PERSIST (2 + ceil(40/20)=2) + trigger 1 + EMBER 2 = 12
		assertEquals(12, zonePlan.weight());
		assertEquals(12 * 5 + 4, zonePlan.aetherCost());
		assertEquals(10 + 3 * 12, zonePlan.channelTicks());
		assertEquals(0 + 5 * 12 + 7, zonePlan.cooldownTicks());
	}

	@Test
	void explicitChargeTimeTollAndPreviewBudgetAreShown() {
		SpellDocument document = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.timing(Timing.repeat(3, 20))
				.effect(WordRegistry.SHOCK)
				.cost(Cost.chargeTime(15))
				.cost(Cost.healthToll(2.0))
				.build();
		CompiledSpell compiled = compile(document);
		CostPlan plan = compiled.costPlan();
		// BEAM 3 + REPEAT (1+ceil(2*20/20)=3) + SHOCK 3 + toll surcharge ceil(2/2)=1 = 10
		assertEquals(10, plan.weight());
		assertEquals(10 * 5, plan.aetherCost());
		assertEquals(10 + 3 * 10 + 15, plan.channelTicks());
		assertEquals(30 + 5 * 10, plan.cooldownTicks());
		assertEquals(2.0, plan.healthToll());
		ProgramPreview preview = ProgramPreview.compute(compiled, config, WandTier.APPRENTICE);
		assertEquals(2.0, preview.healthToll());
		assertEquals(3, preview.maxRepeatCount());
		assertEquals(3, preview.scheduledTaskEstimate());
		assertEquals(compiled.nodeCount(), preview.nodeCount());
		assertEquals(compiled.opCount(), preview.opCount());
		assertTrue(preview.withinBudget());
		assertTrue(preview.budgetUsage().containsKey("healthToll"));
		assertEquals(3, PreviewMetrics.compute(compiled, config, WandTier.APPRENTICE).maxTargets());
		assertEquals(0, SpellPower.of(compiled, WandTier.ADEPT, config.toBalanceDefaults()).focusPoints());
		CostModel.Preview costPreview = new CostModel(config.toBalanceDefaults()).preview(compiled);
		assertEquals(plan.weight(), costPreview.weight());
		assertTrue(costPreview.effectSummary().contains("Graph"));
	}

	@Test
	void legacyCompiledOverloadsMatchPinnedValues() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				java.util.List.of(), 1, 0);
		CompiledSpell compiled = compile(fireDart);
		CostModel.Preview oldPreview = new CostModel().preview(fireDart);
		CostModel.Preview compiledPreview = new CostModel().preview(compiled);
		assertEquals(oldPreview, compiledPreview);
		assertEquals(4, compiledPreview.weight());
		assertEquals(20, compiledPreview.aetherCost());
		assertEquals(22, compiledPreview.channelTicks());
		assertEquals(40, compiledPreview.cooldownTicks());
		assertEquals(PreviewMetrics.compute(fireDart, config, WandTier.ADEPT),
				PreviewMetrics.compute(compiled, config, WandTier.ADEPT));
		assertEquals(SpellPower.of(fireDart, WandTier.ADEPT, config.toBalanceDefaults()),
				SpellPower.of(compiled, WandTier.ADEPT, config.toBalanceDefaults()));
		assertFalse(compiled.isLegacyBlueprint() == false);
	}
}

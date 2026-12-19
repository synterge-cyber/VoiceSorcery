package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.BudgetUsage;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.word.WordRegistry;

class SyntheticNonReferenceGraphTest {
	private static List<SpellProgram> syntheticPrograms() {
		SpellProgram coneRepeatToll = SpellProgramBuilder.program()
				.entryEmitter(Kind.CONE)
				.shape(ShapeKind.CONE)
				.timing(Timing.repeat(2, 10))
				.effect(WordRegistry.GALE)
				.cost(Cost.healthToll(1.0))
				.build();
		SpellProgram sigilExit = SpellProgramBuilder.program()
				.entryEmitter(Kind.SIGIL)
				.shape(ShapeKind.ZONE)
				.select("sigil")
				.timing(Timing.persist(60, 10))
				.select("sigil")
				.trigger(TriggerKind.ON_EXIT, 2)
				.effect(WordRegistry.VORTEX)
				.build();
		SpellProgram auraChargeDetonate = SpellProgramBuilder.program()
				.entryEmitter(Kind.AURA)
				.withParam("aura", "detonateRadius", 2.0)
				.shape(ShapeKind.SELF)
				.timing(Timing.charge(20))
				.effect(WordRegistry.EMBER)
				.build();
		SpellProgram skyfallRepeatSeek = SpellProgramBuilder.program()
				.entryEmitter(Kind.SKYFALL)
				.shape(ShapeKind.SEEK)
				.timing(Timing.repeat(2, 20))
				.effect(WordRegistry.REND)
				.cost(Cost.aether(2.0))
				.build();
		return List.of(coneRepeatToll, sigilExit, auraChargeDetonate, skyfallRepeatSeek);
	}

	@Test
	void syntheticGraphsValidateCompilePreviewSaveLoadShareAndStayDeterministic() {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile mastersMax = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
		for (SpellProgram program : syntheticPrograms()) {
			ProgramValidator.ValidationContext context = new ProgramValidator.ValidationContext(config)
					.withBudget(mastersMax, WordRegistry.allIds());
			ProgramValidator.Result validation = ProgramValidator.validate(program, context);
			assertTrue(validation.valid(), program.canonicalJson() + " -> " + validation.errors());
			CompiledSpell compiled = SpellCompiler.compile(program,
					new CompileContext(config.toBalanceDefaults(), config, context)).orThrow();
			CompiledSpell again = SpellCompiler.compile(program,
					new CompileContext(config.toBalanceDefaults(), config, context)).orThrow();
			assertEquals(compiled.canonicalDocumentJson(), again.canonicalDocumentJson());
			assertEquals(compiled.sourceSignature(), again.sourceSignature());
			assertEquals(compiled.inspectionLines(), again.inspectionLines());
			assertTrue(compiled.nodeCount() >= 3);
			CostModel.Preview costPreview = new CostModel(config.toBalanceDefaults()).preview(compiled);
			assertEquals(compiled.costPlan().weight(), costPreview.weight());
			assertEquals(compiled.costPlan().aetherCost(), costPreview.aetherCost());
			assertEquals(compiled.costPlan().channelTicks(), costPreview.channelTicks());
			assertEquals(compiled.costPlan().cooldownTicks(), costPreview.cooldownTicks());
			ProgramPreview preview = ProgramPreview.compute(compiled, config, WandTier.MASTERS, mastersMax);
			assertTrue(preview.withinBudget());
			assertTrue(preview.proficiencyBudget() != null && preview.proficiencyBudget().withinBudget());

			String canonical = SpellProgramCodec.encodeCanonical(program);
			assertEquals(canonical, SpellProgramCodec.encodeCanonical(
					SpellProgramCodec.decode(canonical)));
			assertEquals(canonical, SpellDocumentCodec.encode(
					SpellDocumentCodec.decode(SpellDocumentCodec.encode(program))));
			String code = SpellShareCode.encode(program);
			assertEquals(canonical, SpellProgramCodec.encodeCanonical(SpellShareCode.decode(code)));
			assertEquals(SpellSignature.of(program), SpellSignature.of(SpellShareCode.decode(code)));
		}
	}

	@Test
	void syntheticRenameAndLabelOrderInvarianceHolds() {
		for (SpellProgram program : syntheticPrograms()) {
			SpellProgram renamed = renameProgram(program, "x_");
			assertEquals(SpellProgramCodec.encodeCanonical(program), SpellProgramCodec.encodeCanonical(renamed));
			assertEquals(SpellSignature.of(program), SpellSignature.of(renamed));
			assertNotEquals(SpellProgramCodec.encodeRaw(program), SpellProgramCodec.encodeRaw(renamed));
		}
	}

	@Test
	void syntheticGraphsStillRejectNegativeTopologyAndOverBudget() {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile tiny = new ProficiencyProfile(WandTier.APPRENTICE, 0, 0, 1, 0);
		for (SpellProgram program : syntheticPrograms()) {
			ProgramValidator.Result budget = ProgramValidator.validate(program,
					new ProgramValidator.ValidationContext(config).withBudget(tiny, null));
			assertFalse(budget.valid());
			assertTrue(budget.has(ProgramError.COMPLEXITY_BUDGET_EXCEEDED)
					|| budget.has(ProgramError.POWER_BUDGET_EXCEEDED),
					budget.errorCodes().toString());
		}
		// The synthetic Aura + Charge + Detonate graph only fits at base power 0 because
		// the bounded Charge allowance adds exactly enough (5) to cover power used (5).
		SpellProgram aura = syntheticPrograms().get(2);
		ProficiencyProfile chargeBoundary = new ProficiencyProfile(WandTier.APPRENTICE, 0, 0, 100, 0);
		CostPlan plan = dev.voicesorcery.program.compile.ProgramCostRules.plan(aura.nodes(),
				config.toBalanceDefaults(), config);
		BudgetUsage usage = dev.voicesorcery.program.compile.ProficiencyRules.compute(aura, plan,
				config, chargeBoundary);
		assertEquals(5, usage.chargeAllowance());
		assertEquals(5, usage.powerUsed());
		assertEquals(5, usage.powerLimit());
		assertTrue(usage.withinBudget());
		ProgramValidator.Result result = ProgramValidator.validate(aura,
				new ProgramValidator.ValidationContext(config).withBudget(chargeBoundary, null));
		assertTrue(result.valid(), result.errors().toString());
	}

	private static SpellProgram renameProgram(SpellProgram program, String prefix) {
		List<dev.voicesorcery.program.model.ProgramNode> nodes = new java.util.ArrayList<>();
		for (var node : program.nodes()) {
			nodes.add(dev.voicesorcery.program.model.EmitterNode.class.isInstance(node)
					? ((dev.voicesorcery.program.model.EmitterNode) node).withId(prefix + node.id())
					: rename(node, prefix + node.id()));
		}
		java.util.Collections.reverse(nodes);
		List<dev.voicesorcery.program.model.ProgramEdge> edges = new java.util.ArrayList<>();
		for (var edge : program.edges()) {
			edges.add(new dev.voicesorcery.program.model.ProgramEdge(prefix + edge.from(), edge.port(),
					prefix + edge.to()));
		}
		java.util.Collections.reverse(edges);
		return new SpellProgram(program.schema(), prefix + program.entryId(), nodes, edges);
	}

	private static dev.voicesorcery.program.model.ProgramNode rename(
			dev.voicesorcery.program.model.ProgramNode node, String id) {
		if (node instanceof dev.voicesorcery.program.model.EffectNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.ShapeNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TimingNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TriggerNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.CostNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.EmitterNode n) return n.withId(id);
		throw new IllegalArgumentException();
	}
}

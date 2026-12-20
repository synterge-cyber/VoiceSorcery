package dev.voicesorcery.spell.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.recipe.SpellRecipeSelection;
import dev.voicesorcery.word.WordRegistry;

class ResolvedCastPlanTest {
	private static CompiledSpell compile(SpellProgram program, ServerConfig config) {
		return SpellCompiler.compile(program, new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
	}

	private static SpellProgram flickWith(double radius, double detonate, double potency, int repeat) {
		SpellProgram base = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(ShapeKind.SPHERE)
				.effect(WordRegistry.EMBER)
				.build();
		var emitter = base.nodes().stream()
				.filter(dev.voicesorcery.program.model.EmitterNode.class::isInstance)
				.map(dev.voicesorcery.program.model.EmitterNode.class::cast).findFirst().orElseThrow();
		SpellProgramBuilder builder = SpellProgramBuilder.from(base)
				.withParam(emitter.id(), "detonateRadius", detonate);
		if (repeat > 1) {
			builder.timing(Timing.repeat(repeat, 20));
		}
		SpellProgram adjusted = builder.build();
		var nodes = new java.util.ArrayList<dev.voicesorcery.program.model.ProgramNode>();
		for (var node : adjusted.nodes()) {
			if (node instanceof dev.voicesorcery.program.model.ShapeNode shape) {
				nodes.add(new dev.voicesorcery.program.model.ShapeNode(shape.id(), shape.kind(), radius,
						shape.range(), shape.halfAngleDegrees(), shape.length(), shape.width(),
						shape.directionMode()));
			} else if (node instanceof dev.voicesorcery.program.model.EffectNode effect) {
				nodes.add(new dev.voicesorcery.program.model.EffectNode(effect.id(), effect.effect(),
						effect.mutation(), potency, effect.primary()));
			} else {
				nodes.add(node);
			}
		}
		return new SpellProgram(adjusted.schema(), adjusted.entryId(), nodes, adjusted.edges());
	}

	@Test
	void sizeZeroAuthoredDetonateKeepsNumericBurstInResolvedPlanAndPreview() {
		ServerConfig config = new ServerConfig();
		SpellProgram program = flickWith(0.0, 6.0, 1.0, 1);
		CompiledSpell compiled = compile(program, config);
		ResolvedCastPlan plan = PlanResolver.resolveProgram(compiled, config);
		assertEquals(6.0, plan.effectiveBurstRadius(), 1.0E-9);
		assertTrue(plan.primaryOperation().describeValues().contains("Impact burst: 6 blocks"));
		CostModel.Preview preview = new CostModel(config.toBalanceDefaults()).preview(compiled, config);
		assertTrue(preview.effectSummary().contains("Impact burst: 6 blocks"), preview.effectSummary());
		assertTrue(preview.effectSummary().contains("cost: aether"));
		assertTrue(preview.effectSummary().contains("cooldown"));
	}

	@Test
	void twentyBlockRadiusSurvivesWithoutOldEightBlockCeilingAndAdministratorLimitIsVisible() {
		ServerConfig config = new ServerConfig();
		SpellProgram program = flickWith(20.0, 0.0, 1.0, 1);
		CompiledSpell compiled = compile(program, config);
		ResolvedCastPlan plan = PlanResolver.resolveProgram(compiled, config);
		assertEquals(20.0, plan.primaryOperation().radius(), 1.0E-9);
		assertEquals(20.0, plan.effectiveBurstRadius(), 1.0E-9);
		assertFalse(plan.hasNotes());
		String summary = new CostModel(config.toBalanceDefaults()).preview(compiled, config).effectSummary();
		assertTrue(summary.contains("radius 20 blocks"), summary);

		ServerConfig lowered = new ServerConfig();
		lowered.limits.maxEffectRadius = 10.0;
		CompiledSpell lowCompiled = compile(program, lowered);
		ResolvedCastPlan lowPlan = PlanResolver.resolveProgram(lowCompiled, lowered);
		assertEquals(10.0, lowPlan.effectiveRadius(), 1.0E-9);
		assertTrue(lowPlan.hasNotes());
		EffectiveValueNote note = lowPlan.notes().get(0);
		assertEquals(20.0, note.requested(), 1.0E-9);
		assertEquals(10.0, note.effective(), 1.0E-9);
		String lowSummary = new CostModel(lowered.toBalanceDefaults()).preview(lowCompiled, lowered).effectSummary();
		assertTrue(lowSummary.contains("requested 20, effective 10"), lowSummary);

		// Deprecated balance key does not apply to resolved plans.
		ServerConfig oldKey = new ServerConfig();
		oldKey.spells.maxAreaRadius = 3.0;
		ResolvedCastPlan oldKeyPlan = PlanResolver.resolveProgram(compile(program, oldKey), oldKey);
		assertEquals(20.0, oldKeyPlan.effectiveRadius(), 1.0E-9);
	}

	@Test
	void costIsMonotonicConvexSaturatingAndMatchesCompiledPreview() {
		ServerConfig config = new ServerConfig();
		CompiledSpell base = compile(flickWith(0.0, 0.0, 1.0, 1), config);
		CompiledSpell radius10 = compile(flickWith(10.0, 0.0, 1.0, 1), config);
		CompiledSpell radius20 = compile(flickWith(20.0, 0.0, 1.0, 1), config);
		CompiledSpell potency2 = compile(flickWith(0.0, 0.0, 2.0, 1), config);
		CompiledSpell repeat3 = compile(flickWith(0.0, 0.0, 1.0, 3), config);
		CompiledSpell combined = compile(flickWith(20.0, 0.0, 2.0, 3), config);
		assertTrue(radius20.costPlan().aetherCost() > radius10.costPlan().aetherCost());
		assertTrue(radius10.costPlan().aetherCost() > base.costPlan().aetherCost());
		assertTrue(radius20.costPlan().channelTicks() > radius10.costPlan().channelTicks());
		assertTrue(radius20.costPlan().cooldownTicks() > radius10.costPlan().cooldownTicks());
		assertTrue(potency2.costPlan().aetherCost() > base.costPlan().aetherCost());
		assertTrue(repeat3.costPlan().aetherCost() > base.costPlan().aetherCost());
		long radiusDelta = radius20.costPlan().aetherCost() - base.costPlan().aetherCost();
		long potencyDelta = potency2.costPlan().aetherCost() - base.costPlan().aetherCost();
		long repeatDelta = repeat3.costPlan().aetherCost() - base.costPlan().aetherCost();
		long combinedDelta = combined.costPlan().aetherCost() - base.costPlan().aetherCost();
		assertTrue(combinedDelta > radiusDelta + potencyDelta,
				"area + potency combination must be convex: " + combinedDelta);
		assertTrue(combinedDelta > radiusDelta + repeatDelta,
				"area + repeat combination must be convex: " + combinedDelta);
		CostPlan plan = combined.costPlan();
		CostModel.Preview preview = new CostModel(config.toBalanceDefaults()).preview(combined, config);
		assertEquals(plan.aetherCost(), preview.aetherCost());
		assertEquals(plan.channelTicks(), preview.channelTicks());
		assertEquals(plan.cooldownTicks(), preview.cooldownTicks());

		CompiledSpell huge = compile(flickWith(64.0, 64.0, 16.0, 16), config);
		assertTrue(huge.costPlan().aetherCost() > 0);
		assertTrue(huge.costPlan().channelTicks() > 0);
		assertTrue(huge.costPlan().cooldownTicks() > 0);
	}

	@Test
	void plansAreImmutableSnapshots() {
		ServerConfig config = new ServerConfig();
		ResolvedCastPlan plan = PlanResolver.resolveProgram(compile(flickWith(20.0, 0.0, 1.0, 1), config), config);
		assertEquals(List.of(plan.operations().get(0)), plan.operations());
		boolean immutable = false;
		try {
			plan.operations().add(plan.operations().get(0));
		} catch (UnsupportedOperationException expected) {
			immutable = true;
		}
		assertTrue(immutable);
	}

	@Test
	void nuclearEmberRecipeAndDirectDocumentProposalValidateWithoutDownsizing() {
		ServerConfig config = new ServerConfig();
		SpellRecipeCatalog.BuildResult built = SpellRecipeCatalog.build("flick", Map.of(
				SpellRecipe.EFFECT_KNOB, WordRegistry.EMBER.toString(),
				"radius", 24.0,
				"detonate_radius", 20.0));
		assertTrue(built.success(), built.errors().toString());
		CompiledSpell compiled = compile(built.program(), config);
		ResolvedCastPlan plan = PlanResolver.resolveProgram(compiled, config);
		assertEquals(24.0, plan.primaryOperation().radius(), 1.0E-9);
		assertEquals(20.0, plan.effectiveBurstRadius(), 1.0E-9);
		String summary = new CostModel(config.toBalanceDefaults()).preview(compiled, config).effectSummary();
		assertTrue(summary.contains("Impact burst: 20 blocks"), summary);
		// A valid 20+ block proposal is not rejected by proficiency budgets at Adept/Masters scale.
		ProgramPreviewCheck.assertValidWithinBudget(compiled, config);
	}

	private static final class ProgramPreviewCheck {
		static void assertValidWithinBudget(CompiledSpell compiled, ServerConfig config) {
			for (WandTier tier : List.of(WandTier.ADEPT, WandTier.MASTERS)) {
				var preview = dev.voicesorcery.program.compile.ProgramPreview.compute(compiled, config, tier,
						dev.voicesorcery.progression.ProficiencyService.profile(tier, 8, 4, config));
				assertTrue(preview.withinBudget(), preview.toString());
			}
		}
	}
}

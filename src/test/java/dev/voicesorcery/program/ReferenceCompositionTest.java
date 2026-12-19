package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.BudgetUsage;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.ProficiencyRules;
import dev.voicesorcery.program.compile.ProgramCostRules;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.word.WordRegistry;

class ReferenceCompositionTest {
	@Test
	void allReferenceCompositionsBuildEditSaveLoadShareAndPreview() {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile mastersMax = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
		Map<String, String> requiredTiers = new LinkedHashMap<>();
		Map<String, String> budgets = new LinkedHashMap<>();
		assertEquals(9, SpellcraftTemplates.reference().size());
		assertTrue(SpellcraftTemplates.find("embedded_trail") == null,
				"Embedded Trail stretch remains deferred without a grammar special case");
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.reference()) {
			SpellProgram program = template.build();
			ProgramValidator.ValidationContext context = new ProgramValidator.ValidationContext(config)
					.withBudget(mastersMax, WordRegistry.allIds());
			ProgramValidator.Result validated = ProgramValidator.validate(program, context);
			assertTrue(validated.valid(), template.id() + " -> " + validated.errors());
			var compiledResult = SpellCompiler.compile(program,
					new CompileContext(config.toBalanceDefaults(), config, context));
			assertTrue(compiledResult.success(), template.id() + " -> " + compiledResult.errors());
			var compiled = compiledResult.orThrow();

			// Canonical save/load and schema dispatch round-trip.
			String canonical = SpellProgramCodec.encodeCanonical(program);
			assertEquals(canonical, SpellProgramCodec.encodeCanonical(SpellProgramCodec.decode(canonical)));
			assertTrue(SpellDocumentCodec.decode(SpellDocumentCodec.encode(program)) instanceof SpellProgram);
			assertEquals(canonical, SpellDocumentCodec.encode(program));
			String code = SpellShareCode.encode(program);
			assertTrue(SpellShareCode.looksLikeShareCode(code));
			assertEquals(canonical, SpellProgramCodec.encodeCanonical(SpellShareCode.decode(code)));

			// Full preview, budget, and Shout data.
			ProgramPreview preview = ProgramPreview.compute(compiled, config, WandTier.MASTERS, mastersMax);
			assertTrue(preview.withinBudget(), template.id() + " preview=" + preview);
			BudgetUsage budget = preview.proficiencyBudget();
			assertTrue(budget != null && budget.withinBudget(), template.id() + " budget=" + budget);
			assertTrue(preview.nodeCount() >= 2 && preview.opCount() >= 2, template.id());
			assertTrue(preview.totalDurationTicks() >= 0 && preview.maxTargets() >= 1, template.id());
			assertTrue(Double.isFinite(preview.areaBlocks()) && preview.areaBlocks() >= 0.0);
			assertTrue(Double.isFinite(preview.expectedTotalDamage()) && preview.expectedTotalDamage() >= 0.0);
			ShoutProfile shout = ShoutRules.profile(compiled, config, WandTier.MASTERS);
			if (shout.supported()) {
				assertEquals(shout.normalExpectedDamage(), shout.shoutExpectedDamage(), 1.0E-9,
						"Shout never becomes a flat damage multiplier");
			} else {
				assertFalse(shout.reason().isEmpty(), "unsupported Shout must state a reason");
			}

			// Ordinary builder edit: change one emitter parameter and keep a valid new signature.
			EmitterNode editable = (EmitterNode) program.nodes().stream()
					.filter(EmitterNode.class::isInstance).findFirst().orElse(program.nodes().get(0));
			double current = editable.falloff();
			double replacement = Math.abs(current - 0.9) > 0.01 ? 0.9 : 0.8;
			SpellProgram edited = SpellProgramBuilder.from(program)
					.withParam(editable.id(), "falloff", replacement).build();
			assertNotEquals(SpellSignature.of(program), SpellSignature.of(edited), template.id());
			assertTrue(SpellCompiler.compile(edited,
					new CompileContext(config.toBalanceDefaults(), config, context)).success(),
					template.id() + " edited");

			CostPlan plan = ProgramCostRules.plan(program.nodes(), config.toBalanceDefaults(), config);
			String required = ProgressionService.requiredTier(program, plan, config);
			requiredTiers.put(template.id(), required);
			WandTier requiredWand = WandTier.MASTERS.id().equals(required) ? WandTier.MASTERS : WandTier.ADEPT;
			assertTrue(plan.weight() <= config.toBalanceDefaults().caps(requiredWand).weightCap(),
					template.id() + " weight=" + plan.weight() + " exceeds " + requiredWand + " cap");
			ProficiencyProfile adeptMax = ProficiencyService.profile(WandTier.ADEPT,
					config.balance.researchComplexityBonusMax, config.balance.completedPagePowerBonusMax, config);
			BudgetUsage adeptUsage = ProficiencyRules.compute(program, plan, config, adeptMax);
			budgets.put(template.id(), "c=" + adeptUsage.complexityUsed() + "/" + adeptUsage.complexityLimit()
					+ ",p=" + adeptUsage.powerUsed() + "/" + adeptUsage.powerLimit());
		}
		assertTrue(requiredTiers.containsValue(WandTier.ADEPT.id()), "required=" + requiredTiers);
		assertTrue(requiredTiers.containsValue(WandTier.MASTERS.id()), "required=" + requiredTiers);
		assertEquals(Map.ofEntries(
				Map.entry("meteor_storm", "masters"),
				Map.entry("charged_beam", "adept"),
				Map.entry("toll_sanctum", "masters"),
				Map.entry("frost_trap", "masters"),
				Map.entry("vortex_crucible", "masters"),
				Map.entry("seeking_arc", "adept"),
				Map.entry("thorn_ward", "masters"),
				Map.entry("cluster_shard", "adept"),
				Map.entry("tempest_cone", "adept")), requiredTiers);
		assertEquals(Map.ofEntries(
				Map.entry("meteor_storm", "c=31/28,p=12/24"),
				Map.entry("charged_beam", "c=14/28,p=10/29"),
				Map.entry("toll_sanctum", "c=33/28,p=19/30"),
				Map.entry("frost_trap", "c=27/28,p=8/24"),
				Map.entry("vortex_crucible", "c=26/28,p=12/24"),
				Map.entry("seeking_arc", "c=9/28,p=5/24"),
				Map.entry("thorn_ward", "c=31/28,p=21/24"),
				Map.entry("cluster_shard", "c=8/28,p=5/24"),
				Map.entry("tempest_cone", "c=14/28,p=13/29")), budgets);
	}

	@Test
	void starterTemplatesRemainLightweightAndValid() {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile adept = ProficiencyService.profile(WandTier.ADEPT,
				config.balance.researchComplexityBonusMax, config.balance.completedPagePowerBonusMax, config);
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.starters()) {
			SpellProgram program = template.build();
			ProgramValidator.Result validation = ProgramValidator.validate(program,
					new ProgramValidator.ValidationContext(config).withBudget(adept, WordRegistry.allIds()));
			assertTrue(validation.valid(), template.id() + " -> " + validation.errors());
			assertTrue(template.starter());
			assertFalse(template.requiresMasters());
			assertTrue(SpellCompiler.compile(program, new CompileContext(config.toBalanceDefaults(), config, null))
					.success());
			assertTrue(template.description().length() <= 120);
		}
	}
}

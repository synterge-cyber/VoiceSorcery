package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.LegacyBlueprintMigrator;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.SpellCompiler;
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
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.TrialDefinition;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class NewFormMigrationTest {
	@Test
	void allNewFormsAndVortexMutationsMigrateAndCompileDeterministically() {
		ServerConfig config = new ServerConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		BlueprintValidator validator = new BlueprintValidator(balance, config.caps.maxModifiersPerBlueprint);
		CostModel costModel = new CostModel(balance);
		List<Blueprint> blueprints = new ArrayList<>();
		for (Identifier form : List.of(WordRegistry.AURA, WordRegistry.ZONE, WordRegistry.SIGIL, WordRegistry.SKYFALL)) {
			for (Identifier effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
					WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE, WordRegistry.VORTEX)) {
				List<Identifier> mutations = new ArrayList<>();
				mutations.add(null);
				for (MutationRegistry.Definition definition : MutationRegistry.optionsFor(effect)) {
					mutations.add(definition.id());
				}
				for (Identifier mutation : mutations) {
					for (Identifier modifier : List.of(WordRegistry.CHAIN, WordRegistry.DETONATE)) {
						for (int range = 0; range <= 2; range++) {
							for (int size = 0; size <= 2; size++) {
								Blueprint draft = new Blueprint(1, form, effect,
										List.of(modifier), range, size, mutation);
								if (validator.validate(draft).valid()) {
									blueprints.add(draft.canonical());
								}
							}
						}
					}
				}
			}
		}
		assertTrue(blueprints.size() > 100);
		for (Blueprint blueprint : blueprints) {
			var result = SpellCompiler.compile(blueprint, new CompileContext(balance, config, null));
			assertTrue(result.success(), blueprint + " -> " + result.errors());
			var compiled = result.orThrow();
			assertEquals(BlueprintCodec.encode(blueprint), compiled.canonicalDocumentJson());
			assertEquals(SpellSignature.of(blueprint), compiled.sourceSignature());
			SpellProgram a = LegacyBlueprintMigrator.migrate(blueprint, balance, config);
			SpellProgram b = LegacyBlueprintMigrator.migrate(blueprint, balance, config);
			assertEquals(SpellProgramCodec.encodeCanonical(a), SpellProgramCodec.encodeCanonical(b));
			assertEquals(SpellProgramCodec.encodeCanonical(compiled.canonicalProgram()),
					SpellProgramCodec.encodeCanonical(a));
			CostModel.Preview expected = costModel.preview(blueprint);
			assertEquals(expected.weight(), compiled.costPlan().weight(), blueprint.toString());
			assertEquals(expected.aetherCost(), compiled.costPlan().aetherCost(), blueprint.toString());
			assertEquals(expected.channelTicks(), compiled.costPlan().channelTicks(), blueprint.toString());
			assertEquals(expected.cooldownTicks(), compiled.costPlan().cooldownTicks(), blueprint.toString());
			for (WandTier tier : List.of(WandTier.APPRENTICE, WandTier.ADEPT)) {
				assertEquals(SpellPower.of(blueprint, tier, balance),
						SpellPower.of(compiled, tier, balance), blueprint + " @" + tier);
				PreviewMetrics expectedMetrics = PreviewMetrics.compute(blueprint, config, tier);
				PreviewMetrics compiledMetrics = PreviewMetrics.compute(compiled, config, tier);
				assertEquals(expectedMetrics, compiledMetrics, blueprint + " @" + tier);
				assertTrue(Double.isFinite(compiledMetrics.areaBlocks()));
				assertTrue(Double.isFinite(compiledMetrics.expectedTotalDamage()));
			}
		}
	}

	@Test
	void newFormMigrationsUseTypedNodesAndConfigDefaults() {
		ServerConfig config = new ServerConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		SpellProgram aura = LegacyBlueprintMigrator.migrate(
				Blueprint.forged(WordRegistry.AURA, WordRegistry.RIME), balance, config);
		assertTrue(aura.nodes().stream().anyMatch(n -> n instanceof EmitterNode e
				&& e.kind() == EmitterKind.AURA && e.radius() == config.spells.auraBaseRadius));
		assertTrue(aura.nodes().stream().anyMatch(n -> n instanceof TimingNode t
				&& t.kind() == TimingKind.PERSIST
				&& t.durationTicks() == config.spells.auraDefaultDurationTicks
				&& t.intervalTicks() == config.spells.auraDefaultIntervalTicks));
		SpellProgram zone = LegacyBlueprintMigrator.migrate(
				Blueprint.forged(WordRegistry.ZONE, WordRegistry.EMBER), balance, config);
		assertTrue(zone.nodes().stream().anyMatch(n -> n instanceof ShapeNode s && s.kind() == ShapeKind.ZONE));
		SpellProgram sigil = LegacyBlueprintMigrator.migrate(
				Blueprint.forged(WordRegistry.SIGIL, WordRegistry.RIME), balance, config);
		assertTrue(sigil.nodes().stream().anyMatch(n -> n instanceof EmitterNode e
				&& e.kind() == EmitterKind.SIGIL));
		assertTrue(sigil.nodes().stream().anyMatch(n -> n instanceof TimingNode t
				&& t.kind() == TimingKind.DELAY && t.ticks() == config.spells.sigilArmDelayTicks));
		assertTrue(sigil.nodes().stream().anyMatch(n -> n instanceof TriggerNode t
				&& t.kind() == TriggerKind.ON_ENTER && t.maxFires() == 1));
		SpellProgram skyfall = LegacyBlueprintMigrator.migrate(
				Blueprint.forged(WordRegistry.SKYFALL, WordRegistry.EMBER).withSizeLevel(1), balance, config);
		EmitterNode skyfallEmitter = skyfall.nodes().stream()
				.filter(EmitterNode.class::isInstance).map(EmitterNode.class::cast)
				.filter(e -> e.kind() == EmitterKind.SKYFALL).findFirst().orElseThrow();
		assertEquals(config.spells.skyfallBaseCount + config.spells.skyfallSizeCountBonus,
				skyfallEmitter.count());
		assertEquals(config.spells.skyfallBaseRadius + 1.0, skyfallEmitter.radius(), 1.0E-9);

		// Simple Forge default Size 0 Skyfall is a real volley, with Size dials adding impacts.
		int[] expectedCounts = { 3, 4, 5 };
		for (int sizeLevel = 0; sizeLevel < expectedCounts.length; sizeLevel++) {
			SpellProgram migrated = LegacyBlueprintMigrator.migrate(
					Blueprint.forged(WordRegistry.SKYFALL, WordRegistry.RIME).withSizeLevel(sizeLevel),
					balance, config);
			EmitterNode migratedEmitter = migrated.nodes().stream()
					.filter(EmitterNode.class::isInstance).map(EmitterNode.class::cast)
					.filter(e -> e.kind() == EmitterKind.SKYFALL).findFirst().orElseThrow();
			assertEquals(expectedCounts[sizeLevel], migratedEmitter.count(),
					"default Simple Forge Skyfall volley count at size " + sizeLevel);
			var compiled = SpellCompiler.compile(migrated,
					new CompileContext(balance, config, null)).orThrow();
			assertEquals(expectedCounts[sizeLevel] - 1,
					ProgramPreview.compute(compiled, config, WandTier.ADEPT).scheduledTaskEstimate(),
					"scheduled volley tasks at size " + sizeLevel);
		}
	}

	@Test
	void vortexCollapseAndCrushValidateAndStayScopedToVortex() {
		Blueprint collapse = Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX)
				.withMutation(MutationRegistry.COLLAPSE);
		Blueprint crush = Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX)
				.withMutation(MutationRegistry.CRUSH);
		assertTrue(new BlueprintValidator().validate(collapse).valid());
		assertTrue(new BlueprintValidator().validate(crush).valid());
		ServerConfig config = new ServerConfig();
		var collapseResult = SpellCompiler.compile(collapse, new CompileContext(config.toBalanceDefaults(), config, null));
		var crushResult = SpellCompiler.compile(crush, new CompileContext(config.toBalanceDefaults(), config, null));
		assertTrue(collapseResult.success(), collapseResult.errors().toString());
		assertTrue(crushResult.success(), crushResult.errors().toString());
		assertNotEquals(collapseResult.orThrow().sourceSignature(), crushResult.orThrow().sourceSignature());
		Blueprint wrong = Blueprint.forged(WordRegistry.ZONE, WordRegistry.EMBER)
				.withMutation(MutationRegistry.CRUSH);
		assertFalse(new BlueprintValidator().validate(wrong).valid());
	}

	@Test
	void sigilValidationRequiresExpiryAndEntryComposition() {
		SpellProgram missingEverything = SpellProgramBuilder.program()
				.entryEmitter(Kind.SIGIL)
				.shape(ShapeKind.ZONE)
				.effect(WordRegistry.RIME)
				.build();
		var result = ProgramValidator.validate(missingEverything);
		assertFalse(result.valid());
		assertTrue(result.has(ProgramError.MISSING_REQUIRED_CHILD), result.errorCodes().toString());
		var missingExpiry = SpellProgramBuilder.program()
				.entryEmitter(Kind.SIGIL)
				.trigger(TriggerKind.ON_ENTER, 1)
				.select("sigil").effect(WordRegistry.RIME)
				.build();
		assertFalse(ProgramValidator.validate(missingExpiry).valid());
		SpellProgram valid = SpellProgramBuilder.program()
				.entryEmitter(Kind.SIGIL)
				.timing(SpellProgramBuilder.Timing.delay(20))
				.select("sigil")
				.timing(SpellProgramBuilder.Timing.persist(200, 10))
				.select("sigil")
				.trigger(TriggerKind.ON_ENTER, 1)
				.effect(WordRegistry.RIME)
				.build();
		var validResult = ProgramValidator.validate(valid);
		assertTrue(validResult.valid(), validResult.errors().toString());
		SpellProgram exitTrap = new SpellProgram(2, "sigil", List.of(
				EmitterNode.simple("sigil", EmitterKind.SIGIL),
				ShapeNode.simple("shape", ShapeKind.ZONE),
				TimingNode.persist("persist", 100, 10),
				new TriggerNode("exit", TriggerKind.ON_EXIT, 2, 0, 0.0),
				new dev.voicesorcery.program.model.EffectNode("fx", WordRegistry.VORTEX, null, 1.0, true)
		), List.of(
				new ProgramEdge("sigil", ProgramPort.SHAPE, "shape"),
				new ProgramEdge("sigil", ProgramPort.TIMING, "persist"),
				new ProgramEdge("sigil", ProgramPort.TRIGGER, "exit"),
				new ProgramEdge("exit", ProgramPort.ACTION, "fx")
		));
		assertTrue(ProgramValidator.validate(exitTrap).valid(), ProgramValidator.validate(exitTrap).errors().toString());
	}

	@Test
	void newTrialsAreScopedAndGraphTrialsAreDeterministic() {
		Blueprint aura = Blueprint.forged(WordRegistry.AURA, WordRegistry.EMBER);
		Blueprint vortex = Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX);
		assertTrue(TrialDefinition.AURA_HOSTILE.isApplicable(aura));
		assertFalse(TrialDefinition.AURA_HOSTILE.isApplicable(
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)));
		assertTrue(TrialDefinition.VORTEX_PULL.isApplicable(vortex));
		assertFalse(TrialDefinition.VORTEX_CRUSH.isApplicable(vortex));
		assertTrue(TrialDefinition.ZONE_HOSTILE.isApplicable(vortex));

		var graph = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(ShapeKind.SEEK)
				.effect(WordRegistry.SHOCK)
				.build();
		java.util.UUID pageId = java.util.UUID.fromString("00000000-0000-4000-8000-000000000123");
		List<Identifier> first = TrialService.selectTrials(pageId, graph);
		List<Identifier> second = TrialService.selectTrials(pageId, graph);
		assertEquals(first, second);
		assertEquals(3, first.size());
		assertEquals(3, java.util.Set.copyOf(first).size());
		for (Identifier trialId : first) {
			assertTrue(TrialDefinition.byId(trialId).isApplicable(graph));
		}
		assertTrue(SpellDocumentCodec.decode(SpellProgramCodec.encodeCanonical(graph)) instanceof SpellProgram);
	}
}

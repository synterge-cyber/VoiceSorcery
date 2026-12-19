package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.LegacyBlueprintMigrator;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class LegacyMigrationTest {
	@Test
	void legacyCanonicalBytesAndSignatureStayPinned() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		assertEquals("{\"schema\":1,\"form\":\"voicesorcery:flick\",\"effect\":\"voicesorcery:ember\","
				+ "\"modifiers\":[],\"range\":1,\"size\":0}", BlueprintCodec.encode(fireDart));
		assertEquals("9f0d1f322f6bee0182f9fb173ede723329967311d16c9e95ec24d9fafb44ad4d",
				SpellSignature.of(fireDart));
	}

	@Test
	void exhaustiveValidLegacyMatrixMigratesDeterministicallyAndCompiles() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		ServerConfig config = new ServerConfig();
		BlueprintValidator validator = new BlueprintValidator(balance, config.caps.maxModifiersPerBlueprint);
		List<Blueprint> valid = new ArrayList<>();
		valid.add(Blueprint.cantrip());
		valid.add(Blueprint.forged(WordRegistry.BLINK, null));
		for (Identifier form : List.of(WordRegistry.FLICK, WordRegistry.WARD, WordRegistry.BLINK,
				WordRegistry.BEAM, WordRegistry.CONE)) {
			for (Identifier effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
					WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE)) {
				List<Identifier> mutations = new ArrayList<>();
				mutations.add(null);
				for (MutationRegistry.Definition definition : MutationRegistry.optionsFor(effect)) {
					mutations.add(definition.id());
				}
				List<List<Identifier>> modifierSets = modifierSets();
				for (List<Identifier> modifiers : modifierSets) {
					for (Identifier mutation : mutations) {
						int maxRange = form.equals(WordRegistry.WARD) ? 0 : 2;
						for (int range = 0; range <= maxRange; range++) {
							for (int size = 0; size <= 2; size++) {
								Blueprint draft = new Blueprint(1, form, effect, modifiers, range, size, mutation);
								if (!validator.validate(draft).valid()) {
									continue;
								}
								valid.add(draft.canonical());
							}
						}
					}
				}
			}
		}
		assertTrue(valid.size() > 100, "matrix should cover substantial legacy surface: " + valid.size());
		CostModel costModel = new CostModel(balance);
		for (Blueprint blueprint : valid) {
			var result = SpellCompiler.compile(blueprint, new CompileContext(balance, config, null));
			assertTrue(result.success(), blueprint + " -> " + result.errors());
			var compiled = result.orThrow();
			assertEquals(BlueprintCodec.encode(blueprint), compiled.canonicalDocumentJson());
			assertEquals(SpellSignature.of(blueprint), compiled.sourceSignature());
			assertEquals(1, compiled.sourceSchema());
			SpellProgram migratedA = LegacyBlueprintMigrator.migrate(blueprint, balance, config);
			SpellProgram migratedB = LegacyBlueprintMigrator.migrate(blueprint, balance, config);
			assertEquals(SpellProgramCodec.encodeCanonical(migratedA), SpellProgramCodec.encodeCanonical(migratedB));
			assertEquals(SpellProgramCodec.encodeCanonical(compiled.canonicalProgram()),
					SpellProgramCodec.encodeCanonical(migratedA));
			CostModel.Preview expected = costModel.preview(blueprint);
			assertEquals(expected.weight(), compiled.costPlan().weight(), blueprint.toString());
			assertEquals(expected.aetherCost(), compiled.costPlan().aetherCost(), blueprint.toString());
			assertEquals(expected.channelTicks(), compiled.costPlan().channelTicks(), blueprint.toString());
			assertEquals(expected.cooldownTicks(), compiled.costPlan().cooldownTicks(), blueprint.toString());
			for (WandTier tier : WandTier.values()) {
				assertEquals(SpellPower.of(blueprint, tier, balance),
						SpellPower.of(compiled, tier, balance), blueprint + " @" + tier);
				PreviewMetrics expectedMetrics = PreviewMetrics.compute(blueprint, config, tier);
				PreviewMetrics compiledMetrics = PreviewMetrics.compute(compiled, config, tier);
				assertEquals(expectedMetrics, compiledMetrics, blueprint + " @" + tier);
			}
		}
	}

	private static List<List<Identifier>> modifierSets() {
		List<Identifier> all = List.of(WordRegistry.SPLIT, WordRegistry.CHAIN, WordRegistry.PIERCE, WordRegistry.DETONATE);
		List<List<Identifier>> result = new ArrayList<>();
		result.add(List.of());
		for (Identifier a : all) {
			result.add(List.of(a));
			for (Identifier b : all) {
				if (a.compareTo(b) < 0) {
					result.add(List.of(a, b));
				}
			}
		}
		return result;
	}

	@Test
	void migrationUsesTypedCategoriesForSpecialForms() {
		Blueprint ward = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER);
		SpellProgram wardProgram = LegacyBlueprintMigrator.migrate(ward);
		assertTrue(wardProgram.nodes().stream().anyMatch(n -> n.category() == dev.voicesorcery.program.model.NodeCategory.TRIGGER));
		Blueprint blink = Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE, List.of(), 1, 0);
		SpellProgram blinkProgram = LegacyBlueprintMigrator.migrate(blink);
		assertTrue(blinkProgram.nodes().stream().anyMatch(n -> n instanceof dev.voicesorcery.program.model.EmitterNode e
				&& e.kind() == dev.voicesorcery.program.model.EmitterKind.TELEPORT));
		Blueprint quake = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE).withMutation(MutationRegistry.AFTERSHOCK);
		SpellProgram quakeProgram = LegacyBlueprintMigrator.migrate(quake);
		assertTrue(quakeProgram.nodes().stream().anyMatch(n -> n instanceof dev.voicesorcery.program.model.TimingNode t
				&& t.kind() == dev.voicesorcery.program.model.TimingKind.DELAY));
		assertFalse(quakeProgram.edges().isEmpty());
	}
}

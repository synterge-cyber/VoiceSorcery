package dev.voicesorcery.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellShareCode;
import dev.voicesorcery.program.SpellWordUsage;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class SpellRecipeCatalogTest {
	private static ProgramValidator.ValidationContext eligibleContext(ServerConfig config) {
		ProficiencyProfile mastersMax = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
		return new ProgramValidator.ValidationContext(config).withBudget(mastersMax, WordRegistry.allIds());
	}

	@Test
	void everyRecipeBuildsOrdinarySchema2GraphAcceptedByCodecValidatorAndCompiler() {
		ServerConfig config = new ServerConfig();
		ProgramValidator.ValidationContext context = eligibleContext(config);
		assertTrue(SpellRecipeCatalog.families().size() >= 9);
		assertTrue(SpellRecipeCatalog.presets().size() >= 11);
		assertEquals(SpellRecipeCatalog.all().size(),
				SpellRecipeCatalog.all().stream().map(SpellRecipe::id).distinct().count());
		for (SpellRecipe recipe : SpellRecipeCatalog.all()) {
			SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(recipe.defaultSelection());
			assertTrue(result.success(), recipe.id() + " -> " + result.errors());
			SpellProgram program = result.program();
			assertNotNull(program);
			assertEquals(SpellProgram.CURRENT_SCHEMA, program.schema());
			ProgramValidator.Result validated = ProgramValidator.validate(program, context);
			assertTrue(validated.valid(), recipe.id() + " -> " + validated.errors());
			var compiled = SpellCompiler.compile(program,
					new CompileContext(config.toBalanceDefaults(), config, context));
			assertTrue(compiled.success(), recipe.id() + " compile -> " + compiled.errors());

			String canonical = SpellProgramCodec.encodeCanonical(program);
			assertEquals(canonical, SpellProgramCodec.encodeCanonical(SpellProgramCodec.decode(canonical)));
			assertEquals(canonical, SpellProgramCodec.encodeCanonical(
					SpellProgramBuilder.from(program).build()));
			String code = SpellShareCode.encode(program);
			assertEquals(canonical, SpellProgramCodec.encodeCanonical(SpellShareCode.decode(code)));
			String title = net.minecraft.network.chat.Component.translatable(recipe.titleKey()).getString();
			assertFalse(canonical.contains(recipe.id()), "recipe id must not leak into canonical graph JSON");
			assertFalse(canonical.contains(recipe.displayName()), "recipe label must not leak into canonical graph JSON");
			if (!title.isBlank()) {
				assertFalse(canonical.contains(title), "recipe title must not leak into canonical graph JSON");
			}
			assertEquals(SpellWordUsage.requiredWords(program), result.requiredWords());
			assertEquals(SpellRecipeCatalog.requiredWords(recipe.defaultSelection()), result.requiredWords());
			assertEquals(recipe.buildDefaults(), program);
			assertEquals(recipe.build(recipe.defaultSelection()), program);
		}
	}

	@Test
	void catalogCoversAllFormFamiliesAndPreservesPinnedTemplateGraphs() {
		Map<String, Identifier> familyForms = new LinkedHashMap<>();
		familyForms.put("flick", WordRegistry.FLICK);
		familyForms.put("ward", WordRegistry.WARD);
		familyForms.put("blink", WordRegistry.BLINK);
		familyForms.put("beam", WordRegistry.BEAM);
		familyForms.put("cone", WordRegistry.CONE);
		familyForms.put("aura", WordRegistry.AURA);
		familyForms.put("zone", WordRegistry.ZONE);
		familyForms.put("sigil", WordRegistry.SIGIL);
		familyForms.put("skyfall", WordRegistry.SKYFALL);
		Set<Identifier> coveredForms = new HashSet<>();
		for (Map.Entry<String, Identifier> entry : familyForms.entrySet()) {
			SpellRecipe recipe = SpellRecipeCatalog.find(entry.getKey());
			assertNotNull(recipe, entry.getKey());
			assertFalse(recipe.preset());
			assertTrue(recipe.compatibleForms().contains(entry.getValue()), entry.getKey());
			coveredForms.addAll(recipe.compatibleForms());
			assertTrue(recipe.knob("effect") != null, entry.getKey() + " effect knob");
			assertTrue(recipe.knob("mutation") != null, entry.getKey() + " mutation knob");
			assertTrue(recipe.compatibleEffects().containsAll(WordRegistry.effects().stream()
					.map(word -> word.id()).toList()), entry.getKey());
		}
		for (var form : WordRegistry.forms()) {
			assertTrue(coveredForms.contains(form.id()), "missing guided family for " + form.id());
		}
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			SpellRecipe recipe = SpellRecipeCatalog.recipeForTemplate(template.id());
			assertNotNull(recipe, template.id());
			assertTrue(recipe.preset());
			assertEquals(template.id(), recipe.templateId());
			assertEquals(template.displayName(), recipe.displayName());
			// Exact graph outputs (including local ids, order, and params) remain pinned.
			assertEquals(template.build(), SpellRecipeCatalog.buildDefaults(template.id()), template.id());
			assertEquals(template.requiredWords(), recipe.requiredWords());
			assertEquals(template.requiredTier(), recipe.defaultRequiredTier(), template.id());
		}
		assertTrue(SpellRecipeCatalog.find("missing_recipe") == null);
		assertTrue(SpellRecipeCatalog.recipeForTemplate("embedded_trail") == null);
	}

	@Test
	void effectSubstitutionAndMutationChoicesStayCompatibleAndBuildable() {
		ServerConfig config = new ServerConfig();
		ProgramValidator.ValidationContext context = eligibleContext(config);
		for (SpellRecipe recipe : SpellRecipeCatalog.all()) {
			ProgramValidator.ValidationContext structural = new ProgramValidator.ValidationContext(config);
			for (Identifier effect : recipe.compatibleEffects()) {
				SpellRecipeSelection selection = recipe.defaultSelection()
						.with(SpellRecipe.EFFECT_KNOB, effect.toString())
						.with(SpellRecipe.MUTATION_KNOB, "");
				SpellRecipeCatalog.BuildResult base = SpellRecipeCatalog.build(selection);
				assertTrue(base.success(), recipe.id() + " effect=" + effect + " -> " + base.errors());
				assertTrue(ProgramValidator.validate(base.program(), structural).valid(),
						recipe.id() + " effect=" + effect);

				List<RecipeKnobSpec.Choice> mutationChoices = recipe.choicesFor(
						SpellRecipe.MUTATION_KNOB, base.selection());
				assertFalse(mutationChoices.isEmpty(), recipe.id() + " mutation choices");
				assertEquals("", mutationChoices.get(0).id());
				for (RecipeKnobSpec.Choice choice : mutationChoices) {
					if (choice.id().isEmpty()) {
						continue;
					}
					Identifier mutation = Identifier.parse(choice.id());
					assertEquals(effect, MutationRegistry.get(mutation).orElseThrow().primaryEffect(),
							recipe.id() + " mutation=" + mutation);
					SpellRecipeSelection mutated = selection.with(SpellRecipe.MUTATION_KNOB, mutation.toString());
					SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(mutated);
					assertTrue(result.success(), recipe.id() + " effect=" + effect + " mutation=" + mutation
							+ " -> " + result.errors());
					assertTrue(ProgramValidator.validate(result.program(), structural).valid(),
							recipe.id() + " effect=" + effect + " mutation=" + mutation);
					assertTrue(SpellCompiler.compile(result.program(),
							new CompileContext(config.toBalanceDefaults(), config, null)).success());
					assertTrue(SpellWordUsage.requiredWords(result.program()).contains(effect));
				}
			}
		}
	}

	@Test
	void everyKnobIsBoundedAndItsValuesBuildValidatedGraphs() {
		ServerConfig config = new ServerConfig();
		ProgramValidator.ValidationContext context = eligibleContext(config);
		for (SpellRecipe recipe : SpellRecipeCatalog.all()) {
			SpellRecipeSelection defaults = recipe.defaultSelection();
			for (RecipeKnobSpec spec : recipe.knobs()) {
				assertNotNull(spec.labelKey());
				assertFalse(spec.labelKey().isBlank());
				assertFalse(spec.descriptionKey().isBlank());
				assertNotNull(spec.defaultValue());
				assertTrue(spec.isVisible(defaults) || spec.isConditional());
				if (spec.isNumeric()) {
					double def = ((Number) spec.defaultValue()).doubleValue();
					assertTrue(Double.isFinite(def) && def >= spec.min() && def <= spec.max(),
							recipe.id() + "." + spec.id());
					assertTrue(spec.step() > 0.0, recipe.id() + "." + spec.id());
				}
				Map<String, Object> next = new LinkedHashMap<>(defaults.knobs());
				enableConditionalParents(recipe, spec, next);
				if (spec.type() == RecipeKnobSpec.Type.INTEGER) {
					for (int value : new int[]{(int) spec.min(), (int) spec.max()}) {
						Map<String, Object> values = new LinkedHashMap<>(next);
						values.put(spec.id(), value);
						assertKnobBuildsValid(recipe.id(), spec, values, config, context);
					}
				} else if (spec.type() == RecipeKnobSpec.Type.NUMBER) {
					for (double value : new double[]{spec.min(), spec.max()}) {
						Map<String, Object> values = new LinkedHashMap<>(next);
						values.put(spec.id(), value);
						assertKnobBuildsValid(recipe.id(), spec, values, config, context);
					}
				} else if (spec.type() == RecipeKnobSpec.Type.BOOLEAN) {
					for (boolean value : new boolean[]{false, true}) {
						Map<String, Object> values = new LinkedHashMap<>(next);
						values.put(spec.id(), value);
						assertKnobBuildsValid(recipe.id(), spec, values, config, context);
					}
				} else if (spec.type() == RecipeKnobSpec.Type.CHOICE) {
					for (RecipeKnobSpec.Choice choice : spec.choices()) {
						Map<String, Object> values = new LinkedHashMap<>(next);
						values.put(spec.id(), choice.id());
						assertKnobBuildsValid(recipe.id(), spec, values, config, context);
					}
				}
			}
		}
	}

	private static void enableConditionalParents(SpellRecipe recipe, RecipeKnobSpec spec,
			Map<String, Object> values) {
		if (!spec.isConditional()) {
			return;
		}
		RecipeKnobSpec parent = recipe.knob(spec.condition().knobId());
		assertNotNull(parent, "condition parent " + spec.condition().knobId());
		values.put(parent.id(), spec.condition().allowedValues().get(0));
	}

	private static void assertKnobBuildsValid(String recipeId, RecipeKnobSpec spec, Map<String, Object> values,
			ServerConfig config, ProgramValidator.ValidationContext context) {
		SpellRecipeSelection selection = new SpellRecipeSelection(recipeId, values);
		SpellRecipeCatalog.BuildResult result = SpellRecipeCatalog.build(selection);
		assertTrue(result.success(), recipeId + "." + spec.id() + "=" + values.get(spec.id()) + " -> "
				+ result.errors());
		ProgramValidator.ValidationContext structural = new ProgramValidator.ValidationContext(config);
		ProgramValidator.Result validated = ProgramValidator.validate(result.program(), structural);
		assertTrue(validated.valid(), recipeId + "." + spec.id() + "=" + values.get(spec.id()) + " -> "
				+ validated.errors());
		assertTrue(SpellCompiler.compile(result.program(),
				new CompileContext(config.toBalanceDefaults(), config, null)).success(),
				recipeId + "." + spec.id() + " compile");
	}

	@Test
	void invalidSelectionsRejectWithFieldErrorsAndCoerceDeterministically() {
		SpellRecipeCatalog.BuildResult unknownRecipe = SpellRecipeCatalog.build(
				new SpellRecipeSelection("no_such_recipe", Map.of()));
		assertFalse(unknownRecipe.success());
		assertEquals("recipeId", unknownRecipe.errors().get(0).field());
		assertEquals("unknown_recipe", unknownRecipe.errors().get(0).code());

		SpellRecipeSelection unknownKnob = new SpellRecipeSelection("flick", Map.of("not_a_knob", 3));
		SpellRecipeCatalog.BuildResult unknown = SpellRecipeCatalog.build(unknownKnob);
		assertFalse(unknown.success());
		assertEquals("not_a_knob", unknown.errors().get(0).field());
		assertEquals("unknown_knob", unknown.errors().get(0).code());

		SpellRecipeCatalog.BuildResult outOfRange = SpellRecipeCatalog.build(
				new SpellRecipeSelection("flick", Map.of("speed", 99.0)));
		assertFalse(outOfRange.success());
		assertEquals("speed", outOfRange.errors().get(0).field());
		assertEquals("out_of_range", outOfRange.errors().get(0).code());

		SpellRecipeCatalog.BuildResult badType = SpellRecipeCatalog.build(
				new SpellRecipeSelection("flick", Map.of("targets", "many")));
		assertFalse(badType.success());
		assertEquals("invalid_type", badType.errors().get(0).code());

		SpellRecipeCatalog.BuildResult badChoice = SpellRecipeCatalog.build(
				new SpellRecipeSelection("zone", Map.of("trigger", "never")));
		assertFalse(badChoice.success());
		assertEquals("trigger", badChoice.errors().get(0).field());
		assertEquals("invalid_choice", badChoice.errors().get(0).code());

		SpellRecipeCatalog.BuildResult badWord = SpellRecipeCatalog.build(
				new SpellRecipeSelection("flick", Map.of("effect", "voicesorcery:flick")));
		assertFalse(badWord.success());
		assertEquals("effect", badWord.errors().get(0).field());
		assertEquals("invalid_word", badWord.errors().get(0).code());

		SpellRecipeCatalog.BuildResult badMutation = SpellRecipeCatalog.build(
				new SpellRecipeSelection("flick", Map.of("mutation", "voicesorcery:not_a_mutation")));
		assertFalse(badMutation.success());
		assertEquals("unknown_mutation", badMutation.errors().get(0).code());

		SpellRecipeCatalog.BuildResult incompatible = SpellRecipeCatalog.build(
				new SpellRecipeSelection("flick", Map.of("effect", WordRegistry.EMBER.toString(),
						"mutation", MutationRegistry.DEEP_CHILL.toString())));
		assertFalse(incompatible.success());
		assertEquals("mutation", incompatible.errors().get(0).field());
		assertEquals("incompatible_mutation", incompatible.errors().get(0).code());

		SpellRecipeCatalog.BuildResult hidden = SpellRecipeCatalog.build(
				new SpellRecipeSelection("flick", Map.of("seek", false, "seek_range", 12.0)));
		assertFalse(hidden.success());
		assertEquals("seek_range", hidden.errors().get(0).field());
		assertEquals("knob_not_applicable", hidden.errors().get(0).code());

		// Deterministic lenient coercion clamps numbers, resets hidden conditionals, and clears mutations.
		SpellRecipeSelection raw = new SpellRecipeSelection("flick", Map.of(
				"effect", WordRegistry.GALE.toString(),
				"mutation", MutationRegistry.CINDER.toString(),
				"speed", 99.0,
				"targets", 999,
				"charge", -20,
				"seek", false,
				"seek_range", 12.0,
				"unknown", "ignored"));
		SpellRecipeSelection coerced = SpellRecipeCatalog.coerce(raw);
		assertEquals(3.0, ((Number) coerced.value("speed")).doubleValue(), 1.0E-9);
		assertEquals(64, coerced.integer("targets", 0));
		assertEquals(0, coerced.integer("charge", -1));
		assertEquals(24.0, coerced.number("seek_range", 0.0), 1.0E-9);
		assertEquals("", coerced.string(SpellRecipe.MUTATION_KNOB, "unexpected"));
		assertFalse(coerced.has("unknown"));
		assertEquals(coerced, SpellRecipeCatalog.coerce(raw));
		SpellRecipeCatalog.BuildResult coercedBuild = SpellRecipeCatalog.build(coerced);
		assertTrue(coercedBuild.success(), coercedBuild.errors().toString());

		// Selections are immutable primitive-only value objects.
		SpellRecipeSelection base = SpellRecipeCatalog.defaultSelection("flick");
		SpellRecipeSelection changed = base.with("speed", 2.0);
		assertFalse(base.equals(changed));
		assertEquals(1.5, base.number("speed", 0.0), 1.0E-9);
		assertEquals(changed, new SpellRecipeSelection("flick", changed.knobs()));
	}

	@Test
	void engineValidationCompilationRuntimeCostsSignaturesAndPagesNeverBranchOnRecipes() throws IOException {
		List<String> ids = SpellRecipeCatalog.all().stream().map(SpellRecipe::id).toList();
		List<Path> roots = List.of(
				Path.of("src/main/java/dev/voicesorcery/program/validate"),
				Path.of("src/main/java/dev/voicesorcery/program/compile"),
				Path.of("src/main/java/dev/voicesorcery/spell/runtime"),
				Path.of("src/main/java/dev/voicesorcery/spell/effects"),
				Path.of("src/main/java/dev/voicesorcery/spell/geometry"),
				Path.of("src/main/java/dev/voicesorcery/balance"));
		List<Path> files = new java.util.ArrayList<>();
		for (Path root : roots) {
			try (var walk = Files.walk(root)) {
				walk.filter(path -> path.toString().endsWith(".java")).forEach(files::add);
			}
		}
		files.addAll(List.of(
				Path.of("src/main/java/dev/voicesorcery/program/SpellProgramCodec.java"),
				Path.of("src/main/java/dev/voicesorcery/program/ProgramCanonicalizer.java"),
				Path.of("src/main/java/dev/voicesorcery/program/SpellProgram.java"),
				Path.of("src/main/java/dev/voicesorcery/program/SpellProgramBuilder.java"),
				Path.of("src/main/java/dev/voicesorcery/program/SpellWordUsage.java"),
				Path.of("src/main/java/dev/voicesorcery/blueprint/SpellSignature.java"),
				Path.of("src/main/java/dev/voicesorcery/progression/ProgressionService.java"),
				Path.of("src/main/java/dev/voicesorcery/progression/ProgressCodec.java"),
				Path.of("src/main/java/dev/voicesorcery/progression/GrimoirePage.java"),
				Path.of("src/main/java/dev/voicesorcery/table/AdvancedPreviewEvaluator.java"),
				Path.of("src/main/java/dev/voicesorcery/table/TableRequestHandler.java")));
		for (Path file : files) {
			String source = Files.readString(file);
			assertFalse(source.contains("dev.voicesorcery.recipe"), "engine must not import recipes: " + file);
			assertFalse(source.contains("SpellRecipeCatalog"), "engine must not read recipe catalog: " + file);
			for (String id : ids) {
				if (WordRegistry.isKnown(Identifier.parse("voicesorcery:" + id))) {
					continue;
				}
				assertFalse(source.contains("\"" + id + "\""), "engine must not branch on recipe id '" + id
						+ "' in " + file);
			}
		}
	}
}

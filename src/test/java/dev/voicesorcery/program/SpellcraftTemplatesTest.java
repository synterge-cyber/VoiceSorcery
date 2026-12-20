package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.word.WordRegistry;

class SpellcraftTemplatesTest {
	@Test
	void allTemplatesAreOrdinaryValidatedShareableGraphs() {
		ServerConfig config = new ServerConfig();
		ProficiencyProfile mastersMax = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
		int checked = 0;
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			SpellProgram program = template.build();
			ProgramValidator.ValidationContext context = new ProgramValidator.ValidationContext(config)
					.withBudget(mastersMax, WordRegistry.allIds());
			ProgramValidator.Result validation = ProgramValidator.validate(program, context);
			assertTrue(validation.valid(), template.id() + " -> " + validation.errors());
			var compiled = SpellCompiler.compile(program,
					new CompileContext(config.toBalanceDefaults(), config, context));
			assertTrue(compiled.success(), template.id() + " compile -> " + compiled.errors());
			String code = SpellShareCode.encode(program);
			assertEquals(SpellProgramCodec.encodeCanonical(program),
					SpellProgramCodec.encodeCanonical(SpellShareCode.decode(code)));
			ShoutProfile shout = ShoutRules.profile(compiled.orThrow(), config, WandTier.MASTERS);
			if (!template.id().equals("thorn_ward")) {
				assertTrue(shout.supported(), template.id() + " should support Shout");
				assertEquals(shout.normalExpectedDamage(), shout.shoutExpectedDamage(), 1.0E-9);
			}
			checked++;
		}
		assertTrue(checked >= 11);
		int adeptLegal = 0;
		int mastersRequired = 0;
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			SpellProgram program = template.build();
			var plan = dev.voicesorcery.program.compile.ProgramCostRules.plan(
					program.nodes(), config.toBalanceDefaults(), config);
			String required = dev.voicesorcery.progression.ProgressionService.requiredTier(program, plan, config);
			if (WandTier.ADEPT.id().equals(required)) {
				adeptLegal++;
			} else if (WandTier.MASTERS.id().equals(required)) {
				mastersRequired++;
			}
		}
		assertTrue(adeptLegal > 0, "at least one reference template must be Adept-legal");
		assertTrue(mastersRequired > 0, "at least one reference template must require Master's");
		assertNotNull(SpellcraftTemplates.find("charged_beam"));
		assertFalse(SpellcraftTemplates.find("embedded_trail") != null,
				"Embedded Trail is deferred because PROJECTILE+PERSIST is not in the settled grammar");
	}

	@Test
	void templateMetadataExposesRequiredWordsTierAndMissingWords() {
		SpellcraftTemplates.Template meteor = SpellcraftTemplates.find("meteor_storm");
		assertEquals(WandTier.MASTERS.id(), meteor.requiredTier());
		assertEquals(List.of(WordRegistry.EMBER, WordRegistry.SKYFALL, WordRegistry.ZONE),
				meteor.requiredWords());
		assertEquals(List.of(WordRegistry.SKYFALL, WordRegistry.ZONE),
				meteor.missingWords(Set.of(WordRegistry.FLICK, WordRegistry.EMBER, WordRegistry.GALE)));
		SpellcraftTemplates.Template beam = SpellcraftTemplates.find("charged_beam");
		assertEquals(WandTier.ADEPT.id(), beam.requiredTier());
		assertTrue(beam.requiredWords().contains(WordRegistry.PIERCE));
		assertTrue(beam.missingWords(WordRegistry.allIds()).isEmpty());
		ServerConfig config = new ServerConfig();
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			SpellProgram program = template.build();
			var plan = dev.voicesorcery.program.compile.ProgramCostRules.plan(
					program.nodes(), config.toBalanceDefaults(), config);
			assertEquals(dev.voicesorcery.progression.ProgressionService.requiredTier(program, plan, config),
					template.requiredTier(), "template required tier metadata: " + template.id());
		}
	}

	@Test
	void referenceAndStarterMetadataAreLabelsOnly() {
		List<SpellcraftTemplates.Template> templates = SpellcraftTemplates.all();
		assertEquals(2, SpellcraftTemplates.starters().size());
		assertEquals(9, SpellcraftTemplates.reference().size());
		assertEquals(templates.size(), templates.stream().map(SpellcraftTemplates.Template::id).distinct().count());
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			assertNotNull(template.displayName());
			assertNotNull(template.description());
			assertNotNull(template.build());
		}
	}
}

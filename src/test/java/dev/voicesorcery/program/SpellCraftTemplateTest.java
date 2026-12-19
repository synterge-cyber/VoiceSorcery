package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.SpellSignature;

/** Template/fixture names and ids are labels only; engine code never branches on them. */
class SpellCraftTemplateTest {
	@Test
	void engineValidationCompileAndRuntimeNeverReferenceTemplateNames() throws IOException {
		List<String> names = List.of(
				"meteor_storm", "charged_beam", "toll_sanctum", "frost_trap", "vortex_crucible",
				"seeking_arc", "thorn_ward", "cluster_shard", "tempest_cone", "embedded_trail",
				"starter_fire_dart", "starter_gust_cone", "Meteor Storm", "Charged Beam",
				"Toll Sanctum", "Frost Trap", "Vortex Crucible", "Seeking Arc", "Thorn Ward",
				"Cluster Shard", "Tempest Cone");
		List<Path> roots = List.of(
				Path.of("src/main/java/dev/voicesorcery/program/validate"),
				Path.of("src/main/java/dev/voicesorcery/program/compile"),
				Path.of("src/main/java/dev/voicesorcery/spell/runtime"),
				Path.of("src/main/java/dev/voicesorcery/spell/effects"),
				Path.of("src/main/java/dev/voicesorcery/spell/geometry"));
		for (Path root : roots) {
			try (var files = Files.walk(root)) {
				for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
					String source = Files.readString(file);
					for (String name : names) {
						assertFalse(source.contains("\"" + name + "\""),
								"engine code must not branch on template/fixture name '" + name + "' in " + file);
					}
				}
			}
		}
	}

	@Test
	void templateMetadataIsNotEncodedInProgramsAndBuildIsRepeatable() {
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			SpellProgram first = template.build();
			SpellProgram second = template.build();
			String json = SpellProgramCodec.encodeCanonical(first);
			assertEquals(json, SpellProgramCodec.encodeCanonical(second));
			assertEquals(SpellSignature.of(first), SpellSignature.of(second));
			assertFalse(template.id().isEmpty());
			assertFalse(template.displayName().isEmpty());
			assertFalse(template.description().isEmpty());
			assertFalse(json.contains(template.id()), "template id must not leak into canonical graph JSON");
			assertFalse(json.contains(template.displayName()), "template label must not leak into canonical graph JSON");
		}
		assertEquals(SpellcraftTemplates.find("charged_beam").build().canonicalJson(),
				SpellProgramBuilder.from(SpellcraftTemplates.find("charged_beam").build()).build().canonicalJson());
		assertTrue(SpellcraftTemplates.find("missing_template") == null);
	}
}

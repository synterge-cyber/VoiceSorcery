package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class SpellWordUsageTest {
	@Test
	void classicBlueprintTagsIncludeFormEffectModifierAndMutationWords() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME,
				List.of(WordRegistry.SPLIT, WordRegistry.CHAIN), 1, 0)
				.withMutation(MutationRegistry.DEEP_CHILL);
		SpellWordUsage.Tags tags = SpellWordUsage.tags(blueprint);
		assertEquals(List.of("voicesorcery:flick"), tags.formTags());
		assertEquals(List.of("voicesorcery:chain", "voicesorcery:deep_chill",
				"voicesorcery:rime", "voicesorcery:split"), tags.effectTags());
		assertEquals(List.of(WordRegistry.CHAIN, WordRegistry.FLICK, WordRegistry.RIME, WordRegistry.SPLIT),
				SpellWordUsage.requiredWords(blueprint));
	}

	@Test
	void graphTagsAndRequiredWordsCoverEmittersEffectsAndDerivedModifiers() {
		SpellcraftTemplates.Template cluster = SpellcraftTemplates.find("cluster_shard");
		SpellWordUsage.Tags tags = SpellWordUsage.tags(cluster.build());
		assertEquals(List.of("voicesorcery:flick"), tags.formTags());
		assertEquals(List.of("voicesorcery:detonate", "voicesorcery:rend", "voicesorcery:split"),
				tags.effectTags());
		assertEquals(List.of("voicesorcery:detonate", "voicesorcery:flick",
				"voicesorcery:rend", "voicesorcery:split"),
				SpellWordUsage.requiredWordIds(cluster.build()));

		SpellcraftTemplates.Template beam = SpellcraftTemplates.find("charged_beam");
		assertEquals(List.of("voicesorcery:beam", "voicesorcery:pierce", "voicesorcery:shock"),
				SpellWordUsage.requiredWordIds(beam.build()));
		assertEquals(List.of("voicesorcery:beam"), SpellWordUsage.tags(beam.build()).formTags());
		assertEquals(List.of("voicesorcery:pierce", "voicesorcery:shock"),
				SpellWordUsage.tags(beam.build()).effectTags());

		SpellcraftTemplates.Template meteor = SpellcraftTemplates.find("meteor_storm");
		assertEquals(List.of("voicesorcery:skyfall", "voicesorcery:zone"),
				SpellWordUsage.tags(meteor.build()).formTags());
		assertEquals(List.of("voicesorcery:ember"), SpellWordUsage.tags(meteor.build()).effectTags());
	}

	@Test
	void graphMutationAddsPrimaryEffectAndMutationTagsWithoutLosingBaseWords() {
		ProgramNode emitter = new EmitterNode("main", EmitterKind.PROJECTILE, 1.0, 10, 1, 1.0, 0.0, 0.0,
				0.0, 1, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ProgramNode effect = new EffectNode("ember", WordRegistry.EMBER, MutationRegistry.CINDER, 1.0, true);
		SpellProgram program = new SpellProgram(SpellProgram.CURRENT_SCHEMA, "main",
				List.of(emitter, effect), List.of());
		SpellWordUsage.Tags tags = SpellWordUsage.tags(program);
		assertEquals(List.of("voicesorcery:flick"), tags.formTags());
		assertEquals(List.of("voicesorcery:cinder", "voicesorcery:ember"), tags.effectTags());
		assertEquals(List.of(WordRegistry.EMBER, WordRegistry.FLICK),
				SpellWordUsage.requiredWords(program));
	}

	@Test
	void missingWordsAreSortedDeduplicatedAndIgnoreUnresearchableIds() {
		SpellProgram meteor = SpellcraftTemplates.find("meteor_storm").build();
		assertEquals(List.of("voicesorcery:skyfall", "voicesorcery:zone"),
				SpellWordUsage.missingWordIds(meteor, Set.of(WordRegistry.FLICK, WordRegistry.EMBER,
						WordRegistry.GALE)));
		assertEquals(List.of(), SpellWordUsage.missingWordIds(meteor,
				Set.of(WordRegistry.FLICK, WordRegistry.EMBER, WordRegistry.SKYFALL, WordRegistry.ZONE)));

		SpellProgram duplicateEffect = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.shape(ShapeKind.LINE)
				.effect(WordRegistry.SHOCK)
				.build();
		List<String> missing = SpellWordUsage.missingWordIds(duplicateEffect, Set.of());
		assertEquals(List.of("voicesorcery:beam", "voicesorcery:shock"), missing);

		SpellProgram unknown = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
				.effect(Identifier.parse("voicesorcery:not_a_word")).build();
		assertTrue(SpellWordUsage.missingWordIds(unknown, Set.of()).stream()
				.noneMatch(id -> id.contains("not_a_word")));
	}
}

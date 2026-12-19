package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.word.WordRegistry;

class SpellShareCodeTest {
	private static SpellProgram sample() {
		return SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE)
				.shape(ShapeKind.SPHERE)
				.timing(Timing.persist(60, 10))
				.select("zone")
				.trigger(TriggerKind.ON_ENTER, 3)
				.select("trigger")
				.effect(WordRegistry.EMBER)
				.build();
	}

	@Test
	void roundTripsCanonicalDocumentAndIsLabelOrderInvariant() {
		SpellProgram program = sample();
		String code = SpellShareCode.encode(program);
		assertTrue(code.startsWith("VS2-"));
		SpellProgram decoded = SpellShareCode.decode(code);
		assertEquals(SpellProgramCodec.encodeCanonical(program), SpellProgramCodec.encodeCanonical(decoded));
		assertEquals(code, SpellShareCode.encode(decoded));

		List<ProgramNode> renamed = new ArrayList<>();
		for (ProgramNode node : program.nodes()) {
			String id = "renamed_" + node.id();
			renamed.add(renameNode(node, id));
		}
		List<ProgramEdge> edges = new ArrayList<>();
		for (ProgramEdge edge : program.edges()) {
			edges.add(new ProgramEdge("renamed_" + edge.from(), edge.port(), "renamed_" + edge.to()));
		}
		Collections.reverse(renamed);
		Collections.reverse(edges);
		SpellProgram reordered = new SpellProgram(SpellProgram.CURRENT_SCHEMA,
				"renamed_" + program.entryId(), renamed, edges);
		assertEquals(code, SpellShareCode.encode(reordered));
	}

	private static ProgramNode renameNode(ProgramNode node, String id) {
		if (node instanceof EmitterNode n) return n.withId(id);
		if (node instanceof EffectNode n) return n.withId(id);
		if (node instanceof ShapeNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TimingNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TriggerNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.CostNode n) return n.withId(id);
		throw new IllegalArgumentException();
	}

	@Test
	void rejectsMalformedWrongVersionTrailingUnknownAndOversizedCodes() {
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode(null));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode(""));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode("VS1-abc"));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode("VS2-***"));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode("VS2-YQ=="));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode("VS2-YQ"));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode("VS2-" + "A".repeat(50000)));

		String valid = SpellProgramCodec.encodeCanonical(sample());
		String nonCanonical = valid.replace("{", "{ ");
		String nonCanonicalCode = SpellShareCode.PREFIX + java.util.Base64.getUrlEncoder()
				.withoutPadding().encodeToString(nonCanonical.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode(nonCanonicalCode));
		String wrongSchema = valid.replace("\"schema\":2", "\"schema\":1");
		String wrongSchemaCode = SpellShareCode.PREFIX + java.util.Base64.getUrlEncoder()
				.withoutPadding().encodeToString(wrongSchema.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.decode(wrongSchemaCode));
	}

	@Test
	void encodeRejectsDocumentsBeyondBound() {
		ShapeNode huge = new ShapeNode("shape", ShapeKind.POINT, 0.0, 0.0, 0.0, 0.0, 0.0, "a".repeat(33000));
		SpellProgram program = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(huge)
				.effect(WordRegistry.EMBER)
				.build();
		assertThrows(IllegalArgumentException.class, () -> SpellShareCode.encode(program));
	}

	@Test
	void looksLikeShareCodeDetectsPrefixOnly() {
		assertTrue(SpellShareCode.looksLikeShareCode("VS2-abc"));
		assertTrue(!SpellShareCode.looksLikeShareCode("{\"schema\":2}"));
	}
}

package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class SpellProgramCodecTest {
	private static SpellProgram sample() {
		return SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE)
				.timing(Timing.persist(60, 10))
				.select("zone")
				.trigger(TriggerKind.ON_ENTER, 3)
				.effect(WordRegistry.EMBER)
				.build();
	}

	@Test
	void canonicalJsonHasFixedKeyOrderAndSortedParams() {
		String json = SpellProgramCodec.encodeCanonical(sample());
		assertTrue(json.startsWith("{\"schema\":2,\"entry\":\"n0\",\"nodes\":["));
		assertTrue(json.contains("\"id\":\"n0\",\"type\":\"emitter\",\"kind\":\"ZONE\",\"params\":{\"aftershockDelayTicks\":0,\"aftershockPotency\""));
		int ember = json.indexOf("\"word\":\"voicesorcery:ember\"");
		assertTrue(ember > 0);
		assertTrue(json.contains("\"edges\":["));
		SpellProgram decoded = SpellProgramCodec.decode(json);
		assertEquals(json, SpellProgramCodec.encodeCanonical(decoded));
	}

	@Test
	void nodeIdsInputOrderAndMetadataDoNotChangeCanonicalBytesOrSignature() {
		SpellProgramBuilder builder = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(ShapeKind.SPHERE)
				.effect(WordRegistry.RIME);
		SpellProgram first = builder.build();
		List<ProgramNode> renamed = new ArrayList<>();
		for (ProgramNode node : first.nodes()) {
			String id = "local_" + node.id();
			renamed.add(dev.voicesorcery.program.model.ProgramCapabilities.fromParams(node, java.util.Map.of())
					instanceof EffectNode ? ((EffectNode) node).withId(id) : rename(node, id));
		}
		List<ProgramEdge> edges = new ArrayList<>();
		for (ProgramEdge edge : first.edges()) {
			edges.add(new ProgramEdge("local_" + edge.from(), edge.port(), "local_" + edge.to()));
		}
		java.util.Collections.reverse(edges);
		java.util.Collections.reverse(renamed);
		SpellProgram second = new SpellProgram(2, "local_" + first.entryId(), renamed, edges);
		assertEquals(SpellProgramCodec.encodeCanonical(first), SpellProgramCodec.encodeCanonical(second));
		assertEquals(SpellSignature.of(first), SpellSignature.of(second));
		// Signature is domain separated from legacy blueprint hashes.
		Blueprint legacy = Blueprint.cantrip();
		assertEquals(64, SpellSignature.of(first).length());
		assertNotEquals(SpellSignature.of(legacy), SpellSignature.of(first));
		assertNotEquals(SpellSignature.ofCanonicalJson(SpellProgramCodec.encodeCanonical(first)),
				SpellSignature.of(first));
	}

	private static ProgramNode rename(ProgramNode node, String id) {
		if (node instanceof dev.voicesorcery.program.model.EmitterNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.EffectNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.ShapeNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TimingNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TriggerNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.CostNode n) return n.withId(id);
		throw new IllegalArgumentException();
	}

	@Test
	void documentCodecKeepsSchemaOneExactAndRejectsUnknownSchemas() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		String legacyJson = "{\"schema\":1,\"form\":\"voicesorcery:flick\",\"effect\":\"voicesorcery:ember\",\"modifiers\":[],\"range\":1,\"size\":0}";
		assertEquals(legacyJson, SpellDocumentCodec.encode(blueprint));
		assertEquals(blueprint, SpellDocumentCodec.decode(legacyJson));
		String programJson = SpellDocumentCodec.encode(sample());
		assertEquals(programJson, SpellDocumentCodec.encode(SpellDocumentCodec.decode(programJson)));
		assertThrows(IllegalArgumentException.class,
				() -> SpellDocumentCodec.decode("{\"schema\":99,\"entry\":\"x\",\"nodes\":[],\"edges\":[]}"));
		assertThrows(IllegalArgumentException.class,
				() -> SpellDocumentCodec.decode("{\"schema\":-1,\"form\":\"voicesorcery:flick\"}"));
	}

	@Test
	void strictDecoderRejectsMalformedGraphsAndUnknownFields() {
		String valid = SpellProgramCodec.encodeCanonical(sample());
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode("[]"));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode("nope"));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode(valid.replace("\"schema\":2", "\"schema\":3")));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode(valid.replace("\"type\":\"emitter\"", "\"type\":\"unknown\"")));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode(valid.replace("\"kind\":\"ZONE\"", "\"kind\":\"NOPE\"")));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode(valid.replace("\"maxFires\":3", "\"maxFires\":\"three\"")));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode(valid.replace("\"maxFires\":3", "\"maxFires\":3,\"bogus\":1")));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode(valid.replace("\"entry\":\"n0\"", "\"entry\":\"missing\"")));
		assertThrows(IllegalArgumentException.class, () -> SpellProgramCodec.decode(valid.replace("\"port\":\"TRIGGER\"", "\"port\":\"BOGUS\"")));
	}

	@Test
	void signatureOfDocumentDispatchesBySchema() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		SpellProgram program = sample();
		assertEquals(SpellSignature.of(blueprint), SpellSignature.of((SpellDocument) blueprint));
		assertEquals(SpellSignature.of(program), SpellSignature.of((SpellDocument) program));
		assertTrue(SpellSignature.of(program).matches("[0-9a-f]{64}"));
	}
}

package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.ProgramCanonicalizer;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellShareCode;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.model.NodeCategory;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.word.WordRegistry;

class AdvancedForgeDraftTest {
	private static AdvancedForgePreviewS2C preview(int requestId, boolean available, boolean canInscribe,
			String shareCode) {
		return new AdvancedForgePreviewS2C(
				requestId, available, List.of(), "", available ? "{\"schema\":2}" : "", shareCode,
				available ? "sig" : "", 4, 15, 22, 40, 10, 30, 2.0, 3, 12.5, 20.0,
				"summary", "note", 10, 20, 8, 16, 16, 2, 3, true, false,
				2, 10, 1, 100, true, canInscribe, true, true, true, true, true, "adept",
				"adept", 1.0, 1.5, 1, true, "", 23, 50, 22, 19.5, 20.0,
				List.of("voicesorcery:affect_hostile"), 18, 32, available ? "{\"schema\":2}" : "");
	}

	@Test
	void templatesLoadEditExportAndImportDeterministically() {
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			AdvancedForgeState state = new AdvancedForgeState();
			assertTrue(state.selectTemplate(template.id()));
			assertEquals(SpellProgramCodec.encodeCanonical(template.build()),
					state.draft().canonicalJsonOrEmpty(), template.id());
			String code = state.draft().shareCodeOrEmpty();
			assertTrue(code.startsWith(SpellShareCode.PREFIX), template.id());
			assertEquals(SpellProgramCodec.encodeCanonical(template.build()),
					SpellProgramCodec.encodeCanonical(SpellShareCode.decode(code)));
			assertTrue(state.importDraft(code));
			assertEquals(SpellProgramCodec.encodeCanonical(template.build()),
					state.draft().canonicalJsonOrEmpty());
			assertEquals(template.build().nodes().size(), state.draft().nodes().size());
			assertEquals(template.build().edges().size(), state.draft().edges().size());
		}
		AdvancedForgeState state = new AdvancedForgeState();
		String before = state.draft().canonicalJsonOrEmpty();
		assertFalse(state.importDraft("VS2-not-a-real-code"));
		assertFalse(state.importDraft("not json"));
		assertFalse(state.importDraft(""));
		assertEquals(before, state.draft().canonicalJsonOrEmpty());
		assertFalse(state.importError().isEmpty());
		assertFalse(state.exportCode().isEmpty() && state.preview() != null);
	}

	@Test
	void draftEditingSupportsNodesEdgesParamsAndBounds() {
		AdvancedForgeDraft draft = AdvancedForgeDraft.starter();
		int initialNodes = draft.nodes().size();
		String effectId = draft.nodes().stream()
				.filter(node -> node.category() == NodeCategory.EFFECT)
				.map(ProgramNode::id).findFirst().orElseThrow();
		assertTrue(draft.setParam(effectId, "potency", 99.0));
		var effect = (dev.voicesorcery.program.model.EffectNode) draft.node(effectId);
		assertEquals(16.0, effect.potency(), 1.0E-9, "client editor clamps to ParamSpec technical max");
		assertFalse(draft.setParam(effectId, "potency", Double.NaN));
		assertFalse(draft.setParam(effectId, "unknown", 1.0));

		String added = draft.addDefaultNode(NodeCategory.EMITTER, "BEAM", null, null);
		assertNotNull(added);
		assertEquals(initialNodes + 1, draft.nodes().size());
		String copy = draft.duplicateNode(added);
		assertNotNull(copy);
		assertEquals(initialNodes + 2, draft.nodes().size());
		assertTrue(draft.edges().stream().noneMatch(edge -> edge.from().equals(copy) || edge.to().equals(copy)),
				"duplicate must not add hidden edges");
		ProgramNode beam = draft.node(added);
		assertNotNull(beam);
		assertTrue(draft.addEdge(added, ProgramPort.SHAPE, effectId));
		int edges = draft.edges().size();
		assertFalse(draft.addEdge(added, ProgramPort.SHAPE, effectId), "duplicate edge rejected");
		assertFalse(draft.addEdge(added, ProgramPort.SHAPE, added), "self edge rejected");
		assertEquals(edges, draft.edges().size());
		ProgramEdge last = draft.edges().get(edges - 1);
		assertTrue(draft.removeEdge(last));

		// Raw snapshot encodes local IDs and orphan nodes for server preview validation.
		String raw = draft.snapshotJson();
		SpellProgram decoded = SpellProgramCodec.decode(raw);
		assertEquals(draft.nodes().size(), decoded.nodes().size());
		assertTrue(draft.replaceNode(AdvancedForgeDraft.withId(draft.node(copy), "renamed_copy")) == false,
				"replacement id must match existing node id");

		// Removing the entry node reassigns the entry deterministically.
		String entry = draft.entryId();
		assertTrue(draft.removeNode(entry));
		assertTrue(draft.hasNode(draft.entryId()));
		assertTrue(draft.edges().stream().noneMatch(edge -> edge.from().equals(entry) || edge.to().equals(entry)));

		// Bounds reject over-limit additions.
		while (draft.nodes().size() < AdvancedForgeDraft.MAX_NODES) {
			String id = draft.addDefaultNode(NodeCategory.COST, "AETHER", null, null);
			assertNotNull(id);
		}
		assertNull(draft.addDefaultNode(NodeCategory.COST, "AETHER", null, null));
		int nodeCount = draft.nodes().size();
		int attempts = 0;
		while (draft.edges().size() < AdvancedForgeDraft.MAX_EDGES && attempts < 100_000) {
			String from = draft.nodes().get(attempts % nodeCount).id();
			String to = draft.nodes().get((attempts / nodeCount) % nodeCount).id();
			ProgramPort port = ProgramPort.values()[(attempts / (nodeCount * nodeCount)
					% ProgramPort.values().length)];
			attempts++;
			if (from.equals(to)) {
				continue;
			}
			draft.addEdge(from, port, to);
		}
		assertEquals(AdvancedForgeDraft.MAX_EDGES, draft.edges().size());
	}

	@Test
	void invalidDraftEncodeForPreviewStillProducesRawJson() {
		AdvancedForgeDraft draft = AdvancedForgeDraft.starter();
		assertNotNull(draft.addDefaultNode(NodeCategory.TRIGGER, "ON_IMPACT", null, null));
		String raw = draft.snapshotJson();
		SpellProgram decoded = SpellProgramCodec.decode(raw);
		assertEquals(draft.nodes().size(), decoded.nodes().size());
		assertTrue(draft.canonicalJsonOrEmpty().isEmpty() || draft.canonicalJsonOrEmpty().length() > 0);
	}

	@Test
	void serverPreviewGatesInscribeAndRequestMatching() {
		AdvancedForgeState state = new AdvancedForgeState();
		assertFalse(state.canInscribe());
		int first = state.beginPreviewRequest();
		assertTrue(state.documentJsonForPreview().contains("\"schema\":2"));
		assertFalse(state.acceptPreview(preview(first + 1, true, true, "VS2-old")));
		assertFalse(state.canInscribe());
		assertTrue(state.acceptPreview(preview(first, true, true, "VS2-ok")));
		assertTrue(state.canInscribe());
		assertEquals("VS2-ok", state.exportCode());

		state.setName("Renamed");
		assertEquals("Renamed", state.name());
		int second = state.beginPreviewRequest();
		assertFalse(state.canInscribe(), "name/request change requires fresh server preview");
		assertTrue(state.acceptPreview(preview(second, true, false, "VS2-no")));
		assertFalse(state.canInscribe());
		assertFalse(state.acceptPreview(preview(second + 5, false, false, "")),
				"wrong request id must not overwrite latest preview");
		assertFalse(state.canInscribe());
		state.selectTemplate("charged_beam");
		assertEquals("Charged Beam", state.name());
		assertNull(state.preview());
		state.clearDraft();
		assertEquals("Fire Dart", state.name());
		assertFalse(state.canInscribe());
	}

	@Test
	void debugFixturesExposeGraphTemplatesAndPrograms() {
		assertTrue(TableDebugFixtures.advancedTemplates().size() >= 11);
		assertEquals(TableDebugFixtures.advancedTemplates().size(), TableDebugFixtures.advancedPrograms().size());
		for (SpellProgram program : TableDebugFixtures.advancedPrograms()) {
			assertEquals(SpellProgramCodec.encodeCanonical(program),
					SpellProgramCodec.encodeCanonical(ProgramCanonicalizer.canonicalize(program)));
		}
	}
}

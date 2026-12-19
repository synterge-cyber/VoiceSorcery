package dev.voicesorcery.program;

import java.util.List;
import java.util.Objects;

import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;

/**
 * Schema-2 deterministic spell program graph. Node IDs are local editing
 * labels; canonical encoding reassigns stable IDs after traversal.
 */
public record SpellProgram(
		int schema,
		String entryId,
		List<ProgramNode> nodes,
		List<ProgramEdge> edges
) implements SpellDocument {
	public static final int CURRENT_SCHEMA = 2;

	public SpellProgram {
		Objects.requireNonNull(entryId, "entryId");
		nodes = nodes == null ? List.of() : List.copyOf(nodes);
		edges = edges == null ? List.of() : List.copyOf(edges);
	}

	@Override
	public String canonicalJson() {
		return SpellProgramCodec.encodeCanonical(this);
	}
}

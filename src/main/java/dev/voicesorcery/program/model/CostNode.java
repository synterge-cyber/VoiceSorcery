package dev.voicesorcery.program.model;

import java.util.Objects;

public record CostNode(
		String id,
		CostKind kind,
		double amount
) implements ProgramNode {
	public CostNode {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(kind, "kind");
	}

	public static CostNode of(String id, CostKind kind, double amount) {
		return new CostNode(id, kind, amount);
	}

	public CostNode withId(String newId) {
		return new CostNode(newId, kind, amount);
	}

	@Override
	public NodeCategory category() {
		return NodeCategory.COST;
	}
}

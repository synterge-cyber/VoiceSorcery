package dev.voicesorcery.program.model;

import java.util.Objects;

public record TriggerNode(
		String id,
		TriggerKind kind,
		int maxFires,
		int durationTicks,
		double absorptionHp
) implements ProgramNode {
	public TriggerNode {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(kind, "kind");
	}

	public static TriggerNode of(String id, TriggerKind kind, int maxFires) {
		return new TriggerNode(id, kind, maxFires, 0, 0.0);
	}

	public TriggerNode withId(String newId) {
		return new TriggerNode(newId, kind, maxFires, durationTicks, absorptionHp);
	}

	@Override
	public NodeCategory category() {
		return NodeCategory.TRIGGER;
	}
}

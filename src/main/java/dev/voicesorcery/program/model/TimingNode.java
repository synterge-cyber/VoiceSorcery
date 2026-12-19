package dev.voicesorcery.program.model;

import java.util.Objects;

public record TimingNode(
		String id,
		TimingKind kind,
		int ticks,
		int durationTicks,
		int intervalTicks,
		int count
) implements ProgramNode {
	public TimingNode {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(kind, "kind");
	}

	public static TimingNode instant(String id) {
		return new TimingNode(id, TimingKind.INSTANT, 0, 0, 0, 1);
	}

	public static TimingNode charge(String id, int ticks) {
		return new TimingNode(id, TimingKind.CHARGE, ticks, 0, 0, 1);
	}

	public static TimingNode repeat(String id, int count, int intervalTicks) {
		return new TimingNode(id, TimingKind.REPEAT, 0, 0, intervalTicks, count);
	}

	public static TimingNode persist(String id, int durationTicks, int intervalTicks) {
		return new TimingNode(id, TimingKind.PERSIST, 0, durationTicks, intervalTicks, 1);
	}

	public static TimingNode delay(String id, int ticks) {
		return new TimingNode(id, TimingKind.DELAY, ticks, 0, 0, 1);
	}

	public TimingNode withId(String newId) {
		return new TimingNode(newId, kind, ticks, durationTicks, intervalTicks, count);
	}

	@Override
	public NodeCategory category() {
		return NodeCategory.TIMING;
	}
}

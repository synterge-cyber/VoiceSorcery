package dev.voicesorcery.program.model;

import java.util.Objects;

/**
 * Emitter node. Fields are explicit typed parameters shared by codec,
 * validator, compiler, and runtime. Unused fields stay at their defaults.
 */
public record EmitterNode(
		String id,
		EmitterKind kind,
		double speed,
		int lifetimeTicks,
		int maxTargets,
		double falloff,
		double range,
		double hitRadius,
		double halfAngleDegrees,
		int count,
		double spacing,
		double height,
		double width,
		double radius,
		double distance,
		int splitChildren,
		int chainJumps,
		double detonateRadius,
		int aftershockDelayTicks,
		double aftershockPotency,
		boolean cantrip
) implements ProgramNode {
	public EmitterNode {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(kind, "kind");
	}

	public static EmitterNode simple(String id, EmitterKind kind) {
		return new EmitterNode(id, kind, 0.0, 0, 1, 1.0, 0.0, 0.0, 0.0, 1, 0.0, 0.0, 0.0, 0.0, 0.0,
				0, 0, 0.0, 0, 0.0, false);
	}

	public EmitterNode withId(String newId) {
		return new EmitterNode(newId, kind, speed, lifetimeTicks, maxTargets, falloff, range, hitRadius,
				halfAngleDegrees, count, spacing, height, width, radius, distance, splitChildren, chainJumps,
				detonateRadius, aftershockDelayTicks, aftershockPotency, cantrip);
	}

	@Override
	public NodeCategory category() {
		return NodeCategory.EMITTER;
	}
}

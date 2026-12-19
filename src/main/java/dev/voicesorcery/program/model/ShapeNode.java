package dev.voicesorcery.program.model;

import java.util.Objects;

public record ShapeNode(
		String id,
		ShapeKind kind,
		double radius,
		double range,
		double halfAngleDegrees,
		double length,
		double width,
		String directionMode
) implements ProgramNode {
	public ShapeNode {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(kind, "kind");
		if (directionMode == null) {
			directionMode = "aim";
		}
	}

	public static ShapeNode simple(String id, ShapeKind kind) {
		return new ShapeNode(id, kind, 0.0, 0.0, 0.0, 0.0, 0.0, "aim");
	}

	public ShapeNode withId(String newId) {
		return new ShapeNode(newId, kind, radius, range, halfAngleDegrees, length, width, directionMode);
	}

	@Override
	public NodeCategory category() {
		return NodeCategory.SHAPE;
	}
}

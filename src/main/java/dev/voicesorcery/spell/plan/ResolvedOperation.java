package dev.voicesorcery.spell.plan;

import java.util.Objects;

import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.ShapeKind;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable resolved operation snapshot consumed by preview, cost and
 * execution. Continuous authored values survive as numbers; technical limits
 * have already been applied and reported through the enclosing plan notes.
 */
public record ResolvedOperation(
		String nodeId,
		@Nullable String shapeNodeId,
		EmitterKind emitter,
		ShapeKind shape,
		double radius,
		double requestedRadius,
		double range,
		double halfAngleDegrees,
		double length,
		double width,
		int count,
		double spacing,
		int lifetimeTicks,
		int durationTicks,
		int intervalTicks,
		int repeatCount,
		int maxTargets,
		double detonateRadius,
		ResolvedBurst burst,
		@Nullable Identifier effect,
		@Nullable Identifier mutation,
		double potency,
		double visualMagnitude
) {
	public ResolvedOperation {
		Objects.requireNonNull(nodeId, "nodeId");
		radius = finiteNonNegative(radius);
		requestedRadius = finiteNonNegative(requestedRadius);
		range = finiteNonNegative(range);
		halfAngleDegrees = finiteNonNegative(halfAngleDegrees);
		length = finiteNonNegative(length);
		width = finiteNonNegative(width);
		count = Math.max(1, count);
		spacing = finiteNonNegative(spacing);
		lifetimeTicks = Math.max(0, lifetimeTicks);
		durationTicks = Math.max(0, durationTicks);
		intervalTicks = Math.max(0, intervalTicks);
		repeatCount = Math.max(1, repeatCount);
		maxTargets = Math.max(1, maxTargets);
		detonateRadius = finiteNonNegative(detonateRadius);
		if (burst == null) {
			burst = ResolvedBurst.disabled();
		}
		potency = Double.isFinite(potency) && potency > 0.0 ? potency : 1.0;
		visualMagnitude = Double.isFinite(visualMagnitude) && visualMagnitude > 0.0 ? visualMagnitude : 1.0;
	}

	public boolean isSingleTarget() {
		return switch (shape) {
			case POINT, SEEK -> true;
			case SELF -> radius <= 0.0 && !burst.enabled();
			case LINE -> maxTargets <= 1 && !burst.enabled();
			case CONE -> maxTargets <= 1 && !burst.enabled();
			case SPHERE, ZONE -> false;
		};
	}

	public String targetingPolicy() {
		if (isSingleTarget()) {
			return "single-target";
		}
		return switch (shape) {
			case SPHERE, ZONE, SELF -> "all eligible targets in area (deterministic distance/UUID order)";
			case CONE -> "forward cone up to authored count " + maxTargets;
			case LINE -> "line up to authored count " + maxTargets;
			case POINT, SEEK -> "single target";
		};
	}

	public String describeValues() {
		StringBuilder sb = new StringBuilder();
		sb.append(emitter == null ? "spell" : emitter.name().toLowerCase(java.util.Locale.ROOT));
		sb.append(' ').append(shape == null ? "point" : shape.name().toLowerCase(java.util.Locale.ROOT));
		if (radius > 0.0) {
			sb.append(", radius ").append(format(radius)).append(" blocks");
		}
		if (range > 0.0) {
			sb.append(", range ").append(format(range)).append(" blocks");
		}
		if (halfAngleDegrees > 0.0) {
			sb.append(", angle ").append(format(halfAngleDegrees)).append(" deg");
		}
		if (length > 0.0) {
			sb.append(", length ").append(format(length)).append(" blocks");
		}
		if (count > 1) {
			sb.append(", count ").append(count);
		}
		if (spacing > 0.0 && emitter == EmitterKind.SKYFALL) {
			sb.append(", spacing ").append(format(spacing)).append(" blocks");
		}
		if (durationTicks > 0) {
			sb.append(", duration ").append(durationTicks).append(" ticks");
		}
		if (intervalTicks > 0) {
			sb.append(", interval ").append(intervalTicks).append(" ticks");
		}
		if (repeatCount > 1) {
			sb.append(", repeats ").append(repeatCount);
		}
		if (potency != 1.0 && effect != null) {
			sb.append(", potency ").append(format(potency));
		}
		if (burst.enabled()) {
			sb.append("; Impact burst: ").append(format(burst.radius())).append(" blocks");
		}
		return sb.toString();
	}

	static double finiteNonNegative(double value) {
		return Double.isFinite(value) && value > 0.0 ? value : 0.0;
	}

	static String format(double value) {
		if (value == Math.rint(value) && Math.abs(value) < 1.0E15) {
			return String.valueOf((long) value);
		}
		return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
	}
}

package dev.voicesorcery.spell.geometry;

import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Quake pulse shape and containment. Default shape is a sphere centered
 * at the Form's impact point with radius from the shared area-radius formula;
 * the Fault Line mutation switches to a directed corridor using the configured
 * line length and width.
 */
public final class QuakePulse {
	private static final Vec3 FALLBACK_DIRECTION = new Vec3(0.0, 0.0, 1.0);
	private static final double EPSILON = 1.0E-9;

	public enum Shape {
		SPHERE,
		FAULT_LINE
	}

	public record Pulse(
			Shape shape,
			Vec3 center,
			Vec3 direction,
			double radius,
			double length,
			double halfWidth
	) {
		public Pulse {
			Objects.requireNonNull(shape, "shape");
			Objects.requireNonNull(center, "center");
			direction = normalize(direction);
			radius = sanitize(radius);
			length = sanitize(length);
			halfWidth = sanitize(halfWidth);
		}

		public FaultLineGeometry.Corridor corridor() {
			return FaultLineGeometry.corridorFromHalfWidth(center, direction, length, halfWidth);
		}

		public AABB queryBox() {
			if (shape == Shape.FAULT_LINE) {
				return corridor().queryBox(2.0);
			}
			return new AABB(center, center).inflate(radius + 2.0);
		}

		public boolean contains(Vec3 targetCenter, double targetWidth, @Nullable AABB targetBox) {
			if (targetCenter == null) {
				return false;
			}
			if (shape == Shape.FAULT_LINE) {
				if (targetBox != null) {
					return corridor().intersects(targetBox);
				}
				double reach = halfWidth + Math.max(0.0, targetWidth) * 0.5;
				return FaultLineGeometry.pointToSegmentDistanceSquared(targetCenter, center, corridor().end())
						<= reach * reach + EPSILON;
			}
			if (radius <= 0.0) {
				return false;
			}
			double reach = radius + Math.max(0.0, targetWidth) * 0.5;
			return targetCenter.distanceToSqr(center) <= reach * reach + EPSILON;
		}

		public boolean contains(Vec3 targetCenter, double targetWidth) {
			return contains(targetCenter, targetWidth, null);
		}

		public boolean contains(AABB targetBox) {
			if (targetBox == null) {
				return false;
			}
			if (shape == Shape.FAULT_LINE) {
				return corridor().intersects(targetBox);
			}
			Vec3 boxCenter = targetBox.getCenter();
			double width = Math.max(targetBox.getXsize(), targetBox.getZsize());
			return contains(boxCenter, width, null);
		}
	}

	private QuakePulse() {
	}

	public static Pulse of(SpellContext context, Vec3 center, Vec3 direction) {
		return forBlueprint(context.blueprint(), context.config(), center, direction);
	}

	public static Pulse forBlueprint(Blueprint blueprint, ServerConfig config, Vec3 center, Vec3 direction) {
		Objects.requireNonNull(blueprint, "blueprint");
		Objects.requireNonNull(config, "config");
		Objects.requireNonNull(center, "center");
		Vec3 dir = normalize(direction);
		double radius = EffectApplier.areaRadius(blueprint, config);
		boolean hasDetonate = blueprint.modifiers().contains(WordRegistry.DETONATE);
		if (MutationRegistry.FAULT_LINE.equals(blueprint.mutation())) {
			int index = Math.max(0, Math.min(config.spells.quakeFaultLineLengths.length - 1, blueprint.sizeLevel()));
			double length = config.spells.quakeFaultLineLengths[index];
			double halfWidth = config.spells.quakeFaultLineWidth * 0.5;
			if (hasDetonate) {
				halfWidth += config.spells.detonateBonusRadius;
			}
			return new Pulse(Shape.FAULT_LINE, center, dir, radius, length, halfWidth);
		}
		return new Pulse(Shape.SPHERE, center, dir, radius, 0.0, 0.0);
	}

	public static boolean isFaultLine(Blueprint blueprint) {
		return blueprint != null && MutationRegistry.FAULT_LINE.equals(blueprint.mutation());
	}

	private static Vec3 normalize(@Nullable Vec3 direction) {
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return FALLBACK_DIRECTION;
		}
		return direction.normalize();
	}

	private static double sanitize(double value) {
		return Double.isFinite(value) && value > 0.0 ? value : 0.0;
	}
}

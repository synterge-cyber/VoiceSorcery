package dev.voicesorcery.spell.geometry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Cone geometry: distance, half-angle with target-width tolerance, and
 * deterministic (distanceSquared, UUID) ordering. Runtime callers supply the
 * block line-of-sight predicate and enforce entity/candidate caps.
 */
public final class ConeGeometry {
	private static final double EPSILON = 1.0E-9;
	private static final Vec3 FALLBACK_DIRECTION = new Vec3(0.0, 0.0, 1.0);

	public record Target(UUID id, Vec3 center, double width) {
		public Target {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(center, "center");
			width = Double.isFinite(width) && width > 0.0 ? width : 0.0;
		}
	}

	private ConeGeometry() {
	}

	public static Vec3 normalizeDirection(@Nullable Vec3 direction) {
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return FALLBACK_DIRECTION;
		}
		return direction.normalize();
	}

	/** Angular tolerance contributed by the target's half-width at a distance. */
	public static double widthToleranceRadians(double distance, double width) {
		double safeDistance = Math.max(0.1, distance);
		double safeWidth = Double.isFinite(width) && width > 0.0 ? width : 0.0;
		double ratio = Math.min(1.0, (safeWidth * 0.5) / safeDistance);
		return Math.asin(Math.max(0.0, ratio));
	}

	/** Angle between the look direction and the origin-to-center vector. */
	public static double angleRadians(Vec3 origin, Vec3 direction, Vec3 center) {
		Vec3 dir = normalizeDirection(direction);
		Vec3 offset = center.subtract(origin);
		double lengthSq = offset.lengthSqr();
		if (lengthSq < 1.0E-12) {
			return 0.0;
		}
		double dot = offset.dot(dir) / Math.sqrt(lengthSq);
		double clamped = Math.max(-1.0, Math.min(1.0, dot));
		return Math.acos(clamped);
	}

	public static boolean isEligible(
			Vec3 origin,
			Vec3 direction,
			double range,
			double halfAngleRadians,
			Target target
	) {
		if (origin == null || direction == null || target == null || target.center() == null) {
			return false;
		}
		if (!Double.isFinite(range) || range <= 0.0 || !Double.isFinite(halfAngleRadians)) {
			return false;
		}
		Vec3 dir = normalizeDirection(direction);
		if (dir.lengthSqr() < 1.0E-8) {
			return false;
		}
		Vec3 offset = target.center().subtract(origin);
		double distance = offset.length();
		if (distance > range + target.width() * 0.5 + EPSILON) {
			return false;
		}
		double angle = distance < 1.0E-6 ? 0.0 : angleRadians(origin, dir, target.center());
		double allowed = Math.max(0.0, halfAngleRadians) + widthToleranceRadians(distance, target.width());
		return angle <= allowed + EPSILON;
	}

	/**
	 * Deterministic cone selection. Returns the nearest targets by
	 * (distanceSquared, UUID) after range/angle/line-of-sight checks.
	 */
	public static List<Target> selectTargets(
			Vec3 origin,
			Vec3 direction,
			double range,
			double halfAngleRadians,
			List<Target> candidates,
			int candidateCap,
			int maxTargets,
			@Nullable Predicate<Target> lineOfSight
	) {
		if (origin == null || direction == null || candidates == null
				|| candidateCap <= 0 || maxTargets <= 0) {
			return List.of();
		}
		List<ScoredTarget> sorted = new ArrayList<>();
		for (Target target : candidates) {
			if (target == null || target.id() == null || target.center() == null) {
				continue;
			}
			double distanceSq = target.center().distanceToSqr(origin);
			if (Double.isFinite(distanceSq)) {
				sorted.add(new ScoredTarget(target, distanceSq));
			}
		}
		sorted.sort(Comparator
				.comparingDouble(ScoredTarget::distanceSquared)
				.thenComparing(entry -> entry.target().id()));

		List<Target> selected = new ArrayList<>();
		Set<UUID> seen = new HashSet<>();
		int evaluated = 0;
		for (ScoredTarget entry : sorted) {
			if (evaluated >= candidateCap || selected.size() >= maxTargets) {
				break;
			}
			evaluated++;
			Target target = entry.target();
			if (seen.contains(target.id())) {
				continue;
			}
			if (!isEligible(origin, direction, range, halfAngleRadians, target)) {
				continue;
			}
			if (lineOfSight != null && !lineOfSight.test(target)) {
				continue;
			}
			seen.add(target.id());
			selected.add(target);
		}
		return selected;
	}

	/** Bounded world query box enclosing the forward cone sweep. */
	public static AABB queryBox(
			Vec3 origin,
			Vec3 direction,
			double range,
			double halfAngleRadians,
			double padding
	) {
		Vec3 dir = normalizeDirection(direction);
		double safeRange = Math.max(0.0, Double.isFinite(range) ? range : 0.0);
		double clampedAngle = Math.max(0.0, Math.min(Math.PI * 0.5, halfAngleRadians));
		Vec3 end = origin.add(dir.scale(safeRange));
		double lateral = safeRange * Math.sin(clampedAngle) + Math.max(0.0, padding);
		return new AABB(origin, end).inflate(lateral);
	}

	/** Convenience distance helper used by tests and callers. */
	public static Optional<Double> angleDegrees(Vec3 origin, Vec3 direction, Vec3 center) {
		if (origin == null || center == null) {
			return Optional.empty();
		}
		return Optional.of(Math.toDegrees(angleRadians(origin, direction, center)));
	}

	private record ScoredTarget(Target target, double distanceSquared) {
	}
}

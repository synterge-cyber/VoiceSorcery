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
 * Pure Beam geometry: loaded-ray clipping, segment/AABB intersection, and
 * deterministic target ordering by (projected distance along the ray, UUID).
 * No world access or chunk loading lives here.
 */
public final class BeamGeometry {
	private static final double EPSILON = 1.0E-7;
	private static final Vec3 FALLBACK_DIRECTION = new Vec3(0.0, 0.0, 1.0);

	public record Target(UUID id, Vec3 center, AABB boundingBox) {
		public Target {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(boundingBox, "boundingBox");
			center = center == null ? boundingBox.getCenter() : center;
		}
	}

	public record Hit(UUID id, double projectedDistance, double hitDistance) {
	}

	private BeamGeometry() {
	}

	public static Vec3 normalizeDirection(@Nullable Vec3 direction) {
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return FALLBACK_DIRECTION;
		}
		return direction.normalize();
	}

	/**
	 * Entry distance of the segment [start, end] into the axis-aligned box, if
	 * any. Returns an empty optional when the segment misses the box.
	 */
	public static Optional<Double> intersectSegmentAabb(Vec3 start, Vec3 end, AABB box) {
		if (start == null || end == null || box == null) {
			return Optional.empty();
		}
		Vec3 delta = end.subtract(start);
		double[] origin = { start.x, start.y, start.z };
		double[] direction = { delta.x, delta.y, delta.z };
		double[] min = { box.minX, box.minY, box.minZ };
		double[] max = { box.maxX, box.maxY, box.maxZ };
		double tMin = 0.0;
		double tMax = 1.0;
		for (int axis = 0; axis < 3; axis++) {
			double d = direction[axis];
			double s = origin[axis];
			if (Math.abs(d) < 1.0E-12) {
				if (s < min[axis] - EPSILON || s > max[axis] + EPSILON) {
					return Optional.empty();
				}
				continue;
			}
			double t1 = (min[axis] - s) / d;
			double t2 = (max[axis] - s) / d;
			if (t1 > t2) {
				double swap = t1;
				t1 = t2;
				t2 = swap;
			}
			tMin = Math.max(tMin, t1);
			tMax = Math.min(tMax, t2);
			if (tMin > tMax + EPSILON) {
				return Optional.empty();
			}
		}
		double clamped = Math.max(0.0, Math.min(1.0, tMin));
		return Optional.of(delta.length() * clamped);
	}

	/** Clips a requested beam length to a block-hit location when present. */
	public static double clipToBlockHit(
			Vec3 origin,
			Vec3 direction,
			double maxLength,
			@Nullable Vec3 blockHitLocation
	) {
		double length = Math.max(0.0, maxLength);
		if (blockHitLocation == null) {
			return length;
		}
		Vec3 dir = normalizeDirection(direction);
		double projected = blockHitLocation.subtract(origin).dot(dir);
		if (!Double.isFinite(projected)) {
			return length;
		}
		return Math.max(0.0, Math.min(length, projected));
	}

	/** Steps along the ray and stops at the first unloaded chunk position. */
	public static double loadedRayLength(
			Predicate<Vec3> isLoaded,
			Vec3 origin,
			Vec3 direction,
			double maxLength,
			double step
	) {
		if (isLoaded == null || origin == null || maxLength <= 0.0 || !Double.isFinite(maxLength)) {
			return 0.0;
		}
		if (!isLoaded.test(origin)) {
			return 0.0;
		}
		Vec3 dir = normalizeDirection(direction);
		double stride = Double.isFinite(step) && step > 0.0 ? step : 0.5;
		double lastLoaded = 0.0;
		for (double distance = stride; distance < maxLength; distance += stride) {
			if (!isLoaded.test(origin.add(dir.scale(distance)))) {
				return Math.min(lastLoaded, maxLength);
			}
			lastLoaded = distance;
		}
		if (!isLoaded.test(origin.add(dir.scale(maxLength)))) {
			return Math.min(lastLoaded, maxLength);
		}
		return maxLength;
	}

	/**
	 * Deterministic beam selection. Candidates are sorted by projected distance
	 * then UUID; at most candidateCap candidates are inspected and at most
	 * maxTargets unique hits are returned. The ray length must already be
	 * clipped to loaded chunks and any blocking solid block.
	 */
	public static List<Hit> selectTargets(
			Vec3 origin,
			Vec3 direction,
			double rayLength,
			double hitRadius,
			List<Target> candidates,
			int candidateCap,
			int maxTargets
	) {
		if (origin == null || candidates == null || rayLength <= 0.0 || maxTargets <= 0 || candidateCap <= 0) {
			return List.of();
		}
		Vec3 dir = normalizeDirection(direction);
		double length = Math.max(0.0, rayLength);
		double radius = Math.max(0.0, Double.isFinite(hitRadius) ? hitRadius : 0.0);
		Vec3 end = origin.add(dir.scale(length));
		List<ProjectedTarget> projected = new ArrayList<>();
		for (Target target : candidates) {
			if (target == null || target.id() == null || target.center() == null || target.boundingBox() == null) {
				continue;
			}
			double projection = target.center().subtract(origin).dot(dir);
			if (!Double.isFinite(projection)) {
				continue;
			}
			double clampedProjection = Math.max(0.0, Math.min(length, projection));
			projected.add(new ProjectedTarget(target, clampedProjection));
		}
		projected.sort(Comparator
				.comparingDouble(ProjectedTarget::projectedDistance)
				.thenComparing(entry -> entry.target().id()));

		List<Hit> hits = new ArrayList<>();
		Set<UUID> seen = new HashSet<>();
		int evaluated = 0;
		for (ProjectedTarget entry : projected) {
			if (evaluated >= candidateCap || hits.size() >= maxTargets) {
				break;
			}
			evaluated++;
			Target target = entry.target();
			if (seen.contains(target.id())) {
				continue;
			}
			AABB inflated = target.boundingBox().inflate(radius);
			Optional<Double> intersection = intersectSegmentAabb(origin, end, inflated);
			if (intersection.isEmpty()) {
				continue;
			}
			seen.add(target.id());
			hits.add(new Hit(target.id(), entry.projectedDistance(), intersection.get()));
		}
		return hits;
	}

	private record ProjectedTarget(Target target, double projectedDistance) {
	}
}

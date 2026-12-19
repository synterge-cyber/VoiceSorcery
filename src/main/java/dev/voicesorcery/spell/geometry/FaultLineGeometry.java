package dev.voicesorcery.spell.geometry;

import java.util.Objects;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Fault Line corridor geometry: a bounded directed segment from the
 * impact center with a half-width capsule tested against target bounding
 * boxes. All math is deterministic and world-free.
 */
public final class FaultLineGeometry {
	private static final Vec3 FALLBACK_DIRECTION = new Vec3(0.0, 0.0, 1.0);
	private static final int SEARCH_ITERATIONS = 64;
	private static final double EPSILON = 1.0E-9;

	public record Corridor(Vec3 start, Vec3 direction, double length, double halfWidth) {
		public Corridor {
			Objects.requireNonNull(start, "start");
			direction = normalize(direction);
			length = Math.max(0.0, Double.isFinite(length) ? length : 0.0);
			halfWidth = Math.max(0.0, Double.isFinite(halfWidth) ? halfWidth : 0.0);
		}

		public Vec3 end() {
			return start.add(direction.scale(length));
		}

		public AABB queryBox(double padding) {
			double pad = Math.max(0.0, Double.isFinite(padding) ? padding : 0.0);
			return new AABB(start, end()).inflate(halfWidth + pad);
		}

		public boolean intersects(AABB box) {
			return box != null && intersectsSegment(start, end(), halfWidth, box);
		}
	}

	private FaultLineGeometry() {
	}

	private static Vec3 normalize(@Nullable Vec3 direction) {
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return FALLBACK_DIRECTION;
		}
		return direction.normalize();
	}

	/** Builds a corridor whose configured width is the full corridor width. */
	public static Corridor corridor(Vec3 center, Vec3 direction, double length, double width) {
		double fullWidth = Double.isFinite(width) && width > 0.0 ? width : 0.0;
		return new Corridor(center, direction, length, fullWidth * 0.5);
	}

	public static Corridor corridorFromHalfWidth(Vec3 center, Vec3 direction, double length, double halfWidth) {
		return new Corridor(center, direction, length, halfWidth);
	}

	/** Capsule-vs-AABB test using exact segment/AABB clipping plus a distance bound. */
	public static boolean intersectsSegment(Vec3 start, Vec3 end, double radius, AABB box) {
		if (start == null || end == null || box == null) {
			return false;
		}
		double safeRadius = Math.max(0.0, Double.isFinite(radius) ? radius : 0.0);
		if (box.contains(start) || box.contains(end)) {
			return true;
		}
		if (BeamGeometry.intersectSegmentAabb(start, end, box).isPresent()) {
			return true;
		}
		return minDistanceSquared(start, end, box) <= safeRadius * safeRadius + EPSILON;
	}

	/**
	 * Minimum squared distance between a segment and an AABB. The point-to-box
	 * distance is convex along the segment, so a fixed-count ternary search
	 * finds the global minimum deterministically without randomness.
	 */
	public static double minDistanceSquared(Vec3 start, Vec3 end, AABB box) {
		double best = Math.min(pointToBoxDistanceSquared(start, box), pointToBoxDistanceSquared(end, box));
		double low = 0.0;
		double high = 1.0;
		for (int i = 0; i < SEARCH_ITERATIONS; i++) {
			double first = low + (high - low) / 3.0;
			double second = high - (high - low) / 3.0;
			double firstDistance = pointToBoxDistanceSquared(lerp(start, end, first), box);
			double secondDistance = pointToBoxDistanceSquared(lerp(start, end, second), box);
			if (firstDistance <= secondDistance) {
				high = second;
			} else {
				low = first;
			}
		}
		double middle = pointToBoxDistanceSquared(lerp(start, end, (low + high) * 0.5), box);
		return Math.min(best, middle);
	}

	public static double pointToBoxDistanceSquared(Vec3 point, AABB box) {
		double dx = axisDistance(point.x, box.minX, box.maxX);
		double dy = axisDistance(point.y, box.minY, box.maxY);
		double dz = axisDistance(point.z, box.minZ, box.maxZ);
		return dx * dx + dy * dy + dz * dz;
	}

	public static double pointToSegmentDistanceSquared(Vec3 point, Vec3 start, Vec3 end) {
		Vec3 segment = end.subtract(start);
		double lengthSq = segment.lengthSqr();
		if (lengthSq < 1.0E-12) {
			return point.distanceToSqr(start);
		}
		double t = Math.max(0.0, Math.min(1.0, point.subtract(start).dot(segment) / lengthSq));
		return point.distanceToSqr(start.add(segment.scale(t)));
	}

	private static double axisDistance(double value, double min, double max) {
		if (value < min) {
			return min - value;
		}
		if (value > max) {
			return value - max;
		}
		return 0.0;
	}

	private static Vec3 lerp(Vec3 start, Vec3 end, double t) {
		return start.add(end.subtract(start).scale(t));
	}
}

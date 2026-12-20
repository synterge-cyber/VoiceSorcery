package dev.voicesorcery.spell.geometry;

import net.minecraft.world.phys.Vec3;

/**
 * Deterministic Skyfall volley layout and schedule. {@code spacing} is the
 * distance in blocks between adjacent impact centers on a ring around the aim
 * point; the temporal cadence is fixed at a safe interval so separate scheduled
 * impacts never suppress each other through vanilla hurt cooldowns.
 */
public final class SkyfallGeometry {
	/** Ticks between consecutive scheduled Skyfall impacts. */
	public static final int IMPACT_INTERVAL_TICKS = 10;
	/** Extra ticks a Skyfall-delivered Vortex keeps pulling after the last impact. */
	public static final int VORTEX_FIELD_LINGER_TICKS = 20;
	/** Technical bound on the ring radius so volleys stay near the aim point. */
	public static final double MAX_RING_RADIUS_BLOCKS = 16.0;

	private SkyfallGeometry() {
	}

	/**
	 * Total lifetime of the continuous Vortex pull field created by a
	 * Skyfall+Vortex volley: covers every impact plus a short linger.
	 */
	public static int vortexFieldDurationTicks(int count) {
		int safeCount = Math.max(1, count);
		return (safeCount - 1) * IMPACT_INTERVAL_TICKS + VORTEX_FIELD_LINGER_TICKS;
	}

	/** Number of pull pulses including the immediate pulse at tick zero. */
	public static int vortexFieldPulseCount(int count) {
		return vortexFieldDurationTicks(count) / IMPACT_INTERVAL_TICKS + 1;
	}

	/** Scheduled pull tasks excluding the immediate tick-zero pulse. */
	public static int vortexFieldScheduledPulseCount(int count) {
		return Math.max(0, vortexFieldPulseCount(count) - 1);
	}

	/** Scheduled task estimate for a Skyfall volley, including vortex field pulses. */
	public static int scheduledTaskCount(int count, boolean vortexField) {
		int safeCount = Math.max(1, count);
		int impactTasks = safeCount - 1;
		return vortexField ? impactTasks + vortexFieldScheduledPulseCount(safeCount) : impactTasks;
	}

	/**
	 * Ring radius whose adjacent chord length equals {@code spacing} blocks,
	 * clamped to {@link #MAX_RING_RADIUS_BLOCKS}. A single impact has radius 0.
	 */
	public static double ringRadius(int count, double spacing) {
		int safeCount = Math.max(1, count);
		if (safeCount <= 1) {
			return 0.0;
		}
		double safeSpacing = Double.isFinite(spacing) ? Math.max(0.0, spacing) : 0.0;
		if (safeSpacing <= 0.0) {
			return 0.0;
		}
		double radius = safeSpacing / (2.0 * Math.sin(Math.PI / safeCount));
		if (!Double.isFinite(radius)) {
			return MAX_RING_RADIUS_BLOCKS;
		}
		return Math.min(MAX_RING_RADIUS_BLOCKS, radius);
	}

	/** Deterministic impact point for {@code index} in a volley centered on {@code aim}. */
	public static Vec3 impactPoint(Vec3 aim, int index, int count, double spacing) {
		Vec3 center = aim == null ? Vec3.ZERO : aim;
		int safeCount = Math.max(1, count);
		if (safeCount <= 1) {
			return center;
		}
		double radius = ringRadius(safeCount, spacing);
		if (radius <= 0.0) {
			return center;
		}
		int safeIndex = Math.floorMod(index, safeCount);
		double angle = Math.PI * 2.0 * safeIndex / safeCount;
		return center.add(Math.cos(angle) * radius, 0.0, Math.sin(angle) * radius);
	}

	/** Impact offset relative to the aim point, shared by server hits and client visuals. */
	public static Vec3 impactOffset(int index, int count, double spacing) {
		return impactPoint(Vec3.ZERO, index, count, spacing);
	}
}

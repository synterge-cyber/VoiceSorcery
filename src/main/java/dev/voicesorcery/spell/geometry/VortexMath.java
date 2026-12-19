package dev.voicesorcery.spell.geometry;

import dev.voicesorcery.config.ServerConfig;

import net.minecraft.world.phys.Vec3;

/**
 * Pure deterministic Vortex pull formulas shared by runtime, previews, and
 * unit tests. No randomness, block access, or chunk loading lives here.
 */
public final class VortexMath {
	/** Hard displacement ceiling per application step, in blocks. */
	public static final double MAX_STEP_DISPLACEMENT = 2.5;
	/** Maximum fraction of pull removed by knockback resistance. */
	public static final double MAX_RESISTANCE_FRACTION = 0.9;
	/** Bounded vertical component fraction used by Collapse. */
	public static final double COLLAPSE_VERTICAL_FRACTION = 0.25;

	private VortexMath() {
	}

	public record Profile(double radius, double strength, double verticalFraction, boolean collapse, boolean crush) {
	}

	public record Pull(Vec3 displacement, double distance, boolean moved) {
		public static Pull none() {
			return new Pull(Vec3.ZERO, 0.0, false);
		}
	}

	public static Profile profile(ServerConfig.Spells spells, double baseRadius, boolean collapse, boolean crush) {
		ServerConfig.Spells safe = spells == null ? new ServerConfig.Spells() : spells;
		double radius = effectiveRadius(baseRadius, collapse, safe);
		double strength = Math.max(0.0, finiteNonNegative(safe.vortexPullStrength,
				new ServerConfig.Spells().vortexPullStrength));
		if (collapse) {
			strength += Math.max(0.0, finiteNonNegative(safe.vortexCollapseStrengthBonus,
					new ServerConfig.Spells().vortexCollapseStrengthBonus));
		}
		return new Profile(radius, strength, collapse ? COLLAPSE_VERTICAL_FRACTION : 0.0, collapse, crush);
	}

	/** Collapse widens the pull radius by the configured bounded bonus. */
	public static double effectiveRadius(double baseRadius, boolean collapse, ServerConfig.Spells spells) {
		if (!Double.isFinite(baseRadius) || baseRadius <= 0.0) {
			return 0.0;
		}
		double base = baseRadius;
		if (!collapse || spells == null) {
			return base;
		}
		double bonus = finiteNonNegative(spells.vortexCollapseRadiusBonus,
				new ServerConfig.Spells().vortexCollapseRadiusBonus);
		return Math.min(ServerConfig.HARD_MAX_AREA_RADIUS_CAP, base + bonus);
	}

	/** Knockback resistance reduces displacement deterministically, never below 10%. */
	public static double resistanceFactor(double knockbackResistance) {
		if (!Double.isFinite(knockbackResistance)) {
			return 1.0 - MAX_RESISTANCE_FRACTION;
		}
		if (knockbackResistance <= 0.0) {
			return 1.0;
		}
		return 1.0 - Math.min(MAX_RESISTANCE_FRACTION, knockbackResistance);
	}

	/**
	 * Computes the per-step pull displacement toward {@code center}. Horizontal
	 * pulls are used normally; Collapse adds a bounded vertical component toward
	 * the center. Displacement is clamped by {@link #MAX_STEP_DISPLACEMENT}.
	 */
	public static Pull computePull(
			Vec3 targetCenter,
			Vec3 center,
			double strength,
			boolean collapse,
			double controlPower,
			double controlScale,
			double knockbackResistance
	) {
		if (targetCenter == null || center == null) {
			return Pull.none();
		}
		Vec3 toward = center.subtract(targetCenter);
		if (toward.lengthSqr() < 1.0E-10) {
			return Pull.none();
		}
		Vec3 horizontal = new Vec3(toward.x, 0.0, toward.z);
		if (horizontal.lengthSqr() < 1.0E-10) {
			return Pull.none();
		}
		double scaled = finiteNonNegative(strength, 0.0)
				* finiteNonNegative(controlPower, 0.0)
				* finiteNonNegative(controlScale, 0.0)
				* resistanceFactor(knockbackResistance);
		if (!Double.isFinite(scaled) || scaled <= 0.0) {
			return Pull.none();
		}
		Vec3 direction;
		if (collapse) {
			Vec3 full = new Vec3(toward.x / toward.length(), toward.y / toward.length(),
					toward.z / toward.length());
			double vertical = Math.max(-1.0, Math.min(1.0, full.y)) * COLLAPSE_VERTICAL_FRACTION;
			Vec3 flat = new Vec3(full.x, 0.0, full.z);
			if (flat.lengthSqr() < 1.0E-10) {
				return Pull.none();
			}
			flat = flat.normalize();
			direction = new Vec3(flat.x, vertical, flat.z);
			double length = direction.length();
			direction = length < 1.0E-10 ? flat : direction.scale(1.0 / length);
		} else {
			direction = horizontal.normalize();
		}
		double step = Math.min(MAX_STEP_DISPLACEMENT, scaled);
		Vec3 displacement = direction.scale(step);
		return new Pull(displacement, displacement.length(), step > 0.0);
	}

	/** Crush applies only when the actual bounded displacement reaches the configured minimum. */
	public static boolean qualifiesForCrush(double appliedDisplacement, ServerConfig.Spells spells) {
		if (!Double.isFinite(appliedDisplacement) || appliedDisplacement <= 0.0) {
			return false;
		}
		double minimum = spells == null ? new ServerConfig.Spells().vortexCrushMinDistance
				: finiteNonNegative(spells.vortexCrushMinDistance, new ServerConfig.Spells().vortexCrushMinDistance);
		return appliedDisplacement + 1.0E-9 >= minimum;
	}

	private static double finiteNonNegative(double value, double fallback) {
		return Double.isFinite(value) && value >= 0.0 ? value : fallback;
	}
}

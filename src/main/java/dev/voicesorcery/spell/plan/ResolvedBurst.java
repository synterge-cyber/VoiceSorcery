package dev.voicesorcery.spell.plan;

/** Resolved independent impact burst (Detonate-style secondary area). */
public record ResolvedBurst(
		boolean enabled,
		double radius,
		boolean excludeDirectHit,
		boolean requireLineOfSight
) {
	public ResolvedBurst {
		radius = Double.isFinite(radius) && radius > 0.0 ? radius : 0.0;
		if (radius <= 0.0) {
			enabled = false;
		}
	}

	public static ResolvedBurst disabled() {
		return new ResolvedBurst(false, 0.0, true, true);
	}

	public static ResolvedBurst of(double radius) {
		return radius > 0.0 ? new ResolvedBurst(true, radius, true, true) : disabled();
	}
}

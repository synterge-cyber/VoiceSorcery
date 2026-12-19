package dev.voicesorcery.program.compile;

/**
 * Immutable resolved cast cost plan shared by preview, persistence tooling and
 * runtime charging. {@code healthToll} is separate from Aether and is charged
 * once at cast start.
 */
public record CostPlan(
		int weight,
		int aetherCost,
		int channelTicks,
		int cooldownTicks,
		double healthToll,
		int chargeTicks
) {
	public CostPlan {
		weight = Math.max(0, weight);
		aetherCost = Math.max(0, aetherCost);
		channelTicks = Math.max(0, channelTicks);
		cooldownTicks = Math.max(0, cooldownTicks);
		healthToll = Double.isFinite(healthToll) && healthToll > 0.0 ? healthToll : 0.0;
		chargeTicks = Math.max(0, chargeTicks);
	}

	public CostPlan(int weight, int aetherCost, int channelTicks, int cooldownTicks) {
		this(weight, aetherCost, channelTicks, cooldownTicks, 0.0, 0);
	}

	public boolean hasHealthToll() {
		return healthToll > 0.0;
	}
}

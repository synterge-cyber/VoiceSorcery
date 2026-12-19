package dev.voicesorcery.program.compile;

/**
 * Shared Shout resolution metadata used by previews, HUD sync, and runtime.
 * Signatures and source JSON never include Shout state.
 */
public record ShoutProfile(
		boolean supported,
		String reason,
		int baseAetherCost,
		int shoutAetherCost,
		int baseCooldownTicks,
		int shoutCooldownTicks,
		int baseChannelTicks,
		int shoutChannelTicks,
		double radiusMultiplier,
		double rangeMultiplier,
		double coneAngleMultiplier,
		double knockbackMultiplier,
		int normalMaxTargets,
		double normalAreaBlocks,
		double normalExpectedDamage,
		int shoutMaxTargets,
		double shoutAreaBlocks,
		double shoutExpectedDamage
) {
	public ShoutProfile {
		reason = reason == null ? "" : reason;
		baseAetherCost = Math.max(0, baseAetherCost);
		shoutAetherCost = Math.max(0, shoutAetherCost);
		baseCooldownTicks = Math.max(0, baseCooldownTicks);
		shoutCooldownTicks = Math.max(0, shoutCooldownTicks);
		baseChannelTicks = Math.max(0, baseChannelTicks);
		shoutChannelTicks = Math.max(0, shoutChannelTicks);
	}
}

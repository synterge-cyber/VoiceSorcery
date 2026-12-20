package dev.voicesorcery.spell.plan;

import dev.voicesorcery.config.ServerConfig;

/**
 * Technical safety ceilings used by the resolved cast plan. These are not
 * balance values: they bound geometry, scans, scheduling, active plans and
 * packets so pathological input cannot exhaust the server. A configured
 * ceiling lower than absolute hard maxima is reported as an effective-value
 * note when it changes a resolved value.
 */
public record SpellLimits(
		double maxEffectRadius,
		int maxCandidateEntitiesPerScan,
		int maxScheduledTasks,
		int maxActivePlans,
		int maxTriggerDepth,
		int maxPacketBytes
) {
	public SpellLimits {
		maxEffectRadius = finiteNonNegative(maxEffectRadius, ServerConfig.HARD_MAX_TECHNICAL_EFFECT_RADIUS);
		if (maxEffectRadius <= 0.0) {
			maxEffectRadius = ServerConfig.HARD_MAX_TECHNICAL_EFFECT_RADIUS;
		}
		maxEffectRadius = Math.min(maxEffectRadius, ServerConfig.HARD_MAX_TECHNICAL_EFFECT_RADIUS);
		maxCandidateEntitiesPerScan = clampInt(maxCandidateEntitiesPerScan, 1,
				ServerConfig.HARD_MAX_TECHNICAL_CANDIDATE_SCAN);
		maxScheduledTasks = clampInt(maxScheduledTasks, 1, ServerConfig.HARD_MAX_TECHNICAL_SCHEDULED_TASKS);
		maxActivePlans = clampInt(maxActivePlans, 1, ServerConfig.HARD_MAX_TECHNICAL_ACTIVE_PLANS);
		maxTriggerDepth = clampInt(maxTriggerDepth, 1, ServerConfig.HARD_MAX_TECHNICAL_TRIGGER_DEPTH);
		maxPacketBytes = clampInt(maxPacketBytes, 1024, ServerConfig.HARD_MAX_TECHNICAL_PACKET_BYTES);
	}

	public static SpellLimits defaults() {
		return from(new ServerConfig());
	}

	public static SpellLimits from(ServerConfig config) {
		ServerConfig c = config == null ? new ServerConfig() : config;
		ServerConfig.Limits l = c.limits == null ? new ServerConfig.Limits() : c.limits;
		return new SpellLimits(
				l.maxEffectRadius,
				l.maxCandidateEntitiesPerScan,
				l.maxScheduledTasks,
				l.maxActivePlans,
				l.maxTriggerDepth,
				l.maxPacketBytes
		);
	}

	private static double finiteNonNegative(double value, double fallback) {
		return Double.isFinite(value) && value >= 0.0 ? value : fallback;
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}

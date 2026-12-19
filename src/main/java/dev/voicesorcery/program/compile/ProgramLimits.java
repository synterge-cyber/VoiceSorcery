package dev.voicesorcery.program.compile;

import dev.voicesorcery.config.ServerConfig;

/** Config-resolved program limits used by preview and runtime (never signatures). */
public record ProgramLimits(
		int maxNodes,
		int maxEdges,
		int maxCompiledOps,
		int maxCastInstancesPerCaster,
		int maxCastInstancesTotal,
		int maxPersistentEmittersPerCaster,
		int maxPersistentEmittersTotal,
		int maxActiveTriggersPerCast,
		int maxActiveTriggersTotal,
		int maxScheduledProgramTasks,
		int maxProgramTasksPerTick,
		int maxTriggerFiresPerNode,
		int maxTriggerDepth,
		int maxDurationTicks,
		int maxDelayTicks,
		int maxChargeTicks,
		int maxIntervalTicks,
		int maxRepeatCount,
		double maxTollHp,
		double minHealthAfterToll,
		int maxCandidateEntitiesPerHit,
		int maxProjectilesPerCaster
) {
	public static ProgramLimits from(ServerConfig config) {
		ServerConfig c = config == null ? new ServerConfig() : config;
		ServerConfig.Caps caps = c.caps;
		ServerConfig.Spells spells = c.spells;
		return new ProgramLimits(
				caps.maxProgramNodes,
				caps.maxProgramEdges,
				caps.maxCompiledOps,
				caps.maxCastInstancesPerCaster,
				caps.maxCastInstancesTotal,
				caps.maxPersistentEmittersPerCaster,
				caps.maxPersistentEmittersTotal,
				caps.maxActiveTriggersPerCast,
				caps.maxActiveTriggersTotal,
				caps.maxScheduledProgramTasks,
				caps.maxProgramTasksPerTick,
				caps.maxTriggerFiresPerNode,
				caps.maxTriggerDepth,
				spells.programMaxDurationTicks,
				spells.programMaxDelayTicks,
				spells.programMaxChargeTicks,
				spells.programMaxIntervalTicks,
				spells.programMaxRepeatCount,
				spells.programMaxTollHp,
				spells.programMinHealthAfterToll,
				caps.maxCandidateEntitiesPerHit,
				caps.maxProjectilesPerCaster
		);
	}
}

package dev.voicesorcery.program.compile;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.spell.geometry.SkyfallGeometry;
import dev.voicesorcery.word.WordRegistry;
import org.jetbrains.annotations.Nullable;

/** Debug/preview record for compiled programs with budget usage and toll. */
public record ProgramPreview(
		int maxTargets,
		double areaBlocks,
		double expectedTotalDamage,
		double healthToll,
		int totalDurationTicks,
		int chargeTicks,
		int maxRepeatCount,
		int persistentEmitterCount,
		int triggerCount,
		int nodeCount,
		int opCount,
		int scheduledTaskEstimate,
		Map<String, Integer> budgetUsage,
		boolean withinBudget,
		@Nullable BudgetUsage proficiencyBudget
) {
	public ProgramPreview {
		budgetUsage = Collections.unmodifiableMap(new LinkedHashMap<>(budgetUsage == null ? Map.of() : budgetUsage));
	}

	public ProgramPreview(
			int maxTargets,
			double areaBlocks,
			double expectedTotalDamage,
			double healthToll,
			int totalDurationTicks,
			int chargeTicks,
			int maxRepeatCount,
			int persistentEmitterCount,
			int triggerCount,
			int nodeCount,
			int opCount,
			int scheduledTaskEstimate,
			Map<String, Integer> budgetUsage,
			boolean withinBudget
	) {
		this(maxTargets, areaBlocks, expectedTotalDamage, healthToll, totalDurationTicks, chargeTicks,
				maxRepeatCount, persistentEmitterCount, triggerCount, nodeCount, opCount, scheduledTaskEstimate,
				budgetUsage, withinBudget, null);
	}

	public static ProgramPreview compute(CompiledSpell compiled, ServerConfig config, WandTier tier) {
		return compute(compiled, config, tier, null);
	}

	public static ProgramPreview compute(CompiledSpell compiled, ServerConfig config, WandTier tier,
			@Nullable ProficiencyProfile profile) {
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		WandTier actualTier = tier == null ? WandTier.APPRENTICE : tier;
		ProficiencyProfile actualProfile = profile == null
				? ProficiencyService.profile(actualTier, 0, 0, cfg) : profile;
		PreviewMetrics metrics = PreviewMetrics.compute(compiled, cfg, actualTier);
		ProgramLimits limits = compiled.limits();
		SpellProgram program = compiled.canonicalProgram();
		int anchorEmitters = 0;
		int persistTimings = 0;
		int triggers = 0;
		int maxRepeat = 0;
		int duration = 0;
		int scheduled = 0;
		Map<String, Boolean> skyfallVortexFields = new HashMap<>();
		collectSkyfallVortexFields(compiled.entryOp(), skyfallVortexFields);
		if (program != null) {
			for (ProgramNode node : program.nodes()) {
				if (node instanceof EmitterNode emitter
						&& (emitter.kind() == EmitterKind.ZONE || emitter.kind() == EmitterKind.AURA
								|| emitter.kind() == EmitterKind.SIGIL)) {
					anchorEmitters++;
				}
				if (node instanceof EmitterNode emitter && emitter.kind() == EmitterKind.SKYFALL) {
					scheduled += SkyfallGeometry.scheduledTaskCount(emitter.count(),
							skyfallVortexFields.getOrDefault(emitter.id(), false));
				}
				if (node instanceof TriggerNode) {
					triggers++;
				}
				if (node instanceof TimingNode timing) {
					switch (timing.kind()) {
						case CHARGE, DELAY -> {
							scheduled += 1;
							duration += timing.ticks();
						}
						case REPEAT -> {
							scheduled += Math.max(0, timing.count());
							maxRepeat = Math.max(maxRepeat, timing.count());
							duration += Math.max(0, (timing.count() - 1) * timing.intervalTicks());
						}
						case PERSIST -> {
							persistTimings++;
							duration += Math.max(0, timing.durationTicks());
							if (timing.intervalTicks() > 0) {
								scheduled += (timing.durationTicks() + timing.intervalTicks() - 1) / timing.intervalTicks();
							}
						}
						case INSTANT -> {
						}
					}
				}
				if (node instanceof TriggerNode trigger) {
					duration = Math.max(duration, Math.max(0, trigger.durationTicks()));
				}
			}
		}
		// Account for Delay/Charge nested inside compiled op tree in addition to nodes.
		int nestedDuration = maxTimelineDuration(compiled.entryOp());
		duration = Math.max(duration, nestedDuration);
		CostPlan plan = compiled.costPlan();
		double toll = plan.healthToll();
		int persistent = anchorEmitters > 0 ? anchorEmitters : persistTimings;
		Map<String, Integer> budget = new LinkedHashMap<>();
		budget.put("nodes", compiled.nodeCount());
		budget.put("edges", program == null ? 0 : program.edges().size());
		budget.put("compiledOps", compiled.opCount());
		budget.put("triggers", triggers);
		budget.put("persistentEmitters", persistent);
		budget.put("scheduledTasks", scheduled);
		budget.put("durationTicks", duration);
		budget.put("healthToll", (int) Math.ceil(toll));
		boolean within = compiled.nodeCount() <= limits.maxNodes()
				&& (program == null || program.edges().size() <= limits.maxEdges())
				&& compiled.opCount() <= limits.maxCompiledOps()
				&& triggers <= limits.maxActiveTriggersPerCast()
				&& persistent <= limits.maxPersistentEmittersPerCaster()
				&& scheduled <= limits.maxScheduledProgramTasks()
				&& duration <= limits.maxDurationTicks()
				&& toll <= limits.maxTollHp();
		BudgetUsage proficiencyBudget = ProficiencyRules.compute(program, plan, cfg, actualProfile);
		Map<String, Integer> mergedBudget = new LinkedHashMap<>(budget);
		mergedBudget.putAll(proficiencyBudget.asPreviewMap());
		return new ProgramPreview(
				metrics.maxTargets(), metrics.areaBlocks(), metrics.expectedTotalDamage(), toll,
				duration, plan.chargeTicks(), maxRepeat, persistent, triggers,
				compiled.nodeCount(), compiled.opCount(), scheduled, mergedBudget, within, proficiencyBudget);
	}

	private static void collectSkyfallVortexFields(CompiledOp op, Map<String, Boolean> out) {
		if (op == null) {
			return;
		}
		if (op instanceof CompiledOp.EmitterOp emitter && emitter.node().kind() == EmitterKind.SKYFALL) {
			out.put(emitter.nodeId(), containsVortexEffect(emitter));
		}
		for (CompiledOp.Child child : op.children()) {
			collectSkyfallVortexFields(child.op(), out);
		}
	}

	private static boolean containsVortexEffect(CompiledOp op) {
		if (op instanceof CompiledOp.EffectOp effect && WordRegistry.VORTEX.equals(effect.node().effect())) {
			return true;
		}
		for (CompiledOp.Child child : op.children()) {
			if (containsVortexEffect(child.op())) {
				return true;
			}
		}
		return false;
	}

	private static int maxTimelineDuration(CompiledOp op) {
		if (op instanceof CompiledOp.TimingOp timingOp) {
			TimingNode timing = timingOp.node();
			int self = switch (timing.kind()) {
				case INSTANT -> 0;
				case CHARGE, DELAY -> Math.max(0, timing.ticks());
				case REPEAT -> Math.max(0, (timing.count() - 1) * timing.intervalTicks());
				case PERSIST -> Math.max(0, timing.durationTicks());
			};
			int childMax = 0;
			for (CompiledOp.Child child : timingOp.children()) {
				childMax = Math.max(childMax, maxTimelineDuration(child.op()));
			}
			return self + childMax;
		}
		int max = 0;
		for (CompiledOp.Child child : op.children()) {
			max = Math.max(max, maxTimelineDuration(child.op()));
		}
		return max;
	}
}

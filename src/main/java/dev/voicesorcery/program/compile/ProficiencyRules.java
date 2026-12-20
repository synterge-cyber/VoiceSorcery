package dev.voicesorcery.program.compile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.word.WordRegistry;

/**
 * Pure deterministic proficiency scoring. Coefficients are pinned here and in
 * tests; config supplies tier budgets, bonuses, and Charge/Toll allowances.
 *
 * <p>Complexity: one per node and edge, two per trigger, per-timing stage and
 * step surcharges, per-emitter and per-shape geometry costs. Power: per-effect
 * base potency plus mutation delta, emitter/trigger geometry, area footprint
 * (1 per 8 blocks), extra estimated target applications, and duration pulses
 * (1 per 40 ticks). Charge and Toll only add bounded allowances; they never
 * raise hard server caps.</p>
 */
public final class ProficiencyRules {
	public static final int TRIGGER_COMPLEXITY = 2;
	public static final int EXTRA_TARGET_POWER = 1;
	public static final int AREA_BLOCKS_PER_POWER = 8;
	public static final int DURATION_TICKS_PER_POWER = 40;

	private ProficiencyRules() {
	}

	public static BudgetUsage compute(SpellProgram program, CostPlan costPlan, ServerConfig config,
			ProficiencyProfile profile) {
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		ProficiencyProfile actual = profile == null
				? dev.voicesorcery.progression.ProficiencyService.profile(
						dev.voicesorcery.balance.WandTier.APPRENTICE, 0, 0, cfg)
				: profile;
		ServerConfig.BalanceData balanceData = cfg.balance == null
				? ServerConfig.BalanceData.defaults() : cfg.balance;
		CostPlan plan = costPlan;
		if (plan == null && program != null) {
			plan = ProgramCostRules.plan(program.nodes(), cfg.toBalanceDefaults(), cfg);
		}
		int complexity = 0;
		int power = 0;
		int triggers = 0;
		int timings = 0;
		int emitters = 0;
		int shapes = 0;
		int effects = 0;
		int effectPower = 0;
		int emitterPower = 0;
		int shapePower = 0;
		int areaBlocks = 0;
		int durationTicks = 0;
		int estimatedApplications = 0;
		int extraTargets = 0;
		if (program != null) {
			complexity += program.nodes().size() + program.edges().size();
			for (ProgramNode node : program.nodes()) {
				if (node instanceof EmitterNode emitter) {
					emitters++;
					complexity += emitterComplexity(emitter.kind());
					emitterPower += emitterPower(emitter.kind());
				} else if (node instanceof EffectNode effect) {
					effects++;
					effectPower += effectPower(effect);
					complexity += 1;
				} else if (node instanceof ShapeNode shape) {
					shapes++;
					complexity += shapeComplexity(shape.kind());
					shapePower += shape.kind() == ShapeKind.SEEK ? 2 : 0;
					areaBlocks = Math.max(areaBlocks, shapeAreaBlocks(shape, cfg));
				} else if (node instanceof TimingNode timing) {
					timings++;
					complexity += timingComplexity(timing);
					durationTicks = Math.max(durationTicks, timingDuration(timing));
				} else if (node instanceof TriggerNode trigger) {
					triggers++;
					complexity += TRIGGER_COMPLEXITY;
					durationTicks = Math.max(durationTicks, Math.max(0, trigger.durationTicks()));
				}
			}
			estimatedApplications = estimateApplications(program);
			extraTargets = Math.max(0, estimatedApplications - Math.max(1, effects));
			complexity += extraTargets / 2;
		}
		int areaPower = (areaBlocks + AREA_BLOCKS_PER_POWER - 1) / AREA_BLOCKS_PER_POWER;
		int durationPower = (durationTicks + DURATION_TICKS_PER_POWER - 1) / DURATION_TICKS_PER_POWER;
		power = effectPower + emitterPower + shapePower + areaPower + durationPower
				+ extraTargets * EXTRA_TARGET_POWER + triggers;
		int chargeTicks = plan == null ? 0 : Math.max(0, plan.chargeTicks());
		double tollHp = plan == null ? 0.0 : Math.max(0.0, plan.healthToll());
		int perCharge = Math.max(1, balanceData.chargePowerTicksPerAllowance);
		int chargeAllowance = chargeTicks <= 0 ? 0 : (chargeTicks + perCharge - 1) / perCharge;
		int perHp = Math.max(0, balanceData.tollPowerAllowancePerHp);
		int tollAllowance = (int) Math.floor(tollHp * perHp);
		int hardPowerCeiling = 256;
		int powerLimit = Math.min(hardPowerCeiling, actual.powerBudget() + chargeAllowance + tollAllowance);
		Map<String, Integer> details = new LinkedHashMap<>();
		details.put("nodes", program == null ? 0 : program.nodes().size());
		details.put("edges", program == null ? 0 : program.edges().size());
		details.put("triggers", triggers);
		details.put("timings", timings);
		details.put("emitters", emitters);
		details.put("shapes", shapes);
		details.put("effects", effects);
		details.put("effectPower", effectPower);
		details.put("emitterPower", emitterPower);
		details.put("shapePower", shapePower);
		details.put("areaBlocks", areaBlocks);
		details.put("areaPower", areaPower);
		details.put("durationTicks", durationTicks);
		details.put("durationPower", durationPower);
		details.put("estimatedApplications", estimatedApplications);
		details.put("extraTargets", extraTargets);
		details.put("chargeTicks", chargeTicks);
		details.put("tollHp", (int) Math.ceil(tollHp));
		return new BudgetUsage(
				complexity,
				actual.complexityBudget(),
				power,
				powerLimit,
				actual.powerBudget(),
				chargeAllowance,
				tollAllowance,
				complexity <= actual.complexityBudget(),
				power <= powerLimit,
				details);
	}

	public static int effectPower(EffectNode effect) {
		int base = effectBasePower(effect.effect());
		double potency = Double.isFinite(effect.potency()) ? Math.max(0.01, effect.potency()) : 1.0;
		int scaled = (int) Math.ceil(base * potency);
		int mutation = 0;
		if (effect.mutation() != null) {
			mutation = MutationRegistry.get(effect.mutation())
					.map(def -> def.defaultWeightDelta()).orElse(0);
		}
		return scaled + mutation;
	}

	private static int effectBasePower(net.minecraft.resources.Identifier effectId) {
		if (effectId == null) {
			return 0;
		}
		if (WordRegistry.QUAKE.equals(effectId)) {
			return 4;
		}
		if (WordRegistry.SHOCK.equals(effectId) || WordRegistry.REND.equals(effectId)
				|| WordRegistry.VORTEX.equals(effectId)) {
			return 3;
		}
		return 2;
	}

	private static int emitterComplexity(EmitterKind kind) {
		return switch (kind) {
			case PROJECTILE -> 0;
			case CONE, TELEPORT -> 1;
			case BEAM, SKYFALL, ZONE, AURA -> 2;
			case SIGIL -> 3;
		};
	}

	private static int emitterPower(EmitterKind kind) {
		return switch (kind) {
			case PROJECTILE, TELEPORT -> 0;
			case CONE -> 1;
			case BEAM, ZONE, AURA, SIGIL -> 2;
			case SKYFALL -> 3;
		};
	}

	private static int shapeComplexity(ShapeKind kind) {
		return switch (kind) {
			case POINT, SELF -> 0;
			case LINE, CONE -> 1;
			case SPHERE, ZONE -> 2;
			case SEEK -> 3;
		};
	}

	private static int timingComplexity(TimingNode timing) {
		return switch (timing.kind()) {
			case INSTANT -> 0;
			case CHARGE -> 1 + ceilDiv(Math.max(0, timing.ticks()), 20);
			case DELAY -> 1 + ceilDiv(Math.max(0, timing.ticks()), 20);
			case REPEAT -> 1 + Math.max(0, timing.count())
					+ ceilDiv(Math.max(0, timing.count() - 1) * Math.max(0, timing.intervalTicks()), 20);
			case PERSIST -> 2 + ceilDiv(Math.max(0, timing.durationTicks()), 20)
					+ ceilDiv(Math.max(0, timing.durationTicks()),
							Math.max(1, timing.intervalTicks()));
		};
	}

	private static int timingDuration(TimingNode timing) {
		return switch (timing.kind()) {
			case INSTANT -> 0;
			case CHARGE, DELAY -> Math.max(0, timing.ticks());
			case REPEAT -> Math.max(0, (timing.count() - 1) * timing.intervalTicks());
			case PERSIST -> Math.max(0, timing.durationTicks());
		};
	}

	private static int shapeAreaBlocks(ShapeNode shape, ServerConfig config) {
		double area = switch (shape.kind()) {
			case SPHERE, ZONE -> {
				double raw = Math.max(0.0, shape.radius());
				double radius;
				if (raw <= 4.0) {
					double cap = Math.min(ServerConfig.HARD_MAX_AREA_RADIUS_CAP, config.spells.maxAreaRadius);
					radius = Math.min(cap, raw);
				} else {
					// Above the classic tactical range, proficiency scoring grows
					// sub-linearly; cost (aether/channel/cooldown) carries the scale
					// instead of rejecting large authored spells as budget errors.
					radius = Math.min(64.0, 4.0 + 0.5 * (Math.log(raw / 4.0) / Math.log(2.0)));
				}
				yield Math.PI * radius * radius;
			}
			case CONE -> Math.toRadians(Math.max(0.0, shape.halfAngleDegrees()))
					* shape.range() * shape.range();
			case LINE -> shape.length() * shape.width();
			case POINT, SELF, SEEK -> 0.0;
		};
		return Double.isFinite(area) && area > 0.0 ? (int) Math.ceil(area) : 0;
	}

	private static int ceilDiv(int value, int divisor) {
		if (value <= 0) {
			return 0;
		}
		return (value + divisor - 1) / divisor;
	}

	/** Bounded structural application estimate for power scoring (no compilation). */
	private static int estimateApplications(SpellProgram program) {
		Map<String, ProgramNode> byId = new HashMap<>();
		Map<String, List<ProgramEdge>> outgoing = new HashMap<>();
		for (ProgramNode node : program.nodes()) {
			byId.put(node.id(), node);
			outgoing.put(node.id(), new ArrayList<>());
		}
		for (ProgramEdge edge : program.edges()) {
			outgoing.computeIfAbsent(edge.from(), ignored -> new ArrayList<>()).add(edge);
		}
		return Math.min(dev.voicesorcery.spell.CastHits.HARD_CAP * 4,
				walkApplications(program.entryId(), byId, outgoing, 1, 1, new java.util.HashSet<>()));
	}

	private static int walkApplications(String id, Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing, int invocations, int targetCap,
			java.util.Set<String> path) {
		ProgramNode node = byId.get(id);
		if (node == null || !path.add(id)) {
			return 0;
		}
		int result;
		if (node instanceof EffectNode) {
			result = Math.max(0, invocations) * Math.max(1, targetCap);
		} else if (node instanceof TimingNode timing) {
			long multiplier = switch (timing.kind()) {
				case INSTANT, DELAY, CHARGE -> 1L;
				case REPEAT -> Math.max(0, timing.count());
				case PERSIST -> timing.intervalTicks() > 0
						? (timing.durationTicks() + timing.intervalTicks() - 1L) / timing.intervalTicks() : 0L;
			};
			int bounded = (int) Math.min(256L, Math.max(0L, multiplier)) * Math.max(1, invocations);
			result = sumChildren(id, byId, outgoing, bounded, targetCap, path);
		} else if (node instanceof TriggerNode trigger) {
			int fires = Math.max(0, Math.min(trigger.maxFires(), 256));
			int bounded = Math.max(1, invocations) * fires;
			result = sumChildren(id, byId, outgoing, bounded, targetCap, path);
		} else if (node instanceof ShapeNode shape) {
			int cap = switch (shape.kind()) {
				case POINT, SELF, SEEK -> 1;
				case SPHERE, ZONE -> 8;
				case CONE -> 6;
				case LINE -> 3;
			};
			result = sumChildren(id, byId, outgoing, invocations, Math.min(targetCap, cap), path);
		} else if (node instanceof EmitterNode emitter) {
			int cap = Math.max(1, Math.min(emitter.maxTargets(), 16));
			result = sumChildren(id, byId, outgoing, invocations, cap, path);
		} else {
			result = sumChildren(id, byId, outgoing, invocations, targetCap, path);
		}
		path.remove(id);
		return result;
	}

	private static int sumChildren(String id, Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing, int invocations, int targetCap,
			java.util.Set<String> path) {
		int total = 0;
		for (ProgramEdge edge : outgoing.getOrDefault(id, List.of())) {
			total += walkApplications(edge.to(), byId, outgoing, invocations, targetCap, path);
			if (total >= 1024) {
				return 1024;
			}
		}
		return total;
	}
}

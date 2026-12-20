package dev.voicesorcery.program.compile;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.ModifierWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Pure deterministic cost rules shared by compiled preview and runtime.
 *
 * <p>Schema-2 base weights: PROJECTILE 1, BEAM 3, CONE 2, SKYFALL/ZONE/AURA/
 * TELEPORT 3; shapes POINT/SELF 0, others 2; timing INSTANT 0, CHARGE/REPEAT/
 * DELAY 1, PERSIST 2; triggers 1; Effect word weight + mutation weight;
 * surcharges: charge/delay/persist ceil(ticks/20), repeat
 * ceil((count-1)*interval/20), health toll ceil(hp/2). Aether =
 * weight*aetherPerWeight + explicit AETHER costs. Channel = channelBase +
 * channelTicksPerWeight*weight + explicit CHARGE_TIME + root CHARGE ticks.
 * Cooldown = emitter base + cooldownTicksPerWeight*weight + explicit COOLDOWN.
 * Health toll is separate and checked against the configured floor.</p>
 */
public final class ProgramCostRules {
	private ProgramCostRules() {
	}

	public static int baseWeight(ProgramNode node, BalanceDefaults balance) {
		if (node instanceof EmitterNode emitter) {
			return emitterWeight(emitter.kind());
		}
		if (node instanceof EffectNode effect) {
			int weight = 0;
			if (effect.effect() != null) {
				weight += balance.wordWeight(effect.effect());
			}
			if (effect.mutation() != null) {
				weight += balance.mutationWeight(effect.mutation());
			}
			return weight;
		}
		if (node instanceof ShapeNode shape) {
			return shapeWeight(shape.kind());
		}
		if (node instanceof TimingNode timing) {
			int weight = timingWeight(timing.kind());
			return weight + timingSurcharge(timing);
		}
		if (node instanceof TriggerNode) {
			return 1;
		}
		if (node instanceof CostNode cost && cost.kind() == CostKind.HEALTH_TOLL) {
			return (int) Math.ceil(Math.max(0.0, cost.amount()) / 2.0);
		}
		return 0;
	}

	private static int emitterWeight(EmitterKind kind) {
		return switch (kind) {
			case PROJECTILE -> 1;
			case CONE -> 2;
			case BEAM, SKYFALL, ZONE, AURA, TELEPORT, SIGIL -> 3;
		};
	}

	private static int shapeWeight(ShapeKind kind) {
		return kind == ShapeKind.POINT || kind == ShapeKind.SELF ? 0 : 2;
	}

	private static int timingWeight(TimingKind kind) {
		return switch (kind) {
			case INSTANT -> 0;
			case CHARGE, REPEAT, DELAY -> 1;
			case PERSIST -> 2;
		};
	}

	private static int timingSurcharge(TimingNode timing) {
		return switch (timing.kind()) {
			case INSTANT -> 0;
			case CHARGE, DELAY -> ceilDiv20(timing.ticks());
			case PERSIST -> ceilDiv20(timing.durationTicks());
			case REPEAT -> (int) Math.ceil(Math.max(0, timing.count() - 1) * (double) Math.max(0, timing.intervalTicks()) / 20.0);
		};
	}

	private static int ceilDiv20(int ticks) {
		return ticks <= 0 ? 0 : (ticks + 19) / 20;
	}

	public static CostPlan plan(List<ProgramNode> nodes, BalanceDefaults balance, ServerConfig config) {
		int weight = 0;
		int extraAether = 0;
		int extraCooldown = 0;
		int extraChannel = 0;
		int rootCharge = 0;
		double toll = 0.0;
		EmitterKind primaryEmitter = null;
		for (ProgramNode node : nodes) {
			weight += baseWeight(node, balance);
			if (node instanceof CostNode cost) {
				switch (cost.kind()) {
					case AETHER -> extraAether += (int) Math.round(cost.amount());
					case COOLDOWN -> extraCooldown += (int) Math.round(cost.amount());
					case CHARGE_TIME -> extraChannel += (int) Math.round(cost.amount());
					case HEALTH_TOLL -> toll += cost.amount();
				}
			}
			if (node instanceof TimingNode timing && timing.kind() == TimingKind.CHARGE) {
				rootCharge = Math.max(rootCharge, timing.ticks());
			}
			if (node instanceof EmitterNode emitter && primaryEmitter == null) {
				primaryEmitter = emitter.kind();
			}
		}
		int aether = weight * balance.aetherPerWeight() + extraAether;
		int channel = balance.channelBaseTicks() + balance.channelTicksPerWeight() * weight
				+ extraChannel + rootCharge;
		int cooldownBase = emitterCooldownBase(primaryEmitter, balance);
		int cooldown = cooldownBase + balance.cooldownTicksPerWeight() * weight + extraCooldown;
		Leverage leverage = leverage(nodes, config);
		double area = leverage.areaBlocks;
		double reach = leverage.reachBlocks;
		double potency = leverage.potencyAboveBaseline;
		double counts = leverage.countFactor - 1.0;
		double repeats = leverage.repetitionFactor - 1.0;
		double crossAreaPotency = area * potency;
		double crossAreaRepeats = area * repeats;
		double crossAreaCounts = area * counts;
		double crossPotencyRepeats = potency * repeats;
		double crossPotencyCounts = potency * counts;
		double crossRepeatsCounts = repeats * counts;
		double extraAetherCost = leverage.aetherScale * (
				area * 0.115 + reach * 0.45 + potency * 4.0 + counts * 8.0 + repeats * 1.5
				+ (crossAreaPotency * 0.035 + crossAreaRepeats * 0.04 + crossAreaCounts * 0.06
						+ crossPotencyRepeats * 0.25 + crossPotencyCounts * 0.4 + crossRepeatsCounts * 0.5));
		double extraChannelCost = leverage.channelScale * (
				area * 0.06 + reach * 0.22 + potency * 1.5 + counts * 2.5 + repeats * 1.25
				+ (crossAreaPotency * 0.012 + crossAreaRepeats * 0.015 + crossAreaCounts * 0.03
						+ crossPotencyRepeats * 0.08 + crossPotencyCounts * 0.15 + crossRepeatsCounts * 0.2));
		double extraCooldownCost = leverage.cooldownScale * (
				area * 0.10 + reach * 0.32 + potency * 2.0 + counts * 3.5 + repeats * 1.75
				+ (crossAreaPotency * 0.02 + crossAreaRepeats * 0.025 + crossAreaCounts * 0.05
						+ crossPotencyRepeats * 0.12 + crossPotencyCounts * 0.25 + crossRepeatsCounts * 0.35));
		aether = saturatingAdd(aether, extraAetherCost);
		channel = saturatingAdd(channel, extraChannelCost);
		cooldown = saturatingAdd(cooldown, extraCooldownCost);
		return new CostPlan(weight, aether, channel, cooldown, toll, rootCharge);
	}


	private record Leverage(double areaBlocks, double reachBlocks, double potencyAboveBaseline,
			double countFactor, double repetitionFactor, double aetherScale, double channelScale,
			double cooldownScale) {
	}

	/**
	 * Resolved-plan leverage used by the single balance function. Area uses a
	 * quadratic footprint relative to a reference radius; reach is linear;
	 * potency and authored counts/repeats multiply work. Interaction terms in
	 * the caller make combined dials strictly convex relative to raising each
	 * dial alone. Aether/channel/cooldown lean differently on the same work.
	 */
	private static Leverage leverage(java.util.List<ProgramNode> nodes, ServerConfig config) {
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		double radiusLimit = cfg.limits == null ? dev.voicesorcery.spell.plan.SpellLimits.defaults().maxEffectRadius()
				: dev.voicesorcery.spell.plan.SpellLimits.from(cfg).maxEffectRadius();
		double maxArea = 0.0;
		double maxReach = 0.0;
		double potency = 0.0;
		double countFactor = 1.0;
		double repetitionFactor = 1.0;
		boolean hasEmitter = false;
		for (ProgramNode node : nodes) {
			if (node instanceof ShapeNode shape) {
				double radius = clampRadius(shape.radius(), radiusLimit);
				double range = Math.max(0.0, shape.range());
				double length = Math.max(0.0, shape.length());
				double width = Math.max(0.0, shape.width());
				double area = switch (shape.kind()) {
					case SPHERE, ZONE, SELF -> Math.PI * radius * radius;
					case CONE -> Math.toRadians(Math.max(0.0,
							shape.halfAngleDegrees() > 0.0 ? shape.halfAngleDegrees() : 30.0))
							* range * range;
					case LINE -> Math.max(length, range) * Math.max(width, 0.7);
					case POINT -> radius > 0.0 ? Math.PI * radius * radius : 0.0;
					case SEEK -> radius > 0.0 ? Math.PI * radius * radius : 0.0;
				};
				maxArea = Math.max(maxArea, area);
				maxReach = Math.max(maxReach, Math.max(range, Math.max(length, radius * 2.0)));
			} else if (node instanceof EmitterNode emitter) {
				hasEmitter = true;
				double burst = clampRadius(emitter.detonateRadius(), radiusLimit);
				if (burst > 0.0) {
					maxArea = Math.max(maxArea, Math.PI * burst * burst);
				}
				double emitterRadius = clampRadius(emitter.radius(), radiusLimit);
				if (emitter.kind() == EmitterKind.PROJECTILE && emitterRadius > 0.0
						&& emitter.detonateRadius() > 0.0) {
					maxArea = Math.max(maxArea, Math.PI * emitterRadius * emitterRadius);
				}
				maxReach = Math.max(maxReach, Math.max(0.0, emitter.range()));
				if (emitter.count() > 1) {
					countFactor *= 1.0 + 0.12 * (emitter.count() - 1);
				}
				boolean areaEmitter = emitter.kind() == EmitterKind.ZONE || emitter.kind() == EmitterKind.AURA
						|| emitter.kind() == EmitterKind.SIGIL || emitter.kind() == EmitterKind.SKYFALL;
				if (!areaEmitter && emitter.maxTargets() > 1) {
					countFactor *= 1.0 + 0.10 * (emitter.maxTargets() - 1);
				}
				if (emitter.splitChildren() > 0) {
					countFactor *= 1.0 + 0.35 * emitter.splitChildren();
				}
				if (emitter.chainJumps() > 0) {
					countFactor *= 1.0 + 0.20 * emitter.chainJumps();
				}
			} else if (node instanceof EffectNode effect) {
				double p = Double.isFinite(effect.potency()) ? Math.max(0.0, effect.potency()) : 1.0;
				potency += Math.max(0.0, p - 1.0);
			} else if (node instanceof TimingNode timing) {
				if (timing.kind() == TimingKind.REPEAT) {
					repetitionFactor *= Math.max(1, timing.count());
				} else if (timing.kind() == TimingKind.PERSIST) {
					int pulses = timing.intervalTicks() > 0
							? Math.max(1, (timing.durationTicks() + timing.intervalTicks() - 1)
									/ timing.intervalTicks())
							: 1;
					repetitionFactor *= pulses;
				} else if (timing.kind() == TimingKind.DELAY || timing.kind() == TimingKind.CHARGE) {
					repetitionFactor *= 1.0 + Math.min(1.0, Math.max(0, timing.ticks()) / 200.0);
				}
			} else if (node instanceof TriggerNode trigger) {
				int fires = Math.max(1, Math.min(trigger.maxFires(), 1024));
				repetitionFactor *= 1.0 + 0.10 * Math.max(0, fires - 1);
			} else if (node instanceof CostNode cost) {
				// Explicit cost nodes are added by the base formula above.
			}
		}
		// Per-effect potency weighting; baseline potency 1 adds no surcharge.
		double aetherScale = 1.0;
		double channelScale = 1.0;
		double cooldownScale = 0.73;
		if (!hasEmitter) {
			// Trigger-only/Ward-style graphs still price area/potency through shapes.
			aetherScale = 1.0;
		}
		return new Leverage(maxArea, maxReach, potency, countFactor, repetitionFactor,
				aetherScale, channelScale, cooldownScale);
	}

	private static double clampRadius(double value, double limit) {
		if (!Double.isFinite(value) || value <= 0.0) {
			return 0.0;
		}
		return Math.min(value, limit);
	}

	private static int saturatingAdd(int base, double extra) {
		if (!Double.isFinite(extra) || extra <= 0.0) {
			return Math.max(0, base);
		}
		double sum = Math.max(0, base) + extra;
		if (sum >= Integer.MAX_VALUE) {
			return Integer.MAX_VALUE;
		}
		return (int) Math.ceil(sum);
	}
	private static int emitterCooldownBase(EmitterKind kind, BalanceDefaults balance) {
		if (kind == null) {
			return 0;
		}
		return switch (kind) {
			case PROJECTILE -> safeCooldownBase(WordRegistry.FLICK, balance);
			case BEAM -> safeCooldownBase(WordRegistry.BEAM, balance);
			case CONE -> safeCooldownBase(WordRegistry.CONE, balance);
			case TELEPORT -> safeCooldownBase(WordRegistry.BLINK, balance);
			case SKYFALL, ZONE, AURA, SIGIL -> 0;
		};
	}

	private static int safeCooldownBase(Identifier formId, BalanceDefaults balance) {
		try {
			return balance.formCooldownBaseTicks(formId);
		} catch (RuntimeException exception) {
			return 0;
		}
	}

	/** Exact legacy v0.1.4 cost plan reproduced from balance formulas. */
	public static CostPlan legacyPlan(Blueprint blueprint, BalanceDefaults balance, ServerConfig config) {
		Objects.requireNonNull(blueprint, "blueprint");
		balance = balance == null ? BalanceDefaults.defaults() : balance;
		Blueprint canonical = blueprint.canonical();
		int weight = legacyWeight(canonical, balance);
		boolean cantrip = canonical.isCantrip();
		int aether = cantrip ? balance.cantripAetherCost() : weight * balance.aetherPerWeight();
		int channel = balance.channelBaseTicks() + balance.channelTicksPerWeight() * weight;
		int cooldown = balance.formCooldownBaseTicks(canonical.form()) + balance.cooldownTicksPerWeight() * weight;
		return new CostPlan(weight, aether, channel, cooldown, 0.0, 0);
	}

	public static int legacyWeight(Blueprint blueprint, BalanceDefaults balance) {
		Blueprint canonical = blueprint.canonical();
		int weight = balance.wordWeight(canonical.form());
		if (canonical.effect() != null) {
			weight += balance.wordWeight(canonical.effect());
		}
		for (Identifier modifierId : canonical.modifiers()) {
			ModifierWord modifier = WordRegistry.modifier(modifierId)
					.orElseThrow(() -> new IllegalArgumentException("Unknown or non-Modifier word: " + modifierId));
			weight += balance.wordWeight(modifier.id());
		}
		weight += canonical.rangeLevel() * balance.rangeSurchargePerLevel();
		if (canonical.effect() != null) {
			weight += canonical.sizeLevel() * balance.sizeSurchargePerLevel()
					* balance.effectAreaFactor(canonical.effect());
		}
		if (canonical.mutation() != null) {
			weight += balance.mutationWeight(canonical.mutation());
		}
		return weight;
	}
}

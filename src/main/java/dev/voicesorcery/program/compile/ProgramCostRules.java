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
		return new CostPlan(weight, aether, channel, cooldown, toll, rootCharge);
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

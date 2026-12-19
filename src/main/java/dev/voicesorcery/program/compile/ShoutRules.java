package dev.voicesorcery.program.compile;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import org.jetbrains.annotations.Nullable;

/**
 * Shared metadata-driven Shout resolution. Only geometric emitter/shape
 * parameters and configured force multipliers change; damage, potency, target
 * counts, status durations, and signatures never change. Teleport-only and
 * trigger-only/Ward programs are explicitly unsupported.
 */
public final class ShoutRules {
	private static final double MAX_CONE_HALF_ANGLE = 75.0;

	private ShoutRules() {
	}

	public record Resolution(ShoutProfile profile, CompiledSpell resolved) {
	}

	public static ShoutProfile profile(CompiledSpell compiled, ServerConfig config, @Nullable WandTier tier) {
		return resolveInternal(compiled, config, tier, true).profile();
	}

	/** Returns the shared profile and a Shout-resolved compiled spell for execution/preview. */
	public static Resolution resolve(CompiledSpell compiled, ServerConfig config, @Nullable WandTier tier) {
		return resolveInternal(compiled, config, tier, true);
	}

	private static Resolution resolveInternal(CompiledSpell compiled, ServerConfig config,
			@Nullable WandTier tier, boolean buildResolved) {
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		WandTier actualTier = tier == null ? WandTier.APPRENTICE : tier;
		if (compiled == null) {
			return new Resolution(unsupportedProfile(cfg, null, null), null);
		}
		CostPlan basePlan = compiled.costPlan();
		ServerConfig.Spells spells = cfg.spells;
		PreviewMetrics normal = PreviewMetrics.compute(compiled, cfg, actualTier);
		List<EmitterKind> emitters = new ArrayList<>();
		collectEmitters(compiled.entryOp(), emitters);
		boolean geometric = emitters.stream().anyMatch(kind -> kind != EmitterKind.TELEPORT);
		boolean cantrip = compiled.legacyBlueprint() != null && compiled.legacyBlueprint().isCantrip();
		boolean supported = geometric && !cantrip;
		double radiusMul = Math.max(0.1, spells.shoutRadiusMultiplier);
		double rangeMul = Math.max(0.1, spells.shoutRangeMultiplier);
		double coneMul = Math.max(0.1, spells.shoutConeAngleMultiplier);
		double knockbackMul = Math.max(0.1, spells.shoutKnockbackMultiplier);
		int shoutAether = (int) Math.ceil(basePlan.aetherCost() * Math.max(1.0, spells.shoutAetherMultiplier));
		int shoutCooldown = (int) Math.ceil(basePlan.cooldownTicks() * Math.max(1.0, spells.shoutCooldownMultiplier));
		int shoutChannel = basePlan.channelTicks() <= 0 ? 0
				: Math.max(1, (int) Math.round(basePlan.channelTicks() * spells.shoutChannelMultiplier));
		if (!supported) {
			ShoutProfile profile = new ShoutProfile(false, "shout_unsupported", basePlan.aetherCost(), 0,
					basePlan.cooldownTicks(), 0, basePlan.channelTicks(), 0,
					radiusMul, rangeMul, coneMul, knockbackMul,
					normal.maxTargets(), normal.areaBlocks(), normal.expectedTotalDamage(),
					normal.maxTargets(), normal.areaBlocks(), normal.expectedTotalDamage());
			return new Resolution(profile, buildResolved ? compiled : null);
		}
		CostPlan shoutPlan = new CostPlan(basePlan.weight(), shoutAether, shoutChannel, shoutCooldown,
				basePlan.healthToll(), basePlan.chargeTicks());
		CompiledOp transformed = transformOp(compiled.entryOp(), spells, cfg, radiusMul, rangeMul, coneMul);
		CompiledSpell resolved = buildResolved
				? new CompiledSpell(compiled.source(), compiled.canonicalProgram(),
						compiled.canonicalDocumentJson(), compiled.sourceSignature(), transformed, shoutPlan,
						compiled.powerPlan(), compiled.limits())
				: null;
		PreviewMetrics shoutMetrics;
		if (compiled.isLegacyBlueprint()) {
			Blueprint legacy = compiled.legacyBlueprint();
			if (legacy.isCantrip()) {
				shoutMetrics = normal;
			} else {
				double area = normal.areaBlocks() * radiusMul * radiusMul;
				shoutMetrics = new PreviewMetrics(normal.maxTargets(), area, normal.expectedTotalDamage());
			}
		} else if (resolved != null) {
			shoutMetrics = PreviewMetrics.computeResolvedGraph(resolved, cfg, actualTier);
		} else {
			shoutMetrics = normal;
		}
		ShoutProfile profile = new ShoutProfile(true, "",
				basePlan.aetherCost(), shoutAether,
				basePlan.cooldownTicks(), shoutCooldown,
				basePlan.channelTicks(), shoutChannel,
				radiusMul, rangeMul, coneMul, knockbackMul,
				normal.maxTargets(), normal.areaBlocks(), normal.expectedTotalDamage(),
				shoutMetrics.maxTargets(), shoutMetrics.areaBlocks(), shoutMetrics.expectedTotalDamage());
		return new Resolution(profile, resolved);
	}

	private static ShoutProfile unsupportedProfile(ServerConfig cfg, CostPlan base, PreviewMetrics normal) {
		ServerConfig.Spells spells = cfg.spells;
		return new ShoutProfile(false, "shout_unsupported",
				base == null ? 0 : base.aetherCost(), 0,
				base == null ? 0 : base.cooldownTicks(), 0,
				base == null ? 0 : base.channelTicks(), 0,
				spells.shoutRadiusMultiplier, spells.shoutRangeMultiplier,
				spells.shoutConeAngleMultiplier, spells.shoutKnockbackMultiplier,
				normal == null ? 0 : normal.maxTargets(),
				normal == null ? 0.0 : normal.areaBlocks(),
				normal == null ? 0.0 : normal.expectedTotalDamage(),
				normal == null ? 0 : normal.maxTargets(),
				normal == null ? 0.0 : normal.areaBlocks(),
				normal == null ? 0.0 : normal.expectedTotalDamage());
	}

	private static void collectEmitters(CompiledOp op, List<EmitterKind> out) {
		if (op instanceof CompiledOp.EmitterOp emitter) {
			out.add(emitter.node().kind());
		}
		for (CompiledOp.Child child : op.children()) {
			collectEmitters(child.op(), out);
		}
	}

	private static CompiledOp transformOp(CompiledOp op, ServerConfig.Spells spells, ServerConfig config,
			double radiusMul, double rangeMul, double coneMul) {
		List<CompiledOp.Child> children = new ArrayList<>();
		for (CompiledOp.Child child : op.children()) {
			children.add(new CompiledOp.Child(child.port(),
					transformOp(child.op(), spells, config, radiusMul, rangeMul, coneMul)));
		}
		return switch (op) {
			case CompiledOp.EmitterOp emitter -> new CompiledOp.EmitterOp(emitter.nodeId(),
					transformEmitter(emitter.node(), spells, config, radiusMul, rangeMul, coneMul), children);
			case CompiledOp.EffectOp effect -> new CompiledOp.EffectOp(effect.nodeId(), effect.node(), children);
			case CompiledOp.ShapeOp shape -> new CompiledOp.ShapeOp(shape.nodeId(),
					transformShape(shape.node(), spells, config, radiusMul, rangeMul, coneMul), children);
			case CompiledOp.TimingOp timing -> new CompiledOp.TimingOp(timing.nodeId(), timing.node(), children);
			case CompiledOp.TriggerOp trigger -> new CompiledOp.TriggerOp(trigger.nodeId(), trigger.node(), children);
			case CompiledOp.CostOp cost -> new CompiledOp.CostOp(cost.nodeId(), cost.node(), children);
		};
	}

	private static EmitterNode transformEmitter(EmitterNode node, ServerConfig.Spells spells, ServerConfig config,
			double radiusMul, double rangeMul, double coneMul) {
		double cap = areaCap(config);
		double radius = scaleCapped(node.radius(), radiusMul, cap);
		double range = node.range();
		double hitRadius = node.hitRadius();
		double halfAngle = node.halfAngleDegrees();
		int lifetime = node.lifetimeTicks();
		double spacing = node.spacing();
		double detonateRadius = node.detonateRadius();
		switch (node.kind()) {
			case PROJECTILE -> {
				range = scaleNonNegative(range, rangeMul);
				if (lifetime > 0) {
					lifetime = Math.max(1, (int) Math.round(lifetime * rangeMul));
				}
				detonateRadius = detonateRadius > 0.0 ? scaleCapped(detonateRadius, radiusMul, cap) : 0.0;
			}
			case BEAM -> {
				range = scaleNonNegative(range, rangeMul);
				hitRadius = Math.min(4.0, scaleNonNegative(hitRadius, radiusMul));
			}
			case CONE -> {
				range = scaleNonNegative(range, rangeMul);
				halfAngle = Math.min(MAX_CONE_HALF_ANGLE, scaleNonNegative(halfAngle, coneMul));
			}
			case ZONE, SIGIL, AURA -> {
			}
			case SKYFALL -> spacing = scaleNonNegative(spacing, rangeMul);
			case TELEPORT -> {
			}
		}
		return new EmitterNode(node.id(), node.kind(), node.speed(), lifetime, node.maxTargets(), node.falloff(),
				range, hitRadius, halfAngle, node.count(), spacing, node.height(), node.width(), radius, node.distance(),
				node.splitChildren(), node.chainJumps(), detonateRadius, node.aftershockDelayTicks(),
				node.aftershockPotency(), node.cantrip());
	}

	private static ShapeNode transformShape(ShapeNode node, ServerConfig.Spells spells, ServerConfig config,
			double radiusMul, double rangeMul, double coneMul) {
		double cap = areaCap(config);
		double radius = node.radius();
		double range = node.range();
		double halfAngle = node.halfAngleDegrees();
		double length = node.length();
		double width = node.width();
		switch (node.kind()) {
			case POINT -> radius = radius > 0.0 ? scaleCapped(radius, radiusMul, cap) : 0.0;
			case SPHERE, ZONE, SELF -> radius = radius > 0.0 ? scaleCapped(radius, radiusMul, cap) : 0.0;
			case CONE -> {
				range = scaleNonNegative(range, rangeMul);
				halfAngle = Math.min(MAX_CONE_HALF_ANGLE, scaleNonNegative(halfAngle, coneMul));
			}
			case LINE -> {
				length = scaleNonNegative(length, rangeMul);
				range = scaleNonNegative(range, rangeMul);
				width = scaleNonNegative(width, radiusMul);
			}
			case SEEK -> range = Math.min(Math.max(0.0, config.caps.maxSeekRange),
					scaleNonNegative(range, rangeMul));
		}
		return new ShapeNode(node.id(), node.kind(), radius, range, halfAngle, length, width, node.directionMode());
	}

	private static double areaCap(ServerConfig config) {
		double configured = config.spells.maxAreaRadius;
		double cap = Double.isFinite(configured) && configured > 0.0 ? configured : 8.0;
		return Math.min(ServerConfig.HARD_MAX_AREA_RADIUS_CAP, cap);
	}

	private static double scaleCapped(double value, double multiplier, double cap) {
		return Math.min(cap, scaleNonNegative(value, multiplier));
	}

	private static double scaleNonNegative(double value, double multiplier) {
		if (!Double.isFinite(value) || value <= 0.0) {
			return Math.max(0.0, Double.isFinite(value) ? value : 0.0);
		}
		double scaled = value * multiplier;
		return Double.isFinite(scaled) && scaled > 0.0 ? scaled : value;
	}
}

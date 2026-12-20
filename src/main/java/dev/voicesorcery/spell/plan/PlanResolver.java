package dev.voicesorcery.spell.plan;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Single server-side resolver producing an immutable {@link ResolvedCastPlan}
 * for schema-2 programs and legacy blueprints. Preview, cost and execution all
 * read the resulting plan; technical ceilings are applied once here and any
 * change is recorded as an {@link EffectiveValueNote}.
 */
public final class PlanResolver {
	private PlanResolver() {
	}

	/** Resolves any compiled document, dispatching on its source type. */
	public static ResolvedCastPlan resolve(CompiledSpell compiled, ServerConfig config) {
		if (compiled == null) {
			throw new IllegalArgumentException("compiled spell is required");
		}
		return compiled.isLegacyBlueprint()
				? resolveLegacy(compiled, config)
				: resolveProgram(compiled, config);
	}

	public static ResolvedCastPlan resolveProgram(CompiledSpell compiled, ServerConfig config) {
		if (compiled == null) {
			throw new IllegalArgumentException("compiled spell is required");
		}
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		SpellLimits limits = SpellLimits.from(cfg);
		List<EffectiveValueNote> notes = new ArrayList<>();
		List<ResolvedOperation> operations = new ArrayList<>();
		visit(compiled.entryOp(), limits, notes, operations);
		double magnitude = 1.0;
		for (ResolvedOperation operation : operations) {
			magnitude = Math.max(magnitude, operation.visualMagnitude());
		}
		CostPlan cost = compiled.costPlan();
		return new ResolvedCastPlan(compiled.sourceSignature(), false, operations, notes, cost, magnitude);
	}

	public static ResolvedCastPlan resolveLegacy(CompiledSpell compiled, ServerConfig config) {
		if (compiled == null) {
			throw new IllegalArgumentException("compiled spell is required");
		}
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		Blueprint blueprint = compiled.legacyBlueprint();
		if (blueprint == null) {
			return resolveProgram(compiled, cfg);
		}
		Blueprint canonical = blueprint.canonical();
		Identifier form = canonical.form();
		Identifier effect = canonical.effect();
		Identifier mutation = canonical.mutation();
		EmitterKind emitter = legacyEmitter(form);
		ShapeKind shapeKind = legacyShape(form, effect);
		ServerConfig.Spells spells = cfg.spells;
		double areaRadius = EffectApplier.areaRadius(canonical, cfg);
		double range = 0.0;
		double halfAngle = 0.0;
		double length = 0.0;
		double width = 0.0;
		int maxTargets = 1;
		if (WordRegistry.BEAM.equals(form)) {
			range = indexed(spells.beamRanges, canonical.rangeLevel(), 12);
			length = range;
			width = spells.beamHitRadius * 2.0;
			maxTargets = canonical.modifiers().contains(WordRegistry.PIERCE)
					? Math.max(1, Math.min(ServerConfig.HARD_MAX_PIERCE_TARGETS, cfg.caps.maxPierceTargets)) : 1;
		} else if (WordRegistry.CONE.equals(form)) {
			range = indexed(spells.coneRanges, canonical.rangeLevel(), 4);
			length = range;
			halfAngle = indexedDouble(spells.coneHalfAnglesDegrees, canonical.sizeLevel(), 30.0);
			maxTargets = Math.max(1, Math.min(ServerConfig.HARD_MAX_CONE_TARGETS, cfg.caps.maxConeTargets));
		} else if (WordRegistry.BLINK.equals(form)) {
			range = indexed(spells.blinkDistances, canonical.rangeLevel(), 15);
		} else {
			range = cfg.caps.maxSeekRange;
		}
		boolean hasDetonate = canonical.modifiers().contains(WordRegistry.DETONATE);
		double burstRadius = hasDetonate && !WordRegistry.QUAKE.equals(effect) && areaRadius > 0.0
				? areaRadius : 0.0;
		ResolvedBurst burst = ResolvedBurst.of(burstRadius);
		double potency = 1.0;
		double magnitude = visualMagnitude(Math.max(areaRadius, burstRadius), potency);
		ResolvedOperation operation = new ResolvedOperation(
				"legacy", null, emitter, shapeKind, areaRadius, areaRadius, range, halfAngle, length, width,
				1, 0.0, spells.flickLifetimeTicks, 0, 0, 1, maxTargets, burstRadius, burst,
				effect, mutation, potency, magnitude);
		CostPlan cost = compiled.costPlan();
		return new ResolvedCastPlan(compiled.sourceSignature(), true, List.of(operation), List.of(), cost, magnitude);
	}

	private static void visit(CompiledOp op, SpellLimits limits, List<EffectiveValueNote> notes,
			List<ResolvedOperation> out) {
		if (op instanceof CompiledOp.EmitterOp emitterOp) {
			EmitterNode emitter = emitterOp.node();
			CompiledOp.ShapeOp shapeOp = findShape(emitterOp);
			ShapeNode shape = shapeOp != null ? shapeOp.node() : defaultShape(emitter);
			String shapeNodeId = shapeOp != null ? shapeOp.nodeId() : null;
			double requestedRadius = Math.max(0.0, shape.radius());
			double effectiveRadius = clampRadius("shape.radius", requestedRadius, limits, notes);
			double requestedBurst = Math.max(0.0, emitter.detonateRadius());
			double effectiveBurst = 0.0;
			if (requestedBurst > 0.0) {
				effectiveBurst = clampRadius("detonateRadius", requestedBurst, limits, notes);
			} else if (emitter.kind() == EmitterKind.PROJECTILE
					&& shape.kind() == ShapeKind.SPHERE && effectiveRadius > 0.0) {
				effectiveBurst = effectiveRadius;
			}
			double requestedRange = Math.max(shape.range(), emitter.range());
			double effectiveRange = clampRange("range", requestedRange, limits, notes);
			EffectNode effect = findFirstEffect(emitterOp);
			Identifier effectId = effect == null ? null : effect.effect();
			Identifier mutation = effect == null ? null : effect.mutation();
			double potency = effect == null ? 1.0 : effect.potency();
			int duration = findDuration(emitterOp);
			int interval = findInterval(emitterOp);
			int repeat = findRepeatCount(emitterOp);
			int count = emitter.kind() == EmitterKind.SKYFALL ? Math.max(1, emitter.count()) : Math.max(1, emitter.count());
			int maxTargets = shape.kind() == ShapeKind.POINT || shape.kind() == ShapeKind.SEEK ? 1
					: Math.max(1, emitter.maxTargets());
			ResolvedBurst burst = ResolvedBurst.of(effectiveBurst);
			double magnitude = visualMagnitude(Math.max(effectiveRadius, effectiveBurst), potency);
			out.add(new ResolvedOperation(
					emitterOp.nodeId(), shapeNodeId, emitter.kind(), shape.kind(),
					effectiveRadius, requestedRadius, effectiveRange, Math.max(0.0, shape.halfAngleDegrees()),
					Math.max(0.0, shape.length()), Math.max(0.0, shape.width()), count,
					Math.max(0.0, emitter.spacing()), Math.max(0, emitter.lifetimeTicks()),
					duration, interval, repeat, maxTargets, effectiveBurst, burst,
					effectId, mutation, potency, magnitude));
		}
		for (CompiledOp.Child child : op.children()) {
			visit(child.op(), limits, notes, out);
		}
	}

	private static double clampRadius(String parameter, double requested, SpellLimits limits,
			List<EffectiveValueNote> notes) {
		if (!Double.isFinite(requested) || requested <= 0.0) {
			return 0.0;
		}
		if (requested > limits.maxEffectRadius()) {
			double effective = limits.maxEffectRadius();
			notes.add(new EffectiveValueNote(parameter, requested, effective,
					"technical limit limits.maxEffectRadius=" + format(effective)));
			return effective;
		}
		return requested;
	}

	private static double clampRange(String parameter, double requested, SpellLimits limits,
			List<EffectiveValueNote> notes) {
		if (!Double.isFinite(requested) || requested <= 0.0) {
			return 0.0;
		}
		double rangeLimit = Math.max(limits.maxEffectRadius(), ServerConfig.HARD_MAX_TECHNICAL_EFFECT_RADIUS);
		if (requested > rangeLimit) {
			notes.add(new EffectiveValueNote(parameter, requested, rangeLimit,
					"technical range limit " + format(rangeLimit)));
			return rangeLimit;
		}
		return requested;
	}

	private static double visualMagnitude(double extent, double potency) {
		double safeExtent = Double.isFinite(extent) && extent > 0.0 ? extent : 0.0;
		double safePotency = Double.isFinite(potency) && potency > 0.0 ? potency : 1.0;
		return 1.0 + safeExtent * 0.35 + safePotency * 0.25;
	}

	private static @Nullable CompiledOp.ShapeOp findShape(CompiledOp op) {
		for (CompiledOp.Child child : op.children()) {
			if (child.port() == ProgramPort.SHAPE && child.op() instanceof CompiledOp.ShapeOp shape) {
				return shape;
			}
			if (child.port() == ProgramPort.SHAPE) {
				CompiledOp.ShapeOp nested = findShapeDeep(child.op());
				if (nested != null) {
					return nested;
				}
			}
		}
		return null;
	}

	private static @Nullable CompiledOp.ShapeOp findShapeDeep(CompiledOp op) {
		if (op instanceof CompiledOp.ShapeOp shape) {
			return shape;
		}
		for (CompiledOp.Child child : op.children()) {
			CompiledOp.ShapeOp found = findShapeDeep(child.op());
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static @Nullable EffectNode findFirstEffect(CompiledOp op) {
		if (op instanceof CompiledOp.EffectOp effect) {
			return effect.node();
		}
		for (CompiledOp.Child child : op.children()) {
			EffectNode found = findFirstEffect(child.op());
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static int findDuration(CompiledOp op) {
		int duration = 0;
		if (op instanceof CompiledOp.TimingOp timingOp) {
			TimingNode timing = timingOp.node();
			if (timing.kind() == TimingKind.PERSIST) {
				duration = Math.max(duration, Math.max(0, timing.durationTicks()));
			} else if (timing.kind() == TimingKind.DELAY || timing.kind() == TimingKind.CHARGE) {
				duration = Math.max(duration, Math.max(0, timing.ticks()));
			}
		}
		if (op instanceof CompiledOp.TriggerOp triggerOp) {
			duration = Math.max(duration, Math.max(0, triggerOp.node().durationTicks()));
		}
		for (CompiledOp.Child child : op.children()) {
			duration = Math.max(duration, findDuration(child.op()));
		}
		return duration;
	}

	private static int findInterval(CompiledOp op) {
		if (op instanceof CompiledOp.TimingOp timingOp) {
			TimingNode timing = timingOp.node();
			if (timing.kind() == TimingKind.REPEAT || timing.kind() == TimingKind.PERSIST) {
				return Math.max(0, timing.intervalTicks());
			}
		}
		for (CompiledOp.Child child : op.children()) {
			int nested = findInterval(child.op());
			if (nested > 0) {
				return nested;
			}
		}
		return 0;
	}

	private static int findRepeatCount(CompiledOp op) {
		if (op instanceof CompiledOp.TimingOp timingOp && timingOp.node().kind() == TimingKind.REPEAT) {
			return Math.max(1, timingOp.node().count());
		}
		for (CompiledOp.Child child : op.children()) {
			int nested = findRepeatCount(child.op());
			if (nested > 1) {
				return nested;
			}
		}
		return 1;
	}

	private static ShapeNode defaultShape(EmitterNode emitter) {
		double radius = Math.max(0.0, emitter.radius());
		double range = Math.max(0.0, emitter.range());
		return switch (emitter.kind()) {
			case BEAM -> new ShapeNode("shape", ShapeKind.LINE, radius, range > 0.0 ? range : 12.0,
					0.0, range > 0.0 ? range : 12.0, Math.max(0.35, emitter.hitRadius() * 2.0), "aim");
			case CONE -> new ShapeNode("shape", ShapeKind.CONE, radius, range > 0.0 ? range : 4.0,
					emitter.halfAngleDegrees() > 0.0 ? emitter.halfAngleDegrees() : 30.0,
					range > 0.0 ? range : 4.0, 0.0, "aim");
			case ZONE, SKYFALL -> new ShapeNode("shape", ShapeKind.SPHERE, radius, range, 0.0, 0.0, 0.0, "aim");
			case AURA -> new ShapeNode("shape", ShapeKind.SELF, radius, 0.0, 0.0, 0.0, 0.0, "self");
			case TELEPORT -> new ShapeNode("shape", ShapeKind.SELF, radius, 0.0, 0.0, 0.0, 0.0, "self");
			case PROJECTILE -> new ShapeNode("shape", ShapeKind.POINT, radius, 0.0, 0.0, 0.0, 0.0, "aim");
			case SIGIL -> new ShapeNode("shape", ShapeKind.ZONE, radius, range, 0.0, 0.0, 0.0, "aim");
		};
	}

	private static EmitterKind legacyEmitter(@Nullable Identifier form) {
		if (WordRegistry.BEAM.equals(form)) {
			return EmitterKind.BEAM;
		}
		if (WordRegistry.CONE.equals(form)) {
			return EmitterKind.CONE;
		}
		if (WordRegistry.BLINK.equals(form)) {
			return EmitterKind.TELEPORT;
		}
		if (WordRegistry.AURA.equals(form)) {
			return EmitterKind.AURA;
		}
		if (WordRegistry.ZONE.equals(form)) {
			return EmitterKind.ZONE;
		}
		if (WordRegistry.SIGIL.equals(form)) {
			return EmitterKind.SIGIL;
		}
		if (WordRegistry.SKYFALL.equals(form)) {
			return EmitterKind.SKYFALL;
		}
		return EmitterKind.PROJECTILE;
	}

	private static ShapeKind legacyShape(@Nullable Identifier form, @Nullable Identifier effect) {
		if (WordRegistry.BEAM.equals(form)) {
			return ShapeKind.LINE;
		}
		if (WordRegistry.CONE.equals(form)) {
			return ShapeKind.CONE;
		}
		if (WordRegistry.WARD.equals(form)) {
			return ShapeKind.SELF;
		}
		if (WordRegistry.AURA.equals(form)) {
			return ShapeKind.SELF;
		}
		if (WordRegistry.ZONE.equals(form) || WordRegistry.SIGIL.equals(form)) {
			return ShapeKind.ZONE;
		}
		return ShapeKind.POINT;
	}

	private static int indexed(int[] values, int index, int fallback) {
		if (values == null || values.length == 0) {
			return fallback;
		}
		return values[Math.max(0, Math.min(values.length - 1, index))];
	}

	private static double indexedDouble(double[] values, int index, double fallback) {
		if (values == null || values.length == 0) {
			return fallback;
		}
		return values[Math.max(0, Math.min(values.length - 1, index))];
	}

	private static String format(double value) {
		if (value == Math.rint(value) && Math.abs(value) < 1.0E15) {
			return String.valueOf((long) value);
		}
		return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
	}
}

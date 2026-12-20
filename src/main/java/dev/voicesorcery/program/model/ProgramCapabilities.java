package dev.voicesorcery.program.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Central metadata for graph kinds and parameters. Validator, codec and
 * runtime read compatibility and bounds from here rather than spelling out
 * per-name special cases.
 */
public final class ProgramCapabilities {
	public enum ParamType {
		NUMBER,
		INTEGER,
		BOOLEAN,
		STRING
	}

	public record ParamSpec(String name, ParamType type, double defaultValue, double min, double max) {
		public Object defaultValueObject() {
			return switch (type) {
				case NUMBER -> defaultValue;
				case INTEGER -> (int) defaultValue;
				case BOOLEAN -> defaultValue != 0.0;
				case STRING -> "aim";
			};
		}
	}

	public record KindInfo(
			NodeCategory category,
			String kind,
			Map<ProgramPort, List<NodeCategory>> allowedChildCategories,
			Map<String, ParamSpec> params,
			boolean action,
			boolean anchor,
			boolean source,
			boolean movement
	) {
		public KindInfo {
			allowedChildCategories = Map.copyOf(allowedChildCategories);
			params = Collections.unmodifiableMap(new LinkedHashMap<>(params));
		}

		public boolean allowsPort(ProgramPort port) {
			return allowedChildCategories.containsKey(port);
		}

		public boolean acceptsChild(ProgramPort port, NodeCategory child) {
			List<NodeCategory> categories = allowedChildCategories.get(port);
			return categories != null && categories.contains(child);
		}
	}

	private static final Map<String, KindInfo> INFO = new LinkedHashMap<>();

	static {
		Map<ProgramPort, List<NodeCategory>> emitterPorts = new LinkedHashMap<>();
		emitterPorts.put(ProgramPort.SHAPE, List.of(NodeCategory.SHAPE));
		emitterPorts.put(ProgramPort.ACTION, List.of(NodeCategory.EFFECT, NodeCategory.TIMING, NodeCategory.TRIGGER));
		emitterPorts.put(ProgramPort.TIMING, List.of(NodeCategory.TIMING));
		emitterPorts.put(ProgramPort.TRIGGER, List.of(NodeCategory.TRIGGER));
		emitterPorts.put(ProgramPort.COST, List.of(NodeCategory.COST));

		Map<String, ParamSpec> emitterParams = new TreeMap<>();
		add(emitterParams, "speed", ParamType.NUMBER, 0.0, 0.0, 20.0);
		add(emitterParams, "lifetimeTicks", ParamType.INTEGER, 0, 0, 1200);
		add(emitterParams, "maxTargets", ParamType.INTEGER, 1, 1, 1024);
		add(emitterParams, "falloff", ParamType.NUMBER, 1.0, 0.0, 1.0);
		add(emitterParams, "range", ParamType.NUMBER, 0.0, 0.0, 256.0);
		add(emitterParams, "hitRadius", ParamType.NUMBER, 0.0, 0.0, 4.0);
		add(emitterParams, "halfAngleDegrees", ParamType.NUMBER, 0.0, 0.0, 89.0);
		add(emitterParams, "count", ParamType.INTEGER, 1, 1, 64);
		add(emitterParams, "spacing", ParamType.NUMBER, 0.0, 0.0, 64.0);
		add(emitterParams, "height", ParamType.NUMBER, 0.0, 0.0, 128.0);
		add(emitterParams, "width", ParamType.NUMBER, 0.0, 0.0, 128.0);
		add(emitterParams, "radius", ParamType.NUMBER, 0.0, 0.0, 64.0);
		add(emitterParams, "distance", ParamType.NUMBER, 0.0, 0.0, 256.0);
		add(emitterParams, "splitChildren", ParamType.INTEGER, 0, 0, 64);
		add(emitterParams, "chainJumps", ParamType.INTEGER, 0, 0, 64);
		add(emitterParams, "detonateRadius", ParamType.NUMBER, 0.0, 0.0, 64.0);
		add(emitterParams, "aftershockDelayTicks", ParamType.INTEGER, 0, 0, 200);
		add(emitterParams, "aftershockPotency", ParamType.NUMBER, 0.0, 0.0, 2.0);
		add(emitterParams, "cantrip", ParamType.BOOLEAN, 0.0, 0.0, 1.0);
		for (EmitterKind kind : EmitterKind.values()) {
			boolean anchor = kind == EmitterKind.ZONE || kind == EmitterKind.AURA || kind == EmitterKind.SIGIL;
			boolean movement = kind == EmitterKind.TELEPORT;
			INFO.put(key(NodeCategory.EMITTER, kind.name()), new KindInfo(
					NodeCategory.EMITTER, kind.name(), emitterPorts, emitterParams,
					!movement, anchor, true, movement));
		}

		Map<ProgramPort, List<NodeCategory>> effectPorts = new LinkedHashMap<>();
		effectPorts.put(ProgramPort.ACTION, List.of(NodeCategory.EFFECT, NodeCategory.TIMING, NodeCategory.TRIGGER));
		Map<String, ParamSpec> effectParams = new TreeMap<>();
		add(effectParams, "potency", ParamType.NUMBER, 1.0, 0.01, 16.0);
		add(effectParams, "primary", ParamType.BOOLEAN, 0.0, 0.0, 1.0);
		INFO.put(key(NodeCategory.EFFECT, "effect"), new KindInfo(
				NodeCategory.EFFECT, "effect", effectPorts, effectParams, true, false, false, false));

		Map<ProgramPort, List<NodeCategory>> shapePorts = new LinkedHashMap<>();
		shapePorts.put(ProgramPort.ACTION, List.of(NodeCategory.EFFECT, NodeCategory.TIMING, NodeCategory.TRIGGER));
		shapePorts.put(ProgramPort.TRIGGER, List.of(NodeCategory.TRIGGER));
		shapePorts.put(ProgramPort.COST, List.of(NodeCategory.COST));
		Map<String, ParamSpec> shapeParams = new TreeMap<>();
		add(shapeParams, "radius", ParamType.NUMBER, 0.0, 0.0, 64.0);
		add(shapeParams, "range", ParamType.NUMBER, 0.0, 0.0, 256.0);
		add(shapeParams, "halfAngleDegrees", ParamType.NUMBER, 0.0, 0.0, 89.0);
		add(shapeParams, "length", ParamType.NUMBER, 0.0, 0.0, 256.0);
		add(shapeParams, "width", ParamType.NUMBER, 0.0, 0.0, 128.0);
		add(shapeParams, "directionMode", ParamType.STRING, 0.0, 0.0, 0.0);
		for (ShapeKind kind : ShapeKind.values()) {
			boolean anchor = kind == ShapeKind.ZONE || kind == ShapeKind.SELF;
			INFO.put(key(NodeCategory.SHAPE, kind.name()), new KindInfo(
					NodeCategory.SHAPE, kind.name(), shapePorts, shapeParams, true, anchor, true, false));
		}

		Map<ProgramPort, List<NodeCategory>> timingPorts = new LinkedHashMap<>();
		timingPorts.put(ProgramPort.NEXT, List.of(NodeCategory.EMITTER, NodeCategory.EFFECT, NodeCategory.SHAPE,
				NodeCategory.TIMING, NodeCategory.TRIGGER));
		timingPorts.put(ProgramPort.TRIGGER, List.of(NodeCategory.TRIGGER));
		timingPorts.put(ProgramPort.COST, List.of(NodeCategory.COST));
		Map<String, ParamSpec> timingParams = new TreeMap<>();
		add(timingParams, "ticks", ParamType.INTEGER, 0, 0, 1200);
		add(timingParams, "durationTicks", ParamType.INTEGER, 0, 0, 1200);
		add(timingParams, "intervalTicks", ParamType.INTEGER, 0, 0, 200);
		add(timingParams, "count", ParamType.INTEGER, 1, 1, 64);
		for (TimingKind kind : TimingKind.values()) {
			INFO.put(key(NodeCategory.TIMING, kind.name()), new KindInfo(
					NodeCategory.TIMING, kind.name(), timingPorts, timingParams, true, kind == TimingKind.PERSIST,
					true, false));
		}

		Map<ProgramPort, List<NodeCategory>> triggerPorts = new LinkedHashMap<>();
		triggerPorts.put(ProgramPort.ACTION, List.of(NodeCategory.EFFECT, NodeCategory.TIMING, NodeCategory.TRIGGER,
				NodeCategory.EMITTER));
		triggerPorts.put(ProgramPort.COST, List.of(NodeCategory.COST));
		Map<String, ParamSpec> triggerParams = new TreeMap<>();
		add(triggerParams, "maxFires", ParamType.INTEGER, 1, 1, 256);
		add(triggerParams, "durationTicks", ParamType.INTEGER, 0, 0, 1200);
		add(triggerParams, "absorptionHp", ParamType.NUMBER, 0.0, 0.0, 100.0);
		for (TriggerKind kind : TriggerKind.values()) {
			INFO.put(key(NodeCategory.TRIGGER, kind.name()), new KindInfo(
					NodeCategory.TRIGGER, kind.name(), triggerPorts, triggerParams, true, false, false, false));
		}

		Map<ProgramPort, List<NodeCategory>> costPorts = Map.of();
		Map<String, ParamSpec> costParams = new TreeMap<>();
		add(costParams, "amount", ParamType.NUMBER, 0.0, 0.0, 1000.0);
		for (CostKind kind : CostKind.values()) {
			INFO.put(key(NodeCategory.COST, kind.name()), new KindInfo(
					NodeCategory.COST, kind.name(), costPorts, costParams, false, false, false, false));
		}
	}

	private ProgramCapabilities() {
	}

	private static void add(Map<String, ParamSpec> params, String name, ParamType type,
			double defaultValue, double min, double max) {
		params.put(name, new ParamSpec(name, type, defaultValue, min, max));
	}

	private static String key(NodeCategory category, String kind) {
		return category.name() + ":" + kind;
	}

	public static KindInfo info(ProgramNode node) {
		if (node == null) {
			return null;
		}
		String kind = switch (node) {
			case EmitterNode emitter -> emitter.kind().name();
			case EffectNode effect -> "effect";
			case ShapeNode shape -> shape.kind().name();
			case TimingNode timing -> timing.kind().name();
			case TriggerNode trigger -> trigger.kind().name();
			case CostNode cost -> cost.kind().name();
		};
		return INFO.get(key(node.category(), kind));
	}

	public static KindInfo info(NodeCategory category, String kind) {
		if (category == null || kind == null) {
			return null;
		}
		if (category == NodeCategory.EFFECT) {
			kind = "effect";
		}
		return INFO.get(key(category, kind));
	}

	public static KindInfo emitter(EmitterKind kind) {
		return INFO.get(key(NodeCategory.EMITTER, kind.name()));
	}

	public static KindInfo shape(ShapeKind kind) {
		return INFO.get(key(NodeCategory.SHAPE, kind.name()));
	}

	public static KindInfo timing(TimingKind kind) {
		return INFO.get(key(NodeCategory.TIMING, kind.name()));
	}

	public static KindInfo trigger(TriggerKind kind) {
		return INFO.get(key(NodeCategory.TRIGGER, kind.name()));
	}

	public static KindInfo cost(CostKind kind) {
		return INFO.get(key(NodeCategory.COST, kind.name()));
	}

	/** Sorted typed parameter map for a node (values are Double, Integer, Boolean, or String). */
	public static Map<String, Object> params(ProgramNode node) {
		Map<String, Object> values = new TreeMap<>();
		if (node instanceof EmitterNode emitter) {
			values.put("speed", emitter.speed());
			values.put("lifetimeTicks", emitter.lifetimeTicks());
			values.put("maxTargets", emitter.maxTargets());
			values.put("falloff", emitter.falloff());
			values.put("range", emitter.range());
			values.put("hitRadius", emitter.hitRadius());
			values.put("halfAngleDegrees", emitter.halfAngleDegrees());
			values.put("count", emitter.count());
			values.put("spacing", emitter.spacing());
			values.put("height", emitter.height());
			values.put("width", emitter.width());
			values.put("radius", emitter.radius());
			values.put("distance", emitter.distance());
			values.put("splitChildren", emitter.splitChildren());
			values.put("chainJumps", emitter.chainJumps());
			values.put("detonateRadius", emitter.detonateRadius());
			values.put("aftershockDelayTicks", emitter.aftershockDelayTicks());
			values.put("aftershockPotency", emitter.aftershockPotency());
			values.put("cantrip", emitter.cantrip());
		} else if (node instanceof EffectNode effect) {
			values.put("potency", effect.potency());
			values.put("primary", effect.primary());
		} else if (node instanceof ShapeNode shape) {
			values.put("radius", shape.radius());
			values.put("range", shape.range());
			values.put("halfAngleDegrees", shape.halfAngleDegrees());
			values.put("length", shape.length());
			values.put("width", shape.width());
			values.put("directionMode", shape.directionMode());
		} else if (node instanceof TimingNode timing) {
			values.put("ticks", timing.ticks());
			values.put("durationTicks", timing.durationTicks());
			values.put("intervalTicks", timing.intervalTicks());
			values.put("count", timing.count());
		} else if (node instanceof TriggerNode trigger) {
			values.put("maxFires", trigger.maxFires());
			values.put("durationTicks", trigger.durationTicks());
			values.put("absorptionHp", trigger.absorptionHp());
		} else if (node instanceof CostNode cost) {
			values.put("amount", cost.amount());
		}
		return values;
	}

	/** Returns a copy of the node with one validated parameter changed, or null for an unknown name. */
	public static ProgramNode withParam(ProgramNode node, String name, Object value) {
		Map<String, Object> map = new LinkedHashMap<>(params(node));
		if (!map.containsKey(name)) {
			return null;
		}
		map.put(name, coerce(name, value));
		return fromParams(node, map);
	}

	private static Object coerce(String name, Object value) {
		if (value instanceof Number number) {
			ParamType type = null;
			for (KindInfo info : INFO.values()) {
				ParamSpec spec = info.params().get(name);
				if (spec != null) {
					type = spec.type();
					break;
				}
			}
			if (type == ParamType.INTEGER) {
				return number.intValue();
			}
			return number.doubleValue();
		}
		return value;
	}

	public static ProgramNode fromParams(ProgramNode template, Map<String, Object> raw) {
		Map<String, Object> p = new TreeMap<>(ProgramCapabilities.params(template));
		p.putAll(raw);
		if (template instanceof EmitterNode emitter) {
			return new EmitterNode(emitter.id(), emitter.kind(),
					d(p, "speed"), i(p, "lifetimeTicks"), i(p, "maxTargets"), d(p, "falloff"),
					d(p, "range"), d(p, "hitRadius"), d(p, "halfAngleDegrees"), i(p, "count"),
					d(p, "spacing"), d(p, "height"), d(p, "width"), d(p, "radius"), d(p, "distance"),
					i(p, "splitChildren"), i(p, "chainJumps"), d(p, "detonateRadius"),
					i(p, "aftershockDelayTicks"), d(p, "aftershockPotency"), b(p, "cantrip"));
		}
		if (template instanceof EffectNode effect) {
			return new EffectNode(effect.id(), effect.effect(), effect.mutation(),
					d(p, "potency"), b(p, "primary"));
		}
		if (template instanceof ShapeNode shape) {
			return new ShapeNode(shape.id(), shape.kind(), d(p, "radius"), d(p, "range"),
					d(p, "halfAngleDegrees"), d(p, "length"), d(p, "width"),
					String.valueOf(p.get("directionMode")));
		}
		if (template instanceof TimingNode timing) {
			return new TimingNode(timing.id(), timing.kind(), i(p, "ticks"), i(p, "durationTicks"),
					i(p, "intervalTicks"), i(p, "count"));
		}
		if (template instanceof TriggerNode trigger) {
			return new TriggerNode(trigger.id(), trigger.kind(), i(p, "maxFires"),
					i(p, "durationTicks"), d(p, "absorptionHp"));
		}
		if (template instanceof CostNode cost) {
			return new CostNode(cost.id(), cost.kind(), d(p, "amount"));
		}
		throw new IllegalArgumentException("Unknown node template");
	}

	private static double d(Map<String, Object> p, String key) {
		Object value = p.get(key);
		return value instanceof Number n ? n.doubleValue() : 0.0;
	}

	private static int i(Map<String, Object> p, String key) {
		Object value = p.get(key);
		return value instanceof Number n ? n.intValue() : 0;
	}

	private static boolean b(Map<String, Object> p, String key) {
		Object value = p.get(key);
		if (value instanceof Boolean bool) {
			return bool;
		}
		return value instanceof Number n && n.doubleValue() != 0.0;
	}

	/** Whether an emitter kind supports the given shape kind. */
	public static boolean emitterSupportsShape(EmitterKind emitter, ShapeKind shape) {
		if (emitter == null || shape == null) {
			return false;
		}
		return switch (emitter) {
			case PROJECTILE -> shape == ShapeKind.POINT || shape == ShapeKind.SPHERE || shape == ShapeKind.LINE
					|| shape == ShapeKind.SEEK;
			case BEAM -> shape == ShapeKind.LINE || shape == ShapeKind.POINT || shape == ShapeKind.SEEK;
			case CONE -> shape == ShapeKind.CONE || shape == ShapeKind.POINT || shape == ShapeKind.SEEK;
			case SKYFALL -> shape == ShapeKind.SPHERE || shape == ShapeKind.POINT || shape == ShapeKind.ZONE
					|| shape == ShapeKind.SEEK;
			case ZONE -> shape == ShapeKind.ZONE || shape == ShapeKind.SPHERE || shape == ShapeKind.POINT;
			case AURA -> shape == ShapeKind.SELF || shape == ShapeKind.SPHERE || shape == ShapeKind.ZONE;
			case TELEPORT -> shape == ShapeKind.SELF || shape == ShapeKind.POINT;
			case SIGIL -> shape == ShapeKind.ZONE || shape == ShapeKind.SPHERE || shape == ShapeKind.POINT;
		};
	}

	/** Whether an emitter kind can use the deterministic SEEK target-lock shape. */
	public static boolean emitterSupportsSeek(EmitterKind emitter) {
		return emitter == EmitterKind.PROJECTILE || emitter == EmitterKind.BEAM
				|| emitter == EmitterKind.CONE || emitter == EmitterKind.SKYFALL;
	}

	/** Whether a timing wrapper may attach to an emitter kind. */
	public static boolean emitterSupportsTiming(EmitterKind emitter, TimingKind timing) {
		if (emitter == null || timing == null) {
			return false;
		}
		boolean anchor = emitter == EmitterKind.ZONE || emitter == EmitterKind.AURA || emitter == EmitterKind.SIGIL;
		if (timing == TimingKind.PERSIST) {
			return anchor || emitter == EmitterKind.SKYFALL;
		}
		if (timing == TimingKind.INSTANT) {
			return true;
		}
		return emitter == EmitterKind.SKYFALL || emitter == EmitterKind.PROJECTILE || emitter == EmitterKind.TELEPORT
				|| emitter == EmitterKind.ZONE || emitter == EmitterKind.AURA || emitter == EmitterKind.BEAM
				|| emitter == EmitterKind.CONE || emitter == EmitterKind.SIGIL;
	}

	/** Whether a shape kind can source the given trigger event. */
	public static boolean shapeSupportsTrigger(ShapeKind shape, TriggerKind trigger) {
		if (shape == null || trigger == null) {
			return false;
		}
		return switch (trigger) {
			case ON_IMPACT -> shape == ShapeKind.POINT || shape == ShapeKind.SPHERE || shape == ShapeKind.LINE
					|| shape == ShapeKind.CONE || shape == ShapeKind.ZONE || shape == ShapeKind.SEEK;
			case ON_EXPIRY -> shape == ShapeKind.ZONE;
			case ON_ENTER -> shape == ShapeKind.ZONE;
			case ON_EXIT -> shape == ShapeKind.ZONE;
			case EACH_TICK -> shape == ShapeKind.ZONE || shape == ShapeKind.SELF;
			case ON_DAMAGE_TAKEN -> shape == ShapeKind.SELF;
		};
	}

	public static List<String> capabilityReport() {
		List<String> lines = new ArrayList<>();
		for (KindInfo info : INFO.values()) {
			lines.add(info.category().code() + ":" + info.kind()
					+ " ports=" + info.allowedChildCategories().keySet()
					+ " params=" + info.params().keySet());
		}
		return List.copyOf(lines);
	}
}

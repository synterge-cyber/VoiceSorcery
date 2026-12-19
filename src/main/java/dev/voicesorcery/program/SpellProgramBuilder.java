package dev.voicesorcery.program;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Fluent typed builder for schema-2 spell programs. Built graphs are ordinary
 * programs with no hidden names or engine special cases.
 */
public final class SpellProgramBuilder {
	public enum Kind {
		PROJECTILE,
		BEAM,
		CONE,
		SKYFALL,
		ZONE,
		AURA,
		TELEPORT,
		SIGIL
	}

	public record Timing(TimingKind kind, int ticks, int durationTicks, int intervalTicks, int count) {
		public static Timing instant() {
			return new Timing(TimingKind.INSTANT, 0, 0, 0, 1);
		}

		public static Timing charge(int ticks) {
			return new Timing(TimingKind.CHARGE, ticks, 0, 0, 1);
		}

		public static Timing repeat(int count, int intervalTicks) {
			return new Timing(TimingKind.REPEAT, 0, 0, intervalTicks, count);
		}

		public static Timing persist(int durationTicks, int intervalTicks) {
			return new Timing(TimingKind.PERSIST, 0, durationTicks, intervalTicks, 1);
		}

		public static Timing delay(int ticks) {
			return new Timing(TimingKind.DELAY, ticks, 0, 0, 1);
		}
	}

	public record Cost(CostKind kind, double amount) {
		public static Cost aether(double amount) {
			return new Cost(CostKind.AETHER, amount);
		}

		public static Cost cooldown(int ticks) {
			return new Cost(CostKind.COOLDOWN, ticks);
		}

		public static Cost chargeTime(int ticks) {
			return new Cost(CostKind.CHARGE_TIME, ticks);
		}

		public static Cost healthToll(double hp) {
			return new Cost(CostKind.HEALTH_TOLL, hp);
		}
	}

	private String entryId;
	private String currentId;
	private int idCounter = 1;
	private final List<ProgramNode> nodes = new ArrayList<>();
	private final List<ProgramEdge> edges = new ArrayList<>();

	private SpellProgramBuilder() {
	}

	public static SpellProgramBuilder program() {
		return new SpellProgramBuilder();
	}

	public static SpellProgramBuilder from(SpellProgram program) {
		Objects.requireNonNull(program, "program");
		SpellProgramBuilder builder = new SpellProgramBuilder();
		builder.entryId = program.entryId();
		builder.nodes.addAll(program.nodes());
		builder.edges.addAll(program.edges());
		builder.currentId = program.entryId();
		return builder;
	}

	public SpellProgramBuilder entryEmitter(Kind kind) {
		return entryEmitter(EmitterKind.valueOf(Objects.requireNonNull(kind, "kind").name()));
	}

	public SpellProgramBuilder entryEmitter(EmitterKind kind) {
		Objects.requireNonNull(kind, "kind");
		EmitterNode node = defaultEmitter(nextId(kind.name().toLowerCase()), kind);
		nodes.add(node);
		entryId = node.id();
		currentId = node.id();
		return this;
	}

	public SpellProgramBuilder entryTiming(Timing timing) {
		TimingNode node = toNode(nextId(timing.kind().name().toLowerCase()), timing);
		nodes.add(node);
		entryId = node.id();
		currentId = node.id();
		return this;
	}

	public SpellProgramBuilder entryNode(ProgramNode node) {
		Objects.requireNonNull(node, "node");
		nodes.add(node);
		entryId = node.id();
		currentId = node.id();
		return this;
	}

	public SpellProgramBuilder select(String nodeId) {
		requireNode(nodeId);
		currentId = nodeId;
		return this;
	}

	public SpellProgramBuilder node(ProgramNode node) {
		Objects.requireNonNull(node, "node");
		nodes.add(node);
		if (entryId == null) {
			entryId = node.id();
			currentId = node.id();
		}
		return this;
	}

	public SpellProgramBuilder edge(String from, ProgramPort port, String to) {
		edges.add(new ProgramEdge(from, port, to));
		return this;
	}

	public SpellProgramBuilder attach(String parentId, ProgramPort port) {
		requireNode(parentId);
		currentId = parentId;
		return this;
	}

	public SpellProgramBuilder shape(ShapeKind kind) {
		return shape(defaultShape(nextId("shape"), Objects.requireNonNull(kind, "kind")));
	}

	public SpellProgramBuilder shape(ShapeNode node) {
		Objects.requireNonNull(node, "node");
		requireCurrent();
		nodes.add(node);
		edges.add(new ProgramEdge(currentId, ProgramPort.SHAPE, node.id()));
		currentId = node.id();
		return this;
	}

	public SpellProgramBuilder effect(Identifier effect) {
		return effect(new EffectNode(nextId("effect"), effect, null, 1.0, true));
	}

	public SpellProgramBuilder effect(Identifier effect, @Nullable Identifier mutation) {
		return effect(new EffectNode(nextId("effect"), effect, mutation, 1.0, true));
	}

	public SpellProgramBuilder effect(Identifier effect, @Nullable Identifier mutation, double potency, boolean primary) {
		return effect(new EffectNode(nextId("effect"), effect, mutation, potency, primary));
	}

	public SpellProgramBuilder effect(EffectNode node) {
		Objects.requireNonNull(node, "node");
		requireCurrent();
		nodes.add(node);
		ProgramPort port = currentCategory() == dev.voicesorcery.program.model.NodeCategory.TIMING
				? ProgramPort.NEXT : ProgramPort.ACTION;
		edges.add(new ProgramEdge(currentId, port, node.id()));
		currentId = node.id();
		return this;
	}

	public SpellProgramBuilder timing(Timing timing) {
		Objects.requireNonNull(timing, "timing");
		return timing(toNode(nextId(timing.kind().name().toLowerCase()), timing));
	}

	public SpellProgramBuilder timing(TimingNode node) {
		Objects.requireNonNull(node, "node");
		requireCurrent();
		nodes.add(node);
		var category = currentCategory();
		ProgramPort port = switch (category) {
			case EMITTER -> ProgramPort.TIMING;
			case TIMING -> ProgramPort.NEXT;
			case SHAPE, TRIGGER, EFFECT, COST -> ProgramPort.ACTION;
		};
		edges.add(new ProgramEdge(currentId, port, node.id()));
		currentId = node.id();
		return this;
	}

	public SpellProgramBuilder trigger(TriggerKind kind, int maxFires) {
		return trigger(new TriggerNode(nextId("trigger"), kind, maxFires, 0, 0.0));
	}

	public SpellProgramBuilder trigger(TriggerKind kind, int maxFires, int durationTicks, double absorptionHp) {
		return trigger(new TriggerNode(nextId("trigger"), kind, maxFires, durationTicks, absorptionHp));
	}

	public SpellProgramBuilder trigger(TriggerNode node) {
		Objects.requireNonNull(node, "node");
		requireCurrent();
		nodes.add(node);
		edges.add(new ProgramEdge(currentId, ProgramPort.TRIGGER, node.id()));
		currentId = node.id();
		return this;
	}

	public SpellProgramBuilder cost(Cost cost) {
		Objects.requireNonNull(cost, "cost");
		return cost(new CostNode(nextId("cost"), cost.kind(), cost.amount()));
	}

	public SpellProgramBuilder cost(CostNode node) {
		Objects.requireNonNull(node, "node");
		if (entryId == null) {
			throw new IllegalStateException("entry node required before cost");
		}
		nodes.add(node);
		edges.add(new ProgramEdge(entryId, ProgramPort.COST, node.id()));
		return this;
	}

	public SpellProgramBuilder withEffect(String nodeId, Identifier effect, @Nullable Identifier mutation) {
		ProgramNode existing = requireNode(nodeId);
		if (!(existing instanceof EffectNode effectNode)) {
			throw new IllegalArgumentException("Node is not an EffectNode: " + nodeId);
		}
		return replaceNode(nodeId, new EffectNode(nodeId, effect, mutation, effectNode.potency(), effectNode.primary()));
	}

	public SpellProgramBuilder withParam(String nodeId, String name, double value) {
		ProgramNode existing = requireNode(nodeId);
		ProgramNode changed = ProgramCapabilities.withParam(existing, name, value);
		if (changed == null) {
			throw new IllegalArgumentException("Unknown param '" + name + "' for node " + nodeId);
		}
		return replaceNode(nodeId, changed);
	}

	public SpellProgramBuilder withParam(String nodeId, String name, int value) {
		ProgramNode existing = requireNode(nodeId);
		ProgramNode changed = ProgramCapabilities.withParam(existing, name, value);
		if (changed == null) {
			throw new IllegalArgumentException("Unknown param '" + name + "' for node " + nodeId);
		}
		return replaceNode(nodeId, changed);
	}

	public SpellProgramBuilder withParam(String nodeId, String name, boolean value) {
		ProgramNode existing = requireNode(nodeId);
		ProgramNode changed = ProgramCapabilities.withParam(existing, name, value);
		if (changed == null) {
			throw new IllegalArgumentException("Unknown param '" + name + "' for node " + nodeId);
		}
		return replaceNode(nodeId, changed);
	}

	public SpellProgramBuilder replaceNode(String nodeId, ProgramNode replacement) {
		Objects.requireNonNull(replacement, "replacement");
		if (!replacement.id().equals(nodeId)) {
			throw new IllegalArgumentException("Replacement id must match " + nodeId);
		}
		for (int i = 0; i < nodes.size(); i++) {
			if (nodes.get(i).id().equals(nodeId)) {
				nodes.set(i, replacement);
				return this;
			}
		}
		throw new IllegalArgumentException("Unknown node: " + nodeId);
	}

	public SpellProgramBuilder setEntry(String nodeId) {
		requireNode(nodeId);
		entryId = nodeId;
		currentId = nodeId;
		return this;
	}

	public @Nullable String entryId() {
		return entryId;
	}

	public String currentId() {
		return currentId;
	}

	public List<ProgramNode> nodes() {
		return List.copyOf(nodes);
	}

	public List<ProgramEdge> edges() {
		return List.copyOf(edges);
	}

	public SpellProgram build() {
		if (entryId == null) {
			throw new IllegalStateException("Program has no entry node");
		}
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, entryId, nodes, edges);
	}

	private void requireCurrent() {
		if (currentId == null) {
			throw new IllegalStateException("No current node; add an entry or select a node first");
		}
	}

	private ProgramNode requireNode(String id) {
		for (ProgramNode node : nodes) {
			if (node.id().equals(id)) {
				return node;
			}
		}
		throw new IllegalArgumentException("Unknown node: " + id);
	}

	private dev.voicesorcery.program.model.NodeCategory currentCategory() {
		return requireNode(currentId).category();
	}

	private String nextId(String prefix) {
		String id = prefix.isBlank() ? "node" : prefix;
		while (hasId(id)) {
			id = prefix + "_" + idCounter++;
		}
		return id;
	}

	private boolean hasId(String id) {
		for (ProgramNode node : nodes) {
			if (node.id().equals(id)) {
				return true;
			}
		}
		return id.equals(entryId);
	}

	private static EmitterNode defaultEmitter(String id, EmitterKind kind) {
		return switch (kind) {
			case PROJECTILE -> new EmitterNode(id, kind, 1.5, 80, 1, 1.0, 0.0, 0.0, 0.0,
					1, 0.0, 0.0, 0.0, 2.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
			case BEAM -> new EmitterNode(id, kind, 0.0, 1, 1, 1.0, 12.0, 0.35, 0.0,
					1, 0.0, 0.0, 0.0, 2.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
			case CONE -> new EmitterNode(id, kind, 0.0, 1, 6, 1.0, 4.0, 0.0, 30.0,
					1, 0.0, 0.0, 0.0, 2.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
			case SKYFALL -> new EmitterNode(id, kind, 0.0, 1, 8, 1.0, 8.0, 0.0, 0.0,
					4, 1.0, 6.0, 0.0, 2.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
			case ZONE -> new EmitterNode(id, kind, 0.0, 1, 8, 1.0, 8.0, 0.0, 0.0,
					1, 0.0, 0.0, 0.0, 3.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
			case AURA -> new EmitterNode(id, kind, 0.0, 1, 8, 1.0, 0.0, 0.0, 0.0,
					1, 0.0, 0.0, 0.0, 3.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
			case TELEPORT -> new EmitterNode(id, kind, 0.0, 1, 1, 1.0, 15.0, 0.0, 0.0,
					1, 0.0, 0.0, 0.0, 0.0, 15.0, 0, 0, 0.0, 0, 0.0, false);
			case SIGIL -> new EmitterNode(id, kind, 0.0, 1, 1, 1.0, 16.0, 0.0, 0.0,
					1, 0.0, 0.0, 0.0, 2.5, 0.0, 0, 0, 0.0, 0, 0.0, false);
		};
	}

	private static ShapeNode defaultShape(String id, ShapeKind kind) {
		return switch (kind) {
			case POINT -> new ShapeNode(id, kind, 0.0, 8.0, 0.0, 8.0, 0.0, "aim");
			case SPHERE -> new ShapeNode(id, kind, 2.0, 0.0, 0.0, 0.0, 0.0, "aim");
			case CONE -> new ShapeNode(id, kind, 0.0, 4.0, 30.0, 4.0, 0.0, "aim");
			case LINE -> new ShapeNode(id, kind, 0.0, 12.0, 0.0, 12.0, 0.7, "aim");
			case SELF -> new ShapeNode(id, kind, 2.0, 0.0, 0.0, 0.0, 0.0, "self");
			case ZONE -> new ShapeNode(id, kind, 3.0, 0.0, 0.0, 0.0, 0.0, "aim");
			case SEEK -> new ShapeNode(id, kind, 0.0, 24.0, 0.0, 24.0, 0.0, "aim");
		};
	}

	private static TimingNode toNode(String id, Timing timing) {
		return switch (timing.kind()) {
			case INSTANT -> TimingNode.instant(id);
			case CHARGE -> TimingNode.charge(id, timing.ticks());
			case REPEAT -> TimingNode.repeat(id, timing.count(), timing.intervalTicks());
			case PERSIST -> TimingNode.persist(id, timing.durationTicks(), timing.intervalTicks());
			case DELAY -> TimingNode.delay(id, timing.ticks());
		};
	}
}

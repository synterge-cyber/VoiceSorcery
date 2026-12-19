package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import dev.voicesorcery.program.ProgramCanonicalizer;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellShareCode;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.NodeCategory;
import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamSpec;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamType;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Bounded, pure client-side editing model for an Advanced Forge draft graph.
 * Every mutation is deterministic and local; the server remains authoritative
 * for validation, ownership, budgets, signatures, and inscription.
 */
public final class AdvancedForgeDraft {
	public static final int MAX_NODES = 32;
	public static final int MAX_EDGES = 64;
	private static final Pattern NODE_ID = Pattern.compile("[a-z][a-z0-9_]{0,31}");
	private static final String DEFAULT_STARTER = "starter_fire_dart";

	public record ImportResult(boolean success, String error) {
		public ImportResult {
			error = error == null ? "" : error;
		}
	}

	private String entryId;
	private final List<ProgramNode> nodes = new ArrayList<>();
	private final List<ProgramEdge> edges = new ArrayList<>();

	private AdvancedForgeDraft(String entryId, List<ProgramNode> nodes, List<ProgramEdge> edges) {
		this.entryId = entryId;
		this.nodes.addAll(nodes);
		this.edges.addAll(edges);
	}

	public static AdvancedForgeDraft starter() {
		return fromTemplate(DEFAULT_STARTER);
	}

	public static AdvancedForgeDraft fromTemplate(String templateId) {
		SpellcraftTemplates.Template template = SpellcraftTemplates.find(templateId);
		if (template == null) {
			throw new IllegalArgumentException("Unknown template: " + templateId);
		}
		return fromProgram(template.build());
	}

	public static AdvancedForgeDraft fromProgram(SpellProgram program) {
		Objects.requireNonNull(program, "program");
		if (program.nodes().isEmpty()) {
			throw new IllegalArgumentException("Program has no nodes");
		}
		if (program.nodes().size() > MAX_NODES) {
			throw new IllegalArgumentException("Program exceeds draft node bound");
		}
		if (program.edges().size() > MAX_EDGES) {
			throw new IllegalArgumentException("Program exceeds draft edge bound");
		}
		return new AdvancedForgeDraft(program.entryId(), program.nodes(), program.edges());
	}

	public AdvancedForgeDraft copy() {
		return new AdvancedForgeDraft(entryId, nodes, edges);
	}

	public String entryId() {
		return entryId;
	}

	public List<ProgramNode> nodes() {
		return List.copyOf(nodes);
	}

	public List<ProgramEdge> edges() {
		return List.copyOf(edges);
	}

	public @Nullable ProgramNode node(String id) {
		for (ProgramNode node : nodes) {
			if (node.id().equals(id)) {
				return node;
			}
		}
		return null;
	}

	public boolean hasNode(String id) {
		return node(id) != null;
	}

	public SpellProgram toProgram() {
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, entryId, nodes, edges);
	}

	/**
	 * Raw editable JSON for server previews; local IDs and possibly invalid
	 * topology are preserved so the server validator can report structured
	 * errors instead of failing client-side.
	 */
	public String snapshotJson() {
		return SpellProgramCodec.encodeRaw(toProgram());
	}

	public String canonicalJsonOrEmpty() {
		try {
			return SpellProgramCodec.encodeCanonical(toProgram());
		} catch (RuntimeException exception) {
			return "";
		}
	}

	public String shareCodeOrEmpty() {
		try {
			return SpellShareCode.encode(SpellProgramCodec.decode(snapshotJson()));
		} catch (RuntimeException exception) {
			return "";
		}
	}

	public ImportResult importCodeOrJson(String raw) {
		String trimmed = raw == null ? "" : raw.trim();
		if (trimmed.isEmpty()) {
			return new ImportResult(false, "empty");
		}
		try {
			SpellProgram decoded;
			if (SpellShareCode.looksLikeShareCode(trimmed)) {
				decoded = SpellShareCode.decode(trimmed);
			} else {
				if (trimmed.length() > SpellShareCode.MAX_DOCUMENT_CHARS) {
					return new ImportResult(false, "document_too_large");
				}
				decoded = SpellProgramCodec.decode(trimmed);
			}
			if (decoded.nodes().isEmpty()) {
				return new ImportResult(false, "empty_program");
			}
			if (decoded.nodes().size() > MAX_NODES) {
				return new ImportResult(false, "node_limit");
			}
			if (decoded.edges().size() > MAX_EDGES) {
				return new ImportResult(false, "edge_limit");
			}
			SpellProgram canonical;
			try {
				canonical = ProgramCanonicalizer.canonicalize(decoded);
			} catch (RuntimeException exception) {
				return new ImportResult(false, exception.getMessage() == null ? "invalid_program" : exception.getMessage());
			}
			nodes.clear();
			edges.clear();
			entryId = canonical.entryId();
			nodes.addAll(canonical.nodes());
			edges.addAll(canonical.edges());
			return new ImportResult(true, "");
		} catch (RuntimeException exception) {
			String message = exception.getMessage();
			return new ImportResult(false, message == null ? "invalid_program" : message);
		}
	}

	public String nextNodeId(String prefix) {
		String raw = prefix == null || prefix.isBlank() ? "node" : prefix.toLowerCase(java.util.Locale.ROOT)
				.replaceAll("[^a-z0-9_]", "_");
		if (raw.isEmpty() || !Character.isLetter(raw.charAt(0))) {
			raw = "node_" + raw;
		}
		if (raw.length() > 32) {
			raw = raw.substring(0, 32);
		}
		if (!usedIds().contains(raw)) {
			return raw;
		}
		for (int index = 2; index < 10000; index++) {
			String suffix = "_" + index;
			int keep = Math.max(1, 32 - suffix.length());
			String base = raw.length() > keep ? raw.substring(0, keep) : raw;
			String candidate = base + suffix;
			if (!usedIds().contains(candidate)) {
				return candidate;
			}
		}
		throw new IllegalStateException("No available node id");
	}

	private Set<String> usedIds() {
		Set<String> ids = new LinkedHashSet<>();
		for (ProgramNode node : nodes) {
			ids.add(node.id());
		}
		return ids;
	}

	public boolean addNode(ProgramNode node) {
		if (node == null || node.id() == null || !NODE_ID.matcher(node.id()).matches()) {
			return false;
		}
		if (nodes.size() >= MAX_NODES || hasNode(node.id())) {
			return false;
		}
		nodes.add(node);
		return true;
	}

	public boolean removeNode(String id) {
		if (nodes.size() <= 1 || !hasNode(id)) {
			return false;
		}
		nodes.removeIf(node -> node.id().equals(id));
		edges.removeIf(edge -> edge.from().equals(id) || edge.to().equals(id));
		if (id.equals(entryId)) {
			entryId = nodes.get(0).id();
		}
		return true;
	}

	public @Nullable String duplicateNode(String id) {
		ProgramNode existing = node(id);
		if (existing == null || nodes.size() >= MAX_NODES) {
			return null;
		}
		String suffix = "_copy";
		int keep = Math.max(1, 32 - suffix.length());
		String base = id.length() > keep ? id.substring(0, keep) : id;
		String candidate = base + suffix;
		int counter = 2;
		while (usedIds().contains(candidate)) {
			suffix = "_copy" + counter++;
			keep = Math.max(1, 32 - suffix.length());
			base = id.length() > keep ? id.substring(0, keep) : id;
			candidate = base + suffix;
		}
		ProgramNode copy = withId(existing, candidate);
		nodes.add(copy);
		return candidate;
	}

	public boolean replaceNode(ProgramNode replacement) {
		if (replacement == null || !hasNode(replacement.id())) {
			return false;
		}
		for (int index = 0; index < nodes.size(); index++) {
			if (nodes.get(index).id().equals(replacement.id())) {
				nodes.set(index, replacement);
				return true;
			}
		}
		return false;
	}

	public boolean setEntry(String id) {
		if (!hasNode(id)) {
			return false;
		}
		entryId = id;
		return true;
	}

	public boolean setParam(String nodeId, String param, Object value) {
		ProgramNode existing = node(nodeId);
		if (existing == null || param == null || value == null) {
			return false;
		}
		ProgramCapabilities.KindInfo info = ProgramCapabilities.info(existing);
		if (info == null) {
			return false;
		}
		ParamSpec spec = info.params().get(param);
		if (spec == null) {
			return false;
		}
		Object coerced = coerce(spec, value);
		if (coerced == null) {
			return false;
		}
		ProgramNode updated = ProgramCapabilities.withParam(existing, param, coerced);
		return updated != null && replaceNode(updated);
	}

	private static @Nullable Object coerce(ParamSpec spec, Object value) {
		return switch (spec.type()) {
			case NUMBER -> {
				if (!(value instanceof Number number)) {
					yield null;
				}
				double raw = number.doubleValue();
				if (!Double.isFinite(raw)) {
					yield null;
				}
				yield Math.max(spec.min(), Math.min(spec.max(), raw));
			}
			case INTEGER -> {
				if (!(value instanceof Number number)) {
					yield null;
				}
				double raw = number.doubleValue();
				if (!Double.isFinite(raw)) {
					yield null;
				}
				long rounded = Math.round(raw);
				long clamped = Math.max((long) Math.ceil(spec.min()),
						Math.min((long) Math.floor(spec.max()), rounded));
				yield (int) clamped;
			}
			case BOOLEAN -> {
				if (value instanceof Boolean bool) {
					yield bool;
				}
				if (value instanceof String text) {
					if ("true".equalsIgnoreCase(text)) {
						yield true;
					}
					if ("false".equalsIgnoreCase(text)) {
						yield false;
					}
				}
				yield null;
			}
			case STRING -> {
				if (!(value instanceof String text)) {
					yield null;
				}
				String trimmed = text.trim();
				if (trimmed.isEmpty() || trimmed.length() > 32) {
					yield null;
				}
				yield trimmed;
			}
		};
	}

	public boolean addEdge(String from, ProgramPort port, String to) {
		if (from == null || to == null || port == null || from.equals(to)) {
			return false;
		}
		if (!hasNode(from) || !hasNode(to) || edges.size() >= MAX_EDGES) {
			return false;
		}
		ProgramEdge edge = new ProgramEdge(from, port, to);
		if (edges.contains(edge)) {
			return false;
		}
		edges.add(edge);
		return true;
	}

	public boolean removeEdge(ProgramEdge edge) {
		return edge != null && edges.remove(edge);
	}

	public static ProgramNode createNode(NodeCategory category, String kind, String id,
			@Nullable Identifier effect, @Nullable Identifier mutation) {
		Objects.requireNonNull(category, "category");
		Objects.requireNonNull(id, "id");
		return switch (category) {
			case EMITTER -> defaultEmitter(id, EmitterKind.valueOf(Objects.requireNonNull(kind, "kind")));
			case SHAPE -> defaultShape(id, ShapeKind.valueOf(Objects.requireNonNull(kind, "kind")));
			case TIMING -> defaultTiming(id, TimingKind.valueOf(Objects.requireNonNull(kind, "kind")));
			case TRIGGER -> new TriggerNode(id, TriggerKind.valueOf(Objects.requireNonNull(kind, "kind")), 1, 0, 0.0);
			case COST -> defaultCost(id, CostKind.valueOf(Objects.requireNonNull(kind, "kind")));
			case EFFECT -> new EffectNode(id,
					effect == null ? WordRegistry.EMBER : effect,
					mutation, 1.0, true);
		};
	}

	public static ProgramNode withId(ProgramNode node, String id) {
		if (node instanceof EmitterNode emitter) return emitter.withId(id);
		if (node instanceof EffectNode effect) return effect.withId(id);
		if (node instanceof ShapeNode shape) return shape.withId(id);
		if (node instanceof TimingNode timing) return timing.withId(id);
		if (node instanceof TriggerNode trigger) return trigger.withId(id);
		if (node instanceof CostNode cost) return cost.withId(id);
		throw new IllegalArgumentException("Unknown node: " + node);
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

	private static TimingNode defaultTiming(String id, TimingKind kind) {
		return switch (kind) {
			case INSTANT -> TimingNode.instant(id);
			case CHARGE -> TimingNode.charge(id, 20);
			case REPEAT -> TimingNode.repeat(id, 2, 10);
			case PERSIST -> TimingNode.persist(id, 100, 20);
			case DELAY -> TimingNode.delay(id, 10);
		};
	}

	private static CostNode defaultCost(String id, CostKind kind) {
		return switch (kind) {
			case AETHER -> CostNode.of(id, kind, 5.0);
			case COOLDOWN -> CostNode.of(id, kind, 20.0);
			case CHARGE_TIME -> CostNode.of(id, kind, 10.0);
			case HEALTH_TOLL -> CostNode.of(id, kind, 1.0);
		};
	}

	/** Convenience for callers that build fresh node IDs from a category and kind. */
	public String addDefaultNode(NodeCategory category, String kind, @Nullable Identifier effect,
			@Nullable Identifier mutation) {
		String prefix = kind == null ? category.code() : kind.toLowerCase(java.util.Locale.ROOT);
		if (category == NodeCategory.EFFECT) {
			prefix = "effect";
		}
		String id = nextNodeId(prefix);
		ProgramNode node = createNode(category, kind, id, effect, mutation);
		return addNode(node) ? id : null;
	}
}

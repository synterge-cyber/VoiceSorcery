package dev.voicesorcery.program;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;

/**
 * Deterministic graph canonicalizer: computes structural fingerprints from the
 * entry, sorts children by port and structure, and reassigns stable IDs
 * ({@code n0}, {@code n1}, ...). Local IDs and input list ordering are never
 * part of the canonical form.
 */
public final class ProgramCanonicalizer {
	private ProgramCanonicalizer() {
	}

	public static SpellProgram canonicalize(SpellProgram program) {
		Map<String, ProgramNode> byId = new LinkedHashMap<>();
		for (ProgramNode node : program.nodes()) {
			if (node == null) {
				throw new IllegalArgumentException("Null node in program");
			}
			if (byId.put(node.id(), node) != null) {
				throw new IllegalArgumentException("Duplicate node id: " + node.id());
			}
		}
		ProgramNode entry = byId.get(program.entryId());
		if (entry == null) {
			throw new IllegalArgumentException("Unknown entry node: " + program.entryId());
		}
		Map<String, List<ProgramEdge>> outgoing = new LinkedHashMap<>();
		for (ProgramNode node : program.nodes()) {
			outgoing.put(node.id(), new ArrayList<>());
		}
		Set<String> edgeKeys = new HashSet<>();
		for (ProgramEdge edge : program.edges()) {
			if (!byId.containsKey(edge.from()) || !byId.containsKey(edge.to())) {
				throw new IllegalArgumentException("Edge references unknown node: " + edge.from() + " -> " + edge.to());
			}
			if (!edgeKeys.add(edge.from() + "\0" + edge.port() + "\0" + edge.to())) {
				throw new IllegalArgumentException("Duplicate edge: " + edge);
			}
			outgoing.get(edge.from()).add(edge);
		}
		// Structural fingerprints (memoized); detect cycles and reachability.
		Map<String, String> fingerprintCache = new HashMap<>();
		Map<String, Integer> state = new HashMap<>();
		Map<String, List<ChildRef>> childCache = new HashMap<>();
		collectChildren(entry.id(), byId, outgoing, state, fingerprintCache, childCache);
		if (fingerprintCache.size() != byId.size()) {
			throw new IllegalArgumentException("Program contains unreachable or orphan nodes");
		}
		List<ProgramNode> canonicalNodes = new ArrayList<>();
		List<ProgramEdge> canonicalEdges = new ArrayList<>();
		Map<String, String> newIds = new HashMap<>();
		assign(entry.id(), "n0", byId, outgoing, childCache, fingerprintCache, newIds, canonicalNodes, canonicalEdges);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "n0", canonicalNodes, canonicalEdges);
	}

	private record ChildRef(String port, String childId, String fingerprint) {
	}

	private static void collectChildren(
			String nodeId,
			Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing,
			Map<String, Integer> state,
			Map<String, String> fingerprintCache,
			Map<String, List<ChildRef>> childCache
	) {
		Integer current = state.get(nodeId);
		if (current != null) {
			if (current == 1) {
				throw new IllegalArgumentException("Program graph contains a cycle");
			}
			return;
		}
		state.put(nodeId, 1);
		ProgramNode node = byId.get(nodeId);
		List<ChildRef> refs = new ArrayList<>();
		for (ProgramEdge edge : outgoing.get(nodeId)) {
			collectChildren(edge.to(), byId, outgoing, state, fingerprintCache, childCache);
			refs.add(new ChildRef(edge.port().name(), edge.to(), fingerprintCache.get(edge.to())));
		}
		refs.sort(Comparator
				.comparingInt((ChildRef ref) -> portOrder(ref.port()))
				.thenComparing(ChildRef::fingerprint)
				.thenComparing(ChildRef::childId));
		childCache.put(nodeId, refs);
		fingerprintCache.put(nodeId, fingerprint(node, refs));
		state.put(nodeId, 2);
	}

	private static int portOrder(String port) {
		return dev.voicesorcery.program.model.ProgramPort.valueOf(port).ordinal();
	}

	private static String fingerprint(ProgramNode node, List<ChildRef> children) {
		StringBuilder builder = new StringBuilder();
		builder.append(node.category().code()).append(':');
		switch (node) {
			case dev.voicesorcery.program.model.EmitterNode emitter -> builder.append(emitter.kind().name());
			case dev.voicesorcery.program.model.EffectNode effect -> builder
					.append(effect.effect()).append('/').append(effect.mutation() == null ? "-" : effect.mutation());
			case dev.voicesorcery.program.model.ShapeNode shape -> builder.append(shape.kind().name());
			case dev.voicesorcery.program.model.TimingNode timing -> builder.append(timing.kind().name());
			case dev.voicesorcery.program.model.TriggerNode trigger -> builder.append(trigger.kind().name());
			case dev.voicesorcery.program.model.CostNode cost -> builder.append(cost.kind().name());
		}
		builder.append('|').append(ProgramCapabilities.params(node));
		for (ChildRef child : children) {
			builder.append('|').append(child.port()).append('>').append(child.fingerprint());
		}
		return builder.toString();
	}

	private static void assign(
			String oldId,
			String newId,
			Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing,
			Map<String, List<ChildRef>> childCache,
			Map<String, String> fingerprintCache,
			Map<String, String> newIds,
			List<ProgramNode> canonicalNodes,
			List<ProgramEdge> canonicalEdges
	) {
		if (newIds.containsKey(oldId)) {
			throw new IllegalArgumentException("Program node has multiple parents: " + oldId);
		}
		newIds.put(oldId, newId);
		boolean first = canonicalNodes.isEmpty();
		if (first) {
			canonicalNodes.add(rename(byId.get(oldId), newId));
		}
		// Build stable sorted children and canonicalize recursively. We rename the
		// node at its assigned position, using a map because pre-order children are
		// appended directly after the parent.
		List<ChildRef> children = new ArrayList<>(childCache.get(oldId));
		children.sort(Comparator
				.comparingInt((ChildRef ref) -> portOrder(ref.port()))
				.thenComparing(ChildRef::fingerprint)
				.thenComparing(ChildRef::childId));
		// Count of nodes already assigned determines next canonical id.
		for (ChildRef child : children) {
			if (newIds.containsKey(child.childId())) {
				throw new IllegalArgumentException("Program node has multiple parents: " + child.childId());
			}
			String childNewId = "n" + canonicalNodes.size();
			newIds.put(child.childId(), childNewId);
			canonicalNodes.add(rename(byId.get(child.childId()), childNewId));
			canonicalEdges.add(new ProgramEdge(newId, dev.voicesorcery.program.model.ProgramPort.valueOf(child.port()), childNewId));
			assignChildren(child.childId(), childNewId, byId, childCache, newIds, canonicalNodes, canonicalEdges);
		}
	}

	private static void assignChildren(
			String oldId,
			String newId,
			Map<String, ProgramNode> byId,
			Map<String, List<ChildRef>> childCache,
			Map<String, String> newIds,
			List<ProgramNode> canonicalNodes,
			List<ProgramEdge> canonicalEdges
	) {
		List<ChildRef> children = new ArrayList<>(childCache.get(oldId));
		children.sort(Comparator
				.comparingInt((ChildRef ref) -> portOrder(ref.port()))
				.thenComparing(ChildRef::fingerprint)
				.thenComparing(ChildRef::childId));
		for (ChildRef child : children) {
			if (newIds.containsKey(child.childId())) {
				throw new IllegalArgumentException("Program node has multiple parents: " + child.childId());
			}
			String childNewId = "n" + canonicalNodes.size();
			newIds.put(child.childId(), childNewId);
			canonicalNodes.add(rename(byId.get(child.childId()), childNewId));
			canonicalEdges.add(new ProgramEdge(newId, dev.voicesorcery.program.model.ProgramPort.valueOf(child.port()), childNewId));
			assignChildren(child.childId(), childNewId, byId, childCache, newIds, canonicalNodes, canonicalEdges);
		}
	}

	private static ProgramNode rename(ProgramNode node, String newId) {
		if (node instanceof dev.voicesorcery.program.model.EmitterNode n) return n.withId(newId);
		if (node instanceof dev.voicesorcery.program.model.EffectNode n) return n.withId(newId);
		if (node instanceof dev.voicesorcery.program.model.ShapeNode n) return n.withId(newId);
		if (node instanceof dev.voicesorcery.program.model.TimingNode n) return n.withId(newId);
		if (node instanceof dev.voicesorcery.program.model.TriggerNode n) return n.withId(newId);
		if (node instanceof dev.voicesorcery.program.model.CostNode n) return n.withId(newId);
		throw new IllegalArgumentException("Unknown node");
	}
}

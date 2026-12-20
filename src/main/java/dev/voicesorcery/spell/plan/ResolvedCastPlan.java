package dev.voicesorcery.spell.plan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import dev.voicesorcery.program.compile.CostPlan;

import org.jetbrains.annotations.Nullable;

/**
 * Immutable resolved cast plan: the single representation shared by preview,
 * charged cost and execution. Descendants (scheduled impacts, pulses, split
 * children, triggers) reference this snapshot instead of recomputing geometry
 * from mutable configuration or later equipment.
 */
public final class ResolvedCastPlan {
	private final String sourceSignature;
	private final boolean legacy;
	private final List<ResolvedOperation> operations;
	private final Map<String, ResolvedOperation> byNodeId;
	private final Map<String, ResolvedOperation> byShapeNodeId;
	private final List<EffectiveValueNote> notes;
	private final CostPlan cost;
	private final double visualMagnitude;

	public ResolvedCastPlan(
			String sourceSignature,
			boolean legacy,
			List<ResolvedOperation> operations,
			List<EffectiveValueNote> notes,
			CostPlan cost,
			double visualMagnitude
	) {
		this.sourceSignature = Objects.requireNonNullElse(sourceSignature, "");
		this.legacy = legacy;
		this.operations = List.copyOf(operations == null ? List.of() : operations);
		LinkedHashMap<String, ResolvedOperation> nodes = new LinkedHashMap<>();
		LinkedHashMap<String, ResolvedOperation> shapes = new LinkedHashMap<>();
		for (ResolvedOperation operation : this.operations) {
			nodes.put(operation.nodeId(), operation);
			if (operation.shapeNodeId() != null) {
				shapes.put(operation.shapeNodeId(), operation);
			}
		}
		this.byNodeId = Collections.unmodifiableMap(nodes);
		this.byShapeNodeId = Collections.unmodifiableMap(shapes);
		this.notes = List.copyOf(notes == null ? List.of() : notes);
		this.cost = Objects.requireNonNull(cost, "cost");
		this.visualMagnitude = Double.isFinite(visualMagnitude) && visualMagnitude > 0.0 ? visualMagnitude : 1.0;
	}

	public String sourceSignature() {
		return sourceSignature;
	}

	public boolean legacy() {
		return legacy;
	}

	public List<ResolvedOperation> operations() {
		return operations;
	}

	public @Nullable ResolvedOperation operation(String nodeId) {
		return nodeId == null ? null : byNodeId.get(nodeId);
	}

	/** Resolved operation owning a shape node (used by shape execution). */
	public @Nullable ResolvedOperation operationForShape(String shapeNodeId) {
		return shapeNodeId == null ? null : byShapeNodeId.get(shapeNodeId);
	}

	public @Nullable ResolvedOperation primaryOperation() {
		return operations.isEmpty() ? null : operations.get(0);
	}

	public List<EffectiveValueNote> notes() {
		return notes;
	}

	public boolean hasNotes() {
		return !notes.isEmpty();
	}

	public CostPlan cost() {
		return cost;
	}

	public double visualMagnitude() {
		return visualMagnitude;
	}

	public double effectiveRadius() {
		double max = 0.0;
		for (ResolvedOperation operation : operations) {
			max = Math.max(max, operation.radius());
			if (operation.burst().enabled()) {
				max = Math.max(max, operation.burst().radius());
			}
		}
		return max;
	}

	public double effectiveBurstRadius() {
		double max = 0.0;
		for (ResolvedOperation operation : operations) {
			if (operation.burst().enabled()) {
				max = Math.max(max, operation.burst().radius());
			}
		}
		return max;
	}

	public @Nullable ResolvedBurst primaryBurst() {
		for (ResolvedOperation operation : operations) {
			if (operation.burst().enabled()) {
				return operation.burst();
			}
		}
		return null;
	}

	public List<EffectiveValueNote> requestedVsEffectiveNotes() {
		return new ArrayList<>(notes);
	}
}

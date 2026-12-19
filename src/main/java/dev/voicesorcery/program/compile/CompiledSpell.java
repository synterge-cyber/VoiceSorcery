package dev.voicesorcery.program.compile;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.model.ProgramNode;
import org.jetbrains.annotations.Nullable;

/** Immutable compiled spell shared by preview, cost, persistence tooling and runtime. */
public final class CompiledSpell {
	private final SpellDocument source;
	private final SpellProgram canonicalProgram;
	private final String canonicalDocumentJson;
	private final String sourceSignature;
	private final CompiledOp entryOp;
	private final CostPlan costPlan;
	private final PowerPlan powerPlan;
	private final ProgramLimits limits;
	private final int nodeCount;
	private final int opCount;
	private final List<String> inspectionLines;

	CompiledSpell(
			SpellDocument source,
			SpellProgram canonicalProgram,
			String canonicalDocumentJson,
			String sourceSignature,
			CompiledOp entryOp,
			CostPlan costPlan,
			PowerPlan powerPlan,
			ProgramLimits limits
	) {
		this.source = Objects.requireNonNull(source, "source");
		this.canonicalProgram = canonicalProgram;
		this.canonicalDocumentJson = Objects.requireNonNull(canonicalDocumentJson, "canonicalDocumentJson");
		this.sourceSignature = Objects.requireNonNull(sourceSignature, "sourceSignature");
		this.entryOp = Objects.requireNonNull(entryOp, "entryOp");
		this.costPlan = Objects.requireNonNull(costPlan, "costPlan");
		this.powerPlan = Objects.requireNonNull(powerPlan, "powerPlan");
		this.limits = Objects.requireNonNull(limits, "limits");
		List<CompiledOp> flattened = new ArrayList<>();
		collectOps(entryOp, flattened);
		this.opCount = flattened.size();
		this.nodeCount = canonicalProgram == null ? countNodesFromOps(flattened) : canonicalProgram.nodes().size();
		this.inspectionLines = List.copyOf(buildInspectionLines(entryOp, 0));
	}

	private static void collectOps(CompiledOp op, List<CompiledOp> out) {
		out.add(op);
		for (CompiledOp.Child child : op.children()) {
			collectOps(child.op(), out);
		}
	}

	private static int countNodesFromOps(List<CompiledOp> ops) {
		return ops.size();
	}

	public SpellDocument source() {
		return source;
	}

	public int sourceSchema() {
		return source.schema();
	}

	public @Nullable SpellProgram canonicalProgram() {
		return canonicalProgram;
	}

	public @Nullable Blueprint legacyBlueprint() {
		return source instanceof Blueprint blueprint ? blueprint.canonical() : null;
	}

	public boolean isLegacyBlueprint() {
		return source instanceof Blueprint;
	}

	public String canonicalDocumentJson() {
		return canonicalDocumentJson;
	}

	public String sourceSignature() {
		return sourceSignature;
	}

	public CompiledOp entryOp() {
		return entryOp;
	}

	public CostPlan costPlan() {
		return costPlan;
	}

	public PowerPlan powerPlan() {
		return powerPlan;
	}

	public SpellPower resolvePower(WandTier tier, BalanceDefaults balance) {
		return powerPlan.resolve(tier, balance);
	}

	public ProgramLimits limits() {
		return limits;
	}

	public int nodeCount() {
		return nodeCount;
	}

	public int opCount() {
		return opCount;
	}

	public List<String> inspectionLines() {
		return inspectionLines;
	}

	private static List<String> buildInspectionLines(CompiledOp op, int depth) {
		List<String> lines = new ArrayList<>();
		StringBuilder prefix = new StringBuilder();
		for (int i = 0; i < depth; i++) {
			prefix.append("  ");
		}
		String descriptor = switch (op) {
			case CompiledOp.EmitterOp emitter -> "emitter:" + emitter.node().kind();
			case CompiledOp.EffectOp effect -> "effect:" + effect.node().effect()
					+ (effect.node().mutation() == null ? "" : "/" + effect.node().mutation());
			case CompiledOp.ShapeOp shape -> "shape:" + shape.node().kind();
			case CompiledOp.TimingOp timing -> "timing:" + timing.node().kind();
			case CompiledOp.TriggerOp trigger -> "trigger:" + trigger.node().kind();
			case CompiledOp.CostOp cost -> "cost:" + cost.node().kind() + "(" + cost.node().amount() + ")";
		};
		lines.add(prefix + op.nodeId() + " " + descriptor);
		for (CompiledOp.Child child : op.children()) {
			lines.addAll(buildInspectionLines(child.op(), depth + 1));
		}
		return lines;
	}

	public String signature() {
		return sourceSignature;
	}
}

package dev.voicesorcery.program;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompileResult;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.LegacyBlueprintMigrator;
import dev.voicesorcery.program.compile.ProgramLimits;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.validate.ProgramValidationError;
import dev.voicesorcery.program.validate.ProgramValidator;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Deterministic, world-free inspection of a spell document/fixture: canonical
 * JSON, signature, node/edge listing, validation errors, compiled op tree,
 * resolved caps, cost/preview metrics, and capability report.
 */
public final class SpellProgramInspector {
	public record Inspection(
			int schema,
			String canonicalJson,
			String signature,
			List<String> nodes,
			List<String> edges,
			List<ProgramValidationError> errors,
			List<String> compiledOps,
			ProgramLimits limits,
			CostPlan costPlan,
			ProgramPreview preview,
			List<String> capabilityReport,
			boolean valid,
			boolean compiled
	) {
		public Inspection {
			nodes = List.copyOf(nodes);
			edges = List.copyOf(edges);
			errors = List.copyOf(errors);
			compiledOps = List.copyOf(compiledOps);
			capabilityReport = List.copyOf(capabilityReport);
		}

		public String render() {
			StringBuilder builder = new StringBuilder();
			builder.append("schema=").append(schema).append('\n');
			builder.append("valid=").append(valid).append(" compiled=").append(compiled).append('\n');
			builder.append("signature=").append(signature).append('\n');
			builder.append("canonical=").append(canonicalJson).append('\n');
			builder.append("nodes:").append('\n');
			for (String line : nodes) {
				builder.append("  ").append(line).append('\n');
			}
			builder.append("edges:").append('\n');
			for (String line : edges) {
				builder.append("  ").append(line).append('\n');
			}
			if (!errors.isEmpty()) {
				builder.append("errors:").append('\n');
				for (ProgramValidationError error : errors) {
					builder.append("  ").append(error.code().code()).append(": ").append(error.detail())
							.append(error.nodeId() == null ? "" : " @").append(error.nodeId()).append('\n');
				}
			}
			builder.append("cost: weight=").append(costPlan.weight())
					.append(" aether=").append(costPlan.aetherCost())
					.append(" channel=").append(costPlan.channelTicks())
					.append(" cooldown=").append(costPlan.cooldownTicks())
					.append(" toll=").append(costPlan.healthToll()).append('\n');
			builder.append("preview: targets=").append(preview.maxTargets())
					.append(" area=").append(preview.areaBlocks())
					.append(" damage=").append(preview.expectedTotalDamage())
					.append(" duration=").append(preview.totalDurationTicks())
					.append(" budget=").append(preview.budgetUsage())
					.append(" withinBudget=").append(preview.withinBudget()).append('\n');
			builder.append("caps: nodes=").append(limits.maxNodes())
					.append(" edges=").append(limits.maxEdges())
					.append(" ops=").append(limits.maxCompiledOps())
					.append(" duration=").append(limits.maxDurationTicks())
					.append(" tasks=").append(limits.maxScheduledProgramTasks()).append('\n');
			builder.append("ops:").append('\n');
			for (String line : compiledOps) {
				builder.append("  ").append(line).append('\n');
			}
			return builder.toString();
		}
	}

	private SpellProgramInspector() {
	}

	public static Inspection inspect(SpellDocument document) {
		return inspect(document, CompileContext.defaults(), WandTier.APPRENTICE);
	}

	public static Inspection inspect(SpellDocument document, ServerConfig config) {
		return inspect(document, CompileContext.of(config), WandTier.APPRENTICE);
	}

	public static Inspection inspect(SpellDocument document, CompileContext context, WandTier tier) {
		CompileContext ctx = context == null ? CompileContext.defaults() : context;
		ServerConfig config = ctx.config();
		BalanceDefaults balance = ctx.balance();
		ProgramValidationError none = null;
		if (document == null) {
			return new Inspection(0, "", "",
					List.of(), List.of(),
					List.of(new ProgramValidationError(dev.voicesorcery.program.validate.ProgramError.EMPTY_PROGRAM,
							"document is null", null)),
					List.of(), ProgramLimits.from(config),
					new CostPlan(0, 0, 0, 0), new ProgramPreview(0, 0.0, 0.0, 0.0, 0, 0, 0, 0, 0, 0, 0, 0,
							java.util.Map.of(), true, null),
					dev.voicesorcery.program.model.ProgramCapabilities.capabilityReport(), false, false);
		}
		SpellProgram program;
		String canonicalJson;
		String signature;
		List<ProgramValidationError> validationErrors = new ArrayList<>();
		if (document instanceof Blueprint blueprint) {
			canonicalJson = BlueprintCodec.encode(blueprint);
			signature = SpellSignature.of(blueprint);
			program = LegacyBlueprintMigrator.migrate(blueprint, balance, config);
		} else if (document instanceof SpellProgram spellProgram) {
			program = spellProgram;
			ProgramValidator.Result validation = ProgramValidator.validate(spellProgram,
					new ProgramValidator.ValidationContext(balance, config));
			validationErrors.addAll(validation.errors());
			canonicalJson = validation.valid() ? SpellProgramCodec.encodeCanonical(validation.canonical())
					: safeCanonical(spellProgram);
			signature = validation.valid() ? SpellSignature.of(validation.canonical())
					: trySignature(spellProgram);
		} else {
			throw new IllegalArgumentException("Unknown spell document type");
		}
		CompileResult result = SpellCompiler.compile(document, ctx);
		if (!result.success()) {
			validationErrors = new ArrayList<>(result.errors());
		}
		CompiledSpell compiled = result.compiled();
		List<String> nodes = new ArrayList<>();
		List<String> edges = new ArrayList<>();
		SpellProgram inspectedProgram = compiled != null && compiled.canonicalProgram() != null
				? compiled.canonicalProgram() : program;
		if (inspectedProgram != null) {
			for (ProgramNode node : inspectedProgram.nodes()) {
				nodes.add(node.id() + " " + node.category().code() + " "
						+ dev.voicesorcery.program.model.ProgramCapabilities.params(node));
			}
			for (ProgramEdge edge : inspectedProgram.edges()) {
				edges.add(edge.from() + " --" + edge.port() + "--> " + edge.to());
			}
		}
		CostPlan cost = compiled == null ? new CostPlan(0, 0, 0, 0) : compiled.costPlan();
		ProgramPreview preview = compiled == null
				? new ProgramPreview(0, 0.0, 0.0, 0.0, 0, 0, 0, 0, 0, 0, 0, 0, java.util.Map.of(), false, null)
				: ProgramPreview.compute(compiled, config, tier);
		return new Inspection(
				document.schema(),
				canonicalJson,
				signature,
				nodes,
				edges,
				validationErrors,
				compiled == null ? List.of() : compiled.inspectionLines(),
				ProgramLimits.from(config),
				cost,
				preview,
				dev.voicesorcery.program.model.ProgramCapabilities.capabilityReport(),
				result.success(),
				compiled != null
		);
	}

	public static Inspection inspect(SpellProgram program, CompileContext context, WandTier tier) {
		return inspect((SpellDocument) program, context, tier);
	}

	private static String safeCanonical(SpellProgram program) {
		try {
			return SpellProgramCodec.encodeCanonical(program);
		} catch (RuntimeException exception) {
			return "";
		}
	}

	private static String trySignature(SpellProgram program) {
		try {
			return SpellSignature.of(program);
		} catch (RuntimeException exception) {
			return "";
		}
	}
}

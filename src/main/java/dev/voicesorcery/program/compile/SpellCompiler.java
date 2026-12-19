package dev.voicesorcery.program.compile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidationError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure compiler/validator entry point. Validation and canonicalization happen
 * before lowering into immutable typed compiled ops; execution, preview,
 * cost, signatures, and persistence all consume this shared result.
 */
public final class SpellCompiler {
	private SpellCompiler() {
	}

	public static CompileResult compile(SpellDocument source) {
		return compile(source, CompileContext.defaults());
	}

	public static CompileResult compile(Blueprint blueprint) {
		return compile(blueprint, CompileContext.defaults());
	}

	public static CompileResult compile(Blueprint blueprint, BalanceDefaults balance, ServerConfig config) {
		return compile(blueprint, new CompileContext(balance, config, null));
	}

	public static CompileResult compile(SpellDocument source, @Nullable CompileContext context) {
		CompileContext ctx = context == null ? CompileContext.defaults() : context;
		if (source == null) {
			return CompileResult.failure(List.of(new ProgramValidationError(ProgramError.EMPTY_PROGRAM,
					"source is null", null)));
		}
		if (source instanceof Blueprint blueprint) {
			return compileLegacy(blueprint, ctx);
		}
		if (source instanceof SpellProgram program) {
			return compileGraph(program, ctx);
		}
		return CompileResult.failure(List.of(new ProgramValidationError(ProgramError.UNSUPPORTED_SCHEMA,
				"Unknown document type", null)));
	}

	private static CompileResult compileLegacy(Blueprint blueprint, CompileContext ctx) {
		Blueprint canonical = blueprint.canonical();
		List<ProgramValidationError> errors = new ArrayList<>();
		if (canonical.schema() != 1) {
			errors.add(new ProgramValidationError(ProgramError.UNSUPPORTED_SCHEMA, "schema=" + canonical.schema(), null));
		}
		if (canonical.form() == null || WordRegistry.form(canonical.form()).isEmpty()) {
			errors.add(new ProgramValidationError(ProgramError.UNKNOWN_WORD, "form=" + canonical.form(), null));
		}
		if (canonical.effect() != null && WordRegistry.effect(canonical.effect()).isEmpty()) {
			errors.add(new ProgramValidationError(ProgramError.INVALID_WORD_CATEGORY, "effect=" + canonical.effect(), null));
		}
		for (Identifier modifier : canonical.modifiers()) {
			if (WordRegistry.modifier(modifier).isEmpty()) {
				errors.add(new ProgramValidationError(ProgramError.INVALID_WORD_CATEGORY, "modifier=" + modifier, null));
			}
		}
		if (canonical.mutation() != null) {
			MutationRegistry.Definition definition = MutationRegistry.get(canonical.mutation()).orElse(null);
			if (definition == null) {
				errors.add(new ProgramValidationError(ProgramError.UNKNOWN_WORD, "mutation=" + canonical.mutation(), null));
			} else if (canonical.effect() == null || !definition.primaryEffect().equals(canonical.effect())) {
				errors.add(new ProgramValidationError(ProgramError.INVALID_WORD_CATEGORY,
						"mutation=" + canonical.mutation() + " incompatible with " + canonical.effect(), null));
			}
		}
		if (!errors.isEmpty()) {
			return CompileResult.failure(errors);
		}
		SpellProgram migrated;
		try {
			migrated = LegacyBlueprintMigrator.migrate(canonical, ctx.balance(), ctx.config());
		} catch (RuntimeException exception) {
			return CompileResult.failure(List.of(new ProgramValidationError(ProgramError.MALFORMED_PARAMETER,
					exception.getMessage(), null)));
		}
		ProgramValidator.ValidationContext base = ctx.validationContext();
		ProgramValidator.ValidationContext validationContext = new ProgramValidator.ValidationContext(
				ctx.balance(), ctx.config(),
				base == null ? null : base.casterMaxHealth(),
				base == null ? null : base.availableHealth());
		ProgramValidator.Result validated = ProgramValidator.validate(migrated, validationContext);
		if (!validated.valid()) {
			return CompileResult.failure(validated.errors());
		}
		SpellProgram canonicalProgram = validated.canonical();
		String json = BlueprintCodec.encode(canonical);
		String signature = SpellSignature.of(canonical);
		CompiledOp entryOp = lower(canonicalProgram);
		CostPlan cost = ProgramCostRules.legacyPlan(canonical, ctx.balance(), ctx.config());
		int focus = legacyFocus(canonical);
		PowerPlan power = new PowerPlan(focus, canonical.isCantrip(), false, canonical);
		return CompileResult.success(new CompiledSpell(canonical, canonicalProgram, json, signature, entryOp,
				cost, power, ProgramLimits.from(ctx.config())));
	}

	private static int legacyFocus(Blueprint canonical) {
		if (canonical.isCantrip()) {
			return 0;
		}
		int points = Math.max(0, canonical.sizeLevel());
		if (canonical.mutation() != null) {
			points++;
		}
		if (canonical.modifiers().contains(WordRegistry.SPLIT)) {
			points++;
		}
		return Math.min(4, points);
	}

	private static CompileResult compileGraph(SpellProgram program, CompileContext ctx) {
		ProgramValidator.ValidationContext base = ctx.validationContext();
		ProgramValidator.ValidationContext validationContext = new ProgramValidator.ValidationContext(
				ctx.balance(), ctx.config(),
				base == null ? null : base.casterMaxHealth(),
				base == null ? null : base.availableHealth(),
				base == null ? null : base.proficiency(),
				base == null ? null : base.knownWords());
		ProgramValidator.Result validated = ProgramValidator.validate(program, validationContext);
		if (!validated.valid()) {
			return CompileResult.failure(validated.errors());
		}
		SpellProgram canonical = validated.canonical();
		String json = SpellProgramCodec.encodeCanonical(canonical);
		String signature = SpellSignature.of(canonical);
		CompiledOp entryOp = lower(canonical);
		CostPlan cost = ProgramCostRules.plan(canonical.nodes(), ctx.balance(), ctx.config());
		PowerPlan power = new PowerPlan(0, false, true, null);
		return CompileResult.success(new CompiledSpell(canonical, canonical, json, signature, entryOp,
				cost, power, ProgramLimits.from(ctx.config())));
	}

	private static CompiledOp lower(SpellProgram canonical) {
		Map<String, ProgramNode> byId = new LinkedHashMap<>();
		for (ProgramNode node : canonical.nodes()) {
			byId.put(node.id(), node);
		}
		Map<String, List<ProgramEdge>> outgoing = new HashMap<>();
		for (ProgramEdge edge : canonical.edges()) {
			outgoing.computeIfAbsent(edge.from(), ignored -> new ArrayList<>()).add(edge);
		}
		return lowerNode(canonical.entryId(), byId, outgoing);
	}

	private static CompiledOp lowerNode(String id, Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing) {
		ProgramNode node = byId.get(id);
		List<CompiledOp.Child> children = new ArrayList<>();
		for (ProgramEdge edge : outgoing.getOrDefault(id, List.of())) {
			children.add(new CompiledOp.Child(edge.port(), lowerNode(edge.to(), byId, outgoing)));
		}
		return switch (node) {
			case EmitterNode emitter -> new CompiledOp.EmitterOp(id, emitter, children);
			case EffectNode effect -> new CompiledOp.EffectOp(id, effect, children);
			case ShapeNode shape -> new CompiledOp.ShapeOp(id, shape, children);
			case TimingNode timing -> new CompiledOp.TimingOp(id, timing, children);
			case TriggerNode trigger -> new CompiledOp.TriggerOp(id, trigger, children);
			case CostNode cost -> new CompiledOp.CostOp(id, cost, children);
		};
	}
}

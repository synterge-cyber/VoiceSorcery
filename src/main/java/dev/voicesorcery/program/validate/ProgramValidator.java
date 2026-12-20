package dev.voicesorcery.program.validate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.ProgramCanonicalizer;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.compile.BudgetUsage;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.ProficiencyRules;
import dev.voicesorcery.program.compile.ProgramCostRules;
import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.NodeCategory;
import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.model.ProgramCapabilities.KindInfo;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamSpec;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.spell.geometry.SkyfallGeometry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure structural, parameter, topology, trigger, compatibility, cap, and toll
 * validator for schema-2 spell programs. Returns every applicable error and
 * never silently repairs or executes invalid graphs.
 */
public final class ProgramValidator {
	private static final Pattern NODE_ID = Pattern.compile("[a-z][a-z0-9_]{0,31}");

	/**
	 * Optional validation context. Config/balance cap resolution is only used
	 * for validation/compilation, never signatures.
	 */
	public record ValidationContext(
			@Nullable BalanceDefaults balance,
			@Nullable ServerConfig config,
			@Nullable Double casterMaxHealth,
			@Nullable Double availableHealth,
			@Nullable ProficiencyProfile proficiency,
			@Nullable Set<Identifier> knownWords
	) {
		public ValidationContext {
			knownWords = knownWords == null ? null : Set.copyOf(knownWords);
		}

		public ValidationContext() {
			this(null, null, null, null, null, null);
		}

		public ValidationContext(@Nullable ServerConfig config) {
			this(null, config, null, null, null, null);
		}

		public ValidationContext(@Nullable BalanceDefaults balance, @Nullable ServerConfig config) {
			this(balance, config, null, null, null, null);
		}

		public ValidationContext(@Nullable BalanceDefaults balance, @Nullable ServerConfig config,
				@Nullable Double casterMaxHealth, @Nullable Double availableHealth) {
			this(balance, config, casterMaxHealth, availableHealth, null, null);
		}

		public ValidationContext withHealth(@Nullable Double maxHealth, @Nullable Double available) {
			return new ValidationContext(balance, config, maxHealth, available, proficiency, knownWords);
		}

		public ValidationContext withBudget(@Nullable ProficiencyProfile newProficiency,
				@Nullable Set<Identifier> newKnownWords) {
			return new ValidationContext(balance, config, casterMaxHealth, availableHealth,
					newProficiency, newKnownWords);
		}
	}

	public record Result(boolean valid, List<ProgramValidationError> errors, @Nullable SpellProgram canonical) {
		public Result {
			errors = List.copyOf(errors);
		}

		public boolean has(ProgramError code) {
			return errors.stream().anyMatch(error -> error.code() == code);
		}

		public List<ProgramError> errorCodes() {
			return errors.stream().map(ProgramValidationError::code).toList();
		}
	}

	private ProgramValidator() {
	}

	public static Result validate(SpellProgram program) {
		return validate(program, new ValidationContext());
	}

	public static Result validate(SpellProgram program, @Nullable ValidationContext context) {
		ValidationContext ctx = context == null ? new ValidationContext() : context;
		ServerConfig config = ctx.config() == null ? new ServerConfig() : ctx.config();
		BalanceDefaults balance = ctx.balance() == null ? config.toBalanceDefaults() : ctx.balance();
		List<ProgramValidationError> errors = new ArrayList<>();
		if (program == null) {
			add(errors, ProgramError.EMPTY_PROGRAM, "program is null", null);
			return new Result(false, errors, null);
		}
		if (program.schema() != SpellProgram.CURRENT_SCHEMA) {
			add(errors, ProgramError.UNSUPPORTED_SCHEMA, "schema=" + program.schema(), null);
		}
		if (program.nodes().isEmpty()) {
			add(errors, ProgramError.EMPTY_PROGRAM, "nodes=0", null);
			return new Result(false, errors, null);
		}
		if (program.nodes().size() > config.caps.maxProgramNodes) {
			add(errors, ProgramError.NODE_LIMIT_EXCEEDED,
					"nodes=" + program.nodes().size() + ",cap=" + config.caps.maxProgramNodes, null);
		}
		if (program.nodes().size() > config.caps.maxCompiledOps) {
			add(errors, ProgramError.COMPILED_OP_LIMIT_EXCEEDED,
					"ops=" + program.nodes().size() + ",cap=" + config.caps.maxCompiledOps, null);
		}
		if (program.edges().size() > config.caps.maxProgramEdges) {
			add(errors, ProgramError.EDGE_LIMIT_EXCEEDED,
					"edges=" + program.edges().size() + ",cap=" + config.caps.maxProgramEdges, null);
		}
		Map<String, ProgramNode> byId = new LinkedHashMap<>();
		for (ProgramNode node : program.nodes()) {
			if (node == null) {
				add(errors, ProgramError.MALFORMED_PARAMETER, "null node", null);
				continue;
			}
			if (node.id() == null || !NODE_ID.matcher(node.id()).matches()) {
				add(errors, ProgramError.INVALID_NODE_ID, String.valueOf(node.id()), node.id());
			}
			if (byId.put(node.id(), node) != null) {
				add(errors, ProgramError.DUPLICATE_NODE_ID, "id=" + node.id(), node.id());
			}
		}
		if (!byId.containsKey(program.entryId())) {
			add(errors, ProgramError.UNKNOWN_ENTRY, "entry=" + program.entryId(), null);
		}

		int emitterCount = 0;
		int effectCount = 0;
		int triggerCount = 0;
		int costCount = 0;
		int maxDuration = 0;
		double totalToll = 0.0;
		int taskEstimate = 0;
		int weightEstimate = 0;
		for (ProgramNode node : program.nodes()) {
			if (node == null) {
				continue;
			}
			KindInfo info = ProgramCapabilities.info(node);
			if (info == null) {
				add(errors, ProgramError.UNKNOWN_NODE_KIND, String.valueOf(node.category()), node.id());
				continue;
			}
			if (node instanceof EmitterNode emitter) {
				emitterCount++;
				if (emitter.kind() == null) {
					add(errors, ProgramError.UNKNOWN_NODE_KIND, "emitter kind null", emitter.id());
				} else if (emitter.kind() == EmitterKind.SKYFALL) {
					taskEstimate += SkyfallGeometry.scheduledTaskCount(emitter.count(),
							skyfallFeedsVortex(program, byId, emitter.id()));
				}
			} else if (node instanceof EffectNode) {
				effectCount++;
			} else if (node instanceof TriggerNode) {
				triggerCount++;
			} else if (node instanceof CostNode) {
				costCount++;
			}
			// Non-finite parameters first.
			for (Map.Entry<String, Object> entry : ProgramCapabilities.params(node).entrySet()) {
				if (entry.getValue() instanceof Double d && !Double.isFinite(d)) {
					add(errors, ProgramError.NON_FINITE_PARAMETER, entry.getKey() + "=" + d, node.id());
				}
			}
			for (Map.Entry<String, ParamSpec> specEntry : info.params().entrySet()) {
				Object raw = ProgramCapabilities.params(node).get(specEntry.getKey());
				if (!(raw instanceof Number number)) {
					continue;
				}
				double value = number.doubleValue();
				if (!Double.isFinite(value)) {
					continue;
				}
				ParamSpec spec = specEntry.getValue();
				if (value < spec.min() || value > spec.max()) {
					add(errors, ProgramError.PARAMETER_OUT_OF_RANGE,
							spec.name() + "=" + value + ",range=[" + spec.min() + "," + spec.max()
									+ "],technicalLimit=" + spec.max(), node.id());
				}
			}
			if (node instanceof EffectNode effect) {
				if (effect.effect() == null) {
					add(errors, ProgramError.MISSING_EFFECT, "effect word missing", effect.id());
				} else if (WordRegistry.effect(effect.effect()).isEmpty()) {
					ProgramError code = WordRegistry.isKnown(effect.effect())
							? ProgramError.INVALID_WORD_CATEGORY : ProgramError.UNKNOWN_WORD;
					add(errors, code, "effect=" + effect.effect(), effect.id());
				}
				if (effect.mutation() != null) {
					MutationRegistry.Definition definition = MutationRegistry.get(effect.mutation()).orElse(null);
					if (definition == null) {
						add(errors, ProgramError.UNKNOWN_WORD, "mutation=" + effect.mutation(), effect.id());
					} else if (effect.effect() == null || !definition.primaryEffect().equals(effect.effect())) {
						add(errors, ProgramError.INVALID_WORD_CATEGORY,
								"mutation=" + effect.mutation() + " incompatible with effect=" + effect.effect(),
								effect.id());
					}
				}
			} else if (node instanceof ShapeNode shape) {
				if (shape.directionMode() == null || shape.directionMode().isBlank()) {
					add(errors, ProgramError.MALFORMED_PARAMETER, "directionMode blank", shape.id());
				}
				if (shape.kind() == ShapeKind.SEEK) {
					if (!Double.isFinite(shape.range()) || shape.range() <= 0.0
							|| shape.range() > config.caps.maxSeekRange) {
						add(errors, ProgramError.PARAMETER_OUT_OF_RANGE,
								"seek range=" + shape.range() + ",cap=" + config.caps.maxSeekRange, shape.id());
					}
				}
			} else if (node instanceof TimingNode timing) {
				validateTiming(timing, config, errors);
				if (timing.kind() == TimingKind.PERSIST) {
					maxDuration = Math.max(maxDuration, timing.durationTicks());
					if (timing.intervalTicks() > 0) {
						taskEstimate += (timing.durationTicks() + timing.intervalTicks() - 1) / timing.intervalTicks();
					}
				} else if (timing.kind() == TimingKind.REPEAT) {
					taskEstimate += Math.max(0, timing.count());
				} else if (timing.kind() == TimingKind.DELAY || timing.kind() == TimingKind.CHARGE) {
					taskEstimate += 1;
				}
			} else if (node instanceof TriggerNode trigger) {
				if (trigger.maxFires() <= 0) {
					add(errors, ProgramError.INVALID_COUNT, "maxFires=" + trigger.maxFires(), trigger.id());
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER, "maxFires must be positive", trigger.id());
				} else if (trigger.maxFires() > config.caps.maxTriggerFiresPerNode) {
					add(errors, ProgramError.TRIGGER_LIMIT_EXCEEDED,
							"maxFires=" + trigger.maxFires() + ",cap=" + config.caps.maxTriggerFiresPerNode,
							trigger.id());
				}
				if (trigger.durationTicks() > 0) {
					maxDuration = Math.max(maxDuration, trigger.durationTicks());
					if (trigger.durationTicks() > config.spells.programMaxDurationTicks) {
						add(errors, ProgramError.DURATION_LIMIT_EXCEEDED,
								"duration=" + trigger.durationTicks(), trigger.id());
						if (trigger.durationTicks() > ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS) {
							add(errors, ProgramError.UNSAFE_DURATION,
									"duration=" + trigger.durationTicks(), trigger.id());
						}
					}
				}
			} else if (node instanceof CostNode cost) {
				if (cost.amount() < 0.0) {
					add(errors, ProgramError.PARAMETER_OUT_OF_RANGE, "amount=" + cost.amount(), cost.id());
				}
				if (cost.kind() == CostKind.HEALTH_TOLL) {
					if (cost.amount() <= 0.0) {
						add(errors, ProgramError.PARAMETER_OUT_OF_RANGE,
								"health toll must be positive: " + cost.amount(), cost.id());
					}
					totalToll += cost.amount();
				}
			}
			weightEstimate += estimateNodeWeight(node, balance);
		}
		if (emitterCount > 16) {
			add(errors, ProgramError.EMITTER_LIMIT_EXCEEDED, "emitters=" + emitterCount, null);
		}
		if (effectCount > 16) {
			add(errors, ProgramError.EFFECT_LIMIT_EXCEEDED, "effects=" + effectCount, null);
		}
		if (triggerCount > config.caps.maxActiveTriggersPerCast) {
			add(errors, ProgramError.TRIGGER_LIMIT_EXCEEDED,
					"triggers=" + triggerCount + ",cap=" + config.caps.maxActiveTriggersPerCast, null);
		}
		if (costCount > 8) {
			add(errors, ProgramError.COST_LIMIT_EXCEEDED, "costs=" + costCount, null);
		}
		if (maxDuration > config.spells.programMaxDurationTicks) {
			if (!errors.stream().anyMatch(e -> e.code() == ProgramError.DURATION_LIMIT_EXCEEDED)) {
				add(errors, ProgramError.DURATION_LIMIT_EXCEEDED,
						"duration=" + maxDuration + ",cap=" + config.spells.programMaxDurationTicks, null);
			}
			if (maxDuration > ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS) {
				add(errors, ProgramError.UNSAFE_DURATION, "duration=" + maxDuration, null);
			}
		}
		if (taskEstimate > config.caps.maxScheduledProgramTasks) {
			add(errors, ProgramError.TASK_BUDGET_EXCEEDED,
					"tasks=" + taskEstimate + ",cap=" + config.caps.maxScheduledProgramTasks, null);
		}
		if (totalToll > config.spells.programMaxTollHp) {
			add(errors, ProgramError.TOLL_LIMIT_EXCEEDED,
					"toll=" + totalToll + ",cap=" + config.spells.programMaxTollHp, null);
		}
		if (totalToll > 0.0) {
			double floor = config.spells.programMinHealthAfterToll;
			Double maxHealth = ctx.casterMaxHealth();
			Double available = ctx.availableHealth() == null ? maxHealth : ctx.availableHealth();
			if (available != null && available - totalToll < floor) {
				add(errors, ProgramError.TOLL_EXCEEDS_HEALTH_FLOOR,
						"available=" + available + ",toll=" + totalToll + ",floor=" + floor, null);
			} else if (maxHealth != null && maxHealth - totalToll < floor) {
				add(errors, ProgramError.TOLL_EXCEEDS_HEALTH_FLOOR,
						"maxHealth=" + maxHealth + ",toll=" + totalToll + ",floor=" + floor, null);
			}
		}
		if (weightEstimate > 100) {
			add(errors, ProgramError.OVER_BUDGET_NODE, "weight=" + weightEstimate, null);
		}
		if (ctx.knownWords() != null) {
			for (ProgramNode node : program.nodes()) {
				if (node == null) {
					continue;
				}
				if (node instanceof EmitterNode emitter) {
					Identifier formWord = emitterWord(emitter.kind());
					if (formWord != null && WordRegistry.isKnown(formWord)
							&& !ctx.knownWords().contains(formWord)) {
						add(errors, ProgramError.WORD_NOT_KNOWN, "word=" + formWord, emitter.id());
					}
				} else if (node instanceof EffectNode effect && effect.effect() != null
						&& WordRegistry.isKnown(effect.effect())
						&& !ctx.knownWords().contains(effect.effect())) {
					add(errors, ProgramError.WORD_NOT_KNOWN, "word=" + effect.effect(), effect.id());
				}
			}
		}
		if (ctx.proficiency() != null) {
			try {
				CostPlan costPlan = ProgramCostRules.plan(program.nodes(), balance, config);
				BudgetUsage usage = ProficiencyRules.compute(program, costPlan, config, ctx.proficiency());
				if (!usage.withinComplexity()) {
					add(errors, ProgramError.COMPLEXITY_BUDGET_EXCEEDED,
							"used=" + usage.complexityUsed() + ",limit=" + usage.complexityLimit(), null);
				}
				if (!usage.withinPower()) {
					add(errors, ProgramError.POWER_BUDGET_EXCEEDED,
							"used=" + usage.powerUsed() + ",limit=" + usage.powerLimit()
									+ ",base=" + usage.basePowerLimit()
									+ ",charge=" + usage.chargeAllowance()
									+ ",toll=" + usage.tollAllowance(), null);
				}
			} catch (RuntimeException unpriceable) {
				// Unknown/wrong-category Words already produced a structured error
				// above; skip budget scoring instead of throwing out of validation.
			}
		}

		// Edges, ports, single-parent topology.
		Map<String, List<ProgramEdge>> outgoing = new LinkedHashMap<>();
		Map<String, ProgramEdge> parentEdge = new HashMap<>();
		Set<String> edgeKeys = new HashSet<>();
		for (ProgramNode node : program.nodes()) {
			if (node != null) {
				outgoing.putIfAbsent(node.id(), new ArrayList<>());
			}
		}
		for (ProgramEdge edge : program.edges()) {
			if (edge == null) {
				add(errors, ProgramError.MALFORMED_PARAMETER, "null edge", null);
				continue;
			}
			if (!byId.containsKey(edge.from()) || !byId.containsKey(edge.to())) {
				add(errors, ProgramError.UNKNOWN_EDGE_ENDPOINT,
						edge.from() + " -> " + edge.to(), edge.from());
				continue;
			}
			String key = edge.from() + "\0" + edge.port() + "\0" + edge.to();
			if (!edgeKeys.add(key)) {
				add(errors, ProgramError.DUPLICATE_EDGE,
						edge.from() + " " + edge.port() + " " + edge.to(), edge.from());
				continue;
			}
			outgoing.get(edge.from()).add(edge);
			if (!edge.to().equals(program.entryId())) {
				ProgramEdge previous = parentEdge.put(edge.to(), edge);
				if (previous != null) {
					add(errors, ProgramError.NODE_MULTIPLE_PARENTS,
							edge.to() + " parents=" + previous.from() + "," + edge.from(), edge.to());
				}
			} else if (!edge.from().equals(program.entryId())) {
				add(errors, ProgramError.CYCLE_DETECTED, "edge enters entry " + edge.from() + " -> " + edge.to(), edge.from());
			}
			ProgramNode from = byId.get(edge.from());
			ProgramNode to = byId.get(edge.to());
			KindInfo fromInfo = ProgramCapabilities.info(from);
			if (fromInfo == null || !fromInfo.allowsPort(edge.port())) {
				add(errors, ProgramError.INVALID_PORT,
						edge.port() + " not allowed on " + (from == null ? "?" : from.category()), edge.from());
			} else if (!fromInfo.acceptsChild(edge.port(), to.category())) {
				add(errors, ProgramError.PORT_INCOMPATIBLE,
						edge.port() + " cannot attach " + to.category(), edge.from());
			}
			if (to.category() == NodeCategory.COST && !edge.from().equals(program.entryId())) {
				add(errors, ProgramError.INCOMPATIBLE_NODE_COMBINATION,
						"cost attached inside non-root subtree at " + edge.from(), edge.to());
			}
		}

		// Compatibility checks driven by metadata.
		for (ProgramNode node : program.nodes()) {
			if (node == null) {
				continue;
			}
			List<ProgramEdge> edges = outgoing.getOrDefault(node.id(), List.of());
			if (node instanceof EmitterNode emitter) {
				for (ProgramEdge edge : edges) {
					ProgramNode child = byId.get(edge.to());
					if (child == null) {
						continue;
					}
					if (child instanceof ShapeNode shape && !ProgramCapabilities.emitterSupportsShape(emitter.kind(), shape.kind())) {
						add(errors, ProgramError.INCOMPATIBLE_NODE_COMBINATION,
								"emitter " + emitter.kind() + " cannot use shape " + shape.kind(), emitter.id());
						if (shape.kind() == ShapeKind.SEEK) {
							add(errors, ProgramError.SEEK_INCOMPATIBLE_TARGET,
									"emitter " + emitter.kind() + " cannot lock a seek target", emitter.id());
						}
					}
					if (child instanceof TimingNode timing && edge.port() == ProgramPort.TIMING
							&& !ProgramCapabilities.emitterSupportsTiming(emitter.kind(), timing.kind())) {
						if (timing.kind() == TimingKind.PERSIST) {
							add(errors, ProgramError.INCOMPATIBLE_NODE_COMBINATION,
									"persist only on anchor-capable emitters", emitter.id());
						} else {
							add(errors, ProgramError.INCOMPATIBLE_NODE_COMBINATION,
									"timing " + timing.kind() + " not supported by " + emitter.kind(), emitter.id());
						}
					}
				}
			}
			if (node instanceof TimingNode timing && timing.kind() == TimingKind.PERSIST) {
				ProgramEdge parent = parentEdge.get(node.id());
				if (parent != null) {
					ProgramNode parentNode = byId.get(parent.from());
					if (parentNode instanceof EmitterNode emitter
							&& !ProgramCapabilities.emitterSupportsTiming(emitter.kind(), TimingKind.PERSIST)) {
						add(errors, ProgramError.INCOMPATIBLE_NODE_COMBINATION,
								"persist cannot wrap emitter " + emitter.kind(), timing.id());
					}
				}
			}
			if (node instanceof TriggerNode trigger) {
				validateTrigger(trigger, parentEdge, byId, outgoing, config, errors);
			}
			if (node instanceof EmitterNode emitter && emitter.kind() == EmitterKind.SIGIL) {
				boolean hasPersist = false;
				boolean hasArm = false;
				for (ProgramEdge edge : edges) {
					ProgramNode child = byId.get(edge.to());
					if (child instanceof TimingNode timing) {
						hasPersist |= timing.kind() == TimingKind.PERSIST;
						hasArm |= timing.kind() == TimingKind.DELAY;
					}
				}
				if (!hasPersist) {
					add(errors, ProgramError.MISSING_REQUIRED_CHILD,
							"sigil requires a PERSIST expiry timing", emitter.id());
					add(errors, ProgramError.INCOMPATIBLE_NODE_COMBINATION,
							"sigil missing expiry composition", emitter.id());
				}
				boolean hasEntryOrExit = false;
				for (CompiledTriggerScan scan : scanDirectTriggers(emitter.id(), edges, byId)) {
					if (scan.kind() == TriggerKind.ON_ENTER || scan.kind() == TriggerKind.ON_EXIT) {
						hasEntryOrExit = true;
					}
				}
				if (!hasEntryOrExit) {
					add(errors, ProgramError.MISSING_REQUIRED_CHILD,
							"sigil requires an ON_ENTER or ON_EXIT trigger", emitter.id());
				}
				if (!hasArm && hasPersist) {
					// Arm delay is optional in authored graphs (immediate arming); legacy migration adds one.
				}
			}
		}

		// Reachability, cycles, trigger loops, and terminal action checks.
		if (byId.containsKey(program.entryId())) {
			Set<String> visited = new LinkedHashSet<>();
			Set<String> active = new HashSet<>();
			detectCycleAndReach(program.entryId(), outgoing, visited, active, errors);
			for (ProgramNode node : program.nodes()) {
				if (node == null) {
					continue;
				}
				if (!visited.contains(node.id())) {
					boolean orphan = outgoing.getOrDefault(node.id(), List.of()).isEmpty()
							&& parentEdge.get(node.id()) == null && !node.id().equals(program.entryId());
					if (orphan) {
						add(errors, ProgramError.ORPHAN_NODE, "node is disconnected", node.id());
					}
					add(errors, ProgramError.UNREACHABLE_NODE, "not reachable from entry", node.id());
					if (node instanceof TriggerNode) {
						add(errors, ProgramError.UNREACHABLE_TRIGGER, "trigger not reachable", node.id());
					}
				}
			}
			checkTriggerLoops(program.entryId(), byId, outgoing, new ArrayList<>(), new HashSet<>(), errors);
			for (ProgramEdge edge : program.edges()) {
				if (edge == null || !byId.containsKey(edge.from())) {
					continue;
				}
				ProgramNode parent = byId.get(edge.from());
				ProgramNode child = byId.get(edge.to());
				if (parent instanceof TriggerNode && edge.port() == ProgramPort.ACTION && child != null) {
					if (!hasExecutableTerminal(child, byId, outgoing, new HashSet<>())) {
						add(errors, ProgramError.INVALID_ACTION_TERMINAL,
								"trigger action branch has no Effect or movement action", child.id());
					}
				}
			}
			ProgramNode entry = byId.get(program.entryId());
			if (entry != null && !hasExecutableTerminal(entry, byId, outgoing, new HashSet<>())) {
				add(errors, ProgramError.MISSING_EFFECT, "program has no Effect or movement terminal", entry.id());
				add(errors, ProgramError.INVALID_ACTION_TERMINAL, "no executable terminal action", entry.id());
			}
		}

		// Trigger children requirement.
		for (ProgramNode node : program.nodes()) {
			if (node instanceof TriggerNode trigger) {
				boolean hasAction = outgoing.getOrDefault(trigger.id(), List.of()).stream()
						.anyMatch(edge -> edge.port() == ProgramPort.ACTION);
				if (!hasAction) {
					add(errors, ProgramError.MISSING_REQUIRED_CHILD,
							"trigger requires at least one ACTION child", trigger.id());
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER, "trigger has no action", trigger.id());
				}
			}
		}

		boolean valid = errors.isEmpty();
		SpellProgram canonical = null;
		if (valid) {
			try {
				canonical = ProgramCanonicalizer.canonicalize(program);
			} catch (RuntimeException exception) {
				add(errors, ProgramError.MALFORMED_PARAMETER, exception.getMessage(), null);
				valid = false;
			}
		}
		return new Result(valid, errors, canonical);
	}

	private record CompiledTriggerScan(TriggerKind kind) {
	}

	private static List<CompiledTriggerScan> scanDirectTriggers(String emitterId, List<ProgramEdge> edges,
			Map<String, ProgramNode> byId) {
		List<CompiledTriggerScan> found = new java.util.ArrayList<>();
		for (ProgramEdge edge : edges) {
			if (!edge.from().equals(emitterId) || edge.port() != ProgramPort.TRIGGER) {
				continue;
			}
			ProgramNode child = byId.get(edge.to());
			if (child instanceof TriggerNode trigger) {
				found.add(new CompiledTriggerScan(trigger.kind()));
			}
		}
		// Triggers attached to a shape child of the emitter are also source-bound.
		for (ProgramEdge shapeEdge : edges) {
			if (!shapeEdge.from().equals(emitterId) || shapeEdge.port() != ProgramPort.SHAPE) {
				continue;
			}
			ProgramNode shape = byId.get(shapeEdge.to());
			if (shape == null) {
				continue;
			}
			for (ProgramEdge triggerEdge : edges) {
				if (triggerEdge.from().equals(shape.id()) && triggerEdge.port() == ProgramPort.TRIGGER) {
					ProgramNode child = byId.get(triggerEdge.to());
					if (child instanceof TriggerNode trigger) {
						found.add(new CompiledTriggerScan(trigger.kind()));
					}
				}
			}
		}
		return found;
	}

	private static void validateTiming(TimingNode timing, ServerConfig config, List<ProgramValidationError> errors) {
		switch (timing.kind()) {
			case INSTANT -> {
			}
			case CHARGE -> {
				if (timing.ticks() <= 0 || timing.ticks() > config.spells.programMaxChargeTicks) {
					add(errors, ProgramError.INVALID_CHARGE_TIME,
							"ticks=" + timing.ticks() + ",range=[1," + config.spells.programMaxChargeTicks + "]",
							timing.id());
				}
			}
			case DELAY -> {
				if (timing.ticks() <= 0 || timing.ticks() > config.spells.programMaxDelayTicks) {
					add(errors, ProgramError.INVALID_DELAY,
							"ticks=" + timing.ticks() + ",range=[1," + config.spells.programMaxDelayTicks + "]",
							timing.id());
				}
			}
			case REPEAT -> {
				if (timing.intervalTicks() <= 0) {
					add(errors, ProgramError.ZERO_OR_NEGATIVE_INTERVAL,
							"repeat interval=" + timing.intervalTicks(), timing.id());
				} else if (timing.intervalTicks() > config.spells.programMaxIntervalTicks) {
					add(errors, ProgramError.PARAMETER_OUT_OF_RANGE,
							"interval=" + timing.intervalTicks() + ",cap=" + config.spells.programMaxIntervalTicks,
							timing.id());
				}
				if (timing.count() < 1) {
					add(errors, ProgramError.INVALID_COUNT, "repeat count=" + timing.count(), timing.id());
				} else if (timing.count() > config.spells.programMaxRepeatCount) {
					add(errors, ProgramError.REPEAT_LIMIT_EXCEEDED,
							"repeat count=" + timing.count() + ",cap=" + config.spells.programMaxRepeatCount,
							timing.id());
				}
			}
			case PERSIST -> {
				if (timing.intervalTicks() <= 0) {
					add(errors, ProgramError.ZERO_OR_NEGATIVE_INTERVAL,
							"persist interval=" + timing.intervalTicks(), timing.id());
				} else if (timing.intervalTicks() > config.spells.programMaxIntervalTicks) {
					add(errors, ProgramError.PARAMETER_OUT_OF_RANGE,
							"interval=" + timing.intervalTicks() + ",cap=" + config.spells.programMaxIntervalTicks,
							timing.id());
				}
				if (timing.durationTicks() <= 0) {
					add(errors, ProgramError.INVALID_DURATION,
							"persist duration=" + timing.durationTicks(), timing.id());
				} else if (timing.durationTicks() > config.spells.programMaxDurationTicks) {
					add(errors, ProgramError.DURATION_LIMIT_EXCEEDED,
							"duration=" + timing.durationTicks() + ",cap=" + config.spells.programMaxDurationTicks,
							timing.id());
					if (timing.durationTicks() > ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS) {
						add(errors, ProgramError.UNSAFE_DURATION,
								"duration=" + timing.durationTicks(), timing.id());
					}
				}
			}
		}
	}

	private static void validateTrigger(
			TriggerNode trigger,
			Map<String, ProgramEdge> parentEdge,
			Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing,
			ServerConfig config,
			List<ProgramValidationError> errors
	) {
		ProgramEdge parentLink = parentEdge.get(trigger.id());
		if (parentLink == null || parentLink.port() != ProgramPort.TRIGGER) {
			add(errors, ProgramError.IMPOSSIBLE_TRIGGER, "trigger has no TRIGGER source edge", trigger.id());
			return;
		}
		ProgramNode source = byId.get(parentLink.from());
		if (source == null) {
			return;
		}
		switch (trigger.kind()) {
			case ON_IMPACT -> {
				boolean possible;
				if (source instanceof EmitterNode emitter) {
					possible = emitter.kind() != EmitterKind.AURA && emitter.kind() != EmitterKind.TELEPORT
							&& emitter.kind() != EmitterKind.SIGIL;
					if (emitter.kind() == EmitterKind.PROJECTILE && emitter.cantrip()) {
						possible = false;
					}
					if (possible) {
						for (ProgramEdge shapeEdge : outgoing.getOrDefault(source.id(), List.of())) {
							ProgramNode shape = byId.get(shapeEdge.to());
							if (shape instanceof ShapeNode shapeNode && shapeNode.kind() == ShapeKind.SELF
									&& emitter.kind() != EmitterKind.ZONE) {
								possible = false;
							}
						}
					}
				} else if (source instanceof ShapeNode shape) {
					possible = shape.kind() != ShapeKind.SELF;
				} else {
					possible = false;
				}
				if (!possible) {
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER,
							"ON_IMPACT requires an emitter/shape with an impact surface", trigger.id());
				}
			}
			case ON_EXPIRY -> {
				boolean possible;
				if (source instanceof TimingNode timing) {
					possible = timing.kind() == TimingKind.PERSIST || timing.kind() == TimingKind.DELAY
							|| timing.kind() == TimingKind.CHARGE || timing.kind() == TimingKind.REPEAT;
				} else if (source instanceof EmitterNode emitter) {
					possible = emitter.kind() == EmitterKind.ZONE || emitter.kind() == EmitterKind.AURA
							|| emitter.kind() == EmitterKind.SKYFALL || emitter.kind() == EmitterKind.SIGIL;
				} else if (source instanceof ShapeNode shape) {
					possible = shape.kind() == ShapeKind.ZONE;
				} else {
					possible = false;
				}
				if (!possible) {
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER,
							"ON_EXPIRY requires a finite timing/anchor source", trigger.id());
					add(errors, ProgramError.TRIGGER_REQUIRES_FINITE_SOURCE,
							"source has no finite expiry", trigger.id());
				}
			}
			case ON_ENTER -> {
				boolean possible = (source instanceof EmitterNode emitter
						&& (emitter.kind() == EmitterKind.ZONE || emitter.kind() == EmitterKind.SIGIL))
						|| (source instanceof ShapeNode shape && shape.kind() == ShapeKind.ZONE);
				if (!possible) {
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER,
							"ON_ENTER requires an anchored ZONE or SIGIL source", trigger.id());
				}
			}
			case ON_EXIT -> {
				boolean possible = (source instanceof EmitterNode emitter
						&& (emitter.kind() == EmitterKind.ZONE || emitter.kind() == EmitterKind.SIGIL))
						|| (source instanceof ShapeNode shape && shape.kind() == ShapeKind.ZONE);
				if (!possible) {
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER,
							"ON_EXIT requires an anchored ZONE or SIGIL source", trigger.id());
				}
			}
			case EACH_TICK -> {
				boolean possible;
				if (source instanceof TimingNode timing) {
					possible = timing.kind() == TimingKind.PERSIST || timing.kind() == TimingKind.REPEAT;
				} else if (source instanceof EmitterNode emitter) {
					possible = emitter.kind() == EmitterKind.ZONE || emitter.kind() == EmitterKind.AURA
							|| emitter.kind() == EmitterKind.SIGIL;
				} else if (source instanceof ShapeNode shape) {
					possible = shape.kind() == ShapeKind.ZONE || shape.kind() == ShapeKind.SELF;
				} else {
					possible = false;
				}
				if (!possible) {
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER,
							"EACH_TICK requires a positive persist/repeat interval source", trigger.id());
					add(errors, ProgramError.TRIGGER_REQUIRES_FINITE_SOURCE,
							"source has no finite lifetime/interval", trigger.id());
				}
			}
			case ON_DAMAGE_TAKEN -> {
				boolean possible = (source instanceof EmitterNode emitter && emitter.kind() == EmitterKind.AURA)
						|| (source instanceof TimingNode timing && timing.kind() == TimingKind.PERSIST)
						|| (source instanceof ShapeNode shape && shape.kind() == ShapeKind.SELF);
				if (!possible) {
					add(errors, ProgramError.IMPOSSIBLE_TRIGGER,
							"ON_DAMAGE_TAKEN requires an owner-bound self/persist source", trigger.id());
				}
			}
		}
		if (trigger.durationTicks() > 0 && trigger.durationTicks() > config.spells.programMaxDurationTicks) {
			add(errors, ProgramError.DURATION_LIMIT_EXCEEDED, "trigger duration=" + trigger.durationTicks(), trigger.id());
		}
	}

	private static void detectCycleAndReach(
			String id,
			Map<String, List<ProgramEdge>> outgoing,
			Set<String> visited,
			Set<String> active,
			List<ProgramValidationError> errors
	) {
		if (!active.add(id)) {
			add(errors, ProgramError.CYCLE_DETECTED, "cycle reaches node " + id, id);
			return;
		}
		if (!visited.add(id)) {
			active.remove(id);
			return;
		}
		for (ProgramEdge edge : outgoing.getOrDefault(id, List.of())) {
			if (edge.to().equals(id)) {
				add(errors, ProgramError.CYCLE_DETECTED, "self edge " + id, id);
				continue;
			}
			if (active.contains(edge.to())) {
				add(errors, ProgramError.CYCLE_DETECTED, "cycle " + id + " -> " + edge.to(), id);
				continue;
			}
			detectCycleAndReach(edge.to(), outgoing, visited, active, errors);
		}
		active.remove(id);
	}

	private static void checkTriggerLoops(
			String id,
			Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing,
			List<TriggerKind> ancestorTriggers,
			Set<String> path,
			List<ProgramValidationError> errors
	) {
		if (!path.add(id)) {
			return;
		}
		ProgramNode node = byId.get(id);
		if (node == null) {
			return;
		}
		List<TriggerKind> nextAncestors = ancestorTriggers;
		if (node instanceof TriggerNode trigger) {
			if (ancestorTriggers.contains(trigger.kind())) {
				add(errors, ProgramError.TRIGGER_LOOP_DETECTED,
						"trigger " + trigger.kind() + " nested inside ancestor action", trigger.id());
			}
			nextAncestors = new ArrayList<>(ancestorTriggers);
			nextAncestors.add(trigger.kind());
		}
		// Re-emitting an ancestor event kind via a nested emitter is also a loop.
		if (node instanceof EmitterNode emitter && !ancestorTriggers.isEmpty()) {
			if (ancestorTriggers.contains(TriggerKind.ON_ENTER)
					&& (emitter.kind() == EmitterKind.ZONE || emitter.kind() == EmitterKind.AURA
							|| emitter.kind() == EmitterKind.SIGIL)) {
				add(errors, ProgramError.TRIGGER_LOOP_DETECTED, "trigger action re-emits anchored area", emitter.id());
			}
			if (ancestorTriggers.contains(TriggerKind.ON_IMPACT)
					&& (emitter.kind() == EmitterKind.PROJECTILE || emitter.kind() == EmitterKind.BEAM
							|| emitter.kind() == EmitterKind.CONE || emitter.kind() == EmitterKind.SKYFALL)) {
				add(errors, ProgramError.TRIGGER_LOOP_DETECTED, "trigger action re-emits impact delivery", emitter.id());
			}
		}
		for (ProgramEdge edge : outgoing.getOrDefault(id, List.of())) {
			checkTriggerLoops(edge.to(), byId, outgoing, nextAncestors, path, errors);
		}
		path.remove(id);
	}

	private static boolean hasExecutableTerminal(
			ProgramNode node,
			Map<String, ProgramNode> byId,
			Map<String, List<ProgramEdge>> outgoing,
			Set<String> seen
	) {
		if (node == null || !seen.add(node.id())) {
			return false;
		}
		if (node instanceof EffectNode) {
			return true;
		}
		if (node instanceof EmitterNode emitter) {
			if (emitter.kind() == EmitterKind.TELEPORT) {
				return true;
			}
			if (emitter.kind() == EmitterKind.PROJECTILE && emitter.cantrip()) {
				return true;
			}
		}
		if (node instanceof CostNode) {
			return false;
		}
		for (ProgramEdge edge : outgoing.getOrDefault(node.id(), List.of())) {
			ProgramNode child = byId.get(edge.to());
			if (child instanceof CostNode) {
				continue;
			}
			if (hasExecutableTerminal(child, byId, outgoing, seen)) {
				return true;
			}
		}
		return false;
	}

	private static @Nullable Identifier emitterWord(@Nullable EmitterKind kind) {
		if (kind == null) {
			return null;
		}
		return switch (kind) {
			case PROJECTILE -> WordRegistry.FLICK;
			case BEAM -> WordRegistry.BEAM;
			case CONE -> WordRegistry.CONE;
			case SKYFALL -> WordRegistry.SKYFALL;
			case ZONE -> WordRegistry.ZONE;
			case AURA -> WordRegistry.AURA;
			case TELEPORT -> WordRegistry.BLINK;
			case SIGIL -> WordRegistry.SIGIL;
		};
	}

	private static boolean skyfallFeedsVortex(SpellProgram program, Map<String, ProgramNode> byId,
			@Nullable String emitterId) {
		if (emitterId == null) {
			return false;
		}
		Map<String, List<ProgramEdge>> outgoing = new HashMap<>();
		for (ProgramEdge edge : program.edges()) {
			if (edge == null || edge.from() == null || edge.to() == null) {
				continue;
			}
			if (edge.port() == ProgramPort.TRIGGER || edge.port() == ProgramPort.COST) {
				continue;
			}
			outgoing.computeIfAbsent(edge.from(), key -> new ArrayList<>()).add(edge);
		}
		List<String> queue = new ArrayList<>();
		Set<String> visited = new HashSet<>();
		queue.add(emitterId);
		visited.add(emitterId);
		for (int index = 0; index < queue.size(); index++) {
			for (ProgramEdge edge : outgoing.getOrDefault(queue.get(index), List.of())) {
				ProgramNode child = byId.get(edge.to());
				if (child instanceof EffectNode effect && WordRegistry.VORTEX.equals(effect.effect())) {
					return true;
				}
				if (visited.add(edge.to())) {
					queue.add(edge.to());
				}
			}
		}
		return false;
	}

	private static int estimateNodeWeight(ProgramNode node, BalanceDefaults balance) {
		if (node instanceof EmitterNode emitter) {
			return switch (emitter.kind()) {
				case PROJECTILE -> 1;
				case BEAM -> 3;
				case CONE -> 2;
				case SKYFALL -> 3;
				case ZONE, AURA, TELEPORT, SIGIL -> 3;
			};
		}
		if (node instanceof ShapeNode shape) {
			return shape.kind() == ShapeKind.POINT || shape.kind() == ShapeKind.SELF ? 0 : 2;
		}
		if (node instanceof TimingNode timing) {
			return switch (timing.kind()) {
				case INSTANT -> 0;
				case CHARGE, REPEAT, DELAY -> 1;
				case PERSIST -> 2;
			};
		}
		if (node instanceof TriggerNode) {
			return 1;
		}
		if (node instanceof EffectNode effect && effect.effect() != null) {
			int weight = 0;
			if (balance.wordWeights().containsKey(effect.effect())) {
				weight += balance.wordWeight(effect.effect());
			}
			if (effect.mutation() != null && MutationRegistry.get(effect.mutation()).isPresent()) {
				weight += balance.mutationWeight(effect.mutation());
			}
			return weight;
		}
		if (node instanceof CostNode cost && cost.kind() == CostKind.HEALTH_TOLL) {
			return (int) Math.ceil(Math.max(0.0, cost.amount()) / 2.0);
		}
		return 0;
	}

	private static void add(List<ProgramValidationError> errors, ProgramError code, String detail, @Nullable String nodeId) {
		errors.add(new ProgramValidationError(code, detail, nodeId));
	}
}

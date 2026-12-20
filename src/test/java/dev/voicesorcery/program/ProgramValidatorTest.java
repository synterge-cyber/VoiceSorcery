package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidationError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class ProgramValidatorTest {
	private static ProgramValidator.Result validate(SpellDocument d) {
		return ProgramValidator.validate((SpellProgram) d);
	}

	private static void assertError(SpellProgram program, ProgramError code) {
		ProgramValidator.Result result = ProgramValidator.validate(program);
		assertFalse(result.valid(), "expected invalid: " + program);
		assertTrue(result.has(code), "expected " + code + " but got " + result.errorCodes() + " " + result.errors());
	}

	private static void assertError(SpellProgram program, ProgramValidator.ValidationContext ctx, ProgramError code) {
		ProgramValidator.Result result = ProgramValidator.validate(program, ctx);
		assertFalse(result.valid());
		assertTrue(result.has(code), "expected " + code + " but got " + result.errorCodes() + " " + result.errors());
	}

	@Test
	void validBuilderProgramsPass() {
		SpellProgram program = SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE)
				.timing(Timing.persist(40, 10))
				.select("zone")
				.trigger(TriggerKind.ON_ENTER, 2)
				.effect(WordRegistry.EMBER)
				.build();
		ProgramValidator.Result result = ProgramValidator.validate(program);
		assertTrue(result.valid(), result.errors().toString());
	}

	@Test
	void rejectsStructuralCyclesOrphansDuplicatesAndInvalidIds() {
		SpellProgram project = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(ShapeKind.POINT)
				.effect(WordRegistry.EMBER)
				.build();
		SpellProgram cycle = new SpellProgram(2, project.entryId(), project.nodes(),
				append(project.edges(), new ProgramEdge("effect", ProgramPort.NEXT, project.entryId())));
		assertError(cycle, ProgramError.CYCLE_DETECTED);

		SpellProgram orphan = SpellProgramBuilder.from(project)
				.node(new CostNode("orphan_node", CostKind.AETHER, 1.0))
				.build();
		assertError(orphan, ProgramError.ORPHAN_NODE);
		assertError(orphan, ProgramError.UNREACHABLE_NODE);

		List<ProgramNode> dupNodes = List.of(
				EmitterNode.simple("main", EmitterKind.BEAM),
				ShapeNode.simple("main", ShapeKind.LINE),
				new EffectNode("fx", WordRegistry.EMBER, null, 1.0, true));
		SpellProgram duplicate = new SpellProgram(2, "main", dupNodes,
				List.of(new ProgramEdge("main", ProgramPort.SHAPE, "main"),
						new ProgramEdge("main", ProgramPort.ACTION, "fx")));
		assertError(duplicate, ProgramError.DUPLICATE_NODE_ID);

		SpellProgram badId = new SpellProgram(2, "Main", List.of(EmitterNode.simple("Main", EmitterKind.BEAM)),
				List.of());
		assertError(badId, ProgramError.INVALID_NODE_ID);

		SpellProgram duplicateEdge = new SpellProgram(2, "main", project.nodes(),
				append(project.edges(), project.edges().get(0)));
		assertError(duplicateEdge, ProgramError.DUPLICATE_EDGE);

		SpellProgram unknownEndpoint = new SpellProgram(2, "main", project.nodes(),
				append(project.edges(), new ProgramEdge("missing", ProgramPort.ACTION, "also_missing")));
		assertError(unknownEndpoint, ProgramError.UNKNOWN_EDGE_ENDPOINT);
	}

	private static List<ProgramEdge> append(List<ProgramEdge> edges, ProgramEdge extra) {
		List<ProgramEdge> result = new java.util.ArrayList<>(edges);
		result.add(extra);
		return result;
	}

	@Test
	void rejectsTriggerIntervalsDurationsAndImpossibleTriggers() {
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).timing(Timing.repeat(3, 0))
				.effect(WordRegistry.EMBER).build(), ProgramError.ZERO_OR_NEGATIVE_INTERVAL);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).timing(Timing.delay(0))
				.effect(WordRegistry.EMBER).build(), ProgramError.INVALID_DELAY);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).timing(Timing.charge(0))
				.effect(WordRegistry.EMBER).build(), ProgramError.INVALID_CHARGE_TIME);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).timing(Timing.repeat(0, 5))
				.effect(WordRegistry.EMBER).build(), ProgramError.INVALID_COUNT);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.ZONE).timing(Timing.persist(0, 10))
				.select("zone").trigger(TriggerKind.EACH_TICK, 1).effect(WordRegistry.EMBER).build(),
				ProgramError.INVALID_DURATION);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.ZONE).timing(Timing.persist(40, 0))
				.select("zone").trigger(TriggerKind.EACH_TICK, 1).effect(WordRegistry.EMBER).build(),
				ProgramError.ZERO_OR_NEGATIVE_INTERVAL);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).trigger(TriggerKind.ON_ENTER, 2)
				.effect(WordRegistry.EMBER).build(), ProgramError.IMPOSSIBLE_TRIGGER);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.AURA).trigger(TriggerKind.ON_ENTER, 2)
				.effect(WordRegistry.EMBER).build(), ProgramError.IMPOSSIBLE_TRIGGER);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).effect(WordRegistry.EMBER)
				.select("beam").trigger(TriggerKind.ON_EXPIRY, 1).effect(WordRegistry.GALE).build(),
				ProgramError.IMPOSSIBLE_TRIGGER);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).effect(WordRegistry.EMBER)
				.select("beam").trigger(TriggerKind.ON_EXPIRY, 1).effect(WordRegistry.GALE).build(),
				ProgramError.TRIGGER_REQUIRES_FINITE_SOURCE);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).effect(WordRegistry.EMBER)
				.select("beam").trigger(TriggerKind.EACH_TICK, 2).effect(WordRegistry.GALE).build(),
				ProgramError.IMPOSSIBLE_TRIGGER);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.AURA).trigger(TriggerKind.ON_IMPACT, 2)
				.effect(WordRegistry.EMBER).build(), ProgramError.IMPOSSIBLE_TRIGGER);
		SpellProgram noAction = SpellProgramBuilder.program().entryEmitter(Kind.ZONE)
				.trigger(TriggerKind.ON_ENTER, 2).build();
		assertError(noAction, ProgramError.MISSING_REQUIRED_CHILD);
		assertError(noAction, ProgramError.IMPOSSIBLE_TRIGGER);
	}

	@Test
	void rejectsIncompatibleShapesTimingsCostsAndBadWords() {
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.PROJECTILE).shape(ShapeKind.SELF)
				.effect(WordRegistry.EMBER).build(), ProgramError.INCOMPATIBLE_NODE_COMBINATION);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.PROJECTILE).timing(Timing.persist(20, 5))
				.effect(WordRegistry.EMBER).build(), ProgramError.INCOMPATIBLE_NODE_COMBINATION);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.ZONE).shape(ShapeKind.SPHERE).build(),
				ProgramError.MISSING_EFFECT);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM)
				.effect(Identifier.parse("voicesorcery:flick")).build(), ProgramError.INVALID_WORD_CATEGORY);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM)
				.effect(WordRegistry.EMBER, MutationRegistry.GUST).build(), ProgramError.INVALID_WORD_CATEGORY);
		// Build directly because builder attaches cost to root only.
		List<ProgramNode> nodes = List.of(
				EmitterNode.simple("main", EmitterKind.BEAM),
				TimingNodeOf("repeat", 2, 5),
				new EffectNode("fx", WordRegistry.EMBER, null, 1.0, true),
				new CostNode("cost", CostKind.AETHER, 3.0));
		SpellProgram nestedCost = new SpellProgram(2, "main", nodes, List.of(
				new ProgramEdge("main", ProgramPort.TIMING, "repeat"),
				new ProgramEdge("repeat", ProgramPort.NEXT, "fx"),
				new ProgramEdge("repeat", ProgramPort.COST, "cost")));
		assertError(nestedCost, ProgramError.INCOMPATIBLE_NODE_COMBINATION);
	}

	private static ProgramNode TimingNodeOf(String id, int count, int interval) {
		return new dev.voicesorcery.program.model.TimingNode(id, dev.voicesorcery.program.model.TimingKind.REPEAT,
				0, 0, interval, count);
	}

	@Test
	void rejectsOverCapParametersDurationsTasksAndTolls() {
		ServerConfig config = new ServerConfig();
		config.spells.programMaxDurationTicks = 100;
		config.spells.programMaxTollHp = 5.0;
		ServerConfig capped = new ServerConfig();
		capped.caps.maxProgramNodes = 2;
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
				.effect(WordRegistry.EMBER).build(), new ProgramValidator.ValidationContext(capped),
				ProgramError.NODE_LIMIT_EXCEEDED);

		SpellProgram longPersist = SpellProgramBuilder.program().entryEmitter(Kind.ZONE)
				.timing(Timing.persist(200, 10)).select("zone").trigger(TriggerKind.EACH_TICK, 2)
				.effect(WordRegistry.EMBER).build();
		assertError(longPersist, new ProgramValidator.ValidationContext(config), ProgramError.DURATION_LIMIT_EXCEEDED);

		ServerConfig repeatCap = new ServerConfig();
		repeatCap.spells.programMaxRepeatCount = 2;
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).timing(Timing.repeat(3, 5))
				.effect(WordRegistry.EMBER).build(), new ProgramValidator.ValidationContext(repeatCap),
				ProgramError.REPEAT_LIMIT_EXCEEDED);

		ServerConfig taskCap = new ServerConfig();
		taskCap.caps.maxScheduledProgramTasks = 1;
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).timing(Timing.repeat(3, 5))
				.effect(WordRegistry.EMBER).build(), new ProgramValidator.ValidationContext(taskCap),
				ProgramError.TASK_BUDGET_EXCEEDED);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.SKYFALL).shape(ShapeKind.SPHERE)
				.effect(WordRegistry.VORTEX).build(), new ProgramValidator.ValidationContext(taskCap),
				ProgramError.TASK_BUDGET_EXCEEDED);

		SpellProgram toll = SpellProgramBuilder.program().entryEmitter(Kind.BEAM)
				.effect(WordRegistry.EMBER).cost(Cost.healthToll(8.0)).build();
		assertError(toll, new ProgramValidator.ValidationContext(config), ProgramError.TOLL_LIMIT_EXCEEDED);
		ProgramValidator.ValidationContext hurt = new ProgramValidator.ValidationContext(
				BalanceDefaults.defaults(), new ServerConfig(), 20.0, 3.0);
		SpellProgram smallToll = SpellProgramBuilder.program().entryEmitter(Kind.BEAM)
				.effect(WordRegistry.EMBER).cost(Cost.healthToll(4.0)).build();
		assertError(smallToll, hurt, ProgramError.TOLL_EXCEEDS_HEALTH_FLOOR);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM).effect(WordRegistry.EMBER)
				.cost(Cost.healthToll(-1.0)).build(), ProgramError.PARAMETER_OUT_OF_RANGE);
		assertError(SpellProgramBuilder.program().entryEmitter(Kind.BEAM)
				.effect(WordRegistry.EMBER).withParam("beam", "speed", Double.NaN).build(),
				ProgramError.NON_FINITE_PARAMETER);
	}

	@Test
	void rejectsTriggerLoopsAndUnreachableTriggers() {
		List<ProgramNode> nodes = List.of(
				EmitterNode.simple("zone", EmitterKind.ZONE),
				new TriggerNode("t1", TriggerKind.ON_ENTER, 2, 0, 0.0),
				new TriggerNode("t2", TriggerKind.ON_ENTER, 2, 0, 0.0),
				new EffectNode("fx", WordRegistry.EMBER, null, 1.0, true));
		SpellProgram loop = new SpellProgram(2, "zone", nodes, List.of(
				new ProgramEdge("zone", ProgramPort.TRIGGER, "t1"),
				new ProgramEdge("t1", ProgramPort.ACTION, "t2"),
				new ProgramEdge("t2", ProgramPort.ACTION, "fx")));
		assertError(loop, ProgramError.TRIGGER_LOOP_DETECTED);

		List<ProgramNode> orphanNodes = List.of(
				EmitterNode.simple("main", EmitterKind.BEAM),
				new EffectNode("fx", WordRegistry.EMBER, null, 1.0, true),
				new TriggerNode("unused", TriggerKind.ON_IMPACT, 1, 0, 0.0),
				new EffectNode("fx2", WordRegistry.GALE, null, 1.0, true));
		SpellProgram orphanTrigger = new SpellProgram(2, "main", orphanNodes, List.of(
				new ProgramEdge("main", ProgramPort.ACTION, "fx"),
				new ProgramEdge("unused", ProgramPort.ACTION, "fx2")));
		assertError(orphanTrigger, ProgramError.UNREACHABLE_TRIGGER);
		assertError(orphanTrigger, ProgramError.UNREACHABLE_NODE);
	}
}

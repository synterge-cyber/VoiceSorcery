package dev.voicesorcery.spell.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.word.WordRegistry;

class CastInstanceRuntimeTest {
	@Test
	void schedulerOrdersByDueTickThenCastThenSequenceAndRespectsPerTickBudget() {
		ProgramScheduler scheduler = new ProgramScheduler(16);
		UUID castB = new UUID(0L, 2L);
		UUID castA = new UUID(0L, 1L);
		List<String> executed = new ArrayList<>();
		assertTrue(scheduler.schedule(10, castB, now -> executed.add("b1@" + now)));
		assertTrue(scheduler.schedule(5, castA, now -> executed.add("a1@" + now)));
		assertTrue(scheduler.schedule(10, castA, now -> executed.add("a2@" + now)));
		assertTrue(scheduler.schedule(10, castB, now -> executed.add("b2@" + now)));
		assertEquals(4, scheduler.pendingCount());
		assertEquals(2, scheduler.pendingForCast(castA));
		int processed = scheduler.drainDue(10, 2, task -> task.action().run(task.dueTick()));
		assertEquals(2, processed);
		assertEquals(List.of("a1@5", "a2@10"), executed);
		assertEquals(2, scheduler.pendingCount(), "remaining due tasks stay queued");
		scheduler.drainDue(10, 10, task -> task.action().run(task.dueTick()));
		assertEquals(List.of("a1@5", "a2@10", "b1@10", "b2@10"), executed);
		assertEquals(0, scheduler.pendingCount());
	}

	@Test
	void schedulerRejectsWhenQueueFullOrClearedPerCast() {
		ProgramScheduler scheduler = new ProgramScheduler(2);
		UUID cast = UUID.randomUUID();
		assertTrue(scheduler.schedule(1, cast, now -> { }));
		assertTrue(scheduler.schedule(2, cast, now -> { }));
		assertFalse(scheduler.schedule(3, cast, now -> { }));
		assertEquals(2, scheduler.pendingCount());
		assertEquals(2, scheduler.clearForCast(cast));
		assertEquals(0, scheduler.pendingCount());
	}

	@Test
	void compiledProgramCostPlanDrivesRuntimeTollAndChargeState() {
		var program = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.timing(Timing.charge(10))
				.effect(WordRegistry.SHOCK)
				.cost(SpellProgramBuilder.Cost.healthToll(2.0))
				.build();
		CompiledSpell compiled = SpellCompiler.compile(program, CompileContext.defaults()).orThrow();
		assertEquals(2.0, compiled.costPlan().healthToll());
		assertEquals(10, compiled.costPlan().chargeTicks());
		assertTrue(compiled.limits().maxDurationTicks() > 0);
		assertEquals(compiled.opCount(), compiled.inspectionLines().size());
	}

	@Test
	void compiledOpTreeContainsTypedVariants() {
		var program = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(ShapeKind.POINT)
				.effect(WordRegistry.EMBER)
				.build();
		CompiledSpell compiled = SpellCompiler.compile(program, CompileContext.defaults()).orThrow();
		assertTrue(compiled.entryOp() instanceof CompiledOp.EmitterOp);
		assertTrue(compiled.entryOp().children().stream().anyMatch(c -> c.op() instanceof CompiledOp.ShapeOp));
	}
}

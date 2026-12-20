package dev.voicesorcery.spell.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.word.WordRegistry;

class ProgramTimelineTest {
	private CompiledSpell compile(SpellProgramBuilder builder) {
		ServerConfig config = new ServerConfig();
		return SpellCompiler.compile(builder.build(),
				new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
	}

	@Test
	void repeatCountIntervalAndPreviewCountsAreDeterministic() {
		CompiledSpell compiled = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).timing(Timing.repeat(4, 10)).effect(WordRegistry.EMBER));
		ProgramPreview preview = ProgramPreview.compute(compiled, new ServerConfig(),
				dev.voicesorcery.balance.WandTier.APPRENTICE);
		assertEquals(4, preview.maxRepeatCount());
		assertEquals(4, preview.scheduledTaskEstimate());
		assertEquals(30, preview.totalDurationTicks());
		assertEquals(4, preview.maxTargets());
		// Simulate the deterministic REPEAT due ticks from the scheduler contract.
		ProgramScheduler scheduler = new ProgramScheduler(16);
		UUID cast = UUID.randomUUID();
		List<Long> fired = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			long due = 100L + (long) i * 10L;
			assertTrue(scheduler.schedule(due, cast, now -> fired.add(now)));
		}
		for (long tick = 100; tick <= 130; tick++) {
			scheduler.drainDue(tick, 1, task -> task.action().run(task.dueTick()));
		}
		assertEquals(List.of(100L, 110L, 120L, 130L), fired);
	}

	@Test
	void skyfallVortexFieldSchedulesPulsesAndPreviewMatches() {
		CompiledSpell emberSkyfall = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.SKYFALL).shape(ShapeKind.SPHERE).effect(WordRegistry.EMBER));
		CompiledSpell vortexSkyfall = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.SKYFALL).shape(ShapeKind.SPHERE).effect(WordRegistry.VORTEX));
		ProgramPreview emberPreview = ProgramPreview.compute(emberSkyfall, new ServerConfig(),
				dev.voicesorcery.balance.WandTier.APPRENTICE);
		ProgramPreview vortexPreview = ProgramPreview.compute(vortexSkyfall, new ServerConfig(),
				dev.voicesorcery.balance.WandTier.APPRENTICE);
		// Builder default Skyfall count is 4: impacts schedule 3 tasks; a continuous
		// Vortex field adds 5 scheduled pulses (plus one immediate tick-zero pulse).
		assertEquals(3, emberPreview.scheduledTaskEstimate());
		assertEquals(8, vortexPreview.scheduledTaskEstimate());
	}

	@Test
	void delayChargeAndPersistResolveBoundedDurations() {
		CompiledSpell charge = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).timing(Timing.charge(12)).timing(Timing.delay(8)).effect(WordRegistry.EMBER));
		ProgramPreview chargePreview = ProgramPreview.compute(charge, new ServerConfig(),
				dev.voicesorcery.balance.WandTier.APPRENTICE);
		assertEquals(12, chargePreview.chargeTicks());
		assertEquals(20, chargePreview.totalDurationTicks());

		CompiledSpell persist = compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE).shape(ShapeKind.SPHERE).timing(Timing.persist(40, 10))
				.select("zone").trigger(dev.voicesorcery.program.model.TriggerKind.EACH_TICK, 2)
				.effect(WordRegistry.EMBER));
		ProgramPreview persistPreview = ProgramPreview.compute(persist, new ServerConfig(),
				dev.voicesorcery.balance.WandTier.APPRENTICE);
		assertEquals(1, persistPreview.persistentEmitterCount());
		assertEquals(1, persistPreview.triggerCount());
		assertEquals(40, persistPreview.totalDurationTicks());
		assertEquals(4, persistPreview.scheduledTaskEstimate());
	}
}

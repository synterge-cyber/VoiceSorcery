package dev.voicesorcery.spell.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.word.WordRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

class PersistentEmitterTest {
	@Test
	void persistentEmitterTracksFiniteExpiryIntervalAndTriggers() {
		CompiledSpell compiled = SpellCompiler.compile(SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE).shape(ShapeKind.SPHERE).timing(Timing.persist(40, 10))
				.select("zone").trigger(TriggerKind.EACH_TICK, 3).effect(WordRegistry.EMBER)
				.build(), CompileContext.defaults()).orThrow();
		CompiledOp source = compiled.entryOp();
		CompiledOp.ShapeOp shape = source.children().stream()
				.filter(c -> c.op() instanceof CompiledOp.ShapeOp)
				.map(c -> (CompiledOp.ShapeOp) c.op()).findFirst().orElse(null);
		UUID cast = UUID.randomUUID();
		UUID owner = UUID.randomUUID();
		TriggerState state = new TriggerState("t", TriggerKind.EACH_TICK, 3, 64);
		PersistentEmitter emitter = new PersistentEmitter(1L, cast, owner,
				ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
						net.minecraft.resources.Identifier.parse("minecraft:overworld")),
				EmitterKind.ZONE, source, shape, java.util.List.of(), Map.of("t", state),
				10, 140L, net.minecraft.world.phys.Vec3.ZERO, 110L);
		assertTrue(emitter.active());
		assertEquals(10, emitter.intervalTicks());
		assertEquals(140L, emitter.expiryTick());
		assertEquals(1, emitter.triggerStates().size());
		assertEquals(1, emitter.activeTriggerCount());
		assertTrue(emitter.triggerOps().stream().anyMatch(op -> op instanceof CompiledOp.TriggerOp));
		emitter.deactivate();
		assertFalse(emitter.active());
	}
}

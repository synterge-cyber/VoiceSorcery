package dev.voicesorcery.spell.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.TriggerKind;

class SigilRuntimeTest {
	@Test
	void sigilAnchorHonorsArmDelayAndBoundedTriggerFires() {
		CompiledOp source = new CompiledOp.EmitterOp("main",
				dev.voicesorcery.program.model.EmitterNode.simple("main", EmitterKind.SIGIL), java.util.List.of());
		TriggerState state = new TriggerState("entry", TriggerKind.ON_ENTER, 1, 16);
		net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension =
				net.minecraft.resources.ResourceKey.create(
						net.minecraft.resources.ResourceKey.createRegistryKey(
								net.minecraft.resources.Identifier.parse("minecraft:dimension")),
						net.minecraft.resources.Identifier.parse("minecraft:overworld"));
		PersistentEmitter anchor = new PersistentEmitter(
				1L, UUID.randomUUID(), UUID.randomUUID(), dimension,
				EmitterKind.SIGIL, source, null, java.util.List.of(), Map.of("entry", state),
				10, 200L, new net.minecraft.world.phys.Vec3(1.0, 64.0, 1.0), 20L, 40L);
		assertFalse(anchor.isArmed(39L));
		assertTrue(anchor.isArmed(40L));
		assertEquals(40L, anchor.armedUntilTick());
		assertTrue(state.canFire());
		assertTrue(state.fire());
		assertFalse(state.canFire());
		assertFalse(state.fire());
	}

	@Test
	void exitDetectionReturnsOnlyNewlyExitedTargets() {
		TriggerState state = new TriggerState("exit", TriggerKind.ON_EXIT, 4, 16);
		UUID first = UUID.randomUUID();
		UUID second = UUID.randomUUID();
		UUID third = UUID.randomUUID();
		assertTrue(state.replaceInside(Set.of(first, second)).isEmpty());
		Set<UUID> exited = state.replaceInside(Set.of(second, third));
		assertEquals(Set.of(first), exited);
		assertEquals(Set.of(second, third), state.insideSnapshot());
		assertTrue(state.replaceInside(Set.of(second, third)).isEmpty());
	}

	@Test
	void newFormCompileAndPreviewUseSharedAnchorAndEffectPaths() {
		var config = new dev.voicesorcery.config.ServerConfig();
		var compiled = dev.voicesorcery.program.compile.SpellCompiler.compile(
				dev.voicesorcery.blueprint.Blueprint.forged(
						dev.voicesorcery.word.WordRegistry.SIGIL,
						dev.voicesorcery.word.WordRegistry.VORTEX),
				new dev.voicesorcery.program.compile.CompileContext(
						config.toBalanceDefaults(), config, null)).orThrow();
		var preview = dev.voicesorcery.program.compile.ProgramPreview.compute(compiled, config,
				dev.voicesorcery.balance.WandTier.ADEPT);
		assertEquals(1, preview.persistentEmitterCount());
		assertEquals(1, preview.triggerCount());
		assertTrue(preview.totalDurationTicks() >= 200);
		assertTrue(preview.withinBudget());
	}
}

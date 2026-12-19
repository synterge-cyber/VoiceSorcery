package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompileResult;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.word.WordRegistry;

class SpellCompilerTest {
	@Test
	void compilerLowersCanonicalTypedOpTree() {
		SpellProgram program = SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE)
				.shape(ShapeKind.SPHERE)
				.timing(Timing.persist(40, 10))
				.select("zone")
				.trigger(TriggerKind.ON_ENTER, 2)
				.effect(WordRegistry.EMBER)
				.build();
		CompileResult result = SpellCompiler.compile(program, CompileContext.defaults());
		assertTrue(result.success(), result.errors().toString());
		CompiledSpell compiled = result.compiled();
		assertEquals(2, compiled.sourceSchema());
		assertEquals(program.canonicalJson(), compiled.canonicalDocumentJson());
		assertEquals(SpellSignature.of(program), compiled.sourceSignature());
		assertTrue(compiled.entryOp() instanceof CompiledOp.EmitterOp);
		assertTrue(compiled.opCount() >= 5);
		assertEquals(compiled.opCount(), compiled.inspectionLines().size());
		assertEquals(compiled.costPlan(), SpellCompiler.compile(program, CompileContext.defaults())
				.orThrow().costPlan());
		// Direct timing/tooling inspection methods expose the canonical op children.
		assertTrue(compiled.entryOp().children().stream().anyMatch(c -> c.op() instanceof CompiledOp.ShapeOp));
		assertTrue(compiled.entryOp().children().stream().anyMatch(c -> c.op() instanceof CompiledOp.TriggerOp));
	}

	@Test
	void compileFailsClosedOnValidationErrorsWithoutCompiledSpell() {
		SpellProgram invalid = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE).shape(ShapeKind.SELF).effect(WordRegistry.EMBER).build();
		CompileResult result = SpellCompiler.compile(invalid, CompileContext.defaults());
		assertFalse(result.success());
		assertFalse(result.valid());
		assertEquals(null, result.compiled());
		assertFalse(result.errors().isEmpty());
	}

	@Test
	void compileUsesConfigResolvedLimitsButSignatureIsConfigIndependent() {
		SpellProgram program = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE).effect(WordRegistry.EMBER).build();
		ServerConfig small = new ServerConfig();
		small.caps.maxProgramNodes = 3;
		small.caps.maxScheduledProgramTasks = 1;
		small.spells.programMaxDurationTicks = 10;
		CompileResult compiled = SpellCompiler.compile(program,
				new CompileContext(small.toBalanceDefaults(), small, null));
		assertTrue(compiled.success());
		assertEquals(3, compiled.orThrow().limits().maxNodes());
		assertEquals(1, compiled.orThrow().limits().maxScheduledProgramTasks());
		assertEquals(10, compiled.orThrow().limits().maxDurationTicks());
		assertEquals(SpellSignature.of(program), compiled.orThrow().sourceSignature());
		ServerConfig other = new ServerConfig();
		other.spells.programMaxDurationTicks = 99;
		assertEquals(SpellSignature.of(program), SpellCompiler.compile(program,
				new CompileContext(other.toBalanceDefaults(), other, null)).orThrow().sourceSignature());
	}

	@Test
	void compilerCanonicalizesNodeLabelsAndInputOrder() {
		SpellProgram first = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE).effect(WordRegistry.EMBER).build();
		List<ProgramNode> nodes = new ArrayList<>();
		for (ProgramNode node : first.nodes()) {
			nodes.add(rename(node, "y_" + node.id()));
		}
		java.util.Collections.reverse(nodes);
		List<ProgramEdge> edges = new ArrayList<>();
		for (ProgramEdge edge : first.edges()) {
			edges.add(new ProgramEdge("y_" + edge.from(), edge.port(), "y_" + edge.to()));
		}
		java.util.Collections.reverse(edges);
		SpellProgram second = new SpellProgram(2, "y_" + first.entryId(), nodes, edges);
		CompiledSpell a = SpellCompiler.compile(first, CompileContext.defaults()).orThrow();
		CompiledSpell b = SpellCompiler.compile(second, CompileContext.defaults()).orThrow();
		assertEquals(a.canonicalDocumentJson(), b.canonicalDocumentJson());
		assertEquals(a.sourceSignature(), b.sourceSignature());
		assertEquals(a.costPlan(), b.costPlan());
		assertEquals(a.inspectionLines(), b.inspectionLines());
	}

	private static ProgramNode rename(ProgramNode node, String id) {
		if (node instanceof dev.voicesorcery.program.model.EmitterNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.EffectNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.ShapeNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TimingNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.TriggerNode n) return n.withId(id);
		if (node instanceof dev.voicesorcery.program.model.CostNode n) return n.withId(id);
		throw new IllegalArgumentException();
	}
}

package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.spell.geometry.SeekGeometry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.world.phys.Vec3;

class SeekTargetingTest {
	private static final UUID A = new UUID(0L, 1L);
	private static final UUID B = new UUID(0L, 2L);
	private static final UUID C = new UUID(0L, 3L);

	@Test
	void selectsNearestEligibleWithinRangeWithDistanceThenUuidTieBreak() {
		List<SeekGeometry.Candidate> candidates = List.of(
				new SeekGeometry.Candidate(C, new Vec3(4.0, 0.0, 0.0), 0.6),
				new SeekGeometry.Candidate(B, new Vec3(3.0, 0.0, 0.0), 0.6),
				new SeekGeometry.Candidate(A, new Vec3(0.0, 0.0, 3.0), 0.6));
		var lock = SeekGeometry.selectNearest(candidates, Vec3.ZERO, 24.0, 16, candidate -> true);
		assertTrue(lock.isPresent());
		assertEquals(A, lock.get().id(), "equal distances break by UUID");
		assertEquals(9.0, lock.get().distanceSquared(), 1.0E-9);

		var filtered = SeekGeometry.selectNearest(candidates, Vec3.ZERO, 24.0, 16,
				candidate -> !candidate.id().equals(A) && !candidate.id().equals(B));
		assertTrue(filtered.isPresent());
		assertEquals(C, filtered.get().id());
	}

	@Test
	void outOfRangeEmptyAndEvaluationCapFailClosed() {
		List<SeekGeometry.Candidate> candidates = List.of(
				new SeekGeometry.Candidate(A, new Vec3(10.0, 0.0, 0.0), 0.6));
		assertTrue(SeekGeometry.selectNearest(candidates, Vec3.ZERO, 5.0, 16, c -> true).isEmpty());
		assertTrue(SeekGeometry.selectNearest(List.of(), Vec3.ZERO, 5.0, 16, c -> true).isEmpty());
		assertTrue(SeekGeometry.selectNearest(candidates, Vec3.ZERO, 0.0, 16, c -> true).isEmpty());
		assertTrue(SeekGeometry.selectNearest(candidates, Vec3.ZERO, 24.0, 1, c -> false).isEmpty());
		assertFalse(SeekGeometry.selectNearest(candidates, Vec3.ZERO, 24.0, 16, c -> true).isEmpty());
	}

	@Test
	void seekShapeValidatesForLockingEmittersAndRejectsOthers() {
		var valid = SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(ShapeKind.SEEK)
				.effect(WordRegistry.SHOCK)
				.build();
		assertTrue(ProgramValidator.validate(valid).valid(), ProgramValidator.validate(valid).errors().toString());

		var invalid = SpellProgramBuilder.program()
				.entryEmitter(Kind.ZONE)
				.shape(ShapeKind.SEEK)
				.timing(SpellProgramBuilder.Timing.persist(40, 10))
				.effect(WordRegistry.EMBER)
				.build();
		var result = ProgramValidator.validate(invalid);
		assertFalse(result.valid());
		assertTrue(result.has(ProgramError.SEEK_INCOMPATIBLE_TARGET), result.errorCodes().toString());
		assertTrue(result.has(ProgramError.INCOMPATIBLE_NODE_COMBINATION), result.errorCodes().toString());

		ServerConfig config = new ServerConfig();
		var oversized = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM)
				.shape(new ShapeNode("shape", ShapeKind.SEEK, 0.0, 40.0, 0.0, 40.0, 0.0, "aim"))
				.effect(WordRegistry.SHOCK)
				.build();
		var oversizedResult = ProgramValidator.validate(oversized, new ProgramValidator.ValidationContext(config));
		assertFalse(oversizedResult.valid());
		assertTrue(oversizedResult.has(ProgramError.PARAMETER_OUT_OF_RANGE));
	}

	@Test
	void seekCompilesWithDeterministicCanonicalBytes() {
		var first = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.SEEK).effect(WordRegistry.SHOCK, null, 1.0, true)
				.select("shape").build();
		var second = SpellProgramBuilder.program()
				.entryEmitter(Kind.BEAM).shape(ShapeKind.SEEK).effect(WordRegistry.SHOCK, null, 1.0, true)
				.select("shape").build();
		ServerConfig config = new ServerConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		var a = SpellCompiler.compile(first, new CompileContext(balance, config, null));
		var b = SpellCompiler.compile(second, new CompileContext(balance, config, null));
		assertTrue(a.success(), a.errors().toString());
		assertEquals(a.orThrow().canonicalDocumentJson(), b.orThrow().canonicalDocumentJson());
		assertEquals(a.orThrow().signature(), b.orThrow().signature());
	}
}

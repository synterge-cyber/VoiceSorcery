package dev.voicesorcery.blueprint;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpellSignatureTest {
	@Test
	void signatureIsLowercaseHexSha256OfCanonicalJson() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		String signature = SpellSignature.of(fireDart);
		assertEquals(64, signature.length());
		assertTrue(signature.matches("[0-9a-f]{64}"));
		assertEquals("9f0d1f322f6bee0182f9fb173ede723329967311d16c9e95ec24d9fafb44ad4d", signature);
		assertEquals(signature, SpellSignature.of(fireDart));
	}

	@Test
	void modifierOrderDoesNotChangeSignature() {
		Identifier zeta = Identifier.parse("voicesorcery:zeta");
		Identifier alpha = Identifier.parse("voicesorcery:alpha");
		Blueprint first = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(zeta, alpha), 0, 0);
		Blueprint second = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(alpha, zeta), 0, 0);
		assertEquals(SpellSignature.of(first), SpellSignature.of(second));
	}

	@Test
	void everyMeaningfulBlueprintFieldChangesSignature() {
		Blueprint base = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		String baseSignature = SpellSignature.of(base);
		assertNotEquals(baseSignature, SpellSignature.of(base.withSchema(2)));
		assertNotEquals(baseSignature, SpellSignature.of(base.withForm(WordRegistry.WARD)));
		assertNotEquals(baseSignature, SpellSignature.of(base.withEffect(WordRegistry.GALE)));
		assertNotEquals(baseSignature, SpellSignature.of(base.withAddedModifier(WordRegistry.SPLIT)));
		assertNotEquals(baseSignature, SpellSignature.of(base.withRangeLevel(2)));
		assertNotEquals(baseSignature, SpellSignature.of(base.withSizeLevel(1)));
		assertNotEquals(baseSignature, SpellSignature.of(base.withMutation(MutationRegistry.CINDER)));
		assertNotEquals(baseSignature, SpellSignature.of(Blueprint.cantrip()));
	}

	@Test
	void effectlessBlinkHasStableDistinctSignature() {
		Blueprint effectlessBlink = Blueprint.forged(WordRegistry.BLINK, null);
		String signature = SpellSignature.of(effectlessBlink);
		assertEquals(64, signature.length());
		assertTrue(signature.matches("[0-9a-f]{64}"));
		assertEquals(signature, SpellSignature.of(Blueprint.forged(WordRegistry.BLINK, null)));
		assertNotEquals(signature, SpellSignature.of(Blueprint.cantrip()));
		assertNotEquals(signature, SpellSignature.of(Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE)));
		assertNotEquals(signature, SpellSignature.of(effectlessBlink.withRangeLevel(1)));
	}

	@Test
	void mutationCreatesDistinctEvolvedSignature() {
		Blueprint base = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 0);
		Blueprint cinder = base.withMutation(MutationRegistry.CINDER);
		Blueprint flare = base.withMutation(MutationRegistry.FLARE);
		assertNotEquals(SpellSignature.of(base), SpellSignature.of(cinder));
		assertNotEquals(SpellSignature.of(cinder), SpellSignature.of(flare));
	}

	@Test
	void v2SignatureIsDomainSeparatedAndCosmeticIndependent() {
		var program = dev.voicesorcery.program.SpellProgramBuilder.program()
				.entryEmitter(dev.voicesorcery.program.SpellProgramBuilder.Kind.BEAM)
				.shape(dev.voicesorcery.program.model.ShapeKind.LINE)
				.effect(WordRegistry.EMBER)
				.build();
		String signature = SpellSignature.of(program);
		assertEquals(64, signature.length());
		assertTrue(signature.matches("[0-9a-f]{64}"));
		assertEquals(signature, SpellSignature.of(program));
		assertEquals(signature, SpellSignature.of((dev.voicesorcery.program.SpellDocument) program));
		assertNotEquals(signature, SpellSignature.ofCanonicalJson(program.canonicalJson()),
				"v2 program signatures must include the domain/version prefix");
		assertNotEquals(signature, SpellSignature.of(Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER)));
		var mutated = dev.voicesorcery.program.SpellProgramBuilder.from(program)
				.withParam("beam", "maxTargets", 3).build();
		assertNotEquals(signature, SpellSignature.of(mutated));
		var config = new dev.voicesorcery.config.ServerConfig();
		config.spells.programMaxDurationTicks = 123;
		config.caps.maxProgramNodes = 7;
		var compiledA = dev.voicesorcery.program.compile.SpellCompiler.compile(program,
				new dev.voicesorcery.program.compile.CompileContext(
						dev.voicesorcery.balance.BalanceDefaults.defaults(), new dev.voicesorcery.config.ServerConfig(), null)).orThrow();
		var compiledB = dev.voicesorcery.program.compile.SpellCompiler.compile(program,
				new dev.voicesorcery.program.compile.CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
		assertEquals(compiledA.sourceSignature(), compiledB.sourceSignature());
		assertEquals(signature, compiledA.sourceSignature());
	}
}

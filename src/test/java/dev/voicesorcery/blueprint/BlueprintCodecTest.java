package dev.voicesorcery.blueprint;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlueprintCodecTest {
	@Test
	void encodesStableCanonicalJsonAndRoundTrips() {
		Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		String json = BlueprintCodec.encode(fireDart);
		assertEquals("{\"schema\":1,\"form\":\"voicesorcery:flick\",\"effect\":\"voicesorcery:ember\","
				+ "\"modifiers\":[],\"range\":1,\"size\":0}", json);
		assertEquals(fireDart, BlueprintCodec.decode(json));
	}

	@Test
	void roundTripsAllCanonicalExamplesAndMutations() {
		List<Blueprint> examples = List.of(
				Blueprint.cantrip(),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.SPLIT), 0, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 1, 0),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 0),
				Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE, List.of(), 1, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.SPLIT), 2, 1)
						.withMutation(MutationRegistry.CINDER)
		);
		for (Blueprint example : examples) {
			String encoded = BlueprintCodec.encode(example);
			assertEquals(example, BlueprintCodec.decode(encoded), encoded);
			assertEquals(encoded, BlueprintCodec.encode(BlueprintCodec.decode(encoded)));
		}
	}

	@Test
	void newV013EffectPagesAndMutationsRoundTripWithoutSchemaBump() {
		List<Blueprint> pages = List.of(
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK, List.of(), 0, 0),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.SHOCK, List.of(), 0, 1)
						.withMutation(MutationRegistry.SHOCK_CHAIN),
				Blueprint.forged(WordRegistry.BLINK, WordRegistry.SHOCK, List.of(), 1, 0)
						.withMutation(MutationRegistry.OVERLOAD),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND, List.of(), 0, 0),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND, List.of(), 1, 1)
						.withMutation(MutationRegistry.DEEP_CUT),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.REND, List.of(), 0, 0)
						.withMutation(MutationRegistry.SUNDER),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 1, 0)
						.withMutation(MutationRegistry.FROSTBITE)
		);
		for (Blueprint page : pages) {
			String encoded = BlueprintCodec.encode(page);
			assertTrue(encoded.contains("\"schema\":1"), "blueprint schema must stay 1: " + encoded);
			Blueprint decoded = BlueprintCodec.decode(encoded);
			assertEquals(page.canonical(), decoded, encoded);
			assertEquals(encoded, BlueprintCodec.encode(decoded));
		}
	}

	@Test
	void newV014PagesAndMultipleModifiersRoundTripWithoutSchemaBump() {
		List<Blueprint> pages = List.of(
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER, List.of(), 1, 0),
				Blueprint.forged(WordRegistry.CONE, WordRegistry.RIME, List.of(), 2, 1),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE, List.of(), 0, 0)
						.withMutation(MutationRegistry.AFTERSHOCK),
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE, List.of(), 1, 2)
						.withMutation(MutationRegistry.CONCUSSION),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
						List.of(WordRegistry.DETONATE, WordRegistry.CHAIN), 0, 0),
				Blueprint.forged(WordRegistry.BEAM, WordRegistry.SHOCK,
						List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 1, 0)
		);
		for (Blueprint page : pages) {
			String encoded = BlueprintCodec.encode(page);
			assertTrue(encoded.contains("\"schema\":1"), "blueprint schema must stay 1: " + encoded);
			Blueprint decoded = BlueprintCodec.decode(encoded);
			assertEquals(page.canonical(), decoded, encoded);
			assertEquals(encoded, BlueprintCodec.encode(decoded));
		}
		assertEquals(List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), pages.get(4).canonical().modifiers());
	}

	@Test
	void sortsModifierIdsInCanonicalOutput() {
		Identifier zeta = Identifier.parse("voicesorcery:zeta");
		Identifier alpha = Identifier.parse("voicesorcery:alpha");
		Blueprint first = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(zeta, alpha), 0, 0);
		Blueprint second = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(alpha, zeta), 0, 0);
		assertEquals(BlueprintCodec.encode(first), BlueprintCodec.encode(second));
		assertEquals(List.of(alpha, zeta), first.canonical().modifiers());
		assertTrue(BlueprintCodec.encode(first).contains("\"modifiers\":[\"voicesorcery:alpha\",\"voicesorcery:zeta\"]"));
	}

	@Test
	void encodesMutationOnlyWhenPresent() {
		Blueprint base = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		Blueprint mutated = base.withMutation(MutationRegistry.CINDER);
		assertTrue(BlueprintCodec.encode(mutated).endsWith(",\"mutation\":\"voicesorcery:cinder\"}"));
		assertEquals(mutated, BlueprintCodec.decode(BlueprintCodec.encode(mutated)));
	}

	@Test
	void decodesCantripWithNullEffect() {
		String json = BlueprintCodec.encode(Blueprint.cantrip());
		assertTrue(json.contains("\"effect\":null"));
		Blueprint decoded = BlueprintCodec.decode(json);
		assertTrue(decoded.isCantrip());
		assertNull(decoded.effect());
	}

	@Test
	void roundTripsEffectlessBlinkWithNullEffect() {
		Blueprint effectlessBlink = Blueprint.forged(WordRegistry.BLINK, null, List.of(), 2, 0);
		String json = BlueprintCodec.encode(effectlessBlink);
		assertTrue(json.contains("\"effect\":null"));
		assertTrue(json.contains("\"form\":\"voicesorcery:blink\""));
		Blueprint decoded = BlueprintCodec.decode(json);
		assertEquals(effectlessBlink, decoded);
		assertNull(decoded.effect());
		assertTrue(decoded.isCantrip() == false);
		assertEquals(2, decoded.rangeLevel());
		assertEquals(json, BlueprintCodec.encode(decoded));
	}

	@Test
	void missingOptionalFieldsUseDefaults() {
		Blueprint decoded = BlueprintCodec.decode(
				"{\"schema\":1,\"form\":\"voicesorcery:flick\",\"effect\":\"voicesorcery:ember\"}");
		assertEquals(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER), decoded);
		assertEquals(List.of(), decoded.modifiers());
		assertNull(decoded.mutation());
	}

	@Test
	void rejectsMalformedBlueprints() {
		assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.decode("not json"));
		assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.decode("[]"));
		assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.decode("{\"form\":\"voicesorcery:flick\"}"));
		assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.decode("{\"schema\":1.5}"));
		assertThrows(IllegalArgumentException.class, () -> BlueprintCodec.decode("{\"schema\":1,\"form\":\"flick\"}"));
		assertThrows(IllegalArgumentException.class,
				() -> BlueprintCodec.decode("{\"schema\":1,\"form\":\"voicesorcery:flick\",\"modifiers\":\"split\"}"));
	}
}

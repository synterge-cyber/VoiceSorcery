package dev.voicesorcery.progression;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.word.WordRegistry;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MutationRegistryTest {
	@Test
	void definesTheTwelveFixedRankOneOptions() {
		assertEquals(14, MutationRegistry.all().size());
		assertEquals(1, MutationRegistry.get(MutationRegistry.CINDER).orElseThrow().defaultWeightDelta());
		assertEquals(2, MutationRegistry.get(MutationRegistry.FLARE).orElseThrow().defaultWeightDelta());
		assertEquals(1, MutationRegistry.get(MutationRegistry.GUST).orElseThrow().defaultWeightDelta());
		assertEquals(1, MutationRegistry.get(MutationRegistry.UPDRAFT).orElseThrow().defaultWeightDelta());
		assertEquals(1, MutationRegistry.get(MutationRegistry.DEEP_CHILL).orElseThrow().defaultWeightDelta());
		assertEquals(2, MutationRegistry.get(MutationRegistry.FROSTBITE).orElseThrow().defaultWeightDelta());
		assertEquals(1, MutationRegistry.get(MutationRegistry.SHOCK_CHAIN).orElseThrow().defaultWeightDelta());
		assertEquals(2, MutationRegistry.get(MutationRegistry.OVERLOAD).orElseThrow().defaultWeightDelta());
		assertEquals(2, MutationRegistry.get(MutationRegistry.DEEP_CUT).orElseThrow().defaultWeightDelta());
		assertEquals(1, MutationRegistry.get(MutationRegistry.SUNDER).orElseThrow().defaultWeightDelta());
		assertEquals(2, MutationRegistry.get(MutationRegistry.AFTERSHOCK).orElseThrow().defaultWeightDelta());
		assertEquals(1, MutationRegistry.get(MutationRegistry.CONCUSSION).orElseThrow().defaultWeightDelta());
		assertEquals(1, MutationRegistry.get(MutationRegistry.COLLAPSE).orElseThrow().defaultWeightDelta());
		assertEquals(2, MutationRegistry.get(MutationRegistry.CRUSH).orElseThrow().defaultWeightDelta());
	}

	@Test
	void twoOptionsAreFixedPerPrimaryEffect() {
		assertEquals(List.of(MutationRegistry.CINDER, MutationRegistry.FLARE), optionIds(WordRegistry.EMBER));
		assertEquals(List.of(MutationRegistry.GUST, MutationRegistry.UPDRAFT), optionIds(WordRegistry.GALE));
		assertEquals(List.of(MutationRegistry.DEEP_CHILL, MutationRegistry.FROSTBITE), optionIds(WordRegistry.RIME));
		assertEquals(List.of(MutationRegistry.SHOCK_CHAIN, MutationRegistry.OVERLOAD), optionIds(WordRegistry.SHOCK));
		assertEquals(List.of(MutationRegistry.DEEP_CUT, MutationRegistry.SUNDER), optionIds(WordRegistry.REND));
		assertEquals(List.of(MutationRegistry.AFTERSHOCK, MutationRegistry.CONCUSSION), optionIds(WordRegistry.QUAKE));
		assertEquals(List.of(MutationRegistry.COLLAPSE, MutationRegistry.CRUSH), optionIds(WordRegistry.VORTEX));
		assertEquals(List.of(), MutationRegistry.optionsFor(WordRegistry.FLICK));
		assertEquals(List.of(), MutationRegistry.optionsFor(null));
	}

	@Test
	void definitionsExposeStableIdsAndKeys() {
		assertEquals(VoiceSorcery.id("cinder"), MutationRegistry.CINDER);
		assertEquals("voicesorcery.mutation.cinder", MutationRegistry.get(MutationRegistry.CINDER).orElseThrow().translationKey());
		assertEquals("voicesorcery:deep_chill", MutationRegistry.DEEP_CHILL.toString());
		assertEquals("voicesorcery.mutation.shock_chain",
				MutationRegistry.get(MutationRegistry.SHOCK_CHAIN).orElseThrow().translationKey());
		assertEquals("voicesorcery:shock_chain", MutationRegistry.SHOCK_CHAIN.toString());
		assertEquals("voicesorcery:deep_cut", MutationRegistry.DEEP_CUT.toString());
		assertEquals("voicesorcery:aftershock", MutationRegistry.AFTERSHOCK.toString());
		assertEquals("voicesorcery:concussion", MutationRegistry.CONCUSSION.toString());
		assertEquals("voicesorcery.mutation.aftershock",
				MutationRegistry.get(MutationRegistry.AFTERSHOCK).orElseThrow().translationKey());
		assertEquals("voicesorcery.mutation.concussion",
				MutationRegistry.get(MutationRegistry.CONCUSSION).orElseThrow().translationKey());
	}

	private static List<net.minecraft.resources.Identifier> optionIds(net.minecraft.resources.Identifier effect) {
		return MutationRegistry.optionsFor(effect).stream().map(MutationRegistry.Definition::id).toList();
	}
}

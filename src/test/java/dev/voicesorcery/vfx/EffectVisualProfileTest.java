package dev.voicesorcery.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

import org.junit.jupiter.api.Test;

class EffectVisualProfileTest {
	@Test
	void everyRegistryEffectResolvesToItsOwnProfileWithDistinctPaletteAndMotif() {
		Set<Integer> palettes = new HashSet<>();
		Set<String> particlePairs = new HashSet<>();
		Set<EffectVisualProfile.EmblemMotif> motifs = new HashSet<>();
		Set<EffectVisualProfile.StreakStyle> streaks = new HashSet<>();
		assertEquals(7, WordRegistry.effects().size());
		for (EffectWord word : WordRegistry.effects()) {
			EffectVisualProfile profile = EffectVisualProfiles.resolve(word.id());
			assertFalse(EffectVisualProfiles.isFallback(profile), "missing profile for " + word.id());
			assertEquals(word.id().getPath(), profile.id());
			assertNotEquals(profile.primaryColor(), profile.brightCoreColor());
			assertTrue(profile.primaryParticle() != null && profile.secondaryParticle() != null);
			assertTrue(profile.motion() != null && profile.motif() != null && profile.streakStyle() != null
					&& profile.impactSound() != null);
			assertTrue(palettes.add((profile.primaryColor() << 8) ^ profile.brightCoreColor()),
					"duplicate palette for " + word.id());
			assertTrue(particlePairs.add(profile.primaryParticle() + "/" + profile.secondaryParticle()),
					"duplicate accent particle pair for " + word.id());
			assertTrue(motifs.add(profile.motif()), "duplicate motif for " + word.id());
			assertTrue(streaks.add(profile.streakStyle()), "duplicate streak style for " + word.id());
		}
		assertEquals(WordRegistry.effects().size(), EffectVisualProfiles.all().size());
	}

	@Test
	void unknownAndMissingEffectsFallBackToArcaneSafely() {
		assertSame(EffectVisualProfiles.FALLBACK, EffectVisualProfiles.resolve((Identifier) null));
		assertSame(EffectVisualProfiles.FALLBACK, EffectVisualProfiles.resolvePath(null));
		assertSame(EffectVisualProfiles.FALLBACK, EffectVisualProfiles.resolvePath(""));
		assertSame(EffectVisualProfiles.FALLBACK,
				EffectVisualProfiles.resolve(VoiceId.of("not_a_real_effect")));
		assertSame(EffectVisualProfiles.FALLBACK,
				EffectVisualProfiles.resolvePath("voicesorcery:future_effect"));
		assertEquals("arcane", EffectVisualProfiles.resolvePath("future_effect").id());
		assertTrue(EffectVisualProfiles.isFallback(EffectVisualProfiles.resolvePath("unknown")));
		assertTrue(EffectVisualProfiles.FALLBACK.withMutationAccent(0x112233).hasMutationAccent());
	}

	@Test
	void namespacedAndCaseVariantPathsResolveToTheSameProfile() {
		EffectVisualProfile direct = EffectVisualProfiles.resolvePath("ember");
		assertEquals(direct, EffectVisualProfiles.resolvePath("voicesorcery:ember"));
		assertEquals(direct, EffectVisualProfiles.resolvePath("  EMBER  "));
	}

	@Test
	void mutationAccentIsOptionalAndUnknownMutationsAreIgnored() {
		EffectVisualProfile plain = EffectVisualProfiles.resolve(
				WordRegistry.EMBER, null);
		assertFalse(plain.hasMutationAccent());
		assertNull(EffectVisualProfiles.mutationAccent("not_a_mutation"));
		EffectVisualProfile cinder = EffectVisualProfiles.resolve(WordRegistry.EMBER, MutationRegistry.CINDER);
		assertTrue(cinder.hasMutationAccent());
		assertEquals(EffectVisualProfiles.mutationAccent("cinder"), cinder.mutationAccentColor());
		assertEquals(plain.primaryColor(), cinder.primaryColor());
		assertEquals(plain.brightCoreColor(), cinder.brightCoreColor());
		assertEquals(plain.motif(), cinder.motif());
		EffectVisualProfile unknown = EffectVisualProfiles.resolve(WordRegistry.EMBER, VoiceId.of("mystery"));
		assertEquals(plain, unknown);
		assertTrue(EffectVisualProfiles.resolve(WordRegistry.RIME, MutationRegistry.DEEP_CHILL)
				.hasMutationAccent());
		assertTrue(EffectVisualProfiles.resolve(WordRegistry.VORTEX, MutationRegistry.COLLAPSE)
				.hasMutationAccent());
	}

	private static final class VoiceId {
		static Identifier of(String path) {
			return Identifier.fromNamespaceAndPath("voicesorcery_test", path);
		}
	}
}

package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Rank 1 mutation definitions (Appendix section 6.7). Phase 2 only defines the
 * catalogue: offering choices per page and applying a selection belongs to
 * Phase 4. The two options are fixed per primary Effect, not random.
 */
public final class MutationRegistry {
	public static final Identifier CINDER = VoiceSorcery.id("cinder");
	public static final Identifier FLARE = VoiceSorcery.id("flare");
	public static final Identifier GUST = VoiceSorcery.id("gust");
	public static final Identifier UPDRAFT = VoiceSorcery.id("updraft");
	public static final Identifier DEEP_CHILL = VoiceSorcery.id("deep_chill");
	public static final Identifier FROSTBITE = VoiceSorcery.id("frostbite");
	public static final Identifier SHOCK_CHAIN = VoiceSorcery.id("shock_chain");
	public static final Identifier OVERLOAD = VoiceSorcery.id("overload");
	public static final Identifier DEEP_CUT = VoiceSorcery.id("deep_cut");
	public static final Identifier SUNDER = VoiceSorcery.id("sunder");
	public static final Identifier AFTERSHOCK = VoiceSorcery.id("aftershock");
	public static final Identifier CONCUSSION = VoiceSorcery.id("concussion");
	public static final Identifier COLLAPSE = VoiceSorcery.id("collapse");
	public static final Identifier CRUSH = VoiceSorcery.id("crush");

	public record Definition(Identifier id, Identifier primaryEffect, int defaultWeightDelta) {
		public Definition {
			Objects.requireNonNull(id, "mutation id");
			Objects.requireNonNull(primaryEffect, "primaryEffect");
			if (defaultWeightDelta <= 0) {
				throw new IllegalArgumentException("Mutation weight delta must be positive: " + id);
			}
		}

		public String translationKey() {
			return "voicesorcery.mutation." + id.getPath();
		}
	}

	private static final List<Definition> ALL = List.of(
			new Definition(CINDER, WordRegistry.EMBER, 1),
			new Definition(FLARE, WordRegistry.EMBER, 2),
			new Definition(GUST, WordRegistry.GALE, 1),
			new Definition(UPDRAFT, WordRegistry.GALE, 1),
			new Definition(DEEP_CHILL, WordRegistry.RIME, 1),
			new Definition(FROSTBITE, WordRegistry.RIME, 2),
			new Definition(SHOCK_CHAIN, WordRegistry.SHOCK, 1),
			new Definition(OVERLOAD, WordRegistry.SHOCK, 2),
			new Definition(DEEP_CUT, WordRegistry.REND, 2),
			new Definition(SUNDER, WordRegistry.REND, 1),
			new Definition(AFTERSHOCK, WordRegistry.QUAKE, 2),
			new Definition(CONCUSSION, WordRegistry.QUAKE, 1),
			new Definition(COLLAPSE, WordRegistry.VORTEX, 1),
			new Definition(CRUSH, WordRegistry.VORTEX, 2)
	);

	private static final Map<Identifier, Definition> BY_ID;
	private static final Map<Identifier, List<Definition>> BY_EFFECT;

	static {
		Map<Identifier, Definition> byId = new LinkedHashMap<>();
		Map<Identifier, List<Definition>> byEffect = new LinkedHashMap<>();
		for (Definition definition : ALL) {
			if (byId.put(definition.id(), definition) != null) {
				throw new IllegalStateException("Duplicate mutation id: " + definition.id());
			}
			byEffect.computeIfAbsent(definition.primaryEffect(), ignored -> new ArrayList<>()).add(definition);
		}
		BY_ID = Collections.unmodifiableMap(byId);
		Map<Identifier, List<Definition>> immutableByEffect = new LinkedHashMap<>();
		byEffect.forEach((effect, options) -> immutableByEffect.put(effect, List.copyOf(options)));
		BY_EFFECT = Collections.unmodifiableMap(immutableByEffect);
	}

	private MutationRegistry() {
	}

	public static List<Definition> all() {
		return ALL;
	}

	public static Optional<Definition> get(Identifier id) {
		return Optional.ofNullable(id == null ? null : BY_ID.get(id));
	}

	public static boolean isKnown(Identifier id) {
		return id != null && BY_ID.containsKey(id);
	}

	/** Fixed pair of options for a primary Effect, empty for non-effects. */
	public static List<Definition> optionsFor(Identifier primaryEffect) {
		return primaryEffect == null ? List.of() : BY_EFFECT.getOrDefault(primaryEffect, List.of());
	}
}

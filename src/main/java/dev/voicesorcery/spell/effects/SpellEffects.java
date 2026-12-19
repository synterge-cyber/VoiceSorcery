package dev.voicesorcery.spell.effects;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/** Fixed Effect Word lookup. */
public final class SpellEffects {
	private static final Map<Identifier, SpellEffect> EFFECTS = new LinkedHashMap<>();

	static {
		EFFECTS.put(WordRegistry.EMBER, new EmberEffect());
		EFFECTS.put(WordRegistry.GALE, new GaleEffect());
		EFFECTS.put(WordRegistry.RIME, new RimeEffect());
		EFFECTS.put(WordRegistry.SHOCK, new ShockEffect());
		EFFECTS.put(WordRegistry.REND, new RendEffect());
		EFFECTS.put(WordRegistry.QUAKE, new QuakeEffect());
		EFFECTS.put(WordRegistry.VORTEX, new VortexEffect());
	}

	private SpellEffects() {
	}

	public static Optional<SpellEffect> get(Identifier effectId) {
		return Optional.ofNullable(effectId == null ? null : EFFECTS.get(effectId));
	}
}

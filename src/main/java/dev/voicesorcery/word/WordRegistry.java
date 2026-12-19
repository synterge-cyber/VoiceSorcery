package dev.voicesorcery.word;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.resources.Identifier;

/** Code-registered catalogue of the fifteen v0.1.4 Words. */
public final class WordRegistry {
	public static final Identifier FLICK = VoiceSorcery.id("flick");
	public static final Identifier WARD = VoiceSorcery.id("ward");
	public static final Identifier BLINK = VoiceSorcery.id("blink");
	public static final Identifier BEAM = VoiceSorcery.id("beam");
	public static final Identifier CONE = VoiceSorcery.id("cone");
	public static final Identifier EMBER = VoiceSorcery.id("ember");
	public static final Identifier GALE = VoiceSorcery.id("gale");
	public static final Identifier RIME = VoiceSorcery.id("rime");
	public static final Identifier SHOCK = VoiceSorcery.id("shock");
	public static final Identifier REND = VoiceSorcery.id("rend");
	public static final Identifier QUAKE = VoiceSorcery.id("quake");
	public static final Identifier SPLIT = VoiceSorcery.id("split");
	public static final Identifier CHAIN = VoiceSorcery.id("chain");
	public static final Identifier PIERCE = VoiceSorcery.id("pierce");
	public static final Identifier DETONATE = VoiceSorcery.id("detonate");
	public static final Identifier AURA = VoiceSorcery.id("aura");
	public static final Identifier ZONE = VoiceSorcery.id("zone");
	public static final Identifier SIGIL = VoiceSorcery.id("sigil");
	public static final Identifier SKYFALL = VoiceSorcery.id("skyfall");
	public static final Identifier VORTEX = VoiceSorcery.id("vortex");

	public static final FormWord FLICK_WORD = new FormWord(
			FLICK, 1, Word.Source.STARTER, true, true, false, true,
			Set.of(SPLIT, PIERCE, CHAIN, DETONATE));
	public static final FormWord WARD_WORD = new FormWord(
			WARD, 2, Word.Source.STARTER, false, true, false, false,
			Set.of(CHAIN, DETONATE));
	public static final FormWord BLINK_WORD = new FormWord(
			BLINK, 3, Word.Source.RESEARCH, true, true, true, false,
			Set.of(CHAIN, DETONATE));
	public static final FormWord BEAM_WORD = new FormWord(
			BEAM, 3, Word.Source.RESEARCH, true, true, false, false,
			Set.of(PIERCE, CHAIN, DETONATE));
	public static final FormWord CONE_WORD = new FormWord(
			CONE, 2, Word.Source.RESEARCH, true, true, false, false,
			Set.of(CHAIN));
	public static final EffectWord EMBER_WORD = new EffectWord(EMBER, 2, Word.Source.STARTER);
	public static final EffectWord GALE_WORD = new EffectWord(GALE, 2, Word.Source.STARTER);
	public static final EffectWord RIME_WORD = new EffectWord(RIME, 2, Word.Source.RESEARCH);
	public static final EffectWord SHOCK_WORD = new EffectWord(SHOCK, 3, Word.Source.RESEARCH);
	public static final EffectWord REND_WORD = new EffectWord(REND, 2, Word.Source.RESEARCH);
	public static final EffectWord QUAKE_WORD = new EffectWord(QUAKE, 3, Word.Source.RESEARCH);
	public static final ModifierWord SPLIT_WORD = new ModifierWord(SPLIT, 2, Word.Source.RESEARCH);
	public static final ModifierWord CHAIN_WORD = new ModifierWord(CHAIN, 3, Word.Source.RESEARCH);
	public static final ModifierWord PIERCE_WORD = new ModifierWord(PIERCE, 2, Word.Source.RESEARCH);
	public static final ModifierWord DETONATE_WORD = new ModifierWord(DETONATE, 2, Word.Source.RESEARCH);
	public static final FormWord AURA_WORD = new FormWord(
			AURA, 3, Word.Source.RESEARCH, false, true, false, false,
			Set.of(CHAIN, DETONATE));
	public static final FormWord ZONE_WORD = new FormWord(
			ZONE, 3, Word.Source.RESEARCH, true, true, false, false,
			Set.of(CHAIN, DETONATE));
	public static final FormWord SIGIL_WORD = new FormWord(
			SIGIL, 3, Word.Source.RESEARCH, true, true, false, false,
			Set.of(CHAIN, DETONATE));
	public static final FormWord SKYFALL_WORD = new FormWord(
			SKYFALL, 3, Word.Source.RESEARCH, true, true, false, false,
			Set.of(CHAIN, DETONATE));
	public static final EffectWord VORTEX_WORD = new EffectWord(VORTEX, 3, Word.Source.RESEARCH);

	private static final List<Word> ALL;
	private static final Map<Identifier, Word> BY_ID;
	private static final List<FormWord> FORMS;
	private static final List<EffectWord> EFFECTS;
	private static final List<ModifierWord> MODIFIERS;

	static {
		List<Word> all = List.of(
				FLICK_WORD, WARD_WORD, BLINK_WORD, BEAM_WORD, CONE_WORD,
				EMBER_WORD, GALE_WORD, RIME_WORD, SHOCK_WORD, REND_WORD, QUAKE_WORD,
				SPLIT_WORD, CHAIN_WORD, PIERCE_WORD, DETONATE_WORD,
				AURA_WORD, ZONE_WORD, SIGIL_WORD, SKYFALL_WORD, VORTEX_WORD
		);
		Map<Identifier, Word> byId = new LinkedHashMap<>();
		List<FormWord> forms = new ArrayList<>();
		List<EffectWord> effects = new ArrayList<>();
		List<ModifierWord> modifiers = new ArrayList<>();
		for (Word word : all) {
			if (byId.put(word.id(), word) != null) {
				throw new IllegalStateException("Duplicate Word id: " + word.id());
			}
			if (word instanceof FormWord form) {
				forms.add(form);
			} else if (word instanceof EffectWord effect) {
				effects.add(effect);
			} else if (word instanceof ModifierWord modifier) {
				modifiers.add(modifier);
			}
		}
		ALL = List.copyOf(all);
		BY_ID = Collections.unmodifiableMap(byId);
		FORMS = List.copyOf(forms);
		EFFECTS = List.copyOf(effects);
		MODIFIERS = List.copyOf(modifiers);
	}

	private WordRegistry() {
	}

	public static List<Word> all() {
		return ALL;
	}

	public static List<FormWord> forms() {
		return FORMS;
	}

	public static List<EffectWord> effects() {
		return EFFECTS;
	}

	public static List<ModifierWord> modifiers() {
		return MODIFIERS;
	}

	public static Optional<Word> get(Identifier id) {
		return Optional.ofNullable(id == null ? null : BY_ID.get(id));
	}

	public static boolean isKnown(Identifier id) {
		return id != null && BY_ID.containsKey(id);
	}

	public static Optional<FormWord> form(Identifier id) {
		return get(id).filter(FormWord.class::isInstance).map(FormWord.class::cast);
	}

	public static Optional<EffectWord> effect(Identifier id) {
		return get(id).filter(EffectWord.class::isInstance).map(EffectWord.class::cast);
	}

	public static Optional<ModifierWord> modifier(Identifier id) {
		return get(id).filter(ModifierWord.class::isInstance).map(ModifierWord.class::cast);
	}

	/** Forms whose metadata declares the given Modifier compatible, in registry order. */
	public static Set<Identifier> formsSupporting(Identifier modifierId) {
		if (modifierId == null) {
			return Set.of();
		}
		Set<Identifier> result = new LinkedHashSet<>();
		for (FormWord form : FORMS) {
			if (form.supportsModifier(modifierId)) {
				result.add(form.id());
			}
		}
		return Collections.unmodifiableSet(result);
	}

	/** Every catalogue id; useful for contexts that skip ownership checks. */
	public static Set<Identifier> allIds() {
		return BY_ID.keySet();
	}
}

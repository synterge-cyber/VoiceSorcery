package dev.voicesorcery.word;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.resources.Identifier;

/** Code-registered catalogue of the nine v0.1.3 Words. */
public final class WordRegistry {
	public static final Identifier FLICK = VoiceSorcery.id("flick");
	public static final Identifier WARD = VoiceSorcery.id("ward");
	public static final Identifier BLINK = VoiceSorcery.id("blink");
	public static final Identifier EMBER = VoiceSorcery.id("ember");
	public static final Identifier GALE = VoiceSorcery.id("gale");
	public static final Identifier RIME = VoiceSorcery.id("rime");
	public static final Identifier SHOCK = VoiceSorcery.id("shock");
	public static final Identifier REND = VoiceSorcery.id("rend");
	public static final Identifier SPLIT = VoiceSorcery.id("split");

	public static final FormWord FLICK_WORD = new FormWord(FLICK, 1, Word.Source.STARTER, true, true, false);
	public static final FormWord WARD_WORD = new FormWord(WARD, 2, Word.Source.STARTER, false, true, false);
	public static final FormWord BLINK_WORD = new FormWord(BLINK, 3, Word.Source.RESEARCH, true, true, true);
	public static final EffectWord EMBER_WORD = new EffectWord(EMBER, 2, Word.Source.STARTER);
	public static final EffectWord GALE_WORD = new EffectWord(GALE, 2, Word.Source.STARTER);
	public static final EffectWord RIME_WORD = new EffectWord(RIME, 2, Word.Source.RESEARCH);
	public static final EffectWord SHOCK_WORD = new EffectWord(SHOCK, 3, Word.Source.RESEARCH);
	public static final EffectWord REND_WORD = new EffectWord(REND, 2, Word.Source.RESEARCH);
	public static final ModifierWord SPLIT_WORD = new ModifierWord(SPLIT, 2, Word.Source.RESEARCH, Set.of(FLICK));

	private static final List<Word> ALL;
	private static final Map<Identifier, Word> BY_ID;
	private static final List<FormWord> FORMS;
	private static final List<EffectWord> EFFECTS;
	private static final List<ModifierWord> MODIFIERS;

	static {
		List<Word> all = List.of(
				FLICK_WORD, WARD_WORD, BLINK_WORD,
				EMBER_WORD, GALE_WORD, RIME_WORD, SHOCK_WORD, REND_WORD,
				SPLIT_WORD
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

	/** Every catalogue id; useful for contexts that skip ownership checks. */
	public static Set<Identifier> allIds() {
		return BY_ID.keySet();
	}
}

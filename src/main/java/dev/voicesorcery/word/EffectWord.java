package dev.voicesorcery.word;

import java.util.Objects;

import net.minecraft.resources.Identifier;

/** An Effect Word applied by the spell's Form when its hook resolves. */
public record EffectWord(
		Identifier id,
		int defaultWeight,
		Source source
) implements Word {
	public EffectWord {
		Word.requireValidDefinition(id, defaultWeight);
		Objects.requireNonNull(source, "source");
	}

	@Override
	public WordCategory category() {
		return WordCategory.EFFECT;
	}
}

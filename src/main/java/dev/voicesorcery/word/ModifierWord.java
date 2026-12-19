package dev.voicesorcery.word;

import java.util.Objects;

import net.minecraft.resources.Identifier;

/**
 * A Modifier Word attached to a Form. Compatibility is declared by each
 * {@link FormWord}'s {@code compatibleModifiers} metadata; incompatible
 * attachments are validation errors, never silently dropped.
 */
public record ModifierWord(
		Identifier id,
		int defaultWeight,
		Source source
) implements Word {
	public ModifierWord {
		Word.requireValidDefinition(id, defaultWeight);
		Objects.requireNonNull(source, "source");
	}

	@Override
	public WordCategory category() {
		return WordCategory.MODIFIER;
	}
}

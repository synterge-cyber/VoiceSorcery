package dev.voicesorcery.word;

import java.util.Objects;
import java.util.Set;

import net.minecraft.resources.Identifier;

/**
 * A Modifier Word attached to a Form. Each modifier declares the Forms it is
 * compatible with; incompatible attachments are validation errors, never
 * silently dropped.
 */
public record ModifierWord(
		Identifier id,
		int defaultWeight,
		Source source,
		Set<Identifier> allowedForms
) implements Word {
	public ModifierWord {
		Word.requireValidDefinition(id, defaultWeight);
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(allowedForms, "allowedForms");
		if (allowedForms.isEmpty()) {
			throw new IllegalArgumentException("Modifier must allow at least one Form: " + id);
		}
		allowedForms = Set.copyOf(allowedForms);
	}

	@Override
	public WordCategory category() {
		return WordCategory.MODIFIER;
	}

	public boolean supportsForm(Identifier formId) {
		return formId != null && allowedForms.contains(formId);
	}
}

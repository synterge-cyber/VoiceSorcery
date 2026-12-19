package dev.voicesorcery.word;

import java.util.Objects;
import java.util.Set;

import net.minecraft.resources.Identifier;

/**
 * A Form Word. Forms decide which dials are enabled, whether an Effect Word is
 * optional, whether they deliver Effects through a projectile entity, which
 * Modifier Words are compatible, and supply the base cooldown in the cost
 * formula.
 */
public record FormWord(
		Identifier id,
		int defaultWeight,
		Source source,
		boolean rangeSupported,
		boolean sizeSupported,
		boolean effectOptional,
		boolean projectileProducing,
		Set<Identifier> compatibleModifiers
) implements Word {
	public static final int DEFAULT_RANGE_LEVEL = 0;
	public static final int DEFAULT_SIZE_LEVEL = 0;

	public FormWord {
		Word.requireValidDefinition(id, defaultWeight);
		Objects.requireNonNull(source, "source");
		compatibleModifiers = compatibleModifiers == null ? Set.of() : Set.copyOf(compatibleModifiers);
	}

	@Override
	public WordCategory category() {
		return WordCategory.FORM;
	}

	public boolean supportsRange() {
		return rangeSupported;
	}

	public boolean supportsSize() {
		return sizeSupported;
	}

	/** Whether a forged blueprint may omit an Effect Word for this Form. */
	public boolean supportsEffectless() {
		return effectOptional;
	}

	/** Whether this Form delivers Effects through a projectile entity. */
	public boolean isProjectileProducing() {
		return projectileProducing;
	}

	/** Single source of truth for whether a Modifier may attach to this Form. */
	public boolean supportsModifier(Identifier modifierId) {
		return modifierId != null && compatibleModifiers.contains(modifierId);
	}

	public int defaultRangeLevel() {
		return DEFAULT_RANGE_LEVEL;
	}

	public int defaultSizeLevel() {
		return DEFAULT_SIZE_LEVEL;
	}
}

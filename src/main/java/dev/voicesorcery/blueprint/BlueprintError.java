package dev.voicesorcery.blueprint;

/** Specific, translatable validation error codes for blueprint draft previews. */
public enum BlueprintError {
	UNSUPPORTED_SCHEMA,
	MISSING_FORM,
	UNKNOWN_FORM,
	WRONG_CATEGORY_FORM,
	MISSING_EFFECT,
	UNKNOWN_EFFECT,
	WRONG_CATEGORY_EFFECT,
	UNKNOWN_MODIFIER,
	WRONG_CATEGORY_MODIFIER,
	DUPLICATE_MODIFIER,
	INCOMPATIBLE_MODIFIER,
	MODIFIER_LIMIT_EXCEEDED,
	MODIFIER_CONFLICT,
	RANGE_OUT_OF_BOUNDS,
	SIZE_OUT_OF_BOUNDS,
	RANGE_DISABLED,
	SIZE_DISABLED,
	WORD_NOT_KNOWN,
	WEIGHT_CAP_EXCEEDED,
	UNKNOWN_MUTATION,
	MUTATION_INCOMPATIBLE,
	INVALID_CANTRIP_FORM,
	INVALID_CANTRIP_EFFECT,
	INVALID_CANTRIP_MODIFIER,
	INVALID_CANTRIP_RANGE,
	INVALID_CANTRIP_SIZE,
	INVALID_CANTRIP_MUTATION;

	private final String code = name().toLowerCase(java.util.Locale.ROOT);

	public String code() {
		return code;
	}

	public String translationKey() {
		return "voicesorcery.blueprint.error." + code;
	}
}

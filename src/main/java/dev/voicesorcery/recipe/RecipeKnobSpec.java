package dev.voicesorcery.recipe;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jetbrains.annotations.Nullable;

/**
 * Pure metadata for one Guided Forge recipe knob. Knobs are authoring-time
 * controls only: they map to real schema-2 builder parameters or word slots
 * and are never consulted by validation, compilation, runtime, costs,
 * signatures, or persisted page storage.
 */
public final class RecipeKnobSpec {
	public enum Type {
		CHOICE,
		INTEGER,
		NUMBER,
		BOOLEAN,
		WORD_SLOT,
		MUTATION_SLOT
	}

	/** One static or word-slot choice with localization keys for plain UI names. */
	public record Choice(String id, String labelKey, String descriptionKey) {
		public Choice {
			id = id == null ? "" : id;
			labelKey = labelKey == null ? "" : labelKey;
			descriptionKey = descriptionKey == null ? "" : descriptionKey;
		}
	}

	/**
	 * Conditional visibility constraint. A conditional knob only applies while
	 * another knob has one of the listed primitive values.
	 */
	public record Condition(String knobId, List<String> allowedValues) {
		public Condition {
			allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
		}

		public static Condition always() {
			return new Condition("", List.of());
		}

		public static Condition when(String knobId, String... values) {
			Objects.requireNonNull(knobId, "knobId");
			return new Condition(knobId, values == null ? List.of() : List.of(values));
		}

		public boolean isAlways() {
			return knobId == null || knobId.isBlank() || allowedValues.isEmpty();
		}

		public boolean matches(Map<String, Object> values) {
			if (isAlways()) {
				return true;
			}
			Object raw = values == null ? null : values.get(knobId);
			String current = stringify(raw);
			for (String allowed : allowedValues) {
				if (current.equalsIgnoreCase(stringify(allowed))) {
					return true;
				}
			}
			return false;
		}
	}

	private final String id;
	private final String labelKey;
	private final String descriptionKey;
	private final String groupKey;
	private final Type type;
	private final Object defaultValue;
	private final double min;
	private final double max;
	private final double step;
	private final String unitKey;
	private final List<Choice> choices;
	private final Condition condition;

	public RecipeKnobSpec(
			String id,
			String labelKey,
			String descriptionKey,
			String groupKey,
			Type type,
			Object defaultValue,
			double min,
			double max,
			double step,
			String unitKey,
			List<Choice> choices,
			@Nullable Condition condition
	) {
		this.id = Objects.requireNonNull(id, "id").trim();
		if (this.id.isEmpty()) {
			throw new IllegalArgumentException("Knob id must not be blank");
		}
		this.labelKey = Objects.requireNonNull(labelKey, "labelKey");
		this.descriptionKey = Objects.requireNonNull(descriptionKey, "descriptionKey");
		this.groupKey = groupKey == null ? "" : groupKey;
		this.type = Objects.requireNonNull(type, "type");
		this.defaultValue = Objects.requireNonNull(defaultValue, "defaultValue");
		this.min = min;
		this.max = max;
		this.step = step;
		this.unitKey = unitKey == null ? "" : unitKey;
		this.choices = choices == null ? List.of() : List.copyOf(choices);
		this.condition = condition == null ? Condition.always() : condition;
		if (type == Type.INTEGER && !(this.defaultValue instanceof Integer)) {
			throw new IllegalArgumentException("Integer knob default must be Integer: " + this.id);
		}
		if (type == Type.NUMBER && !(this.defaultValue instanceof Number)) {
			throw new IllegalArgumentException("Number knob default must be numeric: " + this.id);
		}
		if (type == Type.BOOLEAN && !(this.defaultValue instanceof Boolean)) {
			throw new IllegalArgumentException("Boolean knob default must be Boolean: " + this.id);
		}
		if ((type == Type.CHOICE || type == Type.WORD_SLOT || type == Type.MUTATION_SLOT)
				&& !(this.defaultValue instanceof String)) {
			throw new IllegalArgumentException("Choice/word knob default must be String: " + this.id);
		}
		if (type == Type.INTEGER || type == Type.NUMBER) {
			double value = ((Number) this.defaultValue).doubleValue();
			if (!Double.isFinite(value) || value < min || value > max) {
				throw new IllegalArgumentException("Default outside bounds for knob: " + this.id);
			}
			if (!(step > 0.0) || !Double.isFinite(step)) {
				throw new IllegalArgumentException("Step must be positive for knob: " + this.id);
			}
		}
		if (type == Type.CHOICE && !this.choices.isEmpty()) {
			String defaultValueString = String.valueOf(this.defaultValue);
			boolean found = this.choices.stream().anyMatch(choice -> choice.id().equals(defaultValueString));
			if (!found) {
				throw new IllegalArgumentException("Default not in choices for knob: " + this.id);
			}
		}
	}

	public String id() {
		return id;
	}

	public String labelKey() {
		return labelKey;
	}

	public String descriptionKey() {
		return descriptionKey;
	}

	public String groupKey() {
		return groupKey;
	}

	public Type type() {
		return type;
	}

	public Object defaultValue() {
		return defaultValue;
	}

	public String defaultString() {
		return String.valueOf(defaultValue);
	}

	public int defaultInteger() {
		return ((Number) defaultValue).intValue();
	}

	public double defaultNumber() {
		return ((Number) defaultValue).doubleValue();
	}

	public boolean defaultBoolean() {
		return Boolean.TRUE.equals(defaultValue);
	}

	public double min() {
		return min;
	}

	public double max() {
		return max;
	}

	public double step() {
		return step;
	}

	public String unitKey() {
		return unitKey;
	}

	/** Alias used by display code: localization key for the unit suffix, or empty. */
	public String unitSuffix() {
		return unitKey;
	}

	public String unit() {
		return unitKey;
	}

	public boolean hasUnit() {
		return !unitKey.isBlank();
	}

	public List<Choice> choices() {
		return choices;
	}

	public Condition condition() {
		return condition;
	}

	public boolean isConditional() {
		return !condition.isAlways();
	}

	public boolean isChoice() {
		return type == Type.CHOICE || type == Type.WORD_SLOT || type == Type.MUTATION_SLOT;
	}

	public boolean isNumeric() {
		return type == Type.INTEGER || type == Type.NUMBER;
	}

	public boolean isWordSlot() {
		return type == Type.WORD_SLOT;
	}

	public boolean isMutationSlot() {
		return type == Type.MUTATION_SLOT;
	}

	public boolean isVisible(SpellRecipeSelection selection) {
		return !isConditional() || condition.matches(selection == null ? Map.of() : selection.knobs());
	}

	public boolean isVisible(Map<String, Object> values) {
		return !isConditional() || condition.matches(values == null ? Map.of() : values);
	}

	public static String stringify(Object value) {
		if (value instanceof Boolean bool) {
			return bool ? "true" : "false";
		}
		if (value instanceof Number number) {
			double raw = number.doubleValue();
			if (Double.isFinite(raw) && raw == Math.rint(raw)) {
				return String.valueOf((long) raw);
			}
			return String.valueOf(raw);
		}
		return value == null ? "" : String.valueOf(value).trim().toLowerCase(Locale.ROOT);
	}
}

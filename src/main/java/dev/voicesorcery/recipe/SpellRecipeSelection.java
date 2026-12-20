package dev.voicesorcery.recipe;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure, client-safe recipe selection: stable recipe id plus typed primitive
 * knob values (String/ID strings, Integer, Double, Boolean only). No client
 * objects, no Java serialization, and no hidden graph or name/signature data.
 */
public final class SpellRecipeSelection {
	public static final String EFFECT_KNOB = "effect";
	public static final String MUTATION_KNOB = "mutation";

	private final String recipeId;
	private final Map<String, Object> knobs;

	public SpellRecipeSelection(String recipeId, @Nullable Map<String, ?> values) {
		this.recipeId = recipeId == null ? "" : recipeId.trim();
		LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
		if (values != null) {
			for (Map.Entry<String, ?> entry : values.entrySet()) {
				String key = entry.getKey() == null ? "" : entry.getKey().trim();
				if (key.isEmpty()) {
					continue;
				}
				Object normalized = normalizePrimitive(entry.getValue());
				if (normalized != null) {
					copy.put(key, normalized);
				}
			}
		}
		this.knobs = Collections.unmodifiableMap(copy);
	}

	public static SpellRecipeSelection empty(String recipeId) {
		return new SpellRecipeSelection(recipeId, Map.of());
	}

	public static SpellRecipeSelection of(String recipeId) {
		return SpellRecipeCatalog.defaultSelection(recipeId);
	}

	public static SpellRecipeSelection defaults(String recipeId) {
		return SpellRecipeCatalog.defaultSelection(recipeId);
	}

	private static @Nullable Object normalizePrimitive(@Nullable Object raw) {
		if (raw == null) {
			return null;
		}
		if (raw instanceof String || raw instanceof Boolean) {
			return raw;
		}
		if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer) {
			return ((Number) raw).intValue();
		}
		if (raw instanceof Long longValue) {
			if (longValue >= Integer.MIN_VALUE && longValue <= Integer.MAX_VALUE) {
				return longValue.intValue();
			}
			return longValue.doubleValue();
		}
		if (raw instanceof Float || raw instanceof Double) {
			return ((Number) raw).doubleValue();
		}
		if (raw instanceof Identifier identifier) {
			return identifier.toString();
		}
		if (raw instanceof Enum<?> enumValue) {
			return enumValue.name();
		}
		throw new IllegalArgumentException("Unsupported recipe knob value type: " + raw.getClass().getName());
	}

	public String recipeId() {
		return recipeId;
	}

	public Map<String, Object> knobs() {
		return knobs;
	}

	public Map<String, Object> knobValues() {
		return knobs;
	}

	public boolean has(String knobId) {
		return knobId != null && knobs.containsKey(knobId);
	}

	public @Nullable Object value(String knobId) {
		return knobId == null ? null : knobs.get(knobId);
	}

	public String string(String knobId, String fallback) {
		Object raw = value(knobId);
		if (raw == null) {
			return fallback;
		}
		if (raw instanceof Identifier identifier) {
			return identifier.toString();
		}
		return String.valueOf(raw);
	}

	public int integer(String knobId, int fallback) {
		Object raw = value(knobId);
		if (raw instanceof Number number) {
			return number.intValue();
		}
		if (raw instanceof String text) {
			try {
				return Integer.parseInt(text.trim());
			} catch (NumberFormatException ignored) {
				return fallback;
			}
		}
		return fallback;
	}

	public double number(String knobId, double fallback) {
		Object raw = value(knobId);
		if (raw instanceof Number number) {
			return number.doubleValue();
		}
		if (raw instanceof String text) {
			try {
				return Double.parseDouble(text.trim());
			} catch (NumberFormatException ignored) {
				return fallback;
			}
		}
		return fallback;
	}

	public boolean bool(String knobId, boolean fallback) {
		Object raw = value(knobId);
		if (raw instanceof Boolean bool) {
			return bool;
		}
		if (raw instanceof String text) {
			if ("true".equalsIgnoreCase(text.trim())) {
				return true;
			}
			if ("false".equalsIgnoreCase(text.trim())) {
				return false;
			}
		}
		return fallback;
	}

	public @Nullable Identifier identifier(String knobId) {
		String raw = string(knobId, "");
		if (raw.isBlank()) {
			return null;
		}
		try {
			return Identifier.parse(raw.trim());
		} catch (RuntimeException exception) {
			return null;
		}
	}

	public @Nullable Identifier effect() {
		return identifier(EFFECT_KNOB);
	}

	public @Nullable Identifier mutation() {
		return identifier(MUTATION_KNOB);
	}

	public String mutationId() {
		Identifier mutation = mutation();
		return mutation == null ? "" : mutation.toString();
	}

	public SpellRecipeSelection withKnob(String knobId, @Nullable Object value) {
		return with(knobId, value);
	}

	public SpellRecipeSelection with(String knobId, @Nullable Object value) {
		Objects.requireNonNull(knobId, "knobId");
		LinkedHashMap<String, Object> next = new LinkedHashMap<>(knobs);
		if (value == null) {
			next.remove(knobId);
		} else {
			next.put(knobId, normalizePrimitive(value));
		}
		return new SpellRecipeSelection(recipeId, next);
	}

	public SpellRecipeSelection withKnobs(@Nullable Map<String, ?> values) {
		LinkedHashMap<String, Object> next = new LinkedHashMap<>(knobs);
		if (values != null) {
			for (Map.Entry<String, ?> entry : values.entrySet()) {
				Object normalized = normalizePrimitive(entry.getValue());
				if (normalized == null) {
					next.remove(entry.getKey());
				} else {
					next.put(entry.getKey(), normalized);
				}
			}
		}
		return new SpellRecipeSelection(recipeId, next);
	}

	public SpellRecipeSelection without(String knobId) {
		if (knobId == null || !knobs.containsKey(knobId)) {
			return this;
		}
		LinkedHashMap<String, Object> next = new LinkedHashMap<>(knobs);
		next.remove(knobId);
		return new SpellRecipeSelection(recipeId, next);
	}

	public SpellRecipeSelection withRecipe(String nextRecipeId) {
		return new SpellRecipeSelection(nextRecipeId, knobs);
	}

	@Override
	public boolean equals(Object other) {
		if (!(other instanceof SpellRecipeSelection that)) {
			return false;
		}
		return recipeId.equals(that.recipeId) && knobs.equals(that.knobs);
	}

	@Override
	public int hashCode() {
		return Objects.hash(recipeId, knobs);
	}

	@Override
	public String toString() {
		return "SpellRecipeSelection[recipeId=" + recipeId + ", knobs=" + knobs + "]";
	}
}

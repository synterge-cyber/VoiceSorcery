package dev.voicesorcery.spellcraft;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.recipe.SpellRecipeSelection;

import org.jetbrains.annotations.Nullable;

/**
 * Bounded model-proposed recipe intent. Only recipeId, typed knob primitives,
 * optional name, assumptions and unsupported notes are accepted; free-form
 * graphs, code and unknown fields are rejected by {@link #parseResponse}.
 */
public record SpellArchitectIntent(
		String recipeId,
		Map<String, Object> knobs,
		String name,
		List<String> assumptions,
		List<String> unsupportedRequests,
		String documentJson
) {
	public SpellArchitectIntent(String recipeId, Map<String, Object> knobs, String name,
			List<String> assumptions, List<String> unsupportedRequests) {
		this(recipeId, knobs, name, assumptions, unsupportedRequests, "");
	}
	public static final int MAX_RECIPES_CANDIDATES = 3;
	public static final int MAX_NAME_CHARS = 64;
	public static final int MAX_KNOBS = 24;
	public static final int MAX_KNOB_KEY = 64;
	public static final int MAX_STRING_VALUE = 128;
	public static final int MAX_NOTES = 4;
	public static final int MAX_NOTE_CHARS = 200;
	public static final int MAX_ERROR_SUMMARY_CHARS = 1200;
	public static final int MAX_DOCUMENT_CHARS = 16384;

	public record ParseError(String path, String code, String detail) {
		public ParseError {
			path = path == null ? "" : bound(path, 120);
			code = code == null ? "invalid" : bound(code, 64);
			detail = detail == null ? "" : bound(detail.replaceAll("[\\p{Cntrl}]", " "), 180);
		}

		public String format() {
			return path + ":" + code + (detail.isEmpty() ? "" : "(" + detail + ")");
		}

		private static String bound(String text, int max) {
			return text.length() > max ? text.substring(0, max) : text;
		}
	}

	public record ParseResult(boolean success, List<SpellArchitectIntent> candidates, List<ParseError> errors) {
		public ParseResult {
			candidates = candidates == null ? List.of() : List.copyOf(candidates);
			errors = errors == null ? List.of() : List.copyOf(errors);
		}

		public static ParseResult ok(List<SpellArchitectIntent> candidates) {
			return new ParseResult(true, candidates, List.of());
		}

		public static ParseResult failure(List<ParseError> errors) {
			return new ParseResult(false, List.of(), errors);
		}

		public boolean valid() {
			return success;
		}

		public String errorSummary() {
			if (errors.isEmpty()) {
				return "";
			}
			StringBuilder builder = new StringBuilder();
			for (ParseError error : errors) {
				if (!builder.isEmpty()) {
					builder.append("; ");
				}
				builder.append(error.format());
				if (builder.length() >= MAX_ERROR_SUMMARY_CHARS) {
					break;
				}
			}
			String text = builder.toString();
			return text.length() > MAX_ERROR_SUMMARY_CHARS ? text.substring(0, MAX_ERROR_SUMMARY_CHARS) : text;
		}
	}

	public SpellArchitectIntent {
		recipeId = recipeId == null ? "" : bound(recipeId.trim(), 64);
		LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
		if (knobs != null) {
			for (Map.Entry<String, Object> entry : knobs.entrySet()) {
				if (copy.size() >= MAX_KNOBS) {
					break;
				}
				String key = entry.getKey() == null ? "" : bound(entry.getKey().trim(), MAX_KNOB_KEY);
				if (key.isEmpty()) {
					continue;
				}
				Object value = normalize(entry.getValue());
				if (value != null) {
					copy.put(key, value);
				}
			}
		}
		knobs = Collections.unmodifiableMap(copy);
		name = name == null ? "" : bound(name.trim(), MAX_NAME_CHARS);
		assumptions = normalizeNotes(assumptions);
		unsupportedRequests = normalizeNotes(unsupportedRequests);
		documentJson = documentJson == null ? "" : bound(documentJson.trim(), MAX_DOCUMENT_CHARS);
	}

	private static @Nullable Object normalize(@Nullable Object raw) {
		if (raw == null) {
			return null;
		}
		if (raw instanceof String text) {
			return bound(text, MAX_STRING_VALUE);
		}
		if (raw instanceof Boolean bool) {
			return bool;
		}
		if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer) {
			return ((Number) raw).intValue();
		}
		if (raw instanceof Long value) {
			return value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (Object) value.intValue() : null;
		}
		if (raw instanceof Float || raw instanceof Double) {
			double value = ((Number) raw).doubleValue();
			return Double.isFinite(value) ? value : null;
		}
		return null;
	}

	private static List<String> normalizeNotes(@Nullable List<String> notes) {
		if (notes == null) {
			return List.of();
		}
		List<String> result = new ArrayList<>();
		for (String note : notes) {
			if (result.size() >= MAX_NOTES) {
				break;
			}
			String bounded = bound(note == null ? "" : note.replaceAll("[\\p{Cntrl}]", " ").trim(), MAX_NOTE_CHARS);
			if (!bounded.isEmpty()) {
				result.add(bounded);
			}
		}
		return List.copyOf(result);
	}

	private static String bound(String value, int max) {
		return value.length() > max ? value.substring(0, max) : value;
	}

	public String toJson() {
		JsonObject root = new JsonObject();
		root.addProperty("recipeId", recipeId);
		root.addProperty("name", name);
		JsonObject knobObject = new JsonObject();
		for (Map.Entry<String, Object> entry : knobs.entrySet()) {
			Object value = entry.getValue();
			if (value instanceof String text) {
				knobObject.addProperty(entry.getKey(), text);
			} else if (value instanceof Integer integer) {
				knobObject.addProperty(entry.getKey(), integer);
			} else if (value instanceof Double number) {
				knobObject.addProperty(entry.getKey(), number);
			} else if (value instanceof Boolean bool) {
				knobObject.addProperty(entry.getKey(), bool);
			}
		}
		root.add("knobs", knobObject);
		if (!documentJson.isEmpty()) {
			root.addProperty("documentJson", documentJson);
		}
		if (!assumptions.isEmpty()) {
			JsonArray array = new JsonArray();
			assumptions.forEach(array::add);
			root.add("assumptions", array);
		}
		if (!unsupportedRequests.isEmpty()) {
			JsonArray array = new JsonArray();
			unsupportedRequests.forEach(array::add);
			root.add("unsupportedRequests", array);
		}
		return root.toString();
	}

	public static ParseResult parseResponse(@Nullable String content, int maxCandidates) {
		List<ParseError> errors = new ArrayList<>();
		if (content == null || content.isBlank()) {
			errors.add(new ParseError("$", "empty_response", "model returned no text"));
			return ParseResult.failure(errors);
		}
		int allowed = Math.max(1, Math.min(MAX_RECIPES_CANDIDATES, maxCandidates));
		JsonElement parsed;
		try {
			parsed = JsonParser.parseString(content.trim());
		} catch (RuntimeException exception) {
			errors.add(new ParseError("$", "invalid_json", "malformed JSON object"));
			return ParseResult.failure(errors);
		}
		if (parsed == null || !parsed.isJsonObject()) {
			errors.add(new ParseError("$", "invalid_json", "root must be a JSON object"));
			return ParseResult.failure(errors);
		}
		JsonObject root = parsed.getAsJsonObject();
		for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
			if (!"candidates".equals(entry.getKey())) {
				errors.add(new ParseError("$." + entry.getKey(), "unknown_field", "only candidates is allowed"));
			}
		}
		JsonElement candidatesElement = root.get("candidates");
		if (candidatesElement == null) {
			errors.add(new ParseError("$.candidates", "missing_field", "candidates array is required"));
			return ParseResult.failure(errors);
		}
		if (!candidatesElement.isJsonArray()) {
			errors.add(new ParseError("$.candidates", "invalid_type", "expected array"));
			return ParseResult.failure(errors);
		}
		JsonArray array = candidatesElement.getAsJsonArray();
		if (array.isEmpty()) {
			errors.add(new ParseError("$.candidates", "empty_list", "at least one candidate is required"));
			return ParseResult.failure(errors);
		}
		if (array.size() > allowed) {
			errors.add(new ParseError("$.candidates", "too_many_items", "max=" + allowed));
		}
		List<SpellArchitectIntent> results = new ArrayList<>();
		int count = Math.min(array.size(), allowed);
		for (int index = 0; index < count; index++) {
			SpellArchitectIntent intent = parseCandidate(array.get(index), "candidates[" + index + "]", errors);
			if (intent != null) {
				results.add(intent);
			}
		}
		if (!errors.isEmpty()) {
			return ParseResult.failure(errors);
		}
		return ParseResult.ok(results);
	}

	private static @Nullable SpellArchitectIntent parseCandidate(@Nullable JsonElement element, String base,
			List<ParseError> errors) {
		int errorsBefore = errors.size();
		if (element == null || !element.isJsonObject()) {
			errors.add(new ParseError(base, "invalid_type", "candidate must be an object"));
			return null;
		}
		JsonObject object = element.getAsJsonObject();
		for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
			String key = entry.getKey();
			if (!key.equals("recipeId") && !key.equals("name") && !key.equals("knobs")
					&& !key.equals("assumptions") && !key.equals("unsupportedRequests")
					&& !key.equals("documentJson") && !key.equals("vs2")) {
				errors.add(new ParseError(base + "." + key, "unknown_field", "free-form spell data is not accepted"));
			}
		}
		String documentJson = "";
		for (String field : List.of("documentJson", "vs2")) {
			JsonElement documentElement = object.get(field);
			if (documentElement == null) {
				continue;
			}
			if (!isString(documentElement)) {
				errors.add(new ParseError(base + "." + field, "invalid_type", "expected string"));
			} else {
				documentJson = documentElement.getAsString().trim();
				if (documentJson.length() > MAX_DOCUMENT_CHARS) {
					errors.add(new ParseError(base + "." + field, "string_too_long",
							"max=" + MAX_DOCUMENT_CHARS));
				}
			}
		}
		String recipeId = "";
		JsonElement recipeElement = object.get("recipeId");
		if (recipeElement == null) {
			if (documentJson.isEmpty()) {
				errors.add(new ParseError(base + ".recipeId", "missing_field", "recipeId is required"));
			}
		} else if (!isString(recipeElement)) {
			errors.add(new ParseError(base + ".recipeId", "invalid_type", "expected string"));
		} else {
			recipeId = recipeElement.getAsString().trim();
			if (recipeId.isEmpty()) {
				if (documentJson.isEmpty()) {
					errors.add(new ParseError(base + ".recipeId", "invalid_value", "recipeId must not be blank"));
				}
			} else if (recipeId.length() > 64) {
				errors.add(new ParseError(base + ".recipeId", "string_too_long", "max=64"));
			}
		}
		String name = "";
		JsonElement nameElement = object.get("name");
		if (nameElement != null) {
			if (!isString(nameElement)) {
				errors.add(new ParseError(base + ".name", "invalid_type", "expected string"));
			} else {
				name = nameElement.getAsString();
				if (name.length() > MAX_NAME_CHARS) {
					errors.add(new ParseError(base + ".name", "string_too_long", "max=" + MAX_NAME_CHARS));
				} else if (containsControl(name)) {
					errors.add(new ParseError(base + ".name", "invalid_string", "control characters are not allowed"));
				}
			}
		}
		LinkedHashMap<String, Object> knobs = new LinkedHashMap<>();
		JsonElement knobsElement = object.get("knobs");
		if (knobsElement != null) {
			if (!knobsElement.isJsonObject()) {
				errors.add(new ParseError(base + ".knobs", "invalid_type", "expected object"));
			} else {
				JsonObject knobObject = knobsElement.getAsJsonObject();
				if (knobObject.size() > MAX_KNOBS) {
					errors.add(new ParseError(base + ".knobs", "too_many_items", "max=" + MAX_KNOBS));
				}
				for (Map.Entry<String, JsonElement> entry : knobObject.entrySet()) {
					if (knobs.size() >= MAX_KNOBS) {
						break;
					}
					String knobKey = entry.getKey() == null ? "" : entry.getKey().trim();
					if (knobKey.isEmpty() || knobKey.length() > MAX_KNOB_KEY) {
						errors.add(new ParseError(base + ".knobs", "invalid_key", "knob id is blank or too long"));
						continue;
					}
					JsonElement valueElement = entry.getValue();
					Object value = parseKnobValue(base + ".knobs." + knobKey, valueElement, errors);
					if (value != null) {
						knobs.put(knobKey, value);
					}
				}
			}
		}
		List<String> assumptions = parseNotes(object.get("assumptions"), base + ".assumptions", errors);
		List<String> unsupported = parseNotes(object.get("unsupportedRequests"), base + ".unsupportedRequests", errors);
		if (errors.size() > errorsBefore) {
			return null;
		}
		if (!documentJson.isEmpty()) {
			return new SpellArchitectIntent("", Map.of(), name, assumptions, unsupported, documentJson);
		}
		if (recipeId.isEmpty()) {
			errors.add(new ParseError(base + ".recipeId", "missing_field", "recipeId is required"));
			return null;
		}
		SpellRecipeCatalog.BuildResult build = SpellRecipeCatalog.build(new SpellRecipeSelection(recipeId, knobs));
		if (!build.success()) {
			for (SpellRecipeCatalog.FieldError error : build.errors()) {
				String path = error.field() == null || error.field().isBlank()
						? base
						: ("recipeId".equals(error.field()) ? base + ".recipeId" : base + ".knobs." + error.field());
				String code = error.code() == null || error.code().isBlank() ? "invalid" : error.code();
				String detail = error.detail();
				if (detail != null && detail.length() > 160) {
					detail = detail.substring(0, 160);
				}
				errors.add(new ParseError(path, code, detail == null ? "" : detail));
			}
			if (build.errors().isEmpty()) {
				errors.add(new ParseError(base, "invalid_recipe", "recipe selection did not validate"));
			}
			return null;
		}
		return new SpellArchitectIntent(recipeId, build.selection().knobs(), name, assumptions, unsupported);
	}

	private static @Nullable Object parseKnobValue(String path, @Nullable JsonElement element, List<ParseError> errors) {
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			errors.add(new ParseError(path, "invalid_type", "expected string, number or boolean"));
			return null;
		}
		JsonPrimitive primitive = element.getAsJsonPrimitive();
		if (primitive.isBoolean()) {
			return primitive.getAsBoolean();
		}
		if (primitive.isString()) {
			String value = primitive.getAsString();
			if (value.length() > MAX_STRING_VALUE) {
				errors.add(new ParseError(path, "string_too_long", "max=" + MAX_STRING_VALUE));
				return null;
			}
			return value;
		}
		if (primitive.isNumber()) {
			try {
				double number = primitive.getAsDouble();
				if (!Double.isFinite(number)) {
					errors.add(new ParseError(path, "invalid_value", "number must be finite"));
					return null;
				}
				String raw = primitive.getAsString();
				if (raw.indexOf('.') < 0 && raw.indexOf('e') < 0 && raw.indexOf('E') < 0
						&& number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE) {
					return (int) Math.rint(number);
				}
				return number;
			} catch (RuntimeException exception) {
				errors.add(new ParseError(path, "invalid_value", "invalid number"));
				return null;
			}
		}
		errors.add(new ParseError(path, "invalid_type", "expected string, number or boolean"));
		return null;
	}

	private static List<String> parseNotes(@Nullable JsonElement element, String path, List<ParseError> errors) {
		if (element == null) {
			return List.of();
		}
		if (!element.isJsonArray()) {
			errors.add(new ParseError(path, "invalid_type", "expected array of strings"));
			return List.of();
		}
		JsonArray array = element.getAsJsonArray();
		if (array.size() > MAX_NOTES) {
			errors.add(new ParseError(path, "too_many_items", "max=" + MAX_NOTES));
		}
		List<String> notes = new ArrayList<>();
		int count = Math.min(array.size(), MAX_NOTES);
		for (int index = 0; index < count; index++) {
			JsonElement item = array.get(index);
			if (!isString(item)) {
				errors.add(new ParseError(path + "[" + index + "]", "invalid_type", "expected string"));
				continue;
			}
			String note = item.getAsString();
			if (note.length() > MAX_NOTE_CHARS) {
				errors.add(new ParseError(path + "[" + index + "]", "string_too_long", "max=" + MAX_NOTE_CHARS));
				continue;
			}
			notes.add(note.replaceAll("[\\p{Cntrl}]", " ").trim());
		}
		return notes;
	}

	private static boolean isString(@Nullable JsonElement element) {
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
	}

	private static boolean containsControl(String text) {
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c < 0x20 || c == 0x7f) {
				return true;
			}
		}
		return false;
	}
}

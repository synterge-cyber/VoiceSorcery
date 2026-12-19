package dev.voicesorcery.blueprint;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.resources.Identifier;

/**
 * Stable JSON codec for blueprints. Encoding always canonicalises modifier
 * order so equal effective blueprints produce identical bytes.
 */
public final class BlueprintCodec {
	private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();

	private BlueprintCodec() {
	}

	/**
	 * Canonical JSON with fixed key order:
	 * schema, form, effect, modifiers (sorted), range, size, and mutation when present.
	 */
	public static String encode(Blueprint blueprint) {
		Blueprint canonical = blueprint.canonical();
		JsonObject object = new JsonObject();
		object.addProperty("schema", canonical.schema());
		addId(object, "form", canonical.form());
		addId(object, "effect", canonical.effect());
		JsonArray modifiers = new JsonArray();
		for (Identifier modifier : canonical.modifiers()) {
			if (modifier == null) {
				modifiers.add(JsonNull.INSTANCE);
			} else {
				modifiers.add(modifier.toString());
			}
		}
		object.add("modifiers", modifiers);
		object.addProperty("range", canonical.rangeLevel());
		object.addProperty("size", canonical.sizeLevel());
		if (canonical.mutation() != null) {
			object.addProperty("mutation", canonical.mutation().toString());
		}
		return GSON.toJson(object);
	}

	public static Blueprint decode(String json) {
		JsonElement root;
		try {
			root = JsonParser.parseString(json);
		} catch (RuntimeException exception) {
			throw new IllegalArgumentException("Invalid blueprint JSON", exception);
		}
		if (!root.isJsonObject()) {
			throw new IllegalArgumentException("Blueprint JSON must be an object");
		}
		JsonObject object = root.getAsJsonObject();
		int schema = requireInt(object, "schema");
		Identifier form = readId(object.get("form"), "form");
		Identifier effect = readId(object.get("effect"), "effect");

		List<Identifier> modifiers = new ArrayList<>();
		JsonElement modifiersElement = object.get("modifiers");
		if (modifiersElement != null && !modifiersElement.isJsonNull()) {
			if (!modifiersElement.isJsonArray()) {
				throw new IllegalArgumentException("'modifiers' must be an array");
			}
			for (JsonElement element : modifiersElement.getAsJsonArray()) {
				if (!element.isJsonNull()) {
					modifiers.add(readId(element, "modifiers entry"));
				}
			}
		}

		int range = optionalInt(object, "range", 0);
		int size = optionalInt(object, "size", 0);
		Identifier mutation = readId(object.get("mutation"), "mutation");
		return new Blueprint(schema, form, effect, modifiers, range, size, mutation);
	}

	private static void addId(JsonObject object, String key, Identifier id) {
		if (id == null) {
			object.add(key, JsonNull.INSTANCE);
		} else {
			object.addProperty(key, id.toString());
		}
	}

	private static Identifier readId(JsonElement element, String label) {
		if (element == null || element.isJsonNull()) {
			return null;
		}
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
			throw new IllegalArgumentException("'" + label + "' must be a namespaced id string");
		}
		String value = element.getAsString();
		Identifier id;
		try {
			id = Identifier.parse(value);
		} catch (RuntimeException exception) {
			throw new IllegalArgumentException("Invalid id for '" + label + "': " + value, exception);
		}
		if (!value.contains(":")) {
			throw new IllegalArgumentException("'" + label + "' must be namespaced: " + value);
		}
		return id;
	}

	private static int requireInt(JsonObject object, String key) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			throw new IllegalArgumentException("Missing '" + key + "'");
		}
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			throw new IllegalArgumentException("'" + key + "' must be an integer");
		}
		double value = element.getAsDouble();
		if (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("'" + key + "' must be an integer");
		}
		return element.getAsInt();
	}

	private static int optionalInt(JsonObject object, String key, int fallback) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			return fallback;
		}
		return requireInt(object, key);
	}
}

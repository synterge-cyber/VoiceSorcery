package dev.voicesorcery.blueprint;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;

/**
 * Single save/load dispatcher for spell documents. Schema 1 delegates exactly
 * to {@link BlueprintCodec}; schema 2 delegates to {@link SpellProgramCodec};
 * unknown or negative schemas fail closed.
 */
public final class SpellDocumentCodec {
	private SpellDocumentCodec() {
	}

	public static String encode(SpellDocument document) {
		if (document == null) {
			throw new IllegalArgumentException("Spell document must not be null");
		}
		if (document instanceof Blueprint blueprint) {
			if (blueprint.schema() != 1) {
				throw new IllegalArgumentException("Unsupported spell document schema: " + blueprint.schema());
			}
			return BlueprintCodec.encode(blueprint);
		}
		if (document instanceof SpellProgram program) {
			if (program.schema() != SpellProgram.CURRENT_SCHEMA) {
				throw new IllegalArgumentException("Unsupported spell document schema: " + program.schema());
			}
			return SpellProgramCodec.encodeCanonical(program);
		}
		throw new IllegalArgumentException("Unknown spell document type: " + document.getClass().getName());
	}

	public static String encodeCanonical(SpellDocument document) {
		return encode(document);
	}

	public static SpellDocument decode(String json) {
		if (json == null) {
			throw new IllegalArgumentException("Spell document JSON must not be null");
		}
		int schema = readSchema(json);
		if (schema == 1) {
			return BlueprintCodec.decode(json);
		}
		if (schema == 2) {
			return SpellProgramCodec.decode(json);
		}
		if (schema < 0) {
			throw new IllegalArgumentException("Unsupported negative spell document schema: " + schema);
		}
		throw new IllegalArgumentException("Unsupported spell document schema: " + schema);
	}

	public static int readSchema(String json) {
		JsonElement root;
		try {
			root = JsonParser.parseString(json);
		} catch (RuntimeException exception) {
			throw new IllegalArgumentException("Invalid spell document JSON", exception);
		}
		if (!root.isJsonObject()) {
			throw new IllegalArgumentException("Spell document JSON must be an object");
		}
		JsonObject object = root.getAsJsonObject();
		JsonElement schemaElement = object.get("schema");
		if (schemaElement == null || schemaElement.isJsonNull() || !schemaElement.isJsonPrimitive()
				|| !schemaElement.getAsJsonPrimitive().isNumber()) {
			throw new IllegalArgumentException("Missing or invalid spell document 'schema'");
		}
		double value = schemaElement.getAsDouble();
		if (!Double.isFinite(value) || value != Math.rint(value)
				|| value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("Spell document 'schema' must be an integer");
		}
		return (int) value;
	}
}

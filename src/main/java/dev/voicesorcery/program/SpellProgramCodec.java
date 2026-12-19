package dev.voicesorcery.program;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.NodeCategory;
import dev.voicesorcery.program.model.ProgramCapabilities;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamSpec;
import dev.voicesorcery.program.model.ProgramCapabilities.ParamType;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Strict canonical JSON codec for schema-2 {@link SpellProgram} graphs.
 * Encoding canonicalizes node IDs/order and sorts typed params/edges so
 * cosmetic labels or input ordering can never affect bytes or signatures.
 */
public final class SpellProgramCodec {
	private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

	private SpellProgramCodec() {
	}

	public static String encodeCanonical(SpellProgram program) {
		Objects.requireNonNull(program, "program");
		return encodeCanonicalDocument(ProgramCanonicalizer.canonicalize(program));
	}

	/**
	 * Encodes a program with its local node IDs and input order intact for
	 * client draft previews. Strict canonical bytes/signatures must still use
	 * {@link #encodeCanonical(SpellProgram)}.
	 */
	public static String encodeRaw(SpellProgram program) {
		Objects.requireNonNull(program, "program");
		Set<String> ids = new HashSet<>();
		for (ProgramNode node : program.nodes()) {
			if (node == null) {
				throw new IllegalArgumentException("Null node in program");
			}
			if (!ids.add(node.id())) {
				throw new IllegalArgumentException("Duplicate node id: " + node.id());
			}
		}
		if (!ids.contains(program.entryId())) {
			throw new IllegalArgumentException("Entry references unknown node: " + program.entryId());
		}
		for (ProgramEdge edge : program.edges()) {
			if (!ids.contains(edge.from()) || !ids.contains(edge.to())) {
				throw new IllegalArgumentException("Edge references unknown node: " + edge.from() + " -> " + edge.to());
			}
		}
		return encodeCanonicalDocument(program);
	}

	private static String encodeCanonicalDocument(SpellProgram canonical) {
		JsonObject root = new JsonObject();
		root.addProperty("schema", SpellProgram.CURRENT_SCHEMA);
		root.addProperty("entry", canonical.entryId());
		JsonArray nodes = new JsonArray();
		Map<String, Integer> order = new HashMap<>();
		for (int i = 0; i < canonical.nodes().size(); i++) {
			ProgramNode node = canonical.nodes().get(i);
			order.put(node.id(), i);
			nodes.add(encodeNode(node));
		}
		root.add("nodes", nodes);
		JsonArray edges = new JsonArray();
		List<ProgramEdge> sortedEdges = new ArrayList<>(canonical.edges());
		sortedEdges.sort(Comparator
				.comparingInt((ProgramEdge edge) -> order.getOrDefault(edge.from(), Integer.MAX_VALUE))
				.thenComparingInt(edge -> edge.port().ordinal())
				.thenComparingInt(edge -> order.getOrDefault(edge.to(), Integer.MAX_VALUE)));
		for (ProgramEdge edge : sortedEdges) {
			JsonObject object = new JsonObject();
			object.addProperty("from", edge.from());
			object.addProperty("port", edge.port().name());
			object.addProperty("to", edge.to());
			edges.add(object);
		}
		root.add("edges", edges);
		return GSON.toJson(root);
	}

	private static JsonObject encodeNode(ProgramNode node) {
		JsonObject object = new JsonObject();
		object.addProperty("id", node.id());
		object.addProperty("type", node.category().code());
		switch (node) {
			case EmitterNode emitter -> object.addProperty("kind", emitter.kind().name());
			case EffectNode effect -> {
				object.addProperty("word", effect.effect() == null ? null : effect.effect().toString());
				if (effect.mutation() != null) {
					object.addProperty("mutation", effect.mutation().toString());
				}
			}
			case ShapeNode shape -> object.addProperty("kind", shape.kind().name());
			case TimingNode timing -> object.addProperty("kind", timing.kind().name());
			case TriggerNode trigger -> object.addProperty("kind", trigger.kind().name());
			case CostNode cost -> object.addProperty("kind", cost.kind().name());
		}
		JsonObject params = new JsonObject();
		Map<String, Object> values = new TreeMap<>(ProgramCapabilities.params(node));
		for (Map.Entry<String, Object> entry : values.entrySet()) {
			Object value = entry.getValue();
			if (value instanceof Boolean bool) {
				params.addProperty(entry.getKey(), bool);
			} else if (value instanceof Integer integer) {
				params.addProperty(entry.getKey(), integer);
			} else if (value instanceof Number number) {
				params.addProperty(entry.getKey(), number.doubleValue());
			} else if (value != null) {
				params.addProperty(entry.getKey(), value.toString());
			}
		}
		object.add("params", params);
		return object;
	}

	public static SpellProgram decode(String json) {
		JsonElement rootElement;
		try {
			rootElement = JsonParser.parseString(json);
		} catch (RuntimeException exception) {
			throw new IllegalArgumentException("Invalid spell program JSON", exception);
		}
		if (!rootElement.isJsonObject()) {
			throw new IllegalArgumentException("Spell program JSON must be an object");
		}
		JsonObject root = rootElement.getAsJsonObject();
		int schema = requireInt(root, "schema");
		if (schema != SpellProgram.CURRENT_SCHEMA) {
			throw new IllegalArgumentException("Unsupported spell program schema: " + schema);
		}
		String entry = requireString(root, "entry");
		JsonElement nodesElement = root.get("nodes");
		if (nodesElement == null || !nodesElement.isJsonArray()) {
			throw new IllegalArgumentException("'nodes' must be an array");
		}
		List<ProgramNode> nodes = new ArrayList<>();
		Set<String> ids = new HashSet<>();
		for (JsonElement element : nodesElement.getAsJsonArray()) {
			ProgramNode node = decodeNode(element);
			if (!ids.add(node.id())) {
				throw new IllegalArgumentException("Duplicate node id: " + node.id());
			}
			nodes.add(node);
		}
		JsonElement edgesElement = root.get("edges");
		if (edgesElement == null || !edgesElement.isJsonArray()) {
			throw new IllegalArgumentException("'edges' must be an array");
		}
		if (!ids.contains(entry)) {
			throw new IllegalArgumentException("Entry references unknown node: " + entry);
		}
		List<ProgramEdge> edges = new ArrayList<>();
		Set<String> edgeKeys = new HashSet<>();
		for (JsonElement element : edgesElement.getAsJsonArray()) {
			if (!element.isJsonObject()) {
				throw new IllegalArgumentException("Edge must be an object");
			}
			JsonObject object = element.getAsJsonObject();
			String from = requireString(object, "from");
			String to = requireString(object, "to");
			String portName = requireString(object, "port");
			ProgramPort port;
			try {
				port = ProgramPort.valueOf(portName);
			} catch (IllegalArgumentException exception) {
				throw new IllegalArgumentException("Unknown edge port: " + portName);
			}
			if (!ids.contains(from) || !ids.contains(to)) {
				throw new IllegalArgumentException("Edge references unknown node: " + from + " -> " + to);
			}
			String key = from + "\0" + port.name() + "\0" + to;
			if (!edgeKeys.add(key)) {
				throw new IllegalArgumentException("Duplicate edge: " + from + " " + port + " " + to);
			}
			edges.add(new ProgramEdge(from, port, to));
		}
		return new SpellProgram(schema, entry, nodes, edges);
	}

	private static ProgramNode decodeNode(JsonElement element) {
		if (element == null || !element.isJsonObject()) {
			throw new IllegalArgumentException("Node must be an object");
		}
		JsonObject object = element.getAsJsonObject();
		String id = requireString(object, "id");
		String typeName = requireString(object, "type");
		NodeCategory category = NodeCategory.fromCode(typeName);
		if (category == null) {
			throw new IllegalArgumentException("Unknown node type: " + typeName);
		}
		String kind = null;
		Identifier word = null;
		Identifier mutation = null;
		if (category == NodeCategory.EFFECT) {
			word = parseId(requireString(object, "word"), "word");
			JsonElement mutationElement = object.get("mutation");
			if (mutationElement != null && !mutationElement.isJsonNull()) {
				mutation = parseId(requirePrimitiveString(mutationElement, "mutation"), "mutation");
			}
		} else {
			kind = requireString(object, "kind");
		}
		ProgramNode template = template(category, kind, word, mutation, id);
		ProgramCapabilities.KindInfo info = ProgramCapabilities.info(template);
		if (info == null) {
			throw new IllegalArgumentException("Unknown node kind: " + typeName + ":" + kind);
		}
		Map<String, Object> params = new TreeMap<>();
		for (Map.Entry<String, ParamSpec> specEntry : info.params().entrySet()) {
			params.put(specEntry.getKey(), specEntry.getValue().defaultValueObject());
		}
		JsonElement paramsElement = object.get("params");
		if (paramsElement != null && !paramsElement.isJsonNull()) {
			if (!paramsElement.isJsonObject()) {
				throw new IllegalArgumentException("'params' must be an object");
			}
			for (Map.Entry<String, JsonElement> entry : paramsElement.getAsJsonObject().entrySet()) {
				ParamSpec spec = info.params().get(entry.getKey());
				if (spec == null) {
					throw new IllegalArgumentException("Unknown param '" + entry.getKey() + "' on " + typeName + ":" + kind);
				}
				params.put(entry.getKey(), decodeParam(entry.getKey(), entry.getValue(), spec));
			}
		}
		// Reject unknown extra keys in node object to honor strict decoding.
		for (String key : object.keySet()) {
			if (!Set.of("id", "type", "kind", "word", "mutation", "params").contains(key)) {
				throw new IllegalArgumentException("Unknown node field: " + key);
			}
		}
		return ProgramCapabilities.fromParams(template, params);
	}

	private static ProgramNode template(NodeCategory category, @Nullable String kind, @Nullable Identifier word,
			@Nullable Identifier mutation, String id) {
		return switch (category) {
			case EMITTER -> EmitterNode.simple(id, parseEnum(EmitterKind.class, kind, "emitter kind"));
			case EFFECT -> new EffectNode(id, word, mutation, 1.0, false);
			case SHAPE -> ShapeNode.simple(id, parseEnum(ShapeKind.class, kind, "shape kind"));
			case TIMING -> switch (parseEnum(TimingKind.class, kind, "timing kind")) {
				case INSTANT -> TimingNode.instant(id);
				case CHARGE -> TimingNode.charge(id, 0);
				case REPEAT -> TimingNode.repeat(id, 1, 0);
				case PERSIST -> TimingNode.persist(id, 0, 0);
				case DELAY -> TimingNode.delay(id, 0);
			};
			case TRIGGER -> TriggerNode.of(id, parseEnum(TriggerKind.class, kind, "trigger kind"), 1);
			case COST -> CostNode.of(id, parseEnum(CostKind.class, kind, "cost kind"), 0.0);
		};
	}

	private static <E extends Enum<E>> E parseEnum(Class<E> type, @Nullable String value, String label) {
		if (value == null) {
			throw new IllegalArgumentException("Missing " + label);
		}
		try {
			return Enum.valueOf(type, value);
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("Unknown " + label + ": " + value);
		}
	}

	private static Object decodeParam(String key, JsonElement element, ParamSpec spec) {
		if (element == null || element.isJsonNull()) {
			throw new IllegalArgumentException("Param '" + key + "' must not be null");
		}
		if (!element.isJsonPrimitive()) {
			throw new IllegalArgumentException("Param '" + key + "' must be a primitive value");
		}
		var primitive = element.getAsJsonPrimitive();
		return switch (spec.type()) {
			case BOOLEAN -> {
				if (!primitive.isBoolean()) {
					throw new IllegalArgumentException("Param '" + key + "' must be a boolean");
				}
				yield primitive.getAsBoolean();
			}
			case STRING -> {
				if (!primitive.isString()) {
					throw new IllegalArgumentException("Param '" + key + "' must be a string");
				}
				yield primitive.getAsString();
			}
			case INTEGER -> {
				if (!primitive.isNumber()) {
					throw new IllegalArgumentException("Param '" + key + "' must be an integer");
				}
				double value = primitive.getAsDouble();
				if (!Double.isFinite(value) || value != Math.rint(value)
						|| value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
					throw new IllegalArgumentException("Param '" + key + "' must be a finite integer");
				}
				yield (int) value;
			}
			case NUMBER -> {
				if (!primitive.isNumber()) {
					throw new IllegalArgumentException("Param '" + key + "' must be a number");
				}
				double value = primitive.getAsDouble();
				if (!Double.isFinite(value)) {
					throw new IllegalArgumentException("Param '" + key + "' must be finite");
				}
				yield value;
			}
		};
	}

	private static Identifier parseId(String value, String label) {
		if (!value.contains(":")) {
			throw new IllegalArgumentException("'" + label + "' must be a namespaced id: " + value);
		}
		try {
			return Identifier.parse(value);
		} catch (RuntimeException exception) {
			throw new IllegalArgumentException("Invalid id for '" + label + "': " + value, exception);
		}
	}

	private static String requireString(JsonObject object, String key) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull()) {
			throw new IllegalArgumentException("Missing '" + key + "'");
		}
		return requirePrimitiveString(element, key);
	}

	private static String requirePrimitiveString(JsonElement element, String label) {
		if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
			throw new IllegalArgumentException("'" + label + "' must be a string");
		}
		return element.getAsString();
	}

	private static int requireInt(JsonObject object, String key) {
		JsonElement element = object.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
				|| !element.getAsJsonPrimitive().isNumber()) {
			throw new IllegalArgumentException("'" + key + "' must be an integer");
		}
		double value = element.getAsDouble();
		if (!Double.isFinite(value) || value != Math.rint(value)
				|| value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("'" + key + "' must be an integer");
		}
		return element.getAsInt();
	}
}

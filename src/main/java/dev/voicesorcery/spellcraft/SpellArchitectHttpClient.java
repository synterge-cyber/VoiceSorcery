package dev.voicesorcery.spellcraft;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.jetbrains.annotations.Nullable;

/**
 * Blocking adapter for a host-local OpenAI-compatible model endpoint. Calls
 * run only on bounded daemon workers or the health scheduler, never on the
 * Minecraft server tick thread. No API key is required for loopback defaults;
 * request/response bodies are never logged.
 */
public final class SpellArchitectHttpClient {
	public static final int MAX_RESPONSE_BYTES = 512 * 1024;
	public static final int MAX_MODELS = 32;
	public static final int MAX_MODEL_ID_CHARS = 128;

	public record ModelList(boolean success, List<String> models, String errorCode, long latencyMs) {
		public ModelList {
			models = models == null ? List.of() : List.copyOf(models);
			errorCode = errorCode == null ? "" : errorCode;
		}

		public static ModelList success(List<String> models, long latencyMs) {
			return new ModelList(true, models, "", latencyMs);
		}

		public static ModelList failure(String errorCode, long latencyMs) {
			return new ModelList(false, List.of(), errorCode, latencyMs);
		}
	}

	public record ChatRequest(String endpoint, String model, String prompt, int maxOutputTokens, int timeoutMs) {
		public ChatRequest {
			endpoint = endpoint == null ? "" : endpoint;
			model = model == null ? "" : model;
			prompt = prompt == null ? "" : prompt;
			maxOutputTokens = Math.max(64, Math.min(8192, maxOutputTokens));
			timeoutMs = Math.max(100, Math.min(120_000, timeoutMs));
		}
	}

	public record ChatResult(boolean success, String content, String errorCode, int statusCode, long latencyMs) {
		public ChatResult {
			content = content == null ? "" : content;
			errorCode = errorCode == null ? "" : errorCode;
		}

		public static ChatResult success(String content, int statusCode, long latencyMs) {
			return new ChatResult(true, content, "", statusCode, latencyMs);
		}

		public static ChatResult failure(String errorCode, int statusCode, long latencyMs) {
			return new ChatResult(false, "", errorCode == null ? "unavailable" : errorCode, statusCode, latencyMs);
		}
	}

	private record RawResponse(int statusCode, byte[] body, @Nullable String failureCode) {
	}

	private final HttpClient http;

	public SpellArchitectHttpClient() {
		this.http = HttpClient.newBuilder()
				.connectTimeout(Duration.ofMillis(1000))
				.version(HttpClient.Version.HTTP_1_1)
				.build();
	}

	/** Short health probe using GET /models. */
	public boolean health(String endpoint, int timeoutMs) {
		return listModels(endpoint, timeoutMs).success();
	}

	public ModelList listModels(String endpoint, int timeoutMs) {
		long started = System.nanoTime();
		URI uri = resolve(endpoint, "/models");
		if (uri == null) {
			return ModelList.failure("unavailable", elapsedMs(started));
		}
		RawResponse raw = sendGet(uri, timeoutMs);
		if (raw.failureCode() != null) {
			return ModelList.failure(raw.failureCode(), elapsedMs(started));
		}
		if (raw.statusCode() < 200 || raw.statusCode() >= 300) {
			return ModelList.failure(classifyStatus(raw.statusCode()), elapsedMs(started));
		}
		try {
			String body = boundedString(raw.body());
			JsonElement parsed = JsonParser.parseString(body);
			if (!parsed.isJsonObject()) {
				return ModelList.failure("bad_response", elapsedMs(started));
			}
			JsonObject root = parsed.getAsJsonObject();
			JsonElement dataElement = root.get("data");
			if (dataElement == null || !dataElement.isJsonArray()) {
				return ModelList.failure("bad_response", elapsedMs(started));
			}
			JsonArray data = dataElement.getAsJsonArray();
			Set<String> ids = new LinkedHashSet<>();
			for (JsonElement item : data) {
				if (ids.size() >= MAX_MODELS) {
					break;
				}
				if (item == null || !item.isJsonObject()) {
					continue;
				}
				JsonElement idElement = item.getAsJsonObject().get("id");
				if (idElement == null || !idElement.isJsonPrimitive() || !idElement.getAsJsonPrimitive().isString()) {
					continue;
				}
				String id = idElement.getAsString().trim();
				if (id.isEmpty()) {
					continue;
				}
				if (id.length() > MAX_MODEL_ID_CHARS) {
					id = id.substring(0, MAX_MODEL_ID_CHARS);
				}
				ids.add(id);
			}
			return ModelList.success(new ArrayList<>(ids), elapsedMs(started));
		} catch (RuntimeException exception) {
			return ModelList.failure("bad_response", elapsedMs(started));
		}
	}

	public ChatResult chat(ChatRequest request) {
		return chat(request, null);
	}

	/**
	 * Cancellation-aware chat call. When {@code cancelled} becomes true, the
	 * in-flight HTTP exchange is aborted (closing the connection) instead of
	 * waiting for the model to finish generating its full response.
	 */
	public ChatResult chat(ChatRequest request, @Nullable BooleanSupplier cancelled) {
		long started = System.nanoTime();
		if (request == null) {
			return ChatResult.failure("bad_response", 0, 0L);
		}
		URI uri = resolve(request.endpoint(), "/chat/completions");
		if (uri == null) {
			return ChatResult.failure("unavailable", 0, elapsedMs(started));
		}
		try {
			JsonObject payload = new JsonObject();
			payload.addProperty("model", request.model());
			JsonArray messages = new JsonArray();
			JsonObject message = new JsonObject();
			message.addProperty("role", "user");
			message.addProperty("content", request.prompt());
			messages.add(message);
			payload.add("messages", messages);
			payload.addProperty("temperature", 0.2);
			payload.addProperty("max_tokens", request.maxOutputTokens());
			payload.addProperty("stream", false);
			byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
			HttpRequest httpRequest = HttpRequest.newBuilder(uri)
					.timeout(Duration.ofMillis(request.timeoutMs()))
					.header("Content-Type", "application/json; charset=utf-8")
					.POST(HttpRequest.BodyPublishers.ofByteArray(body))
					.build();
			RawResponse raw = send(httpRequest, cancelled);
			if (raw.failureCode() != null) {
				return ChatResult.failure(raw.failureCode(), 0, elapsedMs(started));
			}
			if (raw.statusCode() < 200 || raw.statusCode() >= 300) {
				return ChatResult.failure(classifyStatus(raw.statusCode()), raw.statusCode(), elapsedMs(started));
			}
			JsonElement parsed = JsonParser.parseString(boundedString(raw.body()));
			if (!parsed.isJsonObject()) {
				return ChatResult.failure("bad_response", raw.statusCode(), elapsedMs(started));
			}
			JsonObject root = parsed.getAsJsonObject();
			if (root.has("error") && !root.get("error").isJsonNull()) {
				return ChatResult.failure("bad_response", raw.statusCode(), elapsedMs(started));
			}
			JsonElement choicesElement = root.get("choices");
			if (choicesElement == null || !choicesElement.isJsonArray()
					|| choicesElement.getAsJsonArray().isEmpty()) {
				return ChatResult.failure("bad_response", raw.statusCode(), elapsedMs(started));
			}
			JsonElement first = choicesElement.getAsJsonArray().get(0);
			if (first == null || !first.isJsonObject()) {
				return ChatResult.failure("bad_response", raw.statusCode(), elapsedMs(started));
			}
			JsonElement messageElement = first.getAsJsonObject().get("message");
			if (messageElement == null || !messageElement.isJsonObject()) {
				return ChatResult.failure("bad_response", raw.statusCode(), elapsedMs(started));
			}
			JsonElement contentElement = messageElement.getAsJsonObject().get("content");
			if (contentElement == null || contentElement.isJsonNull()) {
				return ChatResult.failure("bad_response", raw.statusCode(), elapsedMs(started));
			}
			String content;
			if (contentElement.isJsonPrimitive() && contentElement.getAsJsonPrimitive().isString()) {
				content = contentElement.getAsString();
			} else {
				content = contentElement.toString();
			}
			if (content.isBlank()) {
				return ChatResult.failure("bad_response", raw.statusCode(), elapsedMs(started));
			}
			return ChatResult.success(content, raw.statusCode(), elapsedMs(started));
		} catch (RuntimeException exception) {
			return ChatResult.failure("bad_response", 0, elapsedMs(started));
		}
	}

	private RawResponse sendGet(URI uri, int timeoutMs) {
		try {
			HttpRequest request = HttpRequest.newBuilder(uri)
					.timeout(Duration.ofMillis(Math.max(100, Math.min(120_000, timeoutMs))))
					.GET()
					.build();
			return send(request);
		} catch (RuntimeException exception) {
			return new RawResponse(0, new byte[0], "unavailable");
		}
	}

	private RawResponse send(HttpRequest request) {
		try {
			HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream stream = response.body()) {
				return readBounded(response.statusCode(), stream, null);
			}
		} catch (HttpTimeoutException exception) {
			return new RawResponse(0, new byte[0], "timeout");
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return new RawResponse(0, new byte[0], "unavailable");
		} catch (IOException | RuntimeException exception) {
			return new RawResponse(0, new byte[0], "unavailable");
		}
	}

	private RawResponse send(HttpRequest request, @Nullable BooleanSupplier cancelled) {
		if (cancelled == null) {
			return send(request);
		}
		CompletableFuture<HttpResponse<InputStream>> future = http.sendAsync(request,
				HttpResponse.BodyHandlers.ofInputStream());
		try {
			while (true) {
				if (cancelled.getAsBoolean()) {
					future.cancel(true);
					return new RawResponse(0, new byte[0], "cancelled");
				}
				try {
					HttpResponse<InputStream> response = future.get(25, TimeUnit.MILLISECONDS);
					try (InputStream stream = response.body()) {
						return readBounded(response.statusCode(), stream, cancelled);
					} catch (IOException exception) {
						if (cancelled.getAsBoolean()) {
							return new RawResponse(0, new byte[0], "cancelled");
						}
						return new RawResponse(0, new byte[0], "unavailable");
					}
				} catch (TimeoutException ignored) {
					// Keep polling so cancellation aborts an in-flight generation promptly.
				}
			}
		} catch (InterruptedException exception) {
			future.cancel(true);
			Thread.currentThread().interrupt();
			return new RawResponse(0, new byte[0], "unavailable");
		} catch (CancellationException exception) {
			return new RawResponse(0, new byte[0], "cancelled");
		} catch (ExecutionException exception) {
			if (cancelled.getAsBoolean()) {
				return new RawResponse(0, new byte[0], "cancelled");
			}
			Throwable cause = exception.getCause();
			if (cause instanceof HttpTimeoutException) {
				return new RawResponse(0, new byte[0], "timeout");
			}
			return new RawResponse(0, new byte[0], "unavailable");
		} catch (RuntimeException exception) {
			future.cancel(true);
			return new RawResponse(0, new byte[0], "unavailable");
		}
	}

	private static RawResponse readBounded(int statusCode, InputStream stream, @Nullable BooleanSupplier cancelled)
			throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		int total = 0;
		while (true) {
			if (cancelled != null && cancelled.getAsBoolean()) {
				return new RawResponse(0, new byte[0], "cancelled");
			}
			int read = stream.read(buffer);
			if (read < 0) {
				break;
			}
			total += read;
			if (total > MAX_RESPONSE_BYTES) {
				return new RawResponse(statusCode, new byte[0], "bad_response");
			}
			out.write(buffer, 0, read);
		}
		return new RawResponse(statusCode, out.toByteArray(), null);
	}

	private static String boundedString(byte[] body) {
		if (body == null || body.length == 0) {
			return "";
		}
		int length = Math.min(body.length, MAX_RESPONSE_BYTES);
		return new String(body, 0, length, StandardCharsets.UTF_8);
	}

	private static String classifyStatus(int statusCode) {
		if (statusCode == 408 || statusCode == 504) {
			return "timeout";
		}
		if (statusCode == 429 || statusCode == 503) {
			return "busy";
		}
		if (statusCode >= 200 && statusCode < 300) {
			return "bad_response";
		}
		return "unavailable";
	}

	private static @Nullable URI resolve(String baseUrl, String path) {
		if (baseUrl == null || baseUrl.isBlank()) {
			return null;
		}
		String base = baseUrl.trim();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		if (!base.regionMatches(true, 0, "http://", 0, 7)
				&& !base.regionMatches(true, 0, "https://", 0, 8)) {
			return null;
		}
		try {
			URI uri = URI.create(base + path);
			if (uri.getHost() == null || uri.getHost().isBlank()) {
				return null;
			}
			return uri;
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}

	private static long elapsedMs(long startedNanos) {
		return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
	}
}

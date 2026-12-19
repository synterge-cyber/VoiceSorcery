package dev.voicesorcery.voice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.jetbrains.annotations.Nullable;

/**
 * Blocking client for a whisper.cpp-compatible HTTP server. Calls are made
 * from the voice worker executor, never from the Minecraft server thread.
 *
 * <p>Inference uses multipart {@code POST /inference} with a WAV file, a
 * per-request prompt and JSON output. Readiness uses {@code GET /health}.
 */
public final class VoiceBackendClient {
	public record Transcription(boolean success, String text, String errorCode, long latencyMs) {
		public static Transcription failure(String errorCode, long latencyMs) {
			return new Transcription(false, "", errorCode, latencyMs);
		}
	}

	private final HttpClient http;

	public VoiceBackendClient() {
		this.http = HttpClient.newBuilder()
				.connectTimeout(Duration.ofMillis(700))
				.version(HttpClient.Version.HTTP_1_1)
				.build();
	}

	public boolean health(String baseUrl) {
		URI uri = endpoint(baseUrl, "/health");
		if (uri == null) {
			return false;
		}
		try {
			HttpRequest request = HttpRequest.newBuilder(uri)
					.timeout(Duration.ofMillis(700))
					.GET()
					.build();
			HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
			return response.statusCode() >= 200 && response.statusCode() < 300;
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return false;
		} catch (IOException | RuntimeException exception) {
			return false;
		}
	}

	public Transcription transcribe(String baseUrl, byte[] wav, @Nullable String prompt, int timeoutMs) {
		long started = System.nanoTime();
		URI uri = endpoint(baseUrl, "/inference");
		if (uri == null) {
			return Transcription.failure("backend_unconfigured", elapsedMs(started));
		}
		try {
			String boundary = "----VoiceSorcery" + UUID.randomUUID().toString().replace("-", "");
			byte[] body = multipart(boundary, wav, prompt);
			HttpRequest request = HttpRequest.newBuilder(uri)
					.timeout(Duration.ofMillis(Math.max(250, timeoutMs)))
					.header("Content-Type", "multipart/form-data; boundary=" + boundary)
					.POST(HttpRequest.BodyPublishers.ofByteArray(body))
					.build();
			HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			long latencyMs = elapsedMs(started);
			if (response.statusCode() < 200 || response.statusCode() >= 300) {
				return Transcription.failure("backend_error", latencyMs);
			}
			JsonElement parsed = JsonParser.parseString(response.body());
			if (!parsed.isJsonObject()) {
				return Transcription.failure("backend_error", latencyMs);
			}
			JsonObject object = parsed.getAsJsonObject();
			if (object.has("error")) {
				return Transcription.failure("backend_error", latencyMs);
			}
			String text = object.has("text") && !object.get("text").isJsonNull()
					? object.get("text").getAsString()
					: "";
			return new Transcription(true, text, "", latencyMs);
		} catch (java.net.http.HttpTimeoutException exception) {
			return Transcription.failure("timeout", elapsedMs(started));
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return Transcription.failure("interrupted", elapsedMs(started));
		} catch (IOException | RuntimeException exception) {
			return Transcription.failure("backend_error", elapsedMs(started));
		}
	}

	private static byte[] multipart(String boundary, byte[] wav, @Nullable String prompt) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream((wav == null ? 0 : wav.length) + 512);
		write(out, "--" + boundary + "\r\n");
		write(out, "Content-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\n");
		write(out, "Content-Type: audio/wav\r\n\r\n");
		out.write(wav == null ? new byte[0] : wav);
		write(out, "\r\n");
		field(out, boundary, "response_format", "json");
		field(out, boundary, "temperature", "0.0");
		field(out, boundary, "temperature_inc", "0.0");
		field(out, boundary, "language", "en");
		if (prompt != null && !prompt.isBlank()) {
			String capped = prompt.length() > 1000 ? prompt.substring(0, 1000) : prompt;
			field(out, boundary, "prompt", capped);
		}
		write(out, "--" + boundary + "--\r\n");
		return out.toByteArray();
	}

	private static void field(ByteArrayOutputStream out, String boundary, String name, String value)
			throws IOException {
		write(out, "--" + boundary + "\r\n");
		write(out, "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n");
		out.write(value.getBytes(StandardCharsets.UTF_8));
		write(out, "\r\n");
	}

	private static void write(ByteArrayOutputStream out, String value) throws IOException {
		out.write(value.getBytes(StandardCharsets.UTF_8));
	}

	private static @Nullable URI endpoint(String baseUrl, String path) {
		if (baseUrl == null || baseUrl.isBlank()) {
			return null;
		}
		String base = baseUrl.trim();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		if (!base.startsWith("http://") && !base.startsWith("https://")) {
			return null;
		}
		try {
			return URI.create(base + path);
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}

	private static long elapsedMs(long startedNanos) {
		return Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L);
	}
}

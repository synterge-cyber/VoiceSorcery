package dev.voicesorcery.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

class VoiceBackendClientTest {
	@Test
	void healthAndMultipartInferenceMatchWhisperCppProtocol() throws IOException {
		AtomicReference<String> requestBody = new AtomicReference<>("");
		AtomicReference<String> requestContentType = new AtomicReference<>("");
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/health", exchange -> {
			byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.createContext("/inference", exchange -> {
			requestContentType.set(exchange.getRequestHeaders().getFirst("Content-Type"));
			requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
			byte[] body = "{\"text\":\" Ember, Flick. \"}".getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		try {
			String base = "http://127.0.0.1:" + server.getAddress().getPort();
			VoiceBackendClient client = new VoiceBackendClient();
			assertTrue(client.health(base));
			byte[] wav = VoiceAudio.wavFromPcm16(VoiceAudio.pcm16FromShorts(new short[] { 1, 2, 3, 4 }), 16_000);
			VoiceBackendClient.Transcription result = client.transcribe(base, wav, "ember flick, gale ward", 2_000);
			assertTrue(result.success());
			assertEquals(" Ember, Flick. ", result.text());
			assertTrue(requestContentType.get().startsWith("multipart/form-data; boundary="));
			String body = requestBody.get();
			assertTrue(body.contains("name=\"file\"; filename=\"audio.wav\""));
			assertTrue(body.contains("Content-Type: audio/wav"));
			assertTrue(body.contains("RIFF"));
			assertTrue(body.contains("name=\"response_format\"\r\n\r\njson"));
			assertTrue(body.contains("name=\"temperature\"\r\n\r\n0.0"));
			assertTrue(body.contains("name=\"temperature_inc\"\r\n\r\n0.0"));
			assertTrue(body.contains("name=\"language\"\r\n\r\nen"));
			assertTrue(body.contains("name=\"prompt\"\r\n\r\nember flick, gale ward"));
			assertFalse(body.contains("name=\"unexpected\""));
			assertFalse(client.health("not-a-url"));
		} finally {
			server.stop(0);
		}
	}
}

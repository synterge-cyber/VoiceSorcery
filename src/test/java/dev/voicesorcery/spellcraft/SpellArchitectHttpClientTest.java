package dev.voicesorcery.spellcraft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

class SpellArchitectHttpClientTest {
	private static HttpServer startServer() throws IOException {
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setExecutor(Executors.newCachedThreadPool(runnable -> {
			Thread thread = new Thread(runnable, "stub-http");
			thread.setDaemon(true);
			return thread;
		}));
		server.start();
		return server;
	}

	private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
			throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

	@Test
	void listModelsHealthAndChatMatchOpenAiCompatibleProtocol() throws IOException {
		HttpServer server = startServer();
		AtomicReference<String> chatBody = new AtomicReference<>("");
		server.createContext("/v1/models", exchange -> respond(exchange, 200,
				"{\"object\":\"list\",\"data\":[{\"id\":\"local-spell-7b\"},{\"id\":\"unused-model\"}]}"));
		server.createContext("/v1/chat/completions", exchange -> {
			chatBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			respond(exchange, 200,
					"{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"candidates\\\":[]}\"}}]}");
		});
		try {
			String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
			SpellArchitectHttpClient client = new SpellArchitectHttpClient();
			assertTrue(client.health(base, 1000));
			SpellArchitectHttpClient.ModelList models = client.listModels(base + "/", 1000);
			assertTrue(models.success());
			assertEquals(List.of("local-spell-7b", "unused-model"), models.models());
			SpellArchitectHttpClient.ChatResult result = client.chat(
					new SpellArchitectHttpClient.ChatRequest(base, "local-spell-7b", "make a fire dart", 512, 1000));
			assertTrue(result.success());
			assertEquals("{\"candidates\":[]}", result.content());
			JsonObject request = JsonParser.parseString(chatBody.get()).getAsJsonObject();
			assertEquals("local-spell-7b", request.get("model").getAsString());
			assertEquals(512, request.get("max_tokens").getAsInt());
			assertFalse(request.get("stream").getAsBoolean());
			assertEquals("make a fire dart",
					request.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void malformedResponsesAreBadResponseAndHttpErrorsAreClassified() throws IOException {
		HttpServer server = startServer();
		server.createContext("/bad/models", exchange -> respond(exchange, 200, "not json"));
		server.createContext("/bad/chat/completions", exchange -> respond(exchange, 200, "{\"choices\":[]}"));
		server.createContext("/busy/chat/completions", exchange -> respond(exchange, 503, "{}"));
		server.createContext("/limit/chat/completions", exchange -> respond(exchange, 429, "{}"));
		server.createContext("/down/chat/completions", exchange -> respond(exchange, 500, "{}"));
		server.createContext("/slow/chat/completions", exchange -> {
			try {
				Thread.sleep(500);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
			respond(exchange, 200, "{}");
		});
		server.createContext("/large/models", exchange -> respond(exchange, 200,
				"{\"data\":\"" + "x".repeat(SpellArchitectHttpClient.MAX_RESPONSE_BYTES + 10) + "\"}"));
		try {
			String root = "http://127.0.0.1:" + server.getAddress().getPort();
			SpellArchitectHttpClient client = new SpellArchitectHttpClient();
			assertFalse(client.health(root + "/bad", 1000));
			assertEquals("bad_response", client.listModels(root + "/bad", 1000).errorCode());
			SpellArchitectHttpClient.ChatResult bad = client.chat(
					new SpellArchitectHttpClient.ChatRequest(root + "/bad", "m", "p", 128, 1000));
			assertFalse(bad.success());
			assertEquals("bad_response", bad.errorCode());
			assertEquals("busy", client.chat(new SpellArchitectHttpClient.ChatRequest(root + "/busy", "m", "p",
					128, 1000)).errorCode());
			assertEquals("busy", client.chat(new SpellArchitectHttpClient.ChatRequest(root + "/limit", "m", "p",
					128, 1000)).errorCode());
			assertEquals("unavailable", client.chat(new SpellArchitectHttpClient.ChatRequest(root + "/down", "m",
					"p", 128, 1000)).errorCode());
			assertEquals("timeout", client.chat(new SpellArchitectHttpClient.ChatRequest(root + "/slow", "m", "p",
					128, 120)).errorCode());
			assertEquals("bad_response", client.listModels(root + "/large", 1000).errorCode());
			assertEquals("unavailable", client.chat(new SpellArchitectHttpClient.ChatRequest("not-a-url", "m", "p",
					128, 1000)).errorCode());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void cancelledChatAbortsInFlightGenerationPromptly() throws IOException {
		HttpServer server = startServer();
		server.createContext("/slow/chat/completions", exchange -> {
			try {
				Thread.sleep(1500);
			} catch (InterruptedException ignored) {
				Thread.currentThread().interrupt();
			}
			try {
				respond(exchange, 200, "{\"choices\":[{\"message\":{\"content\":\"{}\"}}]}");
			} catch (IOException ignored) {
				// The cancelled client closed the connection before completion.
			}
		});
		try {
			String root = "http://127.0.0.1:" + server.getAddress().getPort();
			SpellArchitectHttpClient client = new SpellArchitectHttpClient();
			AtomicBoolean cancelled = new AtomicBoolean(false);
			Thread cancelTrigger = new Thread(() -> {
				try {
					Thread.sleep(80);
				} catch (InterruptedException ignored) {
					Thread.currentThread().interrupt();
					return;
				}
				cancelled.set(true);
			}, "cancel-trigger");
			cancelTrigger.setDaemon(true);
			cancelTrigger.start();
			long started = System.nanoTime();
			SpellArchitectHttpClient.ChatResult result = client.chat(
					new SpellArchitectHttpClient.ChatRequest(root + "/slow", "m", "p", 128, 5000),
					cancelled::get);
			long elapsedMs = (System.nanoTime() - started) / 1_000_000L;
			assertFalse(result.success());
			assertEquals("cancelled", result.errorCode());
			assertTrue(elapsedMs < 1000L, "cancellation should abort HTTP promptly, took " + elapsedMs + "ms");
		} finally {
			server.stop(0);
		}
	}

	@Test
	void connectionRefusedAndInvalidUrlAreUnavailable() throws IOException {
		String endpoint = "http://127.0.0.1:1/v1";
		SpellArchitectHttpClient client = new SpellArchitectHttpClient();
		SpellArchitectHttpClient.ModelList models = client.listModels(endpoint, 300);
		assertFalse(models.success());
		assertEquals("unavailable", models.errorCode());
		SpellArchitectHttpClient.ChatResult chat = client.chat(
				new SpellArchitectHttpClient.ChatRequest(endpoint, "m", "p", 128, 300));
		assertFalse(chat.success());
		assertEquals("unavailable", chat.errorCode());
		assertFalse(client.health("ftp://127.0.0.1:9935/v1", 300));
	}
}

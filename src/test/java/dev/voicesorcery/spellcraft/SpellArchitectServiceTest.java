package dev.voicesorcery.spellcraft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.SpellArchitectResultS2C.CandidateView;
import dev.voicesorcery.network.SpellArchitectResultS2C.Status;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

class SpellArchitectServiceTest {
	private static final Gson GSON = new Gson();
	private static final Set<Identifier> ALL_WORDS = WordRegistry.allIds();

	private record Delivery(UUID playerId, int requestId, SpellArchitectProcessor.Result result) {
	}

	private static final class StubModel implements AutoCloseable {
		final HttpServer server;
		final AtomicBoolean modelsAvailable = new AtomicBoolean(true);
		final AtomicBoolean modelsEmpty = new AtomicBoolean(false);
		final AtomicReference<String> modelId = new AtomicReference<>("discovered-model");
		final AtomicInteger modelCalls = new AtomicInteger();
		final AtomicInteger chatCalls = new AtomicInteger();
		final List<String> prompts = Collections.synchronizedList(new ArrayList<>());
		final AtomicReference<String> lastChatRequest = new AtomicReference<>("");
		final AtomicReference<IntFunction<String>> responder = new AtomicReference<>(
				call -> validFlickResponse("Frost Dart"));
		volatile CountDownLatch responseGate;
		volatile CountDownLatch chatStarted;
		volatile long chatDelayMs;

		StubModel() throws IOException {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(runnable -> {
				Thread thread = new Thread(runnable, "spellcraft-stub");
				thread.setDaemon(true);
				return thread;
			}));
			server.createContext("/v1/models", exchange -> {
				modelCalls.incrementAndGet();
				if (!modelsAvailable.get()) {
					respond(exchange, 503, "{}");
					return;
				}
				String id = modelsEmpty.get() ? "" : "{\"id\":" + GSON.toJson(modelId.get()) + "}";
				respond(exchange, 200, "{\"data\":[" + id + "]}");
			});
			server.createContext("/v1/chat/completions", exchange -> {
				String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
				int call = chatCalls.incrementAndGet();
				lastChatRequest.set(body);
				String prompt = "";
				try {
					prompt = JsonParser.parseString(body).getAsJsonObject().getAsJsonArray("messages")
							.get(0).getAsJsonObject().get("content").getAsString();
				} catch (RuntimeException ignored) {
				}
				prompts.add(prompt);
				CountDownLatch started = chatStarted;
				if (started != null) {
					started.countDown();
				}
				CountDownLatch gate = responseGate;
				if (gate != null) {
					try {
						gate.await(5, TimeUnit.SECONDS);
					} catch (InterruptedException exception) {
						Thread.currentThread().interrupt();
					}
				}
				long delay = chatDelayMs;
				if (delay > 0) {
					try {
						Thread.sleep(delay);
					} catch (InterruptedException exception) {
						Thread.currentThread().interrupt();
					}
				}
				String content = responder.get().apply(call);
				if (content == null) {
					respond(exchange, 500, "{}");
					return;
				}
				JsonObject message = new JsonObject();
				message.addProperty("role", "assistant");
				message.addProperty("content", content);
				JsonObject choice = new JsonObject();
				choice.add("message", message);
				JsonObject envelope = new JsonObject();
				com.google.gson.JsonArray choices = new com.google.gson.JsonArray();
				choices.add(choice);
				envelope.add("choices", choices);
				respond(exchange, 200, GSON.toJson(envelope));
			});
			server.start();
		}

		String endpoint() {
			return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
		}

		void resetBlocking() {
			responseGate = new CountDownLatch(1);
			chatStarted = new CountDownLatch(1);
		}

		void release() {
			CountDownLatch gate = responseGate;
			if (gate != null) {
				gate.countDown();
			}
		}

		@Override
		public void close() {
			release();
			server.stop(0);
		}

		private static void respond(HttpExchange exchange, int status, String body) throws IOException {
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		}
	}

	private static String validFlickResponse(String name) {
		return "{\"candidates\":[{\"recipeId\":\"flick\",\"name\":" + GSON.toJson(name)
				+ ",\"knobs\":{\"effect\":\"voicesorcery:rime\",\"radius\":2.0},\"assumptions\":[\"Slow uses Rime.\"],"
				+ "\"unsupportedRequests\":[\"No permanent freeze.\"]}]}";
	}

	private static String meteorResponse() {
		return "{\"candidates\":[{\"recipeId\":\"meteor_storm\",\"name\":\"Meteor\",\"knobs\":{},"
				+ "\"assumptions\":[],\"unsupportedRequests\":[]}]}";
	}

	private static ServerConfig configFor(StubModel stub) {
		ServerConfig config = new ServerConfig();
		config.spellcraftLlm.endpoint = stub.endpoint();
		config.spellcraftLlm.model = "";
		config.spellcraftLlm.requestTimeoutMs = 2000;
		config.spellcraftLlm.maxConcurrentRequests = 1;
		config.spellcraftLlm.maxQueuedRequests = 2;
		config.spellcraftLlm.maxPromptChars = 800;
		config.spellcraftLlm.maxCandidates = 2;
		config.spellcraftLlm.maxRevisionPasses = 2;
		config.spellcraftLlm.maxOutputTokens = 1200;
		config.spellcraftLlm.healthIntervalMs = 60000;
		return config;
	}

	private static SpellArchitectPlayerSnapshot snapshot(ServerConfig config, WandTier tier,
			Set<Identifier> known, Set<String> existingNames) {
		ProficiencyProfile profile = ProficiencyService.profile(tier, 6, 3, config);
		return new SpellArchitectPlayerSnapshot(tier, known, Set.of(), profile, config, true, false, true,
				99, 999, 20.0, 20.0, existingNames);
	}

	private static SpellArchitectContext context(String prompt, Set<Identifier> known, WandTier tier,
			ServerConfig config) {
		ProficiencyProfile profile = ProficiencyService.profile(tier, 6, 3, config);
		return new SpellArchitectContext(prompt, List.copyOf(known), tier, profile, config);
	}

	private static SpellArchitectRuntime runtime(AtomicReference<ServerConfig> configRef, List<Delivery> deliveries,
			AtomicBoolean guard, AtomicLong clock, List<String> logs) {
		return new SpellArchitectRuntime(
				new SpellArchitectHttpClient(),
				configRef::get,
				clock::get,
				Runnable::run,
				(playerId, token) -> guard.get(),
				(playerId, requestId, result) -> deliveries.add(new Delivery(playerId, requestId, result)),
				logs::add
		);
	}

	private static boolean waitUntil(BooleanSupplier condition, long timeoutMs) {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
		while (System.nanoTime() < deadline) {
			if (condition.getAsBoolean()) {
				return true;
			}
			try {
				Thread.sleep(10);
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
		return condition.getAsBoolean();
	}

	@Test
	void modelDiscoveryValidResponseAndNoPromptLogging() throws Exception {
		try (StubModel stub = new StubModel()) {
			ServerConfig config = configFor(stub);
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			AtomicBoolean guard = new AtomicBoolean(true);
			AtomicLong clock = new AtomicLong(1_000_000_000L);
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, guard, clock, logs);
			try {
				runtime.start();
				runtime.pollHealth();
				assertTrue(runtime.isReachable());
				assertEquals("discovered-model", runtime.discoveredModel());
				assertEquals(SpellArchitectRuntime.DETAIL_READY, runtime.statusDetailKey());
				UUID player = UUID.randomUUID();
				SpellArchitectRuntime.SubmitDecision decision = runtime.submit(new SpellArchitectRuntime.Request(
						player, 5, "session", context("A frost dart SECRET_PROMPT_MARKER", ALL_WORDS,
								WandTier.MASTERS, config), snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertTrue(decision.accepted(), decision.toString());
				assertTrue(waitUntil(() -> !deliveries.isEmpty(), 3000));
				Delivery delivery = deliveries.get(0);
				assertEquals(Status.SUCCESS, delivery.result().status());
				assertEquals(5, delivery.requestId());
				assertEquals(1, delivery.result().candidates().size());
				CandidateView candidate = delivery.result().candidates().get(0);
				assertEquals("flick", candidate.recipeId());
				assertEquals("Frost Dart", candidate.name());
				assertEquals("voicesorcery:rime", candidate.knobs().get("effect"));
				assertEquals(2.0, candidate.knobs().get("radius"));
				assertEquals(List.of("Slow uses Rime."), candidate.assumptions());
				assertEquals(List.of("No permanent freeze."), candidate.unsupportedRequests());
				JsonObject request = JsonParser.parseString(stub.lastChatRequest.get()).getAsJsonObject();
				assertEquals("discovered-model", request.get("model").getAsString());
				assertTrue(stub.prompts.get(0).contains("A frost dart SECRET_PROMPT_MARKER"));
				assertTrue(stub.prompts.get(0).contains("recipeId=flick"));
				for (String line : logs) {
					assertFalse(line.contains("SECRET_PROMPT_MARKER"), "prompt must not be logged");
					assertFalse(line.contains("Frost Dart"), "response must not be logged");
					assertFalse(line.contains("Slow uses Rime"), "assumptions must not be logged");
				}
			} finally {
				runtime.stop();
			}
		}
	}

	@Test
	void schemaRepairRetriesMalformedAndUnknownRecipeResponses() throws Exception {
		try (StubModel stub = new StubModel()) {
			stub.responder.set(call -> switch (call) {
				case 1 -> "{not-json";
				case 2 -> "{\"candidates\":[{\"recipeId\":\"missing_recipe\",\"knobs\":{}}]}";
				default -> validFlickResponse("Frost Dart");
			});
			ServerConfig config = configFor(stub);
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.start();
				runtime.submit(new SpellArchitectRuntime.Request(UUID.randomUUID(), 8, "session",
						context("A frost dart", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertTrue(waitUntil(() -> !deliveries.isEmpty(), 3000));
				assertEquals(Status.SUCCESS, deliveries.get(0).result().status());
				assertEquals(3, stub.chatCalls.get());
				assertTrue(stub.prompts.get(1).contains("invalid_json"));
				assertTrue(stub.prompts.get(2).contains("recipeId:unknown_recipe"));
				assertTrue(stub.prompts.get(2).length() < 24000, "promptLen=" + stub.prompts.get(2).length());
			} finally {
				runtime.stop();
			}
		}
	}

	@Test
	void previewErrorTriggersCompactedRepairAndMaxPassExhaustionFailsBounded() throws Exception {
		try (StubModel stub = new StubModel()) {
			stub.responder.set(call -> call == 1 ? meteorResponse() : validFlickResponse("Fire Dart"));
			ServerConfig config = configFor(stub);
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.start();
				runtime.submit(new SpellArchitectRuntime.Request(UUID.randomUUID(), 9, "session",
						context("A fire dart", ALL_WORDS, WandTier.ADEPT, config),
						snapshot(config, WandTier.ADEPT, ALL_WORDS, Set.of())));
				assertTrue(waitUntil(() -> !deliveries.isEmpty(), 3000));
				assertEquals(Status.SUCCESS, deliveries.get(0).result().status(), deliveries.get(0).result().toString());
				assertEquals(2, stub.chatCalls.get());
				String repairPrompt = stub.prompts.get(1);
				assertTrue(repairPrompt.contains("preview:masters_required"), repairPrompt);
				assertTrue(repairPrompt.contains("requiredTier=masters"), repairPrompt);
				assertFalse(repairPrompt.contains("voicesorcery.table.reason.masters_required"));
			} finally {
				runtime.stop();
			}
		}
		try (StubModel stub = new StubModel()) {
			stub.responder.set(call -> meteorResponse());
			ServerConfig config = configFor(stub);
			config.spellcraftLlm.maxRevisionPasses = 1;
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.start();
				runtime.submit(new SpellArchitectRuntime.Request(UUID.randomUUID(), 10, "session",
						context("Meteor storm", ALL_WORDS, WandTier.ADEPT, config),
						snapshot(config, WandTier.ADEPT, ALL_WORDS, Set.of())));
				assertTrue(waitUntil(() -> !deliveries.isEmpty(), 3000));
				SpellArchitectProcessor.Result result = deliveries.get(0).result();
				assertEquals(Status.INVALID, result.status());
				assertTrue(result.candidates().isEmpty());
				assertEquals(2, stub.chatCalls.get());
				assertFalse(result.detailKey().isBlank());
				assertTrue(result.detailKey().length() <= 200);
				assertTrue(result.detailKey().contains("preview:masters_required"));
				assertTrue(result.lastReason().length() <= 200);
			} finally {
				runtime.stop();
			}
		}
	}

	@Test
	void timeoutConnectionRefusedAndDisabledConfigBehavior() throws Exception {
		try (StubModel stub = new StubModel()) {
			ServerConfig config = configFor(stub);
			config.spellcraftLlm.requestTimeoutMs = 200;
			stub.chatDelayMs = 700;
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.start();
				runtime.submit(new SpellArchitectRuntime.Request(UUID.randomUUID(), 11, "session",
						context("Slow model", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertTrue(waitUntil(() -> !deliveries.isEmpty(), 3000));
				assertEquals(Status.TIMEOUT, deliveries.get(0).result().status());
				assertEquals(SpellArchitectProcessor.DETAIL_TIMEOUT, deliveries.get(0).result().detailKey());
			} finally {
				runtime.stop();
			}
		}
		ServerConfig offline = new ServerConfig();
		offline.spellcraftLlm.endpoint = "http://127.0.0.1:1/v1";
		offline.spellcraftLlm.model = "configured";
		offline.spellcraftLlm.requestTimeoutMs = 500;
		AtomicReference<ServerConfig> offlineRef = new AtomicReference<>(offline);
		List<Delivery> offlineDeliveries = Collections.synchronizedList(new ArrayList<>());
		List<String> logs = new CopyOnWriteArrayList<>();
		SpellArchitectRuntime offlineRuntime = runtime(offlineRef, offlineDeliveries, new AtomicBoolean(true),
				new AtomicLong(1_000_000_000L), logs);
		try {
			offlineRuntime.start();
			offlineRuntime.pollHealth();
			assertFalse(offlineRuntime.isReachable());
			assertEquals(SpellArchitectRuntime.DETAIL_OFFLINE, offlineRuntime.statusDetailKey());
			offlineRuntime.submit(new SpellArchitectRuntime.Request(UUID.randomUUID(), 12, "session",
					context("Offline", ALL_WORDS, WandTier.MASTERS, offline),
					snapshot(offline, WandTier.MASTERS, ALL_WORDS, Set.of())));
			assertTrue(waitUntil(() -> !offlineDeliveries.isEmpty(), 3000));
			assertEquals(Status.UNAVAILABLE, offlineDeliveries.get(0).result().status());
			for (String line : logs) {
				assertFalse(line.contains("Offline"), "prompt must not be logged");
			}
		} finally {
			offlineRuntime.stop();
		}

		try (StubModel stub = new StubModel()) {
			ServerConfig disabled = configFor(stub);
			disabled.spellcraftLlm.enabled = false;
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(disabled);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> disabledLogs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), disabledLogs);
			try {
				runtime.start();
				runtime.pollHealth();
				assertFalse(runtime.isReachable());
				assertEquals(SpellArchitectRuntime.DETAIL_DISABLED, runtime.statusDetailKey());
				SpellArchitectRuntime.SubmitDecision decision = runtime.submit(new SpellArchitectRuntime.Request(
						UUID.randomUUID(), 13, "session",
						context("Disabled", ALL_WORDS, WandTier.MASTERS, disabled),
						snapshot(disabled, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertEquals(SpellArchitectRuntime.SubmitStatus.DISABLED, decision.status());
				assertEquals(SpellArchitectRuntime.DETAIL_DISABLED, decision.detailKey());
				assertEquals(0, stub.modelCalls.get());
				assertEquals(0, stub.chatCalls.get());
				assertTrue(deliveries.isEmpty());
			} finally {
				runtime.stop();
			}
		}
	}

	@Test
	void queueFullAndDuplicateInFlightReturnBusy() throws Exception {
		try (StubModel stub = new StubModel()) {
			stub.resetBlocking();
			ServerConfig config = configFor(stub);
			config.spellcraftLlm.maxConcurrentRequests = 1;
			config.spellcraftLlm.maxQueuedRequests = 0;
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.start();
				UUID player1 = UUID.randomUUID();
				UUID player2 = UUID.randomUUID();
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(player1, 21, "session",
						context("First", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(stub.chatStarted.await(2, TimeUnit.SECONDS));
				SpellArchitectRuntime.SubmitDecision full = runtime.submit(new SpellArchitectRuntime.Request(
						player2, 22, "session",
						context("Second", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertEquals(SpellArchitectRuntime.SubmitStatus.BUSY, full.status());
				assertEquals(SpellArchitectRuntime.DETAIL_BUSY, full.detailKey());
				SpellArchitectRuntime.SubmitDecision duplicate = runtime.submit(new SpellArchitectRuntime.Request(
						player1, 23, "session",
						context("Duplicate", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertEquals(SpellArchitectRuntime.SubmitStatus.BUSY, duplicate.status());
				stub.release();
				assertTrue(waitUntil(() -> !deliveries.isEmpty(), 3000));
				assertEquals(Status.SUCCESS, deliveries.get(0).result().status());
				assertEquals(player1, deliveries.get(0).playerId());
			} finally {
				stub.release();
				runtime.stop();
			}
		}
	}

	@Test
	void cancellationOfRunningAndQueuedWorkDiscardsResultsAndDisconnectCleansUp() throws Exception {
		try (StubModel stub = new StubModel()) {
			stub.resetBlocking();
			ServerConfig config = configFor(stub);
			config.spellcraftLlm.maxConcurrentRequests = 1;
			config.spellcraftLlm.maxQueuedRequests = 1;
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.start();
				UUID running = UUID.randomUUID();
				UUID queued = UUID.randomUUID();
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(running, 31, "session",
						context("Running", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(stub.chatStarted.await(2, TimeUnit.SECONDS));
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(queued, 32, "session",
						context("Queued", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(runtime.cancel(queued, 32));
				assertFalse(runtime.cancel(queued, 999));
				stub.release();
				assertTrue(waitUntil(() -> runtime.activeRequestCount() == 0, 3000));
				assertEquals(1, deliveries.size());
				assertEquals(31, deliveries.get(0).requestId());
				assertEquals(1, stub.chatCalls.get(), "queued cancelled request must not run");

				// Running cancellation discards the completed HTTP result.
				deliveries.clear();
				stub.resetBlocking();
				UUID cancelledRunning = UUID.randomUUID();
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(cancelledRunning, 33, "session",
						context("Cancel running", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(stub.chatStarted.await(2, TimeUnit.SECONDS));
				assertTrue(runtime.cancel(cancelledRunning, 33));
				stub.release();
				assertFalse(waitUntil(() -> !deliveries.isEmpty(), 300));

				// Disconnect cleanup drops in-flight work silently.
				stub.resetBlocking();
				UUID disconnected = UUID.randomUUID();
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(disconnected, 34, "session",
						context("Disconnect", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(stub.chatStarted.await(2, TimeUnit.SECONDS));
				runtime.onPlayerDisconnect(disconnected);
				assertEquals(0, runtime.activeRequestCount());
				stub.release();
				assertFalse(waitUntil(() -> !deliveries.isEmpty(), 300));
			} finally {
				stub.release();
				runtime.stop();
			}
		}
	}

	@Test
	void eligibilityRecheckDropsResultAfterLeavingTable() throws Exception {
		try (StubModel stub = new StubModel()) {
			stub.resetBlocking();
			ServerConfig config = configFor(stub);
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			AtomicBoolean eligible = new AtomicBoolean(true);
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, eligible,
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.start();
				UUID player = UUID.randomUUID();
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(player, 41, "session-A",
						context("Left table", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(stub.chatStarted.await(2, TimeUnit.SECONDS));
				eligible.set(false);
				stub.release();
				assertTrue(waitUntil(() -> runtime.activeRequestCount() == 0, 3000));
				assertTrue(deliveries.isEmpty(), "result must be dropped when session/authoring eligibility changed");
			} finally {
				stub.release();
				runtime.stop();
			}
		}
	}

	@Test
	void rateLimitIsPerPlayerAndResetsWithClock() throws Exception {
		try (StubModel stub = new StubModel()) {
			ServerConfig config = configFor(stub);
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			AtomicLong clock = new AtomicLong(1_000_000_000L);
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true), clock, logs);
			try {
				runtime.start();
				UUID player = UUID.randomUUID();
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(player, 51, "session",
						context("First", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(waitUntil(() -> deliveries.size() == 1, 3000));
				SpellArchitectRuntime.SubmitDecision limited = runtime.submit(new SpellArchitectRuntime.Request(
						player, 52, "session",
						context("Second", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertEquals(SpellArchitectRuntime.SubmitStatus.RATE_LIMITED, limited.status());
				assertEquals(SpellArchitectRuntime.DETAIL_RATE_LIMITED, limited.detailKey());
				clock.addAndGet(SpellArchitectRuntime.RATE_LIMIT_NANOS + 1L);
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(player, 53, "session",
						context("Third", ALL_WORDS, WandTier.MASTERS, config),
						snapshot(config, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(waitUntil(() -> deliveries.size() == 2, 3000));
			} finally {
				runtime.stop();
			}
		}
	}

	@Test
	void healthTransitionsAreLoggedOnlyOnChangeAndDiscoveryRefreshes() throws Exception {
		try (StubModel stub = new StubModel()) {
			ServerConfig config = configFor(stub);
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(config);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true),
					new AtomicLong(1_000_000_000L), logs);
			try {
				runtime.pollHealth();
				assertTrue(runtime.isReachable());
				assertEquals("discovered-model", runtime.discoveredModel());
				assertEquals(1, logs.size());
				assertTrue(logs.get(0).contains("available"));

				stub.modelsAvailable.set(false);
				runtime.pollHealth();
				assertFalse(runtime.isReachable());
				assertEquals(SpellArchitectRuntime.DETAIL_OFFLINE, runtime.statusDetailKey());
				assertEquals(2, logs.size());
				assertTrue(logs.get(1).contains("unavailable"));
				runtime.pollHealth();
				assertEquals(2, logs.size(), "repeated failure must not spam transition logs");

				stub.modelsAvailable.set(true);
				stub.modelId.set("new-model");
				runtime.pollHealth();
				assertTrue(runtime.isReachable());
				assertEquals(3, logs.size());
				assertTrue(logs.get(2).contains("available"));
				assertEquals("new-model", runtime.discoveredModel());

				stub.modelsEmpty.set(true);
				runtime.pollHealth();
				assertFalse(runtime.isReachable());
				assertEquals(SpellArchitectRuntime.DETAIL_NO_MODEL, runtime.statusDetailKey());
			} finally {
				runtime.stop();
			}
		}
	}

	@Test
	void reloadReconfiguresEndpointModelCancelsWorkAndDisabledTakesEffect() throws Exception {
		try (StubModel stubA = new StubModel(); StubModel stubB = new StubModel()) {
			ServerConfig configA = configFor(stubA);
			AtomicReference<ServerConfig> configRef = new AtomicReference<>(configA);
			List<Delivery> deliveries = Collections.synchronizedList(new ArrayList<>());
			AtomicLong clock = new AtomicLong(1_000_000_000L);
			List<String> logs = new CopyOnWriteArrayList<>();
			SpellArchitectRuntime runtime = runtime(configRef, deliveries, new AtomicBoolean(true), clock, logs);
			try {
				runtime.start();
				runtime.pollHealth();
				assertTrue(runtime.isReachable());
				assertEquals("discovered-model", runtime.discoveredModel());

				stubB.resetBlocking();
				ServerConfig configB = configFor(stubB);
				configB.spellcraftLlm.model = "configured-model";
				configRef.set(configB);
				runtime.reload();
				assertFalse(runtime.isReachable());
				runtime.pollHealth();
				assertTrue(runtime.isReachable());
				assertEquals("", runtime.discoveredModel());

				UUID player = UUID.randomUUID();
				assertTrue(runtime.submit(new SpellArchitectRuntime.Request(player, 61, "session",
						context("Configured model", ALL_WORDS, WandTier.MASTERS, configB),
						snapshot(configB, WandTier.MASTERS, ALL_WORDS, Set.of()))).accepted());
				assertTrue(stubB.chatStarted.await(2, TimeUnit.SECONDS));

				// Reload while active cancels the request and announces CANCELLED.
				ServerConfig disabled = configFor(stubB);
				disabled.spellcraftLlm.enabled = false;
				configRef.set(disabled);
				runtime.reload();
				assertTrue(waitUntil(() -> deliveries.stream().anyMatch(delivery ->
						delivery.result().status() == Status.CANCELLED), 2000));
				assertEquals(0, runtime.activeRequestCount());
				assertFalse(runtime.isReachable());
				assertEquals(SpellArchitectRuntime.DETAIL_DISABLED, runtime.statusDetailKey());
				int modelCallsBefore = stubB.modelCalls.get();
				runtime.pollHealth();
				assertEquals(modelCallsBefore, stubB.modelCalls.get(), "disabled reload must not poll the backend");
				SpellArchitectRuntime.SubmitDecision decision = runtime.submit(new SpellArchitectRuntime.Request(
						UUID.randomUUID(), 62, "session",
						context("Disabled now", ALL_WORDS, WandTier.MASTERS, disabled),
						snapshot(disabled, WandTier.MASTERS, ALL_WORDS, Set.of())));
				assertEquals(SpellArchitectRuntime.SubmitStatus.DISABLED, decision.status());
				stubB.release();
				Thread.sleep(200);
				assertEquals(1, deliveries.size(), "cancelled HTTP result must be discarded");
				assertTrue(stubA.chatCalls.get() == 0);
			} finally {
				stubA.release();
				stubB.release();
				runtime.stop();
			}
		}
	}
}

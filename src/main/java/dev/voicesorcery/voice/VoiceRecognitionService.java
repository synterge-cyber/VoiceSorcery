package dev.voicesorcery.voice;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.VoiceAliasC2S;
import dev.voicesorcery.network.VoiceAliasResultS2C;
import dev.voicesorcery.network.VoiceAudioC2S;
import dev.voicesorcery.network.VoiceResultS2C;
import dev.voicesorcery.network.VoiceStateS2C;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.registry.ModItems;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Host-side voice coordinator. Clients send captured PCM over the game
 * connection; this service validates aliases, calls the local whisper.cpp
 * HTTP endpoint on a bounded worker pool, matches the transcript exactly
 * against the player's currently castable spoken names, and returns one page
 * id or a failure status. No audio is persisted or logged.
 */
public final class VoiceRecognitionService {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery");
	private static final int MIN_AUDIO_BYTES = 3_200; // 100 ms at 16 kHz mono PCM16
	private static final long LATENCY_SAMPLE_FRESHNESS_NANOS = 5_000_000_000L;

	private record LatencySample(long latencyMs, long recordedNanos) {
	}

	private final VoiceBackendClient backend = new VoiceBackendClient();
	private final Map<UUID, LatencySample> lastMatchLatency = new ConcurrentHashMap<>();
	private final AtomicBoolean available = new AtomicBoolean(false);
	private final Object lifecycleLock = new Object();
	private @Nullable MinecraftServer server;
	private @Nullable ThreadPoolExecutor workers;
	private @Nullable ScheduledExecutorService healthScheduler;
	private volatile boolean lastHealthState;

	public void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(this::start);
		ServerLifecycleEvents.SERVER_STOPPING.register(this::stop);
		ServerPlayerEvents.JOIN.register(player -> scheduleSendState(player));
	}

	private void start(MinecraftServer startedServer) {
		ServerConfig.Recognition config = recognition();
		synchronized (lifecycleLock) {
			server = startedServer;
			int concurrency = config.maxConcurrentRequests;
			workers = new ThreadPoolExecutor(
					concurrency,
					concurrency,
					0L,
					TimeUnit.MILLISECONDS,
					config.maxQueuedRequests <= 0
							? new SynchronousQueue<>()
							: new ArrayBlockingQueue<>(config.maxQueuedRequests),
					daemonThreads("voicesorcery-voice-"),
					new ThreadPoolExecutor.AbortPolicy()
			);
			healthScheduler = Executors.newSingleThreadScheduledExecutor(daemonThreads("voicesorcery-voice-health-"));
		}
		available.set(false);
		lastHealthState = false;
		lastMatchLatency.clear();
		int interval = config.healthIntervalMs;
		healthScheduler.scheduleWithFixedDelay(this::checkHealth, 0L, interval, TimeUnit.MILLISECONDS);
		LOGGER.info("Voice recognition service ready (enabled={}, endpoint={})", config.enabled, config.endpoint);
	}

	private void stop(MinecraftServer stoppingServer) {
		synchronized (lifecycleLock) {
			if (healthScheduler != null) {
				healthScheduler.shutdownNow();
				healthScheduler = null;
			}
			if (workers != null) {
				workers.shutdownNow();
				workers = null;
			}
			server = null;
		}
		available.set(false);
		lastHealthState = false;
		lastMatchLatency.clear();
	}

	/** Called after /voicesorcery reload: endpoint/enabled changes apply immediately; health will re-evaluate. */
	public void onConfigReload() {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		runOnServer(current, () -> {
			boolean changed = available.getAndSet(false);
			lastHealthState = false;
			if (changed) {
				broadcastState();
			}
		});
	}

	public boolean isAvailable() {
		ServerConfig.Recognition config = recognition();
		return config.enabled && available.get();
	}

	/**
	 * Returns and clears the server-measured recognition latency of the
	 * player's most recent matched voice attempt. Used by the cast service to
	 * shorten voice-only channel time; a stale sample is ignored.
	 */
	public int consumeRecognitionLatencyMs(@Nullable UUID playerId) {
		if (playerId == null) {
			return 0;
		}
		LatencySample sample = lastMatchLatency.remove(playerId);
		if (sample == null) {
			return 0;
		}
		long ageNanos = System.nanoTime() - sample.recordedNanos();
		if (ageNanos < 0L || ageNanos > LATENCY_SAMPLE_FRESHNESS_NANOS) {
			return 0;
		}
		return (int) Math.max(0L, Math.min(5_000L, sample.latencyMs()));
	}

	private void checkHealth() {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		ServerConfig.Recognition config = recognition();
		boolean ok = config.enabled && backend.health(config.endpoint);
		try {
			current.execute(() -> {
				if (server != current) {
					return;
				}
				boolean changed = available.getAndSet(ok) != ok;
				if (changed) {
					LOGGER.info("Voice backend {} at {}", ok ? "available" : "unavailable", config.endpoint);
					if (ok != lastHealthState) {
						lastHealthState = ok;
						broadcastState();
					}
				} else if (ok != lastHealthState) {
					lastHealthState = ok;
					broadcastState();
				}
			});
		} catch (RejectedExecutionException ignored) {
		}
	}

	public void handleAudio(ServerPlayer player, VoiceAudioC2S payload) {
		if (player == null || payload == null) {
			return;
		}
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		if (!isAvailable()) {
			sendResult(player, payload.requestId(), VoiceResultS2C.Status.UNAVAILABLE, null, 0L);
			return;
		}
		ServerConfig.Recognition config = recognition();
		byte[] pcm = payload.pcm16();
		if (pcm.length < MIN_AUDIO_BYTES || pcm.length % 2 != 0) {
			sendResult(player, payload.requestId(), VoiceResultS2C.Status.NO_MATCH, null, 0L);
			return;
		}
		if (pcm.length > config.maxAudioMs * VoiceAudio.BYTES_PER_SECOND) {
			sendResult(player, payload.requestId(), VoiceResultS2C.Status.ERROR, null, 0L);
			return;
		}

		PlayerProgress progress = ProgressionService.progress(player);
		Map<UUID, String> aliases = activeAliases(player, progress);
		if (aliases.isEmpty()) {
			sendResult(player, payload.requestId(), VoiceResultS2C.Status.NO_ALIAS, null, 0L);
			return;
		}
		Map<String, UUID> byAlias = SpokenNames.byAlias(aliases);
		String prompt = String.join(", ", byAlias.keySet());
		byte[] wav = VoiceAudio.wavFromPcm16(pcm, VoiceAudio.SAMPLE_RATE);
		UUID playerId = player.getUUID();
		int requestId = payload.requestId();
		ThreadPoolExecutor executor = workers;
		if (executor == null) {
			sendResult(player, requestId, VoiceResultS2C.Status.UNAVAILABLE, null, 0L);
			return;
		}
		long enqueuedNanos = System.nanoTime();
		try {
			executor.execute(() -> {
				VoiceBackendClient.Transcription transcription =
						backend.transcribe(config.endpoint, wav, prompt, config.requestTimeoutMs);
				VoiceResultS2C.Status status;
				UUID pageId = null;
				if (!transcription.success()) {
					status = switch (transcription.errorCode()) {
						case "timeout" -> VoiceResultS2C.Status.TIMEOUT;
						case "backend_error", "backend_unconfigured" -> VoiceResultS2C.Status.UNAVAILABLE;
						default -> VoiceResultS2C.Status.ERROR;
					};
				} else {
					pageId = SpokenNames.matchExact(transcription.text(), byAlias);
					status = pageId == null ? VoiceResultS2C.Status.NO_MATCH : VoiceResultS2C.Status.MATCH;
				}
				long latencyMs = Math.max(0L, (System.nanoTime() - enqueuedNanos) / 1_000_000L);
				VoiceResultS2C.Status finalStatus = status;
				UUID finalPageId = pageId;
				if (finalStatus == VoiceResultS2C.Status.MATCH) {
					lastMatchLatency.put(playerId, new LatencySample(latencyMs, System.nanoTime()));
				}
				runOnServer(current, () -> sendResultById(playerId, requestId, finalStatus, finalPageId, latencyMs));
			});
		} catch (RejectedExecutionException exception) {
			sendResult(player, requestId, VoiceResultS2C.Status.BUSY, null, 0L);
		}
	}

	/** Validates and applies a spoken-name edit. Called on the server thread. */
	public void handleAlias(ServerPlayer player, VoiceAliasC2S payload) {
		if (player == null || payload == null || payload.pageId() == null) {
			return;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		UUID pageId = payload.pageId();
		boolean exists = PlayerProgress.CANTRIP_PAGE_ID.equals(pageId)
				? progress.cantripEnrolled()
				: progress.page(pageId) != null;
		if (!exists) {
			sendAliasResult(player, new VoiceAliasResultS2C(pageId, false, "page_not_found", "", ""));
			return;
		}
		String raw = payload.alias() == null ? "" : payload.alias().trim();
		if (raw.isEmpty()) {
			progress.setSpokenAlias(pageId, null);
			sendAliasResult(player, new VoiceAliasResultS2C(pageId, true, "", "", ""));
			sendState(player);
			return;
		}
		SpokenNames.Validation validation = SpokenNames.validate(raw);
		if (!validation.valid()) {
			sendAliasResult(player, new VoiceAliasResultS2C(pageId, false, validation.errorCode(), "", ""));
			return;
		}
		UUID conflict = SpokenNames.conflict(validation.normalized(), progress.spokenAliases(), pageId);
		if (conflict != null) {
			sendAliasResult(player, new VoiceAliasResultS2C(pageId, false, "conflict", "", displayName(progress, conflict)));
			return;
		}
		progress.setSpokenAlias(pageId, validation.normalized());
		sendAliasResult(player, new VoiceAliasResultS2C(pageId, true, "", validation.normalized(), ""));
		sendState(player);
	}

	private Map<UUID, String> activeAliases(ServerPlayer player, PlayerProgress progress) {
		Map<UUID, String> result = new LinkedHashMap<>();
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		int activeCap = balance.caps(tier).attunedPages();
		for (Map.Entry<UUID, String> entry : progress.spokenAliases().entrySet()) {
			UUID pageId = entry.getKey();
			String alias = entry.getValue();
			if (alias == null || alias.isBlank()) {
				continue;
			}
			if (PlayerProgress.CANTRIP_PAGE_ID.equals(pageId)) {
				if (progress.cantripEnrolled()) {
					result.put(pageId, alias);
				}
			} else if (progress.page(pageId) != null && progress.isAttunedActive(pageId, activeCap)) {
				result.put(pageId, alias);
			}
		}
		return result;
	}

	public void sendState(ServerPlayer player) {
		if (player == null) {
			return;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		List<VoiceStateS2C.AliasEntry> entries = new ArrayList<>();
		for (Map.Entry<UUID, String> entry : progress.spokenAliases().entrySet()) {
			UUID id = entry.getKey();
			String alias = entry.getValue();
			if (alias == null || alias.isBlank()) {
				continue;
			}
			boolean exists = PlayerProgress.CANTRIP_PAGE_ID.equals(id)
					? progress.cantripEnrolled()
					: progress.page(id) != null;
			if (exists) {
				entries.add(new VoiceStateS2C.AliasEntry(id, alias));
			}
		}
		ServerPlayNetworking.send(player, new VoiceStateS2C(isAvailable(), entries));
	}

	private void scheduleSendState(ServerPlayer player) {
		MinecraftServer current = server;
		if (current == null || player == null) {
			return;
		}
		runOnServer(current, () -> sendStateById(player.getUUID()));
	}

	private void sendStateById(UUID playerId) {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		ServerPlayer player = current.getPlayerList().getPlayer(playerId);
		if (player != null) {
			sendState(player);
		}
	}

	private void broadcastState() {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		for (ServerPlayer player : current.getPlayerList().getPlayers()) {
			sendState(player);
		}
	}

	private void sendResult(ServerPlayer player, int requestId, VoiceResultS2C.Status status,
			@Nullable UUID pageId, long latencyMs) {
		ServerPlayNetworking.send(player, new VoiceResultS2C(requestId, status, pageId, (int) Math.min(Integer.MAX_VALUE, latencyMs)));
	}

	private void sendResultById(UUID playerId, int requestId, VoiceResultS2C.Status status,
			@Nullable UUID pageId, long latencyMs) {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		ServerPlayer player = current.getPlayerList().getPlayer(playerId);
		if (player != null) {
			sendResult(player, requestId, status, pageId, latencyMs);
		}
	}

	private void sendAliasResult(ServerPlayer player, VoiceAliasResultS2C result) {
		ServerPlayNetworking.send(player, result);
	}

	private static String displayName(PlayerProgress progress, UUID pageId) {
		if (PlayerProgress.CANTRIP_PAGE_ID.equals(pageId)) {
			return "Flick Cantrip";
		}
		var page = progress.page(pageId);
		return page == null || page.displayName().isBlank() ? "another page" : page.displayName();
	}

	private static ServerConfig.Recognition recognition() {
		return VoiceSorcery.serverConfig().voice.recognition;
	}

	private static void runOnServer(MinecraftServer current, Runnable task) {
		try {
			current.execute(task);
		} catch (RejectedExecutionException ignored) {
		}
	}

	private static ThreadFactory daemonThreads(String prefix) {
		AtomicInteger counter = new AtomicInteger();
		return runnable -> {
			Thread thread = new Thread(runnable, prefix + counter.incrementAndGet());
			thread.setDaemon(true);
			return thread;
		};
	}
}

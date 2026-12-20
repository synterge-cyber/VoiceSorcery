package dev.voicesorcery.spellcraft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.SpellArchitectResultS2C.Status;
import dev.voicesorcery.network.SpellArchitectResultS2C;
import dev.voicesorcery.network.SpellArchitectResultS2C.CandidateView;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Testable operational core of the host-local spell architect: bounded daemon
 * worker pool/queue, health polling and model discovery, per-player in-flight
 * tracking, rate limiting, cancellation, disconnect cleanup and delivery
 * guards. It contains no Minecraft player/level references and performs all
 * HTTP calls off the caller thread.
 */
public final class SpellArchitectRuntime {
	public static final long RATE_LIMIT_NANOS = 1_000_000_000L;
	public static final String DETAIL_READY = "voicesorcery.spellcraft.detail.ready";
	public static final String DETAIL_OFFLINE = "voicesorcery.spellcraft.detail.offline";
	public static final String DETAIL_DISABLED = "voicesorcery.spellcraft.detail.disabled";
	public static final String DETAIL_NO_MODEL = "voicesorcery.spellcraft.detail.no_model";
	public static final String DETAIL_BUSY = "voicesorcery.spellcraft.detail.busy";
	public static final String DETAIL_RATE_LIMITED = "voicesorcery.spellcraft.detail.rate_limited";
	public static final String DETAIL_UNAVAILABLE = "voicesorcery.spellcraft.detail.unavailable";

	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery");

	public interface DeliveryGuard {
		boolean stillEligible(UUID playerId, Object sessionToken);
	}

	public interface ResultSink {
		void deliver(UUID playerId, int requestId, SpellArchitectProcessor.Result result);
	}

	public record Request(UUID playerId, int requestId, Object sessionToken, SpellArchitectContext context,
			SpellArchitectPlayerSnapshot snapshot) {
	}

	public enum SubmitStatus {
		ACCEPTED,
		DISABLED,
		BUSY,
		RATE_LIMITED,
		UNAVAILABLE
	}

	public record SubmitDecision(SubmitStatus status, String detailKey) {
		public SubmitDecision {
			status = status == null ? SubmitStatus.UNAVAILABLE : status;
			detailKey = detailKey == null ? "" : detailKey;
		}

		public boolean accepted() {
			return status == SubmitStatus.ACCEPTED;
		}
	}

	private static final class ActiveRequest {
		final Request request;
		final ServerConfig config;
		final String model;
		final long generation;
		final AtomicBoolean cancelled = new AtomicBoolean(false);
		volatile @Nullable Future<?> future;

		ActiveRequest(Request request, ServerConfig config, String model, long generation) {
			this.request = request;
			this.config = config;
			this.model = model;
			this.generation = generation;
		}
	}

	private final SpellArchitectHttpClient backend;
	private final Supplier<ServerConfig> configSupplier;
	private final LongSupplier nanoClock;
	private final Consumer<Runnable> taskDispatcher;
	private final DeliveryGuard deliveryGuard;
	private final ResultSink resultSink;
	private final Consumer<String> transitionLogger;

	private final Object lifecycleLock = new Object();
	private final Object activeLock = new Object();
	private final Map<UUID, ActiveRequest> activeRequests = new HashMap<>();
	private final Map<UUID, Long> lastRequestNanos = new HashMap<>();
	private final AtomicLong generation = new AtomicLong();
	private final AtomicBoolean reachable = new AtomicBoolean(false);
	private final AtomicLong healthGeneration = new AtomicLong();

	private volatile ThreadPoolExecutor workers;
	private volatile ScheduledExecutorService healthScheduler;
	private volatile boolean started;
	private volatile String discoveredModel = "";
	private volatile String healthDetailKey = DETAIL_OFFLINE;
	private volatile Runnable statusListener = () -> {
	};

	public SpellArchitectRuntime(SpellArchitectHttpClient backend, Supplier<ServerConfig> configSupplier,
			LongSupplier nanoClock, Consumer<Runnable> taskDispatcher, DeliveryGuard deliveryGuard,
			ResultSink resultSink) {
		this(backend, configSupplier, nanoClock, taskDispatcher, deliveryGuard, resultSink, LOGGER::info);
	}

	public SpellArchitectRuntime(SpellArchitectHttpClient backend, Supplier<ServerConfig> configSupplier,
			LongSupplier nanoClock, Consumer<Runnable> taskDispatcher, DeliveryGuard deliveryGuard,
			ResultSink resultSink, Consumer<String> transitionLogger) {
		this.backend = backend == null ? new SpellArchitectHttpClient() : backend;
		this.configSupplier = configSupplier == null ? ServerConfig::new : configSupplier;
		this.nanoClock = nanoClock == null ? System::nanoTime : nanoClock;
		this.taskDispatcher = taskDispatcher == null ? Runnable::run : taskDispatcher;
		this.deliveryGuard = deliveryGuard == null ? (playerId, token) -> true : deliveryGuard;
		this.resultSink = resultSink == null ? (playerId, requestId, result) -> {
		} : resultSink;
		this.transitionLogger = transitionLogger == null ? message -> {
		} : transitionLogger;
	}

	public void setStatusListener(@Nullable Runnable listener) {
		this.statusListener = listener == null ? () -> {
		} : listener;
	}

	public void start() {
		synchronized (lifecycleLock) {
			if (started) {
				return;
			}
			started = true;
			long gen = generation.incrementAndGet();
			synchronized (activeLock) {
				activeRequests.clear();
				lastRequestNanos.clear();
			}
			reachable.set(false);
			discoveredModel = "";
			healthDetailKey = DETAIL_OFFLINE;
			configureLocked(safeConfig(), gen);
		}
	}

	public void stop() {
		synchronized (lifecycleLock) {
			started = false;
			generation.incrementAndGet();
			List<ActiveRequest> cancelled;
			synchronized (activeLock) {
				cancelled = new ArrayList<>(activeRequests.values());
				activeRequests.clear();
				lastRequestNanos.clear();
				for (ActiveRequest active : cancelled) {
					active.cancelled.set(true);
					cancelFuture(active);
				}
			}
			shutdownLocked();
			reachable.set(false);
			discoveredModel = "";
			healthDetailKey = DETAIL_OFFLINE;
		}
	}

	/**
	 * Re-reads config: cancels active work, recreates worker/scheduler state from
	 * the new concurrency/queue/health settings, clears discovered model and
	 * health cache, and broadcasts status transitions.
	 */
	public void reload() {
		List<ActiveRequest> cancelled;
		synchronized (lifecycleLock) {
			long gen = generation.incrementAndGet();
			synchronized (activeLock) {
				cancelled = new ArrayList<>(activeRequests.values());
				activeRequests.clear();
				lastRequestNanos.clear();
				for (ActiveRequest active : cancelled) {
					active.cancelled.set(true);
					cancelFuture(active);
				}
			}
			shutdownLocked();
			boolean wasReachable = reachable.getAndSet(false);
			discoveredModel = "";
			ServerConfig cfg = safeConfig();
			boolean enabled = isEnabled(cfg);
			healthDetailKey = enabled ? DETAIL_OFFLINE : DETAIL_DISABLED;
			if (started) {
				configureLocked(cfg, gen);
			}
			if (wasReachable) {
				fireStatus();
			} else {
				fireStatus();
			}
		}
		if (started) {
			for (ActiveRequest active : cancelled) {
				SpellArchitectProcessor.Result failure = new SpellArchitectProcessor.Result(Status.CANCELLED,
						Status.CANCELLED.messageKey(), List.of(), SpellArchitectProcessor.DETAIL_CANCELLED,
						"reloaded");
				dispatch(() -> deliverCancelled(active, failure));
			}
		}
	}

	private void configureLocked(ServerConfig config, long gen) {
		shutdownLocked();
		ServerConfig.SpellcraftLlm llm = llm(config);
		if (llm == null || !llm.enabled) {
			workers = null;
			healthScheduler = null;
			healthDetailKey = DETAIL_DISABLED;
			return;
		}
		int concurrency = Math.max(1, Math.min(8, llm.maxConcurrentRequests));
		int queued = Math.max(0, Math.min(16, llm.maxQueuedRequests));
		ThreadPoolExecutor executor = new ThreadPoolExecutor(
				concurrency,
				concurrency,
				0L,
				TimeUnit.MILLISECONDS,
				queued <= 0 ? new SynchronousQueue<>() : new ArrayBlockingQueue<>(queued),
				daemonThreads("voicesorcery-spellcraft-"),
				new ThreadPoolExecutor.AbortPolicy()
		);
		workers = executor;
		ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
				daemonThreads("voicesorcery-spellcraft-health-"));
		healthScheduler = scheduler;
		long interval = Math.max(1000, Math.min(60000, llm.healthIntervalMs));
		healthGeneration.incrementAndGet();
		scheduler.scheduleWithFixedDelay(() -> {
			if (generation.get() == gen) {
				pollHealth();
			}
		}, 0L, interval, TimeUnit.MILLISECONDS);
	}

	private void shutdownLocked() {
		ScheduledExecutorService scheduler = healthScheduler;
		healthScheduler = null;
		if (scheduler != null) {
			scheduler.shutdownNow();
		}
		ThreadPoolExecutor executor = workers;
		workers = null;
		if (executor != null) {
			executor.shutdownNow();
		}
	}

	private void cancelFuture(ActiveRequest active) {
		Future<?> future = active.future;
		if (future == null) {
			return;
		}
		try {
			future.cancel(true);
		} catch (RuntimeException ignored) {
		}
		ThreadPoolExecutor executor = workers;
		if (executor != null && future instanceof Runnable runnable) {
			try {
				executor.remove(runnable);
			} catch (RuntimeException ignored) {
			}
		}
	}

	/** Runs one synchronous GET /models probe; intended for the health scheduler or tests. */
	public void pollHealth() {
		ServerConfig config = safeConfig();
		ServerConfig.SpellcraftLlm llm = llm(config);
		long gen = generation.get();
		if (llm == null || !llm.enabled) {
			applyHealthResult(gen, false, DETAIL_DISABLED, false, null, 0);
			return;
		}
		String endpoint = llm.endpoint;
		boolean configuredModel = llm.model != null && !llm.model.isBlank();
		SpellArchitectHttpClient.ModelList models = backend.listModels(endpoint, healthTimeout(llm));
		boolean ok = models.success();
		String detail = DETAIL_OFFLINE;
		String discovered = null;
		if (ok && !configuredModel) {
			if (models.models().isEmpty()) {
				ok = false;
				detail = DETAIL_NO_MODEL;
			} else {
				discovered = models.models().get(0);
			}
		} else if (!ok) {
			detail = DETAIL_OFFLINE;
		}
		boolean finalOk = ok;
		String finalDetail = finalOk ? DETAIL_READY : detail;
		String finalDiscovered = discovered;
		boolean finalConfiguredModel = configuredModel;
		applyHealthResult(gen, finalOk, finalDetail, finalConfiguredModel, finalDiscovered,
				models.success() ? 0 : 1);
	}

	private void applyHealthResult(long gen, boolean healthy, String detail, boolean configuredModel,
			@Nullable String newModel, int unused) {
		dispatch(() -> {
			if (generation.get() != gen) {
				return;
			}
			ServerConfig cfg = safeConfig();
			ServerConfig.SpellcraftLlm llm = llm(cfg);
			if (llm == null || !llm.enabled) {
				boolean changed = reachable.getAndSet(false);
				healthDetailKey = DETAIL_DISABLED;
				if (changed) {
					fireStatus();
				}
				return;
			}
			boolean previous = reachable.getAndSet(healthy);
			if (healthy) {
				if (!configuredModel && newModel != null && !newModel.isBlank()) {
					discoveredModel = newModel;
				}
				healthDetailKey = DETAIL_READY;
			} else {
				healthDetailKey = detail == null || detail.isBlank() ? DETAIL_OFFLINE : detail;
			}
			if (previous != healthy) {
				transitionLogger.accept("Spell architect backend " + (healthy ? "available" : "unavailable")
						+ " at " + llm.endpoint);
				fireStatus();
			}
		});
	}

	private void observeBackend(Status status, long gen) {
		boolean ok;
		if (status == Status.SUCCESS || status == Status.INVALID || status == Status.BUSY
				|| status == Status.RATE_LIMITED) {
			ok = true;
		} else if (status == Status.UNAVAILABLE || status == Status.TIMEOUT) {
			ok = false;
		} else {
			return;
		}
		dispatch(() -> {
			if (generation.get() != gen) {
				return;
			}
			ServerConfig cfg = safeConfig();
			ServerConfig.SpellcraftLlm llm = llm(cfg);
			if (llm == null || !llm.enabled) {
				return;
			}
			boolean previous = reachable.getAndSet(ok);
			healthDetailKey = ok ? DETAIL_READY : DETAIL_OFFLINE;
			if (previous != ok) {
				transitionLogger.accept("Spell architect backend " + (ok ? "available" : "unavailable")
						+ " at " + llm.endpoint);
				fireStatus();
			}
		});
	}

	public SubmitDecision submit(@Nullable Request request) {
		if (request == null || request.playerId() == null || request.context() == null || request.snapshot() == null) {
			return new SubmitDecision(SubmitStatus.UNAVAILABLE, DETAIL_UNAVAILABLE);
		}
		ServerConfig config = safeConfig();
		ServerConfig.SpellcraftLlm llm = llm(config);
		if (llm == null || !llm.enabled) {
			return new SubmitDecision(SubmitStatus.DISABLED, DETAIL_DISABLED);
		}
		long now = nanoClock.getAsLong();
		synchronized (activeLock) {
			if (activeRequests.containsKey(request.playerId())) {
				return new SubmitDecision(SubmitStatus.BUSY, DETAIL_BUSY);
			}
			Long previousLast = lastRequestNanos.get(request.playerId());
			if (previousLast != null) {
				long elapsed = now - previousLast;
				if (elapsed >= 0L && elapsed < RATE_LIMIT_NANOS) {
					return new SubmitDecision(SubmitStatus.RATE_LIMITED, DETAIL_RATE_LIMITED);
				}
			}
			ThreadPoolExecutor executor = workers;
			if (!started || executor == null || executor.isShutdown()) {
				return new SubmitDecision(SubmitStatus.UNAVAILABLE, DETAIL_UNAVAILABLE);
			}
			ActiveRequest active = new ActiveRequest(request, config.copy(), resolvedModel(config, llm),
					generation.get());
			activeRequests.put(request.playerId(), active);
			lastRequestNanos.put(request.playerId(), now);
			try {
				Future<?> future = executor.submit(() -> runRequest(active));
				active.future = future;
			} catch (RejectedExecutionException exception) {
				activeRequests.remove(request.playerId(), active);
				if (previousLast == null) {
					lastRequestNanos.remove(request.playerId());
				} else {
					lastRequestNanos.put(request.playerId(), previousLast);
				}
				return new SubmitDecision(SubmitStatus.BUSY, DETAIL_BUSY);
			}
			return new SubmitDecision(SubmitStatus.ACCEPTED, "");
		}
	}

	public boolean cancel(UUID playerId, int requestId) {
		if (playerId == null) {
			return false;
		}
		synchronized (activeLock) {
			ActiveRequest active = activeRequests.get(playerId);
			if (active == null || active.request.requestId() != requestId) {
				return false;
			}
			activeRequests.remove(playerId);
			active.cancelled.set(true);
			cancelFuture(active);
			return true;
		}
	}

	public void onPlayerDisconnect(UUID playerId) {
		if (playerId == null) {
			return;
		}
		synchronized (activeLock) {
			ActiveRequest active = activeRequests.remove(playerId);
			if (active != null) {
				active.cancelled.set(true);
				cancelFuture(active);
			}
			lastRequestNanos.remove(playerId);
		}
	}

	public int activeRequestCount() {
		synchronized (activeLock) {
			return activeRequests.size();
		}
	}

	public boolean isEnabled() {
		return isEnabled(safeConfig());
	}

	public boolean isReachable() {
		return isEnabled() && reachable.get();
	}

	public String statusDetailKey() {
		ServerConfig cfg = safeConfig();
		ServerConfig.SpellcraftLlm llm = llm(cfg);
		if (llm == null || !llm.enabled) {
			return DETAIL_DISABLED;
		}
		if (reachable.get()) {
			return DETAIL_READY;
		}
		String detail = healthDetailKey;
		return detail == null || detail.isBlank() ? DETAIL_OFFLINE : detail;
	}

	public String discoveredModel() {
		return discoveredModel;
	}

	private void runRequest(ActiveRequest active) {
		if (active.cancelled.get()) {
			return;
		}
		Request request = active.request;
		ServerConfig.SpellcraftLlm llm = llm(active.config);
		if (llm == null || !llm.enabled) {
			deliverResult(active, new SpellArchitectProcessor.Result(Status.UNAVAILABLE,
					Status.UNAVAILABLE.messageKey(), List.of(), SpellArchitectRuntime.DETAIL_DISABLED,
					"disabled"));
			return;
		}
		String model = active.model;
		if (model == null || model.isBlank()) {
			SpellArchitectHttpClient.ModelList list = backend.listModels(llm.endpoint, healthTimeout(llm));
			if (active.cancelled.get()) {
				return;
			}
			if (!list.success()) {
				deliverResult(active, httpListFailure(list.errorCode()));
				return;
			}
			if (list.models().isEmpty()) {
				deliverResult(active, new SpellArchitectProcessor.Result(Status.UNAVAILABLE,
						Status.UNAVAILABLE.messageKey(), List.of(), DETAIL_NO_MODEL, "no_model"));
				return;
			}
			model = list.models().get(0);
			String discovered = model;
			long gen = active.generation;
			dispatch(() -> {
				if (generation.get() == gen) {
					discoveredModel = discovered;
				}
			});
		}
		String activeModel = model;
		SpellArchitectProcessor.ChatInvoker invoker = prompt -> {
			if (active.cancelled.get()) {
				return SpellArchitectHttpClient.ChatResult.failure("unavailable", 0, 0L);
			}
			return backend.chat(new SpellArchitectHttpClient.ChatRequest(
					llm.endpoint, activeModel, prompt, llm.maxOutputTokens, llm.requestTimeoutMs),
					active.cancelled::get);
		};
		SpellArchitectProcessor.Result result = SpellArchitectProcessor.process(
				request.context(), request.snapshot(), invoker, active.cancelled::get);
		if (active.cancelled.get()) {
			return;
		}
		deliverResult(active, result);
	}

	private void deliverResult(ActiveRequest active, SpellArchitectProcessor.Result result) {
		long gen = active.generation;
		dispatch(() -> {
			UUID playerId = active.request.playerId();
			int requestId = active.request.requestId();
			boolean current;
			synchronized (activeLock) {
				current = activeRequests.get(playerId) == active && !active.cancelled.get();
				if (current) {
					activeRequests.remove(playerId);
					lastRequestNanos.put(playerId, nanoClock.getAsLong());
				}
			}
			if (!current) {
				return;
			}
			observeBackend(result.status(), gen);
			if (!deliveryGuard.stillEligible(playerId, active.request.sessionToken())) {
				return;
			}
			try {
				resultSink.deliver(playerId, requestId, result);
			} catch (RuntimeException ignored) {
			}
		});
	}

	private void deliverCancelled(ActiveRequest active, SpellArchitectProcessor.Result result) {
		UUID playerId = active.request.playerId();
		if (!deliveryGuard.stillEligible(playerId, active.request.sessionToken())) {
			return;
		}
		try {
			resultSink.deliver(playerId, active.request.requestId(), result);
		} catch (RuntimeException ignored) {
		}
	}

	private static SpellArchitectProcessor.Result httpListFailure(String errorCode) {
		String code = errorCode == null ? "" : errorCode;
		return switch (code) {
			case "timeout" -> new SpellArchitectProcessor.Result(Status.TIMEOUT, Status.TIMEOUT.messageKey(),
					List.of(), SpellArchitectProcessor.DETAIL_TIMEOUT, "http_timeout");
			case "busy" -> new SpellArchitectProcessor.Result(Status.BUSY, Status.BUSY.messageKey(),
					List.of(), SpellArchitectProcessor.DETAIL_BUSY, "http_busy");
			case "bad_response" -> new SpellArchitectProcessor.Result(Status.INVALID, Status.INVALID.messageKey(),
					List.of(), SpellArchitectProcessor.DETAIL_BAD_RESPONSE, "http_bad_response");
			default -> new SpellArchitectProcessor.Result(Status.UNAVAILABLE, Status.UNAVAILABLE.messageKey(),
					List.of(), SpellArchitectProcessor.DETAIL_UNAVAILABLE, "http_unavailable");
		};
	}

	private void fireStatus() {
		try {
			statusListener.run();
		} catch (RuntimeException ignored) {
		}
	}

	private void dispatch(Runnable task) {
		try {
			taskDispatcher.accept(task);
		} catch (RuntimeException ignored) {
		}
	}

	private String resolvedModel(ServerConfig config, ServerConfig.SpellcraftLlm llm) {
		if (llm.model != null && !llm.model.isBlank()) {
			return llm.model;
		}
		String discovered = discoveredModel;
		return discovered == null ? "" : discovered;
	}

	private static int healthTimeout(@Nullable ServerConfig.SpellcraftLlm llm) {
		int timeout = llm == null ? 5000 : llm.requestTimeoutMs;
		return Math.max(500, Math.min(2000, timeout));
	}

	private ServerConfig safeConfig() {
		try {
			ServerConfig config = configSupplier.get();
			return config == null ? new ServerConfig() : config;
		} catch (RuntimeException exception) {
			return new ServerConfig();
		}
	}

	private static @Nullable ServerConfig.SpellcraftLlm llm(@Nullable ServerConfig config) {
		return config == null ? null : config.spellcraftLlm;
	}

	private static boolean isEnabled(ServerConfig config) {
		ServerConfig.SpellcraftLlm llm = llm(config);
		return llm != null && llm.enabled;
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

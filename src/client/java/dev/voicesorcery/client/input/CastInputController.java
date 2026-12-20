package dev.voicesorcery.client.input;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import dev.voicesorcery.client.CastClientState;
import dev.voicesorcery.client.ProgressClientState;
import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.ui.VoiceSettingsScreen;
import dev.voicesorcery.client.voice.AudioCapture;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.client.voice.MicrophoneDevice;
import dev.voicesorcery.client.voice.MicrophoneService;
import dev.voicesorcery.client.voice.MicrophoneStream;
import dev.voicesorcery.client.voice.VoiceCalibration;
import dev.voicesorcery.client.voice.VoiceInputService;
import dev.voicesorcery.network.CastBeginC2S;
import dev.voicesorcery.network.CastCancelC2S;
import dev.voicesorcery.network.CastModeChangeC2S;
import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.network.GrimoireSyncS2C;
import dev.voicesorcery.network.ProgressSyncS2C;
import dev.voicesorcery.network.VoiceAudioC2S;
import dev.voicesorcery.network.VoiceResultS2C;
import dev.voicesorcery.voice.VoiceAudio;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.registry.ModBlocks;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.CastState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.BlockHitResult;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client cast input controller for both voice and keyboard modes.
 *
 * The single cast gesture is holding a wand + holding right-click. In voice
 * mode the controller opens a short listening window, sends captured PCM to
 * the Minecraft server (which calls the host speech service), and only sends
 * CastBegin if the server returns one exact spoken-name match. In keyboard
 * mode holding right-click channels the selected page. Releasing early cancels
 * for free. The server remains authoritative for every cast.
 */
public final class CastInputController implements VoiceInputService.Events {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery");
	public static final long LISTEN_WINDOW_MS = 3500L;
	private static final long VOICE_RESPONSE_TIMEOUT_MS = 7500L;
	private static volatile @Nullable CastInputController instance;

	public enum FeedbackTone {
		INFO,
		GOOD,
		WARNING,
		BAD
	}

	public record PageEntry(
			UUID id,
			Component name,
			String plainName,
			int weight,
			int aetherCost,
			int channelTicks,
			int cooldownTicks,
			int voiceChannelTicks,
			int voiceCooldownTicks,
			boolean cantrip
	) {
		public int effectiveChannelTicks(CastInputMode activeMode) {
			return activeMode == CastInputMode.VOICE && voiceChannelTicks > 0 ? voiceChannelTicks : channelTicks;
		}

		public int effectiveCooldownTicks(CastInputMode activeMode) {
			return activeMode == CastInputMode.VOICE && voiceCooldownTicks > 0 ? voiceCooldownTicks : cooldownTicks;
		}
	}

	private final Minecraft client;
	private final ClientConfig config;
	private final VoiceInputService voice;
	private final RadialMenuController radial;
	private CastInputMode mode = CastInputMode.KEYBOARD;
	private UUID selectedPageId;
	private boolean sessionReady;
	private boolean gestureHeld;
	private boolean listening;
	private long listeningStartNanos;
	private long listeningTimeoutMs = LISTEN_WINDOW_MS;
	private boolean awaitingVoiceResult;
	private int nextVoiceRequestId = 1;
	private int pendingVoiceRequestId = -1;
	private long voiceRequestSentNanos;
	private long voiceResponseDeadlineNanos;
	private boolean beginSent;
	private boolean releasePendingCancel;
	private boolean shoutToggled;
	private CastMode sentCastMode = CastMode.NORMAL;
	private @Nullable UUID activePageId;
	private @Nullable UUID activeSessionId;
	private long localTick;

	private @Nullable Component feedbackText;
	private FeedbackTone feedbackTone = FeedbackTone.INFO;
	private long feedbackUntilNanos;

	private VoiceCalibration.Result lastCalibration = VoiceCalibration.Result.unavailable("not_tested");
	private String lastCalibrationMixer = "";
	private boolean calibrationPending;
	private boolean temporaryMicForTest;

	private @Nullable GrimoireSyncS2C lastGrimoireSeen;
	private @Nullable ProgressSyncS2C lastProgressSeen;
	private @Nullable Boolean microphoneAvailableCache;
	private final MicrophoneService microphones = new MicrophoneService();
	private final ExecutorService microphoneExecutor = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "voicesorcery-microphone");
		thread.setDaemon(true);
		return thread;
	});
	private volatile List<MicrophoneDevice> microphoneDevices = List.of();
	private volatile String microphoneBackendId = "";
	private volatile boolean microphoneRefreshPending;
	private volatile boolean savedMicrophoneMissing;
	private volatile @Nullable Component microphoneNotice;
	private boolean microphoneNoticeIsMissing;
	private volatile @Nullable MicrophoneDevice activeMicrophoneDevice;
	private long voiceStartSequence;
	private @Nullable String activeCaptureSelectionKey;
	private boolean shutdown;

	public CastInputController(Minecraft client, ClientConfig config) {
		this.client = client;
		this.config = config;
		this.selectedPageId = config.selectedPageId();
		this.voice = new VoiceInputService(client::execute, this);
		this.radial = new RadialMenuController(client, this);
		instance = this;
	}

	public static @Nullable CastInputController instance() {
		return instance;
	}

	public ClientConfig config() {
		return config;
	}

	public VoiceInputService voiceService() {
		return voice;
	}

	public CastInputMode mode() {
		return mode;
	}

	public boolean shoutToggled() {
		return shoutToggled;
	}

	public void setShoutToggled(boolean toggled) {
		this.shoutToggled = toggled;
	}

	/** Explicit Shout intent: held key by default, or explicit toggle when configured. */
	public boolean shoutActive() {
		if (config.shoutToggle()) {
			return shoutToggled;
		}
		return Keybinds.SHOUT != null && Keybinds.isPhysicallyDown(Keybinds.SHOUT);
	}

	public CastMode castMode() {
		return shoutActive() ? CastMode.SHOUT : CastMode.NORMAL;
	}

	public long localTick() {
		return localTick;
	}

	public @Nullable UUID selectedPageId() {
		return selectedPageId;
	}

	public @Nullable PageEntry selectedPage() {
		return entries().stream().filter(entry -> entry.id().equals(selectedPageId)).findFirst().orElse(null);
	}

	public List<PageEntry> entries() {
		ProgressSyncS2C progress = ProgressClientState.progress();
		GrimoireSyncS2C grimoire = ProgressClientState.grimoire();
		List<PageEntry> result = new ArrayList<>();
		if (progress == null) {
			return result;
		}
		if (progress.cantripEnrolled()) {
			result.add(new PageEntry(
					PlayerProgress.CANTRIP_PAGE_ID,
					Component.translatable("voicesorcery.spell.cantrip"),
					"Flick Cantrip",
					progress.cantripWeight(),
					progress.cantripAetherCost(),
					progress.cantripChannelTicks(),
					progress.cantripCooldownTicks(),
					progress.cantripVoiceChannelTicks(),
					progress.cantripVoiceCooldownTicks(),
					true
			));
		}
		if (grimoire == null) {
			return result;
		}
		for (UUID id : progress.attunedOrder()) {
			for (GrimoireSyncS2C.PageView page : grimoire.pages()) {
				if (page.id().equals(id) && page.activeAttuned()) {
					result.add(new PageEntry(
							page.id(),
							Component.literal(page.displayName()),
							page.displayName(),
							page.weight(),
							page.castAetherCost(),
							page.channelTicks(),
							page.cooldownTicks(),
							page.voiceChannelTicks(),
							page.voiceCooldownTicks(),
							false
					));
					break;
				}
			}
		}
		return result;
	}

	public @Nullable PageEntry entry(UUID pageId) {
		if (pageId == null) {
			return null;
		}
		for (PageEntry entry : entries()) {
			if (entry.id().equals(pageId)) {
				return entry;
			}
		}
		return null;
	}

	public boolean isListening() {
		return listening;
	}

	public long listeningRemainingMs() {
		if (!listening) {
			return 0L;
		}
		if (awaitingVoiceResult) {
			return Math.max(0L, (voiceResponseDeadlineNanos - System.nanoTime()) / 1_000_000L);
		}
		long elapsedMs = (System.nanoTime() - listeningStartNanos) / 1_000_000L;
		return Math.max(0L, listeningTimeoutMs - elapsedMs);
	}

	public boolean hasActiveCast() {
		return beginSent || activeSessionId != null;
	}

	public @Nullable UUID activePageId() {
		return activePageId;
	}

	public @Nullable Component feedbackText() {
		if (feedbackText == null || System.nanoTime() >= feedbackUntilNanos) {
			return null;
		}
		return feedbackText;
	}

	public FeedbackTone feedbackTone() {
		return feedbackTone;
	}

	public VoiceCalibration.Result lastCalibration() {
		return lastCalibration;
	}

	public String lastCalibrationMixer() {
		return lastCalibrationMixer;
	}

	public boolean calibrationPending() {
		return calibrationPending;
	}

	public void showFeedback(Component text, FeedbackTone tone, long durationMs) {
		this.feedbackText = text;
		this.feedbackTone = tone == null ? FeedbackTone.INFO : tone;
		this.feedbackUntilNanos = System.nanoTime() + Math.max(200L, durationMs) * 1_000_000L;
	}

	/** Cached friendly capture devices for the active backend; never blocks. */
	public List<MicrophoneDevice> microphoneDevices() {
		return microphones == null ? List.of() : List.copyOf(microphoneDevices);
	}

	/** Persisted saved device ID (stable raw backend ID), or null for Automatic. */
	public @Nullable String selectedMicrophoneDevice() {
		return config.microphoneDevice();
	}

	/** Effective device currently selected/resolved, or null for Automatic. */
	public @Nullable MicrophoneDevice activeMicrophoneDevice() {
		return activeMicrophoneDevice;
	}

	/** Backend ID that produced the current device list ("openal"/"javasound"). */
	public String activeMicrophoneBackendId() {
		return microphoneBackendId;
	}

	public boolean microphoneRefreshPending() {
		return microphoneRefreshPending;
	}

	public boolean savedMicrophoneMissing() {
		return savedMicrophoneMissing;
	}

	public @Nullable Component microphoneNotice() {
		return microphoneNotice;
	}

	/** Asynchronously enumerates devices, migrates legacy selections, and retries seen devices. */
	public void refreshMicrophoneDevices() {
		if (shutdown) {
			return;
		}
		microphoneRefreshPending = true;
		try {
			microphoneExecutor.execute(() -> {
				MicrophoneService.Snapshot snapshot = null;
				MicrophoneService.Selection selection = null;
				try {
					snapshot = microphones.refresh();
					selection = microphones.resolve(snapshot, config.microphoneBackend(), config.microphoneDevice());
					if (selection.migrate()) {
						config.setMicrophoneSelection(selection.migratedBackend(), selection.migratedDeviceId());
					}
				} catch (Throwable throwable) {
					LOGGER.debug("Microphone refresh failed: {}", throwable.toString());
				}
				final MicrophoneService.Snapshot finalSnapshot = snapshot;
				final MicrophoneService.Selection finalSelection = selection;
				try {
					client.execute(() -> finishMicrophoneRefresh(finalSnapshot, finalSelection));
				} catch (RuntimeException exception) {
					microphoneRefreshPending = false;
				}
			});
		} catch (RejectedExecutionException exception) {
			microphoneRefreshPending = false;
		}
	}

	private void finishMicrophoneRefresh(@Nullable MicrophoneService.Snapshot snapshot,
			@Nullable MicrophoneService.Selection selection) {
		microphoneRefreshPending = false;
		if (shutdown || snapshot == null || selection == null) {
			return;
		}
		applyMicrophoneSnapshot(snapshot, selection);
		if (activeCaptureSelectionKey == null || !voice.isRunning()) {
			return;
		}
		String nextKey = selectionKey(selection);
		if (!activeCaptureSelectionKey.equals(nextKey)) {
			restartCaptureForCurrentSelection();
		}
	}

	private void applyMicrophoneSnapshot(MicrophoneService.Snapshot snapshot,
			@Nullable MicrophoneService.Selection selection) {
		microphoneBackendId = snapshot.backendId();
		microphoneDevices = snapshot.devices();
		if (selection == null) {
			return;
		}
		activeMicrophoneDevice = selection.effectiveDevice();
		savedMicrophoneMissing = selection.missingSavedDevice();
		if (selection.missingSavedDevice()) {
			setMicrophoneNotice(Component.translatable("voicesorcery.settings.device_missing_notice"), true);
		} else if (microphoneNoticeIsMissing) {
			setMicrophoneNotice(null, false);
		}
	}

	private void setMicrophoneNotice(@Nullable Component notice, boolean missing) {
		microphoneNotice = notice;
		microphoneNoticeIsMissing = missing;
	}

	private static String selectionKey(@Nullable MicrophoneService.Selection selection) {
		if (selection == null) {
			return "";
		}
		if (selection.openBackendId() == null || selection.openDeviceId() == null) {
			return "auto";
		}
		return selection.openBackendId() + "|" + selection.openDeviceId();
	}

	/**
	 * Persists the chosen backend/device. Switching while voice casting or a
	 * microphone test is active stops the old capture and starts the new one;
	 * an active test is restarted on the newly-selected device.
	 */
	public boolean selectMicrophoneDevice(@Nullable String backendId, @Nullable String deviceId) {
		String normalizedDevice = deviceId == null || deviceId.isBlank() ? null : deviceId.trim();
		String normalizedBackend = normalizedDevice == null ? null : normalizeBackendValue(backendId);
		if (Objects.equals(config.microphoneBackend(), normalizedBackend)
				&& Objects.equals(config.microphoneDevice(), normalizedDevice)) {
			setMicrophoneNotice(Component.translatable("voicesorcery.settings.device_selected"), false);
			return true;
		}
		config.setMicrophoneSelection(normalizedBackend, normalizedDevice);
		microphoneAvailableCache = null;
		boolean restartTest = calibrationPending;
		boolean shouldRestart = mode == CastInputMode.VOICE || temporaryMicForTest
				|| voice.isRunning() || restartTest;
		calibrationPending = false;
		lastCalibration = VoiceCalibration.Result.unavailable("not_tested");
		lastCalibrationMixer = "";
		savedMicrophoneMissing = false;
		activeMicrophoneDevice = findCachedDevice(normalizedBackend, normalizedDevice);
		setMicrophoneNotice(Component.translatable("voicesorcery.settings.device_selected"), false);
		if (!shouldRestart) {
			stopVoice();
			return true;
		}
		boolean voiceMode = mode == CastInputMode.VOICE;
		stopVoice();
		if (restartTest) {
			return testMicrophone();
		}
		if (voiceMode) {
			startVoiceAsync((success, errorCode) -> {
				if (!success) {
					microphoneAvailableCache = Boolean.FALSE;
					temporaryMicForTest = false;
					if (sessionReady && mode == CastInputMode.VOICE) {
						mode = CastInputMode.KEYBOARD;
						config.setVoiceCastingEnabled(false);
						setMicrophoneNotice(Component.translatable("voicesorcery.settings.device_failed"), false);
						notifyFallback(errorCode, true);
					}
					return;
				}
				microphoneAvailableCache = Boolean.TRUE;
			});
		} else if (temporaryMicForTest) {
			return testMicrophone();
		}
		return true;
	}

	/** Backwards-compatible single-argument selection using the active backend. */
	public boolean selectMicrophoneDevice(@Nullable String deviceName) {
		String normalized = deviceName == null || deviceName.isBlank() ? null : deviceName.trim();
		if (normalized == null) {
			return selectMicrophoneDevice(null, null);
		}
		String backend = microphoneBackendId.isBlank() ? config.microphoneBackend() : microphoneBackendId;
		return selectMicrophoneDevice(backend, normalized);
	}

	private @Nullable MicrophoneDevice findCachedDevice(@Nullable String backendId, @Nullable String deviceId) {
		if (deviceId == null) {
			return null;
		}
		for (MicrophoneDevice device : microphoneDevices) {
			if (device.id().equals(deviceId)) {
				return device;
			}
		}
		return null;
	}

	private static @Nullable String normalizeBackendValue(@Nullable String backend) {
		if (backend == null || backend.isBlank()) {
			return null;
		}
		String value = backend.trim().toLowerCase(java.util.Locale.ROOT);
		return "openal".equals(value) || "javasound".equals(value) ? value : null;
	}

	private void stopVoice() {
		voiceStartSequence++;
		voice.stop();
		activeCaptureSelectionKey = null;
	}

	/**
	 * Starts capture off the render thread. The worker refreshes devices,
	 * migrates legacy selections, resolves a missing saved device to Automatic,
	 * and opens the backend stream before handing it back to the main thread.
	 */
	private void startVoiceAsync(java.util.function.BiConsumer<Boolean, String> callback) {
		if (shutdown) {
			callback.accept(false, "engine_failed");
			return;
		}
		final long operation = ++voiceStartSequence;
		try {
			microphoneExecutor.execute(() -> {
				MicrophoneService.Snapshot snapshot = null;
				MicrophoneService.Selection selection = null;
				MicrophoneStream opened = null;
				AudioCapture.CaptureException failure = null;
				try {
					snapshot = microphones.refresh();
					selection = microphones.resolve(snapshot, config.microphoneBackend(), config.microphoneDevice());
					if (selection.migrate()) {
						config.setMicrophoneSelection(selection.migratedBackend(), selection.migratedDeviceId());
					}
					try {
						opened = microphones.open(selection.openBackendId(), selection.openDeviceId());
					} catch (AudioCapture.CaptureException exception) {
						failure = exception;
					} catch (RuntimeException exception) {
						failure = new AudioCapture.CaptureException("engine_failed",
								exception.getMessage() == null ? exception.toString() : exception.getMessage());
					}
				} catch (Throwable throwable) {
					failure = new AudioCapture.CaptureException("engine_failed",
							throwable.getMessage() == null ? throwable.toString() : throwable.getMessage());
				}
				final MicrophoneService.Snapshot finalSnapshot = snapshot;
				final MicrophoneService.Selection finalSelection = selection;
				final MicrophoneStream finalOpened = opened;
				final AudioCapture.CaptureException finalFailure = failure;
				try {
					client.execute(() -> finishVoiceStart(operation, finalSnapshot, finalSelection,
							finalOpened, finalFailure, callback));
				} catch (RuntimeException exception) {
					closeQuietly(finalOpened);
				}
			});
		} catch (RejectedExecutionException exception) {
			callback.accept(false, "engine_failed");
		}
	}

	private void finishVoiceStart(long operation, @Nullable MicrophoneService.Snapshot snapshot,
			@Nullable MicrophoneService.Selection selection, @Nullable MicrophoneStream opened,
			@Nullable AudioCapture.CaptureException failure,
			java.util.function.BiConsumer<Boolean, String> callback) {
		if (operation != voiceStartSequence || shutdown) {
			closeQuietly(opened);
			return;
		}
		if (snapshot != null) {
			applyMicrophoneSnapshot(snapshot, selection);
		}
		if (failure != null || opened == null) {
			closeQuietly(opened);
			callback.accept(false, failure == null ? "no_device" : failure.code());
			return;
		}
		VoiceInputService.StartResult result = voice.startOpened(opened);
		if (!result.success()) {
			closeQuietly(opened);
			callback.accept(false, result.errorCode());
			return;
		}
		activeCaptureSelectionKey = selectionKey(selection);
		callback.accept(true, "");
	}

	private static void closeQuietly(@Nullable MicrophoneStream stream) {
		if (stream == null) {
			return;
		}
		try {
			stream.close();
		} catch (RuntimeException ignored) {
			// Close failures are not fatal during shutdown/fallback.
		}
	}

	private void restartCaptureForCurrentSelection() {
		boolean restartTest = calibrationPending;
		boolean voiceMode = mode == CastInputMode.VOICE;
		boolean temporaryTest = temporaryMicForTest;
		stopVoice();
		if (restartTest) {
			testMicrophone();
			return;
		}
		if (voiceMode) {
			startVoiceAsync((success, errorCode) -> {
				if (!success) {
					microphoneAvailableCache = Boolean.FALSE;
					if (sessionReady && mode == CastInputMode.VOICE) {
						mode = CastInputMode.KEYBOARD;
						config.setVoiceCastingEnabled(false);
						notifyFallback(errorCode, true);
					}
				} else {
					microphoneAvailableCache = Boolean.TRUE;
				}
			});
		} else if (temporaryTest) {
			testMicrophone();
		}
	}

	public void tick(Minecraft client) {
		localTick++;
		if (client.player == null || client.level == null) {
			if (sessionReady) {
				onDisconnect();
			}
			return;
		}
		if (!sessionReady) {
			initializeSession(client);
		}
		tickVoiceRequest();
		syncStateIfChanged();
		radial.tick(client);
		if (client.screen != null) {
			boolean keyUse = client.options.keyUse.isDown();
			cancelListening();
			cancelActiveIfNeeded();
			gestureHeld = keyUse;
			drainKeyClicks();
			return;
		}
		handleKeyClicks();
		if (activeSessionId != null && sentCastMode != castMode()) {
			CastMode nextMode = castMode();
			if (sendModeChange(activeSessionId, nextMode)) {
				sentCastMode = nextMode;
			}
		}
		boolean keyUseDown = client.options.keyUse.isDown();
		boolean canCast = keyUseDown
				&& client.player.isAlive()
				&& !client.player.isSpectator()
				&& ModItems.tierOf(client.player.getMainHandItem()).isPresent()
				&& !isLookingAtArcaneTable(client);
		if (!keyUseDown) {
			gestureHeld = false;
			cancelListening();
			cancelActiveIfNeeded();
		} else if (!canCast) {
			gestureHeld = true;
			cancelListening();
			cancelActiveIfNeeded();
		} else if (!gestureHeld) {
			gestureHeld = true;
			if (mode == CastInputMode.VOICE) {
				startVoiceListening();
			} else {
				startKeyboardCast();
			}
		}
	}

	private void initializeSession(Minecraft client) {
		sessionReady = true;
		lastGrimoireSeen = null;
		lastProgressSeen = null;
		gestureHeld = false;
		listening = false;
		beginSent = false;
		activeSessionId = null;
		activePageId = null;
		releasePendingCancel = false;
		awaitingVoiceResult = false;
		pendingVoiceRequestId = -1;
		Boolean explicit = config.explicitVoiceMode();
		boolean requested = explicit == null || explicit;
		if (!requested) {
			mode = CastInputMode.KEYBOARD;
			stopVoice();
		} else if (VoiceClientState.known() && !VoiceClientState.available()) {
			mode = CastInputMode.KEYBOARD;
			stopVoice();
			if (explicit != null && explicit) {
				notifyFallback("voice_unavailable", true);
			}
		} else {
			// Until the server's voice-state packet arrives, start the microphone
			// optimistically off-thread; onVoiceState(false) falls back cleanly if needed.
			mode = CastInputMode.VOICE;
			startVoiceAsync((success, errorCode) -> {
				if (!sessionReady) {
					return;
				}
				if (!success) {
					mode = CastInputMode.KEYBOARD;
					config.setVoiceCastingEnabled(false);
					notifyFallback(errorCode, true);
				}
			});
		}
	}

	/** Called after the server sends updated voice availability/spoken names. */
	public void onVoiceState(boolean available) {
		if (!sessionReady) {
			return;
		}
		if (!available) {
			if (mode == CastInputMode.VOICE) {
				cancelListening();
				stopVoice();
				temporaryMicForTest = false;
				calibrationPending = false;
				mode = CastInputMode.KEYBOARD;
				notifyFallback("voice_unavailable", true);
			}
			return;
		}
		if (mode == CastInputMode.KEYBOARD && config.voiceModeRequested() && !voice.isRunning()) {
			startVoiceAsync((success, errorCode) -> {
				if (success && sessionReady && mode == CastInputMode.KEYBOARD && config.voiceModeRequested()) {
					mode = CastInputMode.VOICE;
				}
			});
		}
	}

	private void tickVoiceRequest() {
		if (listening && awaitingVoiceResult && System.nanoTime() >= voiceResponseDeadlineNanos) {
			awaitingVoiceResult = false;
			listening = false;
			pendingVoiceRequestId = -1;
			showFeedback(Component.translatable("voicesorcery.cast.feedback.not_heard"),
					FeedbackTone.WARNING, 1600L);
		}
	}

	private void syncStateIfChanged() {
		boolean changed = false;
		GrimoireSyncS2C grimoire = ProgressClientState.grimoire();
		if (grimoire != lastGrimoireSeen) {
			lastGrimoireSeen = grimoire;
			changed = true;
		}
		ProgressSyncS2C progress = ProgressClientState.progress();
		if (progress != lastProgressSeen) {
			lastProgressSeen = progress;
			changed = true;
		}
		if (changed) {
			ensureSelection();
		}
	}

	private void ensureSelection() {
		List<PageEntry> entries = entries();
		if (entries.isEmpty()) {
			return;
		}
		boolean exists = entries.stream().anyMatch(entry -> entry.id().equals(selectedPageId));
		if (!exists) {
			UUID preferred = config.selectedPageId();
			boolean preferredExists = preferred != null
					&& entries.stream().anyMatch(entry -> entry.id().equals(preferred));
			UUID next = preferredExists ? preferred : entries.get(0).id();
			if (!Objects.equals(selectedPageId, next)) {
				selectedPageId = next;
				config.setSelectedPageId(next);
			}
		}
	}

	private void drainKeyClicks() {
		while (Keybinds.TOGGLE_MODE.consumeClick()) {
			// discard presses queued while a screen was open
		}
		while (Keybinds.CYCLE.consumeClick()) {
			// discard
		}
		while (Keybinds.SETTINGS.consumeClick()) {
			// discard
		}
		while (Keybinds.SHOUT != null && Keybinds.SHOUT.consumeClick()) {
			// discard
		}
	}

	private void handleKeyClicks() {
		if (Keybinds.TOGGLE_MODE.consumeClick()) {
			toggleMode();
		}
		if (Keybinds.CYCLE.consumeClick()) {
			cycleSelection();
		}
		if (Keybinds.SETTINGS.consumeClick()) {
			cancelListening();
			cancelActiveIfNeeded();
			refreshMicrophoneDevices();
			client.setScreen(new VoiceSettingsScreen(this, null));
		}
		if (Keybinds.SHOUT != null && Keybinds.SHOUT.consumeClick() && config.shoutToggle()) {
			shoutToggled = !shoutToggled;
			showFeedback(Component.translatable(shoutToggled
					? "voicesorcery.cast.mode.shout" : "voicesorcery.cast.mode.normal"),
					shoutToggled ? FeedbackTone.WARNING : FeedbackTone.INFO, 1400L);
		}
	}

	public void toggleMode() {
		if (mode == CastInputMode.VOICE) {
			cancelListening();
			if (calibrationPending) {
				voice.cancelCalibration();
				calibrationPending = false;
				lastCalibration = VoiceCalibration.Result.unavailable("not_tested");
			}
			mode = CastInputMode.KEYBOARD;
			config.setVoiceCastingEnabled(false);
			stopVoice();
			temporaryMicForTest = false;
			showFeedback(Component.translatable("voicesorcery.voice.mode.keyboard_on"), FeedbackTone.INFO, 1800L);
			return;
		}
		if (VoiceClientState.known() && !VoiceClientState.available()) {
			mode = CastInputMode.KEYBOARD;
			showFeedback(Component.translatable("voicesorcery.cast.feedback.voice_unavailable"),
					FeedbackTone.WARNING, 2600L);
			return;
		}
		if (voice.isRunning()) {
			if (calibrationPending) {
				voice.cancelCalibration();
				calibrationPending = false;
				lastCalibration = VoiceCalibration.Result.unavailable("not_tested");
			}
			temporaryMicForTest = false;
			mode = CastInputMode.VOICE;
			config.setVoiceCastingEnabled(true);
			showFeedback(Component.translatable("voicesorcery.voice.mode.voice_on"), FeedbackTone.INFO, 2200L);
			return;
		}
		mode = CastInputMode.VOICE;
		config.setVoiceCastingEnabled(true);
		startVoiceAsync((success, errorCode) -> {
			if (!sessionReady) {
				return;
			}
			if (!success) {
				mode = CastInputMode.KEYBOARD;
				config.setVoiceCastingEnabled(false);
				notifyFallback(errorCode, true);
				return;
			}
			showFeedback(Component.translatable("voicesorcery.voice.mode.voice_on"), FeedbackTone.INFO, 2200L);
		});
	}

	private void cycleSelection() {
		List<PageEntry> entries = entries();
		if (entries.isEmpty()) {
			showFeedback(Component.translatable("voicesorcery.cast.no_attuned_pages"), FeedbackTone.WARNING, 1800L);
			return;
		}
		int index = 0;
		for (int i = 0; i < entries.size(); i++) {
			if (entries.get(i).id().equals(selectedPageId)) {
				index = i;
				break;
			}
		}
		PageEntry next = entries.get((index + 1) % entries.size());
		selectPage(next.id());
		showFeedback(Component.translatable("voicesorcery.cast.selected_page", next.name()), FeedbackTone.INFO, 1600L);
	}

	public void selectPage(@Nullable UUID pageId) {
		if (pageId == null) {
			return;
		}
		PageEntry entry = entry(pageId);
		if (entry == null) {
			return;
		}
		selectedPageId = pageId;
		config.setSelectedPageId(pageId);
		showFeedback(Component.translatable("voicesorcery.cast.selected_page", entry.name()), FeedbackTone.INFO, 1600L);
	}

	private void startVoiceListening() {
		if (!voice.isRunning()) {
			startVoiceAsync((success, errorCode) -> {
				if (!success) {
					fallbackToKeyboard(errorCode);
					return;
				}
				if (sessionReady && mode == CastInputMode.VOICE && client.screen == null
						&& client.options != null && client.options.keyUse.isDown() && gestureHeld) {
					beginVoiceListening();
				}
			});
			return;
		}
		beginVoiceListening();
	}

	private void beginVoiceListening() {
		if (VoiceClientState.known() && !VoiceClientState.available()) {
			showFeedback(Component.translatable("voicesorcery.cast.feedback.voice_unavailable"),
					FeedbackTone.WARNING, 2400L);
			return;
		}
		List<PageEntry> entries = entries();
		if (entries.isEmpty()) {
			showFeedback(Component.translatable("voicesorcery.cast.no_attuned_pages"), FeedbackTone.WARNING, 1800L);
			return;
		}
		boolean anyAlias = entries.stream().anyMatch(entry -> VoiceClientState.hasAlias(entry.id()));
		if (!anyAlias) {
			showFeedback(Component.translatable("voicesorcery.cast.no_spoken_names"), FeedbackTone.WARNING, 2400L);
			return;
		}
		if (!voice.beginListening(LISTEN_WINDOW_MS)) {
			fallbackToKeyboard("device_lost");
			return;
		}
		listening = true;
		awaitingVoiceResult = false;
		pendingVoiceRequestId = -1;
		listeningStartNanos = System.nanoTime();
		listeningTimeoutMs = LISTEN_WINDOW_MS;
	}

	private void startKeyboardCast() {
		ensureSelection();
		PageEntry selected = selectedPage();
		if (selected == null) {
			showFeedback(Component.translatable("voicesorcery.cast.no_attuned_pages"), FeedbackTone.WARNING, 1800L);
			return;
		}
		sendCastBegin(selected.id(), CastSource.KEYBOARD);
	}

	private void sendCastBegin(UUID pageId, CastSource source) {
		beginSent = true;
		activePageId = pageId;
		releasePendingCancel = false;
		activeSessionId = null;
		sentCastMode = castMode();
		try {
			net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
					new CastBeginC2S(pageId, source, sentCastMode));
		} catch (RuntimeException exception) {
			LOGGER.debug("Could not send CastBegin: {}", exception.toString());
			beginSent = false;
			activePageId = null;
			showFeedback(Component.translatable("voicesorcery.cast.feedback.send_failed"), FeedbackTone.BAD, 2200L);
		}
	}

	private void sendCancel(UUID sessionId) {
		if (sessionId == null) {
			return;
		}
		try {
			net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new CastCancelC2S(sessionId));
		} catch (RuntimeException exception) {
			LOGGER.debug("Could not send CastCancel: {}", exception.toString());
		}
	}

	private boolean sendModeChange(UUID sessionId, CastMode mode) {
		if (sessionId == null || mode == null) {
			return false;
		}
		try {
			net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
					new CastModeChangeC2S(sessionId, mode));
			return true;
		} catch (RuntimeException exception) {
			LOGGER.debug("Could not send CastModeChange: {}", exception.toString());
			return false;
		}
	}

	private void cancelActiveIfNeeded() {
		if (activeSessionId != null) {
			UUID session = activeSessionId;
			activeSessionId = null;
			beginSent = false;
			activePageId = null;
			releasePendingCancel = false;
			sendCancel(session);
		} else if (beginSent) {
			// CastBegin is in flight; cancel as soon as the authoritative session id arrives.
			releasePendingCancel = true;
		}
	}

	private void cancelListening() {
		if (!listening) {
			return;
		}
		listening = false;
		awaitingVoiceResult = false;
		pendingVoiceRequestId = -1;
		voice.cancelListening();
	}

	private boolean isLookingAtArcaneTable(Minecraft client) {
		if (client.level == null || !(client.hitResult instanceof BlockHitResult hit)) {
			return false;
		}
		BlockPos pos = hit.getBlockPos();
		return pos != null && client.level.getBlockState(pos).is(ModBlocks.ARCANE_TABLE);
	}

	public void onCastSync(CastSyncS2C payload) {
		if (payload == null) {
			return;
		}
		CastState state = payload.state();
		if (state == CastState.CHANNELING || state == CastState.DELAYED) {
			cancelListening();
			if (beginSent && (activePageId == null || activePageId.equals(payload.pageId()))) {
				activeSessionId = payload.sessionId();
				activePageId = payload.pageId();
				sentCastMode = payload.mode();
				boolean keyUseDown = client.options != null && client.options.keyUse.isDown();
				if (releasePendingCancel || !keyUseDown) {
					UUID session = activeSessionId;
					activeSessionId = null;
					beginSent = false;
					activePageId = null;
					releasePendingCancel = false;
					sendCancel(session);
				}
			}
			if (state == CastState.DELAYED) {
				showFeedback(Component.translatable("voicesorcery.cast.feedback.focus_disrupted"),
						FeedbackTone.WARNING, 1600L);
				playUiSound(SoundEvents.NOTE_BLOCK_BASS, 0.6f);
			} else {
				PageEntry entry = entry(payload.pageId());
				listening = false;
				showFeedback(Component.translatable("voicesorcery.cast.feedback.channeling",
						entry == null ? Component.translatable("voicesorcery.cast.unknown_page") : entry.name()),
						FeedbackTone.INFO, 1000L);
			}
		} else if (state == CastState.COMPLETED) {
			clearActiveIfMatching(payload);
			showFeedback(Component.translatable("voicesorcery.cast.feedback.completed"), FeedbackTone.GOOD, 2200L);
			playUiSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.5f);
		} else if (state == CastState.CANCELLED) {
			clearActiveIfMatching(payload);
			showFeedback(Component.translatable("voicesorcery.cast.feedback.cancelled_no_cost"), FeedbackTone.INFO, 1800L);
		} else if (state == CastState.REJECTED) {
			clearActiveIfMatching(payload);
			showFeedback(rejectText(payload.reason()), FeedbackTone.BAD, 2600L);
		}
	}

	private void clearActiveIfMatching(CastSyncS2C payload) {
		if (beginSent || activeSessionId != null || activePageId != null) {
			activeSessionId = null;
			activePageId = null;
			beginSent = false;
			releasePendingCancel = false;
			sentCastMode = CastMode.NORMAL;
		}
	}

	private Component rejectText(String reason) {
		String code = reason == null || reason.isBlank() ? "rejected" : reason;
		Component detail = Component.translatableWithFallback("voicesorcery.cast.reject." + code, code);
		return Component.translatable("voicesorcery.cast.feedback.rejected", detail);
	}

	private void fallbackToKeyboard(String errorCode) {
		listening = false;
		voice.cancelListening();
		stopVoice();
		mode = CastInputMode.KEYBOARD;
		config.setVoiceCastingEnabled(false);
		temporaryMicForTest = false;
		calibrationPending = false;
		notifyFallback(errorCode, true);
	}

	private void notifyFallback(String errorCode, boolean chat) {
		Component reason = errorText(errorCode);
		Component message = Component.translatable("voicesorcery.voice.fallback", reason);
		if (chat && client.player != null) {
			client.player.displayClientMessage(message, false);
		}
		showFeedback(message, FeedbackTone.WARNING, 3600L);
	}

	public static Component errorText(@Nullable String errorCode) {
		String code = errorCode == null || errorCode.isBlank() ? "engine_failed" : errorCode;
		return Component.translatableWithFallback("voicesorcery.voice.error." + code, code);
	}

	@Override
	public void onListeningEnded(short[] pcm, String reason) {
		if (!listening || awaitingVoiceResult) {
			return;
		}
		if (pcm == null || pcm.length == 0) {
			listening = false;
			if ("speech".equals(reason)) {
				showFeedback(Component.translatable("voicesorcery.cast.feedback.not_heard"),
						FeedbackTone.WARNING, 1600L);
			}
			return;
		}
		boolean stillHolding = client.options != null && client.options.keyUse.isDown()
				&& client.screen == null && gestureHeld;
		if (!stillHolding) {
			listening = false;
			return;
		}
		int requestId = nextVoiceRequestId++;
		if (nextVoiceRequestId <= 0) {
			nextVoiceRequestId = 1;
		}
		try {
			net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
					new VoiceAudioC2S(requestId, VoiceAudio.pcm16FromShorts(pcm)));
		} catch (RuntimeException exception) {
			LOGGER.debug("Could not send voice audio: {}", exception.toString());
			listening = false;
			showFeedback(Component.translatable("voicesorcery.cast.feedback.send_failed"),
					FeedbackTone.BAD, 2200L);
			return;
		}
		pendingVoiceRequestId = requestId;
		awaitingVoiceResult = true;
		voiceRequestSentNanos = System.nanoTime();
		voiceResponseDeadlineNanos = voiceRequestSentNanos + VOICE_RESPONSE_TIMEOUT_MS * 1_000_000L;
	}

	/** Server result for the pending voice attempt. Stale/late results are ignored. */
	public void onVoiceResult(VoiceResultS2C payload) {
		if (payload == null || !listening || !awaitingVoiceResult
				|| payload.requestId() != pendingVoiceRequestId) {
			return;
		}
		awaitingVoiceResult = false;
		pendingVoiceRequestId = -1;
		listening = false;
		long roundTripMs = Math.max(0L, (System.nanoTime() - voiceRequestSentNanos) / 1_000_000L);
		LOGGER.debug("Voice result {} in {} ms client round-trip, {} ms server", payload.status(),
				roundTripMs, payload.latencyMs());
		switch (payload.status()) {
			case MATCH -> completeVoiceMatch(payload.pageId());
			case NO_MATCH, TIMEOUT -> showFeedback(Component.translatable("voicesorcery.cast.feedback.not_heard"),
					FeedbackTone.WARNING, 1600L);
			case NO_ALIAS -> showFeedback(Component.translatable("voicesorcery.cast.no_spoken_names"),
					FeedbackTone.WARNING, 2400L);
			case BUSY -> showFeedback(Component.translatable("voicesorcery.cast.feedback.voice_busy"),
					FeedbackTone.WARNING, 2200L);
			case UNAVAILABLE -> showFeedback(Component.translatable("voicesorcery.cast.feedback.voice_unavailable"),
					FeedbackTone.WARNING, 2400L);
			case ERROR -> showFeedback(Component.translatable("voicesorcery.cast.feedback.voice_error"),
					FeedbackTone.WARNING, 2200L);
		}
	}

	private void completeVoiceMatch(@Nullable UUID pageId) {
		if (pageId == null) {
			showFeedback(Component.translatable("voicesorcery.cast.feedback.not_heard"), FeedbackTone.WARNING, 1600L);
			return;
		}
		boolean stillHolding = client.options != null && client.options.keyUse.isDown()
				&& client.screen == null && gestureHeld;
		if (!stillHolding) {
			// Right-click was released (or a screen opened) before the match landed: no cast request.
			return;
		}
		PageEntry entry = entry(pageId);
		if (entry == null) {
			// The matched page was deleted or detached while listening: no cast request.
			showFeedback(Component.translatable("voicesorcery.cast.feedback.not_heard"), FeedbackTone.WARNING, 1600L);
			return;
		}
		showFeedback(Component.translatable("voicesorcery.cast.feedback.heard", entry.name()),
				FeedbackTone.GOOD, 1200L);
		sendCastBegin(pageId, CastSource.VOICE);
	}

	@Override
	public void onCalibration(VoiceCalibration.Result result, String mixerDescription) {
		calibrationPending = false;
		lastCalibration = result == null ? VoiceCalibration.Result.unavailable("engine_failed") : result;
		lastCalibrationMixer = mixerDescription == null ? "" : mixerDescription;
		if (temporaryMicForTest && mode == CastInputMode.KEYBOARD) {
			stopVoice();
			temporaryMicForTest = false;
		}
	}

	@Override
	public void onDeviceFailure(String errorCode) {
		if (!sessionReady) {
			return;
		}
		if (temporaryMicForTest && mode == CastInputMode.KEYBOARD) {
			calibrationPending = false;
			lastCalibration = VoiceCalibration.Result.unavailable(errorCode);
			lastCalibrationMixer = "";
			temporaryMicForTest = false;
			stopVoice();
			setMicrophoneNotice(Component.translatable("voicesorcery.settings.test_failed",
					errorText(errorCode)), false);
			return;
		}
		fallbackToKeyboard(errorCode);
	}

	public boolean testMicrophone() {
		if (shutdown) {
			return false;
		}
		if (voice.isRunning()) {
			return beginCalibrationNow();
		}
		if (mode == CastInputMode.KEYBOARD) {
			temporaryMicForTest = true;
		}
		calibrationPending = true;
		lastCalibration = VoiceCalibration.Result.unavailable("not_tested");
		lastCalibrationMixer = "";
		startVoiceAsync((success, errorCode) -> {
			if (!success) {
				microphoneAvailableCache = Boolean.FALSE;
				lastCalibration = VoiceCalibration.Result.unavailable(errorCode);
				lastCalibrationMixer = "";
				calibrationPending = false;
				temporaryMicForTest = false;
				setMicrophoneNotice(Component.translatable("voicesorcery.settings.test_failed",
						errorText(errorCode)), false);
				return;
			}
			microphoneAvailableCache = Boolean.TRUE;
			calibrationPending = false;
			beginCalibrationNow();
		});
		return true;
	}

	private boolean beginCalibrationNow() {
		calibrationPending = false;
		lastCalibration = VoiceCalibration.Result.unavailable("not_tested");
		if (!voice.beginCalibration()) {
			lastCalibration = VoiceCalibration.Result.unavailable("busy");
			lastCalibrationMixer = "";
			return false;
		}
		calibrationPending = true;
		return true;
	}

	/** Stops an active test capture without affecting normal voice casting capture. */
	public void stopMicrophoneTest() {
		boolean wasTesting = calibrationPending || temporaryMicForTest;
		if (!wasTesting) {
			return;
		}
		boolean wasPending = calibrationPending;
		voice.cancelCalibration();
		calibrationPending = false;
		if (!voice.isRunning()) {
			// Also cancels a test capture open still in flight on the worker.
			stopVoice();
			temporaryMicForTest = false;
		} else if (temporaryMicForTest && mode == CastInputMode.KEYBOARD) {
			stopVoice();
			temporaryMicForTest = false;
		}
		if (wasPending) {
			lastCalibration = VoiceCalibration.Result.unavailable("stopped");
			lastCalibrationMixer = "";
		}
	}

	public void onSettingsClosed() {
		if (temporaryMicForTest && mode == CastInputMode.KEYBOARD) {
			if (calibrationPending) {
				voice.cancelCalibration();
				calibrationPending = false;
				lastCalibration = VoiceCalibration.Result.unavailable("not_tested");
				lastCalibrationMixer = "";
			}
			stopVoice();
			temporaryMicForTest = false;
		}
	}

	public void onDisconnect() {
		listening = false;
		awaitingVoiceResult = false;
		pendingVoiceRequestId = -1;
		voice.cancelListening();
		stopVoice();
		beginSent = false;
		activeSessionId = null;
		activePageId = null;
		releasePendingCancel = false;
		sentCastMode = CastMode.NORMAL;
		shoutToggled = false;
		sessionReady = false;
		gestureHeld = false;
		temporaryMicForTest = false;
		calibrationPending = false;
		lastGrimoireSeen = null;
		lastProgressSeen = null;
		feedbackText = null;
		radial.reset();
	}

	/** Stops capture, cancels pending worker operations, and releases backend resources. */
	public void shutdown() {
		shutdown = true;
		voiceStartSequence++;
		listening = false;
		awaitingVoiceResult = false;
		pendingVoiceRequestId = -1;
		calibrationPending = false;
		temporaryMicForTest = false;
		voice.cancelListening();
		voice.stop();
		activeCaptureSelectionKey = null;
		microphoneExecutor.shutdownNow();
		microphones.shutdown();
	}

	public void copySelectedFeedback() {
		PageEntry entry = selectedPage();
		if (entry != null) {
			showFeedback(Component.translatable("voicesorcery.cast.selected_page", entry.name()), FeedbackTone.INFO, 1600L);
		}
	}

	public void playUiSound(net.minecraft.sounds.SoundEvent event, float pitch) {
		if (event == null || client.getSoundManager() == null) {
			return;
		}
		try {
			client.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch));
		} catch (RuntimeException exception) {
			LOGGER.debug("Could not play UI sound: {}", exception.toString());
		}
	}

	public void playUiSound(net.minecraft.core.Holder<SoundEvent> event, float pitch) {
		if (event == null || client.getSoundManager() == null) {
			return;
		}
		try {
			client.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch));
		} catch (RuntimeException exception) {
			LOGGER.debug("Could not play UI sound: {}", exception.toString());
		}
	}
}

package dev.voicesorcery.client.voice;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.concurrent.Executor;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client-side microphone coordinator. Owns one capture stream, uses the energy
 * VAD to isolate a single spoken attempt, and hands the bounded PCM utterance
 * to the input controller, which sends it to the Minecraft server for
 * recognition. No speech model runs on the client. Microphone failures are
 * reported as callbacks so the controller can fall back to keyboard mode.
 */
public final class VoiceInputService {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery");
	private static final long CALIBRATION_WINDOW_NANOS = 900_000_000L;
	private static final int MAX_CALIBRATION_SAMPLES = (int) (1.0 * AudioCapture.SAMPLE_RATE);

	public enum Mode {
		IDLE,
		LISTENING,
		CALIBRATING
	}

	public record StartResult(boolean success, String errorCode) {
	}

	public interface Events {
		/** Called with captured PCM for speech, or an empty array and a reason such as "silence". */
		void onListeningEnded(short[] pcm, String reason);

		void onCalibration(VoiceCalibration.Result result, String mixerDescription);

		void onDeviceFailure(String errorCode);
	}

	private final Object lock = new Object();
	private final Executor mainExecutor;
	private final Events events;
	private final VoiceActivityGate gate = new VoiceActivityGate();
	private static final int LEVEL_HISTORY_SIZE = 32;
	private final Deque<short[]> preRoll = new ArrayDeque<>();
	private long listenSequence;
	private @Nullable MicrophoneStream stream;
	private long streamGeneration;
	private boolean running;
	private String mixerDescription = "";
	private Mode mode = Mode.IDLE;
	private boolean pendingResetUtterance;
	private volatile double liveLevel;
	private final double[] levelHistory = new double[LEVEL_HISTORY_SIZE];
	private int levelHistoryPos;

	// Listening state
	private long listenDeadlineNanos;
	private boolean listenSpeechStarted;
	private final ShortBuffer listenBuffer = new ShortBuffer(8192);

	// Calibration state
	private long calibrationDeadlineNanos;
	private short[] calibrationBuffer = new short[0];
	private int calibrationLength;

	public VoiceInputService(Executor mainExecutor, Events events) {
		this.mainExecutor = mainExecutor;
		this.events = events;
	}

	/** Compatibility path: synchronously opens Java Sound. Prefer {@link #startOpened}. */
	public StartResult start() {
		return start(null);
	}

	/** Compatibility path: synchronously opens the requested mixer name. */
	public StartResult start(@Nullable String preferredMixerName) {
		AudioCapture.Stream opened;
		try {
			opened = AudioCapture.open(preferredMixerName);
		} catch (AudioCapture.CaptureException exception) {
			return new StartResult(false, exception.code());
		} catch (RuntimeException exception) {
			LOGGER.debug("Microphone open failed: {}", exception.toString());
			return new StartResult(false, "engine_failed");
		}
		return startOpened(opened);
	}

	/**
	 * Adopts an already-opened capture stream. Opening is done by the caller on
	 * a worker thread so the render thread never blocks.
	 */
	public StartResult startOpened(MicrophoneStream opened) {
		if (opened == null) {
			return new StartResult(false, "no_device");
		}
		synchronized (lock) {
			if (running) {
				opened.close();
				return new StartResult(true, "");
			}
			stream = opened;
			mixerDescription = opened.description();
			gate.reset();
			preRoll.clear();
			mode = Mode.IDLE;
			pendingResetUtterance = false;
			resetLevels();
			running = true;
			final long generation = ++streamGeneration;
			try {
				opened.start(new AudioCapture.FrameListener() {
					@Override
					public void onFrame(short[] frame) {
						handleFrame(frame, generation);
					}

					@Override
					public void onFailure(String errorCode, Throwable error) {
						handleStreamFailure(errorCode, error, generation);
					}
				});
			} catch (RuntimeException exception) {
				LOGGER.debug("Microphone stream start failed: {}", exception.toString());
				running = false;
				stream = null;
				mixerDescription = "";
				try {
					opened.close();
				} catch (RuntimeException ignored) {
					// Ignore close failure on a stream that could not start.
				}
				return new StartResult(false, "engine_failed");
			}
			return new StartResult(true, "");
		}
	}

	public void stop() {
		MicrophoneStream toClose;
		synchronized (lock) {
			streamGeneration++;
			running = false;
			mode = Mode.IDLE;
			pendingResetUtterance = false;
			preRoll.clear();
			listenSequence++;
			toClose = stream;
			stream = null;
			mixerDescription = "";
			resetLevels();
		}
		if (toClose != null) {
			toClose.close();
		}
	}

	/** Current normalized RMS level (0..1) for the live test meter. */
	public double liveLevel() {
		return liveLevel;
	}

	/** Most recent normalized frame levels, oldest first, for the waveform. */
	public double[] recentLevels() {
		synchronized (lock) {
			double[] copy = new double[LEVEL_HISTORY_SIZE];
			for (int i = 0; i < LEVEL_HISTORY_SIZE; i++) {
				copy[i] = levelHistory[(levelHistoryPos + i) % LEVEL_HISTORY_SIZE];
			}
			return copy;
		}
	}

	private void resetLevels() {
		liveLevel = 0.0;
		Arrays.fill(levelHistory, 0.0);
		levelHistoryPos = 0;
	}

	private void recordLevel(short[] frame) {
		double level = Math.max(0.0, Math.min(1.0, VoiceActivityGate.frameRms(frame) * 8.0));
		liveLevel = level;
		levelHistory[levelHistoryPos] = level;
		levelHistoryPos = (levelHistoryPos + 1) % LEVEL_HISTORY_SIZE;
	}

	/** Cancels an in-progress calibration without dispatching a result. */
	public void cancelCalibration() {
		synchronized (lock) {
			if (mode == Mode.CALIBRATING) {
				mode = Mode.IDLE;
				calibrationBuffer = new short[0];
				calibrationLength = 0;
			}
		}
	}

	public boolean isRunning() {
		synchronized (lock) {
			return running;
		}
	}

	public String mixerDescription() {
		synchronized (lock) {
			return mixerDescription;
		}
	}

	public double noiseFloor() {
		synchronized (lock) {
			return gate.noiseFloor();
		}
	}

	public Mode mode() {
		synchronized (lock) {
			return mode;
		}
	}

	public boolean beginListening(long timeoutMs) {
		synchronized (lock) {
			if (!running) {
				return false;
			}
			// Pre-roll belongs to idle time only. Never carry speech captured during
			// an earlier take or cast window into this window.
			preRoll.clear();
			listenBuffer.clear();
			listenSequence++;
			mode = Mode.LISTENING;
			listenSpeechStarted = false;
			listenDeadlineNanos = System.nanoTime() + Math.max(100L, timeoutMs) * 1_000_000L;
			pendingResetUtterance = true;
			return true;
		}
	}

	public void cancelListening() {
		synchronized (lock) {
			if (mode == Mode.LISTENING) {
				mode = Mode.IDLE;
				pendingResetUtterance = false;
				listenBuffer.clear();
				listenSpeechStarted = false;
				listenSequence++;
			}
		}
	}

	public boolean beginCalibration() {
		synchronized (lock) {
			if (!running) {
				return false;
			}
			if (mode == Mode.LISTENING) {
				cancelListening();
			}
			preRoll.clear();
			mode = Mode.CALIBRATING;
			calibrationDeadlineNanos = System.nanoTime() + CALIBRATION_WINDOW_NANOS;
			calibrationBuffer = new short[MAX_CALIBRATION_SAMPLES];
			calibrationLength = 0;
			return true;
		}
	}

	private void handleStreamFailure(String errorCode, Throwable error, long generation) {
		boolean wasCalibrating;
		synchronized (lock) {
			if (!running || generation != streamGeneration) {
				return;
			}
			streamGeneration++;
			LOGGER.warn("Microphone capture failed ({}): {}", errorCode,
					error == null ? "unknown" : error.getMessage());
			running = false;
			wasCalibrating = mode == Mode.CALIBRATING;
			mode = Mode.IDLE;
			pendingResetUtterance = false;
			preRoll.clear();
			listenSequence++;
			stream = null;
			resetLevels();
		}
		if (wasCalibrating) {
			dispatch(() -> events.onCalibration(VoiceCalibration.Result.unavailable(errorCode), ""));
		}
		dispatch(() -> events.onDeviceFailure(errorCode));
	}

	private void handleFrame(short[] frame, long generation) {
		synchronized (lock) {
			if (!running || generation != streamGeneration) {
				return;
			}
			recordLevel(frame);
			if (pendingResetUtterance) {
				gate.resetUtterance();
				pendingResetUtterance = false;
			}
			long now = System.nanoTime();
			switch (mode) {
				case IDLE -> {
					gate.accept(frame);
					preRollAdd(frame);
				}
				case LISTENING -> handleListeningFrame(frame, now);
				case CALIBRATING -> handleCalibrationFrame(frame, now);
			}
		}
	}

	private void handleListeningFrame(short[] frame, long now) {
		VoiceActivityGate.State state = gate.accept(frame);
		if (state == VoiceActivityGate.State.SPEECH_START) {
			listenSpeechStarted = true;
			listenBuffer.clear();
			feedPreRoll(listenBuffer);
			listenBuffer.add(frame);
		} else if (state == VoiceActivityGate.State.SPEECH && listenSpeechStarted) {
			listenBuffer.add(frame);
		} else if (state == VoiceActivityGate.State.SPEECH_END && listenSpeechStarted) {
			listenBuffer.add(frame);
			finishListening(true, "speech");
			return;
		}
		if (now >= listenDeadlineNanos) {
			if (listenSpeechStarted) {
				finishListening(true, "speech");
			} else {
				listenSpeechStarted = false;
				listenBuffer.clear();
				mode = Mode.IDLE;
				dispatch(() -> events.onListeningEnded(new short[0], "silence"));
			}
		}
	}

	private void finishListening(boolean speech, String reason) {
		short[] captured = speech ? listenBuffer.toArray() : new short[0];
		listenBuffer.clear();
		listenSpeechStarted = false;
		mode = Mode.IDLE;
		listenSequence++;
		dispatch(() -> events.onListeningEnded(captured, reason));
	}

	private void handleCalibrationFrame(short[] frame, long now) {
		gate.accept(frame);
		if (calibrationLength + frame.length <= calibrationBuffer.length) {
			System.arraycopy(frame, 0, calibrationBuffer, calibrationLength, frame.length);
			calibrationLength += frame.length;
		}
		if (now >= calibrationDeadlineNanos) {
			short[] pcm = Arrays.copyOf(calibrationBuffer, calibrationLength);
			calibrationBuffer = new short[0];
			calibrationLength = 0;
			mode = Mode.IDLE;
			VoiceCalibration.Result result = VoiceCalibration.analyze(pcm);
			String description = mixerDescription;
			dispatch(() -> events.onCalibration(result, description));
		}
	}

	private void feedPreRoll(ShortBuffer capture) {
		for (short[] past : preRoll) {
			capture.add(past);
		}
	}

	private void preRollAdd(short[] frame) {
		preRoll.addLast(frame);
		while (preRoll.size() > VoiceActivityGate.PRE_ROLL_FRAMES) {
			preRoll.removeFirst();
		}
	}

	private void dispatch(Runnable task) {
		try {
			mainExecutor.execute(task);
		} catch (RuntimeException exception) {
			LOGGER.debug("Could not dispatch voice event: {}", exception.toString());
		}
	}

	private static final class ShortBuffer {
		private short[] data;
		private int length;

		ShortBuffer(int initialCapacity) {
			this.data = new short[Math.max(320, initialCapacity)];
		}

		void clear() {
			length = 0;
		}

		void add(short[] samples) {
			if (samples == null || samples.length == 0) {
				return;
			}
			ensureCapacity(length + samples.length);
			System.arraycopy(samples, 0, data, length, samples.length);
			length += samples.length;
		}

		short[] toArray() {
			return Arrays.copyOf(data, length);
		}

		private void ensureCapacity(int required) {
			if (required <= data.length) {
				return;
			}
			int newSize = Math.max(data.length * 2, required);
			data = Arrays.copyOf(data, newSize);
		}
	}
}

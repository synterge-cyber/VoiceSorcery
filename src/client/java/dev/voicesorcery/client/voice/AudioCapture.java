package dev.voicesorcery.client.voice;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;

/**
 * Continuous microphone capture using only Java Sound. Tries 16 kHz mono first
 * and falls back to supported device formats, converting/resampling to 16 kHz
 * mono signed 16-bit PCM in 20 ms frames. All failures surface as callbacks
 * (never crashes) so the client can fall back to keyboard mode.
 */
public final class AudioCapture {
	public static final int SAMPLE_RATE = 16000;
	public static final int FRAME_SAMPLES = VoiceActivityGate.FRAME_SAMPLES;

	public static final class CaptureException extends Exception {
		private final String code;

		public CaptureException(String code, String message) {
			super(message);
			this.code = code;
		}

		public String code() {
			return code;
		}
	}

	public record CaptureInfo(String mixerName, AudioFormat format) {
	}

	/** A mixer that exposes at least one capture line, with a preferred format. */
	public record CaptureDevice(String mixerName, String description, AudioFormat format) {
	}

	public interface FrameListener {
		void onFrame(short[] frame);

		void onFailure(String errorCode, Throwable error);
	}

	private AudioCapture() {
	}

	private static AudioFormat[] candidateFormats() {
		return new AudioFormat[] {
				new AudioFormat(16000, 16, 1, true, false),
				new AudioFormat(48000, 16, 1, true, false),
				new AudioFormat(44100, 16, 1, true, false),
				new AudioFormat(48000, 16, 2, true, false),
				new AudioFormat(44100, 16, 2, true, false),
		};
	}

	public static List<CaptureInfo> listSupportedFormats() {
		List<CaptureInfo> result = new ArrayList<>();
		try {
			for (Mixer.Info mixerInfo : AudioSystem.getMixerInfo()) {
				Mixer mixer = AudioSystem.getMixer(mixerInfo);
				try {
					for (AudioFormat fmt : candidateFormats()) {
						DataLine.Info info = new DataLine.Info(TargetDataLine.class, fmt);
						if (mixer.isLineSupported(info)) {
							result.add(new CaptureInfo(mixerInfo.getName(), fmt));
							break;
						}
					}
				} catch (RuntimeException ignored) {
					// Some mixers throw on query; skip them.
				}
			}
		} catch (RuntimeException ignored) {
			// No audio system available.
		}
		return result;
	}

	/**
	 * Lists every Java Sound mixer that exposes a capture line. Names are
	 * deduplicated while preserving the system enumeration order so the UI can
	 * offer a stable, selectable list of microphones.
	 */
	public static List<CaptureDevice> listCaptureDevices() {
		List<CaptureDevice> result = new ArrayList<>();
		Set<String> seenNames = new HashSet<>();
		try {
			for (Mixer.Info mixerInfo : AudioSystem.getMixerInfo()) {
				String mixerName = mixerInfo.getName();
				if (mixerName == null || mixerName.isBlank() || !seenNames.add(mixerName)) {
					continue;
				}
				Mixer mixer = AudioSystem.getMixer(mixerInfo);
				try {
					for (AudioFormat fmt : candidateFormats()) {
						DataLine.Info info = new DataLine.Info(TargetDataLine.class, fmt);
						if (mixer.isLineSupported(info)) {
							String description = mixerInfo.getDescription() == null ? "" : mixerInfo.getDescription();
							result.add(new CaptureDevice(mixerName, description, fmt));
							break;
						}
					}
				} catch (RuntimeException ignored) {
					// Some mixers throw on query; skip them.
				}
			}
		} catch (RuntimeException ignored) {
			// No audio system available.
		}
		return result;
	}

	/** Opens the best available microphone line without starting capture. */
	public static Stream open() throws CaptureException {
		return open(null);
	}

	/**
	 * Opens the requested mixer, or the best available capture line when
	 * {@code preferredMixerName} is null/blank.
	 */
	public static Stream open(String preferredMixerName) throws CaptureException {
		String preferred = preferredMixerName == null || preferredMixerName.isBlank()
				? null
				: preferredMixerName.trim();
		LineUnavailableException lastLineError = null;
		try {
			Mixer.Info[] mixerInfos = AudioSystem.getMixerInfo();
			List<Mixer.Info> candidates = new ArrayList<>();
			for (Mixer.Info mixerInfo : mixerInfos) {
				if (preferred == null || preferred.equals(mixerInfo.getName())) {
					candidates.add(mixerInfo);
				}
			}
			if (preferred != null && candidates.isEmpty()) {
				throw new CaptureException("no_device", "Selected microphone was not found: " + preferred);
			}
			for (AudioFormat fmt : candidateFormats()) {
				DataLine.Info info = new DataLine.Info(TargetDataLine.class, fmt);
				for (Mixer.Info mixerInfo : candidates) {
					Mixer mixer;
					boolean supported;
					try {
						mixer = AudioSystem.getMixer(mixerInfo);
						supported = mixer.isLineSupported(info);
					} catch (RuntimeException ignored) {
						continue;
					}
					if (!supported) {
						continue;
					}
					TargetDataLine line = null;
					try {
						line = (TargetDataLine) mixer.getLine(info);
						line.open(fmt);
						return new Stream(line, fmt, mixerInfo.getName());
					} catch (LineUnavailableException | RuntimeException exception) {
						if (exception instanceof LineUnavailableException lineError) {
							lastLineError = lineError;
						}
						if (line != null) {
							try {
								line.close();
							} catch (RuntimeException ignored) {
								// Ignore close failures on a line that could not open.
							}
						}
					}
				}
			}
		} catch (SecurityException exception) {
			throw new CaptureException("permission_denied", "Microphone permission denied");
		} catch (RuntimeException exception) {
			throw new CaptureException("engine_failed", "Audio system unavailable: " + exception.getMessage());
		}
		String detail = lastLineError == null ? "no capture line" : lastLineError.getMessage();
		String prefix = preferred == null ? "No usable microphone capture line found" : "Could not open microphone '" + preferred + "'";
		throw new CaptureException("no_device", prefix + " (" + detail + ")");
	}

	public static boolean isMicrophoneAvailable() {
		return isMicrophoneAvailable(null);
	}

	public static boolean isMicrophoneAvailable(String preferredMixerName) {
		try (Stream stream = open(preferredMixerName)) {
			return stream != null;
		} catch (CaptureException | RuntimeException exception) {
			return false;
		}
	}

	/** One opened microphone capture line and its daemon worker thread. */
	public static final class Stream implements MicrophoneStream {
		private final TargetDataLine line;
		private final AudioFormat format;
		private final String mixerName;
		private volatile boolean running;
		private volatile Thread thread;

		private Stream(TargetDataLine line, AudioFormat format, String mixerName) {
			this.line = line;
			this.format = format;
			this.mixerName = mixerName;
		}

		@Override
		public String backendId() {
			return MicrophoneService.BACKEND_JAVASOUND;
		}

		@Override
		public String deviceId() {
			return mixerName;
		}

		public String mixerName() {
			return mixerName;
		}

		public AudioFormat format() {
			return format;
		}

		@Override
		public String description() {
			String display = MicrophoneLabels.javaSoundDisplayName(mixerName);
			if (display.isBlank()) {
				display = mixerName;
			}
			return display + " (" + Math.round(format.getSampleRate()) + " Hz, "
					+ (format.getChannels() == 1 ? "mono" : format.getChannels() + " ch") + ")";
		}

		@Override
		public boolean isRunning() {
			return running;
		}

		@Override
		public synchronized void start(FrameListener listener) {
			if (running) {
				return;
			}
			running = true;
			Thread worker = new Thread(() -> runLoop(listener), "voicesorcery-audio");
			worker.setDaemon(true);
			thread = worker;
			worker.start();
		}

		private void runLoop(FrameListener listener) {
			Pcm16kConverter converter = new Pcm16kConverter(format);
			int frameSize = Math.max(1, format.getFrameSize());
			int framesPerChunk = Math.max(1, Math.round(format.getSampleRate() * 0.02f));
			byte[] chunk = new byte[frameSize * framesPerChunk];
			try {
				line.start();
				int zeroReads = 0;
				while (running) {
					if (!line.isOpen()) {
						throw new IllegalStateException("Microphone line was closed");
					}
					// OpenJDK's DirectAudioDevice capture line only reports active
					// after the first read, so do not check isActive() before read().
					int read = line.read(chunk, 0, chunk.length);
					if (read < 0) {
						if (!running) {
							break;
						}
						throw new IllegalStateException("Microphone read failed");
					}
					if (read == 0) {
						if (!running) {
							break;
						}
						if (!line.isActive() || ++zeroReads >= 50) {
							throw new IllegalStateException("Microphone line became inactive");
						}
						continue;
					}
					zeroReads = 0;
					converter.process(chunk, read, frame -> {
						if (running) {
							try {
								listener.onFrame(frame);
							} catch (RuntimeException exception) {
								// Never let a listener bug kill the capture thread silently.
								if (running) {
									running = false;
									listener.onFailure("engine_failed", exception);
								}
							}
						}
					});
				}
			} catch (Throwable throwable) {
				if (running) {
					running = false;
					try {
						listener.onFailure("device_lost", throwable);
					} catch (RuntimeException ignored) {
						// Callback failures are not fatal.
					}
				}
			} finally {
				running = false;
				try {
					line.stop();
				} catch (RuntimeException ignored) {
					// Line may already be closed.
				}
				try {
					line.close();
				} catch (RuntimeException ignored) {
					// Ignore close failures during shutdown.
				}
			}
		}

		@Override
		public void close() {
			running = false;
			Thread worker = thread;
			if (worker != null && worker != Thread.currentThread()) {
				try {
					line.stop();
				} catch (RuntimeException ignored) {
					// Line may already be stopped.
				}
				try {
					line.close();
				} catch (RuntimeException ignored) {
					// Ignore close failures during shutdown.
				}
			}
		}
	}

	private interface SampleSink {
		void accept(short sample);
	}

	/** Stateful converter from the opened line format to 16 kHz mono PCM16 frames. */
	static final class Pcm16kConverter {
		private final int channels;
		private final int frameSize;
		private final double step;
		private double previousMono;
		private long inputCount;
		private double nextOutputIndex;
		private final short[] pending = new short[FRAME_SAMPLES * 2];
		private int pendingLength;

		Pcm16kConverter(AudioFormat format) {
			this.channels = Math.max(1, format.getChannels());
			this.frameSize = Math.max(2, format.getFrameSize());
			this.step = format.getSampleRate() / (double) SAMPLE_RATE;
		}

		void process(byte[] raw, int length, java.util.function.Consumer<short[]> frameConsumer) {
			int frames = Math.max(0, length / frameSize);
			if (frames == 0) {
				return;
			}
			double[] chunk = new double[frames];
			ByteBuffer buffer = ByteBuffer.wrap(raw, 0, length).order(ByteOrder.LITTLE_ENDIAN);
			for (int i = 0; i < frames; i++) {
				double sum = 0;
				for (int c = 0; c < channels; c++) {
					int offset = i * frameSize + c * 2;
					if (offset + 2 <= length) {
						sum += buffer.getShort(offset) / 32768.0;
					}
				}
				chunk[i] = sum / channels;
			}
			long maxAbs = inputCount + frames - 1;
			double base = inputCount - 1;
			while (nextOutputIndex <= maxAbs + 1.0e-9) {
				double position = nextOutputIndex - base;
				int i0 = (int) Math.floor(position);
				double frac = position - i0;
				if (i0 < 0) {
					i0 = 0;
					frac = 0;
				}
				int i1 = Math.min(frames, i0 + 1);
				if (i0 > frames) {
					i0 = frames;
				}
				double v0 = extValue(i0, chunk, frames);
				double v1 = extValue(i1, chunk, frames);
				double value = v0 + (v1 - v0) * frac;
				emit(clampShort(value), frameConsumer);
				nextOutputIndex += step;
			}
			previousMono = chunk[frames - 1];
			inputCount += frames;
		}

		private double extValue(int extIndex, double[] chunk, int frames) {
			if (extIndex <= 0) {
				return previousMono;
			}
			int index = Math.min(frames - 1, extIndex - 1);
			return chunk[index];
		}

		private void emit(short sample, java.util.function.Consumer<short[]> frameConsumer) {
			if (pendingLength >= pending.length) {
				pendingLength = 0;
			}
			pending[pendingLength++] = sample;
			if (pendingLength >= FRAME_SAMPLES) {
				short[] frame = java.util.Arrays.copyOf(pending, FRAME_SAMPLES);
				pendingLength = 0;
				frameConsumer.accept(frame);
			}
		}

		private static short clampShort(double value) {
			int v = (int) Math.round(value * 32768.0);
			return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v));
		}
	}
}

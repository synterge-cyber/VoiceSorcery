package dev.voicesorcery.client.voice;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.sound.sampled.AudioFormat;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Primary microphone backend using Minecraft's bundled LWJGL OpenAL capture
 * APIs. Enumeration and capture never create or destroy a context or touch
 * Minecraft's playback device; only capture-device calls are used and all
 * failures fall back to Java Sound.
 */
public final class OpenAlMicrophoneBackend implements MicrophoneBackend {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery");
	private static final int MAX_ENUMERATION_BYTES = 64 * 1024;
	private static final int MAX_ENUMERATION_DEVICES = 128;

	private record CaptureFormat(int sampleRate, int channels, int alFormat) {
		AudioFormat toAudioFormat() {
			return new AudioFormat(sampleRate, 16, channels, true, false);
		}
	}

	private static final List<CaptureFormat> CANDIDATE_FORMATS = List.of(
			new CaptureFormat(16000, 1, AL10.AL_FORMAT_MONO16),
			new CaptureFormat(48000, 1, AL10.AL_FORMAT_MONO16),
			new CaptureFormat(44100, 1, AL10.AL_FORMAT_MONO16),
			new CaptureFormat(48000, 2, AL10.AL_FORMAT_STEREO16),
			new CaptureFormat(44100, 2, AL10.AL_FORMAT_STEREO16)
	);

	@Override
	public String id() {
		return MicrophoneService.BACKEND_OPENAL;
	}

	@Override
	public List<MicrophoneDevice> listDevices() {
		try {
			if (!captureSupported()) {
				return List.of();
			}
			long address = ALC10.nalcGetString(0L, ALC11.ALC_CAPTURE_DEVICE_SPECIFIER);
			List<String> rawNames = readStringList(address);
			if (rawNames.isEmpty()) {
				return List.of();
			}
			String defaultSpecifier = safeDefaultSpecifier();
			Set<String> seen = new LinkedHashSet<>();
			List<MicrophoneDevice> devices = new ArrayList<>();
			for (String raw : rawNames) {
				if (raw == null || raw.isBlank() || !seen.add(raw)) {
					continue;
				}
				String display = MicrophoneLabels.openAlDisplayName(raw);
				if (display.isBlank()) {
					display = raw.trim();
				}
				boolean isDefault = defaultSpecifier != null && defaultSpecifier.equals(raw);
				devices.add(new MicrophoneDevice(raw, display, "OpenAL", isDefault));
			}
			return List.copyOf(devices);
		} catch (Throwable throwable) {
			LOGGER.debug("OpenAL capture enumeration unavailable: {}", throwable.toString());
			return List.of();
		}
	}

	@Override
	public MicrophoneStream open(@Nullable String deviceId) throws AudioCapture.CaptureException {
		String specifier = deviceId == null || deviceId.isBlank() ? null : deviceId.trim();
		try {
			if (!captureSupported()) {
				throw new AudioCapture.CaptureException("no_device", "OpenAL capture is not available");
			}
			AudioCapture.CaptureException lastError = null;
			for (CaptureFormat format : CANDIDATE_FORMATS) {
				try {
					clearCaptureError();
					int bufferFrames = Math.max(1024, Math.round(format.sampleRate() * 0.2f));
					long device = specifier == null
							? ALC11.alcCaptureOpenDevice((CharSequence) null, format.sampleRate(),
									format.alFormat(), bufferFrames)
							: ALC11.alcCaptureOpenDevice(specifier, format.sampleRate(),
									format.alFormat(), bufferFrames);
					if (device == 0L) {
						lastError = new AudioCapture.CaptureException("no_device",
								"Could not open OpenAL microphone" + (specifier == null ? "" : " '" + specifier + "'"));
						continue;
					}
					String displayName = displayNameForOpen(specifier);
					return new OpenAlCaptureStream(device, specifier, displayName, format);
				} catch (Throwable throwable) {
					lastError = new AudioCapture.CaptureException("engine_failed", messageOf(throwable));
				}
			}
			if (lastError != null) {
				throw lastError;
			}
			throw new AudioCapture.CaptureException("no_device", "No usable OpenAL microphone found");
		} catch (AudioCapture.CaptureException exception) {
			throw exception;
		} catch (SecurityException exception) {
			throw new AudioCapture.CaptureException("permission_denied", "Microphone permission denied");
		} catch (Throwable throwable) {
			LOGGER.debug("OpenAL microphone open unavailable: {}", throwable.toString());
			throw new AudioCapture.CaptureException("engine_failed", messageOf(throwable));
		}
	}

	private static boolean captureSupported() {
		ALCCapabilities capabilities = ALC.getCapabilities();
		if (capabilities == null) {
			return false;
		}
		if (!capabilities.ALC_EXT_CAPTURE && !capabilities.OpenALC11) {
			return false;
		}
		return capabilities.alcCaptureOpenDevice != 0L
				&& capabilities.alcCaptureStart != 0L
				&& capabilities.alcCaptureSamples != 0L
				&& capabilities.alcCaptureCloseDevice != 0L;
	}

	private static void clearCaptureError() {
		try {
			ALC10.alcGetError(0L);
		} catch (Throwable ignored) {
			// Error-state cleanup is best-effort.
		}
	}

	private static @Nullable String safeDefaultSpecifier() {
		try {
			String value = ALC10.alcGetString(0L, ALC11.ALC_CAPTURE_DEFAULT_DEVICE_SPECIFIER);
			return value == null || value.isBlank() ? null : value;
		} catch (Throwable throwable) {
			return null;
		}
	}

	private static String displayNameForOpen(@Nullable String specifier) {
		if (specifier == null) {
			String defaultSpecifier = safeDefaultSpecifier();
			if (defaultSpecifier != null) {
				String cleaned = MicrophoneLabels.openAlDisplayName(defaultSpecifier);
				if (!cleaned.isBlank()) {
					return cleaned;
				}
			}
			return "System default";
		}
		String cleaned = MicrophoneLabels.openAlDisplayName(specifier);
		return cleaned.isBlank() ? specifier : cleaned;
	}

	/**
	 * Reads OpenAL's NUL-separated, double-NUL-terminated string list. LWJGL's
	 * {@code alcGetString} helper only decodes the first string, so the raw
	 * pointer is walked here.
	 */
	static List<String> readStringList(long address) {
		if (address == 0L) {
			return List.of();
		}
		List<String> values = new ArrayList<>();
		int offset = 0;
		while (offset < MAX_ENUMERATION_BYTES && values.size() < MAX_ENUMERATION_DEVICES) {
			int start = offset;
			while (offset < MAX_ENUMERATION_BYTES && MemoryUtil.memGetByte(address + offset) != 0) {
				offset++;
			}
			if (offset > start) {
				values.add(MemoryUtil.memUTF8(address + start, offset - start));
			}
			if (offset >= MAX_ENUMERATION_BYTES) {
				break;
			}
			offset++; // skip the string terminator
			if (offset >= MAX_ENUMERATION_BYTES || MemoryUtil.memGetByte(address + offset) == 0) {
				break;
			}
		}
		return values;
	}

	static byte[] littleEndianPcm16(short[] samples) {
		if (samples == null || samples.length == 0) {
			return new byte[0];
		}
		byte[] bytes = new byte[samples.length * 2];
		ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		for (short sample : samples) {
			buffer.putShort(sample);
		}
		return bytes;
	}

	private static String messageOf(Throwable throwable) {
		String message = throwable == null ? null : throwable.getMessage();
		return message == null || message.isBlank() ? String.valueOf(throwable) : message;
	}

	/** One opened OpenAL capture device with a daemon polling worker. */
	private static final class OpenAlCaptureStream implements MicrophoneStream {
		private final long device;
		private final @Nullable String specifier;
		private final String displayName;
		private final CaptureFormat format;
		private final String description;
		private final AudioFormat audioFormat;
		private volatile boolean running;
		private volatile Thread worker;
		private boolean nativeClosed;
		private boolean captureStarted;

		private OpenAlCaptureStream(long device, @Nullable String specifier, String displayName, CaptureFormat format) {
			this.device = device;
			this.specifier = specifier;
			this.displayName = displayName;
			this.format = format;
			this.audioFormat = format.toAudioFormat();
			this.description = displayName + " (" + format.sampleRate() + " Hz, "
					+ (format.channels() == 1 ? "mono" : "stereo") + ")";
		}

		@Override
		public String backendId() {
			return MicrophoneService.BACKEND_OPENAL;
		}

		@Override
		public String deviceId() {
			return specifier == null ? "" : specifier;
		}

		@Override
		public String description() {
			// The cleaned display name and rate are safe to show; raw specifier stays internal.
			return description;
		}

		String displayName() {
			return displayName;
		}

		@Override
		public boolean isRunning() {
			return running;
		}

		@Override
		public synchronized void start(AudioCapture.FrameListener listener) {
			if (running || worker != null || nativeClosed) {
				return;
			}
			running = true;
			Thread thread = new Thread(() -> runLoop(listener), "voicesorcery-audio-openal");
			thread.setDaemon(true);
			worker = thread;
			thread.start();
		}

		private void runLoop(AudioCapture.FrameListener listener) {
			try {
				if (!running) {
					return;
				}
				clearCaptureError();
				ALC11.alcCaptureStart(device);
				captureStarted = true;
				int error = ALC10.alcGetError(device);
				if (error != ALC10.ALC_NO_ERROR) {
					throw new IllegalStateException("OpenAL capture start failed (" + error + ")");
				}
				AudioCapture.Pcm16kConverter converter = new AudioCapture.Pcm16kConverter(audioFormat);
				int channels = Math.max(1, format.channels());
				int chunkFrames = Math.max(320, Math.round(format.sampleRate() * 0.02f));
				while (running) {
					int available = ALC10.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES);
					int sampleError = ALC10.alcGetError(device);
					if (sampleError != ALC10.ALC_NO_ERROR || available < 0) {
						throw new IllegalStateException("OpenAL capture failed (" + sampleError + ")");
					}
					if (available == 0) {
						try {
							Thread.sleep(5L);
						} catch (InterruptedException interrupted) {
							if (!running) {
								break;
							}
						}
						continue;
					}
					int framesToRead = Math.min(available, chunkFrames);
					short[] samples = new short[framesToRead * channels];
					ALC11.alcCaptureSamples(device, samples, framesToRead);
					int readError = ALC10.alcGetError(device);
					if (readError != ALC10.ALC_NO_ERROR) {
						throw new IllegalStateException("OpenAL capture read failed (" + readError + ")");
					}
					byte[] bytes = littleEndianPcm16(samples);
					converter.process(bytes, bytes.length, frame -> {
						if (!running) {
							return;
						}
						try {
							listener.onFrame(frame);
						} catch (RuntimeException exception) {
							if (running) {
								running = false;
								try {
									listener.onFailure("engine_failed", exception);
								} catch (RuntimeException ignored) {
									// Callback failures are not fatal.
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
				closeNative();
			}
		}

		private synchronized void closeNative() {
			if (nativeClosed) {
				return;
			}
			nativeClosed = true;
			try {
				if (captureStarted) {
					ALC11.alcCaptureStop(device);
				}
			} catch (Throwable ignored) {
				// Device may already be gone or not started.
			}
			try {
				ALC11.alcCaptureCloseDevice(device);
			} catch (Throwable ignored) {
				// Ignore close failures during shutdown.
			}
		}

		@Override
		public void close() {
			running = false;
			Thread thread = worker;
			if (thread == null) {
				closeNative();
				return;
			}
			// The worker owns the native handle and closes it in its finally block,
			// avoiding a native use-after-free while alcCaptureSamples is in flight.
			thread.interrupt();
		}
	}
}

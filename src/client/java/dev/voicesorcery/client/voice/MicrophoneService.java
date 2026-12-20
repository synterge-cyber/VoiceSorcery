package dev.voicesorcery.client.voice;

import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Coordinates the ordered capture backends (OpenAL first, Java Sound fallback),
 * caches the last enumeration, and resolves saved/legacy selections into a
 * device that can actually be opened. All potentially slow enumeration/opening
 * is done by the caller on a worker thread.
 */
public final class MicrophoneService {
	public static final String BACKEND_OPENAL = "openal";
	public static final String BACKEND_JAVASOUND = "javasound";
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery");

	/** Result of enumerating the first backend that exposes capture devices. */
	public record Snapshot(String backendId, List<MicrophoneDevice> devices) {
		public Snapshot {
			backendId = backendId == null ? "" : backendId;
			devices = devices == null ? List.of() : List.copyOf(devices);
		}

		public boolean empty() {
			return devices.isEmpty();
		}
	}

	/**
	 * Resolved runtime selection plus any safe config migration. A missing
	 * explicitly-saved device falls back to Automatic at runtime while leaving
	 * the saved selection field intact so a later refresh can retry it.
	 */
	public record Selection(
			@Nullable String openBackendId,
			@Nullable String openDeviceId,
			@Nullable MicrophoneDevice effectiveDevice,
			boolean automatic,
			boolean legacy,
			boolean migrate,
			@Nullable String migratedBackend,
			@Nullable String migratedDeviceId,
			boolean missingSavedDevice
	) {
	}

	private final List<MicrophoneBackend> backends;
	private Snapshot snapshot = new Snapshot(BACKEND_OPENAL, List.of());

	public MicrophoneService() {
		this(List.of(new OpenAlMicrophoneBackend(), new JavaSoundMicrophoneBackend()));
	}

	public MicrophoneService(List<MicrophoneBackend> orderedBackends) {
		if (orderedBackends == null || orderedBackends.isEmpty()) {
			throw new IllegalArgumentException("At least one microphone backend is required");
		}
		this.backends = List.copyOf(orderedBackends);
	}

	public synchronized Snapshot snapshot() {
		return snapshot;
	}

	/**
	 * Enumerates backends in priority order and caches the first non-empty
	 * ordered device list. Never throws: unavailable/failing backends fall
	 * through to the next backend.
	 */
	public synchronized Snapshot refresh() {
		for (MicrophoneBackend backend : backends) {
			List<MicrophoneDevice> devices = List.of();
			try {
				devices = MicrophoneLabels.disambiguate(backend.listDevices());
			} catch (Throwable throwable) {
				LOGGER.debug("Microphone backend {} enumeration failed: {}", backend.id(), throwable.toString());
			}
			if (!devices.isEmpty()) {
				snapshot = new Snapshot(backend.id(), devices);
				return snapshot;
			}
		}
		String fallbackId = backends.get(0).id();
		snapshot = new Snapshot(fallbackId, List.of());
		return snapshot;
	}

	/** Ordered devices from the active backend (refreshing if not yet listed). */
	public synchronized List<MicrophoneDevice> listDevices() {
		if (snapshot.devices().isEmpty()) {
			refresh();
		}
		return snapshot.devices();
	}

	/**
	 * Resolves saved config values against the current device list.
	 *
	 * <ul>
	 * <li>No saved device: Automatic.</li>
	 * <li>Missing backend with a saved device (legacy Java Sound name): match the
	 * active backend by exact ID or exact cleaned display name; otherwise migrate
	 * to Automatic.</li>
	 * <li>Explicit backend/device that is present: open that device.</li>
	 * <li>Explicit backend/device that disappeared: fall back to Automatic and
	 * mark the saved device missing so callers can show a notice and retry.</li>
	 * </ul>
	 */
	public Selection resolve(Snapshot current, @Nullable String savedBackend, @Nullable String savedDeviceId) {
		Snapshot snap = current == null ? snapshot : current;
		String backend = normalizeBackend(savedBackend);
		String device = normalizeDevice(savedDeviceId);
		if (device == null) {
			return new Selection(null, null, null, true, false, false, null, null, false);
		}
		if (backend == null) {
			// Legacy saved Java Sound name: match an exact ID or cleaned label in the
			// active backend (normally OpenAL), then migrate to Automatic when unmatched.
			MicrophoneDevice match = findDevice(snap.devices(), device);
			boolean matchIsOpenAl = BACKEND_OPENAL.equalsIgnoreCase(snap.backendId());
			if (match != null && (!matchIsOpenAl || matchesOpenAlLegacyName(match, device))) {
				return new Selection(snap.backendId(), match.id(), match, false, true, true,
						snap.backendId(), match.id(), false);
			}
			return new Selection(null, null, null, true, true, true, snap.backendId(), null, false);
		}
		boolean activeBackend = backend.equalsIgnoreCase(snap.backendId());
		if (activeBackend) {
			MicrophoneDevice match = findByRawId(snap.devices(), device);
			if (match != null) {
				return new Selection(snap.backendId(), match.id(), match, false, false, false, null, null, false);
			}
		}
		// Saved device disappeared (or its backend is currently unavailable):
		// runtime falls back to Automatic, but keep the saved config for retry.
		return new Selection(null, null, null, true, false, false, null, null, true);
	}

	private static boolean matchesOpenAlLegacyName(MicrophoneDevice device, String legacyName) {
		return device.id().equals(legacyName)
				|| device.displayName().equals(legacyName)
				|| MicrophoneLabels.openAlDisplayName(device.id()).equals(legacyName);
	}

	private static @Nullable MicrophoneDevice findByRawId(List<MicrophoneDevice> devices, String id) {
		for (MicrophoneDevice device : devices) {
			if (device.id().equals(id)) {
				return device;
			}
		}
		return null;
	}

	private static @Nullable MicrophoneDevice findDevice(List<MicrophoneDevice> devices, String saved) {
		for (MicrophoneDevice device : devices) {
			if (device.id().equals(saved) || device.displayName().equals(saved)) {
				return device;
			}
		}
		return null;
	}

	/**
	 * Opens an explicit backend/device, or tries each backend in priority order
	 * with its default device when {@code backendId} is null (Automatic).
	 */
	public MicrophoneStream open(@Nullable String backendId, @Nullable String deviceId) throws AudioCapture.CaptureException {
		String backend = normalizeBackend(backendId);
		String device = normalizeDevice(deviceId);
		if (backend != null) {
			MicrophoneBackend selected = findBackend(backend);
			if (selected == null) {
				throw new AudioCapture.CaptureException("no_device", "Microphone backend is unavailable: " + backend);
			}
			try {
				MicrophoneStream stream = selected.open(device);
				if (stream == null) {
					throw new AudioCapture.CaptureException("no_device", "Microphone backend did not return a capture stream");
				}
				return stream;
			} catch (AudioCapture.CaptureException exception) {
				throw exception;
			} catch (RuntimeException exception) {
				throw new AudioCapture.CaptureException("engine_failed", messageOf(exception));
			}
		}
		AudioCapture.CaptureException last = null;
		for (MicrophoneBackend candidate : backends) {
			try {
				MicrophoneStream stream = candidate.open(device);
				if (stream != null) {
					return stream;
				}
			} catch (AudioCapture.CaptureException exception) {
				last = exception;
			} catch (Throwable throwable) {
				last = new AudioCapture.CaptureException("engine_failed", messageOf(throwable));
			}
		}
		if (last != null) {
			throw new AudioCapture.CaptureException(
					last.code() == null || last.code().isBlank() ? "no_device" : last.code(),
					last.getMessage() == null ? "No usable microphone found" : last.getMessage());
		}
		throw new AudioCapture.CaptureException("no_device", "No usable microphone capture device found");
	}

	private @Nullable MicrophoneBackend findBackend(String id) {
		for (MicrophoneBackend backend : backends) {
			if (backend.id().equalsIgnoreCase(id)) {
				return backend;
			}
		}
		return null;
	}

	private static String messageOf(Throwable throwable) {
		String message = throwable == null ? null : throwable.getMessage();
		return message == null || message.isBlank()
				? String.valueOf(throwable)
				: message;
	}

	private static @Nullable String normalizeBackend(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String value = raw.trim().toLowerCase(java.util.Locale.ROOT);
		return value.isEmpty() ? null : value;
	}

	private static @Nullable String normalizeDevice(@Nullable String raw) {
		if (raw == null) {
			return null;
		}
		String value = raw.trim();
		return value.isEmpty() ? null : value;
	}

	/** Releases backend-global resources on client shutdown. */
	public void shutdown() {
		for (MicrophoneBackend backend : backends) {
			try {
				backend.close();
			} catch (Throwable ignored) {
				// Shutdown cleanup is best-effort.
			}
		}
	}
}

package dev.voicesorcery.client.voice;

import java.util.List;

import org.jetbrains.annotations.Nullable;

/**
 * Capture backend (for example OpenAL or Java Sound). Implementations must
 * return quickly and surface failures as exceptions/empty lists rather than
 * crashing; callers run enumeration and opening off the render thread.
 */
public interface MicrophoneBackend {
	/** Stable backend discriminator persisted in client.json. */
	String id();

	/** Ordered capture devices, with stable raw IDs and friendly display names. */
	List<MicrophoneDevice> listDevices();

	/**
	 * Opens a capture stream for {@code deviceId}, or the backend/system default
	 * when null/blank.
	 */
	MicrophoneStream open(@Nullable String deviceId) throws AudioCapture.CaptureException;

	/** Releases any backend-global resources when the client shuts down. */
	default void close() {
	}
}

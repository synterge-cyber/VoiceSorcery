package dev.voicesorcery.client.voice;

/**
 * One selectable capture device.
 *
 * <p>{@code id} is the stable backend-native identifier saved in client.json
 * and never localized. {@code displayName} is cleaned for people to read;
 * {@code detail} is optional secondary backend/type text. {@code isDefault}
 * marks the system default capture device for the active backend.</p>
 */
public record MicrophoneDevice(String id, String displayName, String detail, boolean isDefault) {
	public MicrophoneDevice {
		id = id == null ? "" : id;
		displayName = displayName == null ? "" : displayName;
		detail = detail == null ? "" : detail;
	}
}

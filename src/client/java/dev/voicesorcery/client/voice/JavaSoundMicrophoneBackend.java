package dev.voicesorcery.client.voice;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

/**
 * Fallback microphone backend backed by the original Java Sound capture path.
 * Raw mixer names remain the stable IDs for legacy config matching; display
 * labels get only conservative suffix cleanup.
 */
public final class JavaSoundMicrophoneBackend implements MicrophoneBackend {
	@Override
	public String id() {
		return MicrophoneService.BACKEND_JAVASOUND;
	}

	@Override
	public List<MicrophoneDevice> listDevices() {
		List<MicrophoneDevice> result = new ArrayList<>();
		for (AudioCapture.CaptureDevice device : AudioCapture.listCaptureDevices()) {
			String id = device.mixerName();
			if (id == null || id.isBlank()) {
				continue;
			}
			String display = MicrophoneLabels.javaSoundDisplayName(id);
			if (display.isBlank()) {
				display = id;
			}
			String detail = device.description() == null || device.description().isBlank()
					? "Java Sound"
					: "Java Sound - " + device.description();
			result.add(new MicrophoneDevice(id, display, detail, result.isEmpty()));
		}
		return List.copyOf(result);
	}

	@Override
	public MicrophoneStream open(@Nullable String deviceId) throws AudioCapture.CaptureException {
		return AudioCapture.open(deviceId);
	}
}

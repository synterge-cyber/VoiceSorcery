package dev.voicesorcery.client.voice;

/** One opened microphone capture stream producing 16 kHz mono PCM16 frames. */
public interface MicrophoneStream extends AutoCloseable {
	String backendId();

	String deviceId();

	String description();

	boolean isRunning();

	void start(AudioCapture.FrameListener listener);

	@Override
	void close();
}

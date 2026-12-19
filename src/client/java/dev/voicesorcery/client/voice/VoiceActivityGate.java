package dev.voicesorcery.client.voice;

/**
 * Simple energy voice-activity gate over 20 ms frames.
 *
 * The first few frames calibrate a room-noise floor; the gate opens when a
 * frame is clearly above that floor and stays open through a short hangover so
 * word gaps and trailing fricatives are not cut off. In Phase 6 the client
 * feeds continuous microphone frames to the gate even while idle, so the noise
 * floor and pre-roll are already warm when a listening window begins. The
 * client only feeds audio to a PhraseMatcher from SPEECH_START (plus pre-roll)
 * onward, so matchers never run continuously on room silence.
 */
public final class VoiceActivityGate {
	public static final int FRAME_SAMPLES = 320; // 20 ms at 16 kHz
	public static final int CALIBRATION_FRAMES = 4;
	// Trailing silence needed before an utterance is sent for recognition.
	// 240 ms keeps short word gaps inside one phrase while cutting ~200 ms of
	// avoidable latency from every solo cast.
	public static final int HANGOVER_FRAMES = 12; // 240 ms
	public static final int PRE_ROLL_FRAMES = 8; // 160 ms

	public enum State {
		SILENCE,
		SPEECH_START,
		SPEECH,
		SPEECH_END
	}

	private int frameIndex;
	private double calibrationSum;
	private double noiseFloor = 0.003;
	private boolean inSpeech;
	private int hangoverLeft;

	public void reset() {
		frameIndex = 0;
		calibrationSum = 0;
		noiseFloor = 0.003;
		inSpeech = false;
		hangoverLeft = 0;
	}

	/** Start a new utterance without discarding the learned room-noise floor. */
	public void resetUtterance() {
		inSpeech = false;
		hangoverLeft = 0;
	}

	public State accept(short[] frame) {
		double rms = frameRms(frame);
		frameIndex++;
		if (frameIndex <= CALIBRATION_FRAMES) {
			calibrationSum += rms;
			if (frameIndex == CALIBRATION_FRAMES) {
				noiseFloor = Math.max(0.001, calibrationSum / CALIBRATION_FRAMES);
			}
			return State.SILENCE;
		}
		double startThreshold = Math.max(0.007, noiseFloor * 2.5);
		if (!inSpeech) {
			if (rms >= startThreshold) {
				inSpeech = true;
				hangoverLeft = HANGOVER_FRAMES;
				return State.SPEECH_START;
			}
			// Track slow changes in the room floor while nobody is speaking.
			noiseFloor = 0.98 * noiseFloor + 0.02 * rms;
			return State.SILENCE;
		}
		double keepThreshold = Math.max(0.006, noiseFloor * 2.0);
		if (rms >= keepThreshold) {
			hangoverLeft = HANGOVER_FRAMES;
			return State.SPEECH;
		}
		hangoverLeft--;
		if (hangoverLeft > 0) {
			return State.SPEECH;
		}
		inSpeech = false;
		return State.SPEECH_END;
	}

	public boolean inSpeech() {
		return inSpeech;
	}

	public boolean calibrated() {
		return frameIndex >= CALIBRATION_FRAMES;
	}

	public double noiseFloor() {
		return noiseFloor;
	}

	public static double frameRms(short[] frame) {
		if (frame == null || frame.length == 0) {
			return 0;
		}
		double sum = 0;
		for (short s : frame) {
			double v = s / 32768.0;
			sum += v * v;
		}
		return Math.sqrt(sum / frame.length);
	}
}

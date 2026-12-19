package dev.voicesorcery.client.voice;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Deterministic synthetic PCM16 audio helpers for pure voice-pipeline tests. */
final class VoiceTestAudio {
	private VoiceTestAudio() {
	}

	static short[] tone(double frequency, double seconds, double amplitude) {
		int samples = (int) Math.round(seconds * AudioCapture.SAMPLE_RATE);
		short[] pcm = new short[samples];
		for (int i = 0; i < samples; i++) {
			double value = amplitude * Math.sin(2.0 * Math.PI * frequency * i / AudioCapture.SAMPLE_RATE);
			pcm[i] = toShort(value);
		}
		return pcm;
	}

	static short[] noise(double seconds, double amplitude, long seed) {
		int samples = (int) Math.round(seconds * AudioCapture.SAMPLE_RATE);
		short[] pcm = new short[samples];
		Random random = new Random(seed);
		for (int i = 0; i < samples; i++) {
			pcm[i] = toShort(amplitude * (random.nextDouble() * 2.0 - 1.0));
		}
		return pcm;
	}

	static short[] silence(double seconds) {
		return new short[(int) Math.round(seconds * AudioCapture.SAMPLE_RATE)];
	}

	static List<short[]> frames(short[] pcm) {
		List<short[]> result = new ArrayList<>();
		int frame = AudioCapture.FRAME_SAMPLES;
		for (int offset = 0; offset + frame <= pcm.length; offset += frame) {
			short[] chunk = new short[frame];
			System.arraycopy(pcm, offset, chunk, 0, frame);
			result.add(chunk);
		}
		return result;
	}

	static short[] concat(short[]... parts) {
		int length = 0;
		for (short[] part : parts) {
			length += part.length;
		}
		short[] out = new short[length];
		int offset = 0;
		for (short[] part : parts) {
			System.arraycopy(part, 0, out, offset, part.length);
			offset += part.length;
		}
		return out;
	}

	private static short toShort(double value) {
		return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, (int) Math.round(value * 32768.0)));
	}
}

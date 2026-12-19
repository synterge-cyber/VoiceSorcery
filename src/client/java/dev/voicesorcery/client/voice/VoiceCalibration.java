package dev.voicesorcery.client.voice;

import java.util.Arrays;

/** Pure analysis helpers for microphone calibration and enrollment feedback. */
public final class VoiceCalibration {
	public record Result(
			boolean usable,
			double durationSeconds,
			double rms,
			int peak,
			boolean clipped,
			double noiseFloor,
			String errorCode
	) {
		public static Result unavailable(String errorCode) {
			return new Result(false, 0.0, 0.0, 0, false, 0.0, errorCode);
		}
	}

	private VoiceCalibration() {
	}

	public static Result analyze(short[] pcm) {
		if (pcm == null || pcm.length == 0) {
			return Result.unavailable("empty");
		}
		double duration = pcm.length / (double) AudioCapture.SAMPLE_RATE;
		double rms = rms(pcm);
		int peak = peak(pcm);
		boolean clipped = peak >= 32767;
		double floor = quietNoiseFloor(pcm);
		String error = "";
		if (clipped) {
			error = "clipped";
		} else if (rms < 0.0002) {
			error = "too_quiet";
		} else if (duration < 0.1) {
			error = "too_short";
		}
		boolean usable = error.isEmpty();
		return new Result(usable, duration, rms, peak, clipped, floor, error);
	}

	private static double rms(short[] pcm) {
		double sum = 0.0;
		for (short sample : pcm) {
			double normalized = sample / 32768.0;
			sum += normalized * normalized;
		}
		return pcm.length == 0 ? 0.0 : Math.sqrt(sum / pcm.length);
	}

	private static int peak(short[] pcm) {
		int peak = 0;
		for (short sample : pcm) {
			peak = Math.max(peak, Math.abs((int) sample));
		}
		return peak;
	}

	/** Estimates a stationary room-noise floor as the mean RMS of the quietest frames. */
	public static double quietNoiseFloor(short[] pcm) {
		if (pcm == null || pcm.length == 0) {
			return 0.0;
		}
		int frames = Math.max(1, pcm.length / VoiceActivityGate.FRAME_SAMPLES);
		double[] energies = new double[frames];
		for (int f = 0; f < frames; f++) {
			int start = f * VoiceActivityGate.FRAME_SAMPLES;
			int length = Math.min(VoiceActivityGate.FRAME_SAMPLES, pcm.length - start);
			short[] frame = Arrays.copyOfRange(pcm, start, start + length);
			energies[f] = VoiceActivityGate.frameRms(frame);
		}
		Arrays.sort(energies);
		int take = Math.max(1, frames / 4);
		double sum = 0;
		for (int i = 0; i < take; i++) {
			sum += energies[i];
		}
		return sum / take;
	}
}

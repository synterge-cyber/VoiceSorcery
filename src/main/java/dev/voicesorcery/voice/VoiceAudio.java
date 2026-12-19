package dev.voicesorcery.voice;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** PCM/WAV helpers for the server-side voice transport. */
public final class VoiceAudio {
	public static final int SAMPLE_RATE = 16_000;
	public static final int BYTES_PER_SAMPLE = 2;
	public static final int BYTES_PER_SECOND = SAMPLE_RATE * BYTES_PER_SAMPLE;

	private VoiceAudio() {
	}

	public static byte[] wavFromPcm16(byte[] pcm16, int sampleRate) {
		byte[] pcm = pcm16 == null ? new byte[0] : pcm16;
		ByteBuffer buffer = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
		buffer.put(new byte[] { 'R', 'I', 'F', 'F' });
		buffer.putInt(36 + pcm.length);
		buffer.put(new byte[] { 'W', 'A', 'V', 'E' });
		buffer.put(new byte[] { 'f', 'm', 't', ' ' });
		buffer.putInt(16);
		buffer.putShort((short) 1);
		buffer.putShort((short) 1);
		buffer.putInt(sampleRate);
		buffer.putInt(sampleRate * BYTES_PER_SAMPLE);
		buffer.putShort((short) BYTES_PER_SAMPLE);
		buffer.putShort((short) 16);
		buffer.put(new byte[] { 'd', 'a', 't', 'a' });
		buffer.putInt(pcm.length);
		buffer.put(pcm);
		return buffer.array();
	}

	public static byte[] pcm16FromShorts(short[] samples) {
		if (samples == null) {
			return new byte[0];
		}
		ByteBuffer buffer = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
		for (short sample : samples) {
			buffer.putShort(sample);
		}
		return buffer.array();
	}
}

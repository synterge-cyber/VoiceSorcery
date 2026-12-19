package dev.voicesorcery.voice;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class VoiceAudioTest {
	@Test
	void convertsPcmSamplesAndWrapsThemInA16kMonoWav() {
		short[] samples = { 0, 1, -1, 32767, -32768 };
		byte[] pcm = VoiceAudio.pcm16FromShorts(samples);
		assertEquals(samples.length * 2, pcm.length);

		byte[] wav = VoiceAudio.wavFromPcm16(pcm, VoiceAudio.SAMPLE_RATE);
		assertEquals(44 + pcm.length, wav.length);
		assertEquals("RIFF", new String(wav, 0, 4, StandardCharsets.US_ASCII));
		assertEquals("WAVE", new String(wav, 8, 4, StandardCharsets.US_ASCII));
		ByteBuffer buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
		assertEquals(36 + pcm.length, buffer.getInt(4));
		assertEquals(1, buffer.getShort(20));
		assertEquals(1, buffer.getShort(22));
		assertEquals(16_000, buffer.getInt(24));
		assertEquals(32_000, buffer.getInt(28));
		assertEquals(16, buffer.getShort(34));
		assertEquals(pcm.length, buffer.getInt(40));
		byte[] tail = new byte[pcm.length];
		System.arraycopy(wav, 44, tail, 0, pcm.length);
		assertArrayEquals(pcm, tail);
	}
}

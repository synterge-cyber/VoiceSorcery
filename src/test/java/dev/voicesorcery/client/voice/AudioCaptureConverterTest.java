package dev.voicesorcery.client.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;

import org.junit.jupiter.api.Test;

class AudioCaptureConverterTest {
	@Test
	void convertsDirect16kMonoIntoTwentyMillisecondFrames() {
		AudioFormat format = new AudioFormat(16000, 16, 1, true, false);
		AudioCapture.Pcm16kConverter converter = new AudioCapture.Pcm16kConverter(format);
		List<short[]> frames = new ArrayList<>();
		byte[] raw = new byte[640 * 2];
		ByteBuffer buffer = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < 640; i++) {
			buffer.putShort((short) (i - 300));
		}
		converter.process(raw, raw.length, frames::add);
		assertEquals(2, frames.size());
		assertEquals(320, frames.get(0).length);
		assertEquals((short) -300, frames.get(0)[0]);
		assertEquals((short) 19, frames.get(0)[319]);
		assertEquals((short) 20, frames.get(1)[0]);
	}

	@Test
	void resamples48kMonoTo16kFrames() {
		AudioFormat format = new AudioFormat(48000, 16, 1, true, false);
		AudioCapture.Pcm16kConverter converter = new AudioCapture.Pcm16kConverter(format);
		List<short[]> frames = new ArrayList<>();
		byte[] raw = new byte[960 * 2];
		ByteBuffer buffer = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < 960; i++) {
			buffer.putShort((short) i);
		}
		converter.process(raw, raw.length, frames::add);
		assertEquals(1, frames.size());
		assertEquals(320, frames.get(0).length);
		assertEquals((short) 0, frames.get(0)[0]);
		assertEquals((short) 3, frames.get(0)[1]);
		assertEquals((short) 957, frames.get(0)[319]);
	}

	@Test
	void downmixesStereoToMono() {
		AudioFormat format = new AudioFormat(48000, 16, 2, true, false);
		AudioCapture.Pcm16kConverter converter = new AudioCapture.Pcm16kConverter(format);
		List<short[]> frames = new ArrayList<>();
		byte[] raw = new byte[960 * 4];
		ByteBuffer buffer = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < 960; i++) {
			buffer.putShort((short) 1000);
			buffer.putShort((short) 3000);
		}
		converter.process(raw, raw.length, frames::add);
		assertEquals(1, frames.size());
		for (short sample : frames.get(0)) {
			assertEquals((short) 2000, sample);
		}
		assertTrue(frames.get(0).length == AudioCapture.FRAME_SAMPLES);
	}

	@Test
	void resamples441kStereoAcrossArbitraryChunks() {
		AudioFormat format = new AudioFormat(44100, 16, 2, true, false);
		AudioCapture.Pcm16kConverter converter = new AudioCapture.Pcm16kConverter(format);
		List<short[]> frames = new ArrayList<>();
		ByteBuffer first = ByteBuffer.allocate(441 * 4).order(ByteOrder.LITTLE_ENDIAN);
		ByteBuffer second = ByteBuffer.allocate(441 * 4).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < 882; i++) {
			ByteBuffer target = i < 441 ? first : second;
			target.putShort((short) 1200);
			target.putShort((short) 2800);
		}
		converter.process(first.array(), first.capacity(), frames::add);
		assertTrue(frames.isEmpty());
		converter.process(second.array(), second.capacity(), frames::add);
		assertEquals(1, frames.size());
		assertEquals(AudioCapture.FRAME_SAMPLES, frames.get(0).length);
		for (short sample : frames.get(0)) {
			assertEquals((short) 2000, sample);
		}
	}

	@Test
	void splitsLongInputIntoMultipleExactTwentyMillisecondFrames() {
		AudioFormat format = new AudioFormat(16000, 16, 1, true, false);
		AudioCapture.Pcm16kConverter converter = new AudioCapture.Pcm16kConverter(format);
		List<short[]> frames = new ArrayList<>();
		byte[] raw = new byte[1600 * 2];
		ByteBuffer buffer = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
		for (int i = 0; i < 1600; i++) {
			buffer.putShort((short) (i % 1000));
		}
		converter.process(raw, raw.length, frames::add);
		assertEquals(5, frames.size());
		for (short[] frame : frames) {
			assertEquals(AudioCapture.FRAME_SAMPLES, frame.length);
		}
	}
}

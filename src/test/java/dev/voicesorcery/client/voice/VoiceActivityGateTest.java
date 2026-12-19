package dev.voicesorcery.client.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VoiceActivityGateTest {
	@Test
	void calibratesThenDetectsSpeechStartAndEnd() {
		assertEquals(320, VoiceActivityGate.FRAME_SAMPLES);
		assertEquals(12, VoiceActivityGate.HANGOVER_FRAMES);
		assertEquals(8, VoiceActivityGate.PRE_ROLL_FRAMES);
		VoiceActivityGate gate = new VoiceActivityGate();
		short[] silence = new short[VoiceActivityGate.FRAME_SAMPLES];
		short[] speech = VoiceTestAudio.tone(440.0, 0.02, 0.3);

		for (int i = 0; i < VoiceActivityGate.CALIBRATION_FRAMES; i++) {
			assertEquals(VoiceActivityGate.State.SILENCE, gate.accept(silence));
		}
		assertTrue(gate.calibrated());
		assertEquals(VoiceActivityGate.State.SPEECH_START, gate.accept(speech));
		assertTrue(gate.inSpeech());
		// The 12th silent frame ends the utterance (~240 ms hangover after speech).
		for (int i = 0; i < 11; i++) {
			assertEquals(VoiceActivityGate.State.SPEECH, gate.accept(silence));
		}
		assertEquals(VoiceActivityGate.State.SPEECH_END, gate.accept(silence));
		assertFalse(gate.inSpeech());
	}

	@Test
	void resetUtteranceKeepsLearnedNoiseFloor() {
		VoiceActivityGate gate = new VoiceActivityGate();
		short[] silence = new short[VoiceActivityGate.FRAME_SAMPLES];
		for (int i = 0; i < VoiceActivityGate.CALIBRATION_FRAMES + 10; i++) {
			gate.accept(silence);
		}
		double floor = gate.noiseFloor();
		gate.resetUtterance();
		assertEquals(floor, gate.noiseFloor(), 1.0e-9);
		assertTrue(gate.calibrated());
	}

	@Test
	void tracksSlowRoomNoiseFloorWhileSilent() {
		VoiceActivityGate gate = new VoiceActivityGate();
		short[] silence = new short[VoiceActivityGate.FRAME_SAMPLES];
		for (int i = 0; i < VoiceActivityGate.CALIBRATION_FRAMES; i++) {
			gate.accept(silence);
		}
		double initial = gate.noiseFloor();
		short[] quietNoise = VoiceTestAudio.noise(0.02, 0.002, 7L);
		for (int i = 0; i < 200; i++) {
			gate.accept(quietNoise);
		}
		assertTrue(gate.noiseFloor() != initial);
		assertTrue(gate.noiseFloor() > 0.0);
	}
}

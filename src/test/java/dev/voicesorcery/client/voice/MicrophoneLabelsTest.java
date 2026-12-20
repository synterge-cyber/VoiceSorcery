package dev.voicesorcery.client.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class MicrophoneLabelsTest {
	@Test
	void stripsOpenAlFrameworkPrefixForDisplayOnly() {
		assertEquals("Built-in Audio Analog Stereo",
				MicrophoneLabels.openAlDisplayName("OpenAL Soft on Built-in Audio Analog Stereo"));
		assertEquals("USB Microphone", MicrophoneLabels.openAlDisplayName("openal on USB Microphone"));
		assertEquals("Raw Capture Specifier", MicrophoneLabels.openAlDisplayName("Raw Capture Specifier"));
		assertEquals("", MicrophoneLabels.openAlDisplayName("   "));
		assertEquals("", MicrophoneLabels.openAlDisplayName(null));
	}

	@Test
	void cleansObviousJavaSoundSuffixesAndCollapsesWhitespace() {
		assertEquals("PulseAudio", MicrophoneLabels.javaSoundDisplayName("PulseAudio Mixer"));
		assertEquals("USB Audio", MicrophoneLabels.javaSoundDisplayName("USB Audio Capture Device"));
		assertEquals("Primary Sound Capture",
				MicrophoneLabels.javaSoundDisplayName("  Primary   Sound Capture   Capture Driver  "));
		assertEquals("Line In", MicrophoneLabels.javaSoundDisplayName("Line In"));
		assertEquals("", MicrophoneLabels.javaSoundDisplayName(null));
		// A suffix is only removed when a readable base remains.
		assertEquals("Mixer", MicrophoneLabels.javaSoundDisplayName("Mixer"));
	}

	@Test
	void displayNameDependsOnBackend() {
		assertEquals("USB Mic", MicrophoneLabels.displayNameFor("openal", "OpenAL Soft on USB Mic"));
		assertEquals("USB Mic", MicrophoneLabels.displayNameFor("javasound", "USB Mic Mixer"));
		assertEquals("USB Mic", MicrophoneLabels.displayNameFor("javasound", "USB Mic"));
	}

	@Test
	void disambiguatesDuplicateLabelsWhilePreservingOrderIdsAndDefault() {
		List<MicrophoneDevice> input = List.of(
				new MicrophoneDevice("raw-1", "USB Mic", "OpenAL", false),
				new MicrophoneDevice("raw-2", "USB Mic", "OpenAL", true),
				new MicrophoneDevice("raw-1", "Duplicate ID", "OpenAL", false),
				new MicrophoneDevice("raw-3", "USB Mic (2)", "OpenAL", false)
		);
		List<MicrophoneDevice> cleaned = MicrophoneLabels.disambiguate(input);
		assertEquals(3, cleaned.size());
		assertEquals("raw-1", cleaned.get(0).id());
		assertEquals("USB Mic", cleaned.get(0).displayName());
		assertFalse(cleaned.get(0).isDefault());
		assertEquals("raw-2", cleaned.get(1).id());
		assertEquals("USB Mic (2)", cleaned.get(1).displayName());
		assertTrue(cleaned.get(1).isDefault());
		assertEquals("raw-3", cleaned.get(2).id());
		assertEquals("USB Mic (2) (2)", cleaned.get(2).displayName());
	}
}

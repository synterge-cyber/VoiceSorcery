package dev.voicesorcery.client.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

class MicrophoneServiceTest {
	private static final class FakeStream implements MicrophoneStream {
		private final String backendId;
		private final String deviceId;
		private boolean running;
		private boolean closed;

		FakeStream(String backendId, String deviceId) {
			this.backendId = backendId;
			this.deviceId = deviceId;
		}

		@Override
		public String backendId() {
			return backendId;
		}

		@Override
		public String deviceId() {
			return deviceId == null ? "" : deviceId;
		}

		@Override
		public String description() {
			return "fake";
		}

		@Override
		public boolean isRunning() {
			return running;
		}

		@Override
		public void start(AudioCapture.FrameListener listener) {
			running = true;
		}

		@Override
		public void close() {
			running = false;
			closed = true;
		}
	}

	private static final class FakeBackend implements MicrophoneBackend {
		private final String id;
		private List<MicrophoneDevice> devices;
		private boolean throwOnList;
		private boolean failOpen;
		private String openErrorCode = "no_device";
		private boolean closed;
		private final List<String> opened = new ArrayList<>();
		private int listCalls;

		FakeBackend(String id, List<MicrophoneDevice> devices) {
			this.id = id;
			this.devices = devices;
		}

		@Override
		public String id() {
			return id;
		}

		@Override
		public List<MicrophoneDevice> listDevices() {
			listCalls++;
			if (throwOnList) {
				throw new IllegalStateException("enumeration failed");
			}
			return devices;
		}

		@Override
		public MicrophoneStream open(@Nullable String deviceId) throws AudioCapture.CaptureException {
			opened.add(deviceId == null ? "<auto>" : deviceId);
			if (failOpen) {
				throw new AudioCapture.CaptureException(openErrorCode, "open failed");
			}
			return new FakeStream(id, deviceId);
		}

		@Override
		public void close() {
			closed = true;
		}
	}

	private static List<MicrophoneDevice> devices(String... specs) {
		List<MicrophoneDevice> result = new ArrayList<>();
		for (int i = 0; i < specs.length; i++) {
			String spec = specs[i];
			String[] parts = spec.split("\\|", 2);
			result.add(new MicrophoneDevice(parts[0], parts.length > 1 ? parts[1] : parts[0], "fake", i == 0));
		}
		return result;
	}

	@Test
	void usesOrderedPrimaryDevicesAndFallsBackWhenUnavailableOrThrowing() {
		FakeBackend openal = new FakeBackend("openal", devices("raw-b|Beta", "raw-a|Alpha"));
		FakeBackend javaSound = new FakeBackend("javasound", devices("js-1|Fallback"));
		MicrophoneService service = new MicrophoneService(List.of(openal, javaSound));

		MicrophoneService.Snapshot snapshot = service.refresh();
		assertEquals("openal", snapshot.backendId());
		assertEquals(List.of("raw-b", "raw-a"),
				snapshot.devices().stream().map(MicrophoneDevice::id).toList());
		assertEquals(List.of("raw-b", "raw-a"),
				service.listDevices().stream().map(MicrophoneDevice::id).toList());

		openal.devices = List.of();
		snapshot = service.refresh();
		assertEquals("javasound", snapshot.backendId());
		assertEquals(List.of("js-1"), snapshot.devices().stream().map(MicrophoneDevice::id).toList());

		openal.devices = devices("raw-b|Beta");
		openal.throwOnList = true;
		snapshot = service.refresh();
		assertEquals("javasound", snapshot.backendId());
		assertEquals(1, snapshot.devices().size());
	}

	@Test
	void disambiguatesDuplicateLabelsFromBackend() {
		FakeBackend openal = new FakeBackend("openal", devices("a|Mic", "b|Mic"));
		MicrophoneService service = new MicrophoneService(List.of(openal));
		MicrophoneService.Snapshot snapshot = service.refresh();
		assertEquals("Mic", snapshot.devices().get(0).displayName());
		assertEquals("Mic (2)", snapshot.devices().get(1).displayName());
	}

	@Test
	void resolvesAutomaticExplicitAndMissingSelections() {
		FakeBackend openal = new FakeBackend("openal", devices("raw-1|Mic One", "raw-2|Mic Two"));
		MicrophoneService service = new MicrophoneService(List.of(openal, new FakeBackend("javasound", List.of())));
		MicrophoneService.Snapshot snapshot = service.refresh();

		MicrophoneService.Selection automatic = service.resolve(snapshot, null, null);
		assertTrue(automatic.automatic());
		assertTrue(automatic.openBackendId() == null && automatic.openDeviceId() == null);
		assertNull(automatic.effectiveDevice());
		assertFalse(automatic.missingSavedDevice());
		assertFalse(automatic.migrate());

		MicrophoneService.Selection explicit = service.resolve(snapshot, "openal", "raw-2");
		assertFalse(explicit.automatic());
		assertEquals("openal", explicit.openBackendId());
		assertEquals("raw-2", explicit.openDeviceId());
		assertEquals("Mic Two", explicit.effectiveDevice().displayName());
		assertFalse(explicit.missingSavedDevice());
		assertFalse(explicit.migrate());

		MicrophoneService.Selection wrongBackend = service.resolve(snapshot, "javasound", "js-mic");
		assertTrue(wrongBackend.automatic());
		assertTrue(wrongBackend.missingSavedDevice());
		assertNull(wrongBackend.effectiveDevice());
		assertNull(wrongBackend.openDeviceId());

		MicrophoneService.Selection gone = service.resolve(snapshot, "openal", "raw-gone");
		assertTrue(gone.automatic());
		assertTrue(gone.missingSavedDevice());
		assertFalse(gone.migrate());
	}

	@Test
	void migratesLegacyJavaSoundNameToOpenAlExactNameOrAutomatic() {
		FakeBackend openal = new FakeBackend("openal",
				devices("OpenAL Soft on USB Mic|USB Mic", "raw-2|Line In"));
		MicrophoneService service = new MicrophoneService(List.of(openal));
		MicrophoneService.Snapshot snapshot = service.refresh();

		MicrophoneService.Selection byDisplay = service.resolve(snapshot, null, "USB Mic");
		assertTrue(byDisplay.legacy());
		assertTrue(byDisplay.migrate());
		assertFalse(byDisplay.missingSavedDevice());
		assertEquals("openal", byDisplay.openBackendId());
		assertEquals("OpenAL Soft on USB Mic", byDisplay.openDeviceId());
		assertEquals("openal", byDisplay.migratedBackend());
		assertEquals("OpenAL Soft on USB Mic", byDisplay.migratedDeviceId());
		assertEquals("USB Mic", byDisplay.effectiveDevice().displayName());

		MicrophoneService.Selection byRaw = service.resolve(snapshot, null, "OpenAL Soft on USB Mic");
		assertTrue(byRaw.migrate());
		assertEquals("OpenAL Soft on USB Mic", byRaw.openDeviceId());

		MicrophoneService.Selection unmatched = service.resolve(snapshot, null, "Old Java Sound Mixer");
		assertTrue(unmatched.legacy());
		assertTrue(unmatched.migrate());
		assertTrue(unmatched.automatic());
		assertFalse(unmatched.missingSavedDevice());
		assertEquals("openal", unmatched.migratedBackend());
		assertNull(unmatched.migratedDeviceId());
		assertNull(unmatched.openDeviceId());
	}

	@Test
	void migratesLegacyJavaSoundNameThroughFallbackWhenOpenAlUnavailable() {
		FakeBackend openal = new FakeBackend("openal", List.of());
		FakeBackend javaSound = new FakeBackend("javasound",
				devices("PulseAudio Mixer|PulseAudio"));
		MicrophoneService service = new MicrophoneService(List.of(openal, javaSound));
		MicrophoneService.Snapshot snapshot = service.refresh();
		assertEquals("javasound", snapshot.backendId());

		MicrophoneService.Selection selection = service.resolve(snapshot, null, "PulseAudio Mixer");
		assertTrue(selection.legacy());
		assertTrue(selection.migrate());
		assertFalse(selection.missingSavedDevice());
		assertEquals("javasound", selection.openBackendId());
		assertEquals("PulseAudio Mixer", selection.openDeviceId());
		assertEquals("javasound", selection.migratedBackend());
		assertEquals("PulseAudio Mixer", selection.migratedDeviceId());
	}

	@Test
	void openAutomaticTriesBackendsInOrderAndExplicitFailureIsReported() throws Exception {
		FakeBackend openal = new FakeBackend("openal", devices("raw-1|Mic"));
		openal.failOpen = true;
		FakeBackend javaSound = new FakeBackend("javasound", devices("js-1|Fallback"));
		MicrophoneService service = new MicrophoneService(List.of(openal, javaSound));

		MicrophoneStream opened = service.open(null, null);
		assertEquals("javasound", opened.backendId());
		assertEquals(List.of("<auto>"), javaSound.opened);

		openal.failOpen = false;
		opened = service.open(null, null);
		assertEquals("openal", opened.backendId());
		assertEquals(2, openal.opened.size());

		openal.opened.clear();
		MicrophoneStream explicit = service.open("openal", "raw-1");
		assertEquals("openal", explicit.backendId());
		assertEquals(List.of("raw-1"), openal.opened);

		openal.failOpen = true;
		openal.openErrorCode = "permission_denied";
		openal.opened.clear();
		AudioCapture.CaptureException exception = assertThrows(AudioCapture.CaptureException.class,
				() -> service.open("openal", "raw-1"));
		assertEquals("permission_denied", exception.code());
		assertEquals(List.of("raw-1"), openal.opened);
		assertTrue(javaSound.opened.size() == 1, "explicit backend failure must not silently switch backend");
	}

	@Test
	void shutdownClosesBackends() {
		FakeBackend openal = new FakeBackend("openal", devices("raw-1|Mic"));
		FakeBackend javaSound = new FakeBackend("javasound", devices());
		MicrophoneService service = new MicrophoneService(List.of(openal, javaSound));
		service.shutdown();
		assertTrue(openal.closed);
		assertTrue(javaSound.closed);
	}
}

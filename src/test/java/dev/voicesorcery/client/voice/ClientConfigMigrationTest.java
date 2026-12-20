package dev.voicesorcery.client.voice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientConfigMigrationTest {
	private static Path configFile(Path dir) throws Exception {
		Path file = dir.resolve("voicesorcery").resolve("client.json");
		Files.createDirectories(file.getParent());
		return file;
	}

	@Test
	void legacyClientJsonWithoutBackendLoadsAsLegacyJavaSoundSelection(@TempDir Path dir) throws Exception {
		Path file = configFile(dir);
		Files.writeString(file, """
				{
				  "voiceCastingEnabled": true,
				  "selectedPageId": "00000000-0000-0000-0000-000000000001",
				  "microphoneDevice": "  USB Mic Mixer  ",
				  "shoutToggle": true
				}
				""");
		ClientConfig config = ClientConfig.at(dir);
		assertEquals("USB Mic Mixer", config.microphoneDevice());
		assertNull(config.microphoneBackend());
		assertTrue(config.legacyMicrophoneSelection());
		assertTrue(config.voiceModeRequested());
		assertTrue(config.shoutToggle());
	}

	@Test
	void backendQualifiedSelectionPersistsAndClearsLegacyFlag(@TempDir Path dir) throws Exception {
		Path file = configFile(dir);
		Files.writeString(file, """
				{
				  "microphoneDevice": "USB Mic Mixer"
				}
				""");
		ClientConfig config = ClientConfig.at(dir);
		assertTrue(config.legacyMicrophoneSelection());

		config.setMicrophoneSelection("OpenAL", "OpenAL Soft on USB Mic");
		ClientConfig reloaded = ClientConfig.at(dir);
		assertEquals("openal", reloaded.microphoneBackend());
		assertEquals("OpenAL Soft on USB Mic", reloaded.microphoneDevice());
		assertFalse(reloaded.legacyMicrophoneSelection());
		assertFalse(reloaded.legacyMicrophoneSelection());
		assertTrue(Files.readString(file).contains("\"microphoneBackend\": \"openal\""));
	}

	@Test
	void automaticSelectionAndUnknownBackendAreNormalized(@TempDir Path dir) throws Exception {
		Path file = configFile(dir);
		Files.writeString(file, """
				{
				  "microphoneBackend": "wasapi",
				  "microphoneDevice": "Legacy Mic"
				}
				""");
		ClientConfig legacy = ClientConfig.at(dir);
		assertNull(legacy.microphoneBackend());
		assertTrue(legacy.legacyMicrophoneSelection());

		legacy.setMicrophoneSelection(null, null);
		ClientConfig automatic = ClientConfig.at(dir);
		assertNull(automatic.microphoneBackend());
		assertNull(automatic.microphoneDevice());
		assertFalse(automatic.legacyMicrophoneSelection());

		automatic.setMicrophoneSelection("javasound", "Legacy Mic");
		ClientConfig fallback = ClientConfig.at(dir);
		assertEquals("javasound", fallback.microphoneBackend());
		assertEquals("Legacy Mic", fallback.microphoneDevice());
		assertFalse(fallback.legacyMicrophoneSelection());
	}

	@Test
	void legacyDeviceOnlySetterKeepsNullOrExistingBackendSemantics(@TempDir Path dir) throws Exception {
		ClientConfig config = ClientConfig.at(dir);
		config.setMicrophoneDevice("Old Mixer");
		assertTrue(config.legacyMicrophoneSelection());
		assertNull(config.microphoneBackend());

		config.setMicrophoneSelection("openal", "raw-id");
		config.setMicrophoneDevice("replacement");
		ClientConfig reloaded = ClientConfig.at(dir);
		assertEquals("openal", reloaded.microphoneBackend());
		assertEquals("replacement", reloaded.microphoneDevice());
		assertFalse(reloaded.legacyMicrophoneSelection());
	}
}

package dev.voicesorcery.client.voice;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShoutClientConfigTest {
	@Test
	void shoutTogglePreferenceDefaultsFalseAndPersists(@TempDir Path dir) {
		Path file = dir.resolve("client.json");
		ClientConfig config = new ClientConfig(file);
		assertFalse(config.shoutToggle());
		config.setShoutToggle(true);
		assertTrue(Files.exists(file));
		ClientConfig reloaded = new ClientConfig(file);
		assertTrue(reloaded.shoutToggle());
		reloaded.setShoutToggle(false);
		assertFalse(new ClientConfig(file).shoutToggle());
	}
}

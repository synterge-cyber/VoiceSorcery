package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

class ShoutPolicyTest {
	@Test
	void shoutNeverUsesMapRevealOrMicrophoneLoudness() throws IOException {
		List<Path> roots = List.of(
				Path.of("src/main/java/dev/voicesorcery/spell"),
				Path.of("src/main/java/dev/voicesorcery/program"),
				Path.of("src/client/java/dev/voicesorcery/client/input"),
				Path.of("src/client/java/dev/voicesorcery/client/render"));
		for (Path root : roots) {
			try (var files = Files.walk(root)) {
				for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
					String text = Files.readString(file);
					String name = file.getFileName().toString();
					assertFalse(text.contains("setWaypoint"), name);
					assertFalse(text.contains("TrackedWaypoint"), name);
					assertFalse(text.contains("ClientboundMapItemDataPacket"), name);
					assertFalse(text.contains("loudness"), name);
					assertFalse(text.contains("decibel"), name);
				}
			}
		}
		String castService = Files.readString(Path.of("src/main/java/dev/voicesorcery/spell/CastService.java"));
		assertFalse(castService.contains("dev.voicesorcery.client"));
	}
}

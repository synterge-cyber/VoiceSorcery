package dev.voicesorcery.program;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class ProgramPolicyTest {
	@Test
	void newProgramAndRuntimePackagesAvoidRngChunkLoadingBlocksAndClientClasses() throws IOException {
		List<Path> roots = List.of(
				Path.of("src/main/java/dev/voicesorcery/program"),
				Path.of("src/main/java/dev/voicesorcery/spell/runtime"));
		for (Path root : roots) {
			try (Stream<Path> files = Files.walk(root)) {
				for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
					String text = Files.readString(file);
					String name = file.getFileName().toString();
					assertFalse(text.contains("Math.random("), name);
					assertFalse(text.contains("java.util.Random"), name);
					assertFalse(text.contains("ThreadLocalRandom"), name);
					assertFalse(text.contains("RandomSource"), name);
					assertFalse(text.contains("loadChunk("), name);
					assertFalse(text.contains("getChunk("), name);
					assertFalse(text.contains("setBlockAndUpdate"), name);
					assertFalse(text.contains("setBlock("), name);
					assertFalse(text.contains("dev.voicesorcery.client"), name);
					assertFalse(text.contains("displayName()"), name);
				}
			}
		}
	}

	@Test
	void validationDecisionsUseTypedKindsAndWordsOnly() {
		String validator = read("src/main/java/dev/voicesorcery/program/validate/ProgramValidator.java");
		assertFalse(validator.contains("getPath()"));
		assertFalse(validator.contains("pageId"));
		assertFalse(validator.contains("BlueprintCodec"));
		assertTrue(validator.contains("ProgramCapabilities"));
	}

	private static String read(String path) {
		try {
			return Files.readString(Path.of(path));
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}

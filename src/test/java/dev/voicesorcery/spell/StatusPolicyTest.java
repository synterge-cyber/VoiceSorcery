package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** Static policy gates for deterministic, bounded, loaded-entity-only spell/status code. */
final class StatusPolicyTest {
	@Test
	void spellAndStatusProductionCodeUseNoRandomnessChunkLoadsOrHardcodedMobIds() throws IOException {
		Pattern randomness = Pattern.compile(
				"\\b(?:Random|ThreadLocalRandom|SecureRandom|SplittableRandom)\\b"
						+ "|Math\\.random\\s*\\(|\\bnext(?:Int|Double|Float|Long|Boolean)\\s*\\(");
		Pattern chunkLoads = Pattern.compile(
				"\\b(?:getChunk|getChunkNow|getChunkSource|getChunkFuture|getChunkForSpawning|TicketType|ChunkPos"
						+ "|setChunkForced|addRegionTicket|removeRegionTicket|forceLoad|getBlockEntity"
						+ "|getEntitiesFromAllChunks)\\b");
		Pattern mobIds = Pattern.compile(
				"(?i)(?:minecraft:(?:zombie|husk|drowned|skeleton|creeper|spider|blaze|ghast|slime|magma_cube"
						+ "|enderman|wither|ender_dragon|piglin|piglin_brute|hoglin|warden|phantom)"
						+ "|EntityType\\.(?:ZOMBIE|HUSK|DROWNED|SKELETON|CREEPER|SPIDER|BLAZE|GHAST|SLIME"
						+ "|MAGMA_CUBE|ENDERMAN|WITHER|ENDER_DRAGON|PIGLIN|PIGLIN_BRUTE|HOGLIN|WARDEN|PHANTOM)"
						+ "|instanceof\\s+(?:Zombie|Husk|Drowned|Skeleton|Creeper|Spider|Blaze|Ghast|Slime"
						+ "|MagmaCube|EnderMan|WitherBoss|EnderDragon|Piglin|PiglinBrute|Hoglin|Warden|Phantom)\\b)");
		List<Path> roots = List.of(
				Path.of("src/main/java/dev/voicesorcery/spell"),
				Path.of("src/main/java/dev/voicesorcery/balance"));
		int scanned = 0;
		for (Path root : roots) {
			assertTrue(Files.isDirectory(root), "source root should exist: " + root);
			try (Stream<Path> files = Files.walk(root)) {
				for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
					scanned++;
					String source = Files.readString(file);
					assertFalse(randomness.matcher(source).find(),
							"deterministic spell/status code must not use random APIs: " + file);
					assertFalse(chunkLoads.matcher(source).find(),
							"spell/status code must not load chunks or scan blocks: " + file);
					assertFalse(mobIds.matcher(source).find(),
							"spell/status code must not hard-code mob ids/classes: " + file);
				}
			}
		}
		assertTrue(scanned > 20, "policy scan should cover the production spell/status sources");

		// Dedicated-server entrypoints must not reference client-only classes.
		Pattern clientImports = Pattern.compile(
				"\\b(?:dev\\.voicesorcery\\.client|net\\.minecraft\\.client)\\b");
		Path mainRoot = Path.of("src/main/java/dev/voicesorcery");
		try (Stream<Path> files = Files.walk(mainRoot)) {
			for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
				String source = Files.readString(file);
				assertFalse(clientImports.matcher(source).find(),
						"dedicated-server main source must not reference client classes: " + file);
			}
		}
	}
}

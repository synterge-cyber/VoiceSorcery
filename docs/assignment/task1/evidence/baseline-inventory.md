# Baseline Inventory — Task 1 Evidence

**Commit/tag:** `d5fe5c4` / `v1.0` (`Release v1.0 - initial legacy baseline (VoiceSorcery 0.2.2)`)  
**Date captured:** 21 December 2026  
**Build JVM:** `/home/luck/.local/jdk25` (Gradle/Loom), Java release target 21 per `build.gradle`.

## 1. Clean build and test baseline

```bash
JAVA_HOME=/home/luck/.local/jdk25 ./gradlew clean test
```

Result: `BUILD SUCCESSFUL`; test XML aggregation:

| Metric | Value |
|---|---:|
| Test suites | 127 |
| Tests | 625 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

## 2. Production and test source inventory

| Area | Java files | Lines |
|---|---:|---:|
| `src/main/java` (common/server + debug) | 219 | 49,657 |
| `src/client/java` (client-only) | 110 | 35,256 |
| `src/test/java` | 128 | — |

## 3. Main package chunks

| Package `dev.voicesorcery.*` | Files | Lines |
|---|---:|---:|
| `spell` | 61 | 12,111 |
| `debug` | 13 | 11,083 |
| `program` | 43 | 5,667 |
| `network` | 30 | 3,451 |
| `progression` | 11 | 3,175 |
| `spellcraft` | 9 | 2,785 |
| `recipe` | 5 | 2,243 |
| `command` | 4 | 2,150 |
| `table` | 7 | 1,555 |
| `balance` | 5 | 1,500 |
| `config` | 1 | 960 |
| `blueprint` | 6 | 833 |
| `voice` | 4 | 808 |
| `registry` | 8 | 335 |
| `word` | 6 | 327 |
| `vfx` | 2 | 289 |
| `research` | 3 | 264 |

## 4. Client package chunks

| Package `dev.voicesorcery.client.*` | Files | Lines |
|---|---:|---:|
| `render` | 49 | 20,318 |
| `ui` | 39 | 10,585 |
| `voice` | 12 | 2,243 |
| `input` | 4 | 1,533 |
| `mixin` | 1 | 76 |

## 5. Largest production files (comprehension hot spots)

| File | Size |
|---|---:|
| `spell/runtime/CastInstanceService.java` | 93.9 KB |
| `debug/Phase3SelfTest.java` | 72.5 KB |
| `debug/Phase6SelfTest.java` | 69.9 KB |
| `debug/Phase11SelfTest.java` | 65.5 KB |
| `debug/Phase9SelfTest.java` | 56.2 KB |
| `debug/Phase5SelfTest.java` | 54.6 KB |
| `config/ServerConfig.java` | 47.2 KB |
| `debug/Phase8SelfTest.java` | 40.6 KB |
| `command/DebugCommands.java` | 39.8 KB |
| `program/validate/ProgramValidator.java` | 38.0 KB |
| `progression/ProgressionService.java` | 38.0 KB |
| `recipe/SpellRecipeCatalog.java` | 37.9 KB |
| `table/TableRequestHandler.java` | 37.5 KB |

Client hot spots include `client/render/vfx/ActiveSpellVfxManager.java` (67.0 KB), `ActiveSpellVfxClient.java` (65.1 KB), `client/ui/AdvancedForgeTab.java` (63.4 KB), `BeamGeometryBuilder.java` (61.1 KB), `SpellVoxelParticleSystem.java` (57.4 KB), and `SpellRenderPipelines.java` (54.9 KB).

## 6. Entry-point and navigation anchors verified in source

| Anchor | Location |
|---|---|
| Mod metadata entry points | `src/main/resources/fabric.mod.json` (`entrypoints.main`, `entrypoints.client`) |
| Common initializer | `src/main/java/dev/voicesorcery/VoiceSorcery.java:47` |
| Client initializer | `src/client/java/dev/voicesorcery/client/VoiceSorceryClient.java:59` |
| Payload type registry | `src/main/java/dev/voicesorcery/network/ModNetworking.java:15-44` |
| Server payload receivers | `src/main/java/dev/voicesorcery/network/ModNetworking.java:47+` |
| Client payload receivers | `src/client/java/dev/voicesorcery/client/VoiceSorceryClient.java:90-172` |
| Cast completion and persistence hook | `src/main/java/dev/voicesorcery/spell/CastService.java:454,545-561` |
| Progression sync/builders | `src/main/java/dev/voicesorcery/progression/ProgressionService.java:104,120,288` |
| Progress codec / schema guard | `src/main/java/dev/voicesorcery/progression/ProgressCodec.java:366,388-411` |
| Progress schema constant | `src/main/java/dev/voicesorcery/progression/PlayerProgress.java:26` |
| Player attachment definition | `src/main/java/dev/voicesorcery/registry/ModAttachments.java:12-17` |
| Client cast packet send | `src/client/java/dev/voicesorcery/client/input/CastInputController.java:971` |
| Client voice packet send | `src/client/java/dev/voicesorcery/client/input/CastInputController.java:1148` |

## 7. Reproducibility notes

- `git stash list` holds `spikes (pre-baseline)` (`stash@{0}`) for spike code/notes removed from the baseline branch; remaining generated audio was moved outside the repository to `/tmp/opencode/voicesorcery-spikes-remaining`. Neither is part of `v1.0`.
- Package/file metrics were produced with `find`/`wc` on the tagged tree; counts exclude non-Java resources.
- Test count was aggregated from `build/test-results/test/TEST-*.xml` after the clean run above.

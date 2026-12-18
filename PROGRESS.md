# VoiceSorcery — Progress

Source of truth for scope: [`docs/plan.md`](docs/plan.md).

## Current status

- **Phase 0 — Project foundation:** Complete (2026-12-18)
- **Next phase:** Phase 1 — Voice feasibility spike (not started)

## Phase 0 — Project foundation

### Completed

- Generated project files from the official Fabric example mod `1.21.11` branch (Loom `1.19-SNAPSHOT`, Minecraft `1.21.11`, Fabric Loader `0.20.1`, Fabric API `0.141.7+1.21.11`).
- Set project identity:
  - group `dev.voicesorcery`
  - root project / mod ID `voicesorcery`
  - version `0.1.0-SNAPSHOT`
- Configured split client source sets with two entrypoints:
  - common: `src/main/java/dev/voicesorcery/VoiceSorcery.java`
  - client: `src/client/java/dev/voicesorcery/client/VoiceSorceryClient.java`
- Added SLF4J logging under the `voicesorcery` logger name in both entrypoints; no `System.out` usage.
- Removed the template example mixins and mixin configs (no mixins needed for the foundation).
- Added JUnit 5 (`5.11.4`) with the Gradle `test` task configured for JUnit Platform and a trivial foundation test (`VoiceSorceryFoundationTest`, 2 tests).
- Added Spark `1.10.170-fabric` to the **dev server only**:
  - Uses an isolated `sparkDev` source set with `createRemapConfigurations`.
  - Its runtime classpath is attached only to the `server` run configuration; Spark is absent from the client run and from the mod jar.
  - Added `fabric-permissions-api` `0.6.1` as a dev-server-only dependency because Loom drops Spark's nested jar-in-jar metadata during remapping.
- Added `README.md` with how-to-run instructions and updated `.gitignore` for Gradle/build/run dirs, local configs, client voice profiles, and logs.
- Initialised Git locally on `main` and created the initial foundation commit.

### Gate verification

| Gate | Result | Evidence |
|---|---|---|
| `./gradlew build test` succeeds | **Pass** | `BUILD SUCCESSFUL`; `VoiceSorceryFoundationTest` 2/2 passed; `build/libs/voicesorcery-0.1.0-SNAPSHOT.jar` produced. |
| `./gradlew runClient` reaches title screen with VoiceSorcery loaded | **Pass** | Client mod list includes `voicesorcery 0.1.0-SNAPSHOT`; log shows `VoiceSorcery common initializing`, `VoiceSorcery client initializing`, resource reload, sound engine start, and atlas creation; client stayed running until the verification timeout. Spark is not present in the client mod list. |
| `./gradlew runServer` starts dedicated server with VoiceSorcery loaded, without client classes | **Pass** | Server log shows `Loading Minecraft 1.21.11 with Fabric Loader 0.20.1`, mod list includes `voicesorcery 0.1.0-SNAPSHOT` and `spark 1.10.170`, log shows `VoiceSorcery common initializing`, and server reached `Done (1.835s)!`. No `VoiceSorceryClient` / client entrypoint was loaded. |
| Trivial JUnit test runs | **Pass** | `VoiceSorceryFoundationTest > modIdIsStable() PASSED`, `namespacedIdsUseModId() PASSED`. |

### Notes and gotchas

- **JDK for Gradle:** Fabric Loom `1.19-SNAPSHOT` resolved to `1.19.7`, whose Gradle plugin requires a JDK 25 JVM. The project still compiles with `options.release = 21` and Java 21 source/target compatibility, matching the official template. Use JDK 25 as `JAVA_HOME` when running Gradle; documented in `README.md`.
- **Server EULA:** `run/eula.txt` was set to `eula=true` locally to verify `runServer`. It is ignored by Git; a fresh checkout must accept the EULA in `run/eula.txt` on first launch.
- **Client narrator warning:** The client log contains a non-fatal `libflite` narrator loading error because the host lacks that native library. The game continued to resource reload and the title screen normally.
- **Spark scope:** Spark is only for dev/test profiling and is not a mod dependency. It is loaded only by `./gradlew runServer`; `./gradlew runClient` and the built jar do not include it.
- **No gameplay content yet:** Per Phase 0 scope, no spell content, registries, config, or optional libraries were added.

### Files added/changed

- `build.gradle`, `gradle.properties`, `settings.gradle`, `gradlew`, `gradlew.bat`, `gradle/wrapper/`
- `src/main/java/dev/voicesorcery/VoiceSorcery.java`
- `src/client/java/dev/voicesorcery/client/VoiceSorceryClient.java`
- `src/main/resources/fabric.mod.json`, `src/main/resources/assets/voicesorcery/icon.png`
- `src/test/java/dev/voicesorcery/VoiceSorceryFoundationTest.java`
- `.gitignore`, `.gitattributes`, `LICENSE`, `README.md`, `PROGRESS.md`

## Phase log

| Date | Phase | Status | Summary |
|---|---|---|---|
| 2026-12-18 | 0 — Project foundation | Complete | Fabric 1.21.11 workspace builds, client and dedicated server load VoiceSorcery, JUnit test passes, Spark available on dev server only. |
| — | 1 — Voice feasibility spike | Not started | — |

# Tool Identification, Selection Criteria, and Technical Justification

## 1. Context and comprehension problem

VoiceSorcery is a brownfield Fabric mod written in Java 21 and built with Gradle/Fabric Loom. At baseline `v1.0` (`d5fe5c4`) the repository contains:

- **219** production Java files in `src/main/java` (~49,657 lines), including common and server-side code.
- **110** production Java files in `src/client/java` (~35,256 lines), isolated through Loom's `splitEnvironmentSourceSets()`.
- **128** test source files; a clean `./gradlew test` run passes **625 tests across 127 suites**.
- **17** top-level common packages (`spell`, `program`, `progression`, `network`, `table`, `recipe`, `balance`, `blueprint`, `config`, `voice`, `spellcraft`, `vfx`, `debug`, `command`, `registry`, `research`, `word`) and **5** client packages (`ui`, `render`, `input`, `voice`, `mixin`).

The maintainer must reconstruct execution behaviour, data flow, persistence, and architecture from source. The main comprehension obstacles are:

1. **Two source sets and a hard client/server boundary.** Common and server logic live in `src/main/java`; client-only screens, input, rendering, and voice capture live in `src/client/java`. A wrong dependency across the boundary is an architecture violation.
2. **Framework-mediated control flow.** Fabric entry points (`VoiceSorcery.onInitialize` at `src/main/java/dev/voicesorcery/VoiceSorcery.java:47`, `VoiceSorceryClient.onInitializeClient` at `src/client/java/dev/voicesorcery/client/VoiceSorceryClient.java:59`), payload registration (`ModNetworking.java:15,47`), and event registrations hide call relationships from plain text search.
3. **Mixed abstraction levels.** A small data model (`word`, `blueprint`, `balance`) coexists with a graph compiler/validator (`program`), a runtime scheduler (`spell/runtime`), persistence codecs (`progression/ProgressCodec.java`), and large rendering/VFX classes.
4. **External dependency noise.** Minecraft, Fabric API, GeckoLib, and generated Loom sources must be filtered out so the maintainer reasons about `dev.voicesorcery`, not the framework.

A dedicated Program Understanding Tool must make these relationships visible, support top-down entry-point exploration and bottom-up package chunking, and allow slicing from a maintenance concern to the source lines that participate in it.

## 2. Elected lead and tool

| Item | Decision |
|---|---|
| Lead analyst | Student (individual-mode approval recorded; non-owner requirement waived by lecturer) |
| Primary tool | **IntelliJ IDEA Ultimate** — Java/Gradle structural analysis suite |
| Access basis | Free JetBrains student licence; Community edition can be used as a reduced fallback for navigation, but Ultimate is selected for Dependency Matrix and UML/component diagram export |
| Supporting export utilities | `jdeps` and PlantUML/Mermaid are used only to export reproducible diagram/DSM artifacts; interactive understanding and verification are performed in the IDE |

IntelliJ IDEA Ultimate is a single integrated environment. It imports the Gradle/Fabric project with both source sets attached, resolves Minecraft/Fabric APIs, indexes symbols, and exposes the structural views used in `cognitive-rationale.md`.

## 3. Technical justification

### 3.1 Native Gradle and split-source-set modelling

VoiceSorcery's `build.gradle` enables `splitEnvironmentSourceSets()` and declares `src/main` plus `src/client` as the mod's source sets. IntelliJ imports this model directly: `main` and `client` appear as distinct source roots with their own dependencies and classpaths. This is the single most important requirement because the client initializer, UI, and VFX code must not be loaded by the dedicated server. Manual directory browsing or text search cannot show whether a reference respects that boundary.

### 3.2 Entry-point-oriented navigation

The tool's **Project view**, **Structure tool window**, **Navigate → Symbol**, **Go to Declaration**, **Call Hierarchy**, and **Type Hierarchy** let the maintainer begin at beacons confirmed in source:

- `VoiceSorcery.onInitialize` wires `ModRegistration`, `CastService`, `VoiceRecognitionService`, `SpellArchitectService`, networking, table handling, and self-tests (`VoiceSorcery.java:47-76`).
- `VoiceSorceryClient.onInitializeClient` wires keybinds, `CastInputController`, HUD/rendering, and S2C receivers (`VoiceSorceryClient.java:59-172`).
- `ModNetworking.registerPayloadTypes` lists every C2S/S2C payload on one screen (`ModNetworking.java:15-44`).

From any one beacon, Call Hierarchy answers "who reaches this method?" and Find Usages answers "what breaks if I change this field or constructor?".

### 3.3 Architectural views that source text does not expose

- **Dependency Matrix** (`Analyze → Analyze Dependencies` / right-click package → diagrams): shows package/file coupling, cycles, and layer violations. This directly supports Task 2 Deliverable (b) and Task 3 impact analysis.
- **UML class/component diagrams** (`Diagrams → Show Diagram`): produce class, package, and component views for Task 2 Deliverable (a), with relationships resolved by the IDE rather than hand-guessed.
- **Structural Search/Replace**: finds recurring patterns such as every `registerGlobalReceiver` call, every `PageView(...)` construction, or every use of `PlayerProgress.CURRENT_SCHEMA_VERSION` (`PlayerProgress.java:26`), which is essential for impact analysis.
- **Local history/refactoring safety**: Rename, Extract Method, and Safe Delete work with the full Gradle model, reducing maintenance risk when applying the Task 3 change request.

### 3.4 Fit to VoiceSorcery's understanding goals

| Understanding goal | IntelliJ feature | VoiceSorcery anchor |
|---|---|---|
| Find system entry points | Gradle mod metadata + Navigate to Symbol | `fabric.mod.json` entrypoints → `VoiceSorcery`, `VoiceSorceryClient` |
| Map network protocol | Find Usages on `CustomPacketPayload`, Structure view of `network` records | `ModNetworking.java:15-44`, `CastBeginC2S`, `ProgressSyncS2C`, `TableSyncS2C` |
| Trace a cast | Call Hierarchy + Debugger/Step | `CastInputController.java:971` → `CastBeginC2S` → `CastService.complete` (`CastService.java:454`) |
| Understand persistence | Type Hierarchy + Find Usages on `ProgressCodec.CODEC` | `ModAttachments.PLAYER_PROGRESS` → `ProgressCodec.java:366` → `PlayerProgress` |
| Partition client/server | Source-set views + Dependencies analysis | `src/main/java` vs `src/client/java` |
| Control hotspot size | Structure view, File Structure popup, scopes | `CastInstanceService.java` (~94 KB), `ActiveSpellVfxManager.java` (~67 KB) |

### 3.5 Constraints and mitigations

| Risk | Mitigation |
|---|---|
| Minecraft/Fabric/GeckoLib sources dominate symbol search | Use project scopes restricted to `src/main/java/dev/voicesorcery` and `src/client/java/dev/voicesorcery`; exclude `build/`, `run/`, `spikes/` |
| Fabric Loom needs JDK 25 for the Gradle JVM while code targets Java 21 | Configure Gradle JVM = JDK 25 and project SDK/release = 21; documented in `README.md` and `build.gradle` |
| Debug self-tests are large (`debug` package ~11k lines) | Treat `debug` as a verification subsystem; exclude it from first-pass call graphs and inspect only when running selftests |
| IDE diagrams may include framework types if scope is unrestricted | Create diagrams from `dev.voicesorcery` packages or scoped classes only; save source-controlled PlantUML/Mermaid exports for reproducibility |
| Commercial licence if student licence unavailable | Ultimate is free with verified student status; Community remains usable for navigation while PlantUML exports can supplement diagrams |

## 4. Alternatives considered

| Tool | Strengths | Why not selected as the primary tool |
|---|---|---|
| **Understand (SciTools)** | Strong reverse-engineering suite; call graphs, dependency matrices, metrics, architecture diagrams; excellent for large C/C++/Java audits | Commercial licence; less integrated with a live Gradle/Fabric workflow and refactoring; heavier import overhead for a short course iteration |
| **SonarQube Community Build** | Good quality gates, code smells, complexity/duplication metrics, project dependency views | Oriented to quality/continuous inspection rather than interactive comprehension and refactoring; UML/component diagram and call-path exploration are weaker; requires running a server and scanner |
| **SourceNavigator** | Established source browsing, cross-reference, call-tree views | Dated toolchain; weaker/no modern Gradle, Java 21, record/sealed-type, and Fabric source-set support; extra configuration burden |
| **JavaParser (AST library)** | Precise programmable AST, easy to script bespoke DSM/call extraction | Not an out-of-the-box comprehension environment; the maintainer must build and validate analysis code before understanding the system, delaying mental-model formation |
| **Android Studio** | Excellent Android/Kotlin structural tools | Irrelevant platform (VoiceSorcery is a Minecraft Fabric Java mod, not Android); adds Android SDK/plugin overhead for no benefit |
| **Plain `grep`/editor** | Zero setup | No type resolution, call graph, dependency matrix, or safe navigation; cannot distinguish overrides, records, codec lambdas, or source-set boundaries reliably |

## 5. Selection decision

**IntelliJ IDEA Ultimate** is selected because the dominant comprehension tasks in VoiceSorcery are *symbol navigation across framework registration points*, *source-set boundary verification*, *call/data-flow slicing*, and *dependency/impact analysis*. No alternative matches that combination with the same low integration cost on a Gradle/Fabric Java 21 project. The tool directly supports every Task 1 cognitive strategy and supplies the artifacts required for Task 2 and Task 3.

## 6. Reproducible setup procedure

1. Install IntelliJ IDEA Ultimate and apply the verified student licence.
2. Open the repository root `VoiceSorcery` (not a subfolder) so Gradle import detects `build.gradle` and `settings.gradle`.
3. Set **Gradle JVM** to JDK 25 (e.g. `/home/luck/.local/jdk25`) and **Project SDK** to Java 21, matching `build.gradle` (`options.release = 21`) and `README.md`.
4. Wait for Gradle/Fabric Loom sync to finish. Confirm `src/main/java`, `src/client/java`, and `src/test/java` are attached as source roots and `build/`, `run/`, and `.gradle/` are excluded.
5. Create scopes `VoiceSorcery-main` (`src/main/java/dev/voicesorcery`) and `VoiceSorcery-client` (`src/client/java/dev/voicesorcery`).
6. Verify navigation: open `VoiceSorcery.java`, invoke Call Hierarchy on `onInitialize`, open `ModNetworking.registerPayloadTypes`, and inspect `CastService.complete` usages.
7. Record screenshots and exported diagrams under `docs/assignment/evidence/` for the report appendix.

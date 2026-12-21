# Cognitive Rationale: How the Tool Supports Mental-Model Construction

An inheriting maintainer must build a usable mental model of VoiceSorcery before changing it. The chosen IntelliJ IDEA structural analysis suite supports four complementary cognitive strategies: **Brooks' top-down beacons**, **Shneiderman's bottom-up chunking**, **program slicing**, and **call-graph visualisation**. Each strategy is anchored below to concrete files and line references at baseline `v1.0` (`d5fe5c4`).

## 1. Brooks' top-down beacons

Beacons are salient cues that let an expert or newcomer orient quickly in a large system. VoiceSorcery exposes several reliable beacons:

| Beacon | Location | What it reveals |
|---|---|---|
| Mod entry points | `src/main/resources/fabric.mod.json` (`entrypoints.main` / `entrypoints.client`) | The two top-level entry classes: `dev.voicesorcery.VoiceSorcery` and `dev.voicesorcery.client.VoiceSorceryClient` |
| Common initializer | `VoiceSorcery.java:47-76` (`onInitialize`) | Registration order: registries, config, cast service, voice service, spell architect, networking, table handler, self-tests, debug commands |
| Client initializer | `VoiceSorceryClient.java:59-172` (`onInitializeClient`) | Keybinds, input controller, client config, VFX/rendering, HUD, S2C receiver registration |
| Network hub | `ModNetworking.java:15-44` (payload types) and `:47+` (server receivers) | Complete client↔server protocol surface in one place |
| Domain vocabulary | `word/WordRegistry`, `blueprint/Blueprint`, `program/SpellProgram` | Distinguishes legacy schema-1 blueprints from schema-2 graph programs |
| Persistence anchor | `registry/ModAttachments.java:12` (`PLAYER_PROGRESS`) and `progression/ProgressCodec.java:366` (`CODEC`) | Where player progression is versioned and serialized |
| Configuration anchor | `config/ServerConfig.java` (schema at line 37) | Server-authoritative defaults, caps, balance, voice, and LLM settings |

**Tool support:** Project view, Go to Symbol, Navigate to File, and Structure view let the maintainer jump to these beacons without reading unrelated code. **Top-down strategy:** start at the two initializers and the payload registry, then descend into only the services that the current question needs. This builds a skeleton before details, avoiding premature immersion in the ~94 KB `CastInstanceService` or VFX renderers.

**Caution addressed by the tool:** Beacons can mislead when names suggested by one layer hide another. For example, the Arcane Table UI receives `TableSyncS2C` (`TableSyncS2C.java:21`), while progression also has `GrimoireSyncS2C` and `ProgressSyncS2C`. Find Usages on each record confirms which client state actually consumes it; the maintainer does not assume from the name.

## 2. Shneiderman's bottom-up chunking

Shneiderman's program-comprehension work shows that maintainers form higher-level chunks from smaller semantic units. IntelliJ encourages controlled chunking by making package structure, class outlines, and method signatures explicit at adjustable granularity.

### 2.1 First-level chunks: source sets and packages

| Chunk | Size at baseline | Role in the system |
|---|---:|---|
| `src/main/java/dev/voicesorcery/word`, `registry`, `research` | 17 files, 926 lines | Stable vocabulary and Minecraft registration |
| `blueprint`, `balance`, `config` | 12 files, 3,293 lines | Legacy blueprint model, cost/power model, server config |
| `progression` | 11 files, 3,175 lines | Player state, grimoire/codex model, trials, persistence |
| `network` | 30 files, 3,451 lines | C2S/S2C payload records and stream codecs |
| `program` + `spell` | 104 files, 17,778 lines | Schema-2 validation, compilation, cost preview, cast runtime, effects/forms/modifiers |
| `table`, `recipe`, `spellcraft` | 21 files, 6,583 lines | Arcane Table request handling, guided recipe catalog, host-local LLM authoring |
| `voice`, `vfx`, `command`, `debug` | 23 files, 14,330 lines | Host speech client, server-side visual events, commands, dedicated-server selftests |
| `src/client/java/.../client/ui` | 39 files, 10,585 lines | Table screens, tabs, radial menu, settings, layout/filter widgets |
| `src/client/java/.../client/render` | 49 files, 20,318 lines | HUD, projectiles, bloom, voxel/GeckoLib/particle VFX |
| `src/client/java/.../client/input`, `voice`, `mixin` | 17 files, ~3,852 lines | Keybinds/input state machine, microphone capture, render mixins |

**Tool support:** Project view collapses/expands packages; the **Structure** tool window summarises members of a selected class; the **File Structure** popup filters methods within a large class. **Bottom-up strategy:** read small foundational chunks first (`word`, `blueprint`, `progression`), then integrate them into larger chunks (`network`, `spell`, `table`) instead of starting with the largest files.

### 2.2 Second-level chunks: classes and responsibilities

Within a chunk, the maintainer forms class-role chunks, for example in the cast slice:

- **Input/orchestration:** `CastInputController` (client) sends `CastBeginC2S` at `CastInputController.java:971` and `VoiceAudioC2S` at `:1148`.
- **Protocol:** `CastBeginC2S` (`network/CastBeginC2S.java:14`) is a record implementing `CustomPacketPayload`; `ModNetworking` binds it to a receiver.
- **Domain service:** `CastService` owns sessions, validation, charging, completion (`CastService.java:454-561`), and ticking.
- **Compiled/graph execution:** `SpellCompiler` (`program/compile/SpellCompiler.java:40`), `CastInstanceService` (`spell/runtime/CastInstanceService.java:88`), `ProgramScheduler` (`spell/runtime/ProgramScheduler.java:18`).
- **Persistence/sync:** `ProgressionService.sync` (`ProgressionService.java:104`) builds `ProgressSyncS2C` and `GrimoireSyncS2C`; `ProgressCodec` serialises `PlayerProgress`.

### 2.3 Chunking discipline for the hot spots

Two files are much larger than their neighbours (`spell/runtime/CastInstanceService.java` ~94 KB; `client/render/vfx/ActiveSpellVfxManager.java` ~67 KB). The tool mitigates overload by:

1. Using **Structure view** to list methods before reading bodies.
2. Using **Call Hierarchy** to identify the few methods actually reached from the current slice.
3. Using **bookmarks** and named **scopes** to keep a working set limited to the relevant source sets/packages.

This turns an intimidating class into a set of named responsibilities rather than a linear wall of code.

## 3. Program slicing

Program slicing extracts the statements and declarations relevant to a chosen variable, event, or maintenance concern. IntelliJ supports slicing interactively through Find Usages, Call Hierarchy, data-flow-aware navigation, and Structural Search; the user follows a semantic slice across files.

### 3.1 Slice A — from cast input to persisted progression and client UI

This is the primary onboarding slice because it crosses client, protocol, server domain, persistence, and sync:

1. **Client input:** `CastInputController.java:971` constructs `CastBeginC2S(pageId, source, mode)`.
2. **Transport registration:** `ModNetworking.java:15-44` registers payload types; `:49+` registers server receivers.
3. **Server completion:** `CastService.complete(...)` (`CastService.java:454`) validates, spends Aether, sets cooldown, records cast activity (`:545-546`), syncs progression (`:560`), and records trial progress (`:561`).
4. **Persistence fields:** `PlayerProgress` (`PlayerProgress.java:26`, `CURRENT_SCHEMA_VERSION = 1`) holds schema state; `ProgressCodec` (`ProgressCodec.java:366,388-411`) encodes/decodes NBT and fails closed for unknown future schemas.
5. **Attachment wiring:** `ModAttachments.PLAYER_PROGRESS` (`ModAttachments.java:12-17`) binds the persistent Fabric attachment with `ProgressCodec.CODEC` and `copyOnDeath()`.
6. **Server-to-client sync:** `ProgressionService.sync` (`ProgressionService.java:104-115`) sends `ProgressSyncS2C` and `GrimoireSyncS2C`; builders at `:120` and `:288` assemble them.
7. **Client receivers and UI:** `VoiceSorceryClient.java:90-172` dispatches payloads to `ProgressClientState`, HUD, and `ArcaneTableScreen`/`GrimoireTab` (`TableSyncS2C` received at `:114`).

Following this slice gives the maintainer the project's central execution and data-flow backbone in one pass.

### 3.2 Slice B — Arcane Table forge/inscribe

1. `TableRequestHandler.handleForgeDraft` (`TableRequestHandler.java:120`) produces a preview.
2. `handleForgeConfirm` (`:293`) commits a simple forge; `handleAdvancedForgeDraft` (`:316`) and `handleAdvancedForgeConfirm` (`:370`) handle schema-2 graph pages.
3. `ProgressionService.inscribeProgram` (`ProgressionService.java:449`) validates canonical document/signature, ownership, budgets, tier, and materials before inscribing.
4. `TableSyncS2C` (record at `TableSyncS2C.java:21`) carries pages/codex/research/upgrade back to `ArcaneTableScreen` (`VoiceSorceryClient.java:114-122`).

This slice shows where server authority is enforced and why UI previews cannot be trusted as validation.

### 3.3 Slice C — voice casting

`CastInputController` captures PCM and sends `VoiceAudioC2S` (`CastInputController.java:1148`); `VoiceRecognitionService` (`voice/VoiceRecognitionService.java:50`) calls the host whisper.cpp-compatible endpoint; the server returns `VoiceResultS2C`/`VoiceStateS2C` handled in `VoiceSorceryClient.java:145-165`; the client then issues `CastBeginC2S` with voice source. This slice reveals optional external dependency boundaries and the no-crash fallback to keyboard mode.

## 4. Call-graph visualisation

IntelliJ's **Call Hierarchy** and **Dependency Matrix/UML diagrams** make fan-in, fan-out, and layering visible.

| Hub / concern | Why it matters | Tool operation |
|---|---|---|
| `VoiceSorcery.onInitialize` | Shows all registered subsystems and startup order | Call Hierarchy / navigate callees |
| `ModNetworking` | Every cross-boundary message passes through payload registration/receivers | Find Usages of payload records; package diagram |
| `CastService` | Central coordinator of casting; high fan-in from networking and ticking | Call Hierarchy on `complete`, `tick`, `registerEvents` |
| `ProgressionService` | Single authority for player progression mutations and sync | Find Usages of `ProgressionService` methods; dependency view with `network`, `table`, `spell` |
| `TableRequestHandler` | Orchestrates all Arcane Table actions | Type/Structure view; call paths into `ProgressionService` and validators |
| `ProgressCodec` / `ModAttachments` | Persistence boundary; changing schema affects old saves | Find Usages of `CURRENT_SCHEMA_VERSION`, `CODEC`, `PlayerProgress` fields |
| `src/client` vs `src/main` | Architectural isolation | Dependency analysis between source sets/packages |

**Resulting mental model:** an event-driven Fabric mod with two entry points, a thin record-based network protocol, server-authoritative services behind packet handlers, versioned NBT attachments for persistence, a dual schema-1/schema-2 spell representation compiled into bounded runtime tasks, and an isolated client presentation/VFX subsystem. The maintainer can now navigate from any feature beacon to its execution slice and anticipate ripple effects before editing.

## 5. Summary table

| Cognitive strategy | IntelliJ features | VoiceSorcery application |
|---|---|---|
| Brooks top-down beacons | Project view, Go to Symbol, Structure | `fabric.mod.json` → initializers → `ModNetworking` → services; package naming as semantic cues |
| Shneiderman bottom-up chunking | Project/Structure views, scopes, file structure popup | Small foundation packages first (`word`, `blueprint`, `progression`), then `network`/`spell`/`table`; chunk large classes by methods |
| Program slicing | Find Usages, Call Hierarchy, data-flow-aware navigation, Structural Search | Cast slice from `CastInputController:971` through `CastService.complete:454` to `ProgressCodec.CODEC` and `VoiceSorceryClient:100-122` |
| Call-graph visualisation | Call Hierarchy, Dependency Matrix, UML diagrams | Hubs `CastService`, `ProgressionService`, `TableRequestHandler`, `ModNetworking`; client/server boundary verification |

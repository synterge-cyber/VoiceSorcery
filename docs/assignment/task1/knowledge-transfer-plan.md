# Structured Knowledge Dissemination Plan

## 1. Purpose and mode of delivery

The assignment's default mode is knowledge transfer from the non-owner lead to the other two group members. For this submission the lecturer approved **individual work on the student's own project**. The plan therefore implements the same rigour as a **structured self-onboarding and future-maintainer handover protocol**:

- The baseline source and tool output are the primary evidence; existing high-level documentation (`README.md`, `PROGRESS.md`) is consulted only after the tool-driven reconstruction, to avoid copying pre-existing explanations.
- Every session has objectives, tool operations, a concrete trace exercise, acceptance questions, and stored artifacts.
- Knowledge "dissemination" is evidenced through session logs, trace worksheets, glossary entries, and checkpoints, mirroring how a lead would hand the model to teammates.

If the report is later expanded back to a three-person team, the same schedule maps directly to: Member 2 (lead) facilitates, Member 1 (custodian) confirms build/baseline, Member 3 (SCM lead) focuses on Session 4/network-protocol/branch impacts.

## 2. Learning outcomes

By the end of the plan the maintainer can:

1. Explain VoiceSorcery's two entry points, source-set split, and registration flow.
2. Trace a cast from client input through packet handling, `CastService`, persistence, and sync to the client UI/HUD.
3. Distinguish schema-1 `Blueprint` documents from schema-2 `SpellProgram` graphs and the `SpellDocumentCodec` dispatch.
4. Explain how player progression is stored, versioned, migrated/defaulted, and protected against future schemas.
5. Locate Arcane Table forge/inscribe/upgrade flows and identify server-authoritative validation points.
6. Read the client UI/VFX/voice subsystems without crossing the client/server boundary.
7. Use the tool to locate all affected files for a proposed change and estimate ripple effects.

## 3. Session plan

### Session 0 — Baseline and tool setup (45 minutes)

| Aspect | Detail |
|---|---|
| Objectives | Establish reproducible baseline; configure IDE; define scopes |
| Preparation | Checkout tag `v1.0` (`d5fe5c4`); confirm working tree clean |
| Tool operations | Install/open IntelliJ IDEA Ultimate; set Gradle JVM to JDK 25 (`/home/luck/.local/jdk25`), project SDK 21; run Gradle sync; create scopes `VoiceSorcery-main` and `VoiceSorcery-client`; exclude `build/`, `run/`, `spikes/` |
| Verification | Run `./gradlew test` from terminal; confirm 625 tests / 127 suites pass; navigate `fabric.mod.json` → `VoiceSorcery` |
| Artifact | `evidence/session-0-baseline.md` + screenshot of imported source roots |

### Session 1 — System map via top-down beacons (75 minutes)

| Aspect | Detail |
|---|---|
| Objectives | Build the architectural skeleton before reading implementation details |
| Tool operations | Navigate from `fabric.mod.json` entrypoints to `VoiceSorcery.onInitialize` (`VoiceSorcery.java:47-76`) and `VoiceSorceryClient.onInitializeClient` (`VoiceSorceryClient.java:59-172`); open `ModNetworking.registerPayloadTypes` (`ModNetworking.java:15-44`); inspect package list in Project view |
| Guided reading | Identify each subsystem named in `onInitialize` and where it lives; record client-only packages and prove they are not referenced from `src/main/java` |
| Trace exercise | Draw a one-page container diagram: client input/UI/render/voice → network payloads → common/server services (`CastService`, `ProgressionService`, `TableRequestHandler`, `VoiceRecognitionService`, `SpellArchitectService`) → persistence attachment/config |
| Checkpoint questions | (1) What are the two mod entry points? (2) Where are all packet types registered? (3) Which service owns server-authoritative casting? (4) Why is `src/client/java` a separate source set? |
| Artifact | `evidence/session-1-system-map.md` containing answers and diagram link |

### Session 2 — Execution slice: casting, progression, and sync (90 minutes)

| Aspect | Detail |
|---|---|
| Objectives | Reconstruct the central runtime path end-to-end |
| Tool operations | Call Hierarchy on `CastService.complete` (`CastService.java:454`); Find Usages on `CastBeginC2S`, `ProgressSyncS2C`, `GrimoireSyncS2C`, `TableSyncS2C`; inspect `CastService.java:545-561`; navigate `ProgressionService.sync` (`ProgressionService.java:104-115`) and builders (`:120`, `:288`); inspect client receivers (`VoiceSorceryClient.java:90-172`) |
| Guided reading | Distinguish `CastService` (session validation/cost/cooldown), `SpellCompiler` (`program/compile/SpellCompiler.java:40`), and `CastInstanceService`/`ProgramScheduler` (`spell/runtime`) responsibilities; note `TableSyncS2C` vs `GrimoireSyncS2C` vs `ProgressSyncS2C` consumers |
| Trace exercise | Annotate the cast slice with `file:line` at every hop from `CastInputController.java:971` to `CastService.complete` to `ProgressionService.sync` to `VoiceSorceryClient.java:100-122`; list every side effect at completion |
| Checkpoint questions | (1) Where is Aether spent and cooldown set? (2) Why does completion call both `ProgressionService.sync` and `TrialService.recordCastCompleted`? (3) Which payload updates the Arcane Table screen? (4) Which class executes compiled schema-2 programs? |
| Artifact | `evidence/session-2-cast-slice.md` with sequence diagram and answers |

### Session 3 — Persistence, schema evolution, and table forge (90 minutes)

| Aspect | Detail |
|---|---|
| Objectives | Understand durable state and server-authoritative authoring flows |
| Tool operations | Find Usages on `PlayerProgress.CURRENT_SCHEMA_VERSION` (`PlayerProgress.java:26`), `ProgressCodec.CODEC` (`ProgressCodec.java:366`), `ModAttachments.PLAYER_PROGRESS` (`ModAttachments.java:12`); inspect codec decode (`ProgressCodec.java:388-411`) and migration branch (`:345`); navigate `TableRequestHandler` handlers (`:120`, `:293`, `:316`, `:370`, `:393`, `:444`, `:468`) and `ProgressionService.inscribeProgram` (`:449`) |
| Guided reading | Explain schema-1 `Blueprint` vs schema-2 `SpellProgram`; how `SpellDocumentCodec` dispatches; how old saves default missing fields; why future schema > current fails closed and keeps raw NBT; server-authority checks before inscribing a graph page |
| Trace exercise | Write a schema-evolution note: "If a field is added to `PlayerProgress`, which files must change?" List `PlayerProgress`, `ProgressCodec`, `ProgressionService` sync builders, both `PageView` packet records/codecs, client UI, tests, and docs |
| Checkpoint questions | (1) Where is `PlayerProgress` attached to a player and persisted? (2) What happens when a save has `schema_version = 99`? (3) Which classes validate a schema-2 graph page before inscribing? (4) What is the difference between Codex and Grimoire page state? |
| Artifact | `evidence/session-3-persistence.md` with schema/class notes and answers |

### Session 4 — Client subsystems, verification, and maintenance seams (75 minutes)

| Aspect | Detail |
|---|---|
| Objectives | Navigate the client-side feature surface and quality gates safely |
| Tool operations | Structure view of `ArcaneTableScreen`, `TableTab` implementations (`ForgeTab`, `AdvancedForgeTab`, `GrimoireTab`, `CodexTab`, `ResearchTab`, `UpgradeTab`, `GuideTab`); locate `CastInputController` packet sends (`:971`, `:1148`); inspect `VoiceSorceryClient` render/HUD registrations (`:73-86`); locate test suites under `src/test/java` and selftests under `debug/`; run targeted JUnit tests (`./gradlew test --tests ...`) |
| Guided reading | Separate pure client presentation/VFX from server-authoritative gameplay; understand `vfxDetail`/config gating; know that JUnit covers codecs/domain/UI layout while `Phase*SelfTest`/scripts exercise dedicated-server behaviours |
| Trace exercise | Slice the voice path: `CastInputController` capture → `VoiceAudioC2S` → `VoiceRecognitionService` → `VoiceResultS2C`/`VoiceStateS2C` → client receiver → fallback to keyboard; list external host service endpoints |
| Checkpoint questions | (1) Which packages are client-only? (2) Where does the mod call the whisper.cpp-compatible endpoint? (3) Which test task runs without launching Minecraft? (4) Where are debug selftests registered? |
| Artifact | `evidence/session-4-client-verification.md` with answers and command output |

### Session 5 — Consolidation and handover check (45 minutes)

| Aspect | Detail |
|---|---|
| Objectives | Validate the whole mental model and identify residual gaps |
| Activities | Re-answer all checkpoint questions without notes; compare recovered model against `README.md`/`PROGRESS.md`; record discrepancies and why; update `glossary.md`; log open questions for Task 2/3 |
| Acceptance | ≥ 90% checkpoint accuracy; every claim linked to source `file:line`; unresolved questions listed with owner/next action |
| Artifact | `evidence/session-5-consolidation.md` and updated glossary |

Total effort: ~7 hours of structured onboarding (45 + 75 + 90 + 90 + 75 + 45 minutes), split across short sessions with artifacts after each.

## 4. Knowledge artifacts and channels

| Artifact | Location | Purpose |
|---|---|---|
| Tool evaluation | `docs/assignment/task1/tool-evaluation.md` | Why IntelliJ Ultimate and how to set it up |
| Cognitive rationale | `docs/assignment/task1/cognitive-rationale.md` | How tool features map to comprehension strategies |
| Shared glossary | `docs/assignment/task1/glossary.md` | Common vocabulary for domain and architecture terms |
| Session logs | `docs/assignment/task1/evidence/session-*.md` | Evidence of preparation, exercises, checkpoint answers, gaps |
| Recovered model diagrams | `docs/assignment/task2/` | Reverse-engineered diagrams, DSM, and functional specification (Task 2 deliverables) |
| Source of truth | Baseline tag `v1.0` (`d5fe5c4`) | Every reference must resolve at the tagged commit |

## 5. Risk controls and feedback loop

| Risk | Control |
|---|---|
| Relying on existing `README.md`/`PROGRESS.md` instead of recovering from code | Tool-first rule: README/PROGRESS consulted only in Session 5 for discrepancy checking |
| Getting lost in large files (`CastInstanceService`, VFX managers) | Use Structure view + Call Hierarchy; timebox first pass to the session's slice |
| Confusion between similarly named sync payloads | Always run Find Usages and record the actual client consumer |
| Assuming client code is safe on dedicated server | Verify source-set boundary with dependency analysis each session |
| Knowledge gaps hidden by familiarity | Checkpoint questions and retrieval practice without notes; log unanswered items explicitly |
| Time overrun near deadline | Sessions 0–3 are mandatory core; Sessions 4–5 can be compressed but not skipped |

## 6. Evidence checklist

- [ ] Session 0 log + source-root screenshot
- [ ] Session 1 system-map diagram + checkpoint answers
- [ ] Session 2 cast-slice sequence diagram + file:line index
- [ ] Session 3 persistence/schema notes + impact file list
- [ ] Session 4 client/verification notes + test command output
- [ ] Session 5 consolidation log + discrepancy list
- [ ] Glossary entries added for every new domain term encountered
- [ ] All claims cite baseline commit `d5fe5c4` and source `file:line`

Logs are filled in as the sessions are executed; the template is in `evidence/session-log-template.md`.

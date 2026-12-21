# VoiceSorcery Maintainer Glossary

Scope: domain and architecture terms used in Task 1–4 documentation. Source references use baseline tag `v1.0` (`d5fe5c4`).

| Term | Meaning in VoiceSorcery | Primary source anchor |
|---|---|---|
| **Aether** | Server-authoritative player resource spent when a cast completes; regenerates after a no-cast delay | `PlayerProgress`, `CastService.complete` (`CastService.java:454-561`), `config/ServerConfig` |
| **Word** | A spell component in three categories: Form, Effect, Modifier | `word/WordRegistry`, `word/FormWord`, `word/EffectWord`, `word/ModifierWord` |
| **Form** | Delivery shape of a spell, e.g. Flick, Ward, Blink, Beam, Cone, Aura, Zone, Sigil, Skyfall | `word/FormWord`, `spell/forms` |
| **Effect** | Behaviour applied by a spell, e.g. Ember, Gale, Rime, Shock, Rend, Quake, Vortex | `word/EffectWord`, `spell/effects` |
| **Modifier** | Optional rule modifying delivery, e.g. Chain, Pierce, Detonate, Split | `word/ModifierWord`, `spell/modifiers` |
| **Mutation** | Rank-1 evolution choice attached to a page affecting its effective blueprint/graph | `progression/MutationRegistry`, `progression/MutationService`, `GrimoirePage` |
| **Blueprint (schema 1)** | Legacy canonical spell description produced by the simple Forge | `blueprint/Blueprint`, `blueprint/BlueprintCodec`, `blueprint/BlueprintValidator` |
| **SpellProgram (schema 2)** | Typed graph document for composable spellcraft (emitters, effects, shapes, timing, triggers, costs) | `program/SpellProgram`, `program/SpellProgramCodec`, `program/validate/ProgramValidator` |
| **SpellDocument** | Common supertype/dispatch layer covering schema-1 `Blueprint` and schema-2 `SpellProgram` | `blueprint/SpellDocumentCodec`, `program/SpellDocument` |
| **Codex entry** | Persistent learned blueprint/graph record keyed by spell signature; allows re-inscription | `progression/CodexEntry`, `ProgressionService` |
| **Grimoire page** | Player-owned spell page with display name, ranking, trials, mutation, forge biome, and source/effective documents | `progression/GrimoirePage` |
| **Inscription / inscribe** | Server-validated act of creating or re-inscribing a spell page at the Arcane Table | `ProgressionService.inscribeProgram` (`ProgressionService.java:449`) |
| **Trial** | Deterministic page-specific objective that grants inscription count/progression when completed | `progression/TrialDefinition`, `progression/TrialService` |
| **Proficiency / budget** | Derived complexity and power budgets computed from research/pages/tier, gating schema-2 page inscription and casting | `progression/ProficiencyProfile`, `progression/ProficiencyService` |
| **Attunement** | Ordered list of pages active for the held wand tier's cap | `PlayerProgress.attunedOrder`, `ProgressionService.attunePage` |
| **Spoken alias** | Optional normalized spoken name mapped to a page for voice matching | `PlayerProgress.spokenAliases`, `voice/SpokenNames` |
| **Shout cast mode** | Explicit cast mode costing more Aether/cooldown and widening geometry within caps; not a flat damage multiplier | `spell/CastMode`, `program/compile/ShoutRules` |
| **Guided forge** | Recipe-based Advanced Forge mode using `SpellRecipeCatalog` knobs and typed selections | `recipe/SpellRecipeCatalog`, `client/ui/GuidedForgeState`, `AdvancedForgeTab` |
| **Expert forge** | Graph editor mode on schema-2 drafts, including share-code import/export | `client/ui/AdvancedForgeDraft`, `AdvancedForgeTab`, `program/SpellShareCode` |
| **Share code** | `VS2-`-prefixed base64url encoding of a canonical schema-2 graph document | `program/SpellShareCode` |
| **Arcane Table** | Block/UI hub for attunement, forging, research, grimoire, codex, upgrades, and advanced authoring | `registry/ModBlocks`, `client/ui/ArcaneTableScreen`, `table/TableRequestHandler` |
| **C2S / S2C payload** | Fabric custom packet record sent client→server or server→client; registered in `ModNetworking` | `network/*C2S.java`, `network/*S2C.java`, `network/ModNetworking.java` |
| **Fabric attachment** | Persistent data object attached to an entity/player; `PLAYER_PROGRESS` stores `PlayerProgress` NBT | `registry/ModAttachments.java:12-17` |
| **ProgressCodec** | Versioned Mojang Codec for `PlayerProgress`; defaults missing fields, migrates older schemas, fails closed on unknown future schema | `progression/ProgressCodec.java:366-420` |
| **Schema version** | Integer version of persisted server config/progress/documents; `PlayerProgress.CURRENT_SCHEMA_VERSION = 1` at v1.0 | `PlayerProgress.java:26`, `ServerConfig.java:37` |
| **Host voice service** | Optional local whisper.cpp-compatible HTTP service (default `http://127.0.0.1:9934`) used by the server for speech recognition | `voice/VoiceRecognitionService.java:50`, `docs/voice-engine.md` |
| **Spell architect / host-local LLM** | Optional OpenAI-compatible local model endpoint (default `http://127.0.0.1:9935/v1`) that proposes bounded recipe intents; output is validated/previewed, never auto-inscribed | `spellcraft/SpellArchitectService.java:44` |
| **VFX detail** | Client config (`FULL`, `REDUCED`, `OFF`) gating cosmetic visual intensity only | `client/render/vfx/*`, `client/voice/ClientConfig`, `docs/vfx_spec.md` |
| **Compiled spell** | Lowered, validated representation of a spell program used by preview, cost, and runtime execution | `program/compile/SpellCompiler.java:40`, `spell/plan/ResolvedCastPlan` |
| **Cast instance / scheduler** | Bounded server-memory runtime state and deterministic task queue for persistent zones, triggers, and delayed spell effects | `spell/runtime/CastInstanceService.java:88`, `spell/runtime/ProgramScheduler.java:18` |
| **Source set split** | Fabric Loom `splitEnvironmentSourceSets()` separation of `main` (common/server) and `client` code | `build.gradle`, `src/main/java`, `src/client/java` |

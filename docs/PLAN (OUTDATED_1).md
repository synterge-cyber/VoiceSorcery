# VoiceSorcery — v0.1 Implementation Plan

- **Status:** Draft for build
- **Target:** Minecraft 1.21.11, Fabric, Java 21
- **Mod name / ID:** VoiceSorcery / `voicesorcery`
- **Java package:** `dev.voicesorcery`
- **Working directory:** `/home/luck/Desktop/Projects/VoiceSorcery`
- **Last updated:** 2026-12-19

This plan covers the first playable version of VoiceSorcery: a complete, testable progression loop with voice casting and a keyboard-equivalent path. It is written to be implemented phase by phase, with each phase ending in a verifiable result. Do not start a later phase just because the earlier one compiles; use the **Done when** gates.

---

## 1. Locked decisions

| Decision | Choice |
|---|---|
| Platform | Fabric on Minecraft 1.21.11, Java 21 |
| Team | Solo developer, using an AI coding agent. No collaborators. Not intended for public upload. |
| First-version scope | Complete vertical slice: Apprentice → Adept, seven Words, forging, Codex, voice + keyboard, Rank 1 evolution |
| Multiplayer | Dedicated-server ready from the start. PvE-tuned. PvP available behind config. |
| PvP scaling | Configurable, default 50% for offensive effect against players |
| Voice and keyboard | Both fully functional in v0.1, with the same cost, timing, power, and cooldowns |
| Spell names | Every spell is named by the player. Casting by voice matches the player’s **enrolled spoken phrase**, not a generic word or an LLM transcription. |
| LLM | Not in v0.1. Deferred to v0.2 as an optional front end to the same builder. |
| Simple Voice Chat | Optional integration deferred until after v0.1. Not a dependency for core voice casting. |
| Shout / Whisper | Defined future Modifier Words. Hooks are reserved, but they are not required to ship v0.1. |
| Terrain | No permanent block changes, no block breaking, no chunk loading. |
| Progression currency | No XP levels. Aether for casting; materials and deeds for progression. |
| Words learned | Core Words via deterministic material research at the Arcane Table. Rare Words are post-v0.1. |
| Runtime dependencies | Fabric API required. No LLM SDK, no SVC requirement, no extra UI/config library required for v0.1. |

### Why these deferrals exist

v0.1 proves the loop and the riskiest input path. The LLM, SVC, Shout/Whisper, extra tiers, and larger catalogs are all extensions of systems built now. They should not put the first playable build behind extra failure points.

---

## 2. What v0.1 must deliver

A new player can go through this entire sequence using only the game UI and their voice, or the keyboard alternative:

1. Craft an **Apprentice's Wand** and an **Arcane Table**.
2. Complete **First Attunement** at the table and learn the four starter Words: **Flick, Ward, Ember, Gale**.
3. Forge a page from known Words, see its real cost before committing, give it a name, and record that name as its incantation.
4. Attune the page and cast it by holding right-click and saying the recorded name, or by using keyboard mode.
5. Research **Rime, Split, and Blink** using materials.
6. Build a small Codex of blueprints; delete pages for free and re-inscribe a known blueprint cheaply.
7. Complete trials on a page, choose a Rank 1 mutation, and upgrade to the **Adept's Wand**.
8. Do all of this on a dedicated Fabric server with friends, with PvP scaling and no permanent world damage.

### v0.1 acceptance criteria

- Voice casting and keyboard casting both work in a two-player dedicated-server test.
- A misheard phrase, silence, or canceled cast consumes no Aether and starts no cooldown.
- Taking damage during a chant delays completion; it never interrupts outright.
- A player can name a spell anything, record that spoken name, and cast by saying it.
- The seven Words below work in meaningful combinations, including a Split variant.
- The Codex keeps a blueprint after its page is deleted; re-inscribing costs less than first inscription.
- Research, trials, Rank 1 mutation, and the Adept upgrade all work without commands.
- All progression, Aether, cooldown, page, and trial data survive relog and server restart.
- The server is authoritative for costs, cooldowns, validation, damage, and PvP scaling.
- No client-only class is loaded on the dedicated server.
- A stress test with several players produces no runaway entity count, no growing tick cost, and no leaked casts.
- The mod runs without SVC, an LLM, Cloth Config, or Mod Menu installed.
- Playtest target: a new player reaches their first real cast within about 10 minutes and first evolution within about an hour.

### Out of scope for v0.1

- LLM forge descriptions or any network calls to an LLM.
- SVC API integration.
- Shout/Whisper delivery modes.
- Archmage wand, Rank 2/3 evolution, fusion, respec, and rare Words.
- Permanent terrain alteration, flight, phasing through blocks, or god-mode effects.
- Public-server moderation, economy, or anti-cheat beyond server-authoritative costs and validation.

---

## 3. Architecture at a glance

### 3.1 Ownership of state

| State | Lives on | Notes |
|---|---|---|
| Known Words, Codex, pages, attunement, trials, ranks, mutations | Server, in player data | Authoritative. Synced views to the owner’s client. |
| Aether, cooldown timestamps, active cast sessions | Server | Never trust client values. |
| Wizard tier / equipped wand check | Server | Player progression is not stored on the wand item, so upgrading or losing a wand never loses spells. |
| Voice profiles, microphone settings, recognition thresholds | Client, local files only | Never uploaded. Server only sees page IDs and cast requests. |
| Voice-casting mode, selected keyboard page, keybind state | Client | Preferences, not authority. |
| Balance values, PvP scaling, caps | Server config | Loaded on start; reloadable by command. |

### 3.2 Request flow

```text
CLIENT                                          SERVER
------                                          ------
Voice capture -> PhraseMatcher                  CastService
  | match page UUID + confidence                  | validates page, wand, cooldown, Aether, tier
  v                                              | starts channel with end tick
CastInputController  --- CastBegin C2S -------->  | damage events extend end tick
  |  (also keyboard mode)                         | at end tick: charge and execute
  |  <--- CastSync S2C -------------------------  |
  |                                               v
HUD / particles / sounds  <--- Spell effects --- SpellExecutor -> Forms / Effects / Modifiers
                                                 PlayerProgress (attachment, versioned codec)

ArcaneTableScreen --- ForgeDraft / ForgeConfirm / PageAction C2S ---> TableService
  ^                                                                     | validates again, charges, mutates progress
  +------------------------- sync payloads ----------------------------+
```

### 3.3 Source layout

The exact Gradle files come from Fabric’s official 1.21.11 example project. The intended package layout is:

```text
VoiceSorcery/
├── docs/plan.md
├── build.gradle
├── gradle.properties
├── settings.gradle
├── src/main/java/dev/voicesorcery/
│   ├── VoiceSorcery.java
│   ├── registry/                  # items, blocks, attachments, damage types
│   ├── word/                      # Word definitions, categories, registry
│   ├── blueprint/                 # Blueprint, validator, codec, signature
│   ├── balance/                   # CostModel, WandTier, balance config defaults
│   ├── spell/                     # CastService, CastSession, SpellExecutor, scheduler
│   │   ├── forms/                 # Flick, Ward, Blink
│   │   ├── effects/               # Ember, Gale, Rime
│   │   └── modifiers/             # Split
│   ├── progression/               # PlayerProgress, pages, Codex, trials, mutations
│   ├── table/                     # Arcane table interaction and server-side services
│   ├── research/                  # material research definitions and handling
│   ├── network/                   # C2S / S2C payloads
│   └── config/                    # server config
├── src/client/java/dev/voicesorcery/client/
│   ├── VoiceSorceryClient.java
│   ├── input/                     # CastInputController, keybinds, mode switching
│   ├── voice/                     # capture, VAD, matcher, profiles, enrollment
│   ├── ui/                        # ArcaneTableScreen, RadialMenuScreen, settings
│   └── render/                    # HUD, projectile/effect visuals
├── src/main/resources/
│   ├── fabric.mod.json
│   ├── assets/voicesorcery/       # lang, models, textures, sounds, UI assets
│   └── data/voicesorcery/         # damage types, tags, recipes
├── src/client/resources/          # client-only assets: voice models/native libs if chosen
└── src/test/java/dev/voicesorcery/ # JUnit tests for pure domain logic
```

Use Fabric’s split client source set so client-only classes cannot be loaded on a dedicated server. Avoid Mixins unless an event cannot express something; prefer Fabric API events.

### 3.4 Dependencies

- **Required runtime:** Fabric API (`0.141.7+1.21.11` or the current 1.21.11 release at setup time).
- **Build / language:** Fabric Loom, Gradle wrapper, Java 21.
- **Provided by Minecraft/Java:** Gson, Java Sound, Brigadier, vanilla codecs.
- **Tests:** JUnit 5 through Fabric Loom.
- **Dev/test only:** Spark; optional Mod Menu only if a later settings UI needs it.
- **Selected speech engine:** native library and model chosen in Phase 1. Budget for shipping native binaries and model files, not just a Maven coordinate.
- **Not in v0.1:** Cloth Config, Mod Menu, YACL, owo-lib, GeckoLib, Cardinal Components, Architectury, Fabric Language Kotlin, SVC, any LLM SDK.

Revisit the optional libraries only when a concrete need appears. Every added runtime dependency is one more thing friends must install and one more thing that can break on a Minecraft update.

---

## 4. Phase overview

| Phase | Size | Outcome | Gate |
|---|---:|---|---|
| 0. Project foundation | S | Fabric project builds and runs on client + dedicated server | Both entrypoints load; tests run |
| 1. Voice feasibility spike | M | Engine chosen from measured evidence | Recognition targets met or interaction adjusted |
| 2. Blueprint domain and cost model | M | Pure Java Words/blueprints/pricing, fully unit-tested | Domain tests pass, no Minecraft world code |
| 3. Server casting engine | L | Seven Words execute authoritatively with caps and PvP scaling | Two-client server tests pass, no leaks |
| 4. Progression and persistence | L | Attunement, research, Codex, trials, mutation, Adept upgrade, saves | Full loop works via temporary debug commands |
| 5. Arcane Table UI | M/L | Forge/Codex/Grimoire/name flow through real screens | No commands needed for forging or progression UI |
| 6. Voice capture, casting, and keyboard input | L | Enrollment, voice cast, radial/keyboard fallback, HUD | Both input paths pass the casting matrix |
| 7. Integration, polish, playtest | M | Assets, config, server docs, stress test, balance pass | v0.1 acceptance criteria satisfied |

Phases are ordered by dependency and risk. Phases 2–3 may proceed while a voice-engine packaging problem is being resolved, but Phase 6 cannot start until Phase 1 has chosen an engine.

---

## 5. Phase details

### Phase 0 — Project foundation

**Intent:** Make a clean Fabric 1.21.11 workspace where client and dedicated server both load an empty VoiceSorcery mod, and where tests and profiling are available.

**Where:**
- `build.gradle`, `gradle.properties`, `settings.gradle`, `gradlew`, `gradlew.bat`, `gradle/`
- `src/main/java/dev/voicesorcery/VoiceSorcery.java`
- `src/client/java/dev/voicesorcery/client/VoiceSorceryClient.java`
- `src/main/resources/fabric.mod.json`
- `.gitignore`
- `src/test/java/dev/voicesorcery/`

**Build:**
- Generate from Fabric’s official example mod for Minecraft 1.21.11; do not hand-edit version metadata without checking the generated template.
- Set group `dev.voicesorcery`, mod ID `voicesorcery`, version `0.1.0-SNAPSHOT`.
- Configure the split client source set and the two entrypoints.
- Add Fabric API, JUnit 5, and a test task. Add Spark to the dev/test server environment only.
- Add logging with a `voicesorcery` logger name; avoid `System.out`.
- Initialise Git locally (recommended, even for a solo project) and ignore run directories, build outputs, local configs, and client voice profiles.
- Put a short “how to run” note at the top of this plan or in the repository README when the project exists. The plan remains the source of truth for scope.

**Done when:**
- `./gradlew build test` succeeds.
- `./gradlew runClient` reaches the title screen with VoiceSorcery loaded.
- `./gradlew runServer` starts a dedicated server with VoiceSorcery loaded, without client classes.
- A trivial JUnit test runs.

**Do not:** design spell content or add optional libraries yet.

---

### Phase 1 — Voice feasibility spike

**Intent:** Prove that a player can enroll a personal phrase and have it recognized reliably and fast enough on a normal client. This is the largest uncertainty in the project, so it is tested before game code depends on it.

**Where:**
- `spikes/voice/` — a throwaway Gradle project or test harness excluded from the mod jar.
- Outcome recorded in the Decision Log at the end of this document.

**Build:**
- Capture the microphone with Java Sound in mono and convert to the engine’s expected sample rate (typically 16 kHz, 16-bit PCM).
- Add a simple energy/voice-activity gate so the matcher only runs on speech.
- Prototype two candidates:
  1. **Vosk** with grammar-limited recognition, Java bindings, offline models.
  2. **sherpa-onnx** keyword spotting / streaming recognition, Java bindings, VAD support.
- Offer a fallback baseline of a small self-contained template matcher (MFCC/DTW-style) only if both packaged engines are unworkable.
- Test protocol:
  - Five enrolled phrases per tester: one short real word, one two-word phrase, one longer phrase, one made-up word, one non-English phrase.
  - Record three samples per phrase; test in a quiet room and with normal background noise.
  - Include at least two different voices/microphones if available (you plus a friend).
  - Measure first-attempt match rate, false accepts during two-second negative windows, and time from end of speech to match.
- Initial targets for the spike:
  - At least 90% first-attempt matches on a clean microphone.
  - At least 80% first-attempt matches with typical room noise.
  - Median match latency at or below 350 ms after the phrase ends.
  - No more than one false accept per 100 negative windows.
- Also record model size, license, OS/architecture native requirements, cold-start time, and memory use.

**Decision gate:**
- Pick one engine and one model set. Choose on measured results and packaging simplicity, not only raw accuracy.
- If no candidate meets the targets, do not start Phase 6 as designed. Adjust the interaction first (shorter enrolled phrases, more samples, a confirm gesture, a different engine) and retest.
- Define the `PhraseMatcher` contract the client will use: enroll page UUID, add sample, finish enrollment, begin listening, return match/no-match/ambiguous with confidence.

**Done when:** engine, model files, native binaries, packaging method, and measured results are recorded, and the chosen path can enroll and match at least five phrases in the spike.

---

### Phase 2 — Blueprint domain and cost model

**Intent:** Build the pure logic that defines what a spell is, whether it is legal, what it costs, and whether two drafts describe the same blueprint. No world effects yet.

**Where:**
- `word/Word.java`, `WordCategory.java`, `FormWord.java`, `EffectWord.java`, `ModifierWord.java`, `WordRegistry.java`
- `blueprint/Blueprint.java`, `BlueprintValidator.java`, `BlueprintCodec.java`, `SpellSignature.java`
- `balance/CostModel.java`, `WandTier.java`, `BalanceDefaults.java`
- `progression/MutationRegistry.java` (definitions only; selection logic arrives in Phase 4)
- Tests under `src/test/java/dev/voicesorcery/...`

**Build:**
- Register Words in code because each has behavior; keep numeric costs and caps as data that the server config can override.
- Blueprint fields: schema version, one Form ID, one Effect ID, zero or more Modifier IDs, `rangeLevel`, `sizeLevel`.
- v0.1 rules:
  - A forged page must contain exactly one Form and exactly one Effect. Forms without an Effect are not forgeable in v0.1; the seed cantrip is separate.
  - Split is legal only on Flick. Incompatible modifiers produce a validation error, never a silent drop.
  - Range and size are discrete levels, not free-form numbers. Disabled dials are explicit in the preview.
  - Unknown Words, Words not known by the player, wrong categories, duplicate modifiers, out-of-range dials, and over-cap drafts are rejected with specific, translatable error codes.
- Canonicalisation: sort modifier IDs, normalise dials, encode to stable JSON, then hash for the **signature**. Cosmetic changes such as the spell’s name do not change the signature. A mutation changes the effective blueprint and therefore the signature of the evolved form.
- CostModel returns a preview containing Weight, Aether cost, cooldown ticks, channel ticks, and a short human-readable effect summary. All numbers come from `BalanceDefaults`/server config.
- Unit tests cover every Word, every invalid category combination, Split compatibility, dial surcharge, cap boundaries, signature stability, and at least the five canonical example blueprints.

**Done when:** the domain builds without Minecraft world classes and all unit tests pass. The formulas and initial values match Appendix A and B.

---

### Phase 3 — Server-authoritative casting engine

**Intent:** Make the seven Words real on a dedicated server, with a cast lifecycle the client cannot cheat and with strict limits on what a spell can touch.

**Where:**
- `network/CastBeginC2S.java`, `CastCancelC2S.java`, `CastSyncS2C.java`
- `spell/CastService.java`, `CastSession.java`, `CastState.java`, `SpellExecutor.java`, `SpellContext.java`, `EffectScheduler.java`
- `spell/forms/FlickForm.java`, `WardForm.java`, `BlinkForm.java`
- `spell/effects/EmberEffect.java`, `GaleEffect.java`, `RimeEffect.java`
- `spell/modifiers/SplitModifier.java`
- `spell/SpellProjectile.java` and the Flick projectile entity plus client renderer
- `registry/` entries for items, damage types, and the projectile
- `data/voicesorcery/damage_type/ember.json` and tags
- `src/main/java/dev/voicesorcery/config/ServerConfig.java`
- Test/debug commands under `command/` or `debug/` (operator-only, dev flag)

**Cast lifecycle:**
- Client sends `CastBegin(pageId)` when it has a valid voice match or when keyboard channel start is requested.
- Server validates: player alive, holding a wand with sufficient tier, page exists and belongs to the player, page is attuned, no other cast already active, cooldown ready, Aether sufficient. It then creates one `CastSession` with `endTick = now + channelTicks`. Cost and cooldown are charged at completion, not at begin.
- One active cast per player. Starting another is rejected.
- During the channel, damage adds a delay to `endTick` with a short internal cooldown and a hard cap, then sends an updated sync. It does not cancel the cast.
- At `endTick` the server revalidates the caster and wand, then executes the spell, charges Aether and cooldown, and clears the session.
- A `CastCancel(sessionId)` before completion ends the channel with no Aether and no cooldown. Release-right-click in keyboard mode and death/logout/disconnect/wand removal also cancel.
- If `CastBegin` never arrives (no voice match, silence), nothing happens on the server at all.

**Word behavior:** Implement the exact hooks in section 6.1. Flick applies its Effect on projectile hit. Blink applies its Effect in a small burst on arrival. Ward applies its Effect to a melee attacker when it blocks a hit. Split applies only to Flick and spawns child projectiles on impact. Rime uses vanilla slowness and optional freeze ticks; Ember uses a custom fire-tagged damage source and entity fire ticks; Gale applies knockback with no direct damage.

**World and fairness rules:**
- No block changes, no block breaking, no chunk loading, no permanent fire placement. Ember ignites entities only, not blocks.
- Server validates every move and target. Blink checks the path and landing space and never passes through solid blocks.
- PvP scaling and team/friendly-fire checks happen in one place before applying an Effect. Respect scoreboard teams. Default offensive scaling against players is 0.5 for damage and control duration; all values in server config, including a PvP-enabled flag.
- Ignore spectators, dead entities, and the caster where appropriate; do not hit through walls for Flick, Ward, or Blink bursts.
- Hard caps in config from the start: one active cast per player, at most 8 live projectiles per caster, at most 2 split children per projectile, no re-splitting, bounded effect radius, bounded lifetime, no more than 16 candidate entities evaluated per projectile hit check.
- Projectile hit checks and channel processing must be O(active spells), never a full-world scan every tick. Ticking visual-only work stays on the client.

**Done when:**
- Every Word works from operator debug commands on a dedicated server.
- A test script verifies: no Aether/cooldown on cancel or failed begin; cost charged once on completion; damage extends the channel; cooldown enforced; insufficient Aether rejected; PvP scaling applied vs another player and full damage vs a mob; friendly fire suppressed on the same team; Blink cannot enter a wall; no block changes occur.
- A basic Spark capture shows no runaway entities or tick growth.

---

### Phase 4 — Progression, persistence, and content

**Intent:** Turn the combat sandbox into the actual game loop: attunement, material research, the Codex, pages, trials, mutation choices, the Adept upgrade, and reliable saving.

**Where:**
- `registry/ModItems.java`, `ModBlocks.java`, `ModAttachments.java`
- `progression/PlayerProgress.java`, `GrimoirePage.java`, `CodexEntry.java`, `TrialDefinition.java`, `TrialService.java`, `ProgressionService.java`, `ProgressCodec.java`
- `progression/MutationRegistry.java`, `MutationService.java`
- `research/ResearchService.java`, `ResearchRecipe.java`
- `table/ArcaneTableBlock.java`, `ArcaneTableService.java`
- `network/ProgressSyncS2C.java`, `GrimoireSyncS2C.java`
- `data/voicesorcery/recipe/` for the wand, table, and upgrade recipes
- Debug commands extended to drive the whole loop without UI

**Player data model (server-side, versioned):**
- `schemaVersion`
- known Word IDs
- Codex: signature → blueprint, first-forged timestamp, display count/meta
- pages: page UUID → blueprint, effective evolved blueprint, display name, rank, trials, chosen mutation, forge biome ID (for a trial), created timestamp
- attuned page order and the built-in cantrip enrollment flag
- Aether, per-page cooldown expiry, last-cast tick
- first-attunement completion
- All of it uses Minecraft codecs through Fabric API’s attachment/data API. Missing fields default safely; an unknown schema version fails closed for that player with a logged warning rather than corrupting data. Test reload and a simulated older-save load.

**Progression rules:**
- **First Attunement:** using an Arcane Table while carrying an Apprentice’s Wand and not yet attuned. Grants the four starter Words, unlocks research, creates the free Flick seed cantrip, and sets Aether to the tier maximum. It consumes nothing. The built-in cantrip is not a forged page and does not use an attuned slot. It cannot be mutated in v0.1.
- **Research:** at the Arcane Table, if the parent Word is known, consume the listed materials and Aether to learn the new Word. Recipes are deterministic and visible as hints. No RNG, no XP.
- **Forging:** first inscription of a signature costs paper and Aether and adds both a page and a Codex entry. Re-inscribing a known signature costs paper only. Forged pages take an attuned slot; the cantrip does not.
- **Attunement:** three pages maximum with an Apprentice’s Wand, four with an Adept’s Wand. Extra attuned pages are stored but inactive with a lower-tier wand. Attunement changes are immediate on the server.
- **Deleting:** deleting a page is free, removes it from attunement, and keeps its Codex entry. Forgetting a Codex entry is a separate confirmed action. Deleting a page never refunds spent research or inscription materials.
- **Trials:** each page receives three applicable trials deterministically from its UUID and Words. Completing any two completes the trial requirement for Rank 1. Each trial counts once per page. Trials track only server-observed events. A new page starts at Rank 0 even if it has the same signature as an old page.
- **Rank 1 mutation:** when trials are complete and the tier permits Rank 1, the player chooses exactly one of two mutations offered for the page’s primary Effect (Appendix C). The choice adds its Weight, effective blueprint, and signature. If either option would exceed the held wand’s Weight cap, the choice is blocked with an explanation until the player upgrades. No automatic mutation, no LLM, no respec in v0.1.
- **Adept upgrade:** at the Arcane Table, consume an Apprentice’s Wand, a gold ingot, a lapis block, and an amethyst cluster, and have at least one Rank 1 page. The player receives an Adept’s Wand. Progression, pages, and Codex stay on the player.
- **Wand tier and casting:** the held wand’s tier determines Weight cap, max Aether, attuned page count, and Rank cap. Losing or switching wands affects capacity, never ownership of progress.

**Done when:**
- A debug-driven script can take a fresh player through attunement, all three research unlocks, forging, first inscription, re-inscription, deletion, attunement, trial completion, mutation choice, and Adept upgrade.
- Restarting the server and relogging preserves every field; a second player has independent progress; cooldowns cannot be reset by relogging.
- No command is required for the data layer to function; debug commands only drive it during this phase.

---

### Phase 5 — Arcane Table UI and naming flow

**Intent:** Replace debug commands with a real, usable interface for making, naming, organizing, and evolving spells.

**Where:**
- `client/ui/ArcaneTableScreen.java`, `ForgeTab.java`, `CodexTab.java`, `GrimoireTab.java`, `RecordIncantationScreen.java`
- `client/ui/widgets/` for Word chips, dial steppers, preview panel, stat row, confirmation dialogs
- `client/input/TableKeybinds.java` if needed
- `table/` server-side request handlers and validation
- `network/ForgeDraftC2S.java`, `ForgePreviewS2C.java`, `ForgeConfirmC2S.java`, `PageActionC2S.java`, `ResearchC2S.java`, `TableSyncS2C.java`
- `assets/voicesorcery/lang/en_us.json` for all UI text

**Flow:**
- Opening the table on the server binds the session to that table position and checks it again on every action.
- **Forge tab:** known Words grouped by category; choose one Form, one Effect, optional Modifiers; range and size steppers; a live preview from the server; clear error text; a name field. The Inscribe button is disabled unless the server preview is valid and affordable. On confirm, go to the recording step.
- **Name rules:** display name 1–32 characters, formatting stripped, no click/hover events, unique among the player’s pages case-insensitively. The player is told that the spoken phrase is what the microphone matches and may differ from the displayed name.
- **Record step:** calls the Phase 6 enrollment UI. If the client has no working microphone, the player can skip recording; the page remains usable in keyboard mode and can be recorded later.
- **Codex tab:** all known blueprints with stats, source page count, and whether affordable; buttons for re-inscribe with cost and for forgetting with confirmation.
- **Grimoire tab:** attuned pages first, then other pages; each shows name, preview, rank, trial progress, mutation, attunement toggle, re-record, and delete. Mutation choice appears when eligible with both options and their Weight impact clearly visible.
- **Research tab or section:** shows known Words and available research recipes with ingredients and Aether cost; cannot research without the parent Word.
- **Upgrade section:** shows Adept requirements and whether the deed is met.
- All screens are navigable with mouse and keyboard, have text labels (not colour-only status), and use dark, readable panels that fit vanilla’s UI scale.

**Done when:** a player can complete the entire Phase 4 flow through the UI without a single command. The server rejects forged/unauthorised requests even if a modified client sends them directly.

---

### Phase 6 — Voice capture, enrollment, casting, and keyboard input

**Intent:** Deliver the actual feel of VoiceSorcery: raise the wand, speak your own name for a spell, and watch it cast — with an equally capable keyboard path.

**Where:**
- `client/voice/AudioCapture.java`, `VoiceActivityGate.java`, `PhraseMatcher.java`, `PhraseEngine.java`, `VoiceProfileStore.java`, `EnrollmentSession.java`, `VoiceCalibration.java`
- `client/input/Keybinds.java`, `CastInputController.java`, `CastMode.java`, `RadialMenuController.java`
- `client/ui/RadialMenuScreen.java`, `client/ui/VoiceSettingsScreen.java` (vanilla Screen unless a library is justified later)
- `client/render/CastHudRenderer.java`, `client/render/ProjectileRenderer.java`, `client/render/ParticleTrails.java`
- `network/ClientPreferencesC2S.java` only if the server needs to know a preference; otherwise keep preference local
- Client config JSON under the standard config directory

**Controls (fixed for v0.1):**
- **Holding a wand + holding right-click** is the single cast gesture in both modes. Releasing right-click before completion cancels at no cost. Looking at an Arcane Table and using it opens the table, as with any block use.
- **Voice Casting ON (default when a microphone works):** while right-click is held, the wand listens for up to 3 seconds, then stops. Saying the enrolled phrase of any attuned page sends `CastBegin`; the player keeps holding through the chant. A second phrase while listening is ignored. No match, silence, or an ambiguous match sends nothing and shows a subtle “not heard” cue. Releasing cancels the listening window or an in-progress cast for free.
- **Voice Casting OFF (keyboard mode):** the radial key opens the wheel; releasing selects the highlighted page. Hold right-click to channel the selected page for its computed channel time; release early cancels; at completion the server executes it. A cycle key and the wheel both work.
- **Radial wheel:** hold radial key, point at a page, release to select. In voice mode it is a reference/selection display and does not restrict which attuned page voice can invoke. It shows page name, quick stats, cooldown state, and whether a voice profile exists. The built-in Flick cantrip is in the wheel in both modes.
- **Mode toggle:** a rebindable key and a setting in the voice settings screen. The HUD always shows the active mode and selected keyboard page.
- **Microphone failure:** no device, permission denial, device unplugged, or engine init failure falls back to keyboard mode with a clear message; the mod must never crash because of audio.

**Enrollment:**
- At the record step, capture three samples of the spoken name. Each must be roughly 0.4–3.0 seconds, non-clipped, and above the noise floor. Run the matcher on the samples; if they do not match each other, ask for another set.
- Reject a phrase that is too similar to any existing profile in the player’s local store, including un-attuned pages, to avoid ambiguous future attunement swaps. Show the conflicting page name and ask for a more distinct phrase.
- Save feature templates, engine name/version, model hash, thresholds, and page UUID. Do not keep raw audio after enrollment. Store local profiles under the client config directory, keyed by page UUID.
- If the engine or model changes, mark old profiles incompatible and prompt re-enrollment instead of silently misreading them.
- Re-record replaces the profile; deleting a page deletes its local profile; a “Forget all voice profiles” client setting is available.
- No audio, template, or recording is ever sent to the server.

**Voice HUD and feedback:**
- Attuned pages as small pips with names on the radial; the listening state shown as a tinted wand sigil and a small text prompt; channel progress bar; cooldown and Aether feedback after a resolved cast. Use icons/text in addition to colour.
- A cast delay from damage visibly slides the progress marker and plays a brief “focus disrupted” sound cue, without claiming interruption.

**Server sync and latency:**
- The server sends cast state changes with game-time ticks and page IDs. The client renders progress from synced state; it never decides that a cast succeeded.
- Voice match happens locally; a failed match never produces a `CastBegin`. The server still validates everything as if the client were hostile.
- Keep latency low enough to feel immediate: the UI acknowledges a match the moment it occurs, while the chant progress begins from the server’s start snapshot.

**Done when:** the casting test matrix passes:
- Voice and keyboard both complete every Word on a dedicated server.
- Voice ON with no speech, low-confidence speech, an unattuned page’s phrase, or an ambiguous phrase causes no cast, no Aether change, and no cooldown.
- Releasing right-click mid-channel cancels with no cost in both modes.
- Taking damage mid-channel extends the bar in both modes; completion still charges once.
- Switching hotbar slots, dropping below the required tier, dying, logging out, or disconnecting cancels safely.
- Re-enrolling, deleting a page, restarting the client, changing engine/model hash, and unplugging a microphone all behave as described.
- The voice targets from Phase 1 hold in an actual client session.

---

### Phase 7 — Integration, polish, playtest, and v0.1 freeze

**Intent:** Make v0.1 presentable to friends, stable on a real dedicated server, and honestly evaluated before expanding the content.

**Where:**
- `assets/voicesorcery/` textures, models, blockstates, particles/sounds, language strings
- `data/voicesorcery/recipe/` final recipes and advancements/toasts if used
- `README.md` plus `docs/server-setup.md` (once the repository exists)
- Final config defaults, stress-test command, and test reports

**Build:**
- Replace any programmer-art placeholders with simple, readable assets: wand items, Arcane Table, Flick projectile, cast/ward/blink cues, HUD icons. Distinct silhouettes and sounds matter more than visual complexity.
- Ensure every effect has a telegraph and feedback: Flick projectile trail, Ember impact, Gale burst, Rime frost, Ward shimmer, Blink arrival flash.
- Add a minimal onboarding path at the table: clear steps for attunement, first forge, recording a name, and switching to keyboard mode.
- Write server setup steps: required Fabric API version, server-side mod jar, client-side mod jar, no SVC or LLM needed, default PvP settings, player permissions for debug commands.
- Run the full test matrix in Appendix D on the dedicated server with at least two clients.
- Stress test: several players casting concurrently for a sustained period; capture Spark data; confirm bounded entities and no monotonic tick-time growth.
- Have 2–4 friends try the loop. Observe, do not lead:
  - Time from joining to first real cast.
  - Time to first evolution and Adept upgrade.
  - Voice match success and frustration points.
  - Whether players use voice or keyboard by choice and why.
  - Which Words/mutations are always picked.
  - Confusing UI steps or terms.
  - Any dominant combo or degenerate tactic.
- Fix usability and balance blockers, not feature gaps. Write down anything larger for v0.2 instead of pulling it into v0.1.

**Done when:** every v0.1 acceptance criterion in section 2 is met, the test matrix is complete, and the playtest notes have been reviewed. Tag the project state in Git as `v0.1.0` (or record an equivalent snapshot).

---

## 6. First-pass content and balance

All values here are starting points in server config. Tune them from playtest evidence, not intuition alone. Numbers are in Minecraft ticks where relevant (20 ticks = 1 second).

### 6.1 Words

| Word | ID | Category | Weight | Source | Behavior / hook |
|---|---|---|---:|---|---|
| **Flick** | `voicesorcery:flick` | Form | 1 | Starter | Projectile form. Applies its Effect on impact. Also defines the free seed cantrip when used alone; standalone Flick is not forgeable as a page. |
| **Ward** | `voicesorcery:ward` | Form | 2 | Starter | Self-shield for 5 seconds and 4 absorption HP. When a melee attacker hits the caster while Ward is active, applies its Effect to that attacker and ends the Ward. |
| **Ember** | `voicesorcery:ember` | Effect | 2 | Starter | 4 damage and 3 seconds of fire on the affected target(s). Fire-tagged custom damage type. |
| **Gale** | `voicesorcery:gale` | Effect | 2 | Starter | Knockback, 0.8 horizontal and 0.25 upward. Deals no direct damage. |
| **Rime** | `voicesorcery:rime` | Effect | 2 | Research | 1 damage, Slowness I (30%) for 4 seconds, and a brief freeze. |
| **Blink** | `voicesorcery:blink` | Form | 3 | Research | Short teleport up to the range value, clear path and safe landing required. Applies its Effect to hostiles in the size radius on arrival. |
| **Split** | `voicesorcery:split` | Modifier | +2 | Research | Flick only. On impact, spawns two child projectiles at 60% effect potency. Children never split again and expire quickly. |

The built-in **Flick cantrip** is a page-like entry with a fixed blueprint: Flick only, no Effect, no modifiers, zero Aether, low knockback, no meaningful damage. It always exists once attuned, is not forgeable, cannot be evolved in v0.1, and has a fixed cooldown of 25 ticks.

### 6.2 Dials

| Dial | Levels | Surcharge | Flick distance | Blink distance | Effect radius (size) |
|---|---|---|---:|---:|---|
| Range | 0–2 | +level | 12 / 18 / 24 blocks of flight | 6 / 9 / 12 blocks | — |
| Size | 0–2 | +level × effect area factor | Impact radius 0 / 2 / 3 blocks | Arrival radius 0 / 2 / 3 blocks | Same radius values |

`effect area factor` is 1 for Ember, Gale, and Rime. Range is disabled for Ward. Size with no Effect is disabled and not charged. A size-0 Flick is single-target; with an Effect, size-1 and size-2 turn the impact into an area burst at increasing Weight and Aether cost. This is how “1 damage at maximum radius” does not get priced like a high-damage blast: later effects can scale magnitude separately, while coverage is charged by itself.

### 6.3 Cost formulas (initial)

```text
weight          = sum(word weights) + rangeLevel + (sizeLevel * effect area factor)
aetherCost      = 0 for the seed cantrip; otherwise 5 * weight
channelTicks    = 10 + 3 * weight          # 0.5 s + 0.15 s per Weight
cooldownTicks   = form base + 5 * weight
form base       = Flick 20, Ward 60, Blink 50
```

Examples:

| Spell | Weight | Aether | Channel | Cooldown |
|---|---:|---:|---:|---:|
| Flick cantrip | 1 | 0 | 13 ticks (0.65 s) | 25 ticks (1.25 s) |
| Fire Dart (Flick + Ember, range 1, size 0) | 4 | 20 | 22 ticks (1.1 s) | 40 ticks (2.0 s) |
| Fire Dart with split (size 0, range 0) | 5 | 25 | 25 ticks (1.25 s) | 45 ticks (2.25 s) |
| Frostbolt (Flick + Rime, range 1) | 4 | 20 | 22 ticks | 40 ticks |
| Ember Ward (size 0) | 4 | 20 | 22 ticks | 80 ticks (4.0 s) |
| Gale Blink (size 0, range 1) | 6 | 30 | 28 ticks (1.4 s) | 80 ticks (4.0 s) |

The channel time is a property of the blueprint. Voice casting triggers that channel when a phrase matches; keyboard mode holds for the same time. A player cannot shorten a heavy spell by choosing a short word, and no recognition delay can make keyboard or voice stronger.

### 6.4 Wands and casting resources

| Wand | Weight cap | Max Aether | Attuned forged pages | Rank cap (v0.1) | How obtained |
|---|---:|---:|---:|---:|---|
| Apprentice’s Wand | 6 | 100 | 3 | 1 | Stick + copper ingot + amethyst shard |
| Adept’s Wand | 10 | 160 | 4 | 1 (2 later) | Apprentice’s Wand + gold ingot + lapis block + amethyst cluster at the table, plus one Rank 1 page |

- Aether regenerates at 4 per second after 2 seconds without beginning or completing a cast. It is stored on the player, not the wand, so swapping wands cannot create extra Aether. If the current maximum drops, current Aether is clamped to the new maximum.
- The built-in Flick cantrip is always available once First Attunement is done and takes no attuned slot. It is listed in the radial wheel in both modes; it is cast by its enrolled name in voice mode and selected from the wheel in keyboard mode.
- Cooldowns are per page (and per cantrip), stored on the player, and survive relogging. The Apprentice tier’s 3-page cap and the Adept tier’s 4-page cap apply to forged pages only.

### 6.5 Forging and research economy

Crafting recipes: **Apprentice’s Wand** = stick + copper ingot + amethyst shard; **Arcane Table** = lectern + amethyst shard + book. Exact grid shapes are set in Phase 4; materials are not consumed by First Attunement.

| Action | Cost | Notes |
|---|---|---|
| First inscription of a signature | 2 paper + 10 Aether | Creates page + Codex entry |
| Re-inscribe from Codex | 1 paper | No LLM, no rediscovery fee |
| Delete page | Free | Codex remains |
| Forget Codex entry | Free, confirmation required | Only if no page of that signature remains |
| Re-record name | Free | Local voice profile only |
| Research Rime | Ember known + powder snow + lapis lazuli + 20 Aether | Deterministic |
| Research Split | Flick known + slimeball + amethyst shard + 20 Aether | Deterministic |
| Research Blink | Ward known + ender pearl + phantom membrane + 20 Aether | Deterministic |
| Rename page | Free | Display name only; spoken phrase stays until re-recorded |

Research and forging consume items from the player’s inventory; actions fail atomically if anything is missing.

### 6.6 Damage delay while channeling

Each damage event during a channel adds delay, with a 5-tick internal cooldown between additions and a hard cap of +40 ticks:

```text
delayTicks = min(5 + floor(damage * 2.5), remaining headroom under the 40-tick cap)
```

A 2-heart hit adds 15 ticks (0.75 s); a 4-heart hit adds 25 ticks (1.25 s). The server updates the channel’s end tick and syncs it to the client. The cast never cancels from damage alone. Cancellation by release/death/logout remains free.

### 6.7 Rank 1 mutations

Only pages with a primary Effect evolve in v0.1. The two options are fixed per Effect, not random. Choosing one adds its Weight and updates the effective blueprint and signature.

| Primary Effect | Option A | Option B |
|---|---|---|
| Ember | **Cinder** (+1 Weight): ignite lasts 2 seconds longer | **Flare** (+2 Weight): effect radius +1 block |
| Gale | **Gust** (+1 Weight): horizontal knockback +25% | **Updraft** (+1 Weight): adds 0.35 upward lift |
| Rime | **Deep Chill** (+1 Weight): slow lasts 2 seconds longer | **Frostbite** (+2 Weight): +2 damage on affected targets |

Mutation choice requires both trial completions and an available Weight budget. If neither option fits the current wand, the UI explains that an Adept’s Wand is required. Mutations do not change the enrolled incantation unless the player chooses to re-record a new name.

### 6.8 Trials

Tracked server-side events: `AFFECT_HOSTILE`, `KILL_HOSTILE`, `LONG_RANGE_AFFECT` (10+ blocks), `AFFECT_TWO_IN_ONE_CAST`, `CAST_LOW_HEALTH` (at or below half health at completion), `CAST_IN_NEW_BIOME` (different biome ID than the page’s forge biome), `IGNITE_HOSTILE`, `SLOW_HOSTILE`, `KNOCKBACK_HOSTILE`, `WARD_BLOCK`.

Each page gets three applicable trials, determined from its UUID and Words. Applicability rules:

- `KILL_HOSTILE` only if the Effect can deal damage directly (Ember, Rime; not Gale).
- `LONG_RANGE_AFFECT` only for Flick pages.
- `AFFECT_TWO_IN_ONE_CAST` only for Flick with Split, any Flick with size ≥ 1, or Blink with size ≥ 1.
- `IGNITE_HOSTILE`, `SLOW_HOSTILE`, `KNOCKBACK_HOSTILE` only with the matching Effect.
- `WARD_BLOCK` only for Ward pages.
- Generic trials are always eligible.

The selection must always yield exactly three trials and at least two that can be completed by an average player with that page. Enforce this with a unit test that enumerates every valid v0.1 page and checks the selection.

---

## 7. Testing, playtesting, and performance

### 7.1 Test layers

| Layer | What it covers | How |
|---|---|---|
| Unit | Blueprint validation, Word compatibility, cost formulas, signatures, trial selection, mutation Weight, codecs | JUnit 5, no Minecraft client/server needed |
| Integration / GameTest | Cast lifecycle, effects, cancellation, damage delay, PvP scaling, caps, Blink safety | Fabric API GameTest where practical; dedicated-server test scripts for network flows |
| Manual multiplayer | Voice/keyboard UI, voice profiles, radial, table, persistence, friends’ feedback | Two or more clients on a local dedicated server |
| Performance | Tick cost, entity counts, leaks | Spark capture and stress command |

### 7.2 Casting test matrix

Run every row in both voice and keyboard modes unless noted:

1. Cast each Starter combo (`Flick`/`Ward`/`Blink` × `Ember`/`Gale`/`Rime`) and one Flick + Split combo against a mob.
2. Two players: PvP scaling on, same team, and PvP disabled.
3. No speech / silence timeout (voice only), low-confidence speech, wrong spell name, phrase of an unattuned page, two players speaking nearby names.
4. Release right-click early; take damage during channel; take lethal damage; die; log out; disconnect; switch hotbar slot; drop wand below required tier.
5. Insufficient Aether, cooldown active, two cast attempts at once, page not attuned, wrong tier page.
6. Ward blocks a melee hit with each Effect; Blink into a wall, out of range, upward, and onto a safe ledge.
7. Delete the casting page while listening; re-record a name mid-session; engine hash changed; microphone unplugged.

Pass condition: server state and client HUD agree after every row; no row produces duplicate charges, negative Aether, stuck sessions, or a client-side crash.

### 7.3 Performance budgets

- One active cast per player; bounded caps from section 5, Phase 3; no unbounded lists.
- All effect loops are driven by active sessions or projectiles; no per-tick world-wide scans.
- No client-only work on the server thread; no LLM or voice processing exists on either tick thread (voice runs on a client worker thread).
- Record a Spark baseline before content is added and again at stress. Under a scripted 8-caster stress test on the reference server, the mod should remain a small fraction of tick time, entity counts must plateau, and a 15-minute run must not show steadily increasing tick time or memory retention.
- If a cap is hit, the extra effect fails gracefully and logs at debug level, never spawns uncapped work.

### 7.4 Playtest questions for friends

- Did you understand why a spell cost what it did before you cast it?
- Did you speak more or use the keyboard more, and why?
- Did a failed recognition feel fair? Did you know it failed for free?
- Did any spell or mutation feel obviously mandatory?
- Did you feel that a keyboard user was at a disadvantage or an advantage?
- What did you try to build that the Words would not let you build?
- Did you want to re-record your spell names or add a second spell quickly?

Record answers in the Decision Log and turn them into v0.2 candidates rather than mid-milestone scope creep.

---

## 8. After v0.1

These are intentionally outside the first version. The architecture must not block them.

1. **LLM forging (v0.2):** server-host-configured OpenAI-compatible endpoint; player describes a spell at the Arcane Table; the model returns only the same blueprint schema; the existing validator, cost model, and preview remain the authority. Manual builder works unchanged when the LLM is absent or fails. Prompt-injection and adversarial description tests are mandatory. No LLM in combat.
2. **Simple Voice Chat integration:** optional adapter that detects SVC and its API, adjusts voice distance/whisper interaction if available, and never becomes required for recognition. Verify the API against the exact SVC version before committing.
3. **Shout / Whisper Modifier Words:** delivery modes on cast sessions; calibrated loudness on voice, hold-duration/sneak equivalent on keyboard; extra Aether and recovery, no free power. Shout does not reveal map position. Add only after the normal voice path is solid.
4. **More progression:** Archmage tier, Rank 2/3 mutations, respec with a catalyst, fusion, rare found Words, more Forms and Effects.
5. **More compatibility:** protection-claim hooks, other magic/combat mods, config presets, and optional client UI polish.

---

## 9. Decision log

Record choices made during implementation here, with the date and the evidence.

| Date | Decision | Reason |
|---|---|---|
| 2026-12-18 | v0.1 uses only Apprentice and Adept wands; Rank 1 only | Completes the loop without authoring Rank 2/3 pools |
| 2026-12-18 | Forged pages require one Form + one Effect; standalone Forms are not forgeable | Keeps v0.1 semantics unambiguous; seed cantrip covers a free basic spell |
| 2026-12-18 | No LLM, SVC, Shout/Whisper, or optional UI/config libraries in v0.1 | Reduces failure points; these extend the same interfaces later |
| 2026-12-18 | Voice recognition engine for v0.1: **self-contained MFCC + banded DTW template matcher** (pure Java, speaker-dependent, enrolled feature templates only). Vosk 0.3.45 and sherpa-onnx 2.0.4 KWS were measured and rejected. | Phase 1 spike (`spikes/voice/results/summary.md`): template 30/30 clean, 26/30 (86.7%) noisy at 15 dB SNR, median latency 334.5/280.8 ms, 2/200 negative-window false accepts (1.0 per 100), no native binaries or model files (~66 MB RSS in spike JVM). Vosk: 80% clean/noisy (OOV made-up words ignored), 24/200 false accepts, 68 MB model, 222 MB RSS, jar bundles only linux/darwin/win x86-64 natives. sherpa-onnx KWS: 50% clean / 40% noisy, 4/200 false accepts, misses made-up and non-English phrases, embedded keyword overlap mis-match, no per-hit confidence, 547 ms cold start. Corpus used two neural TTS voices + synthetic pink noise; no human testers were available, so validate on real voices in Phase 6. |
| 2026-12-18 | Phase 3 casting state (pages, attunement flags, Aether, cooldowns) lives in a server-only in-memory `CastingStore` until Phase 4 replaces it with the persistent `PlayerProgress` attachment. | Keeps the Phase 3 lifecycle, network, and effect rules testable now without inventing a throwaway persistence format; Phase 4 is the single owner of schema/versioned saving. Aether regen, clamping, and charge/cooldown logic already sit behind `CastService` methods. |
| 2026-12-18 | Phase 3 operator debug commands are registered for permission level 2 (`COMMANDS_GAMEMASTER`) and gated by `debugCommandsEnabled` in `config/voicesorcery/server.json` (default true during development). | Phase 3 has no Arcane Table/UI yet, so debug commands are the only way to create test pages and drive all seven Words; the flag and operator permission leave a Phase 7 switch to disable or document them for release. |
| 2026-12-18 | Dedicated-server selftest drives the real cast/effect pipeline with a damageable `FakePlayer` subclass, a behavior-free `TestZombie` (physically normal for knockback), and temporary `PLAYER_LOADING` + `PLAYER_SIMULATION` chunk tickets, invoked over RCON by `scripts/phase3-selftest.py`. | Headless server tests have no human client keeping the test chunks entity-ticking or visible to `level.getEntities`; the temporary tickets make the actual projectile/Ward/Blink code run and are removed with all test blocks/entities after the run. |
| 2026-12-18 | Template matcher pilot defaults: accept distance threshold 8.0, ambiguity ratio 1.12, VAD 300 ms hangover, confidence = clamp(1 - best/threshold, 0, 1) | Met the Phase 1 targets on the spike corpus; thresholds are stored per client profile and should be calibrated on human recordings in Phase 6 |
| 2026-12-18 | Client settings use vanilla Screens for v0.1 | Avoids extra runtime dependencies for friends |
| 2026-12-18 | Phase 4 player progression is stored as a versioned `PlayerProgress` Minecraft Codec in Fabric's `player_progress` attachment (`persistent` + `copyOnDeath` + initializer). Unknown/newer `schemaVersion` loads a blocked placeholder that preserves raw NBT and refuses actions; older/missing fields default safely and migrate to schema 1. | Satisfies server-authoritative persistence across relog/restart without a custom file format; Phase 4 selftest verified Fabric player-NBT save/load round-trip and cooldown persistence; unit tests cover full round-trip, older-save defaults, and fail-closed unknown schema. |
| 2026-12-18 | Forging creates a page unattuned; attunement is an explicit ordered action. Attuned pages beyond the held wand's cap remain stored but inactive after a downgrade. First Attunement requires carrying an Apprentice's Wand and creates the fixed-UUID cantrip (not a stored page or attuned slot). | Keeps the forge -> name -> attune flow explicit for Phase 5 UI, preserves progression across tier changes, and keeps the cantrip outside forged-page caps. Phase 4 selftest covers cap 3/4 and downgrade/re-upgrade behavior. |
| 2026-12-18 | Research material "powder snow" uses `minecraft:powder_snow_bucket` (vanilla lacks a standalone powder-snow item); mutation updates the page's effective blueprint/signature without adding a separate Codex entry. | Deterministic material research stays achievable with vanilla items; Codex remains the catalogue of forged base signatures, while evolved signatures live on pages and are preserved in player data. |
| 2026-12-18 | Adept upgrade is an Arcane Table action validated by `ArcaneTableService` (rank-1 page deed + material consumption), documented by a non-craftable `voicesorcery:arcane_upgrade` recipe data entry in `data/voicesorcery/recipe/adept_wand_upgrade.json`. Vanilla crafting recipes are only Apprentice's Wand and Arcane Table. | Prevents the crafting grid from bypassing the Rank 1 deed while still keeping all three recipe definitions in data; server loads 1473 recipes with the custom serializer and no crafting match path. |
| 2026-12-19 | Phase 5 Arcane Table UI is one vanilla `Screen` with five tabs (Forge, Codex, Grimoire, Research, Upgrade), custom chips/steppers/dialogs, and no custom container/menu. The server binds each open UI to a table position/dimension in `TableSessionManager` and re-checks alive/spectator/dimension/table-block/distance (<=8 blocks) on every payload; `TableSyncS2C` carries the full owner view and `ForgePreviewS2C` carries request-id-tagged previews. | Gives the full Phase 4 loop a usable mouse/keyboard interface without adding runtime libraries, while keeping every mutation server-authoritative and rejecting direct/unbound/stale requests from modified clients. The Phase 5 dedicated-server selftest passes 41 checks. |
| 2026-12-19 | The post-forge Record step is `RecordIncantationScreen` with a replaceable Phase 6 `EnrollmentHandler` hook. With no handler/microphone it explicitly reports "no working microphone", keeps the page usable in keyboard mode, and always allows skipping/recording later; no fake recording is performed in Phase 5. | Lets Phase 5 finish the forge/name flow and leave a clean integration point for Phase 6's three-sample enrollment UI without duplicating or simulating voice profiles. |
| 2026-12-19 | Phase 6 voice capture/enrollment/matching runs entirely on a client daemon worker thread using the Phase 1 pure-Java MFCC+DTW engine; local profiles live in `config/voicesorcery/voice-profiles.json` (feature templates + engine/version/model hash + thresholds, never raw audio) and local preferences in `config/voicesorcery/client.json`. Incompatible engine/model profiles are retained but flagged and ignored until re-recorded. | Keeps the chosen Phase 1 path dependency-free and client-only, guarantees no audio/template is uploaded, and gives a clear re-enrollment prompt when the engine/model changes instead of silently misreading old templates. |
| 2026-12-19 | Phase 6 uses one continuous microphone capture with a warm VAD noise floor and pre-roll ring; enrollment/calibration reuse the same stream. The cast gesture is holding a wand + right-click: 3-second local listening window in voice mode (only active attuned page profiles are matched; a failed/ambiguous/silent window sends nothing), and channeling the selected page in keyboard mode. Releasing cancels locally/free. No server preference payload is needed. | Matches the fixed v0.1 controls and keeps failed matches/noncaster events entirely off the network while preserving server authority; warm calibration avoids clipping speech that begins immediately on press. |
| 2026-12-19 | Radial wheel selection reads the bound key's physical state (`InputConstants.isKeyDown`/GLFW mouse) instead of `KeyMapping.isDown()` while its Screen is open. Server cast sessions additionally cancel on selected hotbar slot change (`slot_changed`) and held-wand tier change (`tier_changed`/`wand_removed`); `ProgressSyncS2C`/`GrimoireSyncS2C` now include server-computed cantrip/page weight, Aether, channel and cooldown stats, and the server syncs progress on completion plus about once per second during Aether regen. | Vanilla `setScreen` calls `KeyMapping.releaseAll()`, which would make a hold-to-select wheel release immediately; raw physical state preserves hold/release. Server-side slot/tier checks make the casting matrix safe even for modified clients, and the extra sync fields keep HUD/radial stats and Aether/cooldown feedback authoritative and current. |
| 2026-12-19 | Phase 7 replaces placeholder art/sounds with custom mod textures (`apprentice_wand`, `adept_wand`, `flick_projectile`, Arcane Table top/side/bottom, HUD `wand_sigil`) and eight registered OGG spell cue sounds. Spell cues travel via a new cosmetic `SpellFeedbackS2C` payload broadcast server-side within 64 blocks for Flick launch/impact (effect-specific Ember/Gale/Rime/cantrip particles + sound), Ward shimmer/melee block, and Blink arrival; `ParticleTrails` bounds each cue to at most 10 particles and ignores unknown cue kinds. The Flick projectile renders via a visual-only `voicesorcery:flick_projectile` item sprite that has no recipe, loot, or creative-tab entry. | Gives every effect a readable telegraph and feedback without adding runtime libraries or sending gameplay authority over the network; cues are bounded and purely client-side visuals/audio. Unknown client/server kind mismatches fail safe rather than crashing. |
| 2026-12-19 | Phase 7 adds a sixth Arcane Table tab, **Guide** (keys 1–6), showing four textual onboarding steps: First Attunement, first forge, record a spoken name, and cast by voice or switch to keyboard mode. Step statuses are Done / Next step / Not yet / Ready with current-mode text; the spoken-name step inspects only the local profile store for compatible profiles matching owned pages/cantrip. | Satisfies the minimal table onboarding requirement for new players without uploading voice-profile data to the server; all statuses use text labels in addition to colour and fit the existing vanilla-screen UI. |
| 2026-12-19 | Phase 7 release config defaults to `debugCommandsEnabled: false`, and the `/voicesorcery debug` literal additionally requires that flag plus gamemaster permission; `/voicesorcery reload` stays available to operators. All Python selftest/stress scripts temporarily set the flag true (alongside RCON properties) and restore the original `run/config/voicesorcery/server.json` and `run/server.properties` afterwards. | Friends' servers should not expose the debug subtree by default, while the developer regression scripts remain runnable from a fresh checkout. `ServerConfigDefaultsTest` pins the release defaults (debug off, PvP enabled with 0.5/0.5 scaling, friendly fire off, caps 8/2/16, wand caps 6/100/3 and 10/160/4). |
| 2026-12-19 | Phase 7 adds the operator-only synthetic stress command `/voicesorcery debug stress [seconds] [casters]` (defaults 30 s / 8 casters; `stress status`) plus `scripts/phase7-stress.py [seconds casters] [--spark]`. The runner builds a walled arena, spawns up to 16 synthetic casters cycling four attuned pages each with Aether/cooldowns refilled so casts overlap continuously, keeps four targets alive, measures END-of-tick server durations, and after a 160-tick drain requires zero active sessions/tracked projectiles/projectile entities, bounded sessions/projectiles, non-negative Aether, exercised casts/projectiles, and late-half average tick time <= 2× early-half + 3 ms. | Provides a repeatable sustained multi-caster stress gate and a 15-minute soak path (`phase7-stress.py 900 8 --spark`) that verifies bounded entities and no monotonic tick-time growth without needing real clients. The walled arena prevents test projectiles from flying beyond loaded simulation chunks where they would freeze without ticking. |
| 2026-12-19 | Phase 7 v0.1.0 freeze: version is `0.1.0`; build artifact checksum and recorded snapshot are in `PROGRESS.md`/`docs/test-report.md`. The build environment had no human testers, physical microphones, display/audio hardware, or two real clients, so friend playtesting, physical microphone unplug/replug, live client restart/two-client click-through, and manual server-restart checks are recorded as manual follow-up in `docs/test-report.md`/`docs/playtest-notes.md` rather than claimed as run. No Git commit/tag was created because all phase work in the working tree is uncommitted; the equivalent snapshot is recorded. | Honest v0.1.0 gate record: automated server/unit/client-build evidence is complete and reproducible, while human/physical checks require hardware unavailable in this environment. Leaving existing uncommitted work untouched avoids rewriting the owner's Git history; the snapshot records version, artifact checksum, test results, and timings for an owner tag. |

---

## Appendix A — Blueprint schema

All IDs are namespaced; configuration dials are small integers validated per Form.

```json
{
  "schema": 1,
  "form": "voicesorcery:flick",
  "effect": "voicesorcery:ember",
  "modifiers": [],
  "range": 1,
  "size": 0
}
```

Rules enforced by the validator:

- `schema` must be supported.
- `form` exactly one known Form.
- `effect` exactly one known Effect.
- `modifiers` zero or more known Modifiers, no duplicates, sorted for canonical form.
- Each modifier declares the Forms it can attach to; Split currently allows only Flick.
- `range` and `size` within the Form’s allowed levels; disabled dials must be at their default level.
- Catalogue Words must be in the player’s known Words.
- Weight after words, dials, and mutation must not exceed the held wand tier.
- A mutation, when present, must be attached to an existing page and must be one of the options offered for that page’s primary Effect.

A **blueprint signature** is the SHA-256 of canonical JSON containing schema, IDs, modifiers, dials, and mutation. Display name, timestamps, and the player are not part of it. Two players forging the same effective blueprint share the signature but have separate Codex entries and pages in v0.1.

## Appendix B — Networking payload list (v0.1)

| Direction | Payload | Purpose |
|---|---|---|
| C2S | `ForgeDraftC2S` | Send draft Words/dials for canonical preview |
| S2C | `ForgePreviewS2C` | Valid/errors, computed stats, effect summary |
| C2S | `ForgeConfirmC2S` | Inscribe preview as new page or re-inscribe from Codex |
| C2S | `PageActionC2S` | Attune, detach, delete, rename, forget Codex, choose mutation |
| C2S | `ResearchC2S` | Learn a research Word |
| C2S | `TableUpgradeC2S` | Attempt Adept upgrade |
| S2C | `ProgressSyncS2C` | Known Words, Aether, unlock/upgrade state, config-derived caps |
| S2C | `GrimoireSyncS2C` | Owned pages, attunement, trials, ranks, mutations, Codex summaries |
| C2S | `CastBeginC2S` | Request to start channeling a page |
| C2S | `CastCancelC2S` | Cancel an active channel before completion |
| S2C | `CastSyncS2C` | Started, end tick updated by damage, completed, canceled, rejected |

All payloads are validated on the server against current player data and world state. Client previews are convenience only.

## Appendix C — Player data sketch

```text
PlayerProgress
  schemaVersion: int
  firstAttunementDone: boolean
  knownWords: set<ResourceLocation>
  cantripEnrolled: boolean
  codex: map<signature, { blueprint, firstForgedAt }>
  pages: map<pageUuid, {
    blueprint, effectiveBlueprint, displayName, forgeBiome,
    rank, trials: [{ id, done }], chosenMutation, attuned, createdAt
  }>
  attunedOrder: list<pageUuid>
  aether: double
  cooldowns: map<pageUuid, gameTimeExpiry>
  cantripCooldownExpiry: long
  lastCastTick: long
```

The cantrip is a fixed built-in page-like entry with its own cooldown and voice profile slot; it is not stored in `pages` or `codex`. If the player has not yet attuned, all fields default empty and `aether` defaults to 0 until First Attunement.

## Appendix D — Manual test checklist

- [ ] Fresh singleplayer world: craft wand/table, attune, forge, record, cast by voice, cast by keyboard.
- [ ] Fresh dedicated server with a second client: same flow, independent data, PvP scaling behaves.
- [ ] Research Rime, Split, Blink; verify missing-parent and missing-material failures leave inventory untouched.
- [ ] Codex: re-inscribe cheaper; delete page keeps Codex; forget blocked while a page exists.
- [ ] Trials: verify all three trials are applicable; complete any two; mutation costs Weight; over-cap option blocked until Adept.
- [ ] Adept upgrade: materials + deed; attuned 4th page becomes active; progress survives wand loss/recraft.
- [ ] Failed voice match and canceled cast: no Aether, no cooldown, no server session.
- [ ] Damage delay in both modes; lethal damage; logout/disconnect; hotbar switch; wand drop.
- [ ] Blink cannot pass through walls or land in an unsafe spot; no block changes anywhere.
- [ ] Voice profile re-record, delete, engine hash change, mic unplug, no-mic keyboard path.
- [ ] Restart server and client; cooldown and Aether are not exploitable by relogging.
- [ ] Stress capture and 15-minute soak with Spark; entities and tick time plateau.
- [ ] Read the friend playtest notes and update the Decision Log.

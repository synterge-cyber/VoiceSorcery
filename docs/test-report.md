# VoiceSorcery — v0.1.0 Test Report

> **Historical record (v0.1.0).** This report predates the host-side voice
> rewrite. Any rows about local voice profiles, sample enrollment, whisper-jni,
> or the bundled `ggml-base.en` model are superseded by
> [`docs/voice-engine.md`](voice-engine.md). Current host recognition, spoken
> names, and voice latency compensation are not covered by the v0.1.0 numbers
> below.

Date: 2026-12-19
Scope: Phase 7 integration, polish, playtest, and v0.1 freeze.

## Environment and limits

- Build/test host: headless Linux, no display/audio hardware or human testers available.
- Gradle build JVM: JDK 25 (Fabric Loom 1.19 requirement); mod compiles with `options.release = 21` and Minecraft 1.21.11 / Fabric Loader 0.20.1 / Fabric API 0.141.7+1.21.11.
- Automated server tests run on the headless dedicated dev server via RCON; the dev server also loads Spark for profiling (Spark is not in the mod jar and not loaded by clients).
- Human-voice, physical microphone, two-real-client UI, friend playtest, and manual server-restart checks cannot be executed in this environment. They are marked **Manual pending** below and described in `docs/server-setup.md` / `docs/playtest-notes.md`.

## Automated results

| Check | Result | Evidence |
|---|---|---|
| `./gradlew build test` | **Pass** | `BUILD SUCCESSFUL`; 86/86 JUnit tests pass (including 3 new `ServerConfigDefaultsTest` release-default checks). Release jar `build/libs/voicesorcery-0.1.0.jar` produced. |
| Phase 3 cast-engine selftest | **Pass** | `python3 scripts/phase3-selftest.py` → 18/18 checks; all seven Words, lifecycle, PvP scaling/friendly fire, Blink safety, no block changes, no client entrypoint loaded. |
| Phase 4 progression/persistence selftest | **Pass** | `python3 scripts/phase4-selftest.py` → 74/74 checks; First Attunement, research, forge/re-inscribe/delete/forget, attunement caps, trial selection/hooks, mutations, Adept upgrade, second-player isolation, NBT round-trip and cooldown rejection after relog simulation, unknown-schema fail-closed. |
| Phase 5 Arcane Table selftest | **Pass** | `python3 scripts/phase5-selftest.py` → 41/41 checks; full table flow through real request handlers plus unbound/out-of-range/foreign/modified-client rejections. |
| Phase 6 casting input/server matrix selftest | **Pass** | `python3 scripts/phase6-selftest.py` → 41/41 checks; voice and keyboard server paths for all 10 starter combos, damage delay single charge, release/slot/tier/death/logout/delete cancellations, protocol rejections, HUD/radial sync stats. |
| Phase 7 8-caster stress gate | **Pass** | `python3 scripts/phase7-stress.py 10 8 --spark` → 9/9 checks; 8 concurrent casters with no leaked sessions/projectiles, bounded projectile entities, tick-time stability, positive casts/projectiles; Spark capture `https://spark.lucko.me/40mEJ8p6cq`. |
| Phase 7 15-minute 8-caster soak with Spark | **Pass** | `python3 scripts/phase7-stress.py 900 8 --spark` → 9/9 checks; metrics: casters=8 seconds=900 castsCompleted=5345 castsCancelled=0 castsRejected=0 projectilesSpawned=5377 splitChildren=1386 maxSessions=8 maxTrackedProjectiles=8 maxActualProjectiles=7 maxMobs=4 mobRespawns=0 avgTickMs=0.50 earlyAvgMs=0.58 lateAvgMs=0.42 maxTickMs=31.34; Spark capture: https://spark.lucko.me/QQaFCCY1oL. |
| Release artifact | **Pass** | `build/libs/voicesorcery-0.1.0.jar` (jar-in-jar fabric.mod.json version `0.1.0`, 663,257 bytes), SHA-256 `d0105f8747608d9c3b1d2a2c52ac989e8d6f3f194fef2e3bf6e3e8823902c716`. |
| Dedicated server loads without client classes | **Pass** | Each selftest/stress script asserts the dedicated server log contains no `VoiceSorcery client initializing`; all client UI/voice/render classes stay in `src/client`. |
| Client startup/resource smoke | **Pass** — `./gradlew runClient` timeout smoke reached `VoiceSorcery client initializing`, resource reload with `voicesorcery`, `Sound engine started`, and block/item/gui/particle atlas creation with no VoiceSorcery exceptions (only the pre-existing `libflite` narrator and unauthenticated Realms warnings). |

## Phase 7 deliverables verified

- **Final assets:** custom textures added for Apprentice's Wand, Adept's Wand, Flick projectile, Arcane Table (top/side/bottom), and the HUD wand sigil; item/block models now reference the mod's own textures. Custom `sounds.json` + eight OGG cue files (`flick_cast`, `flick_impact`, `ember_impact`, `gale_burst`, `rime_frost`, `ward_shimmer`, `ward_block`, `blink_arrival`) are registered in `ModSounds`.
- **Telegraph and feedback:** `SpellFeedbackS2C` broadcasts bounded cosmetic cues within 64 blocks: Flick launch/impact (effect-specific Ember/Gale/Rime/cantrip particle burst + sound), Ward shimmer on activation and block retaliation, Blink arrival flash + sound. `ParticleTrails` keeps the projectile trail bounded and handles the feedback cues; `CastHudRenderer` draws the custom sigil texture and authoritative channel/delay bar.
- **Onboarding:** Arcane Table **Guide** tab (tab 6, key `6`) shows a four-step checklist with textual Done / Next step / Not yet / Ready statuses for First Attunement, first forge, recording a spoken name (local profile check only; never uploaded), and voice vs keyboard casting controls, plus current mode. Footer/key nav updated for six tabs.
- **Release config defaults:** `debugCommandsEnabled` defaults to `false`; the `/voicesorcery debug` subtree requires both gamemaster permission and the config flag. `/voicesorcery reload` remains operator-available. PvP defaults remain enabled with 0.5 damage/control scaling and friendly fire off; hard caps unchanged. `ServerConfigDefaultsTest` pins these defaults.
- **Stress tooling:** `debug/CastStressTest` adds `/voicesorcery debug stress [seconds] [casters]` and `stress status`; `scripts/phase7-stress.py` launches the dev server over RCON with optional `--spark` capture. Eight casters cycle four attuned pages each around a walled selftest arena while targets are kept alive; the test checks session/projectile caps, no leaks after a 160-tick drain, non-negative Aether, entity bounds, positive cast/projectile activity, and that late-run average tick time is not more than 2× early-run + 3 ms.
- **Docs:** `README.md` rewritten for v0.1.0; `docs/server-setup.md` covers requirements, server/client install, recipes/config defaults, PvP/friendly fire, permissions, debug flag, selftests, and troubleshooting; `docs/playtest-notes.md` holds the friend-playtest checklist/questions and explicit manual status.

## Appendix D manual test checklist status

Automated server/unit coverage is listed for each row; items requiring a human client, real microphone, or friends remain manual follow-up as noted (this headless environment had none).

| Checklist item | Status | Automated coverage / notes |
|---|---|---|
| Fresh singleplayer world: craft wand/table, attune, forge, record, cast by voice, cast by keyboard | **Partial — server/UI code automated, manual client run pending** | Phase 4/5 selftests cover craft-independent table flow (First Attunement → forge/rename/attune/record hook) and Phase 6 server paths cover both input modes for all combos; real client + microphone click-through pending. |
| Fresh dedicated server with second client: same flow, independent data, PvP scaling | **Partial — server matrix automated, two real clients pending** | Phase 3 PvP scaling/friendly-fire selftest and Phase 4 second-player isolation pass; Phase 5/6 server selftests pass; two real clients pending. |
| Research Rime, Split, Blink; missing-parent and missing-material failures leave inventory untouched | **Pass (automated)** | Phase 4 selftest (atomic research) and Phase 5 selftest (research missing materials/known/parent checks, no inventory/Aether mutation on rejection). |
| Codex: re-inscribe cheaper; delete page keeps Codex; forget blocked while a page exists | **Pass (automated)** | Phase 4 selftest + Phase 5 table handler selftest. |
| Trials: all three applicable; complete any two; mutation costs Weight; over-cap option blocked until Adept | **Pass (automated)** | `TrialSelectionTest` enumerates every valid v0.1 page; Phase 4/5 selftests cover completion, mutation Weight cap/Adept block and upgrade. |
| Adept upgrade: materials + deed; attuned 4th page becomes active; progress survives wand loss/recraft | **Pass (automated)** | Phase 4 selftest (atomic upgrade, downgrade inactive 4th page, progress retained); Phase 5 table handler selftest. |
| Failed voice match and canceled cast: no Aether, no cooldown, no server session | **Pass (automated server/unit; real voice manual)** | Phase 6 selftest checks idle/no-request/no-cast/no-cost + rejections + release cancellation free; unit tests cover no-match/ambiguous/unattuned exclusion; real microphone phrase check pending. |
| Damage delay in both modes; lethal damage; logout/disconnect; hotbar switch; wand drop | **Pass (automated)** | Phase 6 selftest both-mode damage delay single charge and lifecycle cancellations (`slot_changed`, `wand_removed`, death, leave); Phase 3 lethal/death damage path. |
| Blink cannot pass through walls or land in an unsafe spot; no block changes anywhere | **Pass (automated)** | Phase 3 selftest wall/landing checks and before/after block-state comparison; Phase 5/6 selftests retain no-block-change assertions. |
| Voice profile re-record, delete, engine hash change, mic unplug, no-mic keyboard path | **Partial — unit/controller paths automated, physical unplug pending** | Phase 6 unit tests cover re-record replace, deletion cleanup, incompatible engine/hash flagging, corrupt store fallback, and controller mic-failure fallback code; physical microphone unplug/replug remains manual. |
| Restart server and client; cooldown and Aether are not exploitable by relogging | **Partial — NBT persistence automated, live restart pending** | Phase 4 selftest verifies full codec/NBT save-load round-trip, fresh player load from saved NBT, second-player isolation, and cooldown rejection after relog simulation; live two-process server restart + real client relog pending. |
| Stress capture and 15-minute soak with Spark; entities and tick time plateau | **Pass (automated)** | Phase 7 stress gate + full 900-second soak results above; no session/projectile leaks, bounded entities, tick-time stability; Spark capture URLs recorded. |
| Read friend playtest notes and update Decision Log | **Manual pending** | No human testers available in the build environment; checklist/questions and observation table in `docs/playtest-notes.md`; automated v0.1 acceptance coverage recorded in `PROGRESS.md`. |

## Notes

- No LLM, Simple Voice Chat, Cloth Config, Mod Menu, or extra runtime dependency was added; the mod jar still depends only on Fabric API at runtime.
- Spark is dev-server only; its background-profiler cancellation warning at server shutdown is Spark noise and does not affect test results.

## Addendum — Arcane Table UI prerequisite (pre-v0.1.3, 2026-12-19)

Scope: Phase 3 scrollable shared tab layouts and Phase 4 verification/docs for the
Arcane Table responsive shell. No version bump (`0.1.2`), no network/server/gameplay
changes.

| Check | Result | Evidence |
|---|---|---|
| `./gradlew build test` | **Pass (automated)** | `BUILD SUCCESSFUL`; 129/129 JUnit tests pass, including `TableLayoutTest`, `CastPayloadCodecTest`, and all balance/domain tests. `TableLayoutTest` covers logical sizes `320×240`, `427×240`, `640×360`, `854×480`, `1280×720`, `1920×1080` for shell bounds, clamping, Forge breakpoint/regions, grid wrapping, and scroll reserve. |
| `git diff --check` | **Pass** | Clean. |
| Phase 5 table server selftest | **Pass** | `python3 scripts/phase5-selftest.py` → 42/42 checks; restored `run/server.properties` and ignored `run/config/voicesorcery/server.json` afterward. |
| Client startup smoke | **Partial** | `JAVA_TOOL_OPTIONS=-Dvoicesorcery.tableDebugFixture=true ./gradlew runClient` reached `VoiceSorcery client initializing` with no VoiceSorcery exception; interactive session not driven. |
| Manual client verification matrix | **Pending** | Not executed in this non-interactive environment. Required matrix: all six tabs with scrolling data (fixture Words enabled via `JAVA_TOOL_OPTIONS=-Dvoicesorcery.tableDebugFixture=true`, property off normally); logical sizes/scales covering `320×240`, `427×240`, `640×360`, `854×480`, `1280×720`/`1920×1080` at multiple GUI scales; resize across Forge 560 px breakpoint; wheel/scrollbar/partial-row clicks; dialogs, Escape/Close, numeric keys 1–6, tab focus/narration, loading/blocked/first-attunement states, and Forge preview/Inscribe behavior. |

Manual UI evidence must be added here (or in `PROGRESS.md`) once a human/automated
client session completes the matrix; until then the prerequisite is code-complete
with automated gates passing, not fully verified manually.

## Addendum — v0.1.3 Damage Diversity (2026-12-19)

Scope: plan Phases 4–6 — Rend + bounded combat status service, progression/preview/self-tests, docs/release. Version bumped to `0.1.3`; no blueprint/progress schema bump, no network protocol field growth.

| Check | Result | Evidence |
|---|---|---|
| `./gradlew build test` | **Pass (automated)** | `BUILD SUCCESSFUL`; **158/158 JUnit tests** pass, including `RendEffectTest`, `StatusMathTest`, `StatusPolicyTest`, extended `BalanceBudgetTest` target profiles/mutations, and v0.1.3 blueprint round-trip. Release jar `build/libs/voicesorcery-0.1.3.jar` produced. |
| `git diff --check` | **Pass** | Clean. |
| Phase 3 cast-engine selftest | **Pass** | `python3 scripts/phase3-selftest.py` → 32/32 checks; Flick/Ward/Blink matrices extended to Shock and Rend, instant Shock no-lingering and Rend bleed checks, Rime behavior, immunity/resistance. No client entrypoint loaded. |
| Phase 4 progression selftest | **Pass** | `python3 scripts/phase4-selftest.py` → 76/76 checks; five research recipes consume materials/Aether atomically (9 known Words), progression/trials/persistence unchanged. |
| Phase 5 table server selftest | **Pass** | `python3 scripts/phase5-selftest.py` → 46/46 checks; five-recipe sync and shock/rend forge, mutation offers, selection, Weight-cap block, upgrade and header/pages intact. |
| Phase 6 casting matrix selftest | **Pass** | `python3 scripts/phase6-selftest.py` → 56/56 checks; voice/keyboard matrices extended to Shock/Rend across Flick/Ward/Blink, cooldown/cost/lifecycle checks intact. |
| Phase 8 damage-diversity selftest | **Pass** | `python3 scripts/phase8-selftest.py` → 33/33 checks; fire-immune Ember zero damage vs Shock/Rend/Rime kills, armored/boss profiles, Deep Chill/Frostbite conditional, Overload/Chain bounds, Rend stacks/expiry/Deep Cut/Sunder restore, status caps/cleanup on death/logout/unload/load guard/caster death/reset, orphan status tick without chunk load, feedback keys. |
| Phase 7 stress gate (30 s, 8 casters) | **Pass** | `python3 scripts/phase7-stress.py 30 8` → 11/11 checks; metrics: castsCompleted=182 castsCancelled=0 castsRejected=0 projectilesSpawned=182 splitChildren=36 maxSessions=8 maxTrackedProjectiles=8 maxActualProjectiles=7 maxMobs=4 maxActiveStatuses=3 mobRespawns=11 avgTickMs=1.96 earlyAvgMs=2.60 lateAvgMs=1.31 maxTickMs=39.20; no leaked sessions/projectiles/statuses, bounded tick time. |
| Dedicated server loads without client classes | **Pass** | All selftest/stress scripts asserted no `VoiceSorcery client initializing` in dedicated server logs. |
| Manual client UI/voice/playtest matrix (9 Words, 5 recipes, multiple GUI scales) | **Pending** | Not executed in this headless environment; automated `TableLayoutTest`, server sync/handler checks, and the v0.1.3 manual checklist in `docs/playtest-notes.md` cover the server/layout side. |

Note: local selftests preserved the ignored pre-existing playtest `run/config/voicesorcery/server.json` overrides and restored it; old configs merge new v0.1.3 defaults additively while keeping old Ember/Rime/Gale overrides, and `frostbiteBonusDamage` keeps its numeric override under the new conditional (already-controlled target) semantics.

### Post-release balance correction (2026-12-19)

Playtest feedback showed Aether regenerated too quickly and Adept basic Shock one-shot a regular zombie. Defaults were tightened without schema or protocol changes: Aether cost `5 × Weight` (was `2`), regen `4/s` after `40` ticks (was `6/s` after `20`), channel `10 + 3 × Weight` (was `10 + 2 × Weight`), cooldown base `+ 5 × Weight` (was `+ 4 × Weight`); direct damage is flat `1.0×` for both wand tiers with `focusDamageBonusPerPoint 0.0` (was Apprentice `0.875`/Adept `2.00`, focus `+0.35`). Control still scales (`1.00` Apprentice / `1.50` Adept, `+0.10` focus). Ember direct damage was then lowered from `8.0` to `5.0` so base Flick + Ember (`5` direct + `4` burn nominal) is roughly level with base Flick + Rend (`5` direct + `8.75` nominal single-stack bleed): both kill a basic 20 HP zombie in 3 casts at the same 127-tick completion, while Rend scales ahead in longer fights via bleed stacks. Rime direct cold damage was raised from `2.0` to `4.0` (2 hearts) with slow/freeze unchanged: base Flick + Rime now kills a 20 HP zombie in 5 casts (~11.8 s), and Frostbite hits an already-controlled target for `7.0`.

Verification after the corrections: `./gradlew build test` **Pass** (158/158 JUnit tests); `git diff --check` clean; dedicated-server selftests Phase 3 **32/32**, Phase 4 **76/76**, Phase 5 **46/46**, Phase 6 **56/56**, Phase 8 **33/33**; Phase 7 stress (30 s, 8 casters) **11/11** checks (`castsCompleted=182`, `maxActiveStatuses=3`, `avgTickMs=1.75`, zero leaked sessions/projectiles/statuses). Tests now assert repeated casting drains below half Aether, regen per cycle stays below cast cost, basic Shock is 10 damage at both tiers, Ember's lower base damage, and focused/tiered builds gain control/burn/weight rather than a direct-damage multiplier. Existing `server.json` files preserve old values until regenerated; see README/server-setup caveat.

## Addendum — v0.1.4 Delivery and Modifiers (2026-12-19)

Scope: plan Phases 1–5 — Beam/Cone Forms, Quake Effect with Aftershock (implosion + delayed pulse) / Concussion and bounded pending pulses, general Chain/Pierce/Detonate modifiers + generalized Split metadata, per-Form caps/conflicts/`CastHits` guard, preview metrics/Forge multi-modifier UI, 11 research recipes, 12 trials, 12 mutations, 15 Words, Phase 9 world selftest and stress integration. Version bumped to `0.1.4`; config/blueprint/progress schemas stay `1`; only `ForgePreviewS2C` grew by appending three preview metric fields.

| Check | Result | Evidence |
|---|---|---|
| `./gradlew build test` | **Pass (automated)** | `BUILD SUCCESSFUL`; **220/220 JUnit tests** across 43 suites pass (including `BeamGeometryTest`, `ConeGeometryTest`, `QuakeEffectTest`, `QuakePulseTest`, `ChainModifierTest`, `PierceModifierTest`, `DetonateModifierTest`, `ModifierRulesTest`, `CastHitsTest`, `PreviewMetricsTest`, `RadialMenuLayoutTest`, updated catalogue/config/validator/codec/balance/policy tests). Release jar `build/libs/voicesorcery-0.1.4.jar` produced (`fabric.mod.json` version `0.1.4`, 2,050,130 bytes, SHA-256 `bd51a7b2319352323f575156505c92df0b0c6c596e96ce8c772be935bc9b0f41`). |
| `git diff --check` | **Pass** | Clean. |
| Phase 3 cast-engine selftest | **Pass** | `python3 scripts/phase3-selftest.py` → 35/35 checks; existing Flick/Ward/Blink and v0.1.3 Shock/Rend/Rime/Ember/Gale checks preserved. |
| Phase 4 progression selftest | **Pass** | `python3 scripts/phase4-selftest.py` → 88/88 checks; 11 research recipes / 15 Words, old knownWords=4 first attunement unchanged, new recipe/mutation flows. |
| Phase 5 table server selftest | **Pass** | `python3 scripts/phase5-selftest.py` → 51/51 checks; preview metric fields/labels, multi-modifier Forge draft, 15-Word sync, old page flow preserved. |
| Phase 6 casting matrix selftest | **Pass** | `python3 scripts/phase6-selftest.py` → 62/62 checks; Beam/Cone/Quake representative casts integrated without removing existing Flick/Ward/Blink matrices. |
| Phase 8 damage-diversity selftest | **Pass** | `python3 scripts/phase8-selftest.py` → 35/35 checks; v0.1.3 damage/status/immunity checks preserved. |
| Phase 9 delivery/modifier selftest | **Pass** | `python3 scripts/phase9-selftest.py` → 56/56 checks; Beam/Cone geometry/LOS/target caps/no chunk loads, all six Effects, deterministic Chain/Pierce ordering/ties/caps/falloff, no double hits/recursion, Detonate burst/LOS/caps + Flare additive capped, block-impact burst reaches side-adjacent targets while struck walls still block targets behind them, Quake damage/armor/fire-immunity/knockback/stagger/Rime-preservation, pulse on all Forms, Aftershock implosion velocity/timing/potency/caps/cleanup on death/logout/unload/reset, Concussion stagger/Weakness merge, conflict/cap validation errors, old v0.1.3 pages/signatures/casts unchanged, preview metrics/feedback/localization keys, policy scans. |
| Phase 7 stress gate (30 s, 8 casters) | **Pass** | `python3 scripts/phase7-stress.py 30 8` → 13/13 checks; metrics: castsCompleted=173 castsCancelled=0 castsRejected=0 projectilesSpawned=139 splitChildren=24 maxSessions=8 maxTrackedProjectiles=4 maxActualProjectiles=4 maxMobs=4 maxActiveStatuses=3 maxPendingPulses=2 mobRespawns=0 avgTickMs=1.61 earlyAvgMs=2.24 lateAvgMs=0.99 maxTickMs=24.17; zero leaked sessions/projectiles/pulses/statuses, bounded tick time. |
| Dedicated server loads without client classes | **Pass** | All selftest/stress scripts asserted no `VoiceSorcery client initializing` in dedicated server logs. |
| Manual client UI/voice/playtest matrix (15 Words, 11 recipes, multi-modifier chips, preview metrics, multiple GUI scales) | **Pending** | Not executed in this headless environment; automated `TableLayoutTest` (15 Words/fixtures/responsive Forge), server handler checks, and the v0.1.4 manual checklist in `docs/playtest-notes.md` cover the server/layout side. |

Note: local selftests preserved and restored the ignored `run/config/voicesorcery/server.json` and `run/server.properties`; old v0.1.3 configs merge the additive v0.1.4 fields while preserving custom values, and pending Aftershock pulses/statuses are server-memory only with lifecycle cleanup.

### v0.1.4 post-release balance revision (2026-12-19)

Follow-up design revision after review: Quake knockback was reduced from `3.0`/`0.4` to `1.25`/`0.15` (Gale stays `2.0`/`0.35`, Gust `2.7` horizontal); Aftershock now implodes targets toward the impact point at the delay tick and fires its delayed second pulse `4` ticks later at 60% potency (new `quakeAftershockPullStrength`/`quakeAftershockPullTicks`); Fault Line was replaced by **Concussion** (`voicesorcery:concussion`, Weight delta `1`), extending Quake stagger by `20` ticks and applying `60`-tick Weakness with stronger/longer merge preservation. Fault Line geometry/config/localization/preview wording and tests were removed.

Verification after revision: `./gradlew build test` **Pass** (220/220 JUnit tests); `git diff --check` clean; dedicated-server selftests Phase 3 **35/35**, Phase 4 **88/88**, Phase 5 **51/51**, Phase 6 **62/62**, Phase 8 **35/35**, Phase 9 **56/56**; Phase 7 stress (30 s, 8 casters) **13/13**. See `PROGRESS.md` for full metrics.

### v0.1.4 post-release Detonate block-impact fix (2026-12-19)

Area bursts centered on a struck block surface (Flick/Beam + Detonate) previously started their LOS ray inside the struck block's collision shape, so a target beside that block could be self-occluded around the corner. `EffectApplier` now backs the burst sight origin up to `0.75` blocks along the incoming cast path when the center lies on a solid block before running LOS; targets behind an intervening or struck wall remain blocked. Added two Phase 9 regressions (side-adjacent target hit, target behind struck wall blocked), increasing Phase 9 to **56/56**.


---

## v0.1.5 Verification Report (2026-12-19)

Scope: composable core (schema-2 program model/codec/canonicalizer/validator/compiler/migrator, shared compiled cost/preview/power, persistence schema dispatch, bounded cast-instance runtime/scheduler/anchors/triggers/toll/lifecycle, debug tooling, docs/version). No player-facing catalogue/UI/network field changes.

| Check | Result | Evidence |
|---|---|---|
| Unit suite | **Pass** | `./gradlew build test` / `./gradlew test --tests 'dev.voicesorcery.*'` — **267/267** JUnit tests passed across **56** suites (existing 220 preserved plus new schema-2 codec/validator/compiler/migration/composition/cost-preview/runtime/policy tests). |
| Build/release artifact | **Pass** | `./gradlew build test`; `build/libs/voicesorcery-0.1.5.jar` produced (2,278,794 bytes, SHA-256 `dae268b19e96035032576fb0e6c32cb042d6650fdf8455666b1fc7455cef1003`); `git diff --check` clean. |
| Phase 3 cast-engine selftest | **Pass** | `python3 scripts/phase3-selftest.py` — 35 checks. |
| Existing Phase 4–9 selftests | **Pass** | Sequentially rerun on v0.1.5: Phase 4 `88`, Phase 5 `51`, Phase 6 `62`, Phase 8 `35`, Phase 9 `56` checks — all PASS with legacy checks intact; no dedicated-server log contained `VoiceSorcery client initializing`. |
| Phase 10 graph/legacy/lifecycle selftest | **Pass** | `python3 scripts/phase10-selftest.py` — 95 checks: legacy canonical/signature/cost/preview/power equivalence, legacy world cast retention, graph canonicalization/save-load/inspector/cap fixtures/negative fixtures, zone ON_ENTER, aura ON_DAMAGE_TAKEN + toll deduction/floor rejection, charge/repeat beam timeline, zone expiry ON_EXPIRY, skyfall/teleport casts, lifecycle cleanups (owner removed/entity unload/world unload/cancel/reset), zero leaks, no client class load, and source policy scan. |
| Phase 7 stress (schema-2 + legacy rotation) | **Pass** | `python3 scripts/phase7-stress.py 30 8` passed **22 checks**: `castsCompleted=173`, `graphCasts=856`, `maxSessions=8`, `maxTrackedProjectiles=4`, `maxActualProjectiles=4`, `maxActiveStatuses=5`, `maxPendingPulses=2`, `maxCastInstances=64`, `maxPersistentEmitters=64`, `maxActiveTriggers=64`, `maxProgramTasks=28`, `avgTickMs=2.53`, `earlyAvgMs=3.39`, `lateAvgMs=1.67`, `maxTickMs=23.93`; zero leaked sessions/projectiles/instances/anchors/triggers/tasks/statuses/pulses. |
| Simple Forge/protocol compatibility | **Pass** | `BlueprintCodecTest`, `SpellSignatureTest` legacy pins, `CostModelTest`, `PreviewMetricsTest`, `SpellPowerTest`, `BlueprintValidatorTest`, `CastPayloadCodecTest`, `TableLayoutTest`, `ProgressCodecTest` schema-1 pins remain green; `ForgePreviewS2C`/`TableSyncS2C`/`GrimoireSyncS2C` field layouts unchanged. |
| Config compatibility | **Pass** | `ServerConfigDefaultsTest`/`ServerConfigMergeTest` pin new additive v0.1.5 defaults/clamps and old config merge preservation; schema remains `1`. |

Notes: Existing custom ignored `run/config/voicesorcery/server.json` overrides (for example custom Ember damage) were preserved/restored by the selftest scripts; fixtures/tests assert relative outcomes so they work with operator overrides. Dedicated server logs contain no `VoiceSorcery client initializing` marker.

---

## v0.2.0 Verification Report (2026-12-20)

Scope: Spellcraft release — new Forms Aura/Zone/Sigil/Skyfall, Effect Vortex with Collapse/Crush, Seek targeting shape, player-facing Charge/Repeat/Persist/Trigger/Toll graph properties, proficiency complexity/power budgets with Charge/Toll allowances, Master's Wand tier/upgrade/UI/caps, server-authoritative `NORMAL`/`SHOUT` cast mode (keybind/toggle, previews, exact costs/geometry, unsupported rejections), seventh Advanced Forge tab and bounded client draft/preview gating, first-class schema-2 graph pages/Codex/trials/voice/casting, `VS2-` share codes, reference composition templates/proofs (Embedded Trail deferred), expanded Phase 11 selftest and scenario stress, docs/version bump. Config/blueprint/progress schemas remain version `1`; schema-1 JSON/signatures and v0.1.5 schema-2 canonical bytes/signatures remain pinned. Optional experimental LLM authoring is explicitly deferred to v0.2.1 and absent from v0.2.0.

| Check | Result | Evidence |
|---|---|---|
| Unit suite | **Pass** | `JAVA_HOME=~/.local/jdk25 ./gradlew clean build test` → `BUILD SUCCESSFUL`; **344/344** JUnit tests across **81** suites, 0 failures/errors/skipped (existing tests preserved plus new reference composition, effect substitution, synthetic non-reference graph, budget/validator/server graph, Vortex math/effect, Advanced Forge draft/state/preview gating, layout 7-tab, language resource, policy/template-name scans and updated payload/config/progression tests). |
| Build/release artifact | **Pass** | `build/libs/voicesorcery-0.2.0.jar` produced, 2,501,534 bytes, SHA-256 `42f7361e020270411f475ac96d0a3537952a5e7222ee7da987077267f96f66d8`; embedded `fabric.mod.json` version `0.2.0`; `git diff --check` clean. |
| Phase 3 cast-engine selftest | **Pass** | `python3 scripts/phase3-selftest.py` — 35 checks, legacy checks intact. |
| Phase 4 progression selftest | **Pass** | `python3 scripts/phase4-selftest.py` — 88 checks; additive 16-recipe sync count updated, old flow intact. |
| Phase 5 table selftest | **Pass** | `python3 scripts/phase5-selftest.py` — 51 checks; additive 16-recipe counts/readiness updated, old table checks intact. |
| Phase 6 casting matrix selftest | **Pass** | `python3 scripts/phase6-selftest.py` — 62 checks. |
| Phase 8 damage-diversity selftest | **Pass** | `python3 scripts/phase8-selftest.py` — 35 checks. |
| Phase 9 delivery/modifier selftest | **Pass** | `python3 scripts/phase9-selftest.py` — 56 checks. |
| Phase 10 graph/lifecycle selftest | **Pass** | `python3 scripts/phase10-selftest.py` — 100 checks (increased from 95 by new valid/negative fixtures; legacy checks intact). |
| Phase 11 Spellcraft selftest | **Pass** | `python3 scripts/phase11-selftest.py` — **221 checks**: new Forms/Vortex/Collapse/Crush world effects, compatibility budgets/upgrade, simple Forge new Words, Advanced Forge preview/confirm/import/share codes/atomic rejection, graph page rename/attune/voice/codex/trials/re-inscribe/cast, Adept-vs-Master's gating, old rules-0 debug page behavior, Blink Shout rejection/voice explicit Shout/completion Aether rejection without charge, reference template validation/cast starts, effect-substitution metrics, synthetic graphs/negative fixtures, lifecycle cleanup (owner removed/entity unload/world unload/cancel/reset/server-stop path/projectiles), policy scan/no client class/no template-name branches/localization keys. |
| Phase 7 stress (mixed, 30 s, 8 casters) | **Pass** | `python3 scripts/phase7-stress.py 30 8` — 23 checks: `castsCompleted=170 castsCancelled=0 castsRejected=2 projectilesSpawned=120 splitChildren=8 maxSessions=8 maxTrackedProjectiles=6 maxActualProjectiles=6 maxActiveStatuses=4 maxPendingPulses=1 graphCasts=684 maxCastInstances=64 maxPersistentEmitters=56 maxActiveTriggers=55 maxProgramTasks=33 shoutCasts=253 avgTickMs=2.13 earlyAvgMs=2.84 lateAvgMs=1.42 maxTickMs=37.62`; zero leaked sessions/projectiles/instances/anchors/triggers/tasks/statuses/pulses. |
| Phase 7 stress `multi_zone` (30 s, 8 casters) | **Pass** | `python3 scripts/phase7-stress.py 30 8 --scenario multi_zone` — 23 checks: `castsCompleted=169 projectilesSpawned=33 graphCasts=750 maxPersistentEmitters=64 maxActiveTriggers=62 maxProgramTasks=12 shoutCasts=279 avgTickMs=2.25 earlyAvgMs=3.02 lateAvgMs=1.48 maxTickMs=35.60`; zero leaks. |
| Phase 7 stress `beam_heavy` (30 s, 8 casters) | **Pass** | `python3 scripts/phase7-stress.py 30 8 --scenario beam_heavy` — 23 checks: `castsCompleted=169 projectilesSpawned=372 graphCasts=776 maxPersistentEmitters=0 maxActiveTriggers=0 maxProgramTasks=71 shoutCasts=280 avgTickMs=2.10 earlyAvgMs=2.89 lateAvgMs=1.30 maxTickMs=22.52`; zero leaks. |
| Phase 7 stress `trigger_heavy` (30 s, 8 casters) | **Pass** | `python3 scripts/phase7-stress.py 30 8 --scenario trigger_heavy` — 23 checks: `castsCompleted=183 projectilesSpawned=6 graphCasts=581 maxPersistentEmitters=64 maxActiveTriggers=64 maxProgramTasks=0 shoutCasts=220 avgTickMs=2.06 earlyAvgMs=2.77 lateAvgMs=1.35 maxTickMs=39.89`; zero leaks. |
| Dedicated server loads without client classes | **Pass** | Every selftest/stress script asserted the dedicated server log contains no `VoiceSorcery client initializing`; main source policy scan prevents client-class references. Scripts restored ignored `run/server.properties` and `run/config/voicesorcery/server.json` after each run. |
| Reference proof / precision pinning | **Pass** | Unit `ReferenceCompositionTest` pins required tiers and budget usage: Adept-legal Charged Beam `c=14/28,p=10/29`, Seeking Arc `c=9/28,p=5/24`, Cluster Shard `c=8/28,p=5/24`, Tempest Cone `c=14/28,p=13/29`; Master's-required Meteor Storm `c=31/28,p=12/24`, Toll Sanctum `c=33/28,p=19/30`, Frost Trap `c=27/28,p=8/24`, Vortex Crucible `c=26/28,p=12/24`, Thorn Ward `c=31/28,p=21/24`; all reference templates fit their required tier Weight cap. |
| Manual client UI/voice/playtest matrix (20 Words, 16 recipes, 7 tabs/Advanced Forge, Shout key/toggle, Master's UI, graph pages, multiple GUI scales) | **Pending** | Headless environment has no display/audio/human testers; automated `TableLayoutTest` (7 tabs/Advanced Forge/long node-error lists at `320×240` through `1920×1080`), `AdvancedForgeDraftTest`, `LanguageResourceTest`, server handler/selftest checks, and the v0.2.0 manual checklist in `docs/playtest-notes.md` cover the server/layout side. |

Notes: local selftest runs used the pre-existing ignored custom `run/config/voicesorcery/server.json` values (old Ember/Gale/Rime overrides) and preserved/restored them; v0.2.0 tests assert relative outcomes and config-driven formulas so operator overrides keep working, while fresh/regenerated configs receive v0.2.0 defaults. No runtime timers/anchors/triggers/budgets/Shout state are persisted. Rollback caveat: v0.1.5 hides schema-2 pages from its simple UI/network and does not know the Master's Wand item; delete/backup v0.2.0 graph pages and convert Master's items before downgrading.

---

## v0.2.1 Verification Report (2026-12-20)

Scope: Polish, Guided Forge, and Hosted-Local LLM Authoring — Codex/Grimoire pinned search/filter toolbar with structured server tags and focus handling; Research Word descriptions; corrected Master's-vs-Adept requirement message plus structured missing-Word lists/template badges and shared pure `AdvancedPreviewEvaluator`; original 32×32 Master's Wand sprite + glint; OpenAL-first microphone abstraction with Java Sound fallback, legacy config migration, and redesigned Microphone/Casting/Spoken Names settings with live test meter; contextual HUD state machine/renderer (toasts, listening, cast/delayed bar, completion-keyed cast-page cooldown, transient Aether/feedback, optional compact mode); effect-profile VFX for Sigil/Zone/Skyfall/Beam/Cone with original sprites, bounded cosmetic `FormVisualS2C` events, client caps/expiry/lifecycle cleanup and `vfxDetail` FULL/REDUCED/OFF (Aura unchanged, no new dependency); pure recipe catalog (`SpellRecipeCatalog`/selection/knob specs) covering all nine Form families and all pinned starter/reference presets; Guided Forge default with Expert toggle, lossless unedited switching, custom-graph notice/confirmation, share-code custom safety, live plain-language summary + authoritative preview; host-local experimental OpenAI-compatible LLM authoring on port 9935 (additive default-enabled `spellcraftLlm` config/clamps/reload, bounded worker/queue/health lifecycle, model discovery, strict recipe-intent parser, deterministic recipe expansion + shared preview evaluator with bounded repair, cancellation/rate/queue/offline handling, no client keys/config/model calls, no auto-inscribe, no prompt/response logging, no combat LLM). Config/blueprint/progress schemas remain version `1`; all server/client config changes are additive/clamped.

| Check | Result | Evidence |
|---|---|---|
| Unit suite | **Pass** | `JAVA_HOME=~/.local/jdk25 ./gradlew clean build test --console=plain` → `BUILD SUCCESSFUL`; **461/461** JUnit tests across **103** suites, 0 failures/errors/skipped (existing 344 preserved plus new suites for table tag sync/search/filters/layout, preview requirements/missing Words, word usage/descriptions, microphone labels/service/config migration, contextual HUD state, effect visual profiles/VFX resources/payload/client manager/emission, guided recipes/catalog/state/layout, spell-architect config/http/service/prompt/intent/payload/client state, language/resource coverage). |
| Build/release artifact | **Pass** | `build/libs/voicesorcery-0.2.1.jar` produced, **2,879,587 bytes**, SHA-256 `483d7d195909da912af1e9753b8e82e70ad38e28aa72e783875c1a420bf2e69b`; embedded `fabric.mod.json` version `0.2.1`; `gradle.properties` version `0.2.1`; `git diff --check` clean. |
| Client/server contract/codec coverage | **Pass** | New payloads `FormVisualS2C` and `SpellArchitectGenerateC2S`/`CancelC2S`/`StatusC2S`/`StatusS2C`/`ResultS2C` have defensive bounds and codec round-trip/unknown-safe tests; appended `TableSyncS2C` tag fields and `AdvancedForgePreviewS2C` `heldTier`/`missingWords` have backward-compatible constructor overloads and codec tests. No changes to cast/combat packet semantics. |
| Config compatibility | **Pass** | `ServerConfigDefaultsTest`/`ServerConfigMergeTest`/`SpellArchitectConfigTest` cover additive `spellcraftLlm` defaults/clamps/missing-null/reload behavior and preservation of unrelated values; `ClientConfigMigrationTest` covers legacy microphone selection migration plus additive `hudMode`/`vfxDetail`; config schema remains `1`. |
| VFX/asset/resource coverage | **Pass** | `VfxResourceTest` checks original rune/glyph/glow/streak sprite existence and dimensions; `EffectVisualProfileTest` iterates every `WordRegistry` Effect word plus arcane fallback; `FormVisualPayloadTest`/`FormVisualManagerTest`/`FormVisualEmissionTest` cover bounds, caps/expiry/cleanup, and server emission bounds. `MasterWandTest` checks the 32×32 sprite differs from Adept and model/definition paths/glint source. |
| Language/key coverage | **Pass** | `LanguageResourceTest` covers all new filter, requirement/missing-word, voice settings, HUD, recipe/knob/choice/group/unit, Guided/Expert, and spell-architect keys plus every Word/research description. |
| Spell-architect no-real-network tests | **Pass** | `SpellArchitectHttpClientTest`/`SpellArchitectServiceTest` use an in-process JDK HTTP stub on ephemeral localhost ports for model discovery, valid/malformed output, unknown/out-of-range intents, repair passes/pass exhaustion, timeout/refusal, queue/rate/cancel/disconnect/eligibility, health transitions, disabled/reload, and no prompt logging; `SpellArchitectPromptTest`/`SpellArchitectIntentTest` cover bounded prompt/schema/no secrets and deterministic expansion/preview. |
| Dedicated-server selftests (Phase 3–11) | **Pass** | Sequentially rerun on the v0.2.1 tree with `scripts/phase3-selftest.py` → **35** checks, Phase 4 → **88**, Phase 5 → **51**, Phase 6 → **62**, Phase 8 → **35**, Phase 9 → **56**, Phase 10 → **100**, Phase 11 → **221**; all exited 0 with PASS markers, no `VoiceSorcery client initializing` in dedicated server logs, and ignored run config/properties restored by scripts. |
| Phase 7 stress (mixed, 30 s, 8 casters) | **Pass** | `python3 scripts/phase7-stress.py 30 8` → **23** checks, `castsCompleted=170 castsCancelled=0 castsRejected=2 projectilesSpawned=120 splitChildren=8 maxSessions=8 maxTrackedProjectiles=6 maxActualProjectiles=6 maxActiveStatuses=4 maxPendingPulses=1 graphCasts=684 maxCastInstances=64 maxPersistentEmitters=56 maxActiveTriggers=55 maxProgramTasks=33 shoutCasts=253 avgTickMs=2.20 earlyAvgMs=2.97 lateAvgMs=1.44 maxTickMs=34.42`; zero-leak/bounded-tick checks passed. |
| Phase 7 stress `multi_zone` (30 s, 8 casters) | **Pass** | `--scenario multi_zone` → **23** checks: `castsCompleted=169 castsRejected=2 graphCasts=750 maxCastInstances=64 maxPersistentEmitters=64 maxActiveTriggers=62 maxProgramTasks=12 shoutCasts=279 avgTickMs=2.16 earlyAvgMs=2.87 lateAvgMs=1.45 maxTickMs=27.25`; zero leaks. |
| Phase 7 stress `beam_heavy` (30 s, 8 casters) | **Pass** | `--scenario beam_heavy` → **23** checks: `castsCompleted=169 castsRejected=2 graphCasts=797 maxCastInstances=64 maxPersistentEmitters=0 maxActiveTriggers=0 maxProgramTasks=71 shoutCasts=280 avgTickMs=2.14 earlyAvgMs=2.92 lateAvgMs=1.37 maxTickMs=63.32`; zero leaks. |
| Phase 7 stress `trigger_heavy` (30 s, 8 casters) | **Pass** | `--scenario trigger_heavy` → **23** checks: `castsCompleted=183 castsRejected=3 graphCasts=581 maxCastInstances=64 maxPersistentEmitters=64 maxActiveTriggers=64 maxProgramTasks=0 shoutCasts=220 avgTickMs=2.05 earlyAvgMs=2.74 lateAvgMs=1.36 maxTickMs=48.31`; zero leaks. |
| Manual client/audio/model matrix | **Pending** | Headless environment has no display/audio hardware, human tester, or running local OpenAI-compatible model service. Real-hardware stereo/OpenAL checks, Voice Settings meter/switch/unplug/Java Sound fallback, search/filter interaction at all GUI sizes, contextual HUD/Sigil/Zone/Skyfall/Beam/Cone visual matrix, Guided/Expert round-trip, and online/offline/real-model spell-architect checks are listed in `docs/playtest-notes.md` and are **not** claimed as covered by automated tests. |

Notes: `spellcraftLlm` is enabled by default but reports unavailable quietly when no model service answers on 9935; no startup failure or failure spam occurs. Existing saved pages/configs need no migration; clients and servers must match v0.2.1 because payload fields were appended. Rollback for LLM authoring is `spellcraftLlm.enabled: false` (manual Guided/Expert remains); other polish/VFX areas are isolated and need no save migration.

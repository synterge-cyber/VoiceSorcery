# VoiceSorcery — Progress

Source of truth for scope: [`docs/plan.md`](docs/plan.md).

## Current status

- **v0.1.4 — Delivery and Modifiers:** Complete (2026-12-19); release artifact `build/libs/voicesorcery-0.1.4.jar`
- **v0.1.3 — Damage Diversity:** Complete (2026-12-19); release artifact `build/libs/voicesorcery-0.1.3.jar`
- **v0.1.2 — PvE Spell Effectiveness:** Complete (2026-12-19); release artifact `build/libs/voicesorcery-0.1.2.jar`
- **Arcane Table UI prerequisite (pre-v0.1.3):** Phase 3 complete; Phase 4 automated gates pass (2026-12-19). Codex, Grimoire, Research, Upgrade, and Guide now use clipped `TableScrollArea` viewports with measured card rows/cards; all six tabs build eagerly and switch through `TabNavigationBar`/`TabManager` with in-place footer updates. **Manual interactive client matrix remains pending** (requires a human/automated client session; see the verification notes below).
- **Phases 1–4:** Pure `SpellPower` model + additive config surface, cast-lifecycle propagation (`SpellContext`, projectiles, Split, Blink, Ward), scaled Ember/Gale/Rime/Ward effects with capped Ember burn stacking, and deterministic 30-second PvE benchmark tests. (Historical v0.1.2 tuned defaults `Apprentice 0.875/1.00`, `Adept 2.00/1.50`, focus `+0.35/+0.10` were superseded by the 2026-12-19 balance correction: flat `1.0×` damage for both tiers, focus damage bonus `0.0`, original plan cost/time formulas.)
- **Phase 5 — Forge preview and protocol:** `ForgePreviewS2C` carries appended `powerTier`, `damageMultiplier`, `controlMultiplier`, and `focusPoints` fields with safe defaults; `TableRequestHandler.buildPreview` computes `SpellPower.of(canonical, capsTier, balance)` for every available preview; `PreviewPanel` renders a localized scaling line (`voicesorcery.table.preview.scaling`, using existing `voicesorcery.wand.<tier>` names); codec round-trip and unavailable-preview safety covered in `CastPayloadCodecTest`, and Phase 5 table preview checks cover Apprentice and focused Adept values.
- **Phase 6 — World self-tests, docs, and release:**
  - `Phase3SelfTest` updated for power-scaled mob/PvP Ember damage and burn control (including `pvp.damageScale`/`pvp.controlScale`), control-power-aware Ward/Gale/Rime expectations, split burn stacking, armorless self-test targets, and new same-page Apprentice-vs-Adept Ember plus focused mutation checks.
  - `Phase6SelfTest` updated for tier/focus-aware matrix damage/duration/Gale bounds, added explicit focused-Ember/damage, bounded stronger Adept/focus Gale displacement, longer Adept/focus Rime slowness, and scaled Ward absorption checks; dynamic paid-cast cost used in the damage-delay step; expanded arena for higher-tier Gale displacement.
  - Fixed `WardManager` Absorption amplifier selection so scaled Ward absorption above 4 HP is not clamped by vanilla's 4-per-amplifier capacity, while keeping the effect flags unchanged.
  - Version bumped to `0.1.2`; `README.md` and `docs/server-setup.md` document the new power/config fields, matching client/server version requirement, and the config-regeneration caveat/warning for old low Ember/Gale playtest overrides.
  - Verification: `./gradlew build test` passed 122 unit tests; `git diff --check` clean; static `potency`/randomness gates clean; world self-tests passed sequentially on generated default config: Phase 3 `23` checks, Phase 4 `74`, Phase 5 `42`, Phase 6 `44`, default Phase 7 stress `9` checks; `build/libs/voicesorcery-0.1.2.jar` present. Existing ignored playtest `run/config/voicesorcery/server.json` was backed up before verification and restored afterward (operators should regenerate old configs to receive release defaults).

## Arcane Table UI prerequisite (pre-v0.1.3) — Phases 3–4

### Phase 3 — Scrollable shared layouts

- **Codex:** Removed `scrollOffset`/`maxScroll`/fixed row height/manual rendering loop. Rows are measured `TableCardRow`s inside `TableScrollArea`, with Re-inscribe/Forget buttons in the trailing action column; re-inscribe name dialog, forget confirmation, disabled states, texts, and payloads unchanged.
- **Grimoire:** Migrated to `TableScrollArea` and measured card rows. Preserved attuned-first sorting, active card colors, voice/keyboard stats selection, trial lines, mutation locked/ready/chosen lines, mutation-option buttons/enablement, rename/delete/record/attune payloads, and dialogs.
- **Research:** Known-Words summary and recipe cards are measured widgets inside `TableScrollArea`; summary height derives from the same wrapped lines rendered, material lines are measured, and Research buttons sit in the card action column. Parent/status/Aether/materials text and `ResearchC2S` payload unchanged.
- **Upgrade:** Intro/requirements/rank/material/status lines and the Upgrade button are inside a measured card layout in `TableScrollArea`, removing the old `contentBottom() - 24` anchoring so text cannot collide at short heights. `TableUpgradeC2S.INSTANCE` and `canUpgrade()` state preserved.
- **Guide:** All four step cards are in a measured `TableScrollArea`; removed early returns so step 4 is reachable by scrolling at minimum height. Status logic, local profile check, voice/keyboard hint, and card styling preserved.
- **Shared/cleanup:** Added `TableTextBlock` (measure-once wrapped/fitted lines used by both height and paint), `TableCards` (padded card panel + custom-renderer panel), and made `TableCardRow` a `Layout` that stacks directly under `LinearLayout`. Removed legacy per-tab `buildWidgets`/`render`/`mouseScrolled` hooks, wheel-triggered rebuilds, and unused `ArcaneTableScreen` content geometry getters. All tabs build eagerly on shell rebuilds; Forge preview requests now run only when Forge activates; footer Inscribe visibility/state updates in place.

### Phase 4 — Verification, docs, and checkpoint

- **Automated gates (Pass):**
  - `JAVA_HOME=~/.local/jdk25 ./gradlew build test` → `BUILD SUCCESSFUL`.
  - `./gradlew test` → 129/129 JUnit tests passed, including `TableLayoutTest`, `CastPayloadCodecTest`, and all balance/domain tests. `TableLayoutTest` covers `320×240`, `427×240`, `640×360`, `854×480`, `1280×720`, and `1920×1080` pure shell/Forge-region bounds, clamping, grid wrapping, and scroll reserve.
  - `git diff --check` → clean.
  - `python3 scripts/phase5-selftest.py` → dedicated-server Phase 5 table selftest passed **42 checks**; script restored ignored `run/server.properties` and `run/config/voicesorcery/server.json` afterward.
  - Client startup smoke with `JAVA_TOOL_OPTIONS=-Dvoicesorcery.tableDebugFixture=true ./gradlew runClient` reached `VoiceSorcery client initializing` with no VoiceSorcery exception (window closed after smoke timeout).
- **Scope/version:** No version bump; `gradle.properties` remains `0.1.2` and `build/libs/voicesorcery-0.1.2.jar` remains the release artifact. No server, network, gameplay, config, registry, save, or mixin files were modified; changes are under `src/client/java/dev/voicesorcery/client/ui/` plus `src/test/java/dev/voicesorcery/client/ui/TableLayoutTest.java` and docs.
- **Manual client verification matrix (Pending — not executed in this non-interactive environment):** Requires `./gradlew runClient` with a world containing multiple Codex/Grimoire pages, Research recipes, and Forge fixture Words (`JAVA_TOOL_OPTIONS=-Dvoicesorcery.tableDebugFixture=true ./gradlew runClient`; property off in normal launches). To complete: verify logical sizes/scales covering `320×240`, `427×240`, `640×360`, `854×480`, `1280×720`/`1920×1080` at at least two GUI scales, resizing across the Forge 560 px breakpoint; wheel/scrollbar dragging and partial-row clicks on all tabs; fixture wrapping/scroll with 12+ entries per Forge category; dialogs, Escape/Close, numeric keys 1–6, tab focus/narration, loading/blocked/first-attunement states, and preview/Inscribe behavior. Do not mark the prerequisite fully complete until this matrix passes.

### Files changed for Phases 3–4

- `src/client/java/dev/voicesorcery/client/ui/CodexTab.java`
- `src/client/java/dev/voicesorcery/client/ui/GrimoireTab.java`
- `src/client/java/dev/voicesorcery/client/ui/ResearchTab.java`
- `src/client/java/dev/voicesorcery/client/ui/UpgradeTab.java`
- `src/client/java/dev/voicesorcery/client/ui/GuideTab.java`
- `src/client/java/dev/voicesorcery/client/ui/ForgeTab.java`
- `src/client/java/dev/voicesorcery/client/ui/TableTab.java`
- `src/client/java/dev/voicesorcery/client/ui/ArcaneTableScreen.java`
- `src/client/java/dev/voicesorcery/client/ui/widgets/TableCardRow.java`
- `src/client/java/dev/voicesorcery/client/ui/widgets/TableTextBlock.java`
- `src/client/java/dev/voicesorcery/client/ui/widgets/TableCards.java`
- `src/test/java/dev/voicesorcery/client/ui/TableLayoutTest.java`
- `PROGRESS.md`, `docs/test-report.md`

## v0.1.4 — Delivery and Modifiers

- Scope delivered from [`plan.md`](plan.md) Phases 1–5 (Phases 1–4 were already in the working tree; Phase 5 completed verification, docs, version bump, and release checkpoint).
- **Catalogue and progression:** 15 Words (5 Forms: Flick, Ward, Blink, Beam, Cone; 6 Effects: Ember, Gale, Rime, Shock, Rend, Quake; 4 Modifiers: Chain, Pierce, Detonate, Split), 11 research recipes (Beam, Cone, Quake, Chain, Pierce, Detonate appended), 12 mutations (Quake pair Aftershock/Concussion appended; existing `shock_chain` id/behavior unchanged with UI display "Shock Chain"), 12 trials (Beam/Cone/Quake trial definitions appended; existing v0.1.3 page trial selections pinned unchanged), new spoken vocabulary (`beam`, `cone`, `quake`, `pierce`, `detonate`, `aftershock`, `concussion`), and localization/damage-type resources (`voicesorcery:quake`, `death.attack.voicesorcery.quake`, error/metric keys).
- **Metadata, caps, conflicts:** `FormWord` carries `projectileProducing` and `compatibleModifiers` as the single applicability source (Flick: Split/Pierce/Chain/Detonate; Ward: Chain/Detonate; Blink: Chain/Detonate; Beam: Pierce/Chain/Detonate; Cone: Chain); `ModifierWord.allowedForms` removed. `BlueprintError` adds `MODIFIER_LIMIT_EXCEEDED` and `MODIFIER_CONFLICT` (Split vs Pierce/Chain/Detonate; `shock_chain` mutation vs `chain` modifier; Flare+Detonate allowed additively); `BlueprintValidator` takes effective max modifiers from config (`maxModifiersPerBlueprint` default/hard 2). Config adds additive/clamped `caps` (`maxConeTargets` 6/16, `maxPierceTargets` 3/5, `maxDetonateTargets` 8/16, `maxPendingAftershocks` 128/256) and `spells` fields for Beam/Cone/Quake/Chain/Pierce/Detonate (`beamRanges`, `beamHitRadius`, `coneRanges`, `coneHalfAnglesDegrees`, `flareConeHalfAngleBonusDegrees`, `quake*` including Aftershock pull strength/ticks and Concussion stagger/Weakness ticks with Quake knockback `1.25`/`0.15` below Gale, `maxAreaRadius` 8/16, `chainRange`/`chainMaxJumps`/`chainFalloff`, `pierceFalloff`, `detonateBonusRadius`), plus Beam/Cone cooldown bases (30/35) and Quake area factor 2; schema remains `1` and old config values are preserved.
- **Delivery and modifiers:** new `spell/CastHits` per-cast bounded UUID guard threaded through `SpellContext`; pure `spell/geometry/{BeamGeometry,ConeGeometry,QuakePulse}`; runtime `BeamForm`/`ConeForm` with loaded-chunk-safe rays/LOS, candidate/target caps, deterministic distance+UUID order, and single-primary-target rule; `QuakeEffect` physical damage with light knockback (Gale/Gust remain primary knockback tools), stagger, and Concussion extended stagger + Weakness merges preserving stronger/longer existing control; bounded `PendingPulseService` for one two-stage Aftershock sequence (implosion pull, then delayed pulse at 60% potency) with cap/expiry and death/logout/unload/reset/server-stop cleanup. General `ChainModifier` (deterministic LOS hops, falloff, excludes same-delivery targets, no recursion), `PierceModifier` (Flick/Beam capped pass-through with falloff), `DetonateModifier` (impact burst + shared capped `areaRadius`), and metadata-driven Split preserving exact v0.1.3 Flick behavior/no recursive split. Existing Shock mutation chain keeps old config/formula/primary-only trigger.
- **Preview/UI/feedback:** pure `balance/PreviewMetrics` (max targets, area footprint, expected nominal total damage with caps/falloff/Aftershock potency; excludes DoT/conditional/control-only/armor/immunity); `ForgePreviewS2C` appends `maxTargets`, `areaBlocks`, `expectedTotalDamage`; `TableRequestHandler`/`PreviewPanel` render localized wrapped metric line with updated height math; `CostModel` summaries cover new Words; `ForgeTab` uses a `LinkedHashSet<Identifier>` for multi-modifier chips with unknown/unlearned filtering; `TableDebugFixtures`/`TableLayoutTest` cover 15 Words; `SpellFeedback`/`ParticleTrails` add Beam/Cone/Quake/Chain/Detonate cues and Quake impact mapping.
- **Tests/self-tests:** new unit suites `BeamGeometryTest`, `ConeGeometryTest`, `QuakeEffectTest`, `QuakePulseTest`, `CastHitsTest`, `ChainModifierTest`, `PierceModifierTest`, `DetonateModifierTest`, `ModifierRulesTest`, `PreviewMetricsTest`, `RadialMenuLayoutTest` plus updated v0.1.4 catalogue/config/codec/validator/balance/policy tests. New `debug/Phase9SelfTest` + `scripts/phase9-selftest.py`; Phase 3/4/5/6/8 selftests and `CastStressTest`/`phase7-stress.py` updated for Beam/Cone/Quake/modifiers/pulses while retaining old-page checks.
- **Verification evidence (2026-12-19):** `./gradlew build test` passed **220/220** JUnit tests across 43 suites; `git diff --check` clean; dedicated-server selftests passed sequentially: Phase 3 `35`, Phase 4 `88`, Phase 5 `51`, Phase 6 `62`, Phase 8 `35`, Phase 9 `56` checks; Phase 7 stress (30 s, 8 casters) passed `13` checks (`castsCompleted=173`, `maxActiveStatuses=3`, `maxPendingPulses=2`, `avgTickMs=1.61`, zero leaked sessions/projectiles/pulses/statuses). All scripts verified no client entrypoint loaded on the dedicated server and restored ignored run config/properties. Release `build/libs/voicesorcery-0.1.4.jar` present (`fabric.mod.json` version `0.1.4`, 2,050,130 bytes, SHA-256 `bd51a7b2319352323f575156505c92df0b0c6c596e96ce8c772be935bc9b0f41`). Existing ignored `run/config/voicesorcery/server.json` custom values were preserved and restored; regenerate config for release defaults. Existing config/blueprint/progress schemas and old v0.1.3 pages/signatures/casts remain unchanged; only `ForgePreviewS2C` appends three fields and clients/servers must match versions.

### v0.1.4 post-release balance revision (2026-12-19)

- **Gale vs Quake knockback:** Quake knockback defaults lowered from `3.0`/`0.4` to `1.25`/`0.15` so Gale (`2.0`/`0.35`) and Gust (`2.7` horizontal) remain clearly stronger knockback choices.
- **Aftershock:** two-stage pending pulse now applies a bounded deterministic implosion pull toward the stored pulse center at the delay tick, then resolves the delayed second pulse `quakeAftershockPullTicks` (`4`) ticks later at `quakeAftershockPotency` (`0.6`). Added clamped `quakeAftershockPullStrength` (`1.0`, `0..3`) and `quakeAftershockPullTicks` (`4`, `1..20`); same pending cap/lifecycle cleanup and loaded-only LOS/candidate/target caps.
- **Fault Line → Concussion:** replaced the quake directional corridor mutation/geometry with `voicesorcery:concussion` (Weight delta `1`): Quake applications add `quakeConcussionBonusStaggerTicks` (`20`, `0..60`) to stagger and apply Weakness for `quakeConcussionWeaknessTicks` (`60`, `0..200`), scaled by control and merged without shortening/weakening stronger/longer existing Slowness/Weakness. Removed `FaultLineGeometry`, `quakeFaultLineLengths`/`quakeFaultLineWidth`, Fault Line localization/preview wording, and updated spoken vocabulary (`concussion` replaces `fault`/`line`).
- **Detonate block-impact fix (2026-12-19):** area bursts centered on a struck block surface now back their LOS origin slightly out along the incoming cast path before checking sight, so Flick/Beam Detonate bursts no longer self-occlude against the struck block when hitting a target beside it; intervening walls still block targets behind them. Added Phase 9 regressions for both cases.

## v0.1.3 — Damage Diversity

### Post-release balance correction (2026-12-19)

Playtest feedback reported that Aether costs regenerated too quickly and that an Adept basic Shock one-shot a regular zombie. The defaults in `BalanceDefaults` / `ServerConfig` were corrected:

- Restored original plan cost/time formulas: Aether `5/Weight` (was `2`), channel `10 + 3/Weight` (was `10 + 2/Weight`), cooldown form base `+ 5/Weight` (was `base + 4/Weight`), Aether regen `4/s` after `40` ticks (`2 s`) (was `6/s` after `20` ticks / `1 s`). Repeated casting is net-negative per cycle; base Apprentice Flick + Ember costs `15` Aether and completes 9 casts / 75 damage (~2.5 DPS) in the 30 s simulation instead of self-sustaining.
- Flattened default direct damage scaling to `1.0×` for both Apprentice and Adept (`wandPower` damage `1.00`/`1.00`, was `0.875`/`2.00`) and set `focusDamageBonusPerPoint` to `0.0` (was `0.35`). Focus still raises control (`+0.10`/point), and Adept keeps `1.50` control plus larger Weight/Aether/page capacity. Basic Shock is now `10` damage (`5` hearts) on both tiers instead of a `20`-damage Adept zombie one-shot; Overload raises only the primary hit to `16`. Ember direct damage was lowered from `8.0` to `5.0` so base Flick + Ember (`5` direct + `4` burn nominal) matches base Flick + Rend (`5` direct + bleed, `8.75` nominal single-stack total) at 3 casts per basic zombie; both kill at the same 127-tick cast completion, while Rend scales ahead in longer fights via bleed stacks. Rime direct cold damage was raised from `2.0` to `4.0` (2 hearts) so the control Effect contributes meaningful damage without altering slow/freeze durations: base Apprentice Flick + Rime now kills a 20 HP zombie in 5 casts (~11.8 s) instead of missing a 30 s kill at the old value, and Frostbite on an already-controlled target deals `7.0`. Servers can still opt into scaling through the existing config fields.
- Updated unit/benchmark tests (`CostModelTest`, `BalanceBudgetTest`, `SpellPowerTest`, `EffectScalingTest`, `ShockEffectTest`, `RendEffectTest`, config default/merge tests), selftests (Phase 3/5/6 tier-focus assertions now verify flat direct damage plus rising control/burn), README, `docs/server-setup.md`, `docs/playtest-notes.md`, and `docs/test-report.md`. Existing config files preserve old values additively; regenerate `config/voicesorcery/server.json` to receive the new defaults.
- **Correction verification (2026-12-19):** `./gradlew build test` passed **158/158** JUnit tests; `git diff --check` clean; dedicated-server selftests passed: Phase 3 `32`, Phase 4 `76`, Phase 5 `46`, Phase 6 `56`, Phase 8 `33`; Phase 7 stress (30 s, 8 casters) passed `11` checks (`castsCompleted=182`, `maxActiveStatuses=3`, `avgTickMs=1.73`, zero leaked sessions/projectiles/statuses).

- Scope delivered from [`plan.md`](plan.md) Phases 4–6 (Phases 1–3 were already in the working tree: damage types/tags, `DamageService`, Rime rework, Shock with Chain/Overload, config/research/mutation/trial/voice catalogue entries).
- **Rend + bounded status service (Phase 4):** new `spell/effects/RendEffect.java`, `spell/status/StatusMath.java` (pure stack/expiry/pulse/sunder rules), and `spell/status/CombatStatusService.java`. Direct impact uses `voicesorcery:impact` through `DamageService`; live-target bleed stacks/pulses use `voicesorcery:rend` (armor bypassing) with capped stacks/durations/cadence; Deep Cut scales per-stack damage and adds duration; Sunder applies a fixed-id transient `Attributes.ARMOR` modifier (`voicesorcery:sunder_armor`, `ADD_MULTIPLIED_TOTAL`, `-sunderArmorReduction`; the 1.21.11 API uses an `Identifier` modifier id rather than a UUID) and restores armor on expiry/cleanup. Statuses resolve loaded `ServerLevel.getEntity` only, cap active entries/stacks, and clean up on target/caster death, logout, entity unload, entity load guard, server stop, and `CastService.reset`; `CastService.tick` drives status ticks.
- **Progression/preview/self-tests (Phase 5):** `SpellEffects` registers Rend; Forge/Grimoire/Research automatically expose 9 Words, 5 research recipes, both mutation options per new Effect, and existing responsive scroll layouts. Phase 4 selftest updated for five research recipes/final 9 Words/updated Aether expectations; Phase 5 selftest updated for five recipes and adds Shock/Rend forging, both mutation offers, mutation selection, and Shock Weight-cap behavior; Phase 3/6 matrices include Shock and Rend across Flick/Ward/Blink (with Adept wand where weight 7 requires it); `CastStressTest` rotation includes Shock/Rend Overload/Chain/Deep Cut/Sunder pages, tracks max active statuses, drains past bleed expiry, and asserts no leaked statuses; new `debug/Phase8SelfTest.java` + `scripts/phase8-selftest.py` + `debugCommands` `phase8selftest` cover fire-immune Ember/Shock/Rime/Rend behavior, armored/boss profiles, Deep Chill vs conditional Frostbite, Overload/Chain bounds, Rend stacks/expiry/Deep Cut/Sunder restore, status caps and lifecycle cleanup, no orphan chunk loading, and immunity/resistance feedback keys.
- **Unit coverage added/updated:** `RendEffectTest`, `StatusMathTest`, `StatusPolicyTest` (deterministic/no-random, no chunk-load/block-scan, no hard-coded mob ids in production spell/balance code), extended `BalanceBudgetTest` (normal/fire-immune/armored/boss profiles; fire-immune zero Ember damage with positive competitive Shock/Rend/Rime kills; distinct mutation roles; existing Ember benchmarks unchanged), and new-v0.1.3 blueprint round-trip coverage in `BlueprintCodecTest`. No blueprint/progress schema bump and no network protocol field growth.
- **Docs/release (Phase 6):** `gradle.properties` bumped to `0.1.3`; README, `docs/server-setup.md` (new defaults/clamps/caps/status lifecycle, `frostbiteBonusDamage` conditional semantics and old-config caveat), `docs/playtest-notes.md` (manual damage-diversity checklist), `roadmap.md` status, and PROGRESS updated; release jar `build/libs/voicesorcery-0.1.3.jar`.
- **Verification evidence (2026-12-19):** `./gradlew build test` passed **158** JUnit tests; `git diff --check` clean; dedicated-server selftests passed sequentially: Phase 3 `32` checks, Phase 4 `76`, Phase 5 `46`, Phase 6 `56`, Phase 8 `33`; default 30 s / 8-caster Phase 7 stress passed `11` checks (`castsCompleted=182`, `maxActiveStatuses=3`, `avgTickMs=1.96`, zero leaked sessions/projectiles/statuses). All scripts verified no client entrypoint loaded on the dedicated server and restored ignored run config/properties afterward. `build/libs/voicesorcery-0.1.3.jar` present. Old custom `run/config/voicesorcery/server.json` values (Ember 4.0, Rime 1.0, Gale 0.8) were preserved during selftests and restored; regenerate config for release defaults. Existing Ember/Gale/Rime page weights/signatures remain schema-1 compatible; only Rime behavior was intentionally reworked.

### Cross-release Word checklist — Shock / Rend / Rime (v0.1.3)

| Word | Role | Weakness | Cross-Word interactions (3+) | Damage/tag | Mutations / trials / research / voice |
|---|---|---|---|---|---|
| Rime (reworked) | Cold control: Slow/Freeze; Deep Chill extends both | Low direct damage; Frostbite needs prior control; armor reduces cold hit | Flick slows at range; Ward retaliation slows/freezes melee attackers; Blink arrival bursts/controls; Split spreads Slow; combo after another caster's control | `voicesorcery:rime`, `minecraft:is_freezing`; armor applies; Frostbite conditional shatter bonus | Deep Chill +40 slow / +30 freeze ticks; Frostbite +3 cold only on pre-controlled targets; existing Slow trial/research/voice unchanged; 5-recipe research list |
| Shock | Instant non-fire burst; Overload bursts one target; Chain spreads with falloff | Higher Weight/Aether/cooldown; no lingering damage; Chain capped/falls off and cannot recurse from area/jumped targets | Flick direct hit; Ward retaliation; Blink arrival area; Split child bursts; Chain from Flick/Ward primary hit only | `voicesorcery:shock`, `minecraft:is_lightning` + `minecraft:bypasses_armor`; Resistance still applies | Chain / Overload Weight deltas 1/2; `shock_hostile` trial + `kill_hostile`; Gale-parent research (lightning rod + 2 amethyst shards, 25 Aether); spoken names include shock/chain/overload |
| Rend | Physical impact + stacking bleed; Deep Cut ramps bleed; Sunder breaks armor | Delayed damage; needs repeated hits; bleed expires/cleans up; impact respects armor | Flick repeated hits stack bleed; Ward melee retaliation starts bleed; Blink arrival bleed/armor break; Split stacks bleed; Sunder helps physical follow-up and allies | `voicesorcery:impact` direct (armor applies) + `voicesorcery:rend` bleed (`bypasses_armor`) | Deep Cut ×1.5 bleed +20 ticks; Sunder 25% transient armor break 120 ticks; `bleed_hostile` trial + `kill_hostile`; Flick-parent research (iron ingot + 2 flint, 25 Aether); spoken names include rend/deep/cut/sunder |

## v0.1.2 — PvE Spell Effectiveness

- Scope delivered from [`plan.md`](plan.md) Phases 1–6 (Phases 1–4 were already checked in the working tree, Phases 5–6 completed here).
- No blueprint schema/signature, player-save, config-schema, cost/Aether/channel/cooldown/weight, PvP default, or randomness behavior changed; config additions are additive and old values survive deep merge.
- Release jar: `build/libs/voicesorcery-0.1.2.jar`.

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
| 2026-12-19 | v0.1.2 Phases 5–6 (PvE Spell Effectiveness) | Complete | Forge preview power protocol/UI, 122 unit tests, Phase 3–7 world selftests (23/74/42/44/9 checks) pass on generated defaults, docs/version bumped to 0.1.2, release jar built. |
| 2026-12-19 | Arcane Table UI prerequisite Phases 3–4 | Phase 3 complete; Phase 4 automated gates pass, manual UI matrix pending | Five non-Forge tabs migrated to measured `TableScrollArea` cards; shared text/card helpers; 129 unit tests + 42-check Phase 5 selftest pass; no version/network/gameplay changes; manual client matrix not executed in this non-interactive environment. |
| 2026-12-19 | v0.1.3 Phases 4–6 (Damage Diversity) | Complete | Rend effect + bounded bleed/Sunder status service with full lifecycle cleanup; Phase 3–8 world selftests (32/76/46/56/33 checks) and 11-check stress pass; 158 JUnit tests; docs/version bumped to 0.1.3; release jar built. |
| 2026-12-19 | v0.1.4 Phases 1–5 (Delivery and Modifiers) | Complete | Beam/Cone/Quake + Aftershock/Concussion + Chain/Pierce/Detonate/generalized Split, metadata/caps/conflicts, preview metrics/Forge UI, 15 Words/11 recipes/12 mutations/12 trials; Phase 3–9 selftests (35/88/51/62/35/53 checks) and 13-check stress pass; 220 JUnit tests; docs/version bumped to 0.1.4; release jar built, committed and tagged `v0.1.4`. |

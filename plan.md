# VoiceSorcery v0.1.3 — Damage Diversity Implementation Plan

> **Status:** planned.
> **Baseline:** working tree at `gradle.properties` version `0.1.2`, Minecraft
> `1.21.11`, Fabric Loader `0.20.1`, Fabric API `0.141.7+1.21.11`.

## 1. Objective and scope

**Theme:** Ember must not be the only practical damage answer. Fire immunity
stays meaningful because other damage paths exist.

**Done means:**

- Rime deals a dedicated **cold** damage type, keeps Slow/Freeze as its
  identity, Deep Chill strengthens both control effects, and Frostbite is a
  conditional damage payoff against already slowed/frozen targets.
- **Shock** is an instant, non-fire lightning/arcane burst with higher cost and
  cooldown than basic Ember, no lingering damage, and the mutations **Chain**
  and **Overload**.
- **Rend** deals physical impact damage plus a bounded stacking **bleed** and
  the mutations **Deep Cut** (stronger bleed) and **Sunder** (armor break),
  rewarding repeated hits and working against armored/fire-immune targets.
- Damage types/tags are data-driven; a bounded server-side status service
  ticks bleed and armor break with caps, expiry, and lifecycle cleanup, never
  loading chunks.
- Immunity and resistance produce clear combat feedback.
- Research, trials, mutations, previews, localization, debug self-tests, and
  voice-distinct names cover Shock/Rend and updated Rime.
- The Forge flow remains Form + Effect + Modifier structurally; the Word
  catalogue simply grows from 7 to 9.

### Out of scope (do not add in v0.1.3)

- New Forms (`Beam`, `Cone`, `Quake`), new Modifier Words, generalized
  `Chain`/`Pierce`/`Detonate`/`Split`, graph/compiler work, advanced authoring,
  Vortex, Shout, proficiency, Master's Wand, or LLM authoring.
- PvP balance tuning beyond preserving existing targeting/PvP scaling rules.
- Changing blueprint schema/signatures, player progress schema, or existing
  Rime page weights/signatures.
- Any RNG, random spread/target choice/proc/crit, or hard-coded mob IDs.

---

## 2. Current tree anchors (2026-12-19 inspection)

Use these as starting points; inspect the live tree before editing.

- Words/progression: `word/WordRegistry.java`, `word/EffectWord.java`,
  `research/ResearchRecipe.java`, `research/ResearchService.java`,
  `progression/MutationRegistry.java`, `progression/MutationService.java`,
  `progression/TrialDefinition.java`, `progression/TrialService.java`.
- Spell execution: `spell/CastService.java`, `spell/SpellExecutor.java`,
  `spell/SpellContext.java`, `spell/EffectApplier.java`,
  `spell/effects/{SpellEffect,SpellEffects,EmberEffect,GaleEffect,RimeEffect}.java`,
  `spell/FlickProjectile.java`, `spell/forms/{FlickForm,WardForm,BlinkForm}.java`,
  `spell/WardManager.java`, `spell/EffectScheduler.java`,
  `spell/SpellFeedback.java`.
- Damage/config: `registry/ModDamageTypes.java`,
  `config/ServerConfig.java`, `balance/{BalanceDefaults,CostModel,SpellPower}.java`.
- Network/client feedback: `network/SpellFeedbackS2C.java`,
  `client/render/ParticleTrails.java`, `registry/ModSounds.java`,
  `assets/voicesorcery/sounds.json`, `assets/voicesorcery/lang/en_us.json`.
- Persistence/codec: `progression/{PlayerProgress,ProgressCodec,GrimoirePage}.java`,
  `blueprint/{Blueprint,BlueprintCodec,BlueprintValidator,SpellSignature}.java`.
- Tests/tooling: `src/test/java/dev/voicesorcery/**`, `debug/Phase{3,4,5,6}SelfTest.java`,
  `debug/CastStressTest.java`, `debug/TestDummyPlayer.java`, `debug/TestZombie.java`,
  `command/DebugCommands.java`, `scripts/phase{3,4,5,6}-selftest.py`,
  `scripts/phase7-stress.py`.
- Existing Rime already has `deepChillBonusSlowTicks = 40` and
  `frostbiteBonusDamage = 3.0`, but uses `indirectMagic` and unconditional
  Frostbite damage; v0.1.3 reworks those semantics and the damage type.
- Existing tests pin counts/defaults that must change: 7 Words, 6 mutations,
  3 research recipes, Rime's magic damage/Frostbite formula, `en_us` keys,
  `BalanceDefaultsTest`, `WordRegistryTest`, `MutationRegistryTest`,
  `TrialSelectionTest`, `SpokenNamesTest`, `ServerConfigDefaultsTest`,
  `ServerConfigMergeTest`, Phase 4/5/6 self-tests.

---

## 3. Settled design decisions

### 3.1 Damage types and vanilla tags

All spell damage goes through a common damage service using registry damage
types in `data/voicesorcery/damage_type/`:

| Kind | Registry id | Vanilla tags | Armor behavior | Used by |
|---|---|---|---|---|
| Fire | `voicesorcery:ember` (existing) | `minecraft:is_fire` | Armor applies to direct hit; vanilla fire ticks handle burn | Ember |
| Cold | `voicesorcery:rime` | `minecraft:is_freezing` | Armor applies | Rime direct hit, Frostbite shatter |
| Shock | `voicesorcery:shock` | `minecraft:is_lightning`, `minecraft:bypasses_armor` | Ignores armor; Resistance effect still applies | Shock direct hit, Chain jumps |
| Bleed | `voicesorcery:rend` | `minecraft:bypasses_armor` | Ignores armor | Rend bleed pulses |
| Impact | `voicesorcery:impact` | none (physical impact) | Armor applies | Rend direct hit |

- Add `data/voicesorcery/damage_type/{rime,shock,rend,impact}.json` with
  `message_id` `voicesorcery.<kind>`, `exhaustion: 0.0`, `scaling: "never"`.
- Add/extend tag files under `data/minecraft/tags/damage_type/`:
  `is_freezing.json` adds `voicesorcery:rime`; `is_lightning.json` adds
  `voicesorcery:shock`; `bypasses_armor.json` adds `voicesorcery:shock` and
  `voicesorcery:rend`; `is_fire.json` keeps `voicesorcery:ember` only.
- `ModDamageTypes` gets `RIME`, `SHOCK`, `REND`, `IMPACT` keys and
  `rime/shock/rend/impact(ServerLevel, @Nullable Entity)` helpers plus a
  generic `source(ServerLevel, ResourceKey<DamageType>, @Nullable Entity)`.
  Keep `ember(...)` behavior/signature unchanged.
- Do not hard-code mob IDs or class names in production damage/status code;
  use `DamageTypeTags`, `Entity.fireImmune()`, `isInvulnerableTo(level, source)`,
  armor/attributes, and applicable effects.
- Add death-message keys in `en_us.json` for `voicesorcery.rime`,
  `voicesorcery.shock`, `voicesorcery.rend`, `voicesorcery.impact`.

### 3.2 Shared damage service and feedback

Add `spell/damage/DamageService.java` (or `spell/DamageService.java`) with:

```java
public enum DamageOutcome { APPLIED, RESISTED, IMMUNE, IGNORED }
public static DamageOutcome apply(
    SpellContext context, LivingEntity target, ResourceKey<DamageType> type, double amount)
```

Rules:

- Reject invalid/dead/spectator targets and non-finite or `<= 0` amounts as
  `IGNORED`.
- Build the `DamageSource` via `ModDamageTypes.source(...)`; check immunity
  first using `target.isInvulnerableTo(level, source)` and
  `target.fireImmune() && source.is(DamageTypeTags.IS_FIRE)`. Return `IMMUNE`
  without calling `hurtServer`.
- Call `target.hurtServer(level, source, (float) amount)`. Classify `RESISTED`
  when the hit landed but armor or Resistance effect applies (use
  `target.getArmorValue() > 0 && !source.is(DamageTypeTags.BYPASSES_ARMOR)` or
  `MobEffects.DAMAGE_RESISTANCE` without bypass); otherwise `APPLIED`.
  Do not classify i-frame rejects as immunity/resistance; only emit feedback
  for real immunity/resistance.
- Emit feedback through `SpellFeedback`: action-bar message to the caster only
  (`player.displayClientMessage(Component.translatable(...), true)`) with keys
  `voicesorcery.combat.immune` / `voicesorcery.combat.resisted` (optionally
  effect-specific detail), plus a bounded nearby `SpellFeedbackS2C` cue
  (`damage_immune`, `damage_resisted`) for particles/sound. Never send
  authority/failure state that changes gameplay; feedback failure must be
  caught/logged like existing `SpellFeedback.send`.
- Migrate `EmberEffect` and reworked `RimeEffect` to use this service; add
  world/unit coverage for `IMMUNE` (fire target vs Ember) and `RESISTED`
  (armored/Resistance target).

### 3.3 Rime rework

Keep config field names for compatibility and add one additive field:

- `rimeDamage = 2.0` (cold), `rimeSlowTicks = 80`, `rimeFreezeTicks = 60`,
  `rimeSlowAmplifier = 0`.
- `deepChillBonusSlowTicks = 40` (existing), new
  `deepChillBonusFreezeTicks = 30`.
- `frostbiteBonusDamage = 3.0` (existing field, **new conditional meaning**:
  shatter bonus on already-controlled targets).

Formulas (`RimeEffect.scaled(spells, power, scaling, deepChill, frostbite, targetControlled)`):

```
targetControlled = target already has Slowness OR target.getTicksFrozen() > 0
                   (computed BEFORE this hit applies its own slow/freeze)

baseDamage = rimeDamage + (frostbite && targetControlled ? frostbiteBonusDamage : 0)
damage     = baseDamage * power.damage() * scaling.damageScale()

baseSlow   = rimeSlowTicks   + (deepChill ? deepChillBonusSlowTicks : 0)
baseFreeze = rimeFreezeTicks + (deepChill ? deepChillBonusFreezeTicks : 0)
slowTicks   = round(baseSlow   * power.control() * scaling.controlScale())
freezeTicks = round(baseFreeze * power.control() * scaling.controlScale())
```

- Clamp scaled slow/freeze to the existing safe ceiling (1200 ticks).
- Apply cold damage via `ModDamageTypes.rime`; then Slow and `setTicksFrozen`
  using existing vanilla mechanics. Fire-immune targets take normal cold damage.
- Deep Chill description: "Slow +2 s and Freeze +1.5 s"; Frostbite description:
  "+3 cold damage to already slowed or frozen targets". Update preview text and
  docs; existing Rime pages remain valid and keep their blueprint signature.

### 3.4 Shock and mutations

- Register `WordRegistry.SHOCK_WORD` as an **Effect** Word, `Source.RESEARCH`,
  `defaultWeight = 3` (higher than Ember's 2, so existing Weight-driven
  Aether/channel/cooldown formulas make Shock cost more and cool down longer
  than Ember with the same Form/dials). No new cost formula or WandTier.
- Config fields in `ServerConfig.Spells`:
  - `shockDamage = 10.0`
  - `overloadDamageMultiplier = 1.6`
  - `shockChainRange = 6.0`
  - `shockChainMaxJumps = 2` (hard cap 4; config clamp `0..4`)
  - `shockChainFalloff = 0.65` (clamp `0.1..1.0`)
- Base `ShockEffect.scaled(spells, power, scaling, overload)`:
  ```
  base = shockDamage * power.damage() * scaling.damageScale()
  overloadDamage = base * overloadDamageMultiplier (primary target only)
  ```
  Instant damage only; no burn/bleed/slow/lingering effect. Uses
  `ModDamageTypes.shock` through `DamageService`.
- **Chain** mutation (`OVERLOAD` and `SHOCK_CHAIN` are mutually exclusive Rank 1
  choices):
  - Only triggers from a primary direct hit (`EffectApplier.applyTo(..., true)`
    from Flick projectile direct hit or Ward retaliation); area bursts and
    Blink arrival pass `false` and never recursively chain. Split children are
    separate primary hits and obey the same bounded rule.
  - After applying primary Shock damage, jump up to `min(shockChainMaxJumps, 4)`
    times to the nearest eligible targets from the previous target/impact point
    within `shockChainRange`, using deterministic ordering by
    `(distanceSquared ascending, entity UUID)`; evaluate at most
    `caps.maxCandidateEntitiesPerHit` candidates per jump, require
    `SpellTargeting.isEligible` and bounded line-of-sight, exclude the primary
    target, already-chained targets, and (when the cast has a nonzero size
    radius) targets inside the area radius so area + chain never double-hit.
  - Hop `h` (1-based) damage = `shockDamage * pow(shockChainFalloff, h) *
    power.damage() * targetScaling.damageScale()`; resolve scaling per target
    so PvP/friendly-fire rules hold. Cap recursion: jumped targets never jump
    again.
  - Record `TrialService.recordEffectApplied` for each jumped target like a
    normal Effect hit; emit `SpellFeedback` cue for chains.
- **Overload** mutation: only the primary hit gets `overloadDamageMultiplier`;
  area secondary targets get base Shock damage. No chains, no residual effect.
- IDs: `voicesorcery:shock_chain` (display "Chain", weight delta 1; avoid
  colliding with the future v0.1.4 `voicesorcery:chain` Modifier),
  `voicesorcery:overload` (display "Overload", weight delta 2).
- Add `SpellEffect.applyPrimary(...)` default method delegating to `apply(...)`;
  `EffectApplier` gains a primary-aware overload; existing effects keep current
  behavior. `ShockEffect` overrides `applyPrimary` for Chain/Overload.

### 3.5 Rend, bleed, and Sunder

- Register `WordRegistry.REND_WORD` as an **Effect** Word, `Source.RESEARCH`,
  `defaultWeight = 2`.
- Config fields in `ServerConfig.Spells`:
  - `rendDamage = 5.0` (physical impact direct hit; armor applies)
  - `rendBleedDamagePerStack = 0.75` (per pulse per stack)
  - `rendBleedIntervalTicks = 20` (clamp `10..100`)
  - `rendBleedDurationTicks = 100` (clamp `20..600`)
  - `rendBleedMaxDurationTicks = 200` (clamp `20..1200`, always `>= duration`)
  - `deepCutBleedMultiplier = 1.5` (clamp `1.0..3.0`)
  - `deepCutBonusDurationTicks = 20`
  - `sunderArmorReduction = 0.25` (fraction, clamp `0.0..0.8`)
  - `sunderDurationTicks = 120` (clamp `20..1200`)
- Config caps: add `Caps.maxBleedStacksPerTarget = 5` (hard cap 8, clamp
  `1..8`), `Caps.maxActiveStatuses = 256` (hard cap 512, clamp `1..512`).
- **Direct hit:** `Impact` physical damage = `rendDamage * power.damage() *
  scaling.damageScale()` through `DamageService`/`ModDamageTypes.impact`.
  If target remains alive, apply one bleed stack and (with Sunder) armor break.
- **Bleed stack math** (pure helper in `RendEffect`/`BleedMath` for unit tests):
  - On each Rend application: `stacks = min(stacks + 1, maxBleedStacks)`;
    `perStackDamage = rendBleedDamagePerStack * (deepCut ?
    deepCutBleedMultiplier : 1) * power.damage() * scaling.damageScale()`;
    `nextExpiry = min(now + rendBleedMaxDurationTicks, max(currentExpiry, now)
    + rendBleedDurationTicks + (deepCut ? deepCutBonusDurationTicks : 0))`.
    Pulse timer starts at `now + interval` for a new/expired status and is
    preserved for an active status (repeated hits do not postpone pulses).
  - Every `rendBleedIntervalTicks`, if `now <= expiry`, deal
    `stacks * perStackDamage` as `ModDamageTypes.rend` (bleed bypasses armor)
    attributed to the stored caster; schedule next pulse. Expired/dead/ineligible
    states are removed without another pulse.
  - At stack cap, further hits refresh damage/duration without adding stacks.
  - State is per target and records the latest application's caster UUID,
    pageId, per-stack damage, stacks, expiry, and next pulse tick; this keeps
    the status bounded and deterministic.
- **Mutations:**
  - **Deep Cut** (`voicesorcery:deep_cut`, weight delta 2): multiplies all
    bleed per-stack damage by `deepCutBleedMultiplier` and adds
    `deepCutBonusDurationTicks` to each application's duration.
  - **Sunder** (`voicesorcery:sunder`, weight delta 1): each Rend hit also
    applies/refreshes a non-stacking armor break for `sunderDurationTicks`
    (cap 1200): a transient `AttributeModifier` on `Attributes.ARMOR` with
    operation `ADD_MULTIPLIED_TOTAL` and amount `-sunderArmorReduction`. Use a
    fixed modifier UUID and `addTransientModifier` so it is never persisted;
    skip if target has no armor attribute/armor. Refresh replaces the modifier
    and expiry; cleanup removes it.
- **Bounded server-side status service:** add
  `spell/status/CombatStatusService.java` plus pure `StatusMath`/records.
  `VoiceSorcery.castService()` owns/returns it; `CastService.tick(server)`
  calls `statuses.tick(server, now)`, `CastService.reset()` calls
  `statuses.clear()`. It tracks bleed and Sunder by `(dimension, entityId/UUID)`
  and resolves targets through `ServerLevel.getEntity(...)` only; null/unloaded
  entities are dropped without chunk tickets/loads. Enforce
  `maxActiveStatuses`, `maxBleedStacksPerTarget`, max duration/pulse caps, and a
  bounded per-tick loop over active statuses (no entity/block/world scans).
  Register cleanup on target death (`AFTER_DEATH`), entity unload
  (`ServerEntityEvents.ENTITY_UNLOAD`), player logout (`ServerPlayerEvents.LEAVE`),
  caster death/logout (drop statuses owned by that caster), server stopping
  (`SERVER_STOPPING`), plus `CastService.reset()`. Remove Sunder modifiers on
  every cleanup path. Add `ServerEntityEvents.ENTITY_LOAD` guard if needed to
  strip any stray transient modifier (transient should avoid persistence).
- Status ticks use damage source `voicesorcery:rend`; respect
  `SpellTargeting.isEligible` if PvP/friendly-fire settings change; never apply
  to dead/removed/spectator/unloaded targets.

### 3.6 Config compatibility, progression, previews, and voice

- `ServerConfig` schema stays `1`; all new fields are additive with clamp
  validation. `BalanceDefaults.defaults()` still iterates `WordRegistry.all()`
  for word weights and `MutationRegistry.all()` for mutation weights; add
  `effectAreaFactors` defaults for `SHOCK` and `REND` (1 each) and ensure
  `ServerConfig.toBalanceDefaults()` fills missing old-config entries from
  defaults without overwriting existing custom values. Keep old Ember/Gale/Rime
  defaults and existing `frostbiteBonusDamage` numeric override (now conditional
  semantics; document in release/config notes).
- Research recipes in `ResearchRecipe.defaults()`:
  - Shock: parent `WordRegistry.GALE`, materials `Items.LIGHTNING_ROD` x1 +
    `Items.AMETHYST_SHARD` x2 (or equivalent real 1.21.11 items), Aether 25.
  - Rend: parent `WordRegistry.FLICK`, materials `Items.IRON_INGOT` x1 +
    `Items.FLINT` x2, Aether 25.
  - Keep Rime/Split/Blink recipes unchanged; Research UI automatically lists
    five recipes in its scrollable content viewport.
- Trials in `TrialDefinition`: add `SHOCK_HOSTILE("shock_hostile", true)` and
  `BLEED_HOSTILE("bleed_hostile", true)`; extend `KILL_HOSTILE` applicability
  to `ember || rime || shock || rend`; keep existing trial event rules, and
  extend `TrialService.recordEffectApplied` to record Shock/Rend events.
  Existing Rime trials unchanged; test deterministic 3-trial selection for every
  valid page including new effects (always 3 applicable, at least 2 average).
- Voice: add `"shock"`, `"rend"`, `"chain"`, `"overload"`, `"deep"`, `"cut"`,
  `"sunder"` to `SpokenNames.GAME_WORDS` (and confirm the word dictionary has
  `shock`/`rend`); add `SpokenNamesTest` valid/distinct alias checks. Localize
  word/research/mutation/trial/death/combat keys in `en_us.json`.
- Previews: update `CostModel` summaries (`effectDescription` and mutation
  summary text) so Forge previews mention cold/Deep Chill/Frostbite shatter,
  instant Shock/Chain/Overload, and Rend bleed/Deep Cut/Sunder; update Grimoire
  mutation descriptions via `en_us.json` (they already use
  `UiKit.mutationDescription`). No network schema expansion is required for
  v0.1.3 unless a preview field is added; if added, update
  `ForgePreviewS2C`/`TableSyncS2C`/codec tests together. Keep old blueprints,
  signatures, costs for existing Ember/Gale/Rime/Gale/Split pages unchanged,
  except intentional Rime behavior rework.
- No player-progress schema bump: old saves load unchanged, new Words are
  learned through research beside Rime/Split/Blink; new mutations use the
  existing Rank 1 flow and Weight-cap checks.

### 3.7 Word roles, weaknesses, cross-Word interactions

| Effect | Role | Weakness | Three+ cross-Word interactions |
|---|---|---|---|
| Rime (reworked) | Cold control: slow/freeze; Deep Chill extends both; Frostbite bursts already-controlled targets | Low direct damage; setup needed for Frostbite; armor reduces direct cold | Flick slows at range; Ward retaliation slows/freezes melee attackers; Blink arrival bursts/controls; Split spreads slow; combo after another caster's control |
| Shock | Instant non-fire alpha; Overload bursts one target; Chain spreads with falloff | Higher Weight/Aether/cooldown; no lingering damage; Chain falls off and is capped | Flick instant hit; Ward retaliation burst; Blink arrival area burst; Split child bursts; Chain from a Flick/Ward primary hit; no recursion in area |
| Rend | Physical impact + stacking bleed; Deep Cut ramps bleed; Sunder breaks armor | Delayed damage; needs repeated hits; bleed expires/cleans up; direct impact respects armor | Flick repeated hits stack bleed; Ward melee retaliation starts bleed; Blink arrival bleed/armor break; Split stacks bleed; Sunder helps physical follow-up and Ember/Gale/Shock allies |

---

## 4. Execution phases

### Phase 1 — Catalogue, config, damage types, and baseline tests

Files: `word/WordRegistry.java`, `research/ResearchRecipe.java`,
`progression/MutationRegistry.java`, `progression/TrialDefinition.java`,
`progression/TrialService.java`, `registry/ModDamageTypes.java`,
`config/ServerConfig.java`, `balance/{BalanceDefaults,CostModel}.java`,
`assets/voicesorcery/lang/en_us.json`, `voice/SpokenNames.java`, plus data
files under `src/main/resources/data/`.

Steps:

1. Add Shock/Rend words (weights 3/2, research source), four mutation entries
   (`shock_chain`, `overload`, `deep_cut`, `sunder`), two trials, recipes,
   voice words, localization, damage type JSONs and vanilla tag additions.
2. Add `ModDamageTypes` keys/helpers; update `BalanceDefaults` effect-area and
   word/mutation defaults; update `CostModel` summaries.
3. Add config fields/clamps/hard caps and `toBalanceDefaults` handling for old
   configs; keep Rime old config keys; add new Rime `deepChillBonusFreezeTicks`.
4. Update/add unit tests for catalogue counts, weights, mutations, trials,
   config defaults/merge/clamp, voice names, cost/preview summaries, and
   resource tag files. Keep old Rime/Ember/etc page weights/signatures intact.

### Phase 2 — Damage service, Rime rework, and combat feedback

Files: new `spell/damage/DamageService.java` (and outcome/rules helpers),
`spell/effects/EmberEffect.java`, `spell/effects/RimeEffect.java`,
`spell/SpellFeedback.java`, `network/SpellFeedbackS2C.java` (string cues only),
`client/render/ParticleTrails.java`, `registry/ModSounds.java`/sounds assets as
needed.

Steps:

1. Implement `DamageService`/`DamageOutcome`/feedback and migrate Ember; add
   unit/world assertions for fire immunity and armor/Resistance feedback.
2. Rework Rime: cold `ModDamageTypes.rime`, Deep Chill slow/freeze extension,
   conditional Frostbite shatter bonus on already slowed/frozen targets; keep
   existing Slow/Freeze application and safe duration clamp.
3. Add shock/rend impact feedback particle/sound cues and immunity/resisted
   action-bar/cue keys; update `en_us.json` descriptions and docs defaults.
4. Update `EffectScalingTest`/new Rime tests for new formulas and conditional
   Frostbite behavior.

### Phase 3 — Shock Effect with Chain and Overload

Files: new `spell/effects/ShockEffect.java`, `spell/effects/SpellEffects.java`,
`spell/effects/SpellEffect.java`, `spell/EffectApplier.java`,
`spell/FlickProjectile.java`, `spell/WardManager.java`,
`spell/forms/BlinkForm.java` (primary flag only), tests/self-tests.

Steps:

1. Add `SpellEffect.applyPrimary` default hook and primary-aware
   `EffectApplier.applyTo`; direct Flick/Ward hits use primary, area and Blink
   burst do not.
2. Implement `ShockEffect` instant damage through `DamageService`; add
   Overload primary multiplier and deterministic bounded Chain jumps with
   falloff/cap/LOS/dedup/exclusions; emit feedback and trial events.
3. Add pure `ShockEffect` formula and chain-selection tests (deterministic
   ordering, cap, falloff, no recursion, no area double-hit, PvP scaling).

### Phase 4 — Rend, bounded status service, and lifecycle cleanup

Files: new `spell/effects/RendEffect.java`,
`spell/status/CombatStatusService.java` (+ pure status math/state classes),
`spell/CastService.java`, `VoiceSorcery.java` (expose service if needed),
`spell/effects/SpellEffects.java`, tests/self-tests.

Steps:

1. Implement Rend direct impact + bleed application + Deep Cut/Sunder formulas
   and pure stack/expiry/pulse math.
2. Implement `CombatStatusService`: bounded maps/status count, per-target caps,
   pulse scheduling, Sunder transient attribute modifier, loaded-entity-only
   resolution (no chunk loading), all cleanup hooks (death/logout/unload/caster
   loss/server stop/reset), and `CastService` tick/reset wiring.
3. Add unit tests for `StatusMath` (stack cap, refresh, expiry, pulse cadence,
   Sunder cleanup) and policy checks (no random APIs/chunk loads/mob IDs in
   production spell/status packages; damage type/tag files).
4. Add world self-test coverage for bleed/sunder, caps, expiry/cleanup, and
   stress with Rend/Shock pages.

### Phase 5 — Progression/preview/UI integration and self-tests

Files: `research/ResearchService.java` (automatic), `spell/CastService.java`,
`spell/effects/*`, `client/ui/{ForgeTab,ResearchTab,GrimoireTab}.java` (only if
shared layout helpers need new keys/rows; preserve the responsive layout),
`command/DebugCommands.java`, new `debug/Phase8SelfTest.java`, update
`debug/Phase{3,4,5,6}SelfTest.java`/`CastStressTest.java`, update
`scripts/phase{3,4,5,6}-selftest.py`, new `scripts/phase8-selftest.py`.

Steps:

1. Verify research tab lists five recipes with new parents/materials; mutations
   offered after trials and Weight caps work for new pages; trial selection
   and completion work; old saves/pages unaffected.
2. Update preview/grimoire/research localization and descriptions; verify
   Forge chips for Shock/Rend and all mutations fit the responsive layout at
   multiple GUI scales.
3. Extend Phase 3/6 matrices for Shock/Rend and Rime behavior; update Phase
   4/5 expected research/word counts. Add `Phase8SelfTest` covering: fire-immune
   target takes zero Ember but dies to Shock/Rend/Rime; armored/boss profiles;
   Deep Chill vs Frostbite; Shock Overload/Chain bounded deterministic jumps;
   Rend bleed stacking/expiry, Deep Cut, Sunder armor modifier restore;
   status caps/cleanup on death/logout/unload/reset/no chunk load; immunity
   and resistance outcomes/feedback keys.
4. Add `phase8selftest`/status registration in `DebugCommands` and
   `scripts/phase8-selftest.py`; update `CastStressTest` rotation/cleanup checks.
5. Run verification matrix below; fix failures; bump docs/version.

### Phase 6 — Docs, release, and rollback checkpoint

- Bump `gradle.properties` to `version=0.1.3`; jar
  `build/libs/voicesorcery-0.1.3.jar`.
- Update `README.md` (9 Words, Shock/Rend research and roles, Rime rework,
  config defaults/caveat, version matching, build/output names),
  `docs/server-setup.md` (new config defaults/clamps/caps/status cleanup,
  upgrade notes for `frostbiteBonusDamage` semantics and old config values),
  `PROGRESS.md` (v0.1.3 summary/evidence), `docs/playtest-notes.md` (manual
  damage-diversity checklist), and roadmap status if appropriate.
- Confirm cross-release Word checklist table for Shock/Rend/Rime, and commit
  as a checkpoint with backup/tag instructions.

---

## 5. Verification and tests

### Unit / build commands

```bash
export JAVA_HOME=/path/to/jdk-25   # Loom 1.19 requires JDK 25
./gradlew build test
./gradlew test --tests 'dev.voicesorcery.*'
git diff --check
```

Required JUnit coverage (at minimum):

- `WordRegistryTest`, `MutationRegistryTest`, `TrialSelectionTest`,
  `BalanceDefaultsTest`, `CostModelTest`, `ServerConfigDefaultsTest`,
  `ServerConfigMergeTest`, `SpokenNamesTest`: counts, weights, recipes,
  mutation pairs, trial applicability/determinism, defaults, old-config merge,
  clamps, voice names, preview summaries.
- New/updated pure effect tests: Rime cold/Deep Chill/Frostbite conditional;
  Shock base/Overload/Chain falloff/cap/ordering; Rend direct/bleed/Deep
  Cut/Sunder; `StatusMath` stack/expiry/pulse/cap; `DamageService` outcome
  classification; damage type resource/tag checks; no-random/no-hardcoded-mob/
  no-chunk-load policy scans.
- `BalanceBudgetTest`: target profiles normal, fire-immune, armored,
  boss/high-health; exit gate asserts zero Ember damage and positive competitive
  Shock/Rend/Rime kill rates on fire-immune targets; distinct mutation roles;
  existing Ember benchmarks still pass.
- `BlueprintCodecTest`/`SpellSignatureTest`/`ProgressCodecTest`: existing pages,
  signatures, and old player saves remain unchanged/loadable; new words/pages
  round-trip; no schema bump.
- Update any codec tests only if a preview/payload field is added (prefer no
  protocol growth).

### Dedicated-server world self-tests

```bash
# Start dev dedicated server with debugCommandsEnabled=true (use a backup of
# any existing run/config/voicesorcery/server.json and restore afterward).
./gradlew runServer
python3 scripts/phase3-selftest.py
python3 scripts/phase4-selftest.py
python3 scripts/phase5-selftest.py
python3 scripts/phase6-selftest.py
python3 scripts/phase8-selftest.py
python3 scripts/phase7-stress.py 30 8
```

Exit criteria: all unit tests pass; Phase 3–6 updated selftests pass; Phase 8
damage-diversity selftest passes (including fire-immune/armored/boss, feedback,
status caps/cleanup/no chunk loads); stress run shows no leaked statuses,
sessions, or projectiles and bounded tick time; jar builds as
`build/libs/voicesorcery-0.1.3.jar`; dedicated server log has no client classes;
client UI smoke verifies Forge with 9 Words and Research with 5 recipes at
multiple window/GUI scales.

---

## 6. Risks, rollback, and open checks

### Risks and mitigations

- **Armor/immunity detection differs by entity/damage path:** centralize in
  `DamageService`, classify with tags/attributes rather than mob names, and
  cover fire-immune/armored/Resistance/i-frame cases in unit/world tests.
- **Feedback false positives:** only emit immune/resisted for actual pre-check
  immunity or landed mitigated hits; never spam on invulnerability frames or
  every bleed pulse.
- **Chain recursion/double hits:** one primary-only hook, no recursion from
  jumped/area targets, cap jumps/candidates/LOS, exclude area radius targets;
  deterministic tie-break by UUID; unit tests pin ordering.
- **Status leaks/chunk loading:** loaded-entity lookup only, bounded maps/pulses,
  `ENTITY_UNLOAD`/death/logout/stop/reset cleanup, transient Sunder modifier,
  no chunk tickets or scans; world selftest + stress assert stale count zero.
- **Sunder modifier left on entity:** transient modifier + fixed UUID removal on
  all cleanup paths, including unload/stop/death; verify rollback leaves no
  saved attribute modifier.
- **Old config values hide new Rime semantics/defaults:** additive fields merge
  with clamps; document `frostbiteBonusDamage` semantic change and the
  config-regeneration caveat; tests pin old overrides surviving merge.
- **UI overflow from extra Words/mutations:** verify Forge/Research/Grimoire
  scrolling and wrapping at multiple window sizes/GUI scales.
- **Test/runtime cost of extra matrix combos:** keep self-test matrices bounded
  and reuse arena cleanup; avoid expanding stress duration unnecessarily.

### Rollback

- Keep each phase in a small commit; release checkpoint tagged `v0.1.3`.
- No blueprint/progress schema bump and no persistent status state (server
  memory only; Sunder modifier transient), so rollback is a code/config revert:
  restore `build/libs/voicesorcery-0.1.2.jar` (or previous build) and revert
  commits, keeping a backup of `initial`/`server.json` and world saves.
- Old Ember/Gale/Rime pages remain valid/castable on rollback; Shock/Rend pages
  and new mutation ids were not known to v0.1.2 and should be removed/ignored
  rather than expected to cast; do not downgrade with active selftest/admin
  state without restarting the server. Extra new fields in `server.json` are
  ignored by v0.1.2 Gson and existing operator values remain intact.
- If a status/cleanup defect ships, operators can disable debug commands and
  restart; `CombatStatusService.clear()` on server stop removes runtime state,
  and no chunk/world data is modified by spells.

# VoiceSorcery v0.1.4 — Delivery and Modifiers Implementation Plan

> **Status:** complete (2026-12-19) — verified, documented, committed and tagged `v0.1.4`; release artifact `build/libs/voicesorcery-0.1.4.jar`. **Post-release revision (2026-12-19):** Quake knockback reduced to `1.25`/`0.15` so Gale/Gust remain the knockback specialists; Aftershock now performs an implosion pull before its delayed 60% pulse (`quakeAftershockPullStrength`/`quakeAftershockPullTicks`); Fault Line was replaced by **Concussion** (`voicesorcery:concussion`, extended stagger + Weakness). The original plan text below remains as the pre-revision record; see README, `docs/server-setup.md`, `docs/test-report.md`, and code for current behavior.
> **Baseline:** live working tree at `gradle.properties` version `0.1.3`
> (base commit `e716007` plus existing working-tree changes), Minecraft
> `1.21.11`, Fabric Loader `0.20.1`, Fabric API `0.141.7+1.21.11`. Inspected
> live tree 2026-12-19.

## 1. Objective and scope

**Theme:** the same Effects should play differently depending on how they are
delivered. Establish the Form/Modifier vocabulary and bounded delivery rules
that v0.1.5 will turn into a graph.

**Done means:**

- **Beam Form** is an instant, bounded straight-line delivery from the caster
  that works with every non-cantrip Effect (Ember, Gale, Rime, Shock, Rend,
  Quake), with loaded-chunk-safe block LOS checks and target caps.
- **Cone Form** is a short, wide, bounded directional blast in front of the
  caster that works with every non-cantrip Effect.
- **Quake Effect** is physical area damage with heavy knockback/stagger. Its
  mutations **Aftershock** (delayed second pulse) and **Fault Line**
  (directional line) work across all Forms and with compatible Modifiers.
- **Modifiers** are general delivery modifiers: **Chain** (deterministic capped
  jumps with per-hop falloff), **Pierce** (passes through a capped number of
  targets with falloff), **Detonate** (impact area burst, generalizing Flare),
  and **Split** generalized beyond a hard-coded Flick check to supported
  projectile-producing Forms (in v0.1.4 only Flick qualifies).
- Per-Form modifier applicability metadata replaces Split's Flick-only checks,
  and explicit caps/conflict rules bound chain jumps, pierced targets,
  detonation targets, pending delayed pulses, and modifier combinations.
- Forge preview metrics show target count, area footprint, and nominal total
  damage where relevant.
- Research (11 recipes), trials, mutation offers, previews, localization,
  spoken-name vocabulary, debug commands, unit tests, world self-tests, and
  stress coverage integrate all new Words.
- Existing v0.1.3 blueprints, signatures, player saves, and cast behavior
  remain unchanged; only additive fields/catalogue entries are introduced.

### Out of scope (do not add in v0.1.4)

- Charged or persistent casts, zones/auras/sigils/skyfall, triggers, tolls,
  graph authoring/compiler/runtime, proficiency budgets, Master's Wand, Shout
  cast mode, or LLM work.
- New Forms/Effects/Modifiers beyond Beam, Cone, Quake, Chain, Pierce, and
  Detonate (Split is generalized, not reworked). No Vortex or Skyfall.
- Changing the Flick cantrip, Ward/Blink/Flick core semantics, existing
  v0.1.3 Shock Chain/Overload or Rend bleed/Sunder or Rime/Gale/Ember behavior,
  or blueprint/progress schema versions.
- Any RNG, random spread/target choice/proc/crit, or hard-coded mob IDs.

### Developer note decision — Chain/Detonate vs existing mutations

Recommended decision (settled for this plan): **do not blanket-ban Chain on
Shock or Detonate on Ember.**

- Because old v0.1.3 pages must keep working, `voicesorcery:shock_chain`
  remains the Shock mutation (same id, weight delta, trial, and behavior) and
  `voicesorcery:flare` remains the Ember radius mutation.
- The new general `voicesorcery:chain` Modifier works on **every** Effect,
  including Shock. A page may not combine the `shock_chain` mutation with the
  `chain` modifier because both would run a chain (validation error
  `MODIFIER_CONFLICT`); Shock with no chain mutation or with `overload` may
  take the Chain modifier (Overload boosts the primary hit, then the modifier
  chains from it). This avoids duplicating chain sources while keeping the new
  Modifier useful with every Effect, satisfying the exit gate.
- The new general `voicesorcery:detonate` Modifier works on Ember too. Flare
  and Detonate stack additively in the shared area-radius formula (subject to
  the area-radius cap), so Detonate generalizes Flare's radius behavior without
  invalidating old Flare pages or deleting Flare's identity.
- Rationale: blanket incompatibility would make Chain unavailable on Shock and
  Detonate unavailable on Ember, creating special-case holes that fight the
  exit gate and require per-Effect modifier exclusions. The only conflict kept
  is the genuinely redundant mutation+modifier combo, expressed as explicit
  metadata rather than a hard-coded validator check.

---

## 2. Current tree anchors (2026-12-19 inspection)

Use these as starting points; inspect the live tree before editing.

### Catalogue, progression, and config

- `word/{Word,FormWord,EffectWord,ModifierWord,WordCategory,WordRegistry}.java`:
  9 Words (Forms Flick/Ward/Blink; Effects Ember/Gale/Rime/Shock/Rend; Modifier
  Split). `ModifierWord` currently carries `allowedForms`; Split's is
  `Set.of(FLICK)`.
- `progression/{MutationRegistry,MutationService,TrialDefinition,TrialService}.java`:
  10 Rank 1 mutations (fixed pair per effect), 12 trial events, deterministic
  three-trial selection. `TrialService.selectTrials` requires >=2
  average-completable and >=3 applicable trials for any effect page.
- `research/ResearchRecipe.java`: 5 deterministic recipes (Rime, Split, Blink,
  Shock, Rend). `ResearchService.java` is catalogue-driven.
- `config/ServerConfig.java`: schema `1`, additive deep merge/clamp, `Caps`
  and `Spells` sections. Existing fields include `shockChainRange/MaxJumps/Falloff`
  (used only by the Shock `shock_chain` mutation), `flareBonusRadius`,
  `sizeRadii = {0,2,3}`, `blinkDistances = {15,19,23}`, and bleed/Sunder status
  fields. `BalanceDefaults.defaults()` iterates `WordRegistry`/`MutationRegistry`
  and contains form cooldown bases (Flick 20, Ward 60, Blink 50) and effect
  area factors (all 5 effects = 1).
- `voice/SpokenNames.java`: `GAME_WORDS` already includes shock/rend/chain/
  overload/deep/cut/sunder; dictionary `/assets/voicesorcery/voice_words.txt`.

### Cast engine, Forms, Effects, modifiers

- `spell/SpellExecutor.java` dispatches only Flick/Ward/Blink Forms.
- `spell/forms/{FlickForm,WardForm,BlinkForm}.java`; `spell/WardManager.java`;
  `spell/FlickProjectile.java`; `spell/SpellProjectile.java`;
  `spell/EffectApplier.java`; `spell/EffectScheduler.java`;
  `spell/SpellTargeting.java`; `spell/SpellContext.java`.
- `EffectApplier.areaRadius(context)` = `sizeRadii[sizeLevel]` + Flare bonus
  (`flareBonusRadius`) whenever mutation is Flare; `applyArea` uses
  `maxCandidateEntitiesPerHit`, block LOS, and sorts by distance only.
  Flick's impact applies direct hit as primary, then an area burst if radius >
  0; Blink applies an arrival burst with radius `areaRadius` (0 = overlapping
  entities only, with LOS); Ward retaliation applies only the attacker and has
  no area burst. `WardForm`/`BlinkForm` never pass `primary=true`; Shock's
  mutation Chain triggers only from `applyPrimary` (Flick direct/Ward).
- `spell/effects/*`: Ember (direct+burn), Gale (pure knockback), Rime
  (cold+slow/freeze, conditional Frostbite), Shock (instant damage, Overload,
  mutation Chain via pure `selectNextChainTarget` ordered by distance then
  UUID), Rend (impact+bleed/Sunder). `ShockEffect.MAX_CHAIN_JUMPS` is hard
  capped at 4 and uses `shockChain*` config fields. `SpellEffect` has
  `apply` + default `applyPrimary`.
- `spell/damage/DamageService.java` and `registry/ModDamageTypes.java`:
  existing damage types `ember`, `rime`, `shock`, `rend`, `impact`; generic
  `source(level, key, entity)` and typed helpers. `impact` is Rend's direct
  armor-respecting physical type (`death.attack.voicesorcery.impact` currently
  says "struck by Rend").
- `spell/status/{CombatStatusService,StatusMath}.java`: bounded memory-only
  bleed/Sunder statuses with loaded-only lookup and lifecycle cleanup; ticked
  from `CastService.tick`, cleared from `CastService.reset`.

### Split (verified during planning)

Split is **only partially generalized**: `ModifierWord` allows it on Flick
only, `BlueprintValidator` consults `allowedForms`, and `FlickProjectile.impact`
explicitly gates on
`storedCanSplit && WordRegistry.FLICK.equals(form) && modifiers.contains(SPLIT)`.
`SplitModifier` reads `caps.maxSplitChildrenPerProjectile` (hard max 2), uses
`splitChildPotency = 0.6`, `splitChildLifetimeTicks = 40`, and
`splitSpreadDegrees = 25`, and spawns children with `canSplit=false`.
`BlueprintCodec` already stores a generic sorted modifier array, and
`ForgeDraftC2S` serializes the full blueprint, so no protocol change is needed
for multiple modifiers. The client Forge tab, however, holds a single
`boolean splitSelected` and only toggles Split.

It is therefore not generalized yet. v0.1.4 moves compatibility to per-Form
metadata, removes the hard-coded Flick check in the projectile path, retains
exact v0.1.3 Split behavior (Flick is the only projectile-producing Form in
this release), and adds metadata/registration tests for future projectile
Forms.

### Table, preview, network, UI, and tests

- `table/TableRequestHandler.java` builds `ForgePreviewS2C` and `TableSyncS2C`;
  it rejects `draft.mutation() != null` for new drafts and validates with
  `BlueprintValidator`.
- `network/ForgePreviewS2C.java`: appended power fields (`powerTier`,
  `damageMultiplier`, `controlMultiplier`, `focusPoints`) at the end; no
  target-count/area/damage metrics yet. `ForgeDraftC2S` carries canonical JSON
  of the full blueprint. `SpellFeedbackS2C` carries generic string
  `kind`/`effect`.
- `client/ui/ForgeTab.java`: `boolean splitSelected`, toggles only Split,
  `chipsFor`/`wordFor` wrap existing categories; `client/ui/widgets/PreviewPanel`
  renders stats/scaling/summary/known/affordability; `TableDebugFixtures.java`
  constructs 12 synthetic `FormWord`/`EffectWord`/`ModifierWord` entries using
  the current record constructors. Responsive scroll shell already exists.
- `spell/SpellFeedback.java` and `client/render/ParticleTrails.java`:
  particle/sound cues for flick/ward/blink/impact/shock_chain/damage_immune/
  damage_resisted. `ParticleTrails.impactSound` maps ember/gale/rime/shock/rend
  and falls back to flick_impact; `quake` is not handled yet.
- Tests pinning current catalogue/default counts that must be updated:
  `WordRegistryTest` (9 Words, 3 forms, 5 effects, 1 modifier, Split allowed
  forms), `MutationRegistryTest` (10 mutations), `TrialSelectionTest`,
  `BalanceDefaultsTest`, `CostModelTest`, `ServerConfigDefaultsTest`,
  `ServerConfigMergeTest`, `SpokenNamesTest`, `BlueprintValidatorTest`,
  `BlueprintCodecTest`, `DamageTypeResourceTest` (5 damage types / 5 recipes),
  `CastPayloadCodecTest`, `StatusPolicyTest`, `BalanceBudgetTest`,
  `TableLayoutTest`, `Phase3/4/5/6/8SelfTest`, `CastStressTest`, and the
  `scripts/phase3/4/5/6/8-selftest.py` + `phase7-stress.py` expectations.

---

## 3. Settled design decisions

### 3.1 Word catalogue, weights, research, trials, voice, and localization

All new Words are `Word.Source.RESEARCH`.

| Word | Category | Id/path | Default Weight | Notes |
|---|---|---|---:|---|
| Beam | Form | `voicesorcery:beam` | 3 | Instant straight-line Form; range + size dials supported; effect required; not effectless, not projectile-producing |
| Cone | Form | `voicesorcery:cone` | 2 | Short wide directional Form; range + size dials; effect required; not projectile-producing |
| Quake | Effect | `voicesorcery:quake` | 3 | Physical area impact + heavy knockback/stagger |
| Chain | Modifier | `voicesorcery:chain` | 3 | General capped deterministic chain jumps |
| Pierce | Modifier | `voicesorcery:pierce` | 2 | Line/projectile pass-through with falloff |
| Detonate | Modifier | `voicesorcery:detonate` | 2 | Impact area burst; generalizes Flare |
| Split | Modifier (existing) | `voicesorcery:split` | 2 (unchanged) | Metadata generalized; still Flick-only in v0.1.4 |

- New mutations in `MutationRegistry` (appended after existing definitions):
  - `AFTERSHOCK` = `voicesorcery:aftershock`, primary `WordRegistry.QUAKE`,
    weight delta `2`, display "Aftershock".
  - `FAULT_LINE` = `voicesorcery:fault_line`, primary `WordRegistry.QUAKE`,
    weight delta `1`, display "Fault Line".
  - Existing `SHOCK_CHAIN` id stays `voicesorcery:shock_chain` and its offered
    pair remains `{SHOCK_CHAIN, OVERLOAD}`. Disambiguate its UI display in
    `en_us.json` to "Shock Chain" (behavior, id, weight, trial, signature, and
    data unchanged) so it is not confused with the new `Chain` Modifier Word.
- New form cooldown bases in `BalanceDefaults`: `BEAM = 30`, `CONE = 35`
  (existing Flick 20 / Ward 60 / Blink 50 unchanged). Effect area factor:
  `QUAKE = 2`; existing five effects stay `1`.
- Research recipes in `ResearchRecipe.defaults()` appended after the existing
  five (existing recipe order/entries unchanged; total 11):
  - Beam: parent `FLICK`, `Items.SPYGLASS` x1 + `Items.PRISMARINE_CRYSTALS` x2,
    Aether `25`.
  - Cone: parent `GALE`, `Items.WIND_CHARGE` x1 + `Items.FEATHER` x2, Aether
    `25`.
  - Quake: parent `REND`, `Items.IRON_INGOT` x2 + `Items.GUNPOWDER` x2, Aether
    `30`.
  - Chain: parent `SHOCK`, `Items.CHAIN` x1 + `Items.AMETHYST_SHARD` x2, Aether
    `25`.
  - Pierce: parent `FLICK`, `Items.ARROW` x2 + `Items.IRON_INGOT` x1, Aether
    `20`.
  - Detonate: parent `EMBER`, `Items.GUNPOWDER` x2 + `Items.FIRE_CHARGE` x1,
    Aether `25`.
  - Confirm those item constants exist in 1.21.11 while implementing; if any
    name differs use the equivalent real vanilla item and keep costs/roles.
- Trials in `TrialDefinition` are **appended after `BLEED_HOSTILE`** so existing
  pages' eligible lists and deterministic selections are unchanged:
  - `BEAM_HOSTILE("beam_hostile", true)` — "Hit a hostile with a Beam cast";
    applicable when `form == BEAM` and effect non-null; recorded when a
    `BEAM` cast applies its Effect to an `Enemy`.
  - `CONE_HOSTILE("cone_hostile", true)` — "Hit a hostile with a Cone cast";
    applicable when `form == CONE` and effect non-null; recorded for `CONE`.
  - `QUAKE_HOSTILE("quake_hostile", true)` — "Quake a hostile"; applicable
    when `effect == QUAKE`; recorded when Quake applies to an `Enemy`.
  - Existing trial applicability extensions (only affect new pages):
    `KILL_HOSTILE` adds `QUAKE`; `KNOCKBACK_HOSTILE` adds `QUAKE`;
    `LONG_RANGE_AFFECT` adds `BEAM`; `AFFECT_TWO_IN_ONE_CAST` adds
    `CONE`, `effect == QUAKE`, any `CHAIN`/`PIERCE`/`DETONATE` modifier, and
    keeps existing Flick/Split/Blink-size cases. Existing `IGNITE_HOSTILE`,
    `SLOW_HOSTILE`, `SHOCK_HOSTILE`, `BLEED_HOSTILE`, `WARD_BLOCK` unchanged.
  - Regression test pins that v0.1.3 pages still receive exactly the same
    three trial ids as before (append order + scoped applicability preserve
    `Random` shuffle input).
- Voice: add `"beam"`, `"cone"`, `"quake"`, `"pierce"`, `"detonate"`,
  `"aftershock"`, `"fault"`, `"line"` to `SpokenNames.GAME_WORDS` (confirm the
  dictionary covers `line`/`fault`; game vocabulary ensures validation either
  way). Update `SpokenNamesTest` for valid/distinct aliases.
- Localization `en_us.json` keys:
  - `voicesorcery.word.{beam,cone,quake,chain,pierce,detonate}` and their
    `.description` keys; update Split description to say supported projectile
    Forms (Flick) instead of a hard-coded limitation wording that conflicts
    with metadata.
  - `voicesorcery.research.{beam,cone,quake,chain,pierce,detonate}`.
  - `voicesorcery.mutation.{aftershock,fault_line}` and `.description`; change
    `shock_chain` display to "Shock Chain" and keep its description behavior
    accurate.
  - `voicesorcery.trial.{beam_hostile,cone_hostile,quake_hostile}`.
  - `death.attack.voicesorcery.quake` = "%1$s was crushed by Quake".
  - New blueprint error keys `voicesorcery.blueprint.error.modifier_limit_exceeded`
    and `.modifier_conflict`.
  - Preview metric labels (`voicesorcery.table.preview.metrics*`) and any
    new feedback action-bar/word description keys.

### 3.2 Per-Form modifier metadata, caps, conflicts, and primary-target rule

**Single source of truth in `FormWord`.** Extend `FormWord` to:

```java
public record FormWord(
    Identifier id, int defaultWeight, Source source,
    boolean rangeSupported, boolean sizeSupported, boolean effectOptional,
    boolean projectileProducing,
    Set<Identifier> compatibleModifiers
) {
    public boolean supportsModifier(Identifier modifierId);
    ...
}
```

- `ModifierWord` drops the duplicate `allowedForms` set (or keeps a
  compatibility accessor derived from `WordRegistry.formsSupporting(id)` only
  if a public API needs it; plan prefers one source of truth in `FormWord`).
  Update `WordRegistry`/`TableDebugFixtures` constructors and
  `WordRegistryTest`.
- `BlueprintValidator.resolveModifiers` checks
  `formWord.supportsModifier(modifier.id())`; incompatible attachments produce
  `BlueprintError.INCOMPATIBLE_MODIFIER` with detail
  `<modifier> cannot attach to <form>`.

**Compatibility matrix (v0.1.4):**

| Form | Split | Pierce | Chain | Detonate | Notes |
|---|---|---|---|---|---|
| Flick | yes | yes | yes | yes | Projectile-producing |
| Ward | no | no | yes | yes | Retaliation hit + optional burst |
| Blink | no | no | yes | yes | Arrival burst + optional burst |
| Beam | no | yes | yes | yes | Hitscan line; size supports area/Quake/Detonate radius |
| Cone | no | no | yes | no | Already a directional area blast |

- Every Modifier is compatible with more than one Form (Split is the one
  documented exception because it only works on projectile-producing Forms and
  Flick is the only such Form in v0.1.4; metadata lets future projectile Forms
  opt in without code changes).
- Every Modifier works with every Effect on its compatible Forms. The only
  Effect-related conflict is the redundant `shock_chain` mutation + `chain`
  modifier combination described above (general metadata/metadata rule, not a
  special Form-specific hard code).

**Caps and combination rules:**

- New hard/config caps in `ServerConfig` (see 3.8):
  - `caps.maxModifiersPerBlueprint` default `2`, hard `2` (clamp `0..2`).
    Blueprint with more than the effective cap produces new
    `BlueprintError.MODIFIER_LIMIT_EXCEEDED`.
  - `BlueprintValidator` gains a constructor taking
    `(BalanceDefaults, int maxModifiers)` (existing single-arg constructor uses
    the hard cap); server call sites (`CastService`, `TableRequestHandler`,
    `MutationService`, debug commands) pass the effective clamped
    `config.caps.maxModifiersPerBlueprint`.
  - `MODIFIER_CONFLICT` (new `BlueprintError`, detail names both parts):
    - `SPLIT` conflicts with `PIERCE`, `CHAIN`, and `DETONATE` (keeps Split
      child behavior bounded and identical to v0.1.3; Split children still
      never split again).
    - mutation `SHOCK_CHAIN` conflicts with modifier `CHAIN`.
    - `FLARE` + `DETONATE` is allowed (additive radius, capped); all other
      mutation+modifier combinations are allowed.
- **Primary target rule:** each cast delivers at most one `primary=true`
  application. Flick direct entity hit, Ward retaliated attacker, Beam first
  target in ray order, Cone nearest target in deterministic order, and each
  Split child's direct hit are primary. Blink arrival, Detonate/area secondary
  targets, Quake pulse targets, Ward/area bursts, Pierce target index > 0,
  Chain hops, and Aftershock pulses are non-primary (`primary=false`). This
  preserves v0.1.3 Blink/Ward/Flick behavior and defines existing mutations on
  new Forms: Shock Overload boosts only the primary target; Shock Chain
  mutation only triggers from the primary target but must exclude every other
  target already selected by the same delivery (see `CastHits` below).
- **Per-cast hit guard (`spell/CastHits.java`):** a small server-thread,
  bounded UUID set object created per cast execution in `SpellExecutor`, stored
  in a new optional field on `SpellContext` (existing constructors delegate with
  a fresh guard; `withOriginAndDirection`/`withPower` preserve it). It carries
  `reserve(UUID)` / `markApplied(UUID)` / `isReservedOrApplied(UUID)` with a
  hard tracking cap (e.g. 64; excess returns false/skips safely). Forms reserve
  all planned initial targets before applying them; `EffectApplier.applyTo`
  records applied targets. Chain/Pierce/Detonate/Quake-pulse selectors exclude
  targets reserved/applied in the same delivery so area bursts, pierces,
  chains, and split children never double-hit a target from the same delivery
  step (Shock mutation chain keeps its existing area-radius exclusion as well).
  Delayed Aftershock pulses are a later second pulse and intentionally may hit
  the same targets again; they reuse the same bounded selector/target caps.

### 3.3 Beam Form geometry

- Config: `spells.beamRanges = {12, 16, 20}` (indexed by `rangeLevel`, clamp
  each `1..32`), `spells.beamHitRadius = 0.35` (clamp `0.0..2.0`).
- Pure `spell/geometry/BeamGeometry.java` (testable without a level):
  records for ray origin/direction/length, cylinder/AABB-vs-segment hit test
  with tolerance, deterministic target hit records, and pure block-distance
  clipping helper. Runtime `BeamForm.cast(context)`:
  1. Direction = caster look normalized, fallback `(0,0,1)`; origin = caster
     eye position; length = `beamRanges[clamp(rangeLevel)]`.
  2. Bound the ray to loaded chunks by checking `level.hasChunkAt` along the ray
     (coarse 0.5-block or 1-block steps, same principle as Blink's
     `loadedRayMax`) and clipping blocks with `ClipContext.Block.COLLIDER`,
     fluid `NONE`, caster as entity. Never load chunks.
  3. Query candidate entities in a bounded sweep box around the loaded ray
     segment, enforcing `caps.maxCandidateEntitiesPerHit`; filter
     `LivingEntity`, alive/not removed/not spectator, `SpellTargeting`
     eligible, and bounding-box intersection with the ray inflated by
     `beamHitRadius`. Sort by `(projected distance along ray ascending, UUID)`
     and stop at the first solid block hit distance.
  4. Without **Pierce**: hit at most the first eligible target (if any). With
     **Pierce**: hit up to `min(caps.maxPierceTargets, HARD_MAX_PIERCE_TARGETS)`
     targets in that order; target index 0 is primary at full power; index `i`
     is non-primary with potency `pierceFalloff^i` (cap applies even if config
     raises; no duplicate UUIDs).
  5. Apply each hit through `EffectApplier.applyTo` with `CastHits` recording;
     record trial events on each hit. Emit Beam feedback cue at origin/impact.
  6. Impact point for area/detonation/Quake pulse: center of the first hit
     target if any; otherwise first block-hit location; otherwise ray endpoint.
     Beam pays no projectile entity, has no travel time, and cannot hit through
     blocks or unloaded chunks.
- Works with all six non-cantrip Effects: each Effect's normal `apply` path
  handles the delivered target(s), primary flag, mutations, and controls.

### 3.4 Cone Form geometry

- Config: `spells.coneRanges = {4, 6, 8}` (indexed by `rangeLevel`, clamp each
  `1..32`), `spells.coneHalfAnglesDegrees = {30.0, 40.0, 50.0}` (indexed by
  `sizeLevel`, clamp each `5.0..80.0`). Flare on Ember adds
  `spells.flareConeHalfAngleBonusDegrees = 10.0` (clamp `0..45`) to the Cone
  half-angle, so Flare remains meaningful on Cone.
- Pure `spell/geometry/ConeGeometry.java`: given eye origin, look direction,
  range, half-angle, target center/width, returns deterministic eligibility and
  ordering. Eligibility requires:
  - distance from origin to target center <= `range + target width * 0.5`;
  - angle between normalized look and normalized center vector <=
    `halfAngle + width tolerance` (clamp tolerance safely; choose deterministic
    pure formula: `asin(min(1, bbWidth * 0.5 / max(distance, 0.1)))`);
  - block LOS via `EffectApplier.hasLineOfSight(context, origin, target)`;
  - candidate cap `caps.maxCandidateEntitiesPerHit` and target cap
    `min(caps.maxConeTargets, HARD_MAX_CONE_TARGETS)`.
- `ConeForm.cast(context)`:
  1. Origin = caster eye, direction = normalized look (fallback `(0,0,1)`),
     range/half-angle from arrays above (clamped), include Flare angle bonus
     when Ember+Flare.
  2. Query bounded AABB around the forward cone (loaded entities only), evaluate
     `ConeGeometry`, apply cap, sort by `(distanceSquared ascending, UUID)`.
  3. Reserve all selected target UUIDs in `CastHits` before applying so Shock
     mutation chain/other selectors cannot re-hit cone targets. Nearest target
     is `primary=true`; all others `primary=false`; apply each via
     `EffectApplier.applyTo`. Emit Cone feedback cue.
  4. Impact point/direction for Quake pulse and Chain origin: nearest selected
     target's body center if any else point `range` along look from eye;
     direction = look. Cone itself does not run a second generic area burst.
- Works with all six Effects, including Gale knockback cone and Quake pulse.

### 3.5 Quake Effect, damage type, Aftershock, and Fault Line

- Register `WordRegistry.QUAKE_WORD` as Effect, weight 3, `RESEARCH`.
- New data-driven damage type `data/voicesorcery/damage_type/quake.json`
  (`message_id: "voicesorcery.quake"`, `exhaustion: 0.0`, `scaling: "never"`);
  `ModDamageTypes.QUAKE` key + `quake(level, entity)` helper (existing types/
  tags unchanged; no vanilla tag addition unless tests show needed). Physical
  impact means armor applies and Resistance applies via `DamageService`; fire
  immune targets take normal Quake damage. Add death-message localization.
- Config defaults (clamps in 3.8): `quakeDamage = 6.0`,
  `quakeBaseRadius = 2.0`, `quakeKnockbackHorizontal = 3.0`,
  `quakeKnockbackUpward = 0.4`, `quakeStaggerTicks = 30`,
  `quakeStaggerAmplifier = 0`, `quakeAftershockDelayTicks = 20`,
  `quakeAftershockPotency = 0.6`, `quakeFaultLineLengths = {4.0, 6.0, 8.0}`
  (indexed by `sizeLevel`), `quakeFaultLineWidth = 1.5`,
  `maxAreaRadius = 8.0` (global cap on combined area radius).
- `QuakeEffect.apply(context, target, scaling)` (single-target part, invoked
  for every Effect application through normal delivery/modifier paths):
  - Damage `quakeDamage * power.damage * scaling.damageScale` through
    `DamageService` using `ModDamageTypes.QUAKE`; if target dies/removed stop.
  - Knockback impulse away from `context.origin()` (horizontal along horizontal
    away vector with look fallback; upward) scaled by
    `power.control * scaling.controlScale`, using configured heavy values;
    marks `hurtMarked=true` like Gale.
  - Stagger: apply Slowness with configured duration scaled by control power
    (clamp `0..100` ticks) and amplifier; merge without weakening/shortening an
    existing stronger/longer Slowness (Rime identity preserved); skip if
    duration 0/dead.
- **Quake area pulse (`spell/geometry/QuakePulse.java` + helper in
  `EffectApplier`):** Quake's identity is an area impact, not only a
  single-target hit. All Forms with Quake perform their normal primary delivery
  (above) and then execute one bounded Quake pulse at their impact
  point/direction:
  - Shape defaults to SPHERE with radius
    `min(maxAreaRadius, quakeBaseRadius + sizeRadii[sizeLevel] +
    (hasDetonate ? detonateBonusRadius : 0))`. Quake's pulse replaces the
    Form's generic area/arrival burst for Quake pages (Flick/Beam/Ward/Blink
    must not run both a generic area and a Quake pulse); Cone runs its cone
    primary delivery and this pulse, not the generic area burst. Shared
    `areaRadius(context)` includes the Quake base radius for the pulse and
    preview calculations.
  - Per-Form impact center/direction:
    - Flick: projectile impact position; projectile movement direction.
    - Beam: first-target center, else block hit/ray endpoint; look direction.
    - Cone: nearest target body center if any, else `coneRange` forward from
      eye; look direction.
    - Ward: attacker body center; normalized caster-eye -> attacker vector
      (fallback look). Primary attacker is excluded from the pulse.
    - Blink: arrival position (caster body/feet after teleport); look direction;
      pulse replaces Blink's generic Quake arrival burst.
  - The pulse selects loaded eligible targets only (`level.getEntities` in
    bounded AABB, `caps.maxCandidateEntitiesPerHit`, target cap
    `min(caps.maxDetonateTargets, HARD_MAX_DETONATE_TARGETS)`, LOS from center,
    deterministic `(distanceSquared, UUID)` order) and excludes targets already
    reserved/applied by the initial delivery. It applies `QuakeEffect` as
    non-primary with the cast's power (and `scaling` resolved per target).
  - **Fault Line** mutation changes pulse shape from SPHERE to a directed
    corridor (`spell/geometry/FaultLineGeometry.java`): length
    `quakeFaultLineLengths[sizeLevel]`, width `quakeFaultLineWidth`, starting at
    impact center along impact direction, half-width/capsule intersection with
    target bounding boxes, same LOS/candidate/target caps/deterministic order.
  - **Aftershock** mutation schedules exactly one delayed second pulse with
    same center/direction/shape/potency (QuakeEffect applied non-primary with
    `context.withPower(power.scale(quakeAftershockPotency))`), due at
    `now + quakeAftershockDelayTicks`; the delayed pulse does not exclude the
    initial hit UUIDs (it is intentionally a second pulse) but still uses all
    caps/LOS/eligibility and never triggers Chain/Detonate/another Aftershock
    recursively. Aftershock and Fault Line are a fixed mutation pair (only one
    selected per page), so a Fault Line page cannot also have Aftershock; both
    work across all Forms and compatible Modifiers.
- **Bounded delayed pulse lifecycle:** add
  `spell/PendingPulseService.java`, owned by `CastService` like
  `EffectScheduler`/`CombatStatusService`:
  - Stores bounded pending pulse records (owner UUID, dimension, due tick,
    blueprint/context snapshot, center, direction, shape, potency) with cap
    `caps.maxPendingAftershocks` (hard `256`); drops new schedules with debug
    log when full; rejects delay outside clamped range.
  - Ticked from `CastService.tick(server, now)`; resolves only the owner's
    loaded level and bounded `level.getEntities` query, checks
    `level.hasChunkAt(center)`/AABB stays in loaded chunks (no chunk loads),
    owner online/loaded/alive/not spectator/not removed, target eligibility,
    candidate/target caps, LOS, and max duration; invokes the pulse; expires
    after due tick.
  - Cleanup hooks in `CastService.registerEvents`/`reset`:
    `SERVER_STOPPING`/reset clear all; owner `AFTER_DEATH`, `ServerPlayerEvents.LEAVE`,
    `ServerEntityEvents.ENTITY_UNLOAD` cancel pending pulses owned by that
    entity; no persistent state; `pendingPulseCount()` diagnostics for
    selftests/stress.
- Existing mutations on new Forms/Modifiers (document + test):
  - Ember Cinder applies per hit; Flare radius bonus applies to area bursts and
    widens Cone half-angle via `flareConeHalfAngleBonusDegrees`; Detonate stacks
    additively with Flare radius, capped by `maxAreaRadius`.
  - Gale Gust/Updraft apply per target; falloff scales impulse via power scale.
  - Rime Deep Chill/Frostbite check per-target state before that hit's own
    control; work on Beam/Cone/Chain/Pierce/Detonate/pulse.
  - Shock Overload boosts only the single primary target; Shock Chain mutation
    triggers only from primary targets (Flick/Ward/Split child/Beam first/Cone
    nearest; not Blink), uses existing `shockChain*` config/behavior, excludes
    all targets reserved/applied in that delivery plus existing area exclusion.
  - Rend Deep Cut/Sunder apply per delivered hit; bleed stacks from multi-target
    deliveries/Chain/Pierce as normal, bounded by existing status service.
  - Quake Aftershock/Fault Line as above; Chain on Quake hops apply single-target
    Quake without spawning extra pulses; Pierce on Flick/Beam works with Quake
    pulse at the final impact point; Detonate on a Quake-capable Form adds its
    radius bonus to the Quake pulse instead of a second burst;
    Split+Quake children are separate primary impacts each bounded by existing
    split/chain/pulse caps.

### 3.6 Modifier semantics and combination caps

- **Chain modifier** (`spell/modifiers/ChainModifier.java`):
  - Applies to all Forms. New config: `chainRange = 6.0`,
    `chainMaxJumps = 2` (clamp `0..4`), `chainFalloff = 0.65`
    (clamp `0.1..1.0`). These are independent additive fields; existing
    `shockChain*` fields and mutation behavior stay unchanged.
  - After a Form's initial delivery resolves (including its Detonate/Quake
    area component), if at least one direct/initial target was hit, choose the chain
    origin deterministically as the Form's primary hit target (Flick direct/
    Ward attacker/Beam first/Cone nearest/Split child; Blink uses its nearest
    arrival target as origin only for the general modifier, while Shock's
    mutation delegation stays primary-only as in v0.1.3).
  - Select up to `min(chainMaxJumps, HARD_MAX_CHAIN_JUMPS)` hops. Each hop: box
    around previous target body center inflated by `chainRange`, candidate cap
    `caps.maxCandidateEntitiesPerHit`, filter alive/not spectator/eligible,
    exclude caster, all `CastHits` reserved/applied IDs (initial delivery,
    chain targets), and require LOS from previous target eye to candidate eye;
    order by `(distanceSquared ascending, UUID)`; choose first valid candidate.
    Apply Effect as non-primary using `context.withPower(power.scale(
    chainFalloff^hop))` (1-based hop), record trial events and emit
    `modifier_chain` cue. A hop target never reselects/jumps recursively beyond
    the bounded loop; no chain from area/detonate/pulse secondary targets.
  - Refactor Shock mutation's pure ordering/selection to share
    `ChainModifier` / `TargetChainMath` helpers but keep its exact old formula,
    config fields (`shockChain*`), primary-only trigger, and double-hit
    exclusions so v0.1.3 Shock Chain tests and behavior are unchanged.
- **Pierce modifier** (`spell/modifiers/PierceModifier.java`):
  - Applies to Flick and Beam. Config `caps.maxPierceTargets = 3`
    (hard `HARD_MAX_PIERCE_TARGETS = 5`, clamp `1..5`) and
    `spells.pierceFalloff = 0.7` (clamp `0.1..1.0`). Target index 0 has potency
    `1.0` (primary); subsequent targets use `pierceFalloff^i` (non-primary),
    total targets capped by `min(caps.maxPierceTargets, HARD_MAX_PIERCE_TARGETS)`.
  - Flick: initial projectile tracks pierced UUIDs and continues after
    applying each hit instead of discarding on first entity; stops on block
    hit, lifetime, or when target cap reached (then runs normal impact finalize
    at that position). No duplicate entity hit; `CastHits` prevents modifiers
    from double-hitting pierced targets. Without Pierce, Flick behavior is
    exactly v0.1.3.
  - Beam: selects subsequent targets along ray in distance order instead of
    stopping after the first; stops at first solid block; same cap/falloff.
  - Pierce extra targets never trigger primary-only mutation hooks.
- **Detonate modifier** (`spell/modifiers/DetonateModifier.java` + shared
  `EffectApplier` helpers):
  - Applies to Flick, Beam, Ward, Blink. It generalizes Flare's area burst:
    shared `areaRadius(context)` includes `detonateBonusRadius = 1.0`
    (clamp `0..4`) when the modifier is present, adds Flare bonus when Ember
    has Flare (additive), adds Quake base radius when Quake, and clamps to
    `spells.maxAreaRadius` (`8.0`, clamp `1..16`).
  - Flick: already applies direct + area if radius > 0; Detonate enables a
    radius-1 burst even at size 0 and adds +1 to existing radii. Behavior for
    pages without Detonate unchanged.
  - Beam: after ray hits, creates one area burst centered at the Beam impact
    point (first target center, else block hit, else ray endpoint) with shape
    default SPHERE (Fault Line applies only to Quake pulse); targets within
    radius, LOS from center, valid eligibility, deterministic order, excluding
    all Beam/CastHits targets, capped by
    `min(caps.maxDetonateTargets, HARD_MAX_DETONATE_TARGETS)` and candidate cap.
  - Ward: retaliation primary attacker then optional burst centered at attacker
    if effective radius > 0 (Detonate or Quake base), excluding attacker and
    already-hit IDs. Without Detonate/Quake, Ward behavior unchanged.
  - Blink: arrival burst radius uses shared `areaRadius` (so Detonate adds +1
    at size 0 and additive radius); existing Blink arrival semantics for old
    pages unchanged. Chain runs after arrival and excludes arrival targets.
  - Cone: incompatible with Detonate (already an area blast); Flare still widens
    its cone angle.
  - No second burst for Quake-effect pages: Detonate adds its radius bonus to
    the single Quake pulse instead.
- **Split modifier** (`spell/modifiers/SplitModifier.java`, `FlickProjectile`):
  - Compatibility comes from `FormWord.compatibleModifiers` and
    `FormWord.projectileProducing`; remove hard-coded `WordRegistry.FLICK`
    checks in the projectile path. Flick is the only `projectileProducing` Form
    in v0.1.4, so acceptance/behavior is identical to v0.1.3: max
    `min(caps.maxSplitChildrenPerProjectile, 2)` children, 0.6 child potency,
    children `canSplit=false`, no recursive split. Split conflicts with
    Chain/Pierce/Detonate (3.2) and remains compatible with Quake/other Effects.
- **Modifier combinations:** at most 2 modifiers per blueprint (hard cap 2).
  Allowed pairs among different Forms follow the matrix and conflict table:
  Flick can take any non-conflicting pair of {Pierce,Chain,Detonate} (e.g.
  Chain+Pierce, Chain+Detonate, Pierce+Detonate); Beam can take
  Pierce+Chain/Pierce+Detonate/Chain+Detonate; Ward/Blink Chain+Detonate;
  Cone Chain only. Runtime effects of allowed pairs compose untouched through
  the shared `CastHits` set: initial/pierced/detonated/pulse targets are
  reserved and excluded from later chain hops, and chain hops do not detonate
  or re-pierce. All per-cast target counts remain bounded by the new caps and
  `maxCandidateEntitiesPerHit`.

### 3.7 Preview metrics, protocol, and UI

- Add pure `balance/PreviewMetrics.java`:
  ```java
  public record PreviewMetrics(int maxTargets, double areaBlocks, double expectedTotalDamage) {
      public static PreviewMetrics compute(Blueprint blueprint, ServerConfig config, WandTier tier);
  }
  ```
  - `maxTargets` = bounded maximum target applications expected for the cast:
    primary + Pierce extra targets + Chain jumps + Detonate/Quake pulse target
    cap + Aftershock second-pulse targets when applicable, clamped/clamped by
    config caps; documented per Form/Modifier and pinned by tests (examples:
    plain Flick+Ember = 1; Cone = cone target cap; Flick+Ember+Pierce = pierce
    target cap; +Chain adds chain jumps; Quake Aftershock adds pulse target cap;
    Blink with size 0/Detonate = detonate target cap when burst exists).
  - `areaBlocks` = square-block footprint of the largest relevant area/shape
    (`0` for single-target deliveries): sphere `π r²` using effective area
    radius; cone sector `halfAngleRad * range²`; line/fault corridor
    `2 * halfWidth * length`; deterministic and uses the same pure geometry/
    cap helpers as runtime.
  - `expectedTotalDamage` = nominal direct damage summed across expected capped
    target applications using the preview tier's `SpellPower.damage` and pure
    Effect damage formulas, applying Pierce/Chain falloff factors and
    Aftershock potency; excludes damage-over-time burn/bleed ticks, armor/
    Resistance/immunity, state-conditional bonuses such as Frostbite, and
    control-only effects (Gale = 0); deterministic and documented.
- Extend `ForgePreviewS2C` by appending fields `int maxTargets`,
  `double areaBlocks`, `double expectedTotalDamage` after `focusPoints` (write/
  read in same order; constructor sanitizes non-negative/finite defaults to 0).
  Update all constructor call sites (`TableRequestHandler` success/error
  placeholders) and `CastPayloadCodecTest` round-trip/default cases. Update
  `TableRequestHandler.buildPreview` to compute via `PreviewMetrics.compute`
  using the same tier as `SpellPower.of`. No `TableSyncS2C`/`GrimoireSyncS2C`
  field growth required; their `effectSummary` remains informative.
- `PreviewPanel` adds one wrapped metric line (localized keys) in
  `measureContentHeight` and `renderContent`, with height math updated so text
  never overflows. `CostModel.summarize`/`effectDetail`/`mutationDescription`
  add Beam/Cone/Quake/Aftershock/Fault Line/Chain/Pierce/Detonate wording and
  distinguish mutation "Shock Chain" from modifier "Chain"; existing page
  costs/signatures unchanged.
- Forge UI (`client/ui/ForgeTab.java`): replace `boolean splitSelected` with a
  `LinkedHashSet<Identifier> selectedModifiers`; allow toggling any known
  ModifierWord chip (including Split/Chain/Pierce/Detonate) and build the
  sorted modifier list in `buildDraft()`; `onSync` filters unknown/unlearned
  modifiers; `refreshChipSelection` checks membership; clear/reset resets the
  set. The server remains authoritative for applicability/caps/conflicts and
  returns error codes shown by PreviewPanel. Update `TableDebugFixtures`
  constructors for new FormWord/ModifierWord records; layout fixture already
  wraps/scrolled grids and must be re-smoke-tested with 15 Words.
- `SpellFeedback`/`ParticleTrails`: add cosmetic cues for `beam_cast`,
  `cone_cast`, `quake_pulse` (particle ring + existing `GALE_BURST`/sound
  fallback), `modifier_chain` (electric sparks + shock sound),
  `modifier_detonate` (impact burst), and map `quake` in `impactBurst`/
  `impactSound` (reuse existing sounds; new localized subtitles if any new
  sound keys are added). No gameplay authority in feedback; bounded/64-block
  local as existing.

### 3.8 Config defaults, clamps, and compatibility

`ServerConfig.CURRENT_SCHEMA_VERSION` stays `1`; all fields are additive with
defaults/clamps; old operator values are preserved; arrays reset to defaults
with a warning if null/wrong length.

**New hard caps/constants (`ServerConfig`):**

| Constant | Value |
|---|---:|
| `HARD_MAX_MODIFIERS_PER_BLUEPRINT` | 2 |
| `HARD_MAX_CONE_TARGETS` | 16 |
| `HARD_MAX_PIERCE_TARGETS` | 5 |
| `HARD_MAX_DETONATE_TARGETS` | 16 |
| `HARD_MAX_CHAIN_JUMPS` | 4 |
| `HARD_MAX_PENDING_AFTERSHOCKS` | 256 |
| `HARD_MAX_AREA_RADIUS_CAP` | 16.0 |

**New `caps` fields (default / clamp):**

| Field | Default | Clamp |
|---|---:|---|
| `maxModifiersPerBlueprint` | 2 | `0..2` |
| `maxConeTargets` | 6 | `1..16` |
| `maxPierceTargets` | 3 | `1..5` |
| `maxDetonateTargets` | 8 | `1..16` |
| `maxPendingAftershocks` | 128 | `0..256` |

Existing `caps` fields unchanged (`maxProjectilesPerCaster=8`,
`maxSplitChildrenPerProjectile=2`, `maxCandidateEntitiesPerHit=16`,
`maxBleedStacksPerTarget=5`, `maxActiveStatuses=256`).

**New `spells` fields (default / clamp):**

| Group | Field | Default | Clamp |
|---|---|---:|---|
| Beam | `beamRanges` | `{12, 16, 20}` | each `1..32`, length 3 |
| Beam | `beamHitRadius` | 0.35 | `0.0..2.0` |
| Cone | `coneRanges` | `{4, 6, 8}` | each `1..32`, length 3 |
| Cone | `coneHalfAnglesDegrees` | `{30.0, 40.0, 50.0}` | each `5.0..80.0`, length 3 |
| Cone/Flare | `flareConeHalfAngleBonusDegrees` | 10.0 | `0.0..45.0` |
| Quake | `quakeDamage` | 6.0 | `0.0..100.0` |
| Quake | `quakeBaseRadius` | 2.0 | `0.0..8.0` |
| Quake | `quakeKnockbackHorizontal` | 3.0 | `0.0..10.0` |
| Quake | `quakeKnockbackUpward` | 0.4 | `0.0..10.0` |
| Quake | `quakeStaggerTicks` | 30 | `0..100` |
| Quake | `quakeStaggerAmplifier` | 0 | `0..4` |
| Quake | `quakeAftershockDelayTicks` | 20 | `1..100` |
| Quake | `quakeAftershockPotency` | 0.6 | `0.0..2.0` |
| Quake | `quakeFaultLineLengths` | `{4.0, 6.0, 8.0}` | each `1.0..16.0`, length 3 |
| Quake | `quakeFaultLineWidth` | 1.5 | `0.5..4.0` |
| Area | `maxAreaRadius` | 8.0 | `1.0..16.0` |
| Modifier | `chainRange` | 6.0 | `0.0..64.0` |
| Modifier | `chainMaxJumps` | 2 | `0..4` |
| Modifier | `chainFalloff` | 0.65 | `0.1..1.0` |
| Modifier | `pierceFalloff` | 0.7 | `0.1..1.0` |
| Modifier | `detonateBonusRadius` | 1.0 | `0.0..4.0` |

Existing `shockChainRange/MaxJumps/Falloff` fields and behavior remain
untouched for the `shock_chain` mutation. `Split` fields unchanged.
`BalanceDefaults` gets the new Word weights/forms/mutations/effect factors and
builder setters for config override coverage; `ServerConfig.toBalanceDefaults`
fills missing new Word/mutation/form/effect entries from defaults without
overwriting existing custom values. `ServerConfigDefaultsTest`,
`ServerConfigMergeTest` (old config JSON missing all new fields keeps old
overrides and gains new defaults), and clamp tests cover these.

### 3.9 Backward compatibility and persistence

- No `BalanceDefaults.BLUEPRINT_SCHEMA_VERSION` bump (`1`), no `BlueprintCodec`
  shape change (existing modifier array already supports multiple sorted IDs),
  no `SpellSignature` changes for existing pages, no `PlayerProgress`/
  `ProgressCodec` schema bump.
- Existing v0.1.3 pages remain valid and behave identically. New Words/mutations
  are learned through the existing research/mutation flow (`knownWords` count
  starts at 4; new recipes/mutations appear automatically from registries).
- Old `shock_chain` pages keep using `shockChain*` config/ehavior; old Flare
  pages keep +1 radius; old Split pages keep Flick-only behavior; old Ember/
  Gale/Rime/Shock/Rend Flick/Ward/Blink pages keep costs and results. New
  ForgePreview fields are additive at the end; clients and servers must match
  mod versions as before (README notes this).
- Quake/Aftershock pending pulses and all delivery state are server-memory only,
  cleaned on reset/stop/death/logout/unload; no world/player data schema change.

### 3.10 Word roles, weaknesses, and cross-Word interactions

| Word | Role | Weakness | Three+ cross-Word interactions |
|---|---|---|---|
| Beam Form | Instant hitscan straight line; precise, no travel time; size/dials scale pulse/area | Blocked by solids; higher Weight/cooldown; single target without Pierce; LOS/loaded-chunk bounded | Beam+Ember ignites line target; Beam+Gale pushes; Beam+Rime controls; Beam+Shock/Overload primary burst; Beam+Rend stacks bleed; Beam+Quake pulse; Beam+Pierce/Chain/Detonate |
| Cone Form | Short wide directional blast; nearest target primary, cap targets | Short range; wide cone can catch allies? (targeting rules still apply); no Pierce/Detonate/Split | Cone+Ember area ignite; Cone+Gale group push; Cone+Rime group slow; Cone+Shock/Overload nearest + Chain; Cone+Rend group bleed; Cone+Quake pulse/shape |
| Quake Effect | Armor-respecting physical area impact with heavy knockback/stagger; Aftershock delayed pulse/Fault Line direction | Delayed/positional; armor reduces; no lingering DoT; bounded pulse/pending caps | Flick/Beam/Cone/Ward/Blink delivery changes pulse center; Detonate modifier adds radius; Chain hops single-target; Pierce line + final pulse; Split children bounded; works with Rime/Shock/Rend/Ember/Gale combo |
| Chain Modifier | General deterministic capped jumps with per-hop falloff; triggers from primary/initial target | Excludes same-delivery targets; LOS/candidate cap; conflicts with Split; `shock_chain` mutation conflict | Works with all six Effects and all Forms; Chain+Pierce excludes pierced targets; Chain+Detonate excludes burst targets; Chain+Quake hops; Chain+Ward/Blink extends reach |
| Pierce Modifier | Line/projectile pass-through capped targets with falloff | Only Flick/Beam; stops on blocks; extra targets non-primary; conflicts with Split | Flick/Beam + every Effect; Pierce+Chain; Pierce+Detonate; Pierce+Rend stacks bleed; Pierce+Ember burns line; Pierce+Quake final pulse |
| Detonate Modifier | Impact area burst generalizing Flare; additive radius with Flare capped | Only Flick/Beam/Ward/Blink; not Cone; excludes initial hits; radius/target caps | Flick/Beam/Ward/Blink + every Effect; Ember+Flare additive; Quake pulse radius; Rend/Sunder/Rime/Shock/Gale area applications; Chain after burst |

---

## 4. Execution phases

Keep each phase in a small commit. Run unit tests after each phase; do not
advance to v0.1.5 graph work until this vocabulary and metadata are settled.

### Phase 1 — Catalogue, config, damage type, research/trials/voice, and baseline tests

Files: `word/{FormWord,ModifierWord,WordRegistry}.java`,
`progression/{MutationRegistry,TrialDefinition}.java`,
`research/ResearchRecipe.java`, `registry/ModDamageTypes.java`,
`config/ServerConfig.java`, `balance/BalanceDefaults.java`,
`assets/voicesorcery/lang/en_us.json`, `voice/SpokenNames.java`,
`data/voicesorcery/damage_type/quake.json`, plus tests listed below and
`client/ui/TableDebugFixtures.java` constructor updates if needed to compile.

Steps:

1. Extend `FormWord` with `projectileProducing` and `compatibleModifiers`;
   simplify `ModifierWord` accordingly; register Beam/Cone Forms, Quake Effect,
   Chain/Pierce/Detonate modifiers with weights/sources and metadata matrix
   from 3.1/3.2; add Quake mutations.
2. Add Quake damage type JSON/helper + localization death key; add research
   recipes 6–11 and trial definitions/applicability/recording hooks (append enum
   values; scoped conditions preserve old page selections); add spoken words
   and localization keys/descriptions.
3. Add config fields/clamps/caps/constants, array validation, defaults in
   `BalanceDefaults`, `toBalanceDefaults` additive handling; update
   `DebugCommands.kit` research materials as needed.
4. Update/add unit tests: `WordRegistryTest` (15 Words, 5/6/4 categories,
   metadata matrix, Split projectile metadata, old words unchanged),
   `MutationRegistryTest` (12 mutations, Quake pair),
   `TrialSelectionTest` (enumerate all valid v0.1.4 blueprints; old pages
   selection regression), `BalanceDefaultsTest`, `ServerConfigDefaultsTest`,
   `ServerConfigMergeTest`, `SpokenNamesTest`, `DamageTypeResourceTest`
   (quake file/tags/11 recipes/new localization keys), `BlueprintCodecTest`
   (old schema/signatures unchanged, new pages round-trip), and
   `BlueprintValidatorTest` metadata/count/conflict errors once validator
   helpers land in Phase 2 (or add pure skeleton here).
5. Run `./gradlew test --tests 'dev.voicesorcery.*'` and `git diff --check`.

### Phase 2 — Delivery geometry, CastHits, Beam/Cone Forms, and Quake Effect

Files: new `spell/CastHits.java`, `spell/geometry/{BeamGeometry,ConeGeometry,
QuakePulse,FaultLineGeometry}.java`, `spell/forms/{BeamForm,ConeForm}.java`,
`spell/effects/QuakeEffect.java`, `spell/effects/SpellEffects.java`,
`spell/SpellExecutor.java`, `spell/SpellContext.java`,
`spell/EffectApplier.java`, `spell/FlickProjectile.java`,
`spell/PendingPulseService.java`, `spell/CastService.java`,
`spell/WardManager.java`, `client/render/ParticleTrails.java`,
`spell/SpellFeedback.java`; tests new `BeamGeometryTest`, `ConeGeometryTest`,
`QuakeEffectTest`, `QuakePulseTest`, update `EffectScalingTest` and policy tests.

Steps:

1. Implement `CastHits` and thread optional hit guard through `SpellContext`
   (compatibility constructors preserve old signatures/behavior); update
   `EffectApplier` helpers to support reserved/applied exclusion, deterministic
   distance+UUID ordering, shared `areaRadius` formula (size + Flare + Detonate
   + Quake base, capped by `maxAreaRadius`), and optional scaled-power calls.
   Keep existing Flick/Ward/Blink behavior for blueprints without new Words.
2. Implement pure Beam/Cone geometry and runtime `BeamForm`/`ConeForm` with
   loaded-chunk-safe ray/block LOS, candidate/target caps, deterministic order,
   primary rule, and feedback cues; register in `SpellExecutor`.
3. Implement `QuakeEffect` damage (armor-respecting quake damage type), heavy
   knockback, stagger (preserve stronger/longer existing Slowness), AOQ
   single-target plus Form-level Quake pulse, Aftershock scheduling, Fault Line
   shape, and `PendingPulseService` bounded cap/lifecycle cleanup wired into
   `CastService`.
4. Update existing Shock mutation Chain to share pure ordering helpers while
   preserving exact v0.1.3 behavior and tests; extend Flick/Ward/Blink/Beam/Cone
   delivery paths for Quake pulse/Fault Line/Aftershock without changing old
   page results.
5. Add unit tests for geometry thresholds, block LOS, loaded-chunk/ray bounds,
   deterministic tie ordering, caps, Quake scaling/knockback/stagger,
   Aftershock schedule/potency/cancel, Fault Line corridor, no-random/no-
   chunk-load/no-mob-ID policy scans, and old v0.1.3 effect/form behavior.

### Phase 3 — Modifiers: applicability, Chain, Pierce, Detonate, Split

Files: new `spell/modifiers/{ChainModifier,PierceModifier,DetonateModifier}.java`,
update `spell/modifiers/SplitModifier.java`, `spell/FlickProjectile.java`,
`spell/EffectApplier.java`, `spell/SpellTargeting.java` (if needed),
`blueprint/{BlueprintError,BlueprintValidator}.java`,
`config/ServerConfig.java` (validator cap plumbing), `word/WordRegistry.java`
helper if not already; tests new `ModifierRulesTest`, `ChainModifierTest`,
`PierceModifierTest`, `DetonateModifierTest`, update `ShockEffectTest`,
`BlueprintValidatorTest`, `BlueprintCodecTest`, `StatusPolicyTest`.

Steps:

1. Finish validator changes: per-Form modifier check, max modifier cap
   (`MODIFIER_LIMIT_EXCEEDED`), conflicts (`MODIFIER_CONFLICT`: Split vs
   Pierce/Chain/Detonate; mutation `SHOCK_CHAIN` vs modifier `CHAIN`), canonical
   modifier ordering unchanged; pass config cap at server call sites. Ensure
   error codes/localization and old blueprint validation unchanged.
2. Implement `ChainModifier`: deterministic hop selection with shared
   `TargetChainMath`, LOS, candidate cap, `CastHits` exclusion of initial/
   pierced/detonated targets, potency falloff via scaled context, non-primary
   effect application, trial events/feedback, no recursion beyond hop cap.
   Keep Shock mutation Chain behavior/config untouched and refactor its pure
   selector to shared helper.
3. Implement `PierceModifier`: Flick projectile piercing UUID tracking/
   continuation/finalize point with cap/falloff; Beam pierced target list/
   falloff/order; non-primary extra targets; no block bypass.
4. Implement `DetonateModifier` and shared radius helpers: additive
   Flare+Detonate+Quake radius capped; Beam/Ward/Blink/Flick burst application at
   impact center with exclusions/candidate/target caps, deterministic ordering,
   LOS, and no duplicate hits; Cone remains incompatible.
5. Generalize Split metadata: remove hard-coded Flick checks, use
   `FormWord.projectileProducing`/`compatibleModifiers`, preserve child cap/
   potency/no-re-split behavior; verify old Split pages identical and future
   metadata path validated by tests.
6. Add combination tests for Chain+Pierce, Chain+Detonate, Pierce+Detonate,
   Split conflicts, mutation conflict, Quake+new modifiers, every compatible
   Form×Effect×Modifier pair (representative matrix + unit coverage), old
   Shock Chain mutation pages unchanged. Run unit tests + `git diff --check`.

### Phase 4 — Progression/UI/preview integration and world self-tests

Files: `balance/PreviewMetrics.java` (new), `balance/CostModel.java`,
`network/ForgePreviewS2C.java`, `table/TableRequestHandler.java`,
`client/ui/ForgeTab.java`, `client/ui/widgets/PreviewPanel.java`,
`client/ui/TableDebugFixtures.java` (if not fully updated),
`debug/Phase9SelfTest.java` (new), `command/DebugCommands.java`
(`phase9selftest`), `scripts/phase9-selftest.py` (new), updates to
`debug/Phase{3,4,5,6,8}SelfTest.java`, `debug/CastStressTest.java`,
`scripts/phase{3,4,5,6,8}-selftest.py`, `scripts/phase7-stress.py`, plus
`SpellFeedback`/`ParticleTrails`/localization keys if not finished earlier.

Steps:

1. Implement `PreviewMetrics` pure computation + `CostModel` summaries for new
   Words/mutations/modifiers; append ForgePreview fields; update
   `TableRequestHandler` invalid/available constructors and preview computation;
   update `PreviewPanel` height/render; update `CastPayloadCodecTest`,
   `PreviewMetricsTest`, `CostModelTest`, `TableLayoutTest` fixtures.
2. Update `ForgeTab` to multi-modifier selection (`linked set`), generic chip
   toggling, dial enablement for Beam/Cone, and preview refresh; update
   `TableDebugFixtures`/layout tests for 15 Words; verify responsive Forge/
   Research/Grimoire/mutation UI flows automatically/smoke where possible.
3. Update Phase 4/5 selftests expectations: 11 research recipes, 15 Words,
   new recipe/mutation flows, Forge selected modifiers, preview metrics
   fields/labels, old knownWords=4 first attunement unchanged, research items
   in debug kit. Update Phase 3/6/8 matrices/counts for Quake and new Forms/
   modifiers without removing existing checks (Beam/Cone/Quake representative
   casts; existing Flick/Ward/Blink Shock/Rend checks preserved).
4. Add `Phase9SelfTest` + `DebugCommands` command + `scripts/phase9-selftest.py`
   covering:
   - Beam: hits only first target without Pierce, distances/ordering, block
     LOS/ray stop, unloaded chunk no-load, target/candidate caps, works with
     all six Effects; Beam+Pierce cap/falloff/block stop; Beam+Chain/Detonate;
   - Cone: range/half-angle edges, LOS wall block, nearest primary ordering,
     target cap, works with all six Effects, Chain excludes cone-hit targets,
     Flare widens angle;
   - Quake: physical damage/fire-immune/armored outcomes, heavy knockback/
     stagger preserving Rime slow, pulse on all Forms, Aftershock timing/
     potency/caps/cleanup on death/logout/unload/reset/server stop, Fault Line
     direction/length/width, Detonate radius cap interaction, Chain/Pierce/
     Split combinations bounded;
   - Modifiers: deterministic Chain/Pierce ordering ties by UUID, hop/target
     caps, falloff, no recursion, no double hits, Detonate burst targets/LOS/
     caps, Flare+Detonate additive capped, conflict/cap validation errors,
     old v0.1.3 pages/signatures/casts unchanged (including `shock_chain` and
     Split Flick behavior), preview metrics/feedback/localization keys;
   - Policy checks: no random APIs, no hard-coded mob ids, no chunk loads in
     new production packages; no client class loading on dedicated server.
5. Update `CastStressTest` rotation to include Beam/Cone/Quake/Pierce/Chain/
   Detonate/Aftershock pages, track pending pulses and statuses, drain queued
   pulses, assert zero leaked sessions/projectiles/pulses/statuses and bounded
   tick time; update `phase7-stress.py` expected checks if needed.

### Phase 5 — Verification, docs, release, and rollback checkpoint

- Run full unit/build + dedicated-server selftest matrix and stress (see 5).
- Bump `gradle.properties` to `version=0.1.4`; verify
  `build/libs/voicesorcery-0.1.4.jar`.
- Update `README.md` (v0.1.4, 15 Words = 5 Forms/6 Effects/4 Modifiers, new
  Forms/Quake/Modifiers roles, 11 research recipes, new config defaults/caps,
  preview metrics, old-page compatibility/version matching, build/test output
  names/selftest list), `docs/server-setup.md` (new defaults/clamps/caps,
  Beam/Cone/Quake/pulse cleanup, modifier conflicts/combinations, upgrade note
  for additive config fields, old configs preserved), `docs/playtest-notes.md`
  (manual v0.1.4 checklist for Beam/Cone geometry, Quake mutations, modifier
  combos/conflicts, preview metrics, Forge UI scrolling with 15 Words, old page
  regression), `docs/test-report.md` (latest results/checklist status),
  `PROGRESS.md` (v0.1.4 summary/evidence), and `roadmap.md` status when
  verification passes.
- Commit as release checkpoint tagged `v0.1.4` with backup/tag instructions.

---

## 5. Verification and tests

### Unit / build commands

```bash
export JAVA_HOME=~/.local/jdk25   # or path to JDK 25; Loom 1.19 requires it
./gradlew build test
./gradlew test --tests 'dev.voicesorcery.*'
git diff --check
```

Required JUnit coverage (at minimum):

- Catalogue/config/protocol/progression: `WordRegistryTest` (15 Words, 5 forms,
  6 effects, 4 modifiers, metadata matrix, Split only Flick/projectile flag),
  `MutationRegistryTest` (12 mutations, Quake pair, Shock Chain id stable),
  `TrialSelectionTest` (all valid v0.1.4 pages deterministic 3 trials/2 average,
  old v0.1.3 page selections unchanged), `BalanceDefaultsTest`, `CostModelTest`
  (new summaries/weights/cooldowns/area factor), `ServerConfigDefaultsTest`,
  `ServerConfigMergeTest` (old config values preserved + new fields defaulted/
  clamped/caps), `SpokenNamesTest`, `DamageTypeResourceTest` (quake JSON,
  unchanged tags, 11 recipes, new localization keys), `BlueprintValidatorTest`
  (form metadata, max modifiers, conflicts, weight caps, new pages valid),
  `BlueprintCodecTest` (schema 1/old signatures unchanged, new pages/modifier
  lists round-trip), `ProgressCodecTest`, `CastPayloadCodecTest` (appended
  preview fields), `TableLayoutTest` (15 Words/fixtures/responsive Forge),
  `PreviewMetricsTest` (target count/area/damage formulas/caps), policy tests.
- Pure delivery/effect math: `BeamGeometryTest`, `ConeGeometryTest`,
  `QuakeEffectTest`, `QuakePulseTest`, `ChainModifierTest`,
  `PierceModifierTest`, `DetonateModifierTest`, `ModifierRulesTest`,
  `ShockEffectTest` (old mutation unchanged + shared helpers),
  `EffectScalingTest`/`RimeEffectTest`/`RendEffectTest` (new forms/mods behave
  per rules), `DamageServiceTest` (Quake outcome/immunity/resistance),
  `StatusMathTest`/`StatusPolicyTest` (no random/mob IDs/chunk loads; existing
  status bounds), no client class loading on dedicated server.
- `BalanceBudgetTest`: existing profiles and v0.1.3 benchmarks unchanged; add
  Quake fire-immune/armored/boss profiles and Beam/Cone delivery checks; assert
  no RNG, deterministic outcomes, bounded caps, old Ember/Gale/Rime/Shock/Rend
  pages still pass.

### Dedicated-server world self-tests

```bash
# Use backups of ignored run/config/voicesorcery/server.json and
# run/server.properties; scripts enable RCON/debug temporarily and restore.
./gradlew runServer   # or let scripts launch it
python3 scripts/phase3-selftest.py
python3 scripts/phase4-selftest.py
python3 scripts/phase5-selftest.py
python3 scripts/phase6-selftest.py
python3 scripts/phase8-selftest.py
python3 scripts/phase9-selftest.py
python3 scripts/phase7-stress.py 30 8
```

Exit criteria: all unit tests pass; Phase 3–6 updated selftests pass; Phase 8
and new Phase 9 pass (Beam/Cone geometry/LOS/target caps/no chunk loads,
deterministic Chain/Pierce ordering, Quake/Aftershock/Fault Line, modifier
combinations/conflicts, preview metrics/feedback, old pages unchanged); stress
shows no leaked sessions, projectiles, statuses, or pending pulses and bounded
tick time; dedicated server log has no client classes; jar builds as
`build/libs/voicesorcery-0.1.4.jar`; client UI smoke (where automated/manual)
verifies Forge/Words/Research/modifier chips and preview metrics at multiple
window/GUI scales.

---

## 6. Risks, mitigations, rollback, and checks

### Risks and mitigations

- **Beam/Cone geometry LOS and chunk loading:** put pure math in geometry
  classes, bound rays/sweeps to loaded chunks with `hasChunkAt`/loaded-entity
  queries only, never block/chunk scans or loads; world selftests assert no
  orphan chunk loads and walls stop hits; deterministic `(distance, UUID)`
  ordering tests.
- **Modifier combinations cause double hits or recursive work:** central
  `CastHits` reservation/applied set, exclusions for Chain/Pierce/Detonate/Quake
  pulse, non-primary secondary applications, max 2 modifiers + explicit conflict
  rules, per-cast candidate/target/chain/pierce/detonate caps, no recursion from
  hops/secondary targets; matrix tests cover allowed pairs.
- **Shock mutation regression while sharing Chain helpers:** keep `shock_chain`
  on existing `shockChain*` config/primary-only trigger/area exclusion and
  duplicate code only if needed in pure helper; old v0.1.3 ShockChain tests and
  selftests pinned, and validator rejects mutation+modifier conflict.
- **Quake Aftershock delayed state leaks / delayed pulses outlive caster:** add
  bounded `PendingPulseService` with hard/config cap, due-tick expiry, owner
  death/logout/unload cancellation, server-stop/reset clear, loaded-only target
  resolution, and stress/selftest assertions; no persistence.
- **Quake + existing slow control identity:** stagger merges Slowness without
  shortening/weakening stronger/longer existing Rime slow; tests cover Rime
  followed/preceded by Quake.
- **Preview metrics drift from runtime:** compute via shared pure geometry/cap
  helpers and Effect pure formulas; document exclusions; pin examples in
  `PreviewMetricsTest`/Phase5; sanitize appended network fields and update codec
  tests.
- **Old config values hide new defaults / protocol mismatch:** additive fields
  with clamps/default merge preserve old `server.json`; docs explain regeneration
  caveat and matching client/server versions; old blueprint/progress tests pin
  compatibility.
- **Forge UI overflow with 15 Words and multi-modifier chips:** generic
  selected-modifier set reuses existing `TableScrollArea`/wrapping grid; test
  layout fixtures at small/large scales and manual smoke.
- **Research/trial counts change chips/cards:** existing scrollable layouts
  handle 11 recipes/15 Words; update Phase4/5 expectations and UI smoke.
- **Quake damage type validation:** add JSON + localization/tag resource tests;
  keep existing five damage types/tags unchanged; reuse `DamageService` so
  armor/fire-immune/Resistance behavior is consistent.

### Rollback

- Keep each phase in a small commit; tag release checkpoint `v0.1.4`.
- No blueprint/progress/config schema bump (config schema stays 1, additive
  fields ignored by older Gson), no persistent status/pulse state, and no
  network changes to cast/table sync payload shapes beyond appended
  `ForgePreviewS2C` fields (matching-version clients/servers required). Rollback
  is a code/docs/config revert: restore `build/libs/voicesorcery-0.1.3.jar` (or
  previous build) and revert commits, keeping backups of `initial`/`server.json`
  and world saves.
- Old v0.1.3 pages remain valid/castable on rollback. New v0.1.4 pages using
  Beam/Cone/Quake/Chain/Pierce/Detonate (or new mutations) are unknown to
  v0.1.3 and should be removed/ignored rather than expected to cast; do not
  downgrade with active selftest/admin state without restarting the server.
  Existing `shock_chain`/Flare/Split pages and all old signatures remain
  unchanged on both versions. Extra new fields in `server.json` are ignored by
  v0.1.3 Gson and existing operator values stay intact; regenerate config to
  receive v0.1.4 defaults if desired.
- If a delayed-pulse or modifier cleanup defect ships, operators can disable
  debug commands and restart; `CastService.reset()`/`PendingPulseService.clear()`
  on server stop removes runtime state, and no chunk/world data is modified by
  spells.

### Checks to confirm during implementation

- Confirm exact 1.21.11 item constants for the six new research recipes.
- Confirm config array defaults and old-config merge behavior tests before
  relying on new `beamRanges`/`coneRanges`/`quakeFaultLineLengths` values.
- Confirm `CastPayloadCodecTest`/Phase5 preview checks and all
  `ForgePreviewS2C` constructor sites are updated together.
- Confirm old trial selections/PageView/Codex/signatures stay byte-identical
  for v0.1.3 fixtures before marking release complete.

# VoiceSorcery v0.1.5 — Composable Core Implementation Plan

> **Status:** planned (2026-12-19) — ready for implementation.
> **Baseline:** live working tree at `gradle.properties` version `0.1.4` (latest
> release commit `2265555`, with the uncommitted `roadmap.md` edit and untracked
> local/recording artifacts present), Minecraft `1.21.11`, Fabric Loader
> `0.20.1`, Fabric API `0.141.7+1.21.11`. Inspected live tree 2026-12-19.
> v0.1.4 ships `build/libs/voicesorcery-0.1.4.jar`, 15 Words, 11 research
> recipes, 12 mutations, 220 JUnit tests across 43 suites, and Phase 3–9
> dedicated-server selftests plus the Phase 7 stress command.

## 1. Objective and scope

**Theme:** build a general, bounded spell-program engine whose grammar can
express arbitrary deterministic combinations of emitters, effects, shapes,
timing, triggers, and costs. This is mostly architecture; there is no broad
player-facing content release.

**Done means:**

- A versioned **spell program** exists as a bounded graph of typed nodes covering
  emitters (`projectile`, `beam`, `cone`, `skyfall`, `zone`, `aura`; plus an
  engine-only movement primitive for the legacy Blink migration), existing
  Effects, shapes/targeting (`point`, `sphere`, `cone`, `line`, `self`, `zone`),
  timing (`instant`, `charge`, `repeat`, `persist`, `delay`), triggers
  (`on impact`, `on expiry`, `on enter`, `each tick`, plus an internal
  `on damage taken` event needed to express existing Ward behavior), and costs
  (`Aether`, `cooldown`, `charge time`, `health toll`).
- A pure **compiler/validator** turns a graph into an immutable compiled spell.
  Structural and parameter validation rejects cycles, trigger loops, unreachable
  or impossible triggers, orphaned nodes, zero/negative intervals, over-budget
  nodes, unsafe durations, incompatible node combinations, and cap violations
  before execution. Validation and runtime behaviour never branch on spell
  display names, page IDs, signatures, or hard-coded named compositions.
- `Blueprint` is migrated into a deterministic one-stage program. Existing
  schema-1 JSON, signatures, saved pages, previews, costs, and observable cast
  behaviour remain identical. New schema-2 graph spells have their own
  canonical codec and versioned signature scheme.
- Preview, balance/cost preview, persisted canonical encoding, signatures, and
  execution all consume the same compiled representation (with config-bound
  caps resolved only for preview/execution, never for signatures).
- The single-shot executor is replaced with a bounded **cast instance** and a
  deterministic game-tick scheduler. Runtime primitives for charge, repeat,
  persist, delay, triggers, and health toll work for debug/test programs. Per-
  caster and per-server caps bound cast instances, persistent emitters,
  triggers, scheduled work, and per-tick work.
- Lifecycle cleanup is verified on death, logout/disconnect, entity/chunk
  unload, world unload, server stop/reset, and normal expiry/completion.
- A 30-second multi-caster stress run with persistent emitters/zones stays
  within entity, tick, and cleanup budgets.
- Graph builder, inspector, fixture, and debug-command tooling constructs and
  inspects test graphs without hand-editing serialized data.
- The simple forge UI and network protocol remain unchanged.

### Out of scope (do not add or ship in v0.1.5)

- Player-facing Advanced Forge UI, graph authoring through the Arcane Table,
  shareable spell-code UI, or new simple-forge Words/Words tabs.
- New player-facing Forms, Effects, Modifiers, mutations, research recipes,
  trials, damage types, proficiency budgets, Master's Wand, Shout cast mode,
  Vortex, or LLM authoring. Existing v0.1.4 catalogue/progression stays at 15
  Words / 11 recipes / 12 mutations.
- Rewriting damage/control formulas or balance numbers. Legacy pages keep their
  exact v0.1.4 damage, cost, cooldown, status, and feedback behaviour.
- Hard-coded or specially dispatched named spells. Any example composition
  used in tests is only a non-normative fixture assembled from the same
  primitives available to every program.
- RNG/random spread/target choice/proc/crit, chunk loading from spell runtime,
  block/world mutation, or persistent runtime state across server restarts.
- Changing config schema `1`, `PlayerProgress` schema `1`, existing schema-1
  `Blueprint` JSON, existing signatures, or existing network payload fields.

---

## 2. Current tree anchors (2026-12-19 inspection)

Use these as starting points; inspect the live tree before editing.

### Blueprint, validation, encoding, signatures

- `blueprint/Blueprint.java`: `record Blueprint(int schema, Identifier form,
  Identifier effect, List<Identifier> modifiers, int rangeLevel, int sizeLevel,
  Identifier mutation)`; canonical modifier sorting; `BalanceDefaults.BLUEPRINT_SCHEMA_VERSION = 1`.
- `blueprint/BlueprintCodec.java`: fixed JSON key order (`schema`, `form`,
  `effect`, `modifiers`, `range`, `size`, optional `mutation`); canonical bytes
  are pinned in `BlueprintCodecTest`.
- `blueprint/SpellSignature.java`: SHA-256 of `BlueprintCodec.encode(blueprint)`
  lowercase hex; no domain prefix. Used by `GrimoirePage`, `CodexEntry`,
  `ProgressionService`, `TableRequestHandler`, and progress/codex saves.
- `blueprint/BlueprintValidator.java`: pure catalogue validation returning
  `Result(valid, canonical, weight, errors)` and `BlueprintError` codes; takes
  `BalanceDefaults` and effective max modifiers; supports `ValidationContext`
  with known Words and wand tier. Existing rules include per-Form modifier
  metadata, conflict checks, dials, mutation/effect compatibility, and weight caps.
- `balance/BalanceDefaults.java`: immutable weight/cooldown-base/area-factor/
  wand caps/power maps plus cost/time formulas; `defaults()` builds from
  `WordRegistry`/`MutationRegistry`.

### Current cast path and legacy runtime state

- `spell/CastService.java`: server-authoritative begin/channel/complete/cancel;
  one active `CastSession` per player (`Map<UUID, CastSession>`); charges Aether
  and cooldown exactly once at completion; owns `EffectScheduler`, `WardManager`,
  `CombatStatusService`, `PendingPulseService`, and `SpellExecutor`; lifecycle
  hooks already cover damage/after-death/player leave/entity unload/server
  stopping and `reset()`.
- `spell/SpellExecutor.java`: dispatches `Blueprint.form()` directly to the five
  Form classes (`FlickForm`, `WardForm`, `BlinkForm`, `BeamForm`, `ConeForm`).
  `execute(ServerPlayer, Blueprint, tier, pageId, castId)` builds `SpellContext`
  with `SpellPower.of` and a fresh `CastHits`.
- `spell/SpellContext.java`: carries `ServerLevel`, caster, raw `Blueprint`,
  `BalanceDefaults`, `ServerConfig`, origin/direction, `SpellPower`, page/cast
  IDs, and `CastHits`. Forms/modifiers/effects read `context.blueprint()` and
  word-specific methods (`hasModifier`, `effectId`, `mutation`) directly.
- `spell/CastSession.java`: stores `Blueprint` and `CostModel.Preview` only;
  channel completion calls `SpellExecutor.execute` once. No cast instance,
  post-completion timeline, trigger state, or per-cast budget exists.
- `spell/FlickProjectile.java`: self-ticks as an entity, stores `Blueprint`/
  `SpellPower`/hit guard/pierce state, spawns Split children, finalizes
  Chain/Detonate/Quake pulse. Projectile count is bounded per caster by
  `CastService.tryRegisterProjectile`/`releaseProjectile`.
- `spell/EffectApplier.java`: central Effect application/target rules, shared
  `areaRadius`, area bursts, Blink arrival, Quake pulse/implosion helpers, and
  `CastHits` exclusion. It still consumes `Blueprint`/`SpellContext` and
  dispatches effects via `SpellEffects`.
- `spell/forms/*`: Flick, Ward, Blink, Beam, Cone orchestrate geometry,
  effects, modifiers, feedback, and trial hooks directly.
- `spell/effects/*`: Ember/Gale/Rime/Shock/Rend/Quake apply via `SpellContext`
  and read config/mutation/blueprint fields. `spell/geometry/*` contains pure
  `BeamGeometry`, `ConeGeometry`, `QuakePulse`, `TargetChainMath`.
- `spell/modifiers/{ChainModifier,PierceModifier,DetonateModifier,SplitModifier}`:
  general v0.1.4 modifiers read `Blueprint`/`SpellContext`; Split uses Form
  metadata (`projectileProducing` + compatibility).
- `spell/EffectScheduler.java`: simple bounded `PriorityQueue<Task>` with hard
  `MAX_PENDING = 4096`, keyed only by `dueTick`. `PendingPulseService.java` is
  an Aftershock-specific list of bounded records with pull + delayed blast and
  owner cancellation. `WardManager.java` is a map of active Ward records and
  triggers from the damage event.

### Preview, costs, persistence, network, UI

- `balance/CostModel.java`: computes weight/Aether/channel/cooldown/summary
  from `Blueprint` + `BalanceDefaults`; `Preview` has 5 fields.
- `balance/SpellPower.java`: computes tier damage/control and focus points
  directly from `Blueprint` (size level + mutation + Split, capped at 4).
- `balance/PreviewMetrics.java`: independently recomputes max targets, area
  footprint, and expected nominal total damage from `Blueprint` + `ServerConfig`
  + tier; records/document formulas in Javadoc; `PreviewMetricsTest` pins them.
- `spell/SpellTargeting.java`, `spell/damage/DamageService.java`,
  `spell/status/{CombatStatusService,StatusMath}.java` provide target/PvP
  rules, typed damage, and bounded bleed/Sunder status cleanup.
- `progression/{GrimoirePage,PlayerProgress,ProgressCodec,CodexEntry}.java`:
  pages/codex store Blueprint JSON strings via `BlueprintCodec`;
  `PlayerProgress.CURRENT_SCHEMA_VERSION = 1` fails closed on unknown schema.
  `ProgressCodec` uses optional `blueprint`/`effective_blueprint` strings and
  decodes them with `BlueprintCodec`.
- `network/ForgeDraftC2S.java` carries canonical Blueprint JSON;
  `ForgePreviewS2C` carries appended preview metrics; `TableSyncS2C`/
  `GrimoireSyncS2C` encode page Blueprint JSON. `client/ui/ForgeTab.java` and
  `PreviewPanel` are the unchanged simple-forge UI surface.
- `table/TableRequestHandler.java` validates with `BlueprintValidator`, creates
  signatures with `SpellSignature`, computes `CostModel`/`SpellPower`/
  `PreviewMetrics`, and serves preview/sync. Keep its observable output and
  payload fields unchanged.

### Config and tests/tools

- `config/ServerConfig.java`: schema `1`, additive deep merge + clamp, `caps`
  and `spells` sections, `BalanceData`; old values are preserved; arrays reset
  to defaults with a warning only when missing/wrong length.
- `debug/{Phase3,Phase4,Phase5,Phase6,Phase8,Phase9}SelfTest.java`,
  `debug/CastStressTest.java`; `command/DebugCommands.java` has
  `/voicesorcery debug ... selftest` commands and `stress`; scripts
  `scripts/phase3-selftest.py` through `phase9-selftest.py` and
  `phase7-stress.py`.
- Tests pinning old contracts that must stay green or be extended carefully:
  `BlueprintCodecTest`, `BlueprintValidatorTest`, `SpellSignatureTest`,
  `CostModelTest`, `PreviewMetricsTest`, `SpellPowerTest`, `SpellPowerPropagationTest`,
  `BalanceDefaultsTest`, `BalanceBudgetTest`, `ServerConfigDefaultsTest`,
  `ServerConfigMergeTest`, `ProgressCodecTest`, `CastPayloadCodecTest`,
  `TableLayoutTest`, `WordRegistryTest`, `MutationRegistryTest`,
  `TrialSelectionTest`, `SpokenNamesTest`, `DamageTypeResourceTest`,
  `CastHitsTest`, geometry/modifier/effect tests, `StatusPolicyTest`,
  `EffectScalingTest`, and all Phase selftests/stress.

---

## 3. Settled design decisions

### 3.1 Versioning, canonical encoding, signatures, and persistence

**Document model.** Introduce a sealed `SpellDocument` abstraction implemented by
the existing `Blueprint` (schema `1`, legacy/simple forge) and new
`SpellProgram` (schema `2`, graph programs). `SpellDocument` exposes schema
version and canonical source encoding; it does not replace `Blueprint` in the
simple-forge API.

- `program/SpellProgram.java` is a record:
  - `int schema` (current value `2`);
  - `String entryId`;
  - `List<ProgramNode> nodes`;
  - `List<ProgramEdge> edges`.
- `blueprint/SpellDocumentCodec.java` is the single save/load dispatcher:
  - schema `1` delegates **exactly** to `BlueprintCodec.encode`/`decode` (bytes
    and accepted/rejected malformed inputs unchanged);
  - schema `2` delegates to `SpellProgramCodec`;
  - unknown/negative schemas fail closed with a clear exception and are preserved
    by progress codec's existing fail-closed handling where applicable.
- `program/SpellProgramCodec.java` encodes canonical JSON with fixed top-level
  key order `schema`, `entry`, `nodes`, `edges`. Each node has `id`, `type`
  (`emitter`/`effect`/`shape`/`timing`/`trigger`/`cost`), `kind` or `word`+
  optional `mutation`, and sorted typed `params`. Each edge has `from`, `port`,
  `to`. The decoder rejects unknown node types/kinds/param keys, duplicate IDs,
  non-finite numbers, wrong JSON value kinds, and malformed graph structure;
  it never silently drops nodes/edges/params.

**Canonicalization.** Local node IDs and input node/edge ordering are editing
labels only. After structural validation, the canonicalizer computes a stable
traversal/ordering from `entryId` using `(node type, kind/word, sorted params,
outgoing port/child structural order)` with deterministic tie-breakers and
reassigns canonical IDs (`n0`, `n1`, ...). Equivalent graphs that differ only in
node-ID labels, input list ordering, display name, owner, timestamps, page ID,
or other cosmetic metadata produce identical canonical JSON, signatures, and
compiled behaviour. Cycles, orphan/unreachable nodes, duplicate edges, and
invalid ports are rejected before/without relying on traversal order.

**Signature scheme.** Preserve legacy signatures exactly:

- `SpellSignature.of(Blueprint)` remains SHA-256 over the exact UTF-8 bytes of
  `BlueprintCodec.encode(blueprint)` (same 64 lowercase hex characters as
  v0.1.4; `SpellSignatureTest` and saved codex pages stay pinned).
- `SpellSignature.of(SpellProgram)` is versioned and domain-separated:
  `SHA-256("voicesorcery:spell-program:v2\0" + SpellProgramCodec.encodeCanonical(program))`.
  The prefix includes the program schema/signature scheme version so a schema-1
  Blueprint can never collide with a graph program and future format versions
  can evolve explicitly.
- `SpellSignature.of(SpellDocument)` dispatches by schema; config/caps/wand tier
  never affect a signature. Existing codex/progress signatures remain legacy
  `of(Blueprint)` bytes.

**Persistence contract.**

- `GrimoirePage` gains `SpellDocument source()` / `effectiveSource()` (or
  equivalent nullable-typed accessors) while keeping `blueprint()` and
  `effectiveBlueprint()` as schema-1 compatibility accessors. Existing pages
  load as schema-1 Blueprints; no saved page is rewritten or re-signed.
- `ProgressCodec.PageData.blueprint`/`effective_blueprint` string fields accept
  `SpellDocumentCodec` output. Schema-1 saves remain byte-for-byte the same JSON
  and decode to the same pages. Schema-2 debug pages round-trip through
  `PlayerProgress`/`GrimoirePage` without bumping
  `PlayerProgress.CURRENT_SCHEMA_VERSION` (the embedded document carries its
  own schema); unknown document schemas are skipped/failed closed as existing
  invalid strings are, preserving raw progress safely.
- In v0.1.5 schema-2 pages are **debug/test-only**: the simple Forge/Table and
  client sync paths serve/accept schema-1 Blueprints only, and schema-2 debug
  pages are not exposed in the simple Grimoire/Codex UI. Debug tooling can
  validate, inspect, save/load, preview, and cast them server-side. This keeps
  the simple forge UI/protocol unchanged and avoids inventing player-facing
  graph authoring. Rollback docs note that schema-2 debug pages must be deleted
  before downgrading to v0.1.4; schema-1 pages/saves work on both versions.
- Runtime cast instances, persistent emitters, trigger states, scheduled tasks,
  and toll state are server-memory only and are never serialized into
  `PlayerProgress`, world data, or config.
- Config schema stays `1`; all new fields are additive with defaults/clamps and
  preserve existing operator values.

### 3.2 Spell program graph model

New package `dev.voicesorcery.program` (with subpackages `model`, `validate`,
`compile`, plus runtime under `dev.voicesorcery.spell.runtime`) contains the
source model:

```java
public sealed interface ProgramNode permits EmitterNode, EffectNode, ShapeNode,
        TimingNode, TriggerNode, CostNode {
    String id();
    NodeCategory category();
}
public record ProgramEdge(String from, ProgramPort port, String to) {}
```

All node records use explicit typed fields/parameter records (not arbitrary
untyped maps) so codec/validator/compiler share one schema. Each node kind has a
`ProgramCapabilities` entry declaring allowed ports, compatible parent/child
categories, accepted parameter ranges, timing/trigger requirements, and whether
it is an action/anchor/source. Node IDs are local strings (`[a-z][a-z0-9_]{0,31}`
before canonicalization) and are canonicalized away as described in 3.1.

| Category | Kinds/types | Required typed parameters and meaning |
|---|---|---|
| **Emitter** | `PROJECTILE`, `BEAM`, `CONE`, `SKYFALL`, `ZONE`, `AURA`, plus engine-only `TELEPORT` (movement primitive for legacy Blink/self-motion; not a player Word) | `PROJECTILE`: speed/lifetime/target cap/pierce params; `BEAM`: range/hitRadius/target cap/falloff; `CONE`: range/half-angle/target cap; `SKYFALL`: deterministic bounded falling-impact pattern/height/count/spacing (test/debug only in v0.1.5); `ZONE`: stationary anchor placement/lifetime via timing/shape; `AURA`: owner-bound anchor; `TELEPORT`: blink distance/landing parameters. Emitters own outgoing `SHAPE`, `ACTION`, `TRIGGER`, `TIMING`, `COST` ports as declared by capabilities. |
| **Effect** | `effect` = existing `EffectWord` id; optional `mutation` = existing `MutationContext` id; `potency` finite positive multiplier; `primary` boolean | Effect application action. Existing Ember/Gale/Rime/Shock/Rend/Quake implementations and damage/status targeting are reused; effect-specific parameters/mutations are read from compiled node data instead of `Blueprint`. Effectless actions are allowed only for movement/controller programs (for example legacy effectless Blink); otherwise a terminal action must include an Effect. |
| **Shape/targeting** | `POINT`, `SPHERE`, `CONE`, `LINE`, `SELF`, `ZONE` | Typed geometry params (`radius`, `range`, `halfAngleDegrees`, `length`, `width`, optional offset/direction mode). `POINT` resolves a bounded server-side aim point from caster look (ray clipped to loaded chunks/solid blocks; no target-point protocol added). `SELF` is owner anchor; `ZONE` is an anchor shape; others are bounded target selectors. Shapes use loaded entities only, candidate/target caps, LOS where applicable, and deterministic `(distanceSquared, UUID)` order. |
| **Timing** | `INSTANT`, `CHARGE(ticks)`, `REPEAT(count, intervalTicks)`, `PERSIST(durationTicks, intervalTicks)`, `DELAY(ticks)` | Wraps/sequences child execution. All durations/counts/intervals are positive integers (except instant has no timers); values are validated against program/caps limits and safe duration before compilation. `REPEAT` schedules finite child executions at deterministic ticks; `PERSIST` creates a finite-lived timeline/anchor; `DELAY` schedules one child after a positive delay; `CHARGE` holds a bounded charge phase before child execution. |
| **Trigger** | `ON_IMPACT`, `ON_EXPIRY`, `ON_ENTER`, `EACH_TICK`, plus internal `ON_DAMAGE_TAKEN` (owner damage event used by legacy Ward) | `maxFires` positive bounded integer and optional trigger parameters (for example `ON_DAMAGE_TAKEN` Ward absorption/duration wiring from legacy lowering). A trigger has exactly an event source (parent `TRIGGER` edge) and one or more `ACTION` children. Trigger events fire forward only and never by identity/name. |
| **Cost** | `AETHER(amount)`, `COOLDOWN(ticks)`, `CHARGE_TIME(ticks)`, `HEALTH_TOLL(hp)` | Root-attached program cost properties (validator rejects costs attached inside repeated/triggered sub-actions unless capability metadata explicitly allows a bounded static case). Cost nodes are aggregated into the compiled `CostPlan` and preview; `HEALTH_TOLL` is checked against the health floor before execution and charged once at cast start. |

**Ports and edge validation.** `ProgramPort` values are explicit typed ports:
`SHAPE`, `ACTION`, `TIMING`, `TRIGGER`, `COST`, and `NEXT` where a timing node
wraps a child. Each category's target port contract is metadata-driven:

- Only valid node categories can attach to a port (for example an `ACTION`
  accepts `EffectNode`/emitter/anchor/timing/trigger action subtree, `SHAPE`
  accepts a `ShapeNode`, `TRIGGER` accepts a `TriggerNode`, `COST` accepts a
  `CostNode`).
- Emitters declare which shape kinds and timing wrappers they support.
- `EffectNode` must reference an existing Effect Word; mutations must belong to
  that Effect. Unknown IDs/categories produce explicit errors, never warnings.
- A node may be shared only through a bounded DAG; compiler lowering expands
  per-incoming-edge invocation state and enforces compiled-op/edge caps so
  sharing cannot amplify work. (If implementation keeps single-parent nodes
  initially, reject extra parents with `NODE_MULTIPLE_PARENTS`; in either case
  the rule is explicit and tested.)
- A program has exactly one `entryId`; every node must be reachable from the
  entry in the directed parent→child orientation. Unreachable/orphan nodes and
  cycles are rejected.
- No production validation/runtime code may inspect spell names, display names,
  page IDs, codex signatures, or fixture names to decide semantics. Word IDs
  inside typed `EffectNode`/legacy-migration parameters are the only grammar
  identifiers, and swapping effects/parameters must work without name branches.

### 3.3 Validation rules, negative fixtures, and new error codes

Add `program/validate/ProgramValidator` (pure, no Minecraft level access) with a
structured `ProgramValidationError(ProgramError code, String detail, String
nodeId)` list and `ProgramError` enum localized under
`voicesorcery.program.error.<lowercase_code>`. Validation returns every
applicable error rather than silently repairing graphs. `SpellCompiler.compile`
fails closed unless validation passes.

**Structural checks (always enforced):**

- **Schema/entry/nodes/edges:** unsupported schema, missing/unknown entry, empty
  program, duplicate node ID, invalid node ID, unknown node kind/type, unknown or
  wrong-category Word/mutation, duplicate edge, unknown edge endpoint, invalid
  port, malformed parameter, non-finite number, missing required child, and
  category/port compatibility.
- **Topology:** `CYCLE_DETECTED`, `ORPHAN_NODE`/`UNREACHABLE_NODE`,
  `UNREACHABLE_TRIGGER` (trigger not reachable from entry/source),
  `TRIGGER_LOOP_DETECTED` (any graph path where a trigger action can re-enter an
  ancestor trigger or re-emit the event kind feeding an ancestor trigger; plus
  static rejection of self-trigger/trigger-action-spawns-same-source patterns),
  and missing-entry/disconnected components.
- **Impossible triggers:** `ON_IMPACT` requires an emitter/shape with an impact
  surface (not `AURA`, `SELF`-only, or pure shape); `ON_EXPIRY` requires a finite
  timing source (`DELAY`/`CHARGE`/`REPEAT`/`PERSIST` with finite expiry);
  `ON_ENTER` requires an anchored `ZONE`/stateful area source (not projectile/
  beam/cone/aura/self); `EACH_TICK` requires a positive lifetime/interval source
  (`PERSIST`/`REPEAT` or equivalent); `ON_DAMAGE_TAKEN` requires an owner-bound
  self/persist context; every trigger requires at least one `ACTION` child and
  `maxFires > 0`; triggers requiring an event that cannot be produced in the
  graph are rejected (`IMPOSSIBLE_TRIGGER`/`TRIGGER_REQUIRES_FINITE_SOURCE`).
- **Intervals/durations/params:** `ZERO_OR_NEGATIVE_INTERVAL` for any repeat/
  persist interval <= 0; `INVALID_DELAY`/`INVALID_CHARGE_TIME` for <= 0 or above
  limits; `INVALID_DURATION`/`UNSAFE_DURATION` for <= 0, non-finite, or above
  `programMaxDurationTicks`; `INVALID_COUNT` for repeat count < 1 or above
  `programMaxRepeatCount`; `PARAMETER_OUT_OF_RANGE` for shape/emitter/effect/
  power/mutation values outside capability bounds; `NON_FINITE_PARAMETER` for
  NaN/infinity; `MISSING_EFFECT`/`INVALID_ACTION_TERMINAL` where a branch has no
  executable terminal action; `INVALID_WORD_CATEGORY` for non-Effect Word in an
  Effect node and unknown/word mutation mismatch.
- **Incompatible combinations:** capability metadata drives
  `INCOMPATIBLE_NODE_COMBINATION` for unsupported emitter×shape (for example
  `SELF` on a projectile-only delivery or `ZONE` trigger shape without anchor),
  emitter×timing (persist only on anchor-capable emitters; charge/repeat/delay
  on action-capable nodes), trigger×source event kind, cost×position (only
  static root/program cost nodes unless explicitly supported), and shape
  capacity/radius/angle conflicts. No per-spell-name exception table.
- **Budgets/caps:** `NODE_LIMIT_EXCEEDED`, `EDGE_LIMIT_EXCEEDED`,
  `EMITTER_LIMIT_EXCEEDED`, `EFFECT_LIMIT_EXCEEDED`, `TRIGGER_LIMIT_EXCEEDED`,
  `COST_LIMIT_EXCEEDED`, `COMPILED_OP_LIMIT_EXCEEDED`, `OVER_BUDGET_NODE`,
  `DURATION_LIMIT_EXCEEDED`, `REPEAT_LIMIT_EXCEEDED`, `TASK_BUDGET_EXCEEDED`,
  `TOLL_LIMIT_EXCEEDED`, and `TOLL_EXCEEDS_HEALTH_FLOOR`. Counts are checked
  against effective config caps (hard-ceiling clamped) before execution.

**Toll floor rule:** `ProgramValidator.ValidationContext` can include an optional
caster max-health/available-health value; when provided, total health toll must
leave at least `programMinHealthAfterToll` (or the configured floor) and
otherwise fails `TOLL_EXCEEDS_HEALTH_FLOOR`. Runtime always rechecks actual
caster health before applying a cast: if `currentHealth - toll < floor` the cast
is rejected/cancelled before any branch/toll executes, leaving health untouched.
A non-positive/zero toll is rejected or treated as no toll only by explicit
validation rule; negative toll is always rejected.

**Negative fixture matrix (unit + world tests must cover):** trigger cycle,
persist/expiry/trigger loop, orphan/unreachable node, `REPEAT` zero/negative
interval, `DELAY`/persist negative/zero, `ON_ENTER` on projectile/beam/aura,
`ON_EXPIRY` on instant/effect without lifetime, `EACH_TICK` without persist/
repeat interval, `ON_IMPACT` on effectless/no-impact source, missing trigger
action, unsupported emitter×shape/timing combinations, missing Effect on a
non-movement action, unknown/wrong-category effect/mutation word, node/edge/
emitter/effect/trigger/op count over caps, duration/repeat over caps, health
toll beyond floor/limit, and duplicate/invalid IDs/edges. Each returns the
specific code and never reaches compilation/execution.

### 3.4 Legacy `Blueprint` migration and compatibility contract

Keep `Blueprint`, its schema-1 record shape, `BlueprintCodec` canonical JSON,
`BlueprintValidator` error codes/details, `CostModel.Preview` values,
`SpellPower`, `PreviewMetrics`, and `SpellSignature.of(Blueprint)` exactly
compatible externally. Internally, `program/compile/LegacyBlueprintMigrator`
maps every valid schema-1 Blueprint deterministically to a one-stage
`SpellProgram`/compiled program, and the compatibility facades validate/compile
through the shared engine.

**Migration mapping (deterministic, config-aware only for resolved numeric
values):**

| Legacy input | Program lowering |
|---|---|
| **Flick** Form | Root `PROJECTILE` emitter with `flickSpeed`/`flickLifetimeTicks`/single-target direct impact (or Pierce target cap/falloff when `pierce` present). Direct hit applies EffectNode as `primary=true`; impact point/actions feed area/Detonate/Split/Chain/Quake-pulse behavior as below. Cantrip remains a fixed effectless root projectile with its existing low-knockback path (migrated to a fixed parameterized program, not a named-spell branch). |
| **Ward** Form | Owner-bound `PERSIST`/`ON_DAMAGE_TAKEN` trigger carrying existing Ward absorption/duration scaling and ending after one eligible attacker hit; action applies EffectNode `primary=true` to the attacker, then optional Detonate/Quake pulse/Chain actions exactly as v0.1.4. Damage-event hook reuses existing `CastService` damage callback. |
| **Blink** Form | Engine `TELEPORT` movement emitter using existing Blink landing algorithm/distance dial/LOS/loaded-chunk rules; arrival action scheduled on the same next tick (`DELAY(1)` equivalent) applies arrival shape/Effect/Quake pulse/Chain; effectless Blink has no effect action. |
| **Beam** Form | `BEAM` emitter using existing beam range/hitRadius geometry, loaded-ray/block LOS, candidate/target caps, deterministic ray order; without Pierce one primary target, with Pierce capped targets/falloff and primary only index 0; impact point/actions feed Detonate/Quake pulse/Chain. |
| **Cone** Form | `CONE` emitter using existing cone range/half-angle geometry (Flare angle bonus), LOS/caps/nearest-primary ordering; impact point/pulse/Chain as v0.1.4. |
| **Effect** (Ember/Gale/Rime/Shock/Rend/Quake) and **mutation** | `EffectNode` carrying the Effect Word id, optional mutation id (Cinder/Flare/Gust/Updraft/Deep Chill/Frostbite/Shock Chain/Overload/Deep Cut/Sunder/Aftershock/Concussion), potency, primary flag; existing Effect implementations are refactored to consume compiled node/effect parameters and a program-aware context instead of reading `Blueprint`. |
| **Modifiers** | `PIERCE` -> emitter target-cap/falloff params; `CHAIN` -> impact/primary trigger/action params (existing chain range/max jumps/falloff and same-delivery exclusions); `DETONATE` -> impact `SPHERE` shape/action using shared area-radius formula; `SPLIT` -> impact `PROJECTILE` child action with existing child cap/potency/spread/lifetime/no-recursive-split. Split conflicts and max-modifier rules remain enforced by the schema-1 compatibility validator; graph equivalents use capability/parameter validation. |
| **Quake pulse/Aftershock/Concussion** | Pulse shape/action at the Form impact point; Aftershock -> bounded delayed pull action + delayed second pulse action (existing delay/pull/potency/config semantics) scheduled by the new cast-instance scheduler instead of a separate Aftershock-specific service; Concussion -> EffectNode mutation params (extended stagger/Weakness merge). All caps/target selection/LOS/exclusions preserved. |
| **Dials/modifiers/weights/costs** | Range/size/mutation/modifier/dial values are resolved through existing config/balance arrays and formulas into typed node params and `CostPlan`; legacy `CostModel`, `SpellPower` focus, `PreviewMetrics`, error codes, and weight caps reproduce exact v0.1.4 results. No schema-1 JSON is rewritten. |

**Compatibility approach.** Existing Form/Effect/geometry classes may be
refactored into parameterized helper/handler code used by the generic emitter/
shape/effect executors; there must not be a permanent parallel legacy execution
path selected by spell name. `SpellExecutor` becomes a compatibility entry point
that compiles/starts a `CastInstance`; existing `CastSession`/`CastService`
charge/cooldown/feedback/trial hooks stay observable-identical. Golden tests pin
canonical JSON, signatures, validation errors, cost/preview metrics, and world
cast outcomes for representative and exhaustive valid v0.1.4 Blueprints before
removing the old direct dispatch. Existing simple forge UI/network call sites
keep taking `Blueprint` and receive the same results via the shared compiled
path.

### 3.5 Compiler, shared compiled representation, previews, and costs

**Compiler API.**

```java
public final class SpellCompiler {
    public static CompileResult compile(SpellDocument source, CompileContext context);
}
public record CompileContext(BalanceDefaults balance, ServerConfig config,
        @Nullable ProgramValidator.ValidationContext validationContext) {}
```

`CompileResult` is either immutable `CompiledSpell` or the validation errors.
Compilation first runs structural/parameter validation, canonicalizes the
graph, resolves config-bound limits/caps, and lowers nodes into immutable typed
compiled operations. `CompiledSpell` includes at least:

- `SpellDocument schema`/canonical source form (`canonicalDocumentJson()` via
  `SpellDocumentCodec`; schema-1 canonical bytes remain legacy Blueprint JSON)
  and source schema/ID;
- `entryOp`, immutable compiled op DAG/tree (`CompiledOp` variants mirroring
  emitter/effect/shape/timing/trigger/cost with resolved typed params, child
  references, node path IDs, and declared cap limits);
- `CostPlan` (`weight`, `aetherCost`, `channelTicks`, `cooldownTicks`,
  optional `healthToll`, `chargeTicks` as applicable);
- `PowerPlan` (legacy exact focus points/tier scaling; schema-2 v0.1.5 uses
  tier base damage/control with focus 0 as a documented placeholder until
  v0.2.0 proficiency);
- resolved `ProgramLimits` (node/op/task/duration/trigger/emitter caps used by
  preview and runtime), canonical source signature access, and inspection
  methods for graph/tooling.

Preview, balance/cost preview, save/canonical encoding, signature, and execution
all go through shared codec/compiler/`CompiledSpell` APIs. Signatures/encoding
never include config/caps; runtime/preview resolve caps from the same compile
context so they cannot drift.

**Preview and metrics.**

- Keep existing `Blueprint` overloads of `CostModel`, `PreviewMetrics`,
  `SpellPower`, `BlueprintValidator` delegating to the compiled representation
  and returning exactly the same records/outputs/error codes/details (golden
  tests pin every existing case; no protocol field changes).
- Add document/compiled overloads (`CostModel.preview(CompiledSpell)` or
  `SpellDocument`, `PreviewMetrics.compute(CompiledSpell, ...)`,
  `SpellPower.of(CompiledSpell, tier, balance)`). Add a debug-only
  `ProgramPreview`/inspection record for schema-2 graphs carrying the same
  metrics plus `healthToll`, resolved duration/charge/repeat counts, node/op
  counts, and budget usage. Do not add fields to `ForgePreviewS2C`/
  `TableSyncS2C`/`GrimoireSyncS2C` in this release.
- Generic graph `PreviewMetrics` walks compiled ops: max target applications
  summed per action/trigger/repeat/emitter with per-step `CastHits`/candidate/
  target/entity caps; area footprint = largest applicable sphere/cone/line/zone
  shape using pure geometry/cap helpers; expected nominal damage = per-target
  Effect direct damage × node potency/hop falloff/delay potency, excluding DoT
  ticks, conditional bonuses, armor/resistance/immunity, control-only effects,
  and non-effect movement, capped by `CastHits.HARD_CAP`/configured caps. Legacy
  migration emits the parameters needed for exact v0.1.4 results.
- Graph cost rules are pure/deterministic and documented in `BalanceDefaults`/
  `ProgramCostRules`: legacy programs keep exact v0.1.4 `CostModel` values via
  compiled `CostPlan`; schema-2 graphs use additive node/parameter weights and
  explicit root cost nodes (default base weight table: `PROJECTILE` 1, `BEAM` 3,
  `CONE` 2, `SKYFALL` 3, `ZONE` 3, `AURA` 3, `TELEPORT` 3; shapes point/self 0,
  sphere/cone/line/zone 2; timing instant 0, charge 1, repeat 1, persist 2,
  delay 1; triggers 1; Effect node uses the Effect Word's balance weight plus
  mutation weight if present; parameter surcharges: charge/delay/persist
  `ceil(ticks/20)`, repeat `ceil((count-1)*interval/20)`, toll `ceil(hp/2)`;
  Aether = `weight * aetherPerWeight` + explicit `AETHER` cost amounts, channel =
  `channelBaseTicks + channelTicksPerWeight * weight` + explicit
  `CHARGE_TIME`/root charge timing, cooldown = emitter base + `cooldownTicksPerWeight
  * weight` + explicit `COOLDOWN`, with `healthToll` separate and caps enforced).
  Tests pin the formula and caps; no proficiency budget is introduced yet.
- `TableRequestHandler.buildPreview` and progression/sync builders compile
  schema-1 drafts and consume the compiled results; observable preview JSON,
  strings, and values stay byte/behaviour-compatible.

### 3.6 Bounded cast-instance runtime and deterministic scheduler

**Ownership and lifecycle.**

- Add `spell/runtime/CastInstanceService` (owned by `CastService`), `CastInstance`,
  `ProgramScheduler`/`ScheduledProgramTask`, persistent emitter/trigger state,
  and diagnostics counters. `CastService` keeps session/channel/cooldown/Aether
  authority and completion charging; at completion it starts a `CastInstance`
  from the compiled spell (legacy `Blueprint` casts compile via migration;
  debug graph casts accept `SpellDocument`/fixture through the same start path).
- `CastInstance` records immutable compiled spell/canonical ID, owner UUID,
  dimension, origin/direction, resolved `SpellPower`, `CostPlan`/toll state,
  page/cast IDs, runtime counters (active triggers, persistent emitters, queued
  work, executed node/action count, trigger fires, schedule sequence), and state
  (`ACTIVE`/`COMPLETED`/`CANCELLED`/`EXPIRED`/`FAILED`). One cast may own a
  bounded tree of instant, delayed, repeated, persistent, and triggered work;
  temporary/short-lived instances are removed on completion or cleanup.
- Replace `EffectScheduler`/`PendingPulseService`/`WardManager` scheduling roles
  with the generic scheduler/runtime (keeping compatibility accessors/tests as
  needed). Existing status service/projectile entity cap cleanup remains wired.
- `ProgramScheduler` uses a `PriorityQueue<ScheduledProgramTask>` ordered by
  `(dueTick, castId, sequence)` (never by map/hash iteration). `sequence` is a
  monotonically increasing per-instance int assigned at schedule time. Every
  task is an opaque compiled-op invocation with immutable parameters, owner/cast
  reference, and per-step `CastHits` scope; no unvalidated lambdas or arbitrary
  user code. Cap queue size with `caps.maxScheduledProgramTasks`; when full,
  reject the schedule and fail/cancel the affected branch safely with a debug
  log (never drop silently or grow). Process at most
  `caps.maxProgramTasksPerTick` due tasks per tick; remaining due tasks stay
  queued in deterministic order, and stress tests assert bounded tick time.
- Runtime tick driver: `CastService.tick` calls `CastInstanceService.tick(server,
  now)` with the overworld/server game tick; persistent emitters/triggers tick
  from their due schedule, never from a world entity tick or per-player loop.
  All work on the server thread; no random APIs; no chunk loads; only loaded
  levels/`getEntities` with bounded boxes/`hasChunkAt` checks.

**Timing and trigger semantics.**

- `INSTANT`: executes child action(s) on the current tick in canonical order.
- `CHARGE(ticks)`: creates instance charge state and schedules child release at
  `now + ticks` with validation-bounded duration; cast cancel/lifecycle cleanup
  cancels it before release. For debug/test programs release is automatic at
  due tick; v0.2.0 can layer hold/release input and CastMode on the same state.
  `CostNode(CHARGE_TIME)` contributes to preview total charge/channel cost.
- `DELAY(ticks)`: schedule exactly one child invocation at `now + ticks`; positive
  bounded delay; cancelled on owner cleanup/server reset.
- `REPEAT(count, intervalTicks)`: schedule `count` child invocations at
  `now + i*intervalTicks` for `i = 0..count-1` (or deterministic start semantics
  documented and pinned), enforcing positive interval/count and
  `maxProgramTasksPerCall`/duration caps before scheduling all or fail closed.
  Each invocation gets a fresh bounded `CastHits` step guard so repeated pulses
  can hit targets again while within-step chains/pierces/bursts still exclude
  double hits; each step also enforces candidate/target caps.
- `PERSIST(durationTicks, intervalTicks)` / `ZONE`/`AURA` emitters: create a
  bounded persistent emitter anchor owned by the `CastInstance`:
  - `ZONE` anchor is fixed at a resolved loaded `POINT`/aim center (no chunk
    load; if chunks unload, it expires/cancels safely without loading them).
  - `AURA` anchor follows the owner caster each tick; ends if caster is
    removed/dead/logout/spectator or server stops.
  - Each anchor has finite expiry (`<= programMaxDurationTicks`), interval > 0,
    deterministic next-pulse schedule, per-anchor trigger states/hit guards,
    and counts against per-caster/per-server persistent emitter caps. On normal
    expiry emit `ON_EXPIRY` before removal (unless cancelled by cleanup). No
    world entities are required for anchors; any emitted projectiles count
    against existing projectile/entity caps.
- **Trigger evaluation:** trigger nodes attach to a source via `TRIGGER` edge
  and own `ACTION` children; each source/trigger pair has bounded fire count
  `maxFires` and tracked state.
  - `ON_IMPACT` fires from an emitter/shape when its delivery hits a target or
    impact point; event payload (hit entity/target position/direction) is
    deterministic.
  - `ON_EXPIRY` fires once when a finite timing/anchor/repeat-schedule reaches
    normal expiry; cleanup/cancellation does not fire expiry.
  - `ON_ENTER` is valid only for anchored `ZONE`/stateful area shapes: on each
    anchor evaluation it queries eligible loaded entities within caps, compares
    UUIDs to a bounded inside-set (hard bounded by candidate cap/64, evicting on
    leave/unload), and fires once for each newly entering eligible target; no
    chunk loads, deterministic target order.
  - `EACH_TICK` fires on each source interval pulse (requires positive persist/
    repeat interval/lifetime), bounded by duration/`maxFires`.
  - `ON_DAMAGE_TAKEN` runs from existing after-damage event for owner-bound
    Ward-style persistence, validates eligible attacker/target rules, fires
    bounded by `maxFires`, and ends the source as legacy Ward requires when
    consumed.
  - Fire actions in deterministic canonical order; increment per-trigger and
    per-instance counters; enforce `caps.maxTriggerFiresPerNode` and
    `caps.maxTriggerDepth` (nested trigger/action depth cap) defensively in
    addition to static `TRIGGER_LOOP_DETECTED` validation. Impossible events
    never schedule work.

**Emitter actions (v0.1.5 runtime scope).**

- `PROJECTILE`: bounded projectile delivery (existing Flick projectile entity/
  behavior generalized to compiled actions; Split/pierce/impact actions use node
  params, projectile cap/entity cleanup preserved). Tracked by cast instance for
  cleanup; no new persistent projectile serialization.
- `BEAM`, `CONE`: reuse pure existing geometry/ray/cone/LOS/cap helpers with
  compiled emitter/shape/effect params; instant deterministic hit ordering.
- `SKYFALL`: engine/test-only deterministic falling-impact emitter parameterized
  by bounded count/spacing/height/delay; spawns at most cap projectiles/actions
  at deterministic offsets/ticks over loaded chunks and applies the same
  impact/shape/action pipeline; no new player Word/UI/model required in v0.1.5.
- `ZONE`, `AURA`: anchor emitters as above, delivering shape/effect/trigger
  actions at each interval with loaded-only target selection, candidate/target/
  LOS caps, deterministic `(distanceSquared, UUID)` order and feedback cues;
  stress tests cover multiple casters/zones/auras/projectiles.
- `TELEPORT`: legacy Blink landing algorithm reused, loaded-safe and bounded;
  arrival actions run via scheduler (`DELAY(1)` legacy mapping) and cleanup.

**Costs and toll execution.**

- Session/preview cost uses compiled `CostPlan`; simple-page casts charge Aether
  and cooldown exactly once at channel completion as today. Explicit graph
  `AETHER`/`COOLDOWN`/`CHARGE_TIME` cost nodes are aggregated into `CostPlan`
  (no duplicate per-tick charge). `HEALTH_TOLL` is checked before starting the
  instance/action against current health and `programMinHealthAfterToll`; if
  insufficient, reject/cancel before any effect or toll mutation; otherwise
  deduct the bounded toll once deterministically (`setHealth`/equivalent that
  never kills below floor), emit bounded feedback if a cue is defined, and
  continue. Preview/inspector show the exact cost and floor check. No negative
  health/death from toll.

**Caps, cleanup hooks, diagnostics.**

- New hard/config caps in `ServerConfig` (schema stays `1`; additive fields
  clamped, existing operators preserved):
  - `caps.maxProgramNodes` default `32` hard `64`;
  - `caps.maxProgramEdges` default `64` hard `128`;
  - `caps.maxCompiledOps` default `128` hard `256`;
  - `caps.maxCastInstancesPerCaster` default `8` hard `16`;
  - `caps.maxCastInstancesTotal` default `128` hard `256`;
  - `caps.maxPersistentEmittersPerCaster` default `8` hard `16`;
  - `caps.maxPersistentEmittersTotal` default `64` hard `128`;
  - `caps.maxActiveTriggersPerCast` default `16` hard `32`;
  - `caps.maxActiveTriggersTotal` default `128` hard `256`;
  - `caps.maxScheduledProgramTasks` default `1024` hard `4096`;
  - `caps.maxProgramTasksPerTick` default `256` hard `1024`;
  - `caps.maxTriggerFiresPerNode` default `64` hard `256`;
  - `caps.maxTriggerDepth` default `4` hard `8`;
  - `spells.programMaxDurationTicks` default `400` clamp `1..1200`;
  - `spells.programMaxDelayTicks` default `100` clamp `1..200`;
  - `spells.programMaxChargeTicks` default `100` clamp `1..200`;
  - `spells.programMaxIntervalTicks` default `100` clamp `1..200`;
  - `spells.programMaxRepeatCount` default `16` clamp `1..64`;
  - `spells.programMaxTollHp` default `10.0` clamp `0..50`;
  - `spells.programMinHealthAfterToll` default `1.0` clamp `1..20` (and never
    below 1.0; a caster at/below floor cannot pay a positive toll).
  Existing caps/timeouts (`maxProjectilesPerCaster`, `maxCandidateEntitiesPerHit`,
  `maxAreaRadius`, pending/status caps) remain and also bound graph output/projectiles.
- Per-caster and per-server caps are checked before creating an instance,
  anchor, trigger activation, or scheduling task; failures fail closed, log at
  debug, and never partially create half-initialized state. `CastService.reset`
  and server stop clear scheduler queue, instances, anchors, triggers, and
  counters.
- Register cleanup hooks in `CastService.registerEvents` (alongside existing
  hooks): after-death (`ServerLivingEntityEvents.AFTER_DEATH`), player
  logout/leave and disconnect (`ServerPlayerEvents.LEAVE` /
  `ServerPlayConnectionEvents.DISCONNECT`), entity/chunk unload
  (`ServerEntityEvents.ENTITY_UNLOAD`/chunk-unload hooks) for owner-bound
  aura/ward/anchors/projectiles, world unload (`ServerWorldEvents.UNLOAD` for
  that dimension's instances/anchors/tasks), server stopping/reset. Cleanup
  discards owned projectiles/anchors, clears trigger/inside sets and scheduled
  tasks, and never touches blocks/world saves; cancellation of a still-active
  anchor does not fire ON_EXPIRY.
- Expose diagnostics used by selftests/stress: `activeCastInstanceCount()`,
  `activePersistentEmitterCount()`, `activeTriggerCount()`,
  `pendingProgramTaskCount()`, per-caster counts, and cumulative/max counters.
  No client classes in server packages; no RNG; no chunk-loading APIs in new
  runtime/compiler/validator code (policy tests scan).

### 3.7 Preview/cost/validation facades and unchanged simple UI

- `BlueprintValidator` remains the schema-1 API used by table/progression and
  returns identical `Result`/error codes/details/weight/canonical tests; it
  compiles or migrates through shared validation/compiler logic and translates
  graph errors to the existing `BlueprintError` codes for legacy failures.
  Graph tooling uses `ProgramValidator`/`SpellCompiler` error records and
  `voicesorcery.program.error.*` localization keys.
- `CostModel`/`PreviewMetrics`/`SpellPower` keep existing Blueprint overloads
  (delegating to compiled representation) and gain compiled/document overloads
  for graph tests/tooling. `TableRequestHandler`, `ProgressionService`, and
  `GrimoireSync`/`TableSync`/`ForgePreview` outputs remain compatible and
  simple-forge network payloads do not grow.
- `SpellContext` becomes program-aware (carries compiled op/effect params/
  canonical source/step hit scope) with compatibility constructors for existing
  tests/effects during refactor; effects/modifiers/forms consume compiled
  parameters rather than raw `Blueprint` where required. Existing `Blueprint`
  fields remain available on legacy accessors so old tests/APIs compile while
  migrated behavior is pinned.
- No new Words, recipes, trials, mutations, localization for catalogue content,
  sounds, or UI tabs. Optional generic feedback cues for graph-only emitter/
  trigger keys (if used by selftests) are handled by existing bounded
  `SpellFeedback`/client fallback; no new UI/protocol fields.

### 3.8 Tooling, debug commands, and fixtures

- `program/SpellProgramBuilder`: fluent typed builder to construct programs
  programmatically without JSON: e.g. `program().entryEmitter(Kind.ZONE)
  .shape(ShapeKind.SPHERE).effect(WordRegistry.EMBER).timing(Timing.repeat(4,
  20)).trigger(TriggerKind.ON_ENTER, ...).cost(Cost.healthToll(2)).build()`,
  plus helper mutators (`withEffect`, `withParam`, `replaceNode`) and validation
  via `SpellCompiler`; builder-created graphs remain ordinary schema-2 programs
  with no special names.
- `program/SpellProgramInspector`: deterministic inspection output/record for a
  `SpellDocument`/fixture: canonical JSON, v1/v2 signature, parsed node/edge
  listing, validation errors, compiled op tree, resolved caps, `CostPlan`/
  `ProgramPreview` metrics, and capability report. No world/level dependency.
- `debug/ProgramFixtures` + `command/DebugCommands` (debug-gated) expose
  server-side tooling: `/voicesorcery debug program list|inspect <fixture>|cast
  <fixture> [tier]|validate` using builder/fixture APIs (JSON import/export can
  be via inspector output/selftest, no UI). Fixtures cover category matrix and
  legacy examples but are non-normative test data; the engine has no fixture/
  spell-name branches. `/voicesorcery debug phase10selftest` launches the
  dedicated-server selftest.
- New tests/examples construct graphs in Java via the builder and inspect via
  the inspector, satisfying the no-hand-edited-serialized-data gate.

---

## 4. Execution phases

Keep each phase a small commit. Run unit tests after each phase. Do not remove
the legacy direct dispatch until legacy-migration/preview/signature compatibility
tests are passing.

### Phase 1 — Program model, codec, signatures, builder, validator, compiler skeleton, migration

Files: new `program/{SpellDocument,SpellDocumentCodec,SpellProgram,SpellProgramCodec,
ProgramNode,ProgramEdge,ProgramPort,NodeCategory,ProgramCapabilities,
SpellProgramBuilder,SpellProgramInspector}.java`, `program/model/*.java`,
`program/validate/{ProgramValidator,ProgramError,ProgramValidationError}.java`,
`program/compile/{SpellCompiler,CompileContext,CompileResult,CompiledSpell,
CompiledOp,ProgramLimits}.java`, `program/compile/LegacyBlueprintMigrator.java`;
modify `blueprint/Blueprint.java`/`SpellSignature.java` (implement `SpellDocument`,
add v2 signature overload), `balance/BalanceDefaults.java`/`config/ServerConfig.java`
(new caps/params in 3.6/3.8 + clamps/defaults + merge tests).

Steps:

1. Define sealed `SpellDocument` + schema-2 `SpellProgram` node/edge records and
   `ProgramCapabilities` metadata/parameter bounds. Implement canonicalization
   (node-ID/order independence) and strict `SpellProgramCodec` JSON encode/decode
   with fixed key order/params sorting.
2. Add versioned `SpellSignature.of(SpellProgram)` domain-separated hash and
   `SpellSignature.of(SpellDocument)` dispatch; keep `of(Blueprint)` byte-exact.
   Add `SpellDocumentCodec` dispatch (schema 1 exact `BlueprintCodec`, schema 2
   program).
3. Implement `ProgramValidator` with all structural/parameter/impossible-trigger/
   loop/cap/toll errors and `ProgramError` localization keys; implement
   `LegacyBlueprintMigrator` producing deterministic one-stage schema-2 programs
   covering every v0.1.4 Form/Effect/Modifier/mutation/dial combination, plus
   `SpellCompiler` skeleton returning immutable `CompiledSpell`/canonical ops
   (stub runtime plans where needed).
4. Implement `SpellProgramBuilder` and `SpellProgramInspector` initial APIs.
   Add `ProgramFixtures` test/fixture helpers as needed.
5. Add new `ServerConfig` caps/fields/clamps/defaults and update
   `BalanceDefaultsTest`/`ServerConfigDefaultsTest`/`ServerConfigMergeTest`;
   update `SpellSignatureTest`/`BlueprintCodecTest` with v1 exact-byte pins and
   v2 canonical/signature pins.
6. Add unit tests: `SpellProgramCodecTest`, `ProgramValidatorTest` (negative
   fixtures), `LegacyMigrationTest` (exhaustive valid schema-1 canonical forms/
   signatures/error mapping), `SpellCompilerTest` skeleton; extend policy tests
   for no name/page/signature/RNG/chunk-load branching in program/compiler.
7. Run `./gradlew test --tests 'dev.voicesorcery.*'` and `git diff --check`.

### Phase 2 — Shared compiled preview/cost/power and persistence/table integration

Files: `balance/{CostModel,PreviewMetrics,SpellPower}.java`,
`blueprint/BlueprintValidator.java`, `table/TableRequestHandler.java`,
`progression/{GrimoirePage,PlayerProgress,ProgressCodec,CodexEntry,ProgressionService}.java`,
`program/compile/{CostPlan,PowerPlan,ProgramPreview}.java` (or nested records),
`network/{ForgeDraftC2S,ForgePreviewS2C,TableSyncS2C,GrimoireSyncS2C}.java`
(only if type adaptation is needed without field changes), `program/SpellProgramInspector.java`;
tests new `ProgramCostPreviewTest`, update `CostModelTest`, `PreviewMetricsTest`,
`SpellPowerTest`, `BlueprintValidatorTest`, `BlueprintCodecTest`,
`ProgressCodecTest`, `CastPayloadCodecTest`, `TableLayoutTest` if types changed.

Steps:

1. Implement generic compiled cost/power/preview plans: legacy migration yields
   exact v0.1.4 `CostPlan`/focus/metrics; schema-2 graph cost/preview walks
   compiled ops with caps/falloff/potency and returns deterministic `ProgramPreview`.
2. Refactor `BlueprintValidator`/`CostModel`/`PreviewMetrics`/`SpellPower`
   internals to compile/migrate schema-1 Blueprints through shared engine and
   keep exact outputs/codes/details; add `SpellDocument`/`CompiledSpell`
   overloads. Update table/progression/sync call sites to use compiled path
   without payload field or JSON output changes.
3. Extend persistence support carefully: `GrimoirePage` document accessors,
   `ProgressCodec` schema-dispatch decode/encode of existing string fields,
   schema-1 byte/behavior preservation, schema-2 program roundtrip; simple UI/
   client sync excludes schema-2 debug pages; no progress schema bump.
4. Add/update tests for shared compiled preview/cost equivalence across all
   valid legacy examples, graph cost/preview caps/formulas, progress schema-1
   byte compatibility, schema-2 program save/load roundtrip, old config merge
   preservation, and table request preview outputs unchanged.
5. Run unit tests + `git diff --check`.

### Phase 3 — Cast instances, deterministic scheduler, runtime primitives, and legacy execution migration

Files: new `spell/runtime/{CastInstance,CastInstanceService,ProgramScheduler,
ScheduledProgramTask,PersistentEmitter,TriggerState,ProgramRuntimeContext,
CompiledOpExecutor}.java` (and emitter/shape/effect/trigger handlers as needed);
modify `spell/{CastService,CastSession,SpellExecutor,SpellContext,EffectApplier,
FlickProjectile,WardManager,EffectScheduler,PendingPulseService,SpellTargeting}.java`,
`spell/forms/*`, `spell/effects/*`, `spell/modifiers/*`, `spell/status/*` only as
needed to consume compiled node params/context; tests new
`CastInstanceRuntimeTest`, `ProgramTimelineTest`, `ProgramTriggerTest`,
`PersistentEmitterTest`, `ProgramTollTest`, `ProgramLifecycleTest`; update
existing form/effect/modifier/geometry tests and `CastHitsTest`/policy tests.

Steps:

1. Add `CastInstanceService`/scheduler/caps/diagnostics and ownership records;
   wire into `CastService.tick`/`reset`/events (death, logout/leave/disconnect,
   entity/chunk unload, world unload, server stopping). Replace `EffectScheduler`/
   `PendingPulseService`/`WardManager` scheduling internals with generic runtime
   tasks/anchors/triggers while preserving compatibility accessors/behavior.
2. Implement runtime execution for `INSTANT`/`CHARGE`/`DELAY`/`REPEAT`/`PERSIST`,
   trigger kinds (including bounded ON_ENTER inside-set, ON_EXPIRY normal-only,
   EACH_TICK intervals, ON_DAMAGE_TAKEN hook, fire/depth caps), toll checks, and
   deterministic per-step `CastHits`/candidate ordering/tick budget processing.
3. Implement emitter handlers for `PROJECTILE`, `BEAM`, `CONE`, `SKYFALL`,
   `ZONE`, `AURA`, `TELEPORT` and refactor/parameterize existing Form/Effect/
   geometry logic to consume compiled op parameters/context instead of reading
   `Blueprint` for spell semantics. Implement legacy migrator lowering/
   executable plans and route `SpellExecutor`/CastSession through cast instances;
   remove old direct Form dispatch only after all legacy unit/world equivalence
   checks pass.
4. Wire `CostPlan` charging/toll/charge preview and projectile/entity cleanup
   ownership; keep old simple forge costs/cooldowns/Aether/status/pulse results
   identical. Ensure no random/chunk-load/block-scan/mob-ID/client-loading code
   in new runtime paths.
5. Add pure scheduler/timeline/trigger/toll/lifecycle tests and update existing
   tests for program-aware context while keeping all v0.1.4 behavior assertions;
   run unit tests + `git diff --check`.

### Phase 4 — Tooling, world selftests, stress, and compatibility verification

Files: `command/DebugCommands.java`, `debug/ProgramFixtures.java`,
`debug/Phase10SelfTest.java` (new), `scripts/phase10-selftest.py` (new),
`debug/CastStressTest.java`, `scripts/phase7-stress.py`, updates to
`debug/Phase{3,4,5,6,8,9}SelfTest.java` and matching scripts only where
internal API counts change, and new/updated unit tests listed below.

Steps:

1. Complete builder/inspector/fixture tooling and debug `program` subcommands
   (`list`, `inspect`, `cast`, `validate`) + `phase10selftest`; ensure fixtures
   are built/inspected programmatically and non-normative.
2. Add `Phase10SelfTest` + `scripts/phase10-selftest.py` covering:
   - legacy migration equivalence: schema-1 canonical JSON/signatures/validation
     unchanged for representative/all matrix pages; compiled preview/cost/power
     matches v0.1.4; world casts for Forms×Effects×mutations/modifiers retain
     damage/control/status/cooldowns/trials (use existing dummies/arena, no
     chunk loads);
   - graph validity/canonicalization: builder-constructed synthetic combinations
     across node categories validate, compile, preview, sign, save/load, and
     execute; node-ID/order/display/page-metadata changes leave canonical bytes/
     signature/behaviour unchanged; swapping Effects/params works without
     identity branches; negative fixtures reject before execution;
   - runtime timelines/triggers/emitters: Charge/Delay/Repeat/Persist timing
     order, Zone/Aura/Skyfall/Projectile/Beam/Cone/Teleport execution,
     EachTick/OnEnter/OnExpiry/OnImpact/OnDamageTaken fires and caps, toll
     deduction/floor rejection, per-tick work caps, loaded-chunk safety;
   - lifecycle cleanup on owner death, logout/disconnect, entity/chunk unload,
     world unload, server stop/reset, normal expiry, and failed/cancelled casts:
     assert zero leaked cast instances, persistent emitters, triggers, queued
     tasks, projectiles, statuses, pending pulses; existing Ward/Quake behavior
     still cleans up;
   - preview/inspector localization/error codes, no client class loading, no
     RNG/chunk-load/name-branch policy scans.
3. Extend `CastStressTest` rotation to include schema-2 graph pages with
   persistent zones/auras/repeat/triggers plus legacy pages; track/enforce
   max instances, persistent emitters, active triggers, scheduled tasks,
   projectiles/entities, statuses, pending work, per-tick work, drain to zero,
   and bounded tick time (late avg <= early*2 + 3 ms). Update
   `scripts/phase7-stress.py` expectations/log checks while preserving legacy
   checks; run 30 s × 8-caster stress gate.
4. Add/run unit suite covering 3.3/3.5/3.8/3.9 including composition matrix,
   negative fixtures, persistence/migration, policy scans, and legacy regression;
   run updated Phase 3–6, 8, 9 selftests and new Phase 10 sequentially; verify
   old script PASS counts/results remain equivalent or document intentional
   additive checks; verify dedicated server log has no client entrypoint.

### Phase 5 — Verification, docs, release, and rollback checkpoint

- Run full unit/build + dedicated-server selftest matrix and stress.
- Bump `gradle.properties` to `version=0.1.5`; verify
  `build/libs/voicesorcery-0.1.5.jar`.
- Update `README.md` (v0.1.5 architecture: graph model/compiler/runtime,
  caps/defaults, unchanged simple forge/network, legacy compatibility, new
  debug/selftest commands, build/test output names), `docs/server-setup.md`
  (new additive config caps/program defaults/clamps, rollback caveat for
  debug schema-2 pages, unchanged old config values), `docs/playtest-notes.md`
  (manual/automated checklist for legacy behavior, debug program inspection/cast,
  lifecycle/stress evidence), `docs/test-report.md`, `PROGRESS.md` (v0.1.5
  summary/evidence), and `roadmap.md` status when verification passes.
- Commit as release checkpoint tagged `v0.1.5` with backup/tag instructions.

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

- **Program model/codec/signature/persistence:** `SpellProgramCodecTest`
  (canonical JSON/key order/params sorting, node-ID/order canonicalization,
  strict malformed/unknown decode, roundtrip, schema versioning),
  `SpellSignatureTest` (legacy bytes unchanged; v2 domain-separated stable hash;
  config-independent; cosmetic metadata/node labels excluded),
  `ProgressCodecTest` (schema-1 saves unchanged; schema-2 debug page save/load
  roundtrip; fail-closed unknown document), `SpellDocumentCodecTest` if split.
- **Validation/compiler/migration:** `ProgramValidatorTest` (all structural,
  trigger-loop/impossible-trigger, interval/duration/cap/incompatible/toll
  errors and negative fixtures), `SpellCompilerTest` (canonical op lowering,
  shared compiled form, caps/limits, identity/order invariance),
  `LegacyMigrationTest` (every valid v0.1.4 Form/Effect/Modifier/mutation/dial
  canonical blueprint migrates deterministically; old canonical JSON/signatures/
  errors/preview/cost/power pinned), `ProgramCompositionMatrixTest` (valid
  programmatic combinations across emitters×effects×shapes×timing×triggers×
  costs, effect/parameter swaps, synthetic non-reference graphs, node-ID/name
  invariance).
- **Preview/cost/power:** new `ProgramCostPreviewTest`; existing `CostModelTest`,
  `PreviewMetricsTest`, `SpellPowerTest`, `SpellPowerPropagationTest`,
  `BalanceDefaultsTest`, `BalanceBudgetTest`, `BlueprintValidatorTest`,
  `ServerConfigDefaultsTest`, `ServerConfigMergeTest` green with legacy outputs
  unchanged and new caps/formulas covered.
- **Runtime:** `CastInstanceRuntimeTest`, `ProgramTimelineTest`,
  `ProgramTriggerTest`, `PersistentEmitterTest`, `ProgramTollTest`,
  `ProgramLifecycleTest`; existing `CastHitsTest`, `BeamGeometryTest`,
  `ConeGeometryTest`, `QuakeEffectTest`, `QuakePulseTest`, `ChainModifierTest`,
  `PierceModifierTest`, `DetonateModifierTest`, `ModifierRulesTest`,
  `EffectScalingTest`, `Rime/Rend/ShockEffectTest`, `DamageServiceTest`,
  `StatusMathTest`/`StatusPolicyTest`, `CastTuningTest`, `SpellSignatureTest`,
  and no-client-load/no-RNG/no-chunk-load/no-name-branch policy scans.
- **Protocol/UI:** `CastPayloadCodecTest` (unchanged payloads/roundtrip),
  `TableLayoutTest` (simple 15-Word Forge unchanged), `BlueprintCodecTest`
  (schema-1 exact bytes), `TrialSelectionTest`/`WordRegistryTest`/
  `MutationRegistryTest`/`SpokenNamesTest`/`DamageTypeResourceTest` unchanged.

### Dedicated-server world self-tests and stress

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
python3 scripts/phase10-selftest.py   # new v0.1.5 graph/legacy/lifecycle selftest
python3 scripts/phase7-stress.py 30 8  # updated persistent graph+legacy stress
```

Exit criteria: all unit tests pass; existing Phase 3–6/8/9 selftests pass with
their legacy checks intact (updated only where tooling/API requires); new Phase
10 passes all checks (legacy equivalence, graph validation/compilation/preview/
sign/save/load/execution, timeline/triggers/toll, cleanup on death/logout/
disconnect/unload/world unload/server stop, no chunk load/client class/policy
violations); 30 s multi-caster stress with persistent emitters/zones stays
within entity/cap/tick budgets and leaks zero instances/anchors/triggers/tasks/
projectiles/statuses/pulses; simple Forge/table preview/signature/cast outputs
and network payloads unchanged; jar builds as `build/libs/voicesorcery-0.1.5.jar`.

---

## 6. Risks, mitigations, rollback, and checks

### Risks and mitigations

- **Legacy behavior regressions while migrating Blueprint to graphs:** pin exact
  v0.1.4 canonical JSON/signature/error/cost/preview/metrics and world outcomes
  in `LegacyMigrationTest`/`Phase10SelfTest` before removing direct dispatch;
  refactor Form/Effect/geometry code into parameterized handlers rather than
  rewriting formulas; keep all existing unit/selftest assertions green; run
  legacy pages through the new cast-instance scheduler.
- **Validator/runtime identity branching or special-cased fixtures:** keep
  decision logic on typed node kinds/params/capability metadata and Word IDs only
  for Effect lookup/mutations; scan production packages for display names,
  page IDs, signatures, fixture names, and hard-coded mob IDs; test renamed/re-
  ID'd/reordered graphs and swapped Effects produce identical canonical bytes/
  signatures/behaviour; no hidden named-spell shortcuts.
- **Unbounded graphs/timelines/triggers/tasks or scheduler lag:** validate node/
  edge/op counts, duration/interval/delay/charge/repeat/toll/trigger limits before
  scheduling; per-caster/server instance, anchor, trigger, queue, per-tick work,
  fire/depth caps; deterministic priority order with stable sequence; queue-full
  fails closed; stress asserts bounded tick time and zero leaks; no chunk loads
  or block scans in runtime.
- **Trigger loops/recursion after dynamic graph construction:** static
  `TRIGGER_LOOP_DETECTED`/impossible-trigger validation plus runtime fire/depth
  caps and non-reentrant event propagation; negative fixtures plus world tests
  exercise `ON_ENTER`/`EACH_TICK`/`ON_EXPIRY`/`ON_IMPACT`/`ON_DAMAGE_TAKEN`
  combinations; actions cannot mutate graph or schedule unvalidated code.
- **Lifecycle leaks of anchors/triggers/tasks/tolls/entities:** central
  `CastInstanceService` ownership and cleanup hooks for death/logout/disconnect/
  entity/chunk/world unload/server stop/reset; diagnostics counters asserted to
  zero after drain; normal expiry fires ON_EXPIRY while cleanup cancellation does
  not; existing projectile/status/pulse cleanup preserved and included in stress.
- **Cost/preview drift between schema-1 and schema-2 paths:** single compiler ->
  `CostPlan`/`PowerPlan`/compiled ops consumed by preview, tooling, and runtime;
  legacy migration reproduces exact values with golden tests; graph cost/toll/
  charge preview shown by inspector and rechecked at runtime (health floor);
  no simple-protocol field growth.
- **Persistence/rollback mismatch for debug graph pages:** keep schema-1
  Blueprints/save bytes/signatures unchanged and progress schema `1`; store
  schema-2 documents only as debug/test pages not exposed in simple UI/network;
  test schema-2 save/load and fail-closed unknown documents; document rollback
  caveat to delete debug graph pages before downgrading to v0.1.4; config stays
  schema `1` with additive ignored fields; no persistent runtime state.
- **Client/server contract changes sneaking into UI/protocol work:** do not add
  Forge/Grimoire/Table/Cast payload fields or change simple forge request forms;
  keep `CastPayloadCodecTest`/`TableLayoutTest`; verify no client entrypoint in
  dedicated server log; graph authoring remains server/debug-only.

### Rollback

- Keep each phase in a small commit; tag release checkpoint `v0.1.5`.
- No config schema bump (schema stays `1`, additive fields ignored by older
  Gson), no `PlayerProgress` schema bump, no network payload changes, and no
  persistent cast/anchor/trigger/toll state. Rollback is a code/docs/config
  revert: restore `build/libs/voicesorcery-0.1.4.jar` and revert commits,
  keeping backups of `run/config/voicesorcery/server.json` and world saves.
- Existing v0.1.4 schema-1 pages, signatures, codex entries, configs, and casts
  remain valid/castable on v0.1.5 and on rollback. Schema-2 debug graph pages
  (created only by v0.1.5 debug/test tooling) are unknown to v0.1.4; delete them
  before downgrading rather than expecting them to cast. Runtime state is in
  memory only and disappears on restart/reset; no spell runtime modifies chunk/
  block/world data. Extra new fields in `server.json` are ignored by v0.1.4
  Gson and existing operator values stay intact; regenerate config to receive
  v0.1.5 defaults if desired.

### Checks to confirm during implementation

- Confirm exact Fabric API 1.21.11 lifecycle symbols for world unload/chunk
  unload/player disconnect (`ServerWorldEvents.UNLOAD`, `ServerEntityEvents`,
  `ServerChunkEvents`, `ServerPlayerEvents.LEAVE`, `ServerPlayConnectionEvents`)
  and restore server config/properties after every selftest script.
- Confirm `CastPayloadCodecTest`/Phase5 preview checks/`TableRequestHandler`
  constructor and string outputs remain unchanged while switching to compiled
  representation; no schema-1 JSON bytes/signatures drift in `BlueprintCodecTest`,
  `SpellSignatureTest`, `ProgressCodecTest`, or Phase 9 old-page checks.
- Confirm every legacy Form/Effect/Modifier/mutation/dial/error/cap case migrates
  and behaves identically before deleting old direct dispatch; keep a temporary
  phase commit checkpoint to revert if runtime rewriting exposes gaps.
- Confirm new config fields/caps merge/clamp safely with old config JSON and
  existing custom overrides in `ServerConfigMergeTest`; confirm no client class
  loading on dedicated server, no RNG/chunk loads/name branches, and stress
  cleanup counters reach zero on every lifecycle path.

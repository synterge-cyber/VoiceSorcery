# VoiceSorcery v0.2.2 — Truthful Spells, Unbounded Authoring, and Cost-Based Power

> **Status:** planned (2026-12-20) — ready for implementation.
> **Baseline:** v0.2.1, Minecraft `1.21.11`, Fabric Loader `0.20.1`, Fabric API
> `0.141.7+1.21.11`, Loom `1.19-SNAPSHOT`.
> **Target:** v0.2.2. All phases form this update. Phase 1 stays self-contained
> for independent review and verification, but it ships with the rest of the
> release. v0.3.0 is reserved for a later, larger update.
>
> **Locked decisions from the product discussion:**
> - A spell has one resolved form. Preview, cost, and execution read the same
>   values; none of them independently reconstructs a spell from tiers.
> - Authored aspects (area, radius, range, count, duration, potency, and the
>   rest) have no low gameplay ceilings. Only technical safety ceilings remain,
>   and reaching one is visible to the player.
> - Costs are the balance mechanism: aether, channel time, and cooldown. Costs
>   follow actual leverage and combinations; they are not a single linear
>   "power points" number.
> - A large spell is not forbidden by its price. It may be stored and shown as
>   unaffordable until the player has enough capacity; affordability is not an
>   authoring or validation error.
> - Detonate has an independent blast radius. It is not a flat bonus attached
>   to spell size.
> - Effects never silently truncate targets. Technical limits are separate
>   from gameplay and are reported, not disguised.
> - Pending scheduled work keeps its cast alive. Skyfall's volley and ordinary
>   delayed/repeated effects share the same lifetime rule.
> - Visual magnitude scales with the resolved spell. Particle density has a
>   rendering budget; the gameplay area does not.
> - LLM authoring proposes concrete values. It does not choose hidden balance
>   ceilings, and its output is validated and resolved by the server before the
>   player sees a preview.
> - Terrain destruction is out of scope. Large spells affect entities, produce
>   feedback, and may leave visual scorch effects without changing blocks.

---

## 1. Objective and scope

The v0.2.1 feedback identifies one foundational problem and two narrow defects.

- The Advanced/Guided authoring model accepts meaningful continuous values,
  but runtime still converts them into an inherited `Blueprint` with coarse
  size tiers, flat modifier bonuses, and hard area/target ceilings. The spell
  the player builds, the spell the preview prices, and the spell that executes
  can therefore be three different spells.
- Detonate appears not to work when a size-0 spell is fired at the ground near
  a mob. In the current model it does fire, but at a much smaller hidden radius
  than the player has reason to expect.
- Skyfall executes its first impact and loses the rest of its volley because
  scheduled impacts depend on a cast instance that has already finished.
- The Arcane Table tabs have names but no statement of purpose.

The release fixes those defects by making resolved spell values authoritative,
then removes the gameplay ceilings that made those values untrustworthy and
replaces them with priced consequences. Presentation and authoring tools are
updated to show the same numbers.

### Done means

- **Arcane Table tabs:** every tab states its purpose in one line when active,
  exposes the same text as a tooltip, and includes it in narration. Labels stay
  short enough for the existing seven-tab bar.
- **Detonate:** a size-0 Ember spell with an authored 6-block detonation fires a
  6-block burst. It affects every eligible mob in that burst, not an arbitrary
  eight. The preview says "Impact burst: 6 blocks" before the cast.
- **Skyfall:** a three-impact Skyfall produces three impacts on their scheduled
  ticks, both standalone and from a persistent zone. Cancelling the cast, death,
  logout, dimension change, or server stop leaves no pending impacts.
- **Large spells:** a 20-block radius spell authored through Guided Forge, the
  graph editor, or LLM authoring resolves as 20 blocks. It is not silently
  reduced to the old 8-block limit, and its price reflects the area and potency
  it delivers.
- **Single truth:** for the same page and caster state, preview, charged cost,
  and executed effect contain the same radius, count, duration, potency, and
  targeting policy. A technical ceiling that changes an effective value appears
  in that preview and in the resolved cast.
- **Costs:** a larger, longer, stronger, or more numerous effect costs strictly
  more on the relevant channels. Combining multipliers can cost more than
  pricing each dial alone. No cost is based on how many mobs happened to be in
  range. A spell costing more aether than the player owns remains authorable.
- **Power fantasy:** a 20-block Ember impact reads as a 20-block event through
  shockwave extent, light, sound, shake, and fallout particles. Lower particle
  settings reduce density, never the visible extent of the blast or the
  gameplay result.
- **LLM authoring:** "a nuclear-sized ember spell" can resolve to a concrete
  large-radius proposal with a visible price and visible numbers. The player can
  edit those numbers before inscribing. Invalid or above-technical-limit output
  is reported, never quietly downsized.
- **Compatibility:** existing schema-2 pages still load. Legacy pages resolve
  to their old effective values until edited, except where deliberate fixes
  such as the Skyfall volley and removal of hidden target truncation apply.

### Out of scope

- Terrain, block, or structure destruction.
- New combat resources, damage types, or status effects.
- Replacing the existing server-hosted LLM transport or adding cloud providers.
- Client-side spell calculation or client-authoritative costs.
- A general redesign of the Arcane Table visual style.
- Reworking speech recognition, shout capture, or microphone settings.
- Per-target billing, encounter-based discounts, or refunds for missed shots.

---

## 2. Current-state findings

These are the implementation facts the plan is built on. Names identify the
current authority that must be removed or redirected.

### 2.1 The continuous graph is lowered into a tiered blueprint

Schema-2 graph nodes carry numeric parameters such as emitter radius, shape
radius, range, count, spacing, lifetime, speed, split count, and
`detonateRadius`. The effect node carries a continuous `potency`.

`CastInstanceService.synthesizeBlueprint` turns that graph into the older
`Blueprint` for execution. It preserves the emitter kind and some booleans,
but geometry is reconstructed from discrete levels. In particular:

- `detonateRadius > 0` becomes only the presence of the `DETONATE` modifier;
  its numeric value is discarded.
- The shape/emitter radius does not become the effect's area for every form.
  The synthesized size level is only mapped for cones.
- `EffectApplier.areaRadius(Blueprint, ServerConfig)` starts from
  `spells.sizeRadii[sizeLevel]`, adds fixed Flare and Detonate bonuses, and
  clamps to `spells.maxAreaRadius` (default and historical ceiling: 8 blocks).
- Cost and preview code also consume the legacy blueprint, so changing a graph
  value can change what the player sees without changing what executes, or
  change what executes without being priced.

A 20-block graph radius cannot survive this path. This is the direct cause of
the weak "nuclear" Ember result, independently of how its visuals were
authored.

### 2.2 Detonate is a hidden, size-coupled one-block bonus

For a size-0 spell, the current effective burst is:

- Detonate alone: `0 + 1 = 1 block`.
- Detonate with Flare: `0 + 1 + 1 = 2 blocks`.

A mob two blocks from a ground impact is measured from its body centre, above
the impact point, and can fall just outside either radius. Ground impacts also
run line-of-sight checks, which remain appropriate but cannot help a target
outside the radius. The spell can therefore trigger correctly and still hit
nothing, while the preview only says "within the radius cap."

The old line-of-sight self-occlusion fix is not the problem being revisited
here. The problems are that the blast radius is too small when size is zero,
is coupled to size, and is not shown. `DetonateModifier` also applies the
legacy eight-target detonation cap, which must not survive as a hidden limit.

A direct-hit target is deliberately excluded from the secondary burst because
it already received the direct effect. That double-hit guard stays; nearby
eligible targets must all be considered.

### 2.3 Skyfall's later impacts depend on a finished cast

`CastInstanceService.executeSkyfall` performs impact zero immediately. Every
later impact is submitted through `scheduleForContext`. The scheduled callback
returns unless the original cast instance still exists and is active. A
standalone Skyfall has no persistent anchor to keep that instance alive, so
the instance finishes after the first impact and the rest of the scheduled
work does nothing.

This is a lifetime rule bug, not a volley-position or animation bug. Delayed
and repeated program effects can share the exposure. A persistent zone
happening to keep an anchor alive is an accidental workaround, not a fix.

### 2.4 The Table tabs have labels but no explanations

`ArcaneTableScreen` defines the navigation labels in a private enum, while
`TableTab` defines only `titleKey()` and a generic narration hint. There is no
per-tab purpose string to render beneath the tab bar or attach as a tooltip.
The labels "Advanced," "Codex," and "Grimoire" require prior knowledge.

### 2.5 The authoring and safety limits are mixed together

Several checks described as server safety limits are balance limits in
practice: maximum area radius, detonation target count, and per-effect target
caps. Conversely, actual safety needs — entity scans, scheduled task counts,
particle work, and packet sizes — need to stay bounded. The new model separates
these categories before raising any limit.

---

## 3. Settled design

### 3.1 One resolved cast plan

Introduce an immutable server-side **resolved cast plan** as the only spell
representation consumed by preview, cost, and execution.

A resolver takes:

- a compiled schema-2 program or a legacy blueprint;
- the page's effect, mutation, and parameter draft;
- the caster's current rank, attunement, wand, and upgrades;
- shout multipliers and other cast-mode modifiers;
- the server's technical limits and balance tuning table.

It produces a plan containing, per operation:

- delivery form, shape, origin rule, direction rule, range, radius or
  dimensions, count, spacing, lifetime, and targeting policy;
- effect id, mutation, potency, damage/status values, duration, and interval;
- an optional independent impact burst, including its radius and eligibility
  rules;
- trigger/repeat structure and the conditions under which each part runs;
- the cost vector and affordability result;
- visual magnitude derived from the delivered values;
- zero or more effective-value notes when a technical limit was applied.

The plan is a snapshot. Scheduled impacts, repeat pulses, split children, and
other descendants reference the same immutable plan and do not recompute
geometry from mutable config or the caster's later equipment.

**Authority rules:**

1. Preview resolves a draft with the current server state and sends the
   displayed values and costs to the client. The client does not calculate an
   independent spell.
2. Casting resolves the inscribed page with the caster's current state. The
   server charges that plan. If equipment changed since the preview, the
   server's displayed-on-cast values are authoritative and are reported normally
   in cast feedback.
3. Execution consumes the plan directly for geometry, target eligibility,
   potency, and scheduling. `Blueprint` may remain as legacy input, but no
   runtime path may reconstruct an effect radius from legacy size tiers.
4. Cost is computed from the plan, not from a parallel word-weight-only or
   blueprint-only calculation.

**Migration shape:**

- Add `resolveProgram(...)` and `resolveLegacy(...)` entry points that return
  the same plan type. The legacy adapter computes the old effective values
  once and makes them explicit, preserving old pages until they are edited.
- Move geometry and target-policy inputs in `EffectApplier` and the form
  handlers to explicit resolved values. Keep the well-tested candidate
  filtering, line-of-sight, ordering, and status behavior; change where its
  numbers come from.
- Remove `synthesizeBlueprint` as an execution authority. Forms migrate in
  groups: area/radius and Detonate first, then projectile/beam/cone, then
  persistent zones, triggers, and the remaining effects.
- Existing behavior lives behind parity tests during migration. A migrated
  operation may not call the old tier calculation as a fallback.

### 3.2 Continuous authoring without gameplay ceilings

Every authored dimension is represented as a real numeric value end to end.
There is no conversion to "size 0/1/2" for execution or pricing.

The parameter registry used by validation, Guided Forge, the graph editor,
preview, and LLM guidance is the single definition of each parameter's label,
unit, default, and technical maximum. Adding a parameter must not require four
separate ranges to be kept in sync.

Defaults are deliberate and visible:

- Size/radius zero means no base area for that delivery. It does not imply a
  one-block Detonate.
- Detonate has a separate enabled state and radius. A Detonate spell can have
  size zero and a 6-block blast.
- Mutations that alter an aspect (for example Flare increasing radius) show
  their contribution as a separate line. They do not silently change a hidden
  tier.

#### Technical limits

Keep a separate `SpellLimits` concept with configurable safety ceilings and
absolute structural maxima. Initial technical defaults should comfortably
support play well beyond 20 blocks — for example, a 64-block effect radius and
a 1,024-entity candidate scan per operation — while staying bounded. Limits
cover candidate evaluation, scheduled tasks, active plans, trigger depth, and
packet size. They are not balance values and must not be tuned to make common
spells weaker.

Validation rejects values above the absolute technical maximum with the
offending parameter and limit named. If a server administrator configures a
lower technical ceiling, the resolver records the requested and effective
values and the preview shows a warning. A runtime safety ceiling reached by an
unpredictable condition must produce visible server feedback and must not
quietly apply only part of an operation. Normal play should encounter these
ceilings only under pathological entity or task loads.

#### Target-cap audit

Audit every per-effect target cap and decide whether it is a delivery property
or a leftover gameplay ceiling:

- Detonate's target cap and Vortex's target cap are hidden balance ceilings;
  replace them with full area eligibility subject to technical limits.
- Authored counts such as split children, chain jumps, pierce targets, and
  volley count are real properties. They are editable, displayed, priced, and
  carried into the plan without being reduced to old maxima.
- No effect may default to an undocumented small target count. If a form is
  intentionally single-target, the preview says so and the rule is part of the
  form definition.

Area target selection keeps deterministic ordering and a single reservation
guard per cast so a target is not struck twice by the same direct effect and
its secondary burst. That is a double-hit rule, not a target cap.

### 3.3 Cost follows delivered potency

Replace the old primary cost/cooldown calculation with a single balance
function over the resolved plan. It returns a vector:

- **Aether:** the primary price of delivered damage, status, and repeated work.
- **Channel time:** the price of size, complexity, and large simultaneous
  effects; the caster commits time before the effect lands.
- **Cooldown:** the price of burst and area, so the largest spells are events
  rather than a rotation.

The channels are calculated from the same underlying work but are not scalar
multiples of each other. If every channel were just "power × constant," the
spell that spends the cheapest channel would always dominate. Large area should
lean more on cooldown and channel time than a small precise spell; repeated
output should lean on aether and channel time; a single huge hit should lean
on cooldown. Exact coefficients live in one tuning table, not in individual
spell definitions.

**Work calculation:**

- Radial ground coverage uses a quadratic area factor relative to a reference
  radius. Lines, cones, and zones use their actual area or swept-volume
  approximation.
- Repeats, periodic pulses, volleys, and split children multiply the work they
  multiply at execution. Duration with no repeat does not get charged as if it
  emitted every tick.
- Damage, status strength, and status duration use potency factors relative to
  each effect's baseline.
- Combined growth is convex where independent dials multiply. Increasing radius
  and pulse count together must cost more than the sum of increasing each alone
  at its old price. The interaction exponent/table is part of the tuning data.
- Range that only delivers a fixed effect is cheaper than area or count, but it
  is still priced when it expands where the spell can reach.
- A delivery moving from one target to an area prices the new eligibility; it
  does not charge for an assumed number of victims.

Costs use saturating arithmetic so extreme but structurally valid values cannot
overflow into a cheap or negative price. The same function prices a draft, an
inscribed page, and a cast.

**Billing rules:**

- A deterministic plan can be fully priced and charged at cast start.
- Repeated and conditional work has a displayed per-firing price and maximum
  total. The server charges only firings that occur, reserves/checks the next
  firing before it starts, and never charges above the displayed maximum. It
  does not start a firing the caster cannot pay for; it stops that branch and
  reports why. The preview distinguishes "cast cost" from "maximum if all
  firings occur."
- Preview and preview refresh never cost anything. Rejected casts charge
  nothing.
- A price above the player's pool is an affordability state. The spell remains
  valid and inscribable; the preview shows the requirement and the player can
  reduce an aspect or gain capacity. Cost must not become another hidden cap
  that prevents extreme spells from existing.

Initial tuning targets a 20-block, high-potency Ember blast as a castable
late-progression event: substantial aether, a noticeable channel, and a long
cooldown, but not an unavailable spell. No balance coefficient may impose a
fixed maximum radius, target count, or spell count. Curves are adjusted from
playtests, not by reinstating ceilings.

### 3.4 Detonate

Detonate becomes a normal, explicit part of the plan:

- The Forge exposes Detonate as a choice with its own **blast radius** numeric
  control. Turning it on without editing shows a visible, meaningful default,
  not an implicit one-block rider. The Advanced graph's existing
  `detonateRadius` parameter maps to the same field.
- Radius zero with Detonate disabled means no burst. Detonate enabled requires
  a positive radius. The plan records that radius directly.
- At impact, the resolver's burst radius and eligibility are used. The burst is
  centered on the actual impact point, uses the existing corrected sight origin
  for ground/block impacts, and applies to every eligible living target in the
  area, not the old cap of eight.
- The directly struck target remains in the single-hit guard for that effect.
  Other targets are not excluded by distance tiers, target counts, or whether
  the impact was on a block or an entity.
- A ground impact with a 6-block burst reaches mobs beside the impact as
  intended. Body-centre measurement and line-of-sight remain; tests define the
  boundary explicitly rather than relying on a vague radius label.
- The preview reports the actual burst radius and its cost. The generic phrase
  "within the radius cap" is removed from spell descriptions.

This is delivered through the resolved plan rather than as a special case in
`DetonateModifier`. The modifier applies a resolved burst; it does not derive
one from `Blueprint` size.

### 3.5 Skyfall and scheduled work

Fix the lifetime invariant in the cast runtime:

- A cast instance tracks its pending scheduled tasks in addition to anchors and
  triggers.
- While any task is pending, the instance remains active. Completion is
  attempted only when pending tasks, anchors, and applicable triggers are all
  gone.
- Every schedule operation has one owner and one cancellation path. There is no
  path that lets a callback run against an inactive instance created by normal
  completion.
- Caster death, logout, dimension change, explicit cancellation, and server
  stop cancel pending tasks and release the instance immediately. The task
  limit is enforced before accepting work, not by dropping accepted work later.
- A Skyfall volley resolves its full count, spacing, impact points, effect, and
  visual magnitude once. Impact zero and later impacts use the same plan, and
  each impact gets its own hit guard so separate impacts can hit the same mob
  on their own merits. Each impact emits its own visual event.
- A persistent zone may start multiple volleys. Expiring the zone stops new
  volleys but lets an already-started volley finish, unless the whole cast is
  cancelled or the caster becomes invalid. This rule is documented and tested.

Because delayed and repeated effects use the same scheduling path, their tests
must pass with the new lifetime rule rather than Skyfall being patched alone.

### 3.6 Preview and authoring UI

The preview becomes the player's contract with the server.

- Show the concrete resolved values, not tier names: base shape/area, range,
  count, interval, duration, potency, independent impact burst, special
  targeting, and total cost. Pending attacks and triggered branches are marked
  as such.
- Show a compact cost line (aether, channel, cooldown) and an expandable
  breakdown by major contributor: base, area, repeats/count, potency, and
  mutation. A larger number must have a visible reason for its price.
- If a technical limit changed an effective value, show requested and effective
  values and why. Cost-based unaffordability is styled as a requirement, not a
  validation failure.
- Basic Forge gains continuous numeric controls for the aspects it exposes,
  including an explicit Detonate blast radius when Detonate is enabled. Numeric
  entry is supported; steppers do not define the maximum. The server validates
  and refreshes the preview after edits. While a refresh is pending, the old
  figures are marked stale rather than presented as current.
- Inscribe is blocked by structural/technical validation, not by an empty
  aether pool. Casting reports inability to pay.
- The Advanced graph editor and Guided Forge read labels, units, defaults, and
  allowed technical ranges from the shared parameter registry. They do not
  maintain separate lists that can drift.

### 3.7 LLM authoring

The server-hosted generator uses the same registry and preview as manual
authoring:

- Its guidance includes a concise list of dimensions, units, typical baseline
  values, and representative price bands. It is told to express intent as
  values and that the server will provide the exact cost. It is not given the
  old low caps to default to.
- Returned VS2 is validated and resolved without automatic balance clamping.
  Above-technical-limit output produces a specific error the player can revise,
  not a smaller spell. A valid but expensive spell shows its actual price.
- The generated proposal is editable in Guided Forge before inscribing. The
  player sees the numbers that will execute, including Detonate radius and
  area, alongside the bill.
- Add a regression fixture for a "nuclear-sized Ember" proposal that carries a
  large radius (at least 20 blocks) and survives resolution unchanged. The
  fixture tests the pipeline, not the exact wording produced by a model.
- Generation remains outside combat and never bypasses the server's
  validation, affordability, or casting rules.

### 3.8 Magnitude-driven presentation

Visuals are driven by a `visualMagnitude` resolved from the same operation
values as gameplay. They never feed back into radius, damage, or cost.

- The server sends bounded cosmetic events containing effect/mutation ids,
  impact position, delivery extent, magnitude, timing, and a visual id for
  grouping. It does not send client code or gameplay-authoritative values.
- A radial impact scales its flash, expanding shockwave, light level, ember
  fallout, lingering smoke, and sound with the resolved radius/potency. A
  large Ember blast has a visible front that reaches its full radius; the
  player should be able to judge the edge without measuring blocks.
- Particle density and total count are sampled against a client rendering
  budget. Sampling spreads particles across the whole affected area so a
  reduced-density setting never looks like a smaller blast. Layered shape,
  light, sound, and shake carry scale even at low density.
- Shake has a client toggle and distance falloff. Sound has normal attenuation
  and subtitles. Low-quality settings preserve the extent and timing of the
  event.
- Detonate gets a distinct secondary burst treatment at its own center and
  radius. Skyfall emits one event per scheduled impact at the correct due time,
  not a single event when the cast starts.

### 3.9 Arcane Table tab descriptions

Keep the seven existing tab labels; do not rely on longer names fitting every
GUI scale. Give every tab a metadata entry with a title key and a
`descriptionKey`. Both the navigation chrome and tab content use that metadata
so the keys are not duplicated between the screen enum and `TableTab`.

- A dedicated purpose strip directly below the tab bar shows the active tab's
  one-line description. It updates on tab change, wraps to at most two lines at
  narrow widths, and never overlaps scroll content; the existing shell layout
  accounts for its height.
- Hovering or focusing a tab shows the same text as a tooltip. Tab narration
  includes the title and purpose.
- Copy answers "what can I do here?":
  - **Forge** — Build and cast a spell from words.
  - **Codex** — Browse forms, effects, and how they behave.
  - **Grimoire** — Manage your saved spell pages.
  - **Research** — Unlock new words.
  - **Upgrade** — Improve your wand and pages.
  - **Guide** — Learn casting and spellcraft.
  - **Advanced** — Build a custom spell as a node graph.
- Localization coverage tests require every tab to have a nonempty title and
  description in each shipped language.

### 3.10 Compatibility, configuration, and protocol

- Schema-2 graph documents remain readable and writable. Widened numeric
  ranges do not require changing the schema version. Any new optional
  parameters decode with explicit defaults and round-trip.
- The legacy adapter preserves the old effective values of existing pages. When
  a legacy page is opened for editing, the formerly implicit Detonate radius is
  shown as its real value so the player can raise it. Intentional behavior
  changes for legacy pages are limited to bug fixes such as the Skyfall volley
  and removal of hidden target truncation.
- Old gameplay ceilings such as the area-radius cap and per-effect target caps
  are deprecated. They are not carried forward as the defaults of the new
  technical limits; otherwise an upgraded server would silently keep the old
  8-block ceiling. New technical-limit settings have their own names and high
  safety defaults. A config load that finds only old keys logs a clear
  migration notice and does not apply an old balance value as a technical cap.
- The server resolves and prices; the client only displays and requests. Any
  preview/plan payload expansion is covered by codec and network tests. If a
  protocol version is introduced, a mismatched client receives a normal
  incompatibility message rather than a decoding failure.
- New costs are charged by the same server path that authorizes the cast, not
  by a client prediction. A rejected cast leaves resources, cooldowns, and
  scheduled work unchanged.

---

## 4. Execution phases

Phases are ordered by dependency and risk. Phases 0 and 1 are small and can be
verified independently, but every phase ships together as v0.2.2. Do not
release intermediate cost behavior that has not completed the parity gate.

### Phase 0 — Reproductions and behavior characterization

- Add failing or explicitly characterized tests for:
  - a size-0 effect with an authored 6-block detonation fired at a block near a
    mob;
  - a standalone Skyfall with count 3 and spacing 10, and the same volley from a
    persistent zone;
  - a 20-block radius graph being clamped on the current path;
  - preview, charged cost, and executed radius/count disagreeing after a graph
    value changes.
- Capture golden fixtures for representative legacy pages through
  `resolveLegacy(...)` so migration can compare effective values and outcomes.
- Add a small test harness for advancing scheduled work with a fake/injected
  tick clock or the existing server test facilities, so lifetimes are tested
  without sleeping.

**Exit:** each reported defect has a failing or characterized reproduction;
existing legacy behavior has a baseline independent of implementation details.

### Phase 1 — Table purpose and cast-task lifetime

This phase is self-contained and can be verified before the spell-model work,
but it ships as part of v0.2.2.

- Add tab metadata, purpose strip, tooltips, narration, layout height, and
  localization tests. Verify all seven tabs at wide, narrow, and keyboard-only
  navigation.
- Add pending-task accounting to the cast runtime. Make completion and
  cancellation go through one ownership model. Route Skyfall's later impacts
  through it and verify each impact uses a fresh hit guard and emits its visual
  event.
- Cover delayed, repeated, zone-started, cancelled, dead/logged-out caster, and
  dimension-change cases. Verify the task limit rejects new work up front and
  no pending task remains after completion or cancellation.

**Exit:** tabs explain themselves; a Skyfall volley completes all impacts;
ordinary scheduled effects remain correct; no task outlives its cast.

### Phase 2 — Resolved cast plan and legacy adapter

- Introduce the immutable plan, its value objects, the shared parameter
  registry, and the single server resolver. Separate `SpellLimits` from balance
  tuning from the start.
- Implement `resolveLegacy(...)` and preserve the Phase 0 fixtures. Implement
  `resolveProgram(...)` for the operation kinds needed by area, projectile,
  beam, cone, and Skyfall.
- Route preview and execution geometry/targeting through the plan. Replace
  runtime calls that derive radius from `Blueprint` tiers with the resolved
  operation values. Keep candidate selection, line-of-sight, deterministic
  ordering, and hit guards as shared mechanics fed by the plan.
- Make `synthesizeBlueprint` non-authoritative for migrated operations. Add a
  guard/test that migrated paths do not call the legacy area helper to
  reconstruct a radius.
- Add plan-to-preview and plan-to-cost extraction so both consume the same
  values, even while the pricing formula is still the old one in this phase.

**Exit:** legacy parity fixtures pass; a plan's effective geometry is identical
wherever it is read; no migrated operation silently derives area from a legacy
size level.

### Phase 3 — Continuous values and Detonate

- Allow authored numeric values through compilation and resolution without
  lowering them into tiers. Raise parameter definitions to technical maxima;
  retain structural validation.
- Implement the target-cap audit. Make Detonate an explicit resolved burst with
  its own editable, priced radius and full area eligibility. Remove the
  detonation eight-target ceiling and other hidden area target ceilings.
  Preserve direct-hit double-damage protection and line-of-sight semantics.
- Put Detonate's numeric control in the basic Forge when enabled, and connect
  it to the existing graph parameter. Show its actual radius in preview copy.
- Move remaining operation kinds onto the plan and delete the old runtime
  recomputation paths. Old blueprint types remain only at the legacy input
  boundary or inside effect-specific behavior that no longer determines
  geometry.

**Exit:** the 6-block ground-impact case hits nearby mobs as specified; a
20-block graph spell resolves as 20; no runtime path lowers a requested radius,
count, or target policy to a legacy tier. Cost may still be preliminary until
Phase 4, so verification continues into that phase.

### Phase 4 — Cost model, preview, and LLM authoring

- Replace the primary aether/cooldown/channel calculation with the shared cost
  function over the plan. Add the tuning table, convex combination rules,
  deterministic billing for repeats/triggers, and affordability state.
- Update preview data and rendering to show concrete effective values, cost
  channels, breakdown, pending-cost status, and technical-limit notices.
  Remove the old tier-based cost display. Keep inscribe available for
  cost-unaffordable spells.
- Add server-side validation and charge ordering: resolve, validate, check the
  first charge, commit cost and state atomically, then schedule/execute. A
  rejected or unaffordable cast must not start scheduled descendants.
- Update Guided Forge and LLM guidance to use the shared registry and real
  ranges. Add the nuclear-Ember regression fixture and error handling for
  above-technical-limit output without automatic downsizing.
- Tune initial curves against representative spells: small spammable spells,
  medium area spells, a 20-block high-potency Ember blast, long-duration zones,
  and multi-impact volleys. Use playtest results to adjust the table, never a
  new ceiling.

**Exit:** preview, charged cost, and execution agree; cost rises with area,
multiplicity, potency, and their combinations; all three channels are visible;
a size-0/6-block Detonate and a 20-block nuclear spell are valid and correctly
priced; unaffordable spells remain authorable; LLM proposals show their real
numbers and price.

### Phase 5 — Magnitude-driven effects and feedback

- Extend cosmetic form events with resolved magnitude/extent and ensure
  Detonate bursts and every Skyfall impact carry their own event.
- Scale the existing in-house Ember/generic impact treatment to full extent:
  flash, shockwave reach, embers, smoke, light, sound, and optional shake.
  Add a meaningful secondary treatment for Detonate. Keep work within the
  existing vanilla-particle/in-house renderer approach and no new VFX library.
- Separate spatial extent from particle sampling. Implement client density/
  quality controls and shake toggle, preserving full visible reach and correct
  timing at every setting.
- Keep visual event creation bounded and cosmetic only; test that disabling or
  reducing effects never changes targets, damage, or cost.

**Exit:** a 20-block Ember impact visibly reaches 20 blocks under every quality
setting; a 6-block Detonate is distinct and readable; Skyfall shows one impact
per due tick; effects remain client-safe and non-authoritative.

### Phase 6 — Verification, documentation, and release checkpoint

- Run the full automated and manual matrices below, including dedicated-server
  and multiplayer checks.
- Update player documentation: unbounded parameters, how radius/area and
  combinations are priced, cost channels, affordability vs validation,
  technical-limit notices, Detonate semantics, and Skyfall/zone behavior.
- Update server documentation for technical limits and the deprecated old
  balance caps, including the warning/migration behavior. Document that server
  administrators can impose lower technical ceilings but that these are
  reported as limits, not silently inherited balance.
- Update `README.md`, `PROGRESS.md`, test report, and version metadata at the
  release step. Archive the new manual evidence with the existing test notes.

**Exit:** all gates pass; release notes describe the intentional behavior
changes for legacy pages; no known path still prices or executes from hidden
tier values.

---

## 5. Verification and tests

### Automated gates

- **Resolver tests:** the same input and caster state yields identical plans
  from preview resolution and cast resolution; plans are immutable; scheduled
  descendants retain their snapshot; rank/gear/shout modifiers are applied once.
- **Legacy parity:** Phase 0 fixtures resolve to their old effective values,
  except the explicitly listed fixes. Existing schema-2 documents round-trip
  and are not rewritten on load.
- **Detonate:** size 0 with radius 6 hits occupied positions within 6 and misses
  beyond the defined boundary; a mob two blocks from a ground impact is hit;
  block impacts and entity impacts both work; walls block where line-of-sight
  should; the direct target is not double-struck; more than eight nearby mobs
  are all affected up to the technical safety ceiling.
- **Continuous values:** radius 20, counts, lifetimes, and other values above
  old tiers survive from graph to resolved plan to execution. Above-absolute-
  technical-limit input is rejected with a named limit, not lowered. A lower
  server technical ceiling yields a visible note and matching effective values.
- **Skyfall/scheduler:** three impacts land at ticks 0, 10, and 20; each emits
  an event and applies effects; a zone can start multiple volleys; zone expiry
  does not cancel a started volley; death, logout, dimension change,
  cancellation, and server stop cancel everything; no pending tasks or active
  instances remain; the task limit rejects overflow up front.
- **Target policy:** no hidden per-effect target cap truncates an area effect.
  Authored counts are honored. Deterministic nearest/UUID ordering is
  preserved. Technical overflow is reported and is never a partial silent
  application.
- **Cost:** every tested increase in radius, coverage, repeat count, potency,
  or their combination increases the relevant channels according to the tuning
  table; combinations cost at least the convex expectation; no integer overflow
  or negative cost occurs; very large costs are representable. The same plan
  yields the same total for preview and charge.
- **Billing:** preview refreshes charge nothing; rejected/affordable-check
  failures charge nothing and schedule nothing; deterministic casts charge
  once; repeated/conditional firings charge only when started and never exceed
  the displayed maximum; insufficient next-firing funds stop that branch with
  feedback.
- **Preview/UI:** the preview exposes exact effective values and a cost
  breakdown; unaffordable casts remain inscribable; stale preview state is
  distinct; Detonate's actual radius is visible in the basic Forge and graph
  editor. Localization tests cover all new labels and tab descriptions.
- **LLM fixtures:** valid nuclear proposal remains large through validation and
  resolution; above-limit output returns a named error and is not automatically
  reduced; preview shows model-proposed values and server-calculated cost.
  Generation failure or timeout never creates a charge or scheduled work.
- **VFX:** visual events contain resolved extent/magnitude; particle count is
  within client budget; sampling spans the whole area; disabling visuals or
  lowering quality changes no gameplay outcome; Skyfall/Detonate events
  are emitted at their own positions/times.
- **Existing suites:** all prior program compilation, migration, cost, preview,
  balance, modifier, network, and self-test suites must pass or be updated only
  with an intentional documented behavior change.

### Manual client and server matrix

Run with a real client and dedicated server, not only unit tests:

1. **Detonate from the original report:** create or load a size-0 Ember spell,
   enable Detonate at 6 blocks, shoot the ground two blocks from a mob, and
   verify the hit and the preview copy. Also test direct impact, wall cover,
   and ten nearby mobs.
2. **Skyfall standalone and in a zone:** count 3+ with visible spacing; confirm
   all impacts, visuals, sounds, and hits. Cancel mid-volley, die mid-volley,
   and leave the dimension mid-volley; confirm nothing lands afterward.
3. **Nuclear Ember:** ask the LLM for a nuclear-sized Ember spell; confirm the
   proposal shows a real large radius (test at least 20), channel, cooldown, and
   aether cost; edit radius down and up and watch values/cost update; cast in an
   open area and at a wall. Confirm the effect reaches the shown radius and the
   charge matches the preview at cast state.
4. **Cost behavior:** compare a small Ember, a 20-block Ember, a repeated small
   zone, and a multi-impact Skyfall. Confirm each costs more for the dimension
   increased, that a high-cost spell remains inscribable, and that an
   unaffordable cast fails cleanly without cooldown or task leakage.
5. **Technical limit:** set a lower technical radius ceiling on a test server.
   Confirm preview reports requested and effective values, casting matches the
   effective value, and raising the ceiling back restores the full spell.
   Confirm old config keys do not silently reinstate the 8-block cap.
6. **Presentation:** verify a large blast at maximum and minimum particle
   settings still visibly spans its radius, shake can be disabled, sound has
   subtitles, and Detonate/Skyfall each have distinct, correctly timed
   feedback.
7. **Tabs:** view every tab at the narrowest supported window and largest GUI
   scale; confirm the purpose strip never overlaps content, updates on tab
   change, and is available via hover and keyboard narration.
8. **Multiplayer:** player A casts a large spell; player B sees matching
   visuals and takes the effects. The server, not either client, enforces cost,
   limits, and targets. A client with a stale preview cannot cast at the stale
   price.

### Performance checks

- Measure server tick time for a 20-block area operation with many entities,
  a three-impact Skyfall, and overlapping zone volleys. Entity filtering and
  deterministic ordering stay bounded by technical limits.
- Confirm large visuals are client-side sampled within budget and do not
  generate per-particle server traffic.
- Run repeated cast/cancel cycles and assert scheduled task and instance counts
  return to baseline.

---

## 6. Risks, mitigations, and checks

| Risk | Mitigation |
| --- | --- |
| **Migration changes old spells unexpectedly** | Legacy adapter plus golden fixtures; intentional changes enumerated in tests and release notes; graph pages use authored values while legacy pages preserve old effective values until edited. |
| **Preview and cast diverge again through a second calculation path** | One resolver and plan; preview/cast parity tests; remove legacy geometry recomputation as an authority; server sends preview results rather than letting the client price. |
| **Large spells make small spells obsolete** | Price combinations convexly and spread cost over aether/channel/cooldown; include small, medium, and large archetypes in tuning tests. Do not solve it with caps. |
| **Costs make large spells uncastable in practice** | Treat affordability separately from validity; tune the 20-block nuclear case as a real castable event; allow capacity growth; use cooldown and channel so aether alone is not always the blocker. |
| **Cost exploits through combined dials or repeats** | Price the resolved plan including repeats, count, and interactions; property tests for monotonicity, overflow, and combination pricing; server-authoritative billing. |
| **Entity or particle spikes from large areas** | Separate technical ceilings from balance; spread visual sampling across full extent; benchmark candidate scans; report technical overflow rather than partially applying silently. |
| **Scheduled work leaks or cancels too aggressively** | One owner and cancellation path; pending-task accounting; tests for completion, zone expiry, death, logout, dimension change, and stop; task limits enforced at admission. |
| **LLM output still produces weak or invalid spells** | Shared parameter registry and ranges; no automatic clamping; resolve and validate server-side; show numbers, cost, and named errors; regression fixture for the nuclear proposal. |
| **UI clutter from continuous controls and cost detail** | Basic Forge exposes only relevant controls with a compact cost line and expandable breakdown; the graph editor remains the full-precision surface; responsive tests cover narrow layouts. |
| **VFX work hides gameplay changes** | Magnitude is derived from the plan and is read-only to presentation; tests confirm visual toggles/quality never alter targets, damage, or charge. |
| **Old server config silently keeps old ceilings** | Do not migrate deprecated balance caps into technical-limit defaults; new keys have high safety defaults; log a clear notice when old keys are found. |

### Checks to confirm during implementation

- No migrated execution path calls `EffectApplier.areaRadius(Blueprint, ...)`,
  a legacy size-tier lookup, or a per-effect target cap to decide gameplay.
- A search for `maxAreaRadius`, detonation target caps, and related fields finds
  only deprecated config handling and technical-limit tests, not balance
  policy.
- `detonateRadius` has one meaning from the UI/graph through the plan to the
  burst; it is never reduced to a boolean.
- Skyfall has no special lifetime exception; it uses the scheduler contract
  shared by delayed and repeated effects.
- No new numeric slider or validation metadata duplicates the parameter
  registry.
- Every target-selection path can point to the rule that prevents double
  application, and to the separate technical ceiling that bounds scans.
- Costs shown before inscribing and before casting both come from the server
  resolver; the client never invents a price.
- Visual quality settings change only cosmetic sampling and effects, never the
  plan or its execution.

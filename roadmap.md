# VoiceSorcery Roadmap — v0.1.3 to v0.2.0

Status: **living roadmap**. Last updated 2026-12-19.

This is a release-level roadmap, not an implementation plan. Use it to choose a
milestone, then draft a detailed plan for that milestone with concrete file
paths, symbols, interfaces, commands, tests, and rollback notes. Inspect the live
tree first and do not assume the file layout or defaults here are still exact.

## Fixed design constraints

These apply to every milestone unless an explicit decision changes them:

- **PvE first.** PvP remains a dormant config safety layer; do not design around
  it or tune it unless a milestone says so explicitly.
- **Server authoritative.** Clients send intent and render previews; the server
  resolves validation, Word ownership, power, costs, targets, and execution.
- **Deterministic, no RNG.** No random damage, spread, target choice, proc, or
  crit in these releases. Any future crit feature must be explicit and opt-in.
- **Old pages keep working.** New spell representations need a migration path;
  simple forged pages must remain castable and understandable.
- **The simple forge remains first-class.** Advanced spellbuilding is additive,
  not a forced replacement for Form + Effect + Modifier.
- **Bounded work.** Caps, entity limits, lifetimes, tick budgets, and cleanup are
  part of every new mechanic, not a later optimization.
- **Data-driven damage and resistances.** Use damage types/tags and explicit
  rules, not hard-coded mob IDs.
- **Additive config compatibility.** New fields get defaults and validation;
  existing operator values are not silently overwritten.
- **A new Word must earn its place.** It needs a clear role, weakness, at least
  three meaningful cross-Word interactions, tests, preview support, localization,
  and research/trial integration where applicable.

## Release overview

| Version | Status | Theme | Primary outcome |
|---|---|---|---|
| **v0.1.3** | Complete (2026-12-19) | Damage diversity | Rime is a real cold option; Shock and Rend provide non-fire damage; resistances are visible and testable |
| **v0.1.4** | Complete (2026-12-19) | Delivery and modifiers | Beam, Cone, Quake, Chain, Pierce, Detonate, and generalized Split create distinct spell shapes |
| **v0.1.5** | Planned | Composable core | A versioned spell graph, compiler, and bounded timeline runtime replace the single-shot internal path without changing existing pages |
| **v0.2.0** | Planned | Spellcraft | Zone/Aura/Sigil/Skyfall, Charge/Repeat/Persist/Trigger/Toll, explicit Shout cast mode, Vortex, Master's Wand tier, proficiency budgets, advanced forge, showcase spells, optional experimental LLM authoring |

Versions are sequential. Do not start the v0.1.5 graph implementation before the
v0.1.4 vocabulary is settled; doing so would force the graph node contract to
change while it is being migrated.

## Pre-v0.1.3 prerequisite — Arcane Table UI foundation

Do this before adding Shock/Rend or new tabs so the Forge does not overflow again.

- Replace the Arcane Table's fixed pixel coordinates with a responsive layout
  shell using vanilla 1.21.11 layout APIs (`LinearLayout`, `GridLayout`,
  `FrameLayout`/`HeaderAndFooterLayout`, `ScrollableLayout`, `TabNavigationBar`).
  Keep the existing `UiKit`, `WordChip`, and `DialStepper` widgets; do not add a
  third-party UI dependency for this screen.
- Give every tab a clipped, scrollable content viewport so additional Words,
  mutations, and sections extend the layout instead of colliding with the footer.
- Split the Forge into clear regions: Word pickers (wrapping grids), dials and
  spoken-name note; name field and scrollable preview card; dedicated cost/error
  action area with Inscribe and Close. No text may draw under buttons or outside
  its card.
- Use a small shared spacing/padding scale and reusable card/row helpers so new
  tabs have the same structure.
- Keep all networking and server-authoritative preview semantics unchanged; this
  is a client-side layout refactor only. Verify at multiple window sizes/GUI
  scales and with enough fake Words to force scrolling.

## v0.1.3 — Damage Diversity

**Status:** Complete (2026-12-19) — release `build/libs/voicesorcery-0.1.3.jar`; see [`PROGRESS.md`](PROGRESS.md) for evidence and selftest results.

**Theme:** Ember must not be the only practical damage answer. Fire immunity
stays meaningful because other damage paths exist.

### Required content

- **Rime rework**
  - Cold damage with a dedicated damage type/tag.
  - Slow/freeze remains its identity.
  - **Deep Chill** strengthens/extends control.
  - **Frostbite** becomes a damage payoff, such as bonus damage or a shatter
    burst on slowed/frozen targets.
- **Shock**
  - Instant lightning/arcane burst with no lingering damage.
  - Higher cost/cooldown than basic Ember in exchange for immediate non-fire
    damage.
  - Mutations: **Chain** (deterministic jumps, capped, falloff) and **Overload**
    (single-target burst).
- **Rend**
  - Physical damage with stacking bleed and/or armor break.
  - Rewards repeated hits; useful against armored and fire-immune targets.
  - Mutations: **Deep Cut** (stronger bleed) and **Sunder** (armor reduction).

### Systems and infrastructure

- Add data-driven damage types for cold, shock, rend, and physical impact, with
  appropriate vanilla tags. Do not hard-code mob names.
- Add a bounded server-side status layer for non-fire damage over time, starting
  with Rend bleed. It must cap stacks, expire, clean up on death/logout/unload,
  and never require loading chunks.
- Add clear combat feedback for immunity and resistance.
- Extend target profiles in balance tests: normal, fire-immune, armored, and
  boss/high-health targets.
- Add research, trials, mutations, previews, localization, debug self-tests, and
  voice-distinct names for Shock and Rend; update Rime's existing content.
- Keep the simple forge unchanged structurally; only the word catalogue grows.

### Exit gate

- A fire-immune target can be killed at a competitive rate using Shock, Rend, or
  Rime with zero Ember damage.
- Each damage Effect has a mechanically distinct role and weakness, not merely a
  different damage-type label.
- No RNG, no hard-coded mob checks, and no unbounded status ticks.

### Out of scope

Quake, Vortex, Beam, Cone, new Forms/Modifiers beyond Shock/Rend mutations, graph
work, and advanced authoring.

## v0.1.4 — Delivery and Modifiers

**Status:** Complete (2026-12-19) — shipped as `voicesorcery-0.1.4.jar`; 15 Words, 11 research recipes, 12 mutations, Phase 9 world selftest and updated stress suite passing.

**Theme:** the same Effects should play differently depending on how they are
delivered. Establish the vocabulary that v0.1.5 will turn into a graph.

### Required content

- **Beam Form**
  - Instant straight line from the caster.
  - Works with every non-cantrip Effect (Ember, Gale, Rime, Shock, Rend, Quake).
  - Uses bounded ray/line-of-sight checks and target caps.
- **Cone Form**
  - Short, wide blast in front of the caster.
  - Works with every non-cantrip Effect.
- **Quake Effect**
  - Physical area impact with damage, light knockback, and stagger (Gale/Gust remain the dedicated knockback options).
  - Mutations: **Aftershock** (implosion pull then delayed second pulse) and **Concussion** (extended stagger plus Weakness).
- **Modifiers**
  - **Chain** — deterministic jumps to nearest valid targets, capped hits with
    per-hop falloff.
  - **Pierce** — passes through a capped number of targets with falloff.
  - **Detonate** — impact creates an area burst; generalizes what Flare does for
    Ember.
  - **Split** — generalized beyond Flick to supported projectile-producing Forms via per-Form compatibility metadata (Flick remains the only projectile-producing Form in v0.1.4; behavior unchanged).

Note from the developer for the planning phase (resolved in the v0.1.4 plan): Chain and Detonate are general Modifiers usable with every Effect, including Shock and Ember; only the redundant `shock_chain` mutation + `chain` modifier combination is rejected as `MODIFIER_CONFLICT`, while Flare + Detonate stack their radius bonuses additively under the area cap.

### Systems and infrastructure

- Replace Flick-only modifier restrictions with explicit per-Form modifier
  applicability metadata.
- Define and enforce caps for chain jumps, pierced targets, detonation targets,
  and modifier combinations.
- Extend preview metrics to show target count, area, and expected total damage
  where relevant.
- Add world self-tests for Beam/Cone geometry, line-of-sight, target selection,
  and deterministic Chain/Pierce ordering.
- Add research/trials/mutations/preview/localization for Quake and the new Words.

### Exit gate

- Every Form works with every valid Effect and every compatible Modifier.
- New behaviour is deterministic, bounded, and covered by world self-tests.
- Existing v0.1.3 pages remain unchanged.
- A Form or Modifier that only works with one Effect is not ready to ship.

### Out of scope

Charged or persistent casts, zones, triggers, graph authoring, and LLM work.

## v0.1.5 — Composable Core

**Theme:** build the engine grammar needed for Meteor Storm, charged beams, and
domain-like spells. Mostly architecture; no broad player-facing content release.

### Architecture

- Introduce a versioned **spell program** as a bounded graph of typed nodes:
  - emitters: projectile, beam, cone, skyfall, zone, aura
  - effects: existing damage/control Effects
  - shapes/targeting: point, sphere, cone, line, self, zone
  - timing: instant, charge, repeat, persist, delay
  - triggers: on impact, on expiry, on enter, each tick
  - costs: Aether, cooldown, charge time, health toll
- Add a compiler/validator that turns a graph into an immutable compiled spell.
  Preview, balance preview, save encoding, and execution must share this
  compiled representation.
- Migrate the current `Blueprint` into a one-stage program. Existing simple pages
  and signatures must remain stable; new graph spells need a versioned signature
  scheme.
- Replace the single-shot executor with a bounded cast instance and deterministic
  game-tick scheduler. Support lifecycle cleanup on death, logout, disconnect,
  world unload, and server stop.
- Add runtime primitives for timeline nodes (charge, repeat, persist, delay,
  trigger) and cost nodes (toll), even if the player-facing editor does not use
  them yet.
- Keep the simple forge UI unchanged. Graph authoring can be debug/test-only
  during this release.
- Provide save/config migration tests and stress tests for multiple persistent
  cast instances.

### Exit gate

- All existing blueprints load, migrate, preview, sign, and cast with identical
  observable results.
- Graph validation rejects cycles, over-budget nodes, impossible triggers, and
  unsafe durations before execution.
- A 30-second multi-caster stress run with persistent emitters/zones stays within
  entity, tick, and cleanup budgets.
- Tooling exists to construct and inspect test graphs without hand-editing
  serialized data.

### Out of scope

Player-facing advanced forge UI, new Forms/Effects beyond what v0.1.4 already
shipped, proficiency, and LLM authoring.

## v0.2.0 — Spellcraft

**Theme:** expose the composable core as a creative spellbuilding release while
keeping the simple forge as the default path.

### New vocabulary

- **Forms**
  - **Aura** — persistent effect centered on the caster.
  - **Zone** — persistent area placed at the aimed point.
  - **Sigil** — placed delayed trap triggered by entry or delay.
  - **Skyfall / Volley** — deterministic multi-projectile pattern or falling
    projectiles.
- **Effects**
  - **Vortex** — pulls targets toward a point; setup for Quake, area Ember, and
    Meteor Storm. Give it two mutations and research/trial integration.
- **Behavior/cost properties**
  - **Charge**, **Repeat**, **Persist**, **Trigger**, **Toll**, **Seek**
    (deterministic target lock, never random homing).

### Shout cast mode

Shout is a **cast-time mode**, not a Form/Effect and not an authored Modifier Word.
The player chooses normal or Shout when casting; the page itself does not need a
separate Shout version.

- **Explicit input first.** Keyboard uses a hold-to-shout modifier during the
  channel (Sneak by default or a rebindable key). Voice uses the same held key or
  an explicit selected/toggled cast mode; the player still speaks the page name
  normally. Do not require literal microphone loudness.
- **Server-authoritative `CastMode`.** Add normal/shout mode to the cast request
  and `CastSession`. The server applies Shout cost and effect parameters; clients
  only send intent and render the preview/HUD.
- **Broadcast, not free power.** Shout widens area, beams/cones, range, or
  knockback/force depending on the Form/Effect, and increases Aether cost plus
  recovery/cooldown. It is not a flat damage multiplier. Show the exact Shout
  preview and extra cost; reject the cast if the extra Aether is unavailable.
- **No map reveal.** Shout uses louder, more conspicuous feedback where
  appropriate but never reveals the player's position on the map.
- **Define per-Form behaviour.** Forms with no meaningful Shout mapping (for
  example Blink, unless a concrete range/vulnerability trade-off is designed) do
  not offer Shout rather than receiving a fake benefit.
- **Optional later enhancement.** A calibrated "shout by voice" setting may be
  added after the explicit mode is stable: relative level above the player's
  calibrated normal voice (not an absolute room dB target), valid sustained
  frames, clipping/noise handling, and server-side classification from the same
  utterance PCM. It must remain opt-in and never block the explicit key/toggle
  path.

### Progression and authoring

- Add a **Spellcraft proficiency** layer with two budgets:
  - **Complexity budget:** node count, stages, triggers, duration, persistence,
    and parameter ranges.
  - **Power budget:** damage, area, control, duration, and what charge/toll can
    buy.
- Reuse existing research, trials, and wand tiers to unlock Words and raise
  budgets. Add a separate skill/XP track only if playtesting proves the existing
  progression loop cannot carry it.
- Add the **Master's Wand** as the third and endgame wand tier, upgraded from
  Adept at the Arcane Table through a deterministic deed-and-materials recipe
  rather than a random drop or vanilla crafting recipe.
  - It raises the tier caps (Weight, Aether, attuned pages) and is the main
    source of higher Spellcraft complexity and power budgets, including the
    upper end of Advanced Forge authoring such as larger graphs, more stages or
    triggers, longer persistence, and wider parameter ranges.
  - It is capacity and authoring headroom, not a free flat damage multiplier
    beyond the regular tier power curve. All validation, costs, and server caps
    still apply; Master's Wand never bypasses ownership or Word unlocks.
  - Existing Apprentice/Adept pages must remain castable and unchanged. Ship the
    item model/texture, localization, creative-tab entry, Arcane Table upgrade
    path, preview tier display, and progression tests with the tier.
- Keep the simple forge as the default. Add an **Advanced Forge** for node
  editing, templates, and shareable spell codes.
- Every candidate spell must show a full preview: cost, charge time, area,
  duration, expected damage/control, budget usage, unlocked limits, and the
  normal/Shout comparison when Shout is available.

### Showcase spells

These must be assembled from primitives, not implemented as hardcoded special
cases:

- **Meteor Storm** = Zone + Repeat + Skyfall + Flick + Ember + size.
- **Charged Beam** = Beam + Charge + Pierce + Ember or Shock.
- **Domain-lite** = self Aura/Zone + Persist + effects inside the field + Toll.
- **Frost trap** = Sigil + Rime + Trigger.
- **Vortex setup** = Vortex + Quake or area Ember.

A full rule-rewriting Jujutsu-style Domain is not required in v0.2.0. Domain-lite
is a costly persistent field; rule-changing domains are a later design.

### Optional experimental LLM authoring

Only start this after the graph, validator, compiler, and preview are stable:

1. Natural language description -> proposed graph using only known node types.
2. Deterministic validation of syntax, unlocked Words, budgets, caps, and costs.
3. Preview of what the spell will do.
4. Player edits and confirms; the server stores and executes the validated graph.

The LLM never runs during combat and never produces freeform executable code. The
node editor/templates remain the non-LLM path. If LLM authoring is not reliable by
release cutoff, it slips to v0.2.1 rather than blocking Spellcraft.

### Exit gate

- Every showcase spell is constructible through the advanced forge and via the
  validated LLM path when that path is enabled.
- Shout works through the explicit keyboard and voice controls with identical
  cost/effect, uses server-authoritative cast mode/preview, and never requires
  literal microphone loudness.
- The Master's Wand is obtainable through the Arcane Table upgrade path, works
  with all existing pages, displays its tier/scaling in previews, and unlocks
  higher proficiency budgets without bypassing charges or caps.
- Simple pages and v0.1.5 saved graphs still work.
- Every damage Effect has a non-fire route against fire-immune targets; target
  profiles remain in the balance matrix.
- Multi-zone, multi-caster, beam-heavy, and trigger-heavy stress scenarios stay
  within caps and clean up correctly.
- No RNG and no runtime LLM execution.

## After v0.2.0 — candidate backlog, not scheduled

- **Drain** (lifesteal/body-toll damage Effect) once Toll and sustain rules exist.
- **Mend** and friendly-target healing once ally targeting rules are designed.
- **Barrier / Wall** persistent collision and territory mechanics.
- **Conduit / summons / companions** only after entity/AI budget design.
- Full rule-changing Domains.
- Random crits as an explicit opt-in system, never default spell variance.
- PvP balance, only when explicitly prioritized.

## Cross-release checklist for adding a Word

For each new Form, Effect, Modifier, or mutation:

1. One-sentence role, weakness, and at least three meaningful cross-Word uses.
2. Two mutation branches for a new Effect; define how existing mutations behave
   with new Forms/Modifiers.
3. Registry/weight/validation/research/trial/ownership integration.
4. Preview support plus localization for names, descriptions, errors, and
   feedback.
5. Damage type/tag or explicit non-damaging rule; no hard-coded mob IDs.
6. Target-profile balance checks, including fire-immune targets for damage.
7. Server caps, cleanup, and a stress/self-test scenario.
8. Update README, server setup/config docs, progress notes, and release version.

## What to settle before drafting each detailed plan

- **v0.1.3:** exact Shock and Rend mutation formulas; whether bleed uses a custom
  status effect or a server-side status service; which damage types carry armor
  or magic tags.
- **v0.1.4:** Beam/Cone target geometry and caps; Chain/Pierce falloff; whether
  Detonate is a modifier on all Forms or only impact Forms.
- **v0.1.5:** graph serialization/signature contract; migration of `Blueprint`
  and `SpellSignature`; cleanup boundaries for persistent cast instances.
- **v0.2.0:** proficiency progression source; Advanced Forge interaction design;
  Master's Wand upgrade requirements, tier caps, and budget bonuses; Shout input
  bindings and per-Form effect/cost mapping; cast-mode network contract; LLM
  provider/privacy model and whether it ships in 0.2.0 or 0.2.1.

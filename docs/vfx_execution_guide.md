# VoiceSorcery VFX Execution Guide

Operational playbook for the VFX overhaul. It describes **how** to execute
`docs/vfx_spec.md` (the single source of truth for **what**). Run each session
in a **fresh agent session** with that phase's prompt so context stays small
and accurate.

## Session Map

| Session | Scope | Depends on | Code integration? |
|---|---|---|---|
| **0** | Update `docs/vfx_spec.md` + create this guide + checkpoint commit | — | Docs only (done) |
| **1** | Phase 1: procedural masks + preview sheet | 0 | No — new files only |
| **2** | Phase 2: Effect JSON profiles + offline validator | 1 | No — new files only |
| **3** | Phase 3a: `sigil_rings` model | Blockbench MCP | No — assets + Python validator only |
| **4** | Phase 3b: `skyfall_meteor` model | 3 (validator), Blockbench MCP | No — assets only |
| **5** | Phase 3c: `ward_plate` model | 3 (validator), Blockbench MCP | No — assets only |
| **6** | Phase 3d: `aura_shards` model | 3 (validator), Blockbench MCP | No — assets only |
| **7** | Phase 4: vertical slice — Beam + Chain + all 7 Effects + debug command | 1, 2 | Yes — full build/test |
| **8** | Batch A: Flick + Cone + Split + Pierce | 7 | Yes |
| **9** | Batch B: Zone + Blink + Detonate | 7 (8 recommended) | Yes |
| **10** | Batch C: Sigil + Skyfall + Ward + Aura (GeckoLib) | 3–7 | Yes |
| **11** | Cleanup: retire legacy VFX code/assets/tests + final QA | 7–10 | Yes |

Rules for running sessions:

- Sessions 1–6 only create new files/directories; they must not modify
  existing Java/build files (the GeckoLib Gradle dependency is added in
  Session 7). Sessions 1–6 may run in parallel with each other if needed, but
  Session 2 reads the masks from Session 1 and Sessions 4–6 reuse the model
  validator from Session 3.
- Sessions 7–11 are sequential and touch shared code. Do not run two code
  sessions at once.
- Commit at the end of each session on `main` (one commit per phase). Never
  mix unrelated changes into a VFX commit.
- If a session runs low on context, split its work by form/modifier, not by
  randomly cutting files; finish and validate one unit before starting the
  next.

## Preconditions & Tools

- **Python**: `numpy` and `Pillow` are installed for system `python3` in the
  user site (`~/.local/lib/python3.14/site-packages`). Verify with
  `python3 -c "import numpy, PIL; print(numpy.__version__, PIL.__version__)"`.
  If missing, install with:
  `uv pip install --python /usr/bin/python3 --target "$(python3 -c 'import site; print(site.getusersitepackages())')" numpy pillow`
- **Mask generator run command**: `python3 tools/generate_vfx_masks.py`
  (add no external network/art; scripts must stay offline and deterministic).
- **Blockbench MCP (Sessions 3–6)**: Blockbench desktop app running with the
  `sosadly/blockbench-mcp` bridge plugin connected to the agent session on
  port 8787 (or the configured MCP port). If Blockbench MCP tools are not
  visible in the session, stop and tell the user instead of hand-writing
  `.geo.json` (exception: when the user explicitly supplies an exact
  `.geo.json`/`.animation.json` blueprint, write those files directly and
  still use Blockbench MCP for texturing, UV inspection, and screenshots).
- **Visual QA (user-run)**: the user runs the dev client and reviews
  `tools/out/vfx_mask_preview.png`, Blockbench screenshots, and in-game shots.
  Agents run scripts/validators and `./gradlew test` / `./gradlew build`.
- **Gradle**: `./gradlew test` and `./gradlew build` must pass at the end of
  every code session (7–11).
- **Do not** add new sound assets or build an audio system in this overhaul
  (audio is deferred; preserve existing sounds only, see spec Audio Scope).

## Global Rules for Every Session

1. Read `docs/vfx_spec.md` first, then only the relevant section of this guide
   and the files named in the session prompt.
2. Assets must be original and generated offline; no network downloads, no
   external art. Mask generation is deterministic (fixed seeds, same bytes on
   rerun).
3. Keep existing gameplay untouched: VFX is cosmetic, read-only to resolved
   plans; `OFF`/`REDUCED` detail and quality settings never change gameplay
   outcomes, costs, damage, or targeting.
4. Never bake color/hue into GeckoLib textures: strictly neutral grayscale
   (`R == G == B`), tinted at runtime per active Effect.
5. Use the resolved envelope (extent/range/half-angle/burst/count, weight,
   `visualMagnitude`) from `ResolvedCastPlan` / `ResolvedOperation` — no fixed
   size constants where a resolved value exists.
6. Use the primary visual Effect rule from the spec when multiple Effect
   nodes exist.
7. Keep bounded payloads/caps and defensive clamps in every new field/event.
8. Report what changed, commands run, validation output, and outstanding user
   visual checks at the end of each session.

---

## Session 1 — Phase 1: Procedural Masks + Preview Sheet

### Session prompt

> Read `docs/vfx_spec.md` and `docs/vfx_execution_guide.md` (Session 1).
>
> Create `tools/generate_vfx_masks.py` using Python (`numpy` and `Pillow`) to
> deterministically generate the 17 masks in the spec Mask Contract into
> `src/main/resources/assets/voicesorcery/textures/spells/masks/`:
>
> 1. Primary Effect masks (XY-periodic, verified): `ember_mask.png`,
>    `gale_mask.png`, `rime_mask.png`, `shock_mask.png`, `rend_mask.png`,
>    `quake_mask.png`, `vortex_mask.png` with the content written in the spec.
> 2. Secondary Effect masks (XY-periodic, verified):
>    `<effect>_secondary.png` for all 7 Effects with complementary fine detail
>    as listed in the spec.
> 3. Shared shape masks: `beam_gradient.png` (bright vertical core fading
>    across X, constant/tileable along Y), `ring_mask.png` and
>    `slash_mask.png` (clamped, zero at all borders).
>
> Requirements:
> - All 17 outputs: exactly 128x128, 8-bit single-channel grayscale PNG (`L`
>   mode), deterministic fixed seeds, offline.
> - Every XY-periodic mask mathematically wraps seamlessly in both axes;
>   verify periodicity in code. `beam_gradient.png` verifies X periodicity
>   and Y uniformity. `ring_mask.png` / `slash_mask.png` verify zero borders.
> - Write and run a labeled preview grid at `tools/out/vfx_mask_preview.png`
>   showing every mask tiled 2x2 so seams and contrast are visible.
> - Script fails loudly (non-zero exit) if any format/wrap/border check fails.
> - Run the script twice and confirm byte-identical output (determinism).
>
> Do not modify Java/build files. Report the command, validation summary, and
> list of generated files.

### Checks / done when

- `python3 tools/generate_vfx_masks.py` succeeds; all 17 PNGs exist with mode
  `L`, 128x128; determinism check passes; preview grid exists.
- User opens `tools/out/vfx_mask_preview.png` and confirms each mask reads
  clearly and has no visible seams/too-soft rime/too-noisy shock etc. Tweak
  contrast/frequency parameters and rerun within the session if needed.
- Commit: `Add Phase 1 procedural VFX masks and preview generator`.

---

## Session 2 — Phase 2: Effect JSON Profiles + Validator

### Session prompt

> Read `docs/vfx_spec.md` (Effect JSON Contract / Mask Contract) and inspect
> the generated PNGs in
> `src/main/resources/assets/voicesorcery/textures/spells/masks/`.
>
> Create the 7 Effect JSON files in
> `src/main/resources/assets/voicesorcery/spell_vfx/effects/`:
> `ember.json`, `gale.json`, `rime.json`, `shock.json`, `rend.json`,
> `quake.json`, `vortex.json`.
>
> Each JSON must follow the spec schema exactly:
> - `id`, `weight` (Ember 2, Gale 2, Rime 2, Shock 3, Rend 2, Quake 3, Vortex 3)
> - `colors`: 3-stop high-contrast `#RRGGBB` ramp (`core`, `mid`, `edge`) so
>   each Effect is instantly recognizable
> - `textures`: `primary_mask` = `textures/spells/masks/<id>_mask.png`,
>   `secondary_mask` = `textures/spells/masks/<id>_secondary.png`
> - `shader`: `scroll_u`, `scroll_v`, `secondary_scroll_u`,
>   `secondary_scroll_v`, `fresnel_power`, `dissolve_sharpness`,
>   `vertex_jitter`, `additive` (use `false` for vortex's darker core and
>   non-additive rend treatment where appropriate)
> - `lighting`: `dynamic_light_level` (integer 0-15)
> - `particles`: vanilla particle ids for `ambient` and `impact` plus
>   `density_multiplier`
> - `impact_sound` and `mutation_accents` preserving the values in the spec.
> Pick coherent values and directional motion (primary/secondary scroll in
> opposing or complementary directions) per Effect.
>
> Then create and run `tools/validate_vfx_assets.py` (offline Python) that
> validates: valid JSON; schema fields/types; id matches filename; exact
> expected effect id set and weights; valid `#RRGGBB` colors and pairwise
> distinct stops; numeric shader/lighting/particle bounds from the spec; every
> referenced mask path exists on disk (and is 128x128 `L` PNG); particle ids
> match `namespace:path` and are non-empty; mutation accent hex values.
> Non-zero exit on any failure; print a concise pass summary.
>
> Do not modify Java/build files. Run the validator and report the summary.

### Checks / done when

- 7 JSON files exist; `python3 tools/validate_vfx_assets.py` passes.
- User optionally reviews the profile table (colors, additive flags, light
  levels, particle pairs).
- Commit: `Add Phase 2 VFX effect profiles and asset validator`.

---

## Sessions 3–6 — Phase 3: GeckoLib Models via Blockbench MCP

Run **one model per session**. Each session uses the live Blockbench MCP
tools to author, paint, animate, screenshot, inspect, and export; then runs
`tools/validate_vfx_models.py`. Always neutral grayscale only.

Common prompt preamble for each session:

> Read `docs/vfx_spec.md` (GeckoLib Model Contract) and
> `docs/vfx_execution_guide.md` (this session). Ensure Blockbench MCP tools
> are available; if not, stop and say so.
>
> Using the Blockbench MCP tools, create the GeckoLib animated model for the
> `<form>` Form of the VoiceSorcery `voicesorcery` mod. Strict rules:
> - canonical frame from the spec (centered on origin, ~2.0 blocks across;
>   `+Y` up for `sigil`/`ward`/`aura`, `-Y` downward travel nose at `y = 0`
>   for `skyfall_meteor`, `ward_plate` facing `+Z`)
> - paint ALL textures strictly neutral white/grayscale (`R == G == B`,
>   128x128 power-of-two PNG, bright white runes/core highlights, subtle
>   mid-gray bevels, dark edges; no baked hue)
> - exact required top-level bones from the spec
> - exact animations `spawn`, `idle`, `trigger` with durations and loop modes
>   from the spec (`idle` loops; `spawn`/`trigger` play once and hold last)
> - take front (`+Z` face for `ward_plate`), top, and isometric screenshots
>   on a dark background (`#141418`), save them under
>   `tools/out/models/<model>-front.png`, `-top.png`, `-iso.png`, inspect for
>   clipping, bad pivots, ugly UV stretching and fix before exporting
> - export exactly to the paths in the spec table
> - do not modify Java/build files.

### Session 3 — `sigil_rings` (sigil) + model validator

Model brief: three nested concentric 3D rune rings (`ring_outer`,
`ring_middle`, `ring_inner`) plus hovering octahedral crystal `core`; sharp
arcane silhouette, thin angled plates and floating rune segments; animations
`spawn` 0.35s, `idle` 2.0s loop (counter-rotation Y/X), `trigger` 0.4s.

Also create `tools/validate_vfx_models.py` (offline Python) with a model
manifest for all four models (paths from the spec) and an optional
`--model <name>` filter. Checks for each selected model: files exist at exact
paths; Geo JSON parses; required bones present; `spawn`/`idle`/`trigger`
animations present with expected durations and loop flags; texture is
power-of-two 128x128, strictly grayscale (`R == G == B` on every pixel),
non-empty and readable. Sessions 4–6 run it for the new model then all
models. Commit: `Add sigil_rings GeckoLib model and VFX model validator`.

### Session 4 — `skyfall_meteor` (skyfall)

Model brief: faceted jagged lance/meteor `core` plus outer energy `fins`;
downward-traveling sharp silhouette; animations `spawn` 0.30s, `idle` 1.2s
loop, `trigger` 0.35s. Run `python3 tools/validate_vfx_models.py --model
skyfall_meteor` and `--all`. Commit: `Add skyfall_meteor GeckoLib model`.

### Session 5 — `ward_plate` (ward)

Model brief: faceted octagonal/articulated floating barrier shield (`plate`,
`core`, with stepped arches, wrap-around wings, and front boss crystal)
facing `+Z`; animations `spawn` 0.30s, `idle` 2.0s loop (hover/shimmer/core
spin), `trigger` 0.35s (impact recoil/rim flare). Validate `--model
ward_plate` and `--all`. Commit: `Add ward_plate GeckoLib model`.

### Session 6 — `aura_shards` (aura)

Model brief: ring of four floating angular shards (`shard_1`..`shard_4`)
orbiting at ~1.0-block radius around the center; animations `spawn` 0.40s,
`idle` 2.0s seamless quarter-turn orbit with bobbing, `trigger` 0.35s outward
pulse. Validate `--model aura_shards` and `--all`. Commit: `Add aura_shards
GeckoLib model`.

Review gate after each session: user reviews the saved screenshots and
approves silhouette/UV/pivots before the next model is considered final.

---

## Session 7 — Phase 4: Vertical Slice (Beam + Chain + All 7 Effects + Debug)

### Session prompt

> Read `docs/vfx_spec.md` (Resolved Envelope, Runtime & Rendering Contract,
> Behaviour to Preserve) and `docs/vfx_execution_guide.md` (Session 7).
>
> Before writing any rendering code, inspect the project's Gradle
> classpath/sources for the exact Minecraft 1.21.11 `RenderPipeline`,
> `RenderPipelines` registration, Fabric `WorldRenderEvents` extraction/draw
> signatures, and GeckoLib 5.4.7 classes. Do NOT guess older APIs.
>
> Implement the vertical slice ONLY:
> 1. Add GeckoLib 5.4.7 for Fabric 1.21.11 via Modrinth Maven (scoped
>    `exclusiveContent`, filter `maven.modrinth`) in `build.gradle`, pin in
>    `gradle.properties`, add `"geckolib": ">=5.4.7"` to
>    `src/main/resources/fabric.mod.json`. *(From this session onward, the dev
>    client and any test players need GeckoLib 5.4.7 installed even though
>    GeckoLib form rendering lands in Session 10.)*
> 2. `EffectVfxRegistry`: resource-reload listener loading the 7
>    `spell_vfx/effects/*.json` profiles, defensive validation, built-in
>    `arcane` fallback, mutation accents and impact sound hooks.
> 3. `SpellRenderPipelines` + `shaders/core/spell_energy.{vsh,fsh}` (add a
>    descriptor JSON only if required by the inspected 1.21.11 `RenderPipeline`
>    API):
>    dual-scrolling grayscale mask sampling (primary + secondary), 3-stop
>    color ramp mapping, Fresnel rim glow, alpha dissolve, vertex jitter,
>    emissive response driven by `lighting.dynamic_light_level` (with a packed
>    block-light floor), plus a standard additive translucent fallback path
>    when Iris shaders are active (optional Iris detection only, no hard
>    dependency). Register the pipeline in client init via `RenderPipelines`.
> 4. Extend `FormVisualS2C` / `FormVisualEvents` with bounded `weight` and
>    `visualMagnitude` fields, sourced from `ResolvedCastPlan`/`ResolvedOperation`
>    at emission (fallback to legacy derivation when zero). Update payload
>    tests.
> 5. `ActiveSpellVfxManager` + immutable `SpellRenderState` extraction/draw
>    phases on `WorldRenderEvents`: lifecycle cleanup on
>    disconnect/world/dimension change/stop, distance+extent culling scaled
>    per spec, caps and eviction, `VfxDetail` `FULL`/`REDUCED`/`OFF` handling,
>    bounded particles spanning the full resolved area, and single dispatch so
>    migrated events are not also rendered by the legacy path.
> 6. Implement ONLY:
>    - Form `Beam`: nested dual 3D cylinder mesh + impact flare ring, length
>      from resolved endpoint, thickness from weight scale; all 7 Effects
>      driven by JSON profiles.
>    - Modifier `Chain`: jagged midpoint-displaced 3D ribbon arc using the
>      active Effect style from each resolved chain jump (new bounded emission
>      + render path), replacing the legacy `modifier_chain` particle cue
>      visual while preserving existing audio.
> 7. Add the debug command inside the existing `/voicesorcery` command tree:
>    `/voicesorcery vfx <form> <effect> [modifier] [radius=<blocks>]
>    [range=<blocks>] [weight=<n>]`, gated by gamemaster permission and
>    `serverConfig.debugCommandsEnabled`. It emits through the resolved-plan
>    visual path in front of the player, ignores mana/cooldowns, and changes
>    no gameplay state.
> 8. Retarget affected tests (`FormVisualPayloadTest`,
>    `FormVisualEmissionTest`, `MagnitudeVfxTest`, etc.) and add tests for
>    registry fallback, payload clamps, extent/weight/magnitude scaling,
>    debug gating, and cleanup.
>
> Compile and run `./gradlew test` and `./gradlew build`, fixing all errors.
> Keep legacy paths for not-yet-migrated forms/cues; do not delete legacy
> files yet. Report test results and what the user should test in client.

### Done when

- `./gradlew test` + `./gradlew build` pass.
- User runs client: `/voicesorcery vfx beam rime chain` and
  `/voicesorcery vfx beam ember` render cleanly; test each of the 7 effects
  and `radius=2` vs `radius=12`; confirm scaling, no z-fighting, no legacy
  duplicate beams, and debug command is blocked without permission/debug flag.
- Commit: `Add VFX vertical slice: Effect registry, spell pipeline, Beam + Chain, debug command`.

---

## Session 8 — Batch A: Flick + Cone + Split + Pierce

### Session prompt

> Read `docs/vfx_spec.md` and `docs/vfx_execution_guide.md` (Session 8).
> Build on Session 7 only; inspect current signatures before coding.
>
> Implement the next forms/modifiers in the new renderer and resolved-plan
> emission:
> - Form `Flick`: effect-driven projectile visual/trail (replaces
>   `ParticleTrails.flickTrail` / hardcoded projectile trail), impact burst
>   spanning resolved burst radius; keep existing projectile entity behavior
>   and audio.
> - Form `Cone`: length = resolved range, aperture = resolved `halfAngle`,
>   wall thickness from weight scale, full-area particles.
> - Modifier `Split`: multiple child projectiles/decorators positioned from
>   resolved split geometry using the active Effect material.
> - Modifier `Pierce`: pierce penetration visual/decorator using resolved
>   extents.
> - Extend emission sites (`FlickProjectile`, `CastInstanceService`,
>   `FlickForm`, `ConeForm`, modifier code) to pass resolved extent/weight/
>   visualMagnitude. Migrate affected `SpellFeedback` visual cues to the new
>   manager while preserving audio and action-bar feedback.
> - Update debug command to accept the new forms/modifiers.
> - Add/adjust tests for extent scaling, emission, lifecycle, and preserved
>   gameplay isolation. Keep single dispatch; do not duplicate legacy visuals.
>
> Run `./gradlew test` and `./gradlew build`. Report user QA commands.

### Done when

- Tests/build pass; user verifies in client: `/voicesorcery vfx flick ember
  split`, `/voicesorcery vfx cone rime chain`, pierce on beam/flick, at small
  and large extents, all 7 effects; no double rendering or leftover legacy
  flick trail/cue particles.
- Commit: `Add Batch A VFX: Flick, Cone, Split, Pierce`.

---

## Session 9 — Batch B: Zone + Blink + Detonate

### Session prompt

> Read `docs/vfx_spec.md` and `docs/vfx_execution_guide.md` (Session 9).
> Build on Sessions 7–8; inspect current signatures before coding.
>
> Implement:
> - Form `Zone`: grounded field renderer driven by resolved radius and
>   duration/pulses, effect mask/ramp motion, dynamic feedback, full-area
>   particle sampling.
> - Form `Blink`: arrival/departure effect scaled from resolved extent/weight
>   with active Effect material, replacing legacy blink particle ring visual
>   while keeping `BLINK_ARRIVAL` audio.
> - Modifier `Detonate`: burst visuals at resolved `detonateRadius` including
>   explicit 6-block size-0 rule; migrate `DETONATE` form handling from legacy
>   `FormVisualManager` into `ActiveSpellVfxManager` (single dispatch) and
>   preserve full-radius sampling at 20+ blocks under FULL/REDUCED, zero
>   particles under OFF, and particle budgets. Update `MagnitudeVfxTest` to
>   target the new implementation.
> - Migrate remaining visual cues owned by these forms/modifiers
>   (`quake_pulse`, `modifier_detonate`, `blink`) to the new manager; preserve
>   audio. Keep old code paths for still-unmigrated forms only.
> - Update debug command for new forms/modifiers and arbitrary detonate
>   radius; add/adjust tests.
>
> Run `./gradlew test` and `./gradlew build`. Report user QA commands.

### Done when

- Tests/build pass; user verifies `/voicesorcery vfx zone gale chain`,
  `/voicesorcery vfx zone vortex`, `/voicesorcery vfx blink rime detonate`,
  `/voicesorcery vfx beam ember detonate radius=20` (or equivalent detonate
  size args), detail `FULL`/`REDUCED`/`OFF`, and no legacy duplicates.
- Commit: `Add Batch B VFX: Zone, Blink, Detonate`.

---

## Session 10 — Batch C: Sigil + Skyfall + Ward + Aura (GeckoLib)

### Session prompt

> Read `docs/vfx_spec.md` (GeckoLib Model Contract, Resolved Envelope,
> Runtime contract) and `docs/vfx_execution_guide.md` (Session 10). Build on
> Sessions 3–9; inspect GeckoLib 5.4.7 class signatures on the classpath
> before coding.
>
> Implement the four GeckoLib hybrid forms using the Phase 3 assets:
> - Register/load `sigil_rings`, `skyfall_meteor`, `ward_plate`, `aura_shards`
>   from `geo/spells/`, `animations/spells/`, `textures/spells/models/` via
>   GeckoLib's `GeoObjectRenderer` / `GeoRenderState` (do NOT spawn dummy
>   `EntityType` entities just to render VFX).
> - Custom `GeoRenderLayer` tinting from `EffectVfxRegistry` (core/mid/edge
>   ramp, mutation accents where defined); neutral grayscale textures only;
>   honor `VfxDetail` and distance/extent culling.
> - Map animations: `spawn` on start, `idle` loop while active, `trigger` on
>   pulse/impact; apply the sublinear/capped per-form scaling rules from
>   `docs/vfx_spec.md` (separating procedural footprint/orbit/volley radius
>   from solid mesh scale) and align `-Y` to velocity for `skyfall_meteor`
>   and `+Z` outward for `ward_plate`.
> - Extend emission for `Sigil`/`Skyfall`/`Ward`/`Aura` from resolved plans;
>   Aura and Ward currently lack proper resolved visual emission — add it.
>   Migrate remaining `SpellFeedback` visual cues (`ward`, `ward_block`,
>   `impact` etc. not already migrated) to the new manager while preserving
>   audio and action-bar feedback; keep `damage_immune`/`damage_resisted`
>   simple feedback (or migrate as documented) without gameplay impact.
> - Update debug command to support all 9 forms, 7 effects, legal modifiers;
>   add/adjust tests for model/registry loading, animation mapping, scaling,
>   tinting/fallback behavior, and lifecycle.
>
> Run `./gradlew test` and `./gradlew build`. Report user QA commands.

### Done when

- Tests/build pass; user verifies all four hybrid forms across all 7 Effects
  (e.g. `/voicesorcery vfx sigil quake trigger`, `skyfall shock`, `ward rime`,
  `aura vortex` etc.; exact argument syntax per debug command), animations
  play correctly, tinting looks right, scaled extents (2 vs 20+) look right,
  no z-fighting or clipping, and legacy duplicates are gone.
- Commit: `Add Batch C VFX: Sigil, Skyfall, Ward, Aura GeckoLib forms`.

---

## Session 11 — Cleanup & Final QA

### Session prompt

> Read `docs/vfx_spec.md` (Legacy Migration & Cleanup, Audio Scope,
> Behaviour to Preserve) and `docs/vfx_execution_guide.md` (Session 11).
> All 9 forms, 7 effects, and 4 modifiers must be on the new renderer first.
>
> Remove legacy VFX code/assets and finalize:
> - Delete `scripts/generate-vfx-assets.py`, old `textures/vfx/*`,
>   `FormVisualRenderer`, `FormVisualManager`, `FormVisualClient`,
>   `VfxTextures`, `VisualForm`, `EffectVisualProfile(s)`, legacy
>   `ParticleTrails` visual tables, `ProjectileRenderer` trail override if
>   superseded.
> - Replace/retarget legacy tests (`VfxResourceTest`,
>   `EffectVisualProfileTest`, `FormVisualManagerTest`) with new asset/registry/
>   renderer-state tests; keep updated `FormVisualEmissionTest`,
>   `FormVisualPayloadTest`, `MagnitudeVfxTest` coverage.
> - Update `VoiceSorceryClient` registrations; ensure single clean event path,
>   cleanup on disconnect/dimension change/stop, caps, detail tiers, culling,
>   and debug command gating remain verified.
> - Confirm existing sounds still play (audio behavior preserved; no new audio
>   engine); remove dead visual-only code but do not delete `ModSounds` /
>   `sounds.json` / sound assets.
> - Update docs (`README.md`, `PROGRESS.md`, etc.) to describe the new VFX
>   pipeline; remove references to deleted legacy scripts/assets.
> - Run `python3 tools/generate_vfx_masks.py` determinism check,
>   `python3 tools/validate_vfx_assets.py`,
>   `python3 tools/validate_vfx_models.py --all`, `./gradlew test`,
>   `./gradlew build`. All must pass.
>
> Report final QA matrix and anything still needing user visual confirmation.

### Final QA checklist (user-run where visual)

- [ ] All 9 Forms x all 7 Effects render with their Effect colors/masks/particles.
- [ ] All 4 Modifiers work on every legal form (Chain: beam/cone/flick/ward/
      blink/zone/aura/sigil/skyfall per `WordRegistry`; Split/Pierce: flick/
      beam per legality; Detonate: legal forms) and use active Effect material.
- [ ] Extent/range scaling: small vs large vs 20+ (up to 64) radius behaves
      correctly for Beam, Cone, Zone, Sigil, Skyfall, Ward, Aura, Detonate.
- [ ] Weight scaling visibly affects thickness/aura presence within clamp.
- [ ] Detail `FULL`/`REDUCED`/`OFF`: OFF disables VFX fully; particle budgets
      respected; no gameplay/cost/damage change.
- [ ] Large-radius bursts reach full area with particles; plane/edge no clips.
- [ ] Disconnect, dimension change, world change, death/logout, server stop
      leave no stuck visuals.
- [ ] Iris active: additive translucent fallback renders; vanilla: primary
      shader renders.
- [ ] `/voicesorcery vfx` works for all forms/effects/modifiers and is denied
      without gamemaster permission/debug flag.
- [ ] Existing sounds still play; no removed legacy files referenced.
- [ ] `tools/out/vfx_mask_preview.png` and reviewed model screenshots match
      final assets.

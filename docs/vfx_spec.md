# VoiceSorcery VFX Specification

This is the single source of truth for the VoiceSorcery VFX overhaul. It
describes **what** the new VFX system is. For **how** to execute it (session
prompts, commands, checkpoints, acceptance gates), see
`docs/vfx_execution_guide.md`.

Status: replaces all in-world spell visuals in the mod. Audio is explicitly
out of scope for this overhaul (preserve existing impact sounds; see
[Audio Scope](#audio-scope)).

## Target Platform & Libraries

- Mod ID: `voicesorcery`
- Minecraft: `1.21.11` (Fabric, Official Mojang mappings)
- Core procedural rendering: Vanilla 1.21.11 `RenderPipeline`
  (`RenderPipelines.register(...)`) + Fabric `WorldRenderEvents`, using split
  extraction (`SpellRenderState`) and drawing phases. Inspect the actual
  1.21.11 signatures on the project classpath before writing renderer code;
  never guess older Fabric/vanilla APIs.
- Solid 3D animated models: GeckoLib `5.4.7` for Fabric 1.21.11
  (`geckolib-fabric-1.21.11-5.4.7`, Modrinth Maven) using `GeoRenderState`
  and a custom `GeoRenderLayer` for Effect tinting. Added via Modrinth Maven
  (scoped `exclusiveContent`, filter `maven.modrinth`) and declared in
  `fabric.mod.json` as `"geckolib": ">=5.4.7"`.
- Shader compatibility: include an additive translucent fallback path when
  Iris shaders are active. Iris is an optional runtime dependency only; use
  `FabricLoader.isModLoaded("iris")` plus optional/reflective access to Iris
  state, never a hard dependency.

## Modular VFX Contract (Form + Effect + Modifier)

- **Form** controls 3D geometry and trajectory.
- **Effect** controls color ramp, seamless grayscale mask textures, shader
  motion, dynamic light, and particles.
- **Modifier** mutates geometry topology or spawns secondary decorators using
  the active Effect's material.
- **Weight Scaling**: `weightScale = clamp(0.75f + 0.12f * totalSpellWeight,
  0.75f, 2.25f)`. Weight drives thickness, rim/aura presence, and layered
  offset; it is not the only size driver (see Resolved Envelope).
- **Primary Effect Rule**: when a resolved operation contains more than one
  Effect node, the primary visual Effect is the first Effect node in execution
  order (same rule as `findVisualEffect` / `findFirstEffect`). Preview,
  emission, and rendering must agree on this deterministic choice.

## Resolved Envelope & Scaling

Every spell visual scales with the spell's **resolved envelope**, sourced from
`ResolvedCastPlan` / `ResolvedOperation` (`PlanResolver`) — never from fixed
constants:

- **Extent**: resolved radius, range, half-angle, beam length/width, burst
  radius, skyfall impact radius, count, duration, interval.
- **Weight**: resolved `totalSpellWeight` from the plan's `CostPlan.weight()`.
- **Magnitude**: resolved `ResolvedCastPlan.visualMagnitude()` /
  `ResolvedOperation.visualMagnitude()`
  (`1 + extent * 0.35 + potency * 0.25`). This is the authoritative magnitude;
  the legacy client formula
  `max(1, 1 + radius * 0.35 * (1 + min(16,count) * 0.02))` is only a fallback
  for events that do not carry a resolved magnitude.

`FormVisualS2C` is extended with bounded cosmetic fields `weight` and
`visualMagnitude` (in addition to its existing extent fields). Zero/absent
values fall back to the legacy derivation. These remain cosmetic only and
never feed gameplay.

Scaling channels:

| Channel | Source | Drives |
|---|---|---|
| Extent / range | Resolved event fields (`radius`, `dx/dy/dz`, `halfAngle`, burst radius, count) | Geometry length/thickness/footprint, decal size, skyfall descent height, particle sampling volume, modifier scatter, broadcast/render culling distance |
| Magnitude | Resolved `visualMagnitude` (fallback: event `magnitude()`) | Emissive/brightness response, particle density, dissolve sharpness, secondary scroll intensity |
| Weight | Resolved total spell weight | `weightScale` multiplier for thickness, rim/aura presence, layered offset |

Per-form parameterisation:

- **Beam**: length = endpoint offset; core radius = base radius x `weightScale`.
- **Cone**: length = resolved range; aperture = resolved `halfAngle`;
  wall thickness = base x `weightScale`.
- **Zone**: footprint radius = resolved extent (procedural ground ring,
  magic-circle quad, and vertical energy wall scale linearly with `extent`).
- **Sigil / Ward**: footprint/barrier extent uses the resolved value, while
  uniform GeckoLib mesh scale is sublinear and clamped so high-radius casts
  stay crisp instead of turning into oversized blocks:
  - `Sigil`: `modelScale = clamp(extent / canonicalRadius, 0.75f, 4.0f) *
    clamp(weightScale, 0.75f, 1.5f)`; beyond ~4–6 blocks, a procedural outer
    perimeter ring spans the full resolved radius.
  - `Ward`: `modelScale = clamp(0.8f + 0.35f * sqrt(extent), 0.8f, 3.0f) *
    clamp(weightScale, 0.75f, 1.35f)`.
- **Aura**: `extent` drives the procedural ground ring and the radial orbit
  offset of `shard_1`..`shard_4` (or ring radius); individual shard mesh
  scale is clamped (`clamp(0.75f + 0.15f * sqrt(extent), 0.75f, 2.0f) *
  clamp(weightScale, 0.75f, 1.5f)`).
- **Skyfall**: impact radius = resolved extent (drives procedural ground
  telegraph ring, spawn spread, descent height, and volley meteor count);
  individual meteor mesh scale is sublinear and clamped:
  `modelScale = clamp(0.75f + 0.25f * sqrt(extent), 0.75f, 3.0f) *
  clamp(weightScale, 0.75f, 1.5f)`.
- **Flick**: projectile trail length/size derives from resolved radius/extent
  and weight; impact burst radius = resolved burst radius.
- **Blink**: arrival/departure effect size derives from resolved radius
  (default caster footprint) and weight.
- **Split / Chain / Pierce / Detonate**: child spacing, arc length, pierce
  spike extent, and burst radius derive from the resolved operation and its
  burst radius. Detonate uses the resolved `detonateRadius` (including the
  explicit 6-block size-0 rule from v0.2.2).

Gameplay ceilings were removed in v0.2.2, so visuals must work up to the
technical ceiling (`ServerConfig.HARD_MAX_TECHNICAL_EFFECT_RADIUS = 64.0`
blocks, matching `FormVisualS2C.MAX_RADIUS = 64.0`). Broadcast distance must
scale with resolved extent: `max(64, extent + 16)` blocks from the relevant
point; render culling likewise adds the resolved extent to its base distance.
Particles must sample across the full resolved area (not just a fixed small
radius) at every detail tier except `OFF`.

## Asset Split (20 Words + Fallback)

- **Procedural Forms (5)**: `flick`, `blink`, `beam`, `cone`, `zone`
- **Hybrid / GeckoLib Forms (4)**: `ward` (hex plate/dome), `aura` (orbiting
  shards), `sigil` (multi-ring glyph), `skyfall` (meteor/lance)
- **Effects (7)**: `ember`, `gale`, `rime`, `shock`, `rend`, `quake`, `vortex`
- **Modifiers (4)**: `split`, `chain`, `pierce`, `detonate`
- **Fallback Effect**: `arcane` (built into Java; used for unknown/missing
  effect ids; never fails rendering).
- **Mutation Accents (14)**: optional per-mutation accent colors preserved in
  Effect JSON (see below) so mutation visuals are not lost.

Every `EmitterKind` maps to a Form: `PROJECTILE` -> flick, `TELEPORT` -> blink,
`BEAM` -> beam, `CONE` -> cone, `SKYFALL` -> skyfall, `ZONE` -> zone,
`AURA` -> aura, `SIGIL` -> sigil; `ward` is an anchor form with its own
resolved event. Not every modifier is legal on every form (e.g. Cone allows
Chain only; Ward allows Chain and Detonate); the shader/material system is
combination-agnostic, so every legal combination uses the active Effect's
material automatically.

## Directory Layout

- `tools/generate_vfx_masks.py` — deterministic procedural texture generator
  (128x128 seamless grayscale PNG masks + preview sheet). Uses Python `numpy`
  and `Pillow`.
- `tools/validate_vfx_assets.py` — offline validator for masks and Effect JSON
  profiles (GeckoLib models are validated by `tools/validate_vfx_models.py`).
- `tools/validate_vfx_models.py` — model/animation/texture validator created
  in the first model session and reused by later model sessions.
- `tools/out/vfx_mask_preview.png` — labeled 2x2 tiled preview grid of every
  mask (regenerated artifact; `out/` is git-ignored).
- `tools/out/models/` — reviewed Blockbench screenshots for Phase 3 models
  (regenerated artifacts).
- `src/main/resources/assets/voicesorcery/textures/spells/masks/` — generated
  Effect masks + shared shape masks.
- `src/main/resources/assets/voicesorcery/spell_vfx/effects/` — one JSON style
  profile per Effect (7 files).
- `src/main/resources/assets/voicesorcery/geo/spells/` — neutral-grayscale
  GeckoLib `.geo.json` models.
- `src/main/resources/assets/voicesorcery/animations/spells/` — GeckoLib
  `.animation.json` files.
- `src/main/resources/assets/voicesorcery/textures/spells/models/` — neutral
  grayscale model textures.
- `src/main/resources/assets/voicesorcery/shaders/core/` — `spell_energy`
  GLSL shader (`spell_energy.vsh`, `spell_energy.fsh`, plus a descriptor JSON
  only if required by the inspected 1.21.11 `RenderPipeline` API).

## Mask Contract

All masks are 128x128, 8-bit, single-channel grayscale PNGs (`L` mode, PNG
color type 0). No alpha channel. Values are sampled as linear data; black = 0
(transparent/absent), white = 1 (full). The shader/mask consumer multiplies
mask values and uses the result as coverage/opacity. Shape masks must have
zero-valued borders. Generated by a deterministic, seeded, offline script
(no network, no external art), using periodic/toroidal noise functions.

| File | Wrap / Tiling | Content |
|---|---|---|
| `ember_mask.png` | XY periodic, verified | Multi-octave curled fBm flame streaks, vertical flow |
| `gale_mask.png` | XY periodic, verified | Soft directional wind-shear streaks |
| `rime_mask.png` | XY periodic, verified | Sharp periodic Voronoi/Worley crystalline facets |
| `shock_mask.png` | XY periodic, verified | High-contrast ridged branching plasma noise |
| `rend_mask.png` | XY periodic, verified | Sharp diagonal razor-slash streaks |
| `quake_mask.png` | XY periodic, verified | Wide dark tectonic Voronoi fissure lines on bright stone veins |
| `vortex_mask.png` | XY periodic, verified | Radial logarithmic spiral turbulence centered at (64, 64), fading smoothly into periodic turbulence near borders so beams do not read as a repeating whirlpool grid |
| `ember_secondary.png` | XY periodic, verified | Fine ember sparks/cellular glow detail |
| `gale_secondary.png` | XY periodic, verified | Fine wind-ripple/flow detail |
| `rime_secondary.png` | XY periodic, verified | Fine micro-frost crystal detail |
| `shock_secondary.png` | XY periodic, verified | Fine filament/arc detail |
| `rend_secondary.png` | XY periodic, verified | Fine secondary slash/cut detail |
| `quake_secondary.png` | XY periodic, verified | Fine gravel/joint fracture detail |
| `vortex_secondary.png` | XY periodic, verified | Fine spiral filament detail |
| `beam_gradient.png` | Periodic in X, uniform/tileable in Y | Bright vertical core at center X fading smoothly to black at left/right edges; constant along Y so beam length can scroll |
| `ring_mask.png` | Clamped, zero border | Crisp concentric energy ring with soft outer falloff, centered |
| `slash_mask.png` | Clamped, zero border | Tapered crescent arc alpha mask, zero at all texture edges |

The preview sheet `tools/out/vfx_mask_preview.png` shows all 17 masks tiled
2x2 with labels so seams and contrast can be judged visually. Periodicity is
verified numerically in code (edge continuity / wrap comparison) for the 14
XY-periodic masks; `beam_gradient.png` is verified periodic in X; `ring_mask.png`
and `slash_mask.png` are verified to have zero borders.

Sampling contract: XY-periodic masks use repeat sampling on both axes;
`beam_gradient.png` repeats in X and V; `ring_mask.png` / `slash_mask.png`
use clamp-to-edge. Filtering is linear with mipmaps disabled or handled by the
pipeline so borders stay clean.

## Effect JSON Contract

One JSON file per Effect at
`src/main/resources/assets/voicesorcery/spell_vfx/effects/<id>.json` for the 7
Effects. `arcane` fallback is code-defined and is not a JSON file. JSON is the
single source of truth for Effect visuals; hardcoded Java visual profiles are
retired in cleanup.

```json
{
  "schema": 1,
  "id": "ember",
  "weight": 2,
  "colors": { "core": "#FFF0B8", "mid": "#FF6B2C", "edge": "#7A1A12" },
  "textures": {
    "primary_mask": "textures/spells/masks/ember_mask.png",
    "secondary_mask": "textures/spells/masks/ember_secondary.png"
  },
  "shader": {
    "scroll_u": 0.0,
    "scroll_v": 0.12,
    "secondary_scroll_u": 0.03,
    "secondary_scroll_v": -0.18,
    "fresnel_power": 2.0,
    "dissolve_sharpness": 4.0,
    "vertex_jitter": 0.02,
    "additive": true
  },
  "lighting": { "dynamic_light_level": 10 },
  "particles": {
    "ambient": "minecraft:flame",
    "impact": "minecraft:lava",
    "density_multiplier": 1.0
  },
  "impact_sound": "voicesorcery:ember_impact",
  "mutation_accents": { "cinder": "#FFB347", "flare": "#FFE066" }
}
```

Rules:

- `id`: matches filename and Effect word path (`ember`, `gale`, `rime`,
  `shock`, `rend`, `quake`, `vortex`).
- `weight`: integer visual-intensity baseline locked to the gameplay default
  weights: Ember 2, Gale 2, Rime 2, Shock 3, Rend 2, Quake 3, Vortex 3. This
  must match `WordRegistry` / `BalanceDefaults` defaults; gameplay cost and
  validation must continue to read `BalanceDefaults`, never JSON.
- `colors`: three `#RRGGBB` stops (`core`, `mid`, `edge`) with high-contrast
  luminance so each Effect is instantly recognizable; stops pairwise distinct.
  `core` is the brightest highlight, `edge` the darkest outer stop (for
  non-additive/darker-core Effects the renderer may invert ramp usage
  internally while keeping stops ordered bright-to-dark).
- `textures.primary_mask` / `textures.secondary_mask`: paths relative to
  `src/main/resources/assets/voicesorcery/`, must resolve to files under
  `textures/spells/masks/`. Primary = `<id>_mask.png`, secondary =
  `<id>_secondary.png`.
- `shader`: finite numbers; `scroll_u`/`scroll_v`/`secondary_scroll_u`/
  `secondary_scroll_v` in [-4, 4] (cycles per second), `fresnel_power` in
  [0.5, 8], `dissolve_sharpness` in [0.5, 16], `vertex_jitter` in [0, 0.25]
  blocks; `additive` boolean (`false` selects the non-additive translucent /
  darker-core treatment, appropriate for vortex and rend outer edges).
- `lighting.dynamic_light_level`: integer 0-15. For this overhaul it drives
  shader emissive intensity and packed block-light floor on spell meshes;
  world-space dynamic lighting (e.g. optional LambDynamicLights integration)
  is deferred/optional and never required.
- `particles.ambient` / `particles.impact`: vanilla (or modded) particle ids in
  `namespace:path` form (e.g. `minecraft:flame`); `density_multiplier` finite
  in [0.1, 3.0].
- `impact_sound` (optional): resource id of an existing sound event; preserves
  the current audio hook while audio work is deferred.
- `mutation_accents` (optional): map of mutation path -> `#RRGGBB`, preserving
  the legacy accent colors. Initial values:
  - ember: `cinder` `#FFB347`, `flare` `#FFE066`
  - gale: `gust` `#C8FFF0`, `updraft` `#E0FFF8`
  - rime: `deep_chill` `#B8E8FF`, `frostbite` `#DFF6FF`
  - shock: `shock_chain` `#FFF07A`, `overload` `#FFF7B0`
  - rend: `deep_cut` `#FF8A9A`, `sunder` `#FFC0C8`
  - quake: `aftershock` `#D9B878`, `concussion` `#F0CC90`
  - vortex: `collapse` `#C79AFF`, `crush` `#DBB8FF`

`tools/validate_vfx_assets.py` validates JSON syntax, schema fields, hex
colors, numeric bounds, id set, weights, referenced mask existence, particle
id format, and mutation accent hex values.

## GeckoLib Model Contract

Four hybrid forms use neutral-grayscale GeckoLib animated models authored in
Blockbench (via the live Blockbench MCP bridge) and exported with explicit
paths. They are tinted at runtime by a custom `GeoRenderLayer` using the
active Effect's color ramp; no color is ever baked into model textures.

| Form | Model | Geo file | Animation file | Texture |
|---|---|---|---|---|
| sigil | `sigil_rings` | `geo/spells/sigil_rings.geo.json` | `animations/spells/sigil_rings.animation.json` | `textures/spells/models/sigil_rings.png` |
| skyfall | `skyfall_meteor` | `geo/spells/skyfall_meteor.geo.json` | `animations/spells/skyfall_meteor.animation.json` | `textures/spells/models/skyfall_meteor.png` |
| ward | `ward_plate` | `geo/spells/ward_plate.geo.json` | `animations/spells/ward_plate.animation.json` | `textures/spells/models/ward_plate.png` |
| aura | `aura_shards` | `geo/spells/aura_shards.geo.json` | `animations/spells/aura_shards.animation.json` | `textures/spells/models/aura_shards.png` |

Shared rules:

- **Canonical frame**: authored centered on the origin, roughly 2.0 blocks
  across (canonical radius 1.0 block). `+Y` is up for resting forms (sigil,
  ward, aura); for downward-traveling directional forms (`skyfall_meteor`),
  **`-Y` is the direction of travel** (razor nose tip at `y = 0`).
  `ward_plate` faces **`+Z`** (front boss crystal outward, wings curving back
  toward `-Z`). The renderer places and rotates each model to the resolved
  trajectory/point (aligning `-Y` to velocity for `skyfall_meteor`) and
  applies the per-form scale rule from Resolved Envelope & Scaling.
- **Neutral grayscale textures**: 128x128 power-of-two PNG, every pixel
  `R == G == B` (saturation zero, no baked hue/color), alpha allowed only for
  cutouts/soft edges. White = brightest runes/core highlights, mid-grays =
  bevels and secondary plates, dark grays = edges. Runtime tint maps texture
  luminance through the active Effect's `core`/`mid`/`edge` ramp.
- **Animation contract**: every model defines exactly names `spawn`, `idle`,
  `trigger` (extra animations allowed only if documented). `idle` loops
  seamlessly; `spawn` and `trigger` play once and hold their final pose.
  GeckoLib 5.4.x export format (Bedrock geometry/animation via Blockbench).
- **Self-review**: take front, top, and isometric screenshots via MCP, inspect
  for clipping, bad pivots, and UV stretching, and fix before exporting.
  Reviewed screenshots are saved under `tools/out/models/`.

Per-model briefs (required top-level bones in backticks; additional child
bones allowed):

- **`sigil_rings` — sigil**: Three nested concentric 3D geometric rune rings
  (outer `ring_outer`, middle `ring_middle`, inner `ring_inner`) plus a
  hovering octahedral crystal core (`core`); sharp arcane silhouette using thin
  angled plates and floating rune segments, not chunky blocks. Animations:
  `spawn` 0.35s (rings snap open and scale in), `idle` 2.0s loop
  (counter-rotation on Y/X axes), `trigger` 0.4s (rapid flare and collapse).
- **`skyfall_meteor` — skyfall**: Faceted jagged lance/meteor core (`core`)
  with outer energy fins (`fins`); sharp downward-traveling silhouette, ~2.0
  blocks across at canonical size. Animations: `spawn` 0.30s (fins unfold,
  core ignites), `idle` 1.2s loop (spin/trail shimmer), `trigger` 0.35s
  (impact flare and shard burst pose).
- **`ward_plate` — ward**: Faceted octagonal/articulated floating energy
  shield (`plate`, `core`) with stepped crown/keel arches, curved side wings,
  and raised front boss crystal facing `+Z`, ~1.6–2.0 blocks across.
  Animations: `spawn` 0.30s (panels unfold and snap forward), `idle` 2.0s loop
  (gentle hover, breathing panels, spinning core), `trigger` 0.35s (impact
  recoil and flare).
- **`aura_shards` — aura**: Ring of four floating angular shards
  (`shard_1`, `shard_2`, `shard_3`, `shard_4`) orbiting a central volume at
  roughly 1.0-block orbit radius, sharp elongated shard silhouettes.
  Animations: `spawn` 0.40s (shards spiral in and scale up), `idle` 2.0s loop
  (seamless quarter-turn orbit exploiting 4-fold symmetry, with bobbing),
  `trigger` 0.35s (outward pulse flash).

`tools/validate_vfx_models.py` verifies file paths, JSON parse, required bone
names, required animation names/durations/loop flags, texture dimensions and
strict grayscale `R == G == B`.

## Runtime & Rendering Contract

New runtime pieces (Session 7+):

1. **`EffectVfxRegistry`**: client resource-reload listener loading all
   `spell_vfx/effects/*.json`; validates defensively, caches parsed profiles,
   resolves unknown ids to the built-in `arcane` fallback, and exposes
   mutation accents + optional impact sound ids.
2. **`SpellRenderPipelines` + `shaders/core/spell_energy.{vsh,fsh}`**:
   dual-scrolling grayscale mask sampling, 3-stop color ramp mapping, Fresnel
   rim glow, alpha dissolve uniform, emissive/block-light floor driven by
   `lighting.dynamic_light_level`, and an additive translucent fallback
   pipeline used when Iris shaders are active. Add a shader descriptor JSON
   only if required by the inspected 1.21.11 `RenderPipeline` API; register
   the custom pipeline in client init via `RenderPipelines`.
3. **`ActiveSpellVfxManager`**: client-side manager on Fabric 1.21.11
   `WorldRenderEvents`, with immutable `SpellRenderState` snapshots built
   during extraction and drawing in draw phases. Handles lifecycle cleanup on
   disconnect/world/dimension change/stop, distance and extent culling,
   caps on active visuals/one-shots, detail tiers (`FULL`/`REDUCED`/`OFF`), and
   particle budgets. Never mutates gameplay state.
4. **Server emission**: `FormVisualEvents` / `FormVisualS2C` carry resolved
   extent, `weight`, and `visualMagnitude` gained from
   `ResolvedCastPlan`/`ResolvedOperation` (including new emission builders for
   ward, aura, blink, flick, and resolved modifier decorators). All forms and
   legal modifiers emit from the resolved plan, not ad-hoc shape fallbacks.
5. **GeckoLib integration**: register GeckoLib-based form renderers/models for
   sigil, skyfall, ward, aura using `GeoObjectRenderer` (or the equivalent
   non-entity `GeoRenderState` renderer verified on the 1.21.11 classpath) —
   do NOT register dummy `EntityType` entities solely for VFX. A custom
   `GeoRenderLayer` applies Effect ramp tinting and `VfxDetail` reductions;
   models use the sublinear/capped per-form scaling from Resolved Envelope &
   Scaling; animations map `spawn` on start, `idle` loop while active, and
   `trigger` on pulse/impact.
6. **Debug command**: `/voicesorcery vfx <form> <effect> [modifier]
   [radius=<blocks>] [range=<blocks>] [weight=<n>]`, registered inside the
   existing `/voicesorcery` command tree and gated by gamemaster permission
   plus `serverConfig.debugCommandsEnabled` like other debug subcommands.
   Spawns the visual directly in front of the player using the resolved-plan
   emission path, ignoring mana/cooldowns and changing no gameplay state. Must
   cover all 9 forms, 7 effects, legal modifiers, and arbitrary extents
   (e.g. 2 vs 20 vs 64).
7. **Single dispatch during migration**: `ActiveSpellVfxManager` owns migrated
   forms while legacy `FormVisualManager`/`ParticleTrails` remain for
   not-yet-migrated forms/cues; never render the same event through both.
   Legacy paths are removed only after all forms and cues are migrated.

## Behaviour That Must Be Preserved From v0.2.2

- Resolved gameplay values/ceilings: visuals consume resolved plan data,
  including 20+ block radii and numeric detonate radii up to the 64-block
  technical ceiling; visuals never clamp gameplay values or affect outcomes.
- `DETONATE` form treatment and distinct detonate impact events, including
  the explicit 6-block size-0 Detonate burst.
- Resolved magnitude-driven visual sampling: full-radius burst particles span
  the resolved extent (e.g. 20-block burst reaches across the area under
  `FULL` and `REDUCED`), never produce particles under `OFF`, and stay within
  per-tick particle budgets.
- Client quality tiers `FULL`/`REDUCED`/`OFF` and the camera-shake preference:
  the new renderer honours both; `OFF`/`REDUCED` never alter gameplay.
- Hide/cleanup safety on disconnect, world/dimension change, and client stop;
  bounded active visuals/one-shots with recent/nearest eviction.
- Distance/existence checks and lazy packet building so empty servers allocate
  nothing.

## Legacy Migration & Cleanup

The following legacy pieces are retired once the new renderer covers them
(cleaned up in the final session after parity across all forms):

- `scripts/generate-vfx-assets.py` and `textures/vfx/*` (5 legacy sprites).
- `client/render/vfx/FormVisualRenderer`, `FormVisualManager`,
  `FormVisualClient`, `VfxTextures`, `VisualForm`.
- `EffectVisualProfile` / `EffectVisualProfiles` and their hardcoded palettes,
  motifs, streak styles, mutation accents, and impact-sound map (migrated to
  JSON or the small audio hook layer).
- `client/render/ParticleTrails` visual cue switch tables and
  `ProjectileRenderer` trail override; keep/deprecate audio playback only per
  Audio Scope.
- Legacy tests replaced/retargeted: `VfxResourceTest`,
  `EffectVisualProfileTest`, `FormVisualManagerTest`; update
  `FormVisualEmissionTest`, `FormVisualPayloadTest`, `MagnitudeVfxTest` for
  the new fields/emission coverage rather than deleting them.
- `VoiceSorceryClient` registrations for removed renderers/events
  (`EntityRendererRegistry` flick trail, old `WorldRenderEvents` handler).

## Audio Scope

Audio implementation is deferred to a future dedicated pass. For this
overhaul, preserve current audible behaviour: keep `ModSounds`,
`sounds.json`, and the existing sound files; keep playing impact/cast/ward/
blink sounds where they play today (through `impact_sound` JSON fields,
`SpellFeedback` audio, or a small audio-only mapping). Do not author new sound
assets or a new audio engine now.

## Validation & Acceptance

- `tools/generate_vfx_masks.py` regenerates all 17 masks deterministically
  (same bytes on rerun) and passes its own periodicity/border/format checks;
  preview grid generated at `tools/out/vfx_mask_preview.png`.
- `tools/validate_vfx_assets.py` passes: all 7 effect JSONs valid, weights
  correct, hex colors valid, mask files exist, particle ids valid.
- `tools/validate_vfx_models.py` passes for all four models.
- `./gradlew test` and `./gradlew build` pass after runtime sessions; tests
  cover JSON registry fallback, payload fields/clamps, extent/weight/magnitude
  scaling, full-area particles and detail budgets, debug command gating,
  emission for all forms, and cleanup lifecycle.
- Visual QA (user-run client): Phase gate screenshots for masks/models;
  `/voicesorcery vfx beam rime chain` and `beam ember` in game; all forms x
  all effects; legal modifiers; multiple extents including 20+; toggling
  detail `FULL`/`REDUCED`/`OFF`; Iris fallback check.

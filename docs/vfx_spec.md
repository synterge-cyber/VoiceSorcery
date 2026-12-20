# VoiceSorcery VFX Specification

## Target Platform & Libraries
- Mod ID: `voicesorcery`
- Minecraft: `1.21.11` (Fabric, Official Mojang mappings)
- Core Procedural Rendering: Vanilla 1.21.11 `RenderPipeline` (`RenderPipelines.register(...)`) + Fabric `WorldRenderEvents` using split extraction (`SpellRenderState`) and drawing phases.
- Solid 3D Animated Models: GeckoLib 5.4 (`geckolib-fabric-1.21.11-5.4`) using `GeoRenderState` and custom `GeoRenderLayer` tinting.
- Shader Compatibility: Include an additive translucent fallback path when Iris shaders are active.

## Modular VFX Contract (Form + Effect + Modifier)
- **Form** controls 3D geometry & trajectory.
- **Effect** controls color ramp, seamless grayscale mask textures, shader motion, dynamic light, and particles.
- **Modifier** mutates geometry topology or spawns secondary decorators using the active Effect's material.
- **Weight Scaling**: `scale = 0.75f + 0.12f * totalSpellWeight`.

## Directory Layout
- `tools/generate_vfx_masks.py` — Deterministic procedural texture generator (128x128 seamless grayscale PNGs)
- `src/main/resources/assets/voicesorcery/textures/spells/masks/` — Generated seamless Effect masks + shared gradients
- `src/main/resources/assets/voicesorcery/spell_vfx/effects/` — One JSON style profile per Effect
- `src/main/resources/assets/voicesorcery/geo/spells/` — Neutral-grayscale GeckoLib `.geo.json` models
- `src/main/resources/assets/voicesorcery/animations/spells/` — GeckoLib `.animation.json` files
- `src/main/resources/assets/voicesorcery/shaders/core/` — `spell_energy` GLSL shader

## Asset Split
- Procedural Forms: `flick`, `blink`, `beam`, `cone`, `zone`
- Hybrid / GeckoLib Forms: `ward` (hex plate/dome), `aura` (orbiting shards), `sigil` (multi-ring glyph), `skyfall` (meteor/lance)
- Effects: `ember`, `gale`, `rime`, `shock`, `rend`, `quake`, `vortex`
- Modifiers: `split`, `chain`, `pierce`, `detonate`

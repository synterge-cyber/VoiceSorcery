# VoiceSorcery

Fabric mod for Minecraft 1.21.11 (Java 21) — v0.1.4. Cast pages by keyboard or by spoken name, forge at the Arcane Table, research new Words, complete trials, choose a Rank 1 mutation, and upgrade from the Apprentice's Wand to the Adept's Wand. See [`docs/voice-engine.md`](docs/voice-engine.md) for the current host-side voice architecture and [`docs/server-setup.md`](docs/server-setup.md) for dedicated-server setup and config.

## What is in v0.1.4

- **Progression loop:** First Attunement at the Arcane Table, material research for eleven recipes (Rime / Split / Blink / Shock / Rend / Beam / Cone / Quake / Chain / Pierce / Detonate), forging and naming pages, Codex re-inscription, ordered attunement caps, three deterministic trials per page, one Rank 1 mutation, and the Adept upgrade — all usable with game UI, no commands required.
- **Fifteen Words:** Flick, Ward, Blink, Beam, Cone (5 Forms), Ember, Gale, Rime, Shock, Rend, Quake (6 Effects), Chain, Pierce, Detonate, Split (4 Modifiers), plus the free built-in Flick cantrip. Server-authoritative costs, cooldowns, damage delay, caps, PvP scaling (50% default), and friendly-fire rules.
- **v0.1.4 delivery and modifiers:** **Beam** is an instant, bounded hitscan line from the caster's eye (loaded-chunk-safe, block LOS, candidate/target caps, deterministic ray order); **Cone** is a short, wide directional blast with a half-angle dial and LOS/range/target caps. Both work with every non-cantrip Effect. **Quake** is armor-respecting physical area damage with light knockback and stagger (`voicesorcery:quake`); Gale/Gust remain the dedicated knockback tools. Its mutations are **Aftershock** (bounded implosion pull toward the impact point, then a delayed second pulse at 60% potency, capped pending queue and lifecycle cleanup) and **Concussion** (longer stagger plus Weakness that never shortens or weakens stronger existing control). General Modifiers: **Chain** (deterministic LOS hops with per-hop falloff, excludes same-delivery targets, conflicts with Split and with the Shock `shock_chain` mutation), **Pierce** (Flick/Beam pass-through with falloff, capped targets), and **Detonate** (impact area burst on Flick/Beam/Ward/Blink, additive with Flare radius, capped by `maxAreaRadius`). **Split** now reads per-Form compatibility metadata and remains Flick-only while preserving v0.1.3 behavior. Per-Form metadata and explicit caps/conflict rules bound every combination (max two modifiers per blueprint); preview metrics show maximum targets, area footprint, and nominal total damage.
- **v0.1.3 damage diversity (preserved):** Ember is no longer the only practical damage answer. Rime deals dedicated cold damage and keeps Slow/Freeze as its identity; Deep Chill extends both control effects (`+2 s` Slow, `+1.5 s` Freeze); Frostbite adds `+3` cold damage only when the target was already slowed or frozen before the hit. Shock is an instant, non-fire lightning burst with higher Weight/cost/cooldown than basic Ember, no lingering damage, **Chain** (deterministic, capped, falloff jumps from primary hits only) and **Overload** (`1.6×` primary hit, no chain). Rend deals physical impact damage plus bounded stacking **bleed** (bypasses armor, expires/cleans up server-side) with **Deep Cut** (stronger/longer bleed) and **Sunder** (`25%` transient armor break). Dedicated `voicesorcery:rime`, `:shock`, `:rend`, and `:impact` damage types/tags drive armor, fire-immunity, and Resistance behavior; immune/resisted hits show clear caster and nearby feedback. Research unlocks Shock (Gale parent, lightning rod + amethyst shards) and Rend (Flick parent, iron ingot + flint) beside the original three recipes; v0.1.4 adds Beam, Cone, Quake, Chain, Pierce, and Detonate recipes for eleven total.
- **Bounded combat statuses:** Rend bleed and Sunder live only in a capped server-memory status service (`maxBleedStacksPerTarget` 5, `maxActiveStatuses` 256), resolve loaded entities only (never chunk-load or scan blocks), and clean up on death, logout, unload, caster loss, server stop, and reset. Sunder uses a fixed-id transient armor modifier that is never persisted and is restored on every cleanup path.
- **Spell power (flat damage, control progression):** every cast resolves a deterministic `SpellPower` from the cast-time wand tier (default direct damage `1.00×` for both Apprentice and Adept; control `1.00` Apprentice / `1.50` Adept) and focus points (size dial levels, a Rank 1 mutation, and Split; capped at 4; range levels and Form/Effect words do not add focus). Default focus scales control only (`+0.10` per point, damage bonus `0.0`), so Ember direct damage is `5.0`, Shock `10.0`, Rend `5.0`, and Rime `4.0` regardless of tier/focus; base Flick + Ember (`5` direct + `4` burn over time) is tuned roughly level with base Flick + Rend (`5` direct + bleed) at the basic zombie kill pace; Gale knockback, Ward absorption/duration, Rime control, and Ember burn duration scale from control. Split children receive `0.6×` once; Ember extends/caps stacked burn at `emberMaxFireTicks` (default `240`); and the Arcane Table Forge preview shows the held tier, damage/control multipliers, focus points, and updated Shock/Rend/Rime summaries. Servers can opt back into damage scaling through `balance.wandPower` and `balance.focusDamageBonusPerPoint`. Forge/Grimoire/Research remain responsive and scrollable with the expanded 15-Word / 11-recipe catalogue.
- **Voice and keyboard casting:** both use the same "hold a wand + hold right-click" gesture and the same Aether costs. Voice casts use the configured voice channel/cooldown bonuses, and measured recognition latency further shortens only the voice channel (down to a floor). Keyboard channel time is never adjusted.
  - Voice mode (default when a microphone works and the host voice service is ready): the client captures the utterance after right-click is held and sends it to the Minecraft server once 240 ms of trailing silence is detected (up to a 3.5 s window). The server calls a local whisper.cpp-compatible service, compares the transcript **exactly** with the active pages' spoken names, and returns one page or no match. Silence, wrong or unattuned phrases send no cast.
  - Keyboard mode: radial wheel, page cycling, and hold-to-channel.
  - Microphone failure falls back safely to keyboard mode; audio never crashes the game.
- **Persistence:** `PlayerProgress` (known Words, Codex, pages, trials, mutations, attunement, Aether, cooldowns, First Attunement) is a versioned Fabric player attachment that survives relog and server restart.
- **Dedicated-server ready:** client voice/UI/render classes live in the split client source set and are never loaded on the server. No SVC, LLM, Cloth Config, Mod Menu, or extra runtime library is required.
- **Onboarding and polish:** the Arcane Table has a **Guide** tab with a four-step checklist (First Attunement, first forge, setting a spoken name, casting by voice or switching to keyboard mode). Custom pixel-art item/block/projectile/HUD-sigil textures and custom spell feedback sounds/particles replaced the Phase 3 placeholders.

## Requirements

- **Minecraft:** 1.21.11
- **Mod loader:** Fabric Loader `0.20.1` or newer
- **Required mod:** Fabric API `0.141.7+1.21.11` (or the current 1.21.11 release)
- **Java:** Java 21 runtime (the Gradle build itself needs JDK 25 — see below)
- **Not required:** Simple Voice Chat, Cloth Config, Mod Menu, or extra config libraries. Clients need no speech model or native library. Voice casting is optional and requires the server host to run a local whisper.cpp-compatible endpoint (default `http://127.0.0.1:9934`); without it the mod remains fully usable in keyboard mode.

## How to run (development)

The mod compiles for Java 21, but Fabric Loom 1.19 requires the Gradle JVM to be JDK 25 (matching the official Fabric 1.21.11 template CI). Point `JAVA_HOME` at a JDK 25 install, then from the repository root:

```bash
export JAVA_HOME=/path/to/jdk-25

# Build and run unit tests (produces build/libs/voicesorcery-0.1.4.jar)
./gradlew build test

# Launch the development client
./gradlew runClient

# Launch the development dedicated server (accept the Minecraft EULA in run/eula.txt on first launch)
./gradlew runServer
```

The dev server run also loads Spark (`/spark profiler`) for profiling; Spark is not part of the mod jar and is not loaded by the client run.

### Dedicated server setup

For friends' dedicated server install steps, config defaults, PvP settings, and permissions, see [`docs/server-setup.md`](docs/server-setup.md). In short: install Fabric Loader `0.20.1` for 1.21.11, accept the EULA, put Fabric API and `voicesorcery-0.1.4.jar` in `mods/`, and start the server. Every client also needs Fabric API and the same mod jar (clients and servers must run matching VoiceSorcery versions; v0.1.4 keeps the config, blueprint, and progress schemas at version `1` and only appends three Forge preview fields, so old pages and saves remain valid, but all sides should still match releases). For voice casting, run the host speech service separately on the server machine; see [`docs/voice-engine.md`](docs/voice-engine.md) for its API, launch command, and latency behavior.

The server config is generated at `config/voicesorcery/server.json` and is reloadable in game with `/voicesorcery reload` (operator). Release defaults:
- PvP enabled, damage scale `0.5`, control scale `0.5`, friendly fire `false` (respects scoreboard teams)
- Cost/timing: Aether cost `5 × Weight` (cantrip `0`), regeneration `4/s` after a `40`-tick (`2 s`) no-cast delay; channel `10 + 3 × Weight` ticks, cooldown form base (`Flick 20`, `Ward 60`, `Blink 50`, `Beam 30`, `Cone 35`) `+ 5 × Weight` ticks
- Power scaling: default direct damage `1.00×` for both Apprentice and Adept, focus damage bonus `0.0` per point; control `1.00` Apprentice / `1.50` Adept with `+0.10` control per focus point (all configurable under `balance.wandPower`, `balance.aetherPerWeight`, `balance.channel*`, `balance.cooldownTicksPerWeight`, and `balance.focus*BonusPerPoint`)
- Effect defaults: Ember fire damage `5.0`, fire ticks `80`, stacked-burn cap `emberMaxFireTicks` `240`; Gale horizontal/upward `2.0` / `0.35`; Rime cold damage `4.0` (2 hearts), slow `80` ticks, freeze `60` ticks, Deep Chill `+40` slow / `+30` freeze ticks, Frostbite `+3.0` cold damage only to already slowed or frozen targets; Shock instant damage `10.0`, Overload `1.6×` primary, Chain range `6.0`, `2` jumps (`0..4`), falloff `0.65`; Rend impact `5.0`, bleed `0.75` per stack per `20` ticks, duration `100` (`200` cap), Deep Cut `1.5×` and `+20` ticks, Sunder `25%` armor break for `120` ticks; Ward absorption `4` HP, duration `100` ticks
- v0.1.4 Form/Effect/Modifier defaults: `beamRanges` `{12, 16, 20}`, `beamHitRadius` `0.35`; `coneRanges` `{4, 6, 8}`, `coneHalfAnglesDegrees` `{30, 40, 50}`, Flare Cone bonus `10°`; Quake damage `6.0`, base radius `2.0` (`effectAreaFactors.quake = 2`), knockback `1.25` horizontal / `0.15` upward (Gale stays `2.0` / `0.35`, Gust `2.7` horizontal), stagger `30` ticks (amplifier `0`), Aftershock delay `20` ticks, potency `0.6`, pull strength `1.0`, pull ticks `4`, Concussion `+20` stagger ticks and `60` Weakness ticks, `maxAreaRadius` `8.0`; Chain range `6.0`, `2` jumps (`0..4`), falloff `0.65`; Pierce falloff `0.7`; Detonate bonus radius `1.0`
- Hard caps: 8 live projectiles per caster, 2 split children per projectile, 16 candidate entities per hit check, 5 bleed stacks per target (hard max `8`), 256 active statuses (hard max `512`), 2 modifiers per blueprint (hard max `2`), 6 Cone targets (hard max `16`), 3 Pierce targets (hard max `5`), 8 Detonate/Quake-pulse targets (hard max `16`), 128 pending Aftershock pulses (hard max `256`), `maxAreaRadius` hard cap `16.0`
- `debugCommandsEnabled: false` — the operator `/voicesorcery debug` subtree is opt-in; set it to `true` and `/voicesorcery reload`/restart only for admin debugging or selftests

**Upgrading from v0.1.3 or an older playtest config:** all v0.1.4 fields are additive (the new caps above plus `spells.beamRanges`, `beamHitRadius`, `coneRanges`, `coneHalfAnglesDegrees`, `flareConeHalfAngleBonusDegrees`, all `quake*` fields, `maxAreaRadius`, `chainRange`, `chainMaxJumps`, `chainFalloff`, `pierceFalloff`, `detonateBonusRadius`, and the Beam/Cone/Quake/Chain/Pierce/Detonate word, form-cooldown, mutation, and area-factor defaults). Existing custom values in `server.json` are intentionally preserved, including old balance overrides; old v0.1.3 blueprints, signatures, pages, and casts are unchanged, and the forbidden `shock_chain` mutation + `chain` modifier combination reports `MODIFIER_CONFLICT`. New array fields reset to defaults with a warning only when missing/wrong-length/null; obsolete pre-release `quakeFaultLine*` entries are ignored. Earlier v0.1.3 additions (`spells.shockDamage`, `overloadDamageMultiplier`, `shockChainRange`, `shockChainMaxJumps`, `shockChainFalloff`, all `rend*`/`deepCut*`/`sunder*` fields, `spells.deepChillBonusFreezeTicks`, `caps.maxBleedStacksPerTarget`, `caps.maxActiveStatuses`, and the Shock/Rend word/mutation/area defaults) remain additive too. Note Rime's reworked semantics: `rimeDamage` is now cold damage and `frostbiteBonusDamage` keeps its field/numeric override but applies only when the target was already slowed or frozen before the hit. Old low playtest overrides such as Ember `emberDamage: 4.0`, Rime `rimeDamage: 1.0`/`2.0`, or Gale `galeHorizontal: 0.8` will keep spells weaker than defaults, while old generous balance overrides (`aetherPerWeight: 2`, `aetherRegenPerSecond: 6.0`, `aetherRegenDelayTicks: 20`, `channelTicksPerWeight: 2`, `cooldownTicksPerWeight: 4`, `wandPower.*.damageMultiplier: 2.0`, or `focusDamageBonusPerPoint: 0.35`) will keep spells and Aether too generous. Back up `config/voicesorcery/server.json`, delete it, and restart to receive current defaults; existing player saves, blueprints, signatures, and forged Rime pages need no schema migration. No status or pending pulse state is saved to the world; Sunder's armor modifier and Quake Aftershock pulses are server-memory only and cleanup removes them on death/logout/unload/server stop/reset.

## Playing

Right-click an **Arcane Table** while carrying an Apprentice's Wand to bind the table, complete First Attunement (consumes nothing, learns Flick/Ward/Ember/Gale, grants the Flick cantrip), and open the Arcane Table screen. The **Guide** tab walks through First Attunement, forging your first page, recording a spoken name, and casting by voice or switching to keyboard mode.

### Controls and casting

- **Single cast gesture:** hold a wand and hold right-click. Releasing right-click before the channel completes cancels for free (no Aether, no cooldown).
- **Voice casting (host-backed):** while right-click is held, the client listens for up to 3.5 seconds and ends the attempt when speech stops. It sends the captured PCM to the Minecraft server; the server asks its local speech endpoint and only returns a match when the transcript exactly equals an active spoken name. The client then sends `CastBegin`. The server measures how long recognition took and subtracts that delay from the voice channel time (down to a configurable minimum); keyboard casts are never adjusted. The server remains authoritative for costs, cooldowns, validation, and effects.
- **Keyboard mode (Voice Casting OFF):** the selected page channels while right-click is held. Default keybinds (rebindable in Minecraft's Controls screen): `R` hold for the radial wheel (point and release to select, Esc cancels), `C` cycle selected page, `V` toggle voice/keyboard mode, `K` open Voice & Casting Settings. The built-in Flick cantrip is always in the wheel once attuned.
- **Spoken names:** every page has a free-text display name plus an optional **spoken name**, edited after forging, from the Grimoire, or from Voice Settings (`K`) for the cantrip. A spoken name is one to three ordinary English dictionary words (plus the game's own vocabulary), validated by the server, normalized to lowercase, and unique among that player's pages. There is no sample recording and no client-side training. A page without a spoken name remains usable by keyboard.
- **Host recognition and privacy:** the Minecraft server forwards each bounded utterance to its configured local endpoint (`voice.recognition.endpoint`, default `http://127.0.0.1:9934`), using whisper.cpp's `/health` and multipart `/inference` API with that player's active spoken names as the prompt. The server matches the returned text exactly (case/punctuation normalized); no fuzzy threshold exists. Audio is not stored or logged, and the speech endpoint should stay bound to loopback so the Minecraft server is its only caller. Voice Settings shows whether the host service is ready.
- **Local client preferences:** `config/voicesorcery/client.json` stores mode, selected keyboard page, and selected microphone device. Spoken names and progression live in server-side player data.
- **Microphone selection and safety:** Voice Settings (`K`) lists available Java Sound capture devices on the **Input device** line; use `<` / `>` to cycle from Automatic to a specific microphone, then press **Test microphone**. Selecting a device restarts an active capture stream, and the choice is saved locally. Missing device, permission denial, engine failure, or an unplugged microphone falls back to keyboard mode with a clear message; audio never crashes the game. The HUD always shows the active mode, selected keyboard page, Aether/cooldown state, listening prompt, channel bar with a sliding damage-delay marker, and resolved-cast feedback.

### Spell feedback and assets

- **Assets:** custom item textures for the Apprentice's Wand, Adept's Wand and Flick projectile; custom top/side/bottom textures for the Arcane Table; a custom HUD wand sigil texture.
- **Cues:** Flick projectiles render with a trail; server-broadcast cosmetic feedback creates effect-specific particle bursts and custom sounds for Flick launch/impact (cantrip or Ember/Gale/Rime/Shock/Rend/Quake impact), Shock Chain jumps, Ward shimmer and melee block, Blink arrival, Beam/Cone casts, Quake pulses, and general Chain/Detonate modifier cues. Immune and armored/Resistance hits show an action-bar message to the caster (`Immune!` / `Resisted`) plus bounded nearby particle/sound cues; bleed pulses do not spam feedback. Feedback is visual/audio only and never carries gameplay authority. All cues are bounded in count and local (64-block range).
- **HUD:** authoritative channel progress from server syncs; damage delay visibly slides the marker back with a "focus disrupted" message and sound cue while the channel continues.

## Config and debug commands

The server config lives at `config/voicesorcery/server.json` (generated with defaults on first start, deep-merged when fields are missing, and clamped/validated). `/voicesorcery reload` re-reads it (operator). See [`docs/server-setup.md`](docs/server-setup.md) for the full default values and PvP notes.

Operator debug and selftest commands live under `/voicesorcery debug` (permission level 2, gamemaster). The mutating/inspection debug subcommands are gated by `debugCommandsEnabled` (default `false`). The automated selftest/stress scripts temporarily enable RCON and the debug config flag for their run and restore both files afterwards.

### Unit and dedicated-server selftests

With `run/eula.txt` accepted and `JAVA_HOME` pointing at JDK 25:

```bash
./gradlew build test                       # 220 JUnit tests; produces build/libs/voicesorcery-0.1.4.jar
python3 scripts/phase3-selftest.py         # 35-check cast-engine selftest (includes Shock/Rend)
python3 scripts/phase4-selftest.py         # 88-check progression/persistence selftest (11 research recipes / 15 Words)
python3 scripts/phase5-selftest.py         # 51-check Arcane Table request-handler selftest
python3 scripts/phase6-selftest.py         # 62-check casting input/server matrix selftest (includes Shock/Rend)
python3 scripts/phase8-selftest.py         # 35-check damage-diversity / status lifecycle selftest
python3 scripts/phase9-selftest.py         # 54-check v0.1.4 Beam/Cone/Quake/modifier/preview selftest
python3 scripts/phase7-stress.py           # 13-check 30s/8-caster stress test with Quake/pulses/status checks
python3 scripts/phase7-stress.py 900 8 --spark   # full 15-minute 8-caster soak with Spark capture
```

Each Python script starts the dev dedicated server, runs its operator command over RCON, asserts the PASS marker and that no client entrypoint loaded, stops the server, and restores the modified dev files.

Reports and checklists:
- [`docs/voice-engine.md`](docs/voice-engine.md) — host-side voice recognition flow, configuration, speech-service launch, latency budget, and spoken-name rules.
- [`docs/test-report.md`](docs/test-report.md) — historical v0.1.0 Phase 7 results and manual checklist; voice-profile items there are superseded by the host-side engine.
- [`docs/server-setup.md`](docs/server-setup.md) — dedicated server/client setup, config defaults, permissions, host voice troubleshooting.
- [`docs/playtest-notes.md`](docs/playtest-notes.md) — playtest questions, the v0.1.4 manual delivery/modifier checklist, the v0.1.3 damage-diversity checklist, and historical voice-engine notes; voice-profile sections are superseded by [`docs/voice-engine.md`](docs/voice-engine.md).

## License

Template files are available under the CC0 license; see `LICENSE`.

# VoiceSorcery — Dedicated Server Setup (v0.2.1)

This guide is for running VoiceSorcery on a small dedicated Fabric server with friends. No Simple Voice Chat, Cloth Config, Mod Menu, or extra config library is required on either side. Host-local voice recognition (port 9934) and experimental spell-architect LLM authoring (port 9935) are optional services on the server host; without either service the mod still works (keyboard/manual authoring).

## 1. Requirements

| Component | Version / notes |
|---|---|
| Minecraft | 1.21.11 |
| Fabric Loader | `0.20.1` (server and every client) |
| Java | Java 21 runtime for the server and clients |
| Fabric API | `0.141.7+1.21.11` (or the current 1.21.11 release) |
| VoiceSorcery | `build/libs/voicesorcery-0.2.1.jar` from this repository |

Build the release jar from the repository root with a JDK 25 Gradle JVM (only needed to build; the game runs on Java 21):

```bash
export JAVA_HOME=/path/to/jdk-25
./gradlew build test
ls build/libs/voicesorcery-0.2.1.jar
```

## 2. Server install

1. Install Fabric Loader `0.20.1` for Minecraft `1.21.11` into an empty server directory (the official Fabric server launcher is the easiest route).
2. Accept the Minecraft EULA in `eula.txt` (`eula=true`).
3. Create a `mods/` directory and place these jars inside:
   - `fabric-api-0.141.7+1.21.11.jar` (or matching 1.21.11 Fabric API release)
   - `voicesorcery-0.2.1.jar`
4. Start the server with Java 21, for example:
   ```bash
   java -Xmx4G -jar fabric-server-launch.jar nogui
   ```
5. On first start the server creates `config/voicesorcery/server.json` with the v0.1 defaults. Check `logs/latest.log` for `VoiceSorcery common initializing` and `Loaded ... recipes` without parse errors.

VoiceSorcery is server-authoritative for progression, costs, cooldowns, damage, PvP scaling, spell state, and spoken names. All player data is saved in the world's player data through Fabric's attachment API; normal world backups cover it. Microphone preferences remain client-local. Voice recognition is optional: the server forwards each captured utterance to its configured local speech endpoint, and clients never receive the endpoint address.

## 3. Client install

Every player needs the same Minecraft 1.21.11 + Fabric Loader `0.20.1` setup, with these jars in their client `mods/` folder:

- `fabric-api-0.141.7+1.21.11.jar`
- `voicesorcery-0.2.1.jar`

v0.2.1 keeps all v0.2.0 graph-page/Advanced Forge/Shout payload fields and appends structured table/filter sync tags (`formTags`/`effectTags`), Advanced Forge requirement fields (`heldTier`/`missingWords`), cosmetic `FormVisualS2C` events, and `SpellArchitect*` authoring payloads (plus the earlier v0.1.2/v0.1.4/v0.1.5 fields); clients and servers must run the same VoiceSorcery release. Blueprint, progress, and config schemas remain version `1`, existing schema-1 pages/saves/signatures remain valid, and old v0.1.5 debug graph pages remain decodable (but are re-inscribed as rules v1 before player casting). Before downgrading, delete or re-import v0.2.0+ graph pages and remove/convert Master's Wand items back to Adept; see the rollback notes below.

No extra speech libraries, models, or native files are needed on clients. Each client keeps only local preferences (mode, selected page, microphone backend/device id, `hudMode`, `vfxDetail`) in `config/voicesorcery/client.json` — there is **no client-side LLM endpoint, API key, or model configuration**. Players can use keyboard mode whenever the host speech service is unavailable or no microphone works. Spoken names are assigned in game with one to three real English words; no recording step is required. Microphone capture prefers Minecraft-bundled OpenAL with Java Sound fallback and migrates legacy Java Sound device names safely.

## 4. Default server config

`config/voicesorcery/server.json` is generated with schema version `1`. Edit the file, then run `/voicesorcery reload` in game as an operator (or restart the server) to apply changes. Out-of-range values are clamped with a warning in the log.

### PvP and friendly fire

```json
"pvp": {
  "enabled": true,
  "damageScale": 0.5,
  "controlScale": 0.5,
  "friendlyFire": false
}
```

- `enabled`: set to `false` to prevent offensive spell effects against other players (PvE / mobs remain unaffected).
- `damageScale` / `controlScale`: default `0.5` = 50% offensive damage and control duration against players. Mobs always take full effect values.
- `friendlyFire`: default `false`; players on the same scoreboard team cannot damage or control each other with offensive spells. Set to `true` only if you want same-team PvP.

### Hard caps (config may tighten, never raise)

```json
"caps": {
  "maxProjectilesPerCaster": 8,
  "maxSplitChildrenPerProjectile": 2,
  "maxCandidateEntitiesPerHit": 16,
  "maxBleedStacksPerTarget": 5,
  "maxActiveStatuses": 256,
  "maxModifiersPerBlueprint": 2,
  "maxConeTargets": 6,
  "maxPierceTargets": 3,
  "maxDetonateTargets": 8,
  "maxPendingAftershocks": 128
}
```

One active cast per player is enforced unconditionally. Split only applies to projectile-producing Forms (Flick in v0.1.4 per `FormWord` metadata), spawns at most two child projectiles that never re-split, and every impact/area check evaluates at most the candidate cap. Caps clamp to `maxBleedStacksPerTarget` `1..8`, `maxActiveStatuses` `1..512`, `maxModifiersPerBlueprint` `0..2` (hard `2`), `maxConeTargets` `1..16` (hard `16`), `maxPierceTargets` `1..5` (hard `5`), `maxDetonateTargets` `1..16` (hard `16`), and `maxPendingAftershocks` `0..256` (hard `256`).

### v0.1.4 modifier compatibility, conflicts, and limits

Per-Form metadata is the single source of truth (`FormWord.compatibleModifiers`):

| Form | Compatible Modifiers |
|---|---|
| Flick | Split, Pierce, Chain, Detonate |
| Ward | Chain, Detonate |
| Blink | Chain, Detonate |
| Beam | Pierce, Chain, Detonate |
| Cone | Chain |

- At most two modifiers per blueprint (`MODIFIER_LIMIT_EXCEEDED` above the cap). Incompatible attachments report `INCOMPATIBLE_MODIFIER`; overlapping/duplicate modifier sources report `MODIFIER_CONFLICT` with both parts named.
- `Split` conflicts with `Pierce`, `Chain`, and `Detonate` (Split child behavior stays bounded and identical to v0.1.3).
- The Shock mutation `shock_chain` conflicts with the general `chain` Modifier because both run a chain; `shock_chain` keeps its old id/config/behavior and offer pair with Overload. Shock with no chain mutation or with Overload may take the `chain` Modifier.
- Flare + Detonate is allowed on Ember: their radius bonuses are additive and clamped by `spells.maxAreaRadius`.
- Chain hops are deterministic (distance then UUID), require line of sight, exclude every target already reserved/applied in the same delivery, use `chainRange`/`chainMaxJumps`/`chainFalloff`, and never recurse beyond the hop cap. Pierce is Flick/Beam only with `pierceFalloff` and capped total targets (index 0 primary, later targets non-primary). Detonate adds `detonateBonusRadius` to Flick/Beam/Ward/Blink area bursts and to Quake's single pulse (never a second burst); Cone is incompatible. Shared `CastHits` reservations prevent double hits across combinations.
- Every cast delivers at most one `primary=true` application (Flick direct hit, Ward attacker, Beam first target, Cone nearest, each Split child direct hit). Shock Overload boosts only the primary target; Shock's mutation chain triggers only from it.

### Quake pulses and Aftershock lifecycle

Quake's area impact is a server-memory sphere pulse at the Form's impact center. All Forms run their normal primary delivery and then one bounded Quake pulse; the pulse replaces generic area/arrival bursts for Quake pages and excludes targets already hit by the initial delivery. Target count is capped by `maxDetonateTargets`, LOS is checked from the pulse center, and only loaded chunks/entities are queried (`level.hasChunkAt`, `level.getEntities`; never chunk loading or block scans). Quake knockback is intentionally light (`1.25` horizontal / `0.15` upward defaults) so Gale/Gust remain the stronger knockback options; Quake's identity is physical area damage, stagger, and its pulse.

Aftershock schedules exactly one bounded two-stage sequence through `PendingPulseService`, capped by `maxPendingAftershocks` (new schedules beyond the cap are dropped with a debug log):
1. At `now + quakeAftershockDelayTicks`, an implosion pull draws eligible loaded targets within the pulse radius + `2.0` margin toward the pulse center using `quakeAftershockPullStrength` scaled by control/potency, with LOS/eligibility/candidate/target caps and deterministic distance+UUID order.
2. `quakeAftershockPullTicks` later (default `4`), the delayed second pulse resolves at `quakeAftershockPotency` (`0.6` default). It intentionally may hit the same targets again, still respects LOS/eligibility/candidate/target caps, and never triggers Chain/Detonate/another Aftershock recursively. Pending pulses are held in memory only and are cleared on server stop/reset, owner death, owner logout, or owner entity unload; no world or player data schema changes.

Concussion changes the Quake outcome instead of the geometry: it adds `quakeConcussionBonusStaggerTicks` (`20` default) to stagger (scaled by control, clamped to the 100-tick stagger ceiling) and applies Weakness for `quakeConcussionWeaknessTicks` (`60` default, scaled by control). Both merges preserve a stronger/longer existing Slowness or Weakness (including Rime control) and cap to safe ceilings.

### Combat status lifecycle (Rend bleed and Sunder)

Rend bleed and Sunder armor break are server-memory-only statuses managed by `CombatStatusService`; nothing is persisted to the world or player save. Targets are resolved only through loaded levels (`ServerLevel.getEntity`), never by chunk loading or block/entity scans. Statuses are capped by `caps.maxActiveStatuses` and `caps.maxBleedStacksPerTarget`, bleed stacking/refresh/pulses are deterministic (stored per-stack damage, expiry, and next pulse tick), and expired, dead, unloaded, or newly ineligible targets are dropped without another pulse. Cleanup hooks remove statuses on target/caster death, player logout, entity unload, server stopping, and service reset. Sunder uses a fixed-id transient `Attributes.ARMOR` modifier (`ADD_MULTIPLIED_TOTAL`, `-sunderArmorReduction`) that is never saved and is removed on every cleanup path, including expiry and entity load (strips any stray modifier). Bleed pulses use `voicesorcery:rend` (bypasses armor) and do not emit immunity/resistance feedback; direct hits use `voicesorcery:impact` and normal `DamageService` feedback.

### Debug commands flag

```json
"debugCommandsEnabled": false
```

Release default is `false`: the `/voicesorcery debug ...` command tree is hidden and refuses to run. Set it to `true` only if you want administrators to use debug commands (for example to reproduce an issue or run the profiling stress command). The flag affects only the debug subtree; `/voicesorcery reload` remains available to operators.

### Other defaults

- Apprentice's Wand caps: Weight 6, Aether 100, 3 attuned forged pages, Rank cap 1.
- Adept's Wand caps: Weight 10, Aether 160, 4 attuned forged pages, Rank cap 1.
- Cost/timing: Aether cost `5 × Weight` (cantrip `0`); channel `10 + 3 × Weight` ticks; cooldown form base (`Flick 20`, `Ward 60`, `Blink 50`, `Beam 30`, `Cone 35`) `+ 5 × Weight` ticks. Aether regenerates at `4/s` after `40` ticks (`2 s`) without cast activity; repeated casting is intentionally net-negative per cycle so the pool drains.
- Spell power: `balance.wandPower.apprentice` defaults to damage `1.00` / control `1.00`; `balance.wandPower.adept` defaults to damage `1.00` / control `1.50`; focus bonuses default to `+0.0` damage and `+0.10` control per focus point (size dial levels, a Rank 1 mutation, and Split; capped at 4; range/Form/Effect words do not add focus). Direct damage is therefore flat `1.0×` by default; control-derived effects (Ward absorption/duration, Gale impulse, Rime slow/freeze, Ember burn duration) scale with tier/focus. Ward absorption and duration, Ember/Gale/Rime/Shock/Rend output, and Split child power (`0.6×` applied once) all derive from the cast-time power. Operators can opt into damage scaling by raising `wandPower.*.damageMultiplier` or `focusDamageBonusPerPoint`.
- Effect defaults: Ember direct damage `5.0`, fire ticks `80`, Cinder bonus `40`, stacked-burn cap `emberMaxFireTicks` `240`; Flare radius bonus `1`; Gale horizontal `2.0`, upward `0.35`, Gust `1.35×`, Updraft `+0.45`; Rime cold damage `4.0` (2 hearts), slow `80` ticks, freeze `60` ticks, `rimeSlowAmplifier` `0`, Deep Chill `+40` slow ticks and `+30` freeze ticks (`deepChillBonusFreezeTicks`), Frostbite `+3.0` cold damage only when the target already had Slowness or freeze ticks before the hit; Ward absorption `4` HP, duration `100` ticks (scaled duration clamps to the existing 1200-tick ceiling).
- Shock/Rend defaults: `shockDamage` `10.0`, `overloadDamageMultiplier` `1.6`, `shockChainRange` `6.0`, `shockChainMaxJumps` `2` (`0..4`), `shockChainFalloff` `0.65` (`0.1..1.0`); `rendDamage` `5.0`, `rendBleedDamagePerStack` `0.75`, `rendBleedIntervalTicks` `20` (`10..100`), `rendBleedDurationTicks` `100` (`20..600`), `rendBleedMaxDurationTicks` `200` (`20..1200`, raised to at least the base duration), `deepCutBleedMultiplier` `1.5` (`1.0..3.0`), `deepCutBonusDurationTicks` `20`, `sunderArmorReduction` `0.25` (`0.0..0.8`), `sunderDurationTicks` `120` (`20..1200`). Rime/Shock/Rend scaled control durations clamp to the existing 1200-tick ceiling.
- v0.1.4 defaults/limits: Beam `beamRanges` `{12, 16, 20}` (each `1..32`), `beamHitRadius` `0.35` (`0.0..2.0`); Cone `coneRanges` `{4, 6, 8}` (each `1..32`), `coneHalfAnglesDegrees` `{30.0, 40.0, 50.0}` (each `5.0..80.0`), `flareConeHalfAngleBonusDegrees` `10.0` (`0.0..45.0`); Quake `quakeDamage` `6.0` (`0.0..100.0`), `quakeBaseRadius` `2.0` (`0.0..8.0`; `effectAreaFactors.quake = 2` while other Effects remain `1`), `quakeKnockbackHorizontal` `1.25` (`0.0..10.0`; Gale remains `2.0`), `quakeKnockbackUpward` `0.15` (`0.0..10.0`; Gale remains `0.35`), `quakeStaggerTicks` `30` (`0..100`, merges Slowness without shortening/weakening stronger/longer existing slow), `quakeStaggerAmplifier` `0` (`0..4`), `quakeAftershockDelayTicks` `20` (`1..100`), `quakeAftershockPotency` `0.6` (`0.0..2.0`), `quakeAftershockPullStrength` `1.0` (`0.0..3.0`), `quakeAftershockPullTicks` `4` (`1..20`), `quakeConcussionBonusStaggerTicks` `20` (`0..60`), `quakeConcussionWeaknessTicks` `60` (`0..200`); area `maxAreaRadius` `8.0` (`1.0..16.0`, hard cap `16.0`); modifiers `chainRange` `6.0` (`0.0..64.0`), `chainMaxJumps` `2` (`0..4`), `chainFalloff` `0.65` (`0.1..1.0`), `pierceFalloff` `0.7` (`0.1..1.0`), `detonateBonusRadius` `1.0` (`0.0..4.0`). New `FormWord` cooldown bases are Beam `30` and Cone `35`; Chain/Pierce/Detonate weights are `3`/`2`/`2`. Arrays reset to defaults with a warning if null or wrong length (`beamRanges`/`coneRanges`/`coneHalfAnglesDegrees` length 3).
- Absorptions/area radius: shared `areaRadius(context)` sums `sizeRadii[sizeLevel]`, Flare bonus (`1.0` when Ember has Flare), Detonate bonus (`1.0` when modifier present), and Quake base radius (`2.0` when effect is Quake), then clamps to `maxAreaRadius`.
- New v0.1.2/v0.1.3 fields are clamped safely if invalid (`wandPower` multipliers `[0.1, 10.0]`, focus coefficients `[0.0, 2.0]`, `emberMaxFireTicks` `[20, 600]`, shock/rend ranges above). `frostbiteBonusDamage` keeps its field name and numeric override but **v0.1.3 semantics are conditional**: it now applies only to targets already slowed or frozen before the hit (previously it was unconditional Rime bonus damage). Old config files that set `frostbiteBonusDamage` keep the numeric override under the new conditional rule; remove or lower it if expecting the old unconditional `+3.0` behavior.
- Word weights, dial surcharges, Aether/channel/cooldown formulas, form cooldown bases, effect tuning, Ward duration/absorption, Blink distances, Split child potency/lifetime/spread, damage-delay internals (`5 + floor(damage * 2.5)` ticks, 5-tick internal cooldown, +40-tick cap), Aether regen (`4/s` after 2 s, refreshed on cast completion), and power scaling are all overridable in `balance` and `spells`; defaults use the original plan cost/time formulas and flat `1.0×` damage.
- **Config regeneration caveat / upgrading from v0.1.3:** config fields are merged additively and existing custom `server.json` values are preserved on load (schema stays version `1`). v0.1.4 adds the new `caps.*`, Beam/Cone/quake/chain/pierce/detonate `spells.*` fields, and Beam/Cone/Quake/Chain/Pierce/Detonate word/form/mutation/area defaults; old configs lacking them receive defaults automatically while old custom values and old v0.1.3 pages/signatures remain unchanged (ignored pre-release `quakeFaultLine*` entries are harmless). Existing configs therefore keep old overrides: low playtest values such as Ember `4.0`, Rime `1.0`/`2.0`, or Gale `0.8` make spells weaker, while old generous balance values (`aetherPerWeight: 2`, `aetherRegenPerSecond: 6.0`, `aetherRegenDelayTicks: 20`, `channelTicksPerWeight: 2`, `cooldownTicksPerWeight: 4`, `wandPower.*.damageMultiplier: 2.0`, `focusDamageBonusPerPoint: 0.35`) keep Aether and damage too generous. To receive current defaults, back up `config/voicesorcery/server.json`, delete it, and restart the server (or let `/voicesorcery reload` regenerate a clean file after removal); player saves, codex pages, and forged Rime/older pages require no schema migration. Do not edit `run/config` from source/tests; local selftest verification uses generated defaults or a deliberate backup-and-regenerate step.
- Spell casting never places blocks, breaks blocks, or loads chunks; Ember ignites entities only. No permanent terrain changes are possible; combat statuses and pending Aftershock pulses are server-memory only, and Sunder's armor modifier is transient.

### v0.1.5 composable-core caps and defaults

All v0.1.5 fields are additive to config schema `1`; old `server.json` files receive defaults while existing operator overrides are preserved (Gson ignores the new fields on an older build). Clamped caps/fields:

- `caps.maxProgramNodes` default `32` (hard `64`), `caps.maxProgramEdges` `64` (`128`), `caps.maxCompiledOps` `128` (`256`).
- `caps.maxCastInstancesPerCaster` `8` (`16`), `caps.maxCastInstancesTotal` `128` (`256`), `caps.maxPersistentEmittersPerCaster` `8` (`16`), `caps.maxPersistentEmittersTotal` `64` (`128`).
- `caps.maxActiveTriggersPerCast` `16` (`32`), `caps.maxActiveTriggersTotal` `128` (`256`), `caps.maxScheduledProgramTasks` `1024` (`4096`), `caps.maxProgramTasksPerTick` `256` (`1024`), `caps.maxTriggerFiresPerNode` `64` (`256`), `caps.maxTriggerDepth` `4` (`8`).
- `spells.programMaxDurationTicks` `400` (`1..1200`), `programMaxDelayTicks` `100` (`1..200`), `programMaxChargeTicks` `100` (`1..200`), `programMaxIntervalTicks` `100` (`1..200`), `programMaxRepeatCount` `16` (`1..64`), `programMaxTollHp` `10.0` (`0..50`), `programMinHealthAfterToll` `1.0` (`1..20`, never below `1.0`).

Schema-2 debug graph pages stored in player progress are not exposed in the simple Grimoire/Codex/Table UI or network sync. Their runtime state (cast instances, persistent anchors, triggers, scheduled tasks, health toll state) is server-memory only. Existing caps/timeouts (`maxProjectilesPerCaster`, `maxCandidateEntitiesPerHit`, `maxAreaRadius`, pending/status caps) still bound graph output. Rollback: restore `voicesorcery-0.1.5.jar`, revert commits, and delete schema-2 debug pages before downgrading (schema-1 pages/saves are compatible both ways).

### v0.2.0 Spellcraft caps, defaults, formulas, and rollback

All v0.2.0 config fields are **additive to schema `1`**: old `server.json` files keep existing operator values (including old low Ember/Gale/Rime playtest overrides and old `balance` values) and receive new defaults through the deep-merge/clamp path. New v0.2.0 default tables/fields are also used for fresh configs; regenerate only after backing up if you want to replace old overrides.

#### New Words, mutations, and Form/Vortex/Shout defaults

- Catalogue: 20 Words = Forms Flick, Ward, Blink, Beam, Cone, **Aura, Zone, Sigil, Skyfall**; Effects Ember, Gale, Rime, Shock, Rend, Quake, **Vortex**; Modifiers Split, Chain, Pierce, Detonate. 16 research recipes (old 11 unchanged + Aura parent Ward: Phantom Membrane 1 + Amethyst Shard 2, 25 Aether; Zone parent Ember: Redstone 2 + Glowstone Dust 1, 25; Sigil parent Rime: Redstone 2 + Glowstone Dust 2, 30; Skyfall parent Gale: Arrow 3 + Feather 2, 30; Vortex parent Gale: Wind Charge 2 + Amethyst Shard 2, 25). 14 mutations add **Collapse** (Vortex radius bonus/strength bonus with bounded vertical pull; weight delta `1`) and **Crush** (physical `voicesorcery:impact` damage + light stagger when displaced at least the minimum; weight delta `2`). New trials cover Aura/Zone/Sigil/Skyfall/Vortex pull/Crush; spoken vocabulary adds `aura`, `zone`, `sigil`, `skyfall`, `volley`, `vortex`, `collapse`, `crush` and Shout-related words.
- New Form defaults (clamped): `spells.auraDefaultDurationTicks` `100` (`1..1200`), `auraDefaultIntervalTicks` `20` (`1..200`), `auraBaseRadius` `3.0` (`0.5..16`); `zoneDefaultDurationTicks` `100`, `zoneDefaultIntervalTicks` `20`, `zonePlacementRange` `16.0` (`1..64`), `zoneBaseRadius` `3.0`; `sigilDefaultDurationTicks` `200`, `sigilArmDelayTicks` `20` (`0..100` hard delay), `sigilPlacementRange` `16.0`, `sigilBaseRadius` `2.5`; `skyfallBaseCount` `3` (`1..64`), `skyfallSizeCountBonus` `1` (`0..16`), `skyfallSpacing` `2.0` (`1..40`), `skyfallHeight` `10.0` (`1..64`), `skyfallBaseRadius` `2.0` (`0.5..16`).
- Vortex defaults (clamped): `vortexDefaultRadius` `3.5` (`0.5..16`), `vortexPullStrength` `1.0` (`0..3`), `vortexCollapseRadiusBonus` `1.0` (`0..8`), `vortexCollapseStrengthBonus` `0.5` (`0..3`), `vortexCrushMinDistance` `1.0` (`0..8`), `vortexCrushDamage` `4.0` (`0..100`), `vortexCrushStaggerTicks` `20` (`0..100`). Vortex pulls eligible loaded entities in deterministic `(distanceSquared, UUID)` order toward the effect center, uses line-of-sight/candidate/`caps.maxVortexTargets` caps, applies resistance falloff clamped to at most 90%, never loads chunks or touches blocks, and deals no damage unless Crush is selected. `caps.maxVortexTargets` default `8` (`1..16` hard `16`); `caps.maxSeekRange` default `24.0` (`1..48` hard `48`); `caps.maxGraphDocumentChars` default `32768` (`512..32768` hard).
- Shout defaults (clamped): `spells.shoutRadiusMultiplier` `1.25` (`0.5..2.0`), `shoutRangeMultiplier` `1.25`, `shoutConeAngleMultiplier` `1.20`, `shoutKnockbackMultiplier` `1.20`, `shoutAetherMultiplier` `1.5` (`1.0..3.0`), `shoutCooldownMultiplier` `1.25` (`1.0..3.0`), `shoutChannelMultiplier` `1.0` (`0.5..2.0`). Shout changes geometry/force from compiled emitter/shape/effect metadata only (range/radius, cone half-angle capped at 75°, Gale/Quake/Vortex force) and never applies a damage/potency/status-duration multiplier. Aether cost is `ceil(baseAether × shoutAetherMultiplier)`, cooldown `ceil(baseCooldown × shoutCooldownMultiplier)`, channel `round(baseChannel × shoutChannelMultiplier)`; the exact extra Aether is rechecked at completion and on mid-channel mode changes, and `shout_cost_unavailable` rejects with no session/charge/cooldown mutation. Unsupported programs (Blink/Teleport, non-geometric Ward/trigger-only/Cantrip) report `shout_unsupported`. The keybind default is Left Shift (rebindable) or the explicit Voice Settings toggle; voice never measures loudness and Shout never sends map/waypoint/position-broadcast packets beyond existing world feedback.
- Seeks: `ShapeKind.SEEK` is a deterministic target-lock shape for PROJECTILE/BEAM/CONE/SKYFALL-compatible emitters; range must be positive and `<= caps.maxSeekRange`; nearest eligible living target within range/LOS is chosen (distance then UUID), and empty/out-of-range results fail closed. Incompatible emitters report `seek_incompatible_target`.

#### Proficiency budgets and gating

- No new persistent progression track: `ProficiencyProfile`/`ProficiencyService` compute from existing records: tier = held wand tier; `researchedWords` = known non-starter Words (bounded by `researchComplexityBonusMax`); `completedPages` = owned pages with at least 2 completed assigned trials (bounded by `completedPagePowerBonusMax`).
- Defaults (config `balance.*`, clamped): tier base complexity `apprenticeBaseComplexity=10` (`0..64`), `adeptBaseComplexity=20` (`0..128`), `mastersBaseComplexity=36` (`0..256`); base power `apprenticeBasePower=8`, `adeptBasePower=16`, `mastersBasePower=28` similarly bounded; `researchComplexityBonusMax=8` (`0..32`), `completedPagePowerBonusMax=4`, `completedPagePowerBonus=2` (each `0..16`); `chargePowerTicksPerAllowance=4` (`1..100`), `tollPowerAllowancePerHp=3` (`0..20`).
- Formulas: `complexity = baseComplexity + min(researchedWords, researchComplexityBonusMax)`; `power = basePower + min(completedPages, completedPagePowerBonusMax) × completedPagePowerBonus`; `chargeAllowance = ceil(chargeTicks / chargePowerTicksPerAllowance)`; `tollAllowance = floor(healthToll × tollPowerAllowancePerHp)`; `powerLimit = min(256, power + chargeAllowance + tollAllowance)`. Complexity scoring counts nodes/edges, triggers/stages/timings, emitter/shape geometry, and extra target estimates; power scoring counts Effect base/potency/mutation, emitter/shape/area/duration/target factors, triggers, and both allowances through one `ProficiencyRules` implementation shared by preview/validation/runtime. Charge/Toll only raise allowance within configured/hard caps and never bypass hard node/edge/op/duration/count/toll/health-floor caps.
- Gating scope: schema-1 simple Forge pages continue to use `BlueprintValidator` Weight/cap rules and remain castable unchanged; their previews show compiled complexity/power as advisory (`Weight-governed simple forge`). Schema-2 player graph pages (`rules_version=1`) are gated at preview, inscribe, and cast by known Words/ownership, held tier, caps, complexity/power budgets, and table session; casting a stored graph on a lower tier/profile rejects with `budget_exceeded`/`word_not_owned`/`weight_cap`/etc. without deleting the page. Apprentice keeps full simple Forge; Advanced Forge server preview/confirm requires Adept or Master's explicitly (`adept_required`). `rules_version=0` v0.1.5 debug pages are inspectable/code-accessible but reject player casting as `rules_unavailable` until re-imported/re-inscribed as v1. Reference proof fixtures: Charged Beam, Seeking Arc, Cluster Shard, Tempest Cone are Adept-legal; Meteor Storm, Toll Sanctum, Frost Trap, Vortex Crucible, Thorn Ward require Master's and fit its caps.

#### Master's Wand and upgrade

- Tier: `WandTier.MASTERS` (`masters`) has additive `balance.wandCaps.masters` default `{weightCap:14, maxAether:240, attunedPages:6, rankCap:1}` and `balance.wandPower.masters` default `{damageMultiplier:1.0, controlMultiplier:1.5}`. Old configs lacking `"masters"` gain defaults without changing Apprentice/Adept values; masters power is capacity/control headroom, **no flat damage multiplier**. Item resources: `items/masters_wand.json`, `models/item/masters_wand.json`, `textures/item/masters_wand.png`, creative Tools tab entry, `item.voicesorcery.masters_wand`/`voicesorcery.wand.masters` localization, and non-craftable marker `data/voicesorcery/recipe/masters_wand_upgrade.json`.
- Upgrade path: `ProgressionService.upgradeToMasters` requires main-hand Adept's Wand (`not_adept`), an owned page with `hasCompletedTrialRequirement()` (`deed_required`), and fixed materials `1 Nether Star + 2 Ender Eyes` (`insufficient_materials`); `already_masters` is rejected. All checks run before any mutation; on success it consumes exactly the materials and replaces the main-hand wand with Master's Wand (no duplication/drop exploit), syncs caps/progress. The Upgrade tab renders Adept and Master's requirement cards/materials/deed/status/buttons in the scrollable card layout; `WandUpgradeC2S` targets `ADEPT`/`MASTERS` while legacy `TableUpgradeC2S` remains accepted as Adept. Master's caps are applied in sync, cast validation, table preview/confirm, attunement caps, and voice active-alias caps; old pages/signatures remain valid and ownership/costs/caps/Aether/cooldown/health-floor rules never bypass.

### v0.2.1 polish, Guided Forge, and host-local LLM authoring

All v0.2.1 config fields are **additive to schema `1`**; old configs load/save without resetting unrelated values and missing/null objects get defaults. No player-save or page/document schema bump occurred.

#### `spellcraftLlm` (experimental, server-hosted, enabled by default)

```json
"spellcraftLlm": {
  "enabled": true,
  "endpoint": "http://127.0.0.1:9935/v1",
  "model": "",
  "requestTimeoutMs": 30000,
  "maxConcurrentRequests": 1,
  "maxQueuedRequests": 2,
  "maxPromptChars": 800,
  "maxCandidates": 2,
  "maxRevisionPasses": 2,
  "maxOutputTokens": 1200,
  "healthIntervalMs": 5000
}
```

- The server expects an OpenAI-compatible HTTP API at `endpoint`: `GET {endpoint}/models` for health/model discovery and `POST {endpoint}/chat/completions` for constrained candidate generation. `endpoint` must be `http`/`https`, is trimmed server-side, and defaults to loopback port 9935 with `/v1`. Host the model service yourself on the server machine and keep it loopback-bound; clients only send prompt text through Minecraft and never contact the model, hold keys, or configure an endpoint.
- `enabled: false` hides/disables generation cleanly (manual Guided/Expert authoring is unaffected). `/voicesorcery reload` re-reads enabled/endpoint/model and reconfigures health/model discovery.
- `model: ""` auto-selects the served model from `GET /models` (refreshed on reload/reconnect); a configured ID is used as-is.
- Clamps: `requestTimeoutMs` `2000..120000`, `maxConcurrentRequests` `1..8`, `maxQueuedRequests` `0..16`, `maxPromptChars` `100..2000`, `maxCandidates` `1..3`, `maxRevisionPasses` `0..2`, `maxOutputTokens` `128..4096`, `healthIntervalMs` `1000..60000`.
- **Offline behavior:** with enabled at default and no model running on 9935, the service reports unavailable (transition-only log; no startup failure or repeated error spam), Guided Forge shows a quiet "Spell architect offline" state with Generate disabled, and manual Guided/Expert authoring works normally.
- **Pipeline and safety:** the server builds a bounded prompt from authoritative known Words, buildable Guided recipes/knob specs, wand tier/proficiency budgets, and output schema rules; player text is delimited as untrusted and length-capped. Model output is parsed strictly into recipe/knob/word IDs + optional name/assumptions/unsupported notes (no free-form code/graph), expanded through `SpellRecipeCatalog` into an ordinary schema-2 draft, and evaluated by the shared `AdvancedPreviewEvaluator` with up to `maxRevisionPasses` bounded repair calls. Candidates are editable drafts only and are never auto-inscribed; all displayed mechanics come from deterministic preview. Prompts/responses are not logged by default; secrets/config internals/paths are not included. No LLM runs during combat.
- **No client config:** there are no client API keys, provider settings, or client-to-model HTTP calls. `client.json` gains only `hudMode` (`CONTEXTUAL` default / `ALWAYS_COMPACT`) and `vfxDetail` (`FULL` default / `REDUCED` / `OFF`), plus the microphone backend/id migration fields.
- **Rollback:** set `spellcraftLlm.enabled: false` to disable without removing the jar; all payloads are additive and manual Guided/Expert building remains available. Client/server versions must match because new table/preview/VFX/authoring payload fields were appended.

#### What else changed in v0.2.1

- **Codex/Grimoire search/filter:** pinned compact toolbar above the scroll viewport with always-visible search and a collapsible **Filters** panel (collapsed at open to maximize list room; the toggle expands it); search matches name/spoken name/effect summary/localized Word names and IDs/share code with NFKC/lower/trimmed token AND matching; Form/Effect tags come from structured server sync fields, not localized summary parsing; Type (Classic/Graph) or Attunement filters, result counts, Clear filters, empty state, `Ctrl+F`/`/` focus, and query-clearing `Esc` preserve focus across sync/rebuild. The fixed top header/title/Aether/caps labels were removed; content starts right under the tab bar, with those contextual lines moved into scroll content where relevant. Layout tests cover `320×240` through `1920×1080`.
- **Research descriptions and Advanced requirements:** every research card shows the localized Word description; all Words/recipes are covered by language tests. Advanced preview/footer/template cards show Master's-vs-Adept requirements correctly (Adept + Master's-only template reports `masters_required`, not an Adept message) and list missing Words by localized name with a Research hint.
- **Master's Wand:** original 16×16 obsidian/gold-crescent/cyan-crystal sprite with subtle `enchantment_glint_override` glint; item IDs, model path, tier caps/power, upgrade recipe, and gameplay are unchanged.
- **Voice settings/OpenAL:** friendly device dropdown, Automatic, Refresh, live microphone test meter/results, clean device switching, safe legacy migration, compact status rows, and non-overlapping Casting/Spoken Names sections.
- **Contextual HUD:** no idle box; transient mode/page/Shout toast, channel/delayed bar, completion-keyed cooldown bar for the actual cast page, transient listening/Aether/feedback; optional `hudMode: "ALWAYS_COMPACT"`.
- **Form visuals:** bounded cosmetic `FormVisualS2C` START/PULSE/IMPACT/END events for Sigil/Zone/Skyfall/Beam/Cone rendered with original VFX sprites + vanilla particles, effect-profile palettes/styles, nearby-only broadcast (~64 blocks), client caps/expiry/cleanup, and `vfxDetail` LOD; no gameplay effect and Aura unchanged.
- **Guided Forge:** Advanced tab defaults Guided with pure recipe catalog covering all Form families + pinned presets, plain-language knob sentence/controls, live server preview, and an Expert toggle over the same draft; custom Expert graphs are never silently rewritten (explicit Start over confirmation).

#### v0.2.0 Advanced Forge, graph sharing, rollback, and deferred LLM track

- Advanced Forge server contract: `AdvancedForgeDraftC2S`/`AdvancedForgePreviewS2C`/`AdvancedForgeConfirmC2S` bound names to 64 chars, canonical JSON/share code sizes to `maxGraphDocumentChars`/share-code caps, validate canonical schema-2 JSON or strict `VS2-` share codes on the server, and recompute signature/costs/budgets/ownership/trials. Confirm revalidates table session, stale signature/content, known Words, profile/budget, tier/weight caps, name uniqueness, materials/Aether atomically before creating a `rules_version=1` page, Codex graph entry, deterministic 3 trials, and charged inscription (2 paper + 10 Aether first time; 1 paper + 0 Aether re-inscribe; known-signature path). Client edits are draft convenience only; `AdvancedForgeState` enables Inscribe solely from the latest request-matched server preview `canInscribe` response. Client `SpellProgramCodec.encodeRaw` local-ID snapshots let the server report structured topology/unknown-word errors without trusting client costs.
- Spell codes: `SpellShareCode` `VS2-` prefix + unpadded base64url of UTF-8 canonical schema-2 JSON, max 32,768 raw document chars / 44,000 code chars; malformed base64, trailing/non-canonical bytes, wrong schema/prefix, unknown nodes/params, oversized inputs and trailing characters fail closed; import re-canonicalizes and labels/order never change canonical bytes/signature. Old simple pages continue using schema-1 Blueprint JSON/Codex paths.
- Templates: `SpellcraftTemplates` includes 2 starters (Fire Dart, Gust Cone) and all 9 required reference compositions as ordinary typed graphs with UI labels only: Meteor Storm, Charged Beam, Toll Sanctum, Frost Trap, Vortex Crucible, Seeking Arc, Thorn Ward, Cluster Shard, Tempest Cone. `Embedded Trail` is deliberately deferred because `PROJECTILE`+`PERSIST` is not a valid composition in the settled grammar; no engine special case was added. Runtime/validator/compiler never branch on template/fixture names, page IDs, or signatures (policy tests scan them).
- Rollback/codec caveat: config schema remains `1` and `PlayerProgress.CURRENT_SCHEMA_VERSION` remains `1`; schema-2 page/codex documents stay embedded in existing string fields with optional additive page `rules_version` (`0` default for old saves/v0.1.5 debug graphs, `1` for v0.2.0 player graph pages). No runtime timers/anchors/triggers/budgets/Shout state are persisted (server-memory only; reset/cleanup on death/logout/unload/server stop). v0.1.5 can read schema-2 storage but hides schema-2 pages from its simple UI/network; delete or backup v0.2.0 graph pages before downgrading if desired, and remove/convert Master's Wand items back to Adept because v0.1.5 does not know the item. Restore `voicesorcery-0.2.1.jar`/commits/tag `v0.2.0` for upgrades; keep backups of `run/config/voicesorcery/server.json`, `run/server.properties`, and world saves as usual.
- **Experimental LLM authoring is deferred to v0.2.1:** v0.2.0 has no LLM provider/network path, API-key config, prompt UI, or runtime model call. The schema/share-code/validator/preview APIs remain provider-agnostic so a future opt-in server-side track can offer natural-language authoring only as an ordinary schema-2 draft going through the same strict codec, ownership/budget/cap/toll validation, deterministic compile/preview, and player confirm/inscribe path; it may never emit executable code or run in combat.

## 5. Permissions and commands

VoiceSorcery registers commands under `/voicesorcery`:

| Command | Permission | Notes |
|---|---|---|
| `/voicesorcery reload` | Operator (permission level 2 / gamemaster) | Reloads `config/voicesorcery/server.json`; available regardless of `debugCommandsEnabled`. |
| `/voicesorcery debug ...` | Operator (gamemaster) **and** `debugCommandsEnabled: true` | Debug state/inspection, debug loop commands, selftests, stress, and `program list|inspect <fixture>|cast <fixture> [tier]|validate|templates|template <id>` graph/template tooling; `stress [seconds] [casters] [mixed|multi_zone|beam_heavy|trigger_heavy]`. Disabled by default for release. |

Give server operators permission level 2 (or higher) in `ops.json` or through your permission manager if you want them to reload config or use debug commands. Regular players need no commands: all v0.1 progression, research, forging, naming/recording, trials, mutation, and the Adept upgrade work through the Arcane Table and Grimoire UI.

## 6. Operator self-tests and profiling

The repository scripts under `scripts/` launch the dev server via Gradle, temporarily enable RCON in the ignored `run/server.properties`, temporarily set `debugCommandsEnabled: true` in `run/config/voicesorcery/server.json`, run the operator command over RCON, check the PASS marker and that no client entrypoint loaded, then stop the server and restore both files:

```bash
export JAVA_HOME=/path/to/jdk-25
python3 scripts/phase3-selftest.py
python3 scripts/phase4-selftest.py
python3 scripts/phase5-selftest.py
python3 scripts/phase6-selftest.py
python3 scripts/phase8-selftest.py               # damage diversity, status caps/cleanup, no chunk loads
python3 scripts/phase9-selftest.py               # v0.1.4 Beam/Cone/Quake/modifier/preview checks, pulse cleanup, no chunk loads
python3 scripts/phase10-selftest.py              # v0.1.5 graph/legacy/lifecycle/trigger/toll/policy checks
python3 scripts/phase11-selftest.py              # v0.2.0 Spellcraft/Advanced Forge/Master's/Shout selftest
python3 scripts/phase7-stress.py 30 8            # quick 8-caster mixed stress gate (legacy + graph + new forms/Vortex/shout)
python3 scripts/phase7-stress.py 30 8 --scenario multi_zone     # persistent zone/aura/sigil rotation
python3 scripts/phase7-stress.py 30 8 --scenario beam_heavy     # beam/cone/charge-heavy rotation
python3 scripts/phase7-stress.py 30 8 --scenario trigger_heavy  # trigger-heavy rotation
python3 scripts/phase7-stress.py 900 8 --spark   # 15-minute soak with Spark capture
```

See `docs/test-report.md` for the latest recorded results and the manual test checklist status.

## 7. Troubleshooting

- **No voice recognition / microphone not detected:** the client shows a message and switches to keyboard mode (`V` toggles mode, `K` opens Voice & Casting Settings). Check the OS microphone permission, then in the **Microphone** section use the device dropdown (Automatic tries OpenAL's default capture device, with Java Sound fallback when OpenAL is unavailable) and press **Test microphone** for the live meter/result. Refresh re-enumerates devices; a missing saved device falls back to Automatic with a small notice and retries on refresh. Voice Settings also shows whether the host speech service is ready.
- **Spell architect offline:** if the Describe panel says the host's local spell model is not responding, check that an OpenAI-compatible model service is running at `spellcraftLlm.endpoint` (default `http://127.0.0.1:9935/v1`) on the server host, or set `spellcraftLlm.enabled: false` to hide the panel. Manual Guided/Expert authoring is unaffected; no client configuration is involved.
- **Host speech service:** run a whisper.cpp-compatible HTTP service on the host, bound to loopback, with `/health` and multipart `/inference`. The default server config expects `voice.recognition.endpoint = "http://127.0.0.1:9934"`. The endpoint receives the short utterance captured while right-click is held plus the player's active spoken names as the prompt. It must not be exposed to the network; the Minecraft server is its only caller. The server checks `/health` every three seconds, so starting Minecraft and the speech service in either order is fine. See [`voice-engine.md`](voice-engine.md) for the full flow, the batch-service launch command, and the latency budget. If recognition is not needed, set `voice.recognition.enabled` to `false` or leave the service stopped — the mod falls back to keyboard mode.
- **Voice-only latency compensation:** `voice.latencyCompensationEnabled` (default `true`) subtracts one voice channel tick per 50 ms of server-measured recognition latency times `voice.latencyCompensationRatio` (default `1.0`), never below `voice.minVoiceChannelTicks` (default `2`). Keyboard channel time is never changed. Set `latencyCompensationEnabled` to `false` to use only the fixed `channelMultiplier` bonus.
- **Spoken name rejected:** names must be one to three ordinary English dictionary words (the mod's own game words are also allowed), letters only, and unique among that player's pages. Recognition is exact after ignoring case and punctuation, so the player should say the same words in the same order.
- **Clients cannot connect / missing content:** all clients need Minecraft 1.21.11, Fabric Loader `0.20.1`, Fabric API, and the same VoiceSorcery jar as the server.
- **Recipe or data errors:** check `logs/latest.log` for `voicesorcery` warnings. Delete a corrupt `config/voicesorcery/server.json` to regenerate defaults (keep player data backed up as usual).
- **Spells feel weak after updating:** check for an existing `config/voicesorcery/server.json` with old low Ember/Gale/Rime playtest overrides; back it up, delete it, and restart to regenerate the v0.2.0 defaults. Frostbite's `frostbiteBonusDamage` override is conditional on pre-existing control, and old custom values are preserved additively. Also confirm clients and servers run the same mod version (`0.2.1`); v0.2.1 appends table tag, Advanced requirement, cosmetic form-visual, and spell-architect payload fields on top of v0.2.0 fields.
- **Verbose mod diagnostics:** the dev `runServer` configuration loads Spark for profiling; Spark is not shipped in `voicesorcery-0.2.1.jar` and is not needed on a friends' server.

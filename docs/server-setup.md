# VoiceSorcery — Dedicated Server Setup (v0.1.5)

This guide is for running VoiceSorcery on a small dedicated Fabric server with friends. No Simple Voice Chat, LLM service, Cloth Config, or Mod Menu is required on either side.

## 1. Requirements

| Component | Version / notes |
|---|---|
| Minecraft | 1.21.11 |
| Fabric Loader | `0.20.1` (server and every client) |
| Java | Java 21 runtime for the server and clients |
| Fabric API | `0.141.7+1.21.11` (or the current 1.21.11 release) |
| VoiceSorcery | `build/libs/voicesorcery-0.1.5.jar` from this repository |

Build the release jar from the repository root with a JDK 25 Gradle JVM (only needed to build; the game runs on Java 21):

```bash
export JAVA_HOME=/path/to/jdk-25
./gradlew build test
ls build/libs/voicesorcery-0.1.5.jar
```

## 2. Server install

1. Install Fabric Loader `0.20.1` for Minecraft `1.21.11` into an empty server directory (the official Fabric server launcher is the easiest route).
2. Accept the Minecraft EULA in `eula.txt` (`eula=true`).
3. Create a `mods/` directory and place these jars inside:
   - `fabric-api-0.141.7+1.21.11.jar` (or matching 1.21.11 Fabric API release)
   - `voicesorcery-0.1.5.jar`
4. Start the server with Java 21, for example:
   ```bash
   java -Xmx4G -jar fabric-server-launch.jar nogui
   ```
5. On first start the server creates `config/voicesorcery/server.json` with the v0.1 defaults. Check `logs/latest.log` for `VoiceSorcery common initializing` and `Loaded ... recipes` without parse errors.

VoiceSorcery is server-authoritative for progression, costs, cooldowns, damage, PvP scaling, spell state, and spoken names. All player data is saved in the world's player data through Fabric's attachment API; normal world backups cover it. Microphone preferences remain client-local. Voice recognition is optional: the server forwards each captured utterance to its configured local speech endpoint, and clients never receive the endpoint address.

## 3. Client install

Every player needs the same Minecraft 1.21.11 + Fabric Loader `0.20.1` setup, with these jars in their client `mods/` folder:

- `fabric-api-0.141.7+1.21.11.jar`
- `voicesorcery-0.1.5.jar`

v0.1.5 keeps all network payloads unchanged (including v0.1.4 appended preview metric fields); clients and servers must run the same VoiceSorcery release. Blueprint, progress, and config schemas remain version `1`, and existing schema-1 pages/saves/signatures remain valid. Schema-2 graph debug pages are debug/test-only and must be deleted before downgrading to v0.1.4.

No extra speech libraries, models, or native files are needed on clients. Each client keeps only local preferences (mode, selected page, microphone device) in `config/voicesorcery/client.json`. Players can use keyboard mode whenever the host speech service is unavailable or no microphone works. Spoken names are assigned in game with one to three real English words; no recording step is required.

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

## 5. Permissions and commands

VoiceSorcery registers commands under `/voicesorcery`:

| Command | Permission | Notes |
|---|---|---|
| `/voicesorcery reload` | Operator (permission level 2 / gamemaster) | Reloads `config/voicesorcery/server.json`; available regardless of `debugCommandsEnabled`. |
| `/voicesorcery debug ...` | Operator (gamemaster) **and** `debugCommandsEnabled: true` | Debug state/inspection, debug loop commands, selftests, stress, and v0.1.5 `program list|inspect <fixture>|cast <fixture> [tier]|validate` graph tooling. Disabled by default for release. |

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
python3 scripts/phase7-stress.py 30 8            # quick 8-caster stress gate (Beam/Cone/Quake/modifier rotation + pulse/status checks)
python3 scripts/phase7-stress.py 900 8 --spark   # 15-minute soak with Spark capture
```

See `docs/test-report.md` for the latest recorded results and the manual test checklist status.

## 7. Troubleshooting

- **No voice recognition / microphone not detected:** the client shows a message and switches to keyboard mode (`V` toggles mode, `K` opens Voice & Casting Settings). Check the OS microphone permission, then in Voice Settings use the `<` / `>` buttons on the **Input device** line to pick your capture device (Automatic tries Java Sound's default order) and press **Test microphone**. Voice Settings also shows whether the host speech service is ready.
- **Host speech service:** run a whisper.cpp-compatible HTTP service on the host, bound to loopback, with `/health` and multipart `/inference`. The default server config expects `voice.recognition.endpoint = "http://127.0.0.1:9934"`. The endpoint receives the short utterance captured while right-click is held plus the player's active spoken names as the prompt. It must not be exposed to the network; the Minecraft server is its only caller. The server checks `/health` every three seconds, so starting Minecraft and the speech service in either order is fine. See [`voice-engine.md`](voice-engine.md) for the full flow, the batch-service launch command, and the latency budget. If recognition is not needed, set `voice.recognition.enabled` to `false` or leave the service stopped — the mod falls back to keyboard mode.
- **Voice-only latency compensation:** `voice.latencyCompensationEnabled` (default `true`) subtracts one voice channel tick per 50 ms of server-measured recognition latency times `voice.latencyCompensationRatio` (default `1.0`), never below `voice.minVoiceChannelTicks` (default `2`). Keyboard channel time is never changed. Set `latencyCompensationEnabled` to `false` to use only the fixed `channelMultiplier` bonus.
- **Spoken name rejected:** names must be one to three ordinary English dictionary words (the mod's own game words are also allowed), letters only, and unique among that player's pages. Recognition is exact after ignoring case and punctuation, so the player should say the same words in the same order.
- **Clients cannot connect / missing content:** all clients need Minecraft 1.21.11, Fabric Loader `0.20.1`, Fabric API, and the same VoiceSorcery jar as the server.
- **Recipe or data errors:** check `logs/latest.log` for `voicesorcery` warnings. Delete a corrupt `config/voicesorcery/server.json` to regenerate defaults (keep player data backed up as usual).
- **Spells feel weak after updating:** check for an existing `config/voicesorcery/server.json` with old low Ember/Gale/Rime playtest overrides; back it up, delete it, and restart to regenerate the v0.1.5 defaults. Frostbite's `frostbiteBonusDamage` override is conditional on pre-existing control. Also confirm clients and servers run the same mod version (`0.1.5`); v0.1.2's `ForgePreviewS2C` power fields and v0.1.4's appended preview metric fields are required on both sides.
- **Verbose mod diagnostics:** the dev `runServer` configuration loads Spark for profiling; Spark is not shipped in `voicesorcery-0.1.5.jar` and is not needed on a friends' server.

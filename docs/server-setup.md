# VoiceSorcery — Dedicated Server Setup (v0.1.3)

This guide is for running VoiceSorcery on a small dedicated Fabric server with friends. No Simple Voice Chat, LLM service, Cloth Config, or Mod Menu is required on either side.

## 1. Requirements

| Component | Version / notes |
|---|---|
| Minecraft | 1.21.11 |
| Fabric Loader | `0.20.1` (server and every client) |
| Java | Java 21 runtime for the server and clients |
| Fabric API | `0.141.7+1.21.11` (or the current 1.21.11 release) |
| VoiceSorcery | `build/libs/voicesorcery-0.1.3.jar` from this repository |

Build the release jar from the repository root with a JDK 25 Gradle JVM (only needed to build; the game runs on Java 21):

```bash
export JAVA_HOME=/path/to/jdk-25
./gradlew build test
ls build/libs/voicesorcery-0.1.3.jar
```

## 2. Server install

1. Install Fabric Loader `0.20.1` for Minecraft `1.21.11` into an empty server directory (the official Fabric server launcher is the easiest route).
2. Accept the Minecraft EULA in `eula.txt` (`eula=true`).
3. Create a `mods/` directory and place these jars inside:
   - `fabric-api-0.141.7+1.21.11.jar` (or matching 1.21.11 Fabric API release)
   - `voicesorcery-0.1.3.jar`
4. Start the server with Java 21, for example:
   ```bash
   java -Xmx4G -jar fabric-server-launch.jar nogui
   ```
5. On first start the server creates `config/voicesorcery/server.json` with the v0.1 defaults. Check `logs/latest.log` for `VoiceSorcery common initializing` and `Loaded ... recipes` without parse errors.

VoiceSorcery is server-authoritative for progression, costs, cooldowns, damage, PvP scaling, spell state, and spoken names. All player data is saved in the world's player data through Fabric's attachment API; normal world backups cover it. Microphone preferences remain client-local. Voice recognition is optional: the server forwards each captured utterance to its configured local speech endpoint, and clients never receive the endpoint address.

## 3. Client install

Every player needs the same Minecraft 1.21.11 + Fabric Loader `0.20.1` setup, with these jars in their client `mods/` folder:

- `fabric-api-0.141.7+1.21.11.jar`
- `voicesorcery-0.1.3.jar`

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
  "maxActiveStatuses": 256
}
```

One active cast per player is enforced unconditionally. Split only applies to Flick, spawns at most two child projectiles that never re-split, and every impact/area check evaluates at most the candidate cap. `maxBleedStacksPerTarget` is clamped to `1..8` (hard cap `8`) and `maxActiveStatuses` to `1..512` (hard cap `512`).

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
- v0.1.2 spell power (preserved in v0.1.3): `balance.wandPower.apprentice` defaults to damage `0.875` / control `1.00`; `balance.wandPower.adept` defaults to `2.00` / `1.50`; focus bonuses default to `+0.35` damage and `+0.10` control per focus point (size dial levels, a Rank 1 mutation, and Split; capped at 4; range/Form/Effect words do not add focus). Ward absorption and duration, Ember/Gale/Rime/Shock/Rend damage and control, and Split child power (`0.6×` applied once) all derive from the cast-time power.
- Effect defaults: Ember direct damage `8.0`, fire ticks `80`, Cinder bonus `40`, stacked-burn cap `emberMaxFireTicks` `240`; Flare radius bonus `1`; Gale horizontal `2.0`, upward `0.35`, Gust `1.35×`, Updraft `+0.45`; Rime cold damage `2.0`, slow `80` ticks, freeze `60` ticks, `rimeSlowAmplifier` `0`, Deep Chill `+40` slow ticks and `+30` freeze ticks (`deepChillBonusFreezeTicks`), Frostbite `+3.0` cold damage only when the target already had Slowness or freeze ticks before the hit; Ward absorption `4` HP, duration `100` ticks (scaled duration clamps to the existing 1200-tick ceiling).
- Shock/Rend defaults: `shockDamage` `10.0`, `overloadDamageMultiplier` `1.6`, `shockChainRange` `6.0`, `shockChainMaxJumps` `2` (`0..4`), `shockChainFalloff` `0.65` (`0.1..1.0`); `rendDamage` `5.0`, `rendBleedDamagePerStack` `0.75`, `rendBleedIntervalTicks` `20` (`10..100`), `rendBleedDurationTicks` `100` (`20..600`), `rendBleedMaxDurationTicks` `200` (`20..1200`, raised to at least the base duration), `deepCutBleedMultiplier` `1.5` (`1.0..3.0`), `deepCutBonusDurationTicks` `20`, `sunderArmorReduction` `0.25` (`0.0..0.8`), `sunderDurationTicks` `120` (`20..1200`). Rime/Shock/Rend scaled control durations clamp to the existing 1200-tick ceiling.
- New v0.1.2/v0.1.3 fields are clamped safely if invalid (`wandPower` multipliers `[0.1, 10.0]`, focus coefficients `[0.0, 2.0]`, `emberMaxFireTicks` `[20, 600]`, shock/rend ranges above). `frostbiteBonusDamage` keeps its field name and numeric override but **v0.1.3 semantics are conditional**: it now applies only to targets already slowed or frozen before the hit (previously it was unconditional Rime bonus damage). Old config files that set `frostbiteBonusDamage` keep the numeric override under the new conditional rule; remove or lower it if expecting the old unconditional `+3.0` behavior.
- Word weights, dial surcharges, Aether/channel/cooldown formulas, form cooldown bases, effect tuning, Ward duration/absorption, Blink distances, Split child potency/lifetime/spread, damage-delay internals (`5 + floor(damage * 2.5)` ticks, 5-tick internal cooldown, +40-tick cap), and Aether regen (`6/s` after 1 s, refreshed on cast completion) are all overridable in `balance` and `spells`; the defaults include the v0.2 playtest balance pass.
- **Config regeneration caveat:** v0.1.2/v0.1.3 add fields additively and preserve existing custom `server.json` values on load (schema stays version `1`). Existing configs therefore keep old overrides, especially low playtest values such as Ember `4.0`, Rime `1.0`, or Gale `0.8`, which can make spells feel unchanged; old configs lack the new Shock/Rend/bleed/Sunder fields, which arrive from defaults automatically. To receive the v0.1.3 defaults, back up `config/voicesorcery/server.json`, delete it, and restart the server (or let `/voicesorcery reload` regenerate a clean file after removal); player saves, codex pages, and forged Rime pages require no schema migration. Do not edit `run/config` from source/tests; local selftest verification uses generated defaults or a deliberate backup-and-regenerate step.
- Spell casting never places blocks, breaks blocks, or loads chunks; Ember ignites entities only. No permanent terrain changes are possible; combat statuses are server-memory only and Sunder's armor modifier is transient.

## 5. Permissions and commands

VoiceSorcery registers commands under `/voicesorcery`:

| Command | Permission | Notes |
|---|---|---|
| `/voicesorcery reload` | Operator (permission level 2 / gamemaster) | Reloads `config/voicesorcery/server.json`; available regardless of `debugCommandsEnabled`. |
| `/voicesorcery debug ...` | Operator (gamemaster) **and** `debugCommandsEnabled: true` | Debug state/inspection, debug loop commands, selftests, and the stress command. Disabled by default for release. |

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
python3 scripts/phase7-stress.py 30 8            # quick 8-caster stress gate (Shock/Rend rotation + status checks)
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
- **Spells feel weak after updating:** check for an existing `config/voicesorcery/server.json` with old low Ember/Gale/Rime playtest overrides; back it up, delete it, and restart to regenerate the v0.1.3 defaults. Frostbite's `frostbiteBonusDamage` override is now conditional on pre-existing control. Also confirm clients and servers run the same mod version (`0.1.3`); v0.1.2's `ForgePreviewS2C` power fields remain required on both sides.
- **Verbose mod diagnostics:** the dev `runServer` configuration loads Spark for profiling; Spark is not shipped in `voicesorcery-0.1.3.jar` and is not needed on a friends' server.

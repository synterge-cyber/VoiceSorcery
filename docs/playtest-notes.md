# VoiceSorcery — Playtest Notes (v0.1.0)

> **Historical notes.** The v0.2 voice sections below describe the old local
> MFCC/DTW and whisper-jni engines, sample enrollment, local profiles, and
> similarity thresholds. Those systems have been removed. For the current
> host-side recognizer, real-word spoken names, exact matching, and dynamic
> voice latency compensation, see [`docs/voice-engine.md`](voice-engine.md).
> The current game still has the playtest questions above those sections worth
> revisiting with friends.

This file records the Phase 7 friend playtest plan, questions, and observations. The build environment for v0.1 had no human testers or physical microphones available; the automated/server-side matrix and headless checks are recorded in [`docs/test-report.md`](docs/test-report.md), while the human playtest below remains a manual follow-up to run with 2–4 friends on the dedicated server.

## Session setup checklist

- [ ] Fresh dedicated Fabric 1.21.11 server with Fabric API and `voicesorcery-0.1.0.jar`; two or more clients connected.
- [ ] Each player starts with no progress; craft Apprentice's Wand and Arcane Table from the vanilla recipes.
- [ ] Note start time when each player joins. Observe without leading; only answer direct questions after the first attempt if stuck.
- [ ] Record time to first real cast and time to first Adept evolution for each player.
- [ ] Capture voice match attempts (success, not heard, ambiguous, re-record needed) and whether players chose voice or keyboard.
- [ ] Note any confusing UI step/term, any dominant combo/tactic, and any bug or crash (attach log excerpt).

## Questions to ask after play

- Did you understand why a spell cost what it did before you cast it?
- Did you speak more or use the keyboard more, and why?
- Did a failed recognition feel fair? Did you know it failed for free?
- Did any spell or mutation feel obviously mandatory?
- Did you feel that a keyboard user was at a disadvantage or an advantage?
- What did you try to build that the Words would not let you build?
- Did you want to re-record your spell names or add a second spell quickly?

## v0.1.3 damage-diversity manual checklist

Automated coverage is recorded in PROGRESS.md and `scripts/phase8-selftest.py`; the following client/play checks still need a human session with a real world and mobs:

- [ ] Fire-immune target (for example blaze/magma cube): Flick + Ember shows the `Immune!` action-bar line and a small nearby cue, deals zero damage, and never sets it alight.
- [ ] Same fire-immune target dies at a competitive rate to Flick + Shock, Flick + Rend (impact + bleed ticks), and Flick + Rime (cold damage, Slow/Freeze).
- [ ] Rime baseline: Slow + Freeze are visible; Deep Chill extends both (Slow +2 s, Freeze +1.5 s); Frostbite shows no bonus on a fresh target and adds +3 cold damage only after the target is already slowed or frozen (including another caster's Slow/Freeze).
- [ ] Shock: instant non-fire burst with no lingering burn/bleed/slow; Chain jumps to up to 2 nearby targets with visible falloff and never jumps from area/jumped targets; Overload boosts only the primary hit and does not chain.
- [ ] Rend: repeated hits stack bleed (up to `maxBleedStacksPerTarget`), pulses tick on cadence, Deep Cut strengthens/extends bleed, and Sunder visibly lowers armored targets' armor for 6 s then restores it; bleed and Sunder end cleanly when the target dies, unloads, or the caster logs out.
- [ ] Armored target: direct Rend/Ember/Rime impact is mitigated and shows `Resisted` while Shock bypasses armor and deals full damage; Resistance effect on a target shows `Resisted` for non-bypassing Shock.
- [ ] Research tab lists all 5 recipes (Rime, Split, Blink, Shock, Rend) with parents/materials in the scroll viewport; Shock/Rend learn and forge normally.
- [ ] Grimoire offers both mutations for Shock (Chain/Overload) and Rend (Deep Cut/Sunder) only after 2/3 trials; Weight caps apply on Apprentice and unlock on Adept as expected.
- [ ] Forge preview summaries mention Rime cold/Deep Chill/Frostbite shatter, instant Shock/Chain/Overload, and Rend bleed/Deep Cut/Sunder; Word chips/mutation cards wrap/scroll without overlap at `320×240`, `427×240`, `640×360`, `854×480`, and `1280×720` at multiple GUI scales.
- [ ] Spoken names `shock`, `rend`, `chain`, `overload`, `deep`, `cut`, and `sunder` are accepted in spoken-name setup alongside the existing vocabulary; Shock/Rend pages are keyboard- and voice-castable.
- [ ] Old forged Ember/Gale/Rime pages (including Split/Rime mutations) load and cast without migration or signature changes beyond Rime's intentional behavior rework; old `server.json` values load additively and a regenerated config shows v0.1.3 defaults.
- [ ] Dedicated server with two clients: spells, statuses, and cleanup never crash; no client-only class loads server-side; `/voicesorcery reload` applies config changes.

## v0.1.4 delivery-and-modifiers manual checklist

Automated coverage is recorded in PROGRESS.md, `docs/test-report.md`, and `scripts/phase9-selftest.py`; the following client/play checks still need a human session with a real world and mobs:

- [ ] Research tab lists all 11 recipes (Rime, Split, Blink, Shock, Rend, Beam, Cone, Quake, Chain, Pierce, Detonate) with correct parents/materials in the scroll viewport; new Words learn and forge normally, and spoken names `beam`, `cone`, `quake`, `pierce`, `detonate`, `aftershock`, and `concussion` are accepted (while `chain` remains accepted for both the existing mutation vocabulary and the new Modifier).
- [ ] Beam geometry: casting with Flick/Beam + each Effect hits the first eligible target in ray order only; a solid wall or unloaded-chunk edge stops the ray without loading chunks; entering/reloading an area near the ray edge never causes a chunk-load hitch; Beam + Pierce hits up to the configured target cap in ray order with visible `pierceFalloff` falloff and stops at the first solid block.
- [ ] Cone geometry: nearest eligible target in the cone is primary; targets outside the range/half-angle or behind a wall are skipped; the Cone target cap is respected with many mobs; Flare on Ember visibly widens the Cone sector; Cone + Gale pushes a group and Cone + Quake pulses from the nearest target/forward point.
- [ ] Forge dials for Beam (range + size) and Cone (range + size) enable/disable as expected; Forge modifier chips allow selecting up to two modifiers from Split/Chain/Pierce/Detonate and show localized errors for an incompatible Form/Modifier, a third modifier, or conflicts (`Split` + `Chain`/`Pierce`/`Detonate`, Shock `shock_chain` mutation + `Chain` modifier). Split remains Flick-only and behaves exactly as in v0.1.3.
- [ ] Quake outcomes: physical `voicesorcery:quake` damage is mitigated by armor and Resistance, fire-immune mobs take normal Quake damage, knockback is heavy and stagger applies Slowness without shortening or weakening an existing longer/stronger Rime slow; Quake pulse fires once per cast on Flick/Beam/Cone/Ward/Blink and does not double-run generic area bursts.
- [ ] Quake knockback is light: a Quake hit barely displaces a target compared with Gale/Gust (same Form, control power), and lacks the old heavy launch feel.
- [ ] Quake mutations: Aftershock first pulls nearby targets toward the impact point (~1 s delay), then after `4` ticks emits its delayed second pulse at 60% potency that can hit the same targets again; it is bounded by `maxPendingAftershocks`, cancels on caster death/logout/unload/server stop/reset, and never chains/detonates/re-schedules. Concussion extends stagger and applies Weakness (disabling enemy attacks) while preserving any stronger/longer existing Slowness or Weakness (for example Rime control).
- [ ] Modifier combinations: Chain hops deterministically to nearest visible targets with per-hop falloff, excludes targets already hit in the same delivery (including Pierce/Detonate/Quake-pulse/Cone targets), and never recurses; Pierce extra targets are non-primary; Detonate bursts at Beam/Ward/Blink/Flick impact, excludes initial hits, and stacks additively with Flare radius up to `maxAreaRadius` without creating a second burst on Quake pages. Shock Overload boosts only the primary hit; the old `shock_chain` mutation still behaves exactly as in v0.1.3 and is displayed as "Shock Chain" to distinguish it from the `Chain` modifier.
- [ ] Forge preview shows the new target-count, area-footprint, and nominal total-damage metric line for representative pages (e.g. plain Flick+Ember, Cone, Flick+Ember+Pierce, +Chain, Quake+Aftershock, Blink size 0/Detonate) and matches observed behavior; all preview text wraps without overflow at `320×240`, `427×240`, `640×360`, `854×480`, `1280×720`, and `1920×1080` at multiple GUI scales, including the 15-Word Forge chip grid and multi-modifier selection after the 560 px breakpoint.
- [ ] Old v0.1.3 pages (including Ember+Flare, Flick+Split, Shock+Chain mutation, and Rime/Rend mutations) load without migration or signature changes and cast identically; old `server.json` values load additively and a regenerated config shows v0.1.4 defaults (Beam/Cone cooldowns, Quake/Chain/Pierce/Detonate fields and caps).
- [ ] Dedicated server with two clients: Beam/Cone/Quake/modifier casts, Aftershock pulses, and statuses never crash; no client-only class loads server-side; `/voicesorcery reload` applies config changes and pending pulses clear cleanly on logout/reset.

## v0.1.5 composable-core manual/debug checklist

Automated coverage is recorded in PROGRESS.md, `docs/test-report.md`, `scripts/phase10-selftest.py`, and updated `scripts/phase7-stress.py`; these checks are the manual follow-up for operators/testers with a real client session:

- [ ] Legacy regression sweep: representative schema-1 pages across all 5 Forms, 6 Effects, 4 Modifiers, and 12 mutations retain v0.1.4 damage/control/status/cooldown/trial behavior and unchanged canonical JSON/signature in debug/table output; old pages load and cast after upgrading without migration.
- [ ] Enable `debugCommandsEnabled`, then run `/voicesorcery debug program list`, `inspect zone_enter`, `validate` (all valid fixtures report valid and negative fixtures report their expected error codes), and `cast beam_pierce` / `cast zone_enter` (server-side graph casts work and diagnostics show bounded instances/anchors/triggers/tasks).
- [ ] Inspect `inspect` output for cost/preview/budget fields: health toll and floor rejection, explicit Aether/cooldown/charge-time, repeat/duration/task counts, and caps resolved from `server.json`.
- [ ] Runtime timeline/trigger smoke: Charge/Delay/Repeat/Persist ordering, Zone/Aura/Skyfall/Projectile/Beam/Cone/Teleport behavior, ON_ENTER newly-entered firing, EACH_TICK pulse bounds, ON_EXPIRY only on normal expiry (not cancel/cleanup), ON_DAMAGE_TAKEN Ward-style consumption, and ON_IMPACT trigger firing.
- [ ] Lifecycle cleanup smoke: cast persistent zones/auras then test owner death, logout/disconnect, entity/chunk unload, world unload/server stop/reset, cancellation, and normal expiry; `/voicesorcery debug state` and diagnostics must show zero leaked cast instances, persistent emitters, active triggers, scheduled tasks, projectiles, statuses, and pending pulses. Confirm no chunk loads/block changes/client classes during graph runtime.
- [ ] Stress: `python3 scripts/phase7-stress.py 30 8` passes legacy + schema-2 graph rotation, reports `graphCasts>0`, stays within instance/emitter/trigger/task/tick caps, and drains to zero.

## v0.2.0 Spellcraft manual/debug checklist

Automated coverage is recorded in `PROGRESS.md`, `docs/test-report.md`, and `scripts/phase11-selftest.py`; these checks are the manual follow-up for operators/testers with a real client session:

- [ ] **New vocabulary and Forms:** Research shows all 16 recipes with correct parents/materials; Aura, Zone, Sigil, Skyfall, and Vortex + both mutations (Collapse, Crush) appear in simple Forge, Advanced Forge, previews, localization, trials, and spoken-name vocabulary (`aura`, `zone`, `sigil`, `skyfall`, `volley`, `vortex`, `collapse`, `crush`). Simple Forge Aura/Zone/Sigil/Skyfall pages preview charge/duration/advisory budgets and cast with expected persistent/trap/volley behavior. Vortex pulls deterministically toward the center without damage; Collapse widens/strengthens with a little vertical pull; Crush deals physical impact damage + stagger only when targets are displaced at least 1 block; high knockback resistance reduces displacement; Zone/Vortex, Rime/Gale layering, and Quake/Vortex ordering feel distinct.
- [ ] **Advanced Forge UI:** Tab 7 (`Advanced`) is locked with clear Adept+ requirements for an Apprentice (simple Forge unchanged); with an Adept's Wand it shows templates, name field, full preview card, node cards, add-node pickers, typed NUMBER/INTEGER steppers, BOOLEAN/STRING/Word/mutation cycle controls, remove/duplicate/set-entry, explicit parent+port+child edge editor with add/remove feedback, share-code import/export clipboard, and a server-gated Inscribe button. Select Fire Dart, Charged Beam, Meteor Storm, and a starter template, edit parameters/edges, import a `VS2-` code, export/copy it, and verify the preview errors/budget/Shout/trials/share code update from the server. Confirm layouts scroll without overflow at `320×240`, `427×240`, `640×360`, `854×480`, `1280×720`, and `1920×1080` at multiple GUI scales, including long node/parameter/error lists; malformed/oversized/stale/noncanonical/unknown-word drafts are rejected without changing pages or costs.
- [ ] **Graph page lifecycle and codex:** Inscribe a graph page with an Adept or Master's wand, confirm it appears in Grimoire/Codex with graph metadata, budgets, required tier, trials, share code, and Copy code; rename, attune/detach, record/change spoken name, delete/forget, re-inscribe from Codex (1 paper, no Aether), save/reload/relog, and cast by keyboard and voice. Confirm the mutation buttons are hidden for graph pages and `rules_version=0` legacy debug pages show the re-inscribe warning and cannot be player-cast until re-inscribed.
- [ ] **Proficiency budgets and Master's Wand:** Confirm Apprentice/Adept/Master's complexity & power previews match formulas (tier bases `10/20/36`, `8/16/28`; +1 complexity per researched non-starter Word up to 8; +2 power per completed-trial page up to 4; Charge/Toll allowances). Charged Beam/Seeking Arc/Cluster Shard/Tempest Cone inscribe on Adept; Meteor Storm/Toll Sanctum/Frost Trap/Vortex Crucible/Thorn Ward require Master's and reject on Adept; casting a stored Master's page on Adept revalidates/rejects without deleting it. On a fresh player with an Adept's Wand, verify upgrade failures (`not_adept`, `deed_required` until a page has 2 completed trials, `insufficient_materials` until 1 Nether Star + 2 Ender Eyes exist) leave state untouched; successful upgrade consumes exactly those materials, replaces the main-hand wand with Master's Wand, updates caps to Weight 14/Aether 240/6 attuned/Rank 1, and keeps damage flat 1.00× with control 1.50×. Upgrade UI buttons/cards work at all supported sizes.
- [ ] **Shout keyboard/voice:** Rebind/check `key.voicesorcery.shout` (default Left Shift); hold it before/during a right-click channel or use Voice Settings explicit toggle. Keyboard and voice casts show exact normal vs Shout Aether/cooldown/channel/geometry/mode in preview/HUD, charge the Shout cost once at completion, and reject `shout_cost_unavailable` when the extra Aether disappears before completion (no charge/cooldown/session) or `shout_unsupported` for Blink/non-geometric Ward/trigger-only programs. Shout widens projectile/beam/cone/zone/sigil/aura/skyfall geometry and Gale/Quake/Vortex force without increasing damage/potency/status duration or target counts beyond caps. Voice still matches the spoken page name exactly without requiring loudness; no map/waypoint/player-position reveal appears.
- [ ] **Reference compositions/negative behavior:** Every template (9 required + 2 starters) builds/edits/saves/loads/shares/inscribes and previews full cost/budget/Shout/trials/signature; Embedded Trail is intentionally absent/deferred. Effect substitution across all 7 Effects changes compiled ops/signature/metrics only as expected; synthetic non-reference graphs and negative fixtures (cycle, persist/expiry loop, invalid `ON_ENTER`/`ON_EXPIRY`/`EACH_TICK`/`ON_IMPACT`, bad Seek/Sigil, over-cap/over-budget/ownership/Shout errors, malformed/oversized codes) reject before execution.
- [ ] **Compatibility and lifecycle:** Old simple v0.1.4 pages (including modals/mutations/cantrip) and v0.1.5 debug graph pages load with unchanged schema-1 JSON/signatures; old `server.json` custom values are preserved additively (back up before regenerating defaults). Confirm dedicated server install has no client class loaded, no chunk loads/block mutation from spell runtime, and all persistent anchors/triggers/tasks/projectiles/statuses/pulses drain to zero on death/logout/disconnect/entity+chunk+world unload/cancel/normal expiry/reset/server stop. Stress `python3 scripts/phase7-stress.py 30 8` and `--scenario multi_zone|beam_heavy|trigger_heavy` pass 23 checks each with zero leaks and bounded tick time.
- [ ] **LLM deferral check:** Confirm no LLM settings, API keys, prompt UI, external HTTP client, provider code, or runtime LLM call exist in the v0.2.0 jar/server; optional experimental LLM authoring is deferred to v0.2.1 behind ordinary schema-2 draft/validator/preview/confirm boundaries.

## v0.2.1 polish, Guided Forge, and host-local LLM manual checklist

Automated coverage is recorded in `PROGRESS.md`, `docs/test-report.md`, and the existing JUnit/dedicated-server gates; **manual checks below remain pending in this headless environment** (no display, real audio hardware, or running local model service):

- [ ] **Codex/Grimoire search/filter:** search by name, spoken name, effect (e.g. “rime”), and form (e.g. “sigil”); filter chips by Form/Effect and Type (Classic/Graph) or Attunement (Attuned/Unattuned); verify result count, Clear filters, empty state, `Ctrl+F`/`/` focus, query-clearing `Esc` then second `Esc` closes, focus/cursor preserved while typing and across a table sync refresh, scroll resets only on query/filter change, and card actions target the right entry at `320×240`, `427×240`, `640×360`, `854×480`, `1280×720`, `1920×1080` and multiple GUI scales.
- [ ] **Master's Wand:** hotbar/inventory/item frame/first- and third-person hand distinguish Master's from Adept/Apprentice; glint is subtle and doesn't obscure the crystal; upgrade still yields the same item and gameplay values.
- [ ] **Research/Advanced requirements:** every Research recipe card shows a clear Word description before/after research and wraps/scrolls at minimum size; Adept holding Adept's Wand against a Master's-only template shows the Master's message (not Adept text), names missing Words and Research hint, badges show tier/missing Words before load, loading still allows inspection, and Inscribe primary blocker/disabled reason matches structured preview fields. Research missing Words and re-preview to confirm the list clears.
- [ ] **Voice Settings/OpenAL (real hardware):** friendly OpenAL device names (prefix stripped), Automatic/default, Refresh, live test meter/waveform and pass/silence/error readables, switching device while voice active/test restarts cleanly, unplug/fallback notice + retry on refresh, legacy `client.json` migration, Java Sound fallback if OpenAL unavailable, no overlapping text/help at small scales, fixed Close footer, Spoken Names count/action.
- [ ] **Contextual HUD:** idle hidden; mode/page/Shout toast fades; voice listening prompt; channel/delayed bar + Shout extra cost only while active; completed cast shows cooldown bar for the actual cast page (switch selected page mid-cooldown and confirm it stays on cast page), disappears at zero; cancel/reject warning expires; Aether only during cast/brief change; F1/hideGui, death/leave/world change clears; `hudMode: "ALWAYS_COMPACT"` shows compact lines without old large panel.
- [ ] **Form visuals:** Sigil arm/breath/trigger/expire; Zone start/bands/ambient/pulse waves/end; Skyfall marker/omen/descending impacts/end; Beam actual origin→endpoint alignment + effect-specific styles (Ember/Rime/Shock/Gale/Quake/Vortex); Cone actual aim/range/half-angle/fill/impacts; FULL/REDUCED/OFF detail; multi-caster/other clients see nearby visuals; cleanup on dimension change/death/disconnect; acceptable performance with multiple active forms; Aura visuals unchanged.
- [ ] **Guided/Expert:** Advanced tab opens Guided; every recipe/preset loads with description/tier/missing-Word badges and plain-language knobs (conditional knobs clear, no raw IDs/ports); name validation + server preview errors/live summary; Guided→Expert shows same draft; unedited round-trip returns Guided; Expert edit/import/template marks custom graph, shows notice, no silent rewrite, confirmation-gated Start over; share-code import/export custom/Expert; Inscribe/cast/relog produce identical stored page behavior; layouts at all supported sizes.
- [ ] **Host-local LLM:** with model service stopped on 9935, GUIDED shows quiet offline state/disabled Generate and manual builder works; with OpenAI-compatible service running on server host (e.g. `GET /v1/models`, `POST /v1/chat/completions`), test simple, ambiguous, complex, and impossible prompts; multiple candidate cards with assumptions/“Not supported” notes; select/edit/switch Expert/Inscribe normally; Cancel/slow/timeout and two-player queue/busy behavior; `/voicesorcery reload`, `enabled:false`, endpoint/model changes; no client config/direct client HTTP calls, no auto-inscribe, no prompt/secret logging. Record real local model and hardware checks explicitly when run.

## Observations / notes

_No human playtest session has been run yet (headless build environment). Record per-player times, quotes, and findings here during the manual session, then add any larger changes as v0.2 candidates in the Decision Log rather than pulling them into v0.1._

| Player | Time to join | Time to first real cast | Time to first evolution / Adept | Preferred input | Notes |
|---|---:|---:|---:|---|---|
| | | | | | |
| | | | | | |

### v0.2 balance pass observations

The build/test environment is still headless, so real-client timing and feel remain a manual follow-up. Automated checks from the v0.2 base-spell balance pass record:

- **Flick + Ember (base, Apprentice):** Weight 3, Aether 15, channel 19 ticks (0.95 s), cooldown 35 ticks (1.75 s); expected hit 5 direct + 80 burn ticks (4 over time) = 9 HP. Under the default Aether pool the 30 s simulation completes 9 casts for 75 total damage (~2.5 DPS) vs wooden sword 6.4 DPS, and a 20 HP zombie dies in 3 casts. This is roughly level with base Flick + Rend (5 direct + 0.75 bleed per stack per 20 ticks, 8.75 nominal single-stack total), which also kills the same zombie in 3 casts; Rend pulls ahead in longer fights as bleed stacks.
- **Aether economy:** 100 Aether pool, `5 × Weight` cast cost, and `4/s` regen after a `40`-tick (`2 s`) completion delay. Even ignoring the regen delay, a full cooldown cycle regenerates less than one cast's cost (for example 10.8 max regen vs 15 cost on base Flick + Ember), so continuous casting drains the pool below half and cannot self-sustain.
- **Damage scaling:** default direct damage is flat `1.0×` for both wand tiers and zero focus damage bonus. A basic Shock is 10 damage (5 hearts) at Apprentice or Adept, not the old Adept `2.0×` 20-damage zombie one-shot; Overload raises only the primary hit to 16. Ember direct damage is `5.0` (down from `8.0`) so base Flick + Ember matches base Flick + Rend's basic kill pace instead of outclassing it. Rime direct cold damage is `4.0` (up from `2.0`) so the control Effect contributes meaningful damage without changing its slow/freeze durations; Frostbite remains `+3` only on already-controlled targets. Tier/focus progression raises control, Weight/Aether capacity, and attuned pages, while mutations/combinations provide distinct effects.
- **Gale knockback:** Configured 2.0 horizontal / 0.35 upward; dedicated-server self-tests assert a single cast moves a zombie on flat ground within the 3–4 block target for Flick, Ward and Blink delivery. Gust raises horizontal by 35% and Updraft adds 0.45 lift.
- **Rime:** 4 cold damage (2 hearts), Slowness I for 4 s, 60 freeze ticks; Deep Chill adds 2 s slow + 1.5 s freeze; Frostbite adds 3 cold damage only to targets already slowed or frozen (7 total on a controlled target). Slow/Freeze durations are unchanged by the damage value. Base Apprentice Flick + Rime now kills a 20 HP zombie in 5 casts (~11.8 s) instead of failing to kill within 30 s at the old 2 damage, while remaining slower than Flick + Ember/Rend (3 casts) and Flick + Shock (2 casts).

- [ ] Manual check (to run with a client): time-to-kill a zombie with Flick + Ember vs a wooden sword and record Gust/Gale displacement by eye.

### v0.2 voice recognition reliability notes

Phase 5 replaces the global-threshold/mean-distance rules with per-profile adaptive thresholds (`intra * 2.0 + 2.0 + (base - 8.0)`, clamped to 4.0–16.0), qualification-aware ambiguity (`AMBIGUITY_MARGIN_RATIO = 0.08` of the best profile's threshold), a simulated-cast conflict check during enrollment, and wider VAD pre-roll/hangover (160 ms / 440 ms). Engine version is now `1.2`; v0.1 `1.1` profiles are reported as incompatible and need re-recording once.

Automated checks (headless, synthetic audio):

- Distinct 440 Hz vs 480 Hz tones enroll without conflict even though the old mean-profile distance (~4.98) sat under the old 6.0 conflict cutoff.
- Near-duplicate tones still conflict with the existing profile's id/name and leave the store untouched.
- A query near profile A with an unrelated/low-quality profile B returns MATCH A (B does not qualify under its own threshold); a query between two qualifying similar profiles returns AMBIGUOUS.
- An inconsistent newest enrollment sample keeps the prior two samples and a valid retry completes the profile.
- Profiles saved with engine version `1.1` report incompatible; new profiles save `1.2` and reload as compatible.
- VAD constants are asserted at 22 hangover frames (~440 ms) and 8 pre-roll frames (~160 ms) on 320-sample (20 ms) frames.

Manual validation checklist (to run with a real microphone and client; record debug `Voice match` distance/threshold lines for each):

- [ ] Record the user's failing cases: "Ice Blink", an invented word such as "Voltrak", and two deliberately similar phrases (for example "Gale Blink" vs "Ice Blink").
- [ ] Run 10 cast attempts per phrase; note first-attempt matches, ambiguous/no-match outcomes, and attach the debug lines with best/second distances and profile thresholds.
- [ ] Confirm unrelated phrases enroll without false conflict and that a deliberately near-duplicate phrase still conflicts naming the existing spell.
- [ ] If synthetic checks pass but real-mic matching still fails, tune the adaptive formula constants in `PhraseEngine` / `TemplatePhraseMatcher` rather than adding a new engine.

### v0.2 Whisper.cpp evaluation spike (Phase 6 decision gate)

Completed 2026-12-19 as an isolated spike under `spikes/whisper/` with no mod build/source/native/model changes; full methodology, datasets, per-category/threshold tables, and raw JSON are in [`spikes/whisper/results/summary.md`](../spikes/whisper/results/summary.md). **Decision: keep the template matcher as default; do not adopt whisper.cpp in v0.2 and do not propose shipping it now.** Synthetic extended corpus (Phase 1 10 phrases/2 voices + `Voltrak`, `Ice Blink`/`Gale Blink`, `Pluie de feu`, `Hollow Crown`, + 20 negative windows; 360 negative windows total), `ggml-base.en-q5_1` on 4 CPU threads:

- **Template Phase 5 baseline:** 45/45 clean and 45/45 noisy matches, median end-to-end latency 468/403 ms (compute 1.9 ms), 8.89 false accepts/100 (32/360). Official Phase 1 reference (fixed threshold 8.0, 300 ms hangover) was 30/30 clean, 26/30 noisy, 335/281 ms, 1.00/100; the Phase 5 adaptive thresholds + 440 ms hangover introduced separate false-accept/latency findings to revisit.
- **Whisper text + fuzzy match:** 55.6% clean / 48.9% noisy, 0.56 false accepts/100 at best accuracy-compatible threshold, ~620 ms compute; invented/short words mangled (`Voltrak` → "Vault track").
- **Whisper text + `initial_prompt`:** 84.4% clean / 86.7% noisy, but minimum false accepts 2.22/100 (near-misses decode exactly: "Voltrack" → "Voltrak", "Ice Wink" → "Ice Blink"); fails accuracy and false-accept targets.
- **Whisper encoder embeddings:** mean cosine 57.8%/51.1% clean/noisy (0.28/100 at 0.935); banded DTW 80.0%/57.8% (0.83/100 at ≤0.63), or 91.1%/80.0% at ≤0.70 but 1.11/100; no threshold meets both targets.
- **Latency/packaging:** Whisper ~1.1 s end-to-end after speech end (440 ms VAD + ~620 ms compute; target ≤350 ms), 59.7 MB model, ~105 MB native RSS, per-platform native library/JNA binding and model download needed; template has no models/natives. Target gate unmet and no user approval for a model-download/optional-engine design.

Any future adoption must stay behind `PhraseMatcher` with automatic template fallback and local-only audio/profiles, and resolve latency, false accepts on near-misses, invented-word handling, and packaging/approval.

### v0.2 candidates from playtest

_None recorded yet — populate after the manual session._

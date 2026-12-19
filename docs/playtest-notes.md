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

## Observations / notes

_No human playtest session has been run yet (headless build environment). Record per-player times, quotes, and findings here during the manual session, then add any larger changes as v0.2 candidates in the Decision Log rather than pulling them into v0.1._

| Player | Time to join | Time to first real cast | Time to first evolution / Adept | Preferred input | Notes |
|---|---:|---:|---:|---|---|
| | | | | | |
| | | | | | |

### v0.2 balance pass observations

The build/test environment is still headless, so real-client timing and feel remain a manual follow-up. Automated checks from the v0.2 base-spell balance pass record:

- **Flick + Ember (base, Apprentice):** Weight 3, Aether 6, channel 16 ticks (0.8 s), cooldown 32 ticks (1.6 s); expected hit 8 direct + 4 burn = 12 HP. Ideal 30 s cadence sustains about 5.0–5.2 DPS vs wooden sword 6.4 DPS, and a 20 HP zombie dies in 2 hits from first cast completion in about 2.4 s.
- **Aether economy:** 100 Aether pool with 6/s regen after a 20-tick completion delay never reaches 0 during continuous ideal Flick + Ember casting (regen runs during the channel/cooldown gap).
- **Gale knockback:** Configured 2.0 horizontal / 0.35 upward; dedicated-server self-tests assert a single cast moves a zombie on flat ground within the 3–4 block target for Flick, Ward and Blink delivery. Gust raises horizontal by 35% and Updraft adds 0.45 lift.
- **Rime:** 2 cold damage, Slowness I for 4 s, 60 freeze ticks; Deep Chill adds 2 s slow + 1.5 s freeze; Frostbite adds 3 cold damage only to targets already slowed or frozen.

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

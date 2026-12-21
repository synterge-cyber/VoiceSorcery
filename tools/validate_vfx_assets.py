#!/usr/bin/env python3
"""Offline validator for VoiceSorcery VFX effect profiles and mask assets (Phase 2).

Validates every JSON file under
  src/main/resources/assets/voicesorcery/spell_vfx/effects/
against the Effect JSON Contract in docs/vfx_spec.md:

- valid JSON (rejecting NaN/Infinity), exact schema fields and types
- exact expected Effect id set and locked weights
- #RRGGBB colors, pairwise distinct stops, bright-to-dark luminance order
- numeric shader / lighting / particle bounds from the spec
- referenced mask paths exist under textures/spells/masks/ and are 128x128
  8-bit single-channel grayscale ('L') PNGs
- particle ids in strict `namespace:path` form
- impact_sound resource id format (and existence in sounds.json when local)
- mutation accent map and #RRGGBB values matching the spec initial table

Exits non-zero if any check fails. Prints a concise pass summary.
"""

from __future__ import annotations

import json
import math
import re
import sys
from pathlib import Path

from PIL import Image, ImageChops

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/voicesorcery"
EFFECT_DIR = ASSETS / "spell_vfx/effects"
MASK_DIR_REL = "textures/spells/masks"
ALPHA_MASK_DIR_REL = "textures/spells/masks/alpha"
MASK_SIZE = (128, 128)

# Locked gameplay default weights from the spec.
EXPECTED_WEIGHTS = {
    "ember": 2,
    "gale": 2,
    "rime": 2,
    "shock": 3,
    "rend": 2,
    "quake": 3,
    "vortex": 3,
}

# Initial mutation accent values preserved from the legacy profiles.
EXPECTED_ACCENTS = {
    "ember": {"cinder": "#FFB347", "flare": "#FFE066"},
    "gale": {"gust": "#C8FFF0", "updraft": "#E0FFF8"},
    "rime": {"deep_chill": "#B8E8FF", "frostbite": "#DFF6FF"},
    "shock": {"shock_chain": "#FFF07A", "overload": "#FFF7B0"},
    "rend": {"deep_cut": "#FF8A9A", "sunder": "#FFC0C8"},
    "quake": {"aftershock": "#D9B878", "concussion": "#F0CC90"},
    "vortex": {"collapse": "#C79AFF", "crush": "#DBB8FF"},
}

REQUIRED_KEYS = {
    "schema", "id", "weight", "colors", "textures", "shader", "lighting", "particles",
}
OPTIONAL_KEYS = {"impact_sound", "mutation_accents"}

SHADER_BOUNDS = {
    "scroll_u": (-4.0, 4.0),
    "scroll_v": (-4.0, 4.0),
    "secondary_scroll_u": (-4.0, 4.0),
    "secondary_scroll_v": (-4.0, 4.0),
    "fresnel_power": (0.5, 8.0),
    "dissolve_sharpness": (0.5, 16.0),
    "vertex_jitter": (0.0, 0.25),
}

HEX_RE = re.compile(r"^#[0-9A-Fa-f]{6}$")
PARTICLE_RE = re.compile(r"^[a-z0-9_.-]+:[a-z0-9_./-]+$")
RESOURCE_RE = re.compile(r"^[a-z0-9_.-]+:[a-z0-9_./-]+$")
ACCENT_KEY_RE = re.compile(r"^[a-z0-9_]+$")


class CheckFailure(Exception):
    """Raised for a single asset violation."""


def fail(message: str) -> None:
    raise CheckFailure(message)


def is_number(value) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def is_int(value) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def require_object(value, label: str) -> dict:
    if not isinstance(value, dict):
        fail(f"{label} must be an object")
    return value


def require_exact_keys(obj: dict, expected: set[str], label: str) -> None:
    missing = sorted(expected - obj.keys())
    extra = sorted(obj.keys() - expected)
    if missing:
        fail(f"{label} missing field(s): {', '.join(missing)}")
    if extra:
        fail(f"{label} has unexpected field(s): {', '.join(extra)}")


def parse_hex(value, label: str) -> tuple[int, int, int]:
    if not isinstance(value, str) or not HEX_RE.match(value):
        fail(f"{label} must be #RRGGBB, got {value!r}")
    return int(value[1:3], 16), int(value[3:5], 16), int(value[5:7], 16)


def luma(rgb: tuple[int, int, int]) -> float:
    r, g, b = rgb
    return (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0


def load_sound_keys() -> set[str] | None:
    path = ASSETS / "sounds.json"
    if not path.exists():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    if not isinstance(data, dict):
        return None
    return {f"voicesorcery:{key}" for key in data.keys()}


def validate_mask_path(path_value, expected: str, label: str, errors: list[str]) -> None:
    if not isinstance(path_value, str) or not path_value:
        errors.append(f"{label} must be a non-empty string")
        return
    if path_value != expected:
        errors.append(f"{label} must be {expected!r}, got {path_value!r}")
    if not path_value.startswith(MASK_DIR_REL + "/"):
        errors.append(f"{label} must live under {MASK_DIR_REL}/")
        return
    if ".." in Path(path_value).parts or path_value.startswith("/"):
        errors.append(f"{label} escapes the assets directory: {path_value!r}")
        return
    file_path = ASSETS / path_value
    if not file_path.is_file():
        errors.append(f"{label} references missing file: {path_value}")
        return
    try:
        with Image.open(file_path) as image:
            if image.format != "PNG":
                errors.append(f"{label} is not a PNG: {path_value} ({image.format})")
            if image.mode != "L":
                errors.append(f"{label} must be mode 'L' (8-bit grayscale), got {image.mode}")
            if image.size != MASK_SIZE:
                errors.append(f"{label} must be {MASK_SIZE[0]}x{MASK_SIZE[1]}, got {image.size}")
    except OSError as exc:
        errors.append(f"{label} could not be read as an image: {exc}")


def validate_effect(path: Path, sound_keys: set[str] | None) -> tuple[str, list[str]]:
    errors: list[str] = []
    stem = path.stem
    expected_id = stem
    effect_id = expected_id
    try:
        raw_text = path.read_text(encoding="utf-8")
    except OSError as exc:
        return stem, [f"cannot read file: {exc}"]

    def reject_constant(token: str):
        raise ValueError(f"non-finite JSON constant {token}")

    try:
        data = json.loads(raw_text, parse_constant=reject_constant)
    except (ValueError, json.JSONDecodeError) as exc:
        return stem, [f"invalid JSON: {exc}"]

    try:
        require_object(data, "root")
        require_exact_keys(data, REQUIRED_KEYS | (data.keys() & OPTIONAL_KEYS), "root")
        missing = sorted(REQUIRED_KEYS - data.keys())
        if missing:
            fail(f"root missing field(s): {', '.join(missing)}")
        extra = sorted(data.keys() - REQUIRED_KEYS - OPTIONAL_KEYS)
        if extra:
            fail(f"root has unexpected field(s): {', '.join(extra)}")

        if not is_int(data["schema"]) or data["schema"] != 1:
            fail(f"schema must be integer 1, got {data['schema']!r}")

        effect_id = data["id"]
        if not isinstance(effect_id, str) or not effect_id:
            fail(f"id must be a non-empty string, got {effect_id!r}")
        if effect_id != expected_id:
            fail(f"id {effect_id!r} does not match filename {expected_id!r}")
        if effect_id not in EXPECTED_WEIGHTS:
            fail(f"unexpected effect id {effect_id!r}")

        weight = data["weight"]
        if not is_int(weight):
            fail(f"weight must be an integer, got {weight!r}")
        if weight != EXPECTED_WEIGHTS[effect_id]:
            fail(f"weight must be {EXPECTED_WEIGHTS[effect_id]}, got {weight}")

        colors = require_object(data["colors"], "colors")
        require_exact_keys(colors, {"core", "mid", "edge"}, "colors")
        parsed_colors = {}
        for stop in ("core", "mid", "edge"):
            parsed_colors[stop] = parse_hex(colors[stop], f"colors.{stop}")
        if len(set(parsed_colors.values())) != 3:
            fail("colors.core/mid/edge must be pairwise distinct")
        luma_core = luma(parsed_colors["core"])
        luma_mid = luma(parsed_colors["mid"])
        luma_edge = luma(parsed_colors["edge"])
        if not (luma_core > luma_mid > luma_edge):
            fail(
                "colors must be ordered bright-to-dark "
                f"(core={luma_core:.3f}, mid={luma_mid:.3f}, edge={luma_edge:.3f})"
            )

        textures = require_object(data["textures"], "textures")
        require_exact_keys(textures, {"primary_mask", "secondary_mask"}, "textures")
        validate_mask_path(
            textures["primary_mask"],
            f"{MASK_DIR_REL}/{effect_id}_mask.png",
            "textures.primary_mask",
            errors,
        )
        validate_mask_path(
            textures["secondary_mask"],
            f"{MASK_DIR_REL}/{effect_id}_secondary.png",
            "textures.secondary_mask",
            errors,
        )

        shader = require_object(data["shader"], "shader")
        shader_keys = set(SHADER_BOUNDS) | {"additive"}
        require_exact_keys(shader, shader_keys, "shader")
        for name, (lo, hi) in SHADER_BOUNDS.items():
            value = shader[name]
            if not is_number(value) or not math.isfinite(value):
                fail(f"shader.{name} must be a finite number, got {value!r}")
            if not (lo <= value <= hi):
                fail(f"shader.{name} must be within [{lo}, {hi}], got {value}")
        if not isinstance(shader["additive"], bool):
            fail(f"shader.additive must be a boolean, got {shader['additive']!r}")

        lighting = require_object(data["lighting"], "lighting")
        require_exact_keys(lighting, {"dynamic_light_level"}, "lighting")
        level = lighting["dynamic_light_level"]
        if not is_int(level):
            fail(f"lighting.dynamic_light_level must be an integer, got {level!r}")
        if not (0 <= level <= 15):
            fail(f"lighting.dynamic_light_level must be within [0, 15], got {level}")

        particles = require_object(data["particles"], "particles")
        require_exact_keys(particles, {"ambient", "impact", "density_multiplier"}, "particles")
        for slot in ("ambient", "impact"):
            pid = particles[slot]
            if not isinstance(pid, str) or not pid:
                fail(f"particles.{slot} must be a non-empty particle id string")
            if not PARTICLE_RE.match(pid):
                fail(f"particles.{slot} must match namespace:path, got {pid!r}")
        density = particles["density_multiplier"]
        if not is_number(density) or not math.isfinite(density):
            fail(f"particles.density_multiplier must be a finite number, got {density!r}")
        if not (0.1 <= density <= 3.0):
            fail(f"particles.density_multiplier must be within [0.1, 3.0], got {density}")

        if "impact_sound" in data:
            sound = data["impact_sound"]
            if not isinstance(sound, str) or not RESOURCE_RE.match(sound):
                fail(f"impact_sound must match namespace:path, got {sound!r}")
            if sound_keys is not None and sound.startswith("voicesorcery:") and sound not in sound_keys:
                fail(f"impact_sound {sound!r} is not defined in sounds.json")

        accents = data.get("mutation_accents")
        if accents is not None:
            accents = require_object(accents, "mutation_accents")
            if not accents:
                fail("mutation_accents must not be empty when present")
            for key, value in accents.items():
                if not isinstance(key, str) or not ACCENT_KEY_RE.match(key):
                    fail(f"mutation_accents key must be a lowercase mutation path, got {key!r}")
                parse_hex(value, f"mutation_accents.{key}")
            expected_accents = EXPECTED_ACCENTS[effect_id]
            if set(accents.keys()) != set(expected_accents.keys()):
                fail(
                    "mutation_accents keys must match spec initial values: "
                    f"expected {sorted(expected_accents)}, got {sorted(accents.keys())}"
                )
            for key, expected_hex in expected_accents.items():
                if accents[key].upper() != expected_hex.upper():
                    fail(
                        f"mutation_accents.{key} must preserve {expected_hex}, "
                        f"got {accents[key]!r}"
                    )
        else:
            fail("mutation_accents is required for the 7 effect profiles")

    except CheckFailure as exc:
        errors.append(str(exc))

    return effect_id, errors


IRIS_LUMINANCE_CUTOFF = 90
IRIS_STREAK_ALPHA = 217  # round(255 * 0.85)


def load_effect_mid_core_colors() -> dict[str, tuple[tuple[int, int, int], tuple[int, int, int]]]:
    colors: dict[str, tuple[tuple[int, int, int], tuple[int, int, int]]] = {}
    for path in sorted(EFFECT_DIR.glob("*.json")):
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            effect_id = str(data["id"]).strip().lower()
            mid = parse_hex(data["colors"]["mid"], f"{path.name}.colors.mid")
            core = parse_hex(data["colors"]["core"], f"{path.name}.colors.core")
            colors[effect_id] = (mid, core)
        except Exception:  # noqa: BLE001 - profile validation reports the real error
            continue
    return colors


def validate_alpha_mask_copies() -> list[str]:
    """Checks thresholded/tinted RGBA copies used by Iris fallbacks."""
    errors: list[str] = []
    mask_dir = ASSETS / MASK_DIR_REL
    alpha_dir = ASSETS / ALPHA_MASK_DIR_REL
    if not mask_dir.is_dir():
        return [f"mask directory not found: {mask_dir}"]
    if not alpha_dir.is_dir():
        return [f"alpha mask directory not found: {alpha_dir}"]
    effect_colors = load_effect_mid_core_colors()
    expected = {p.name for p in mask_dir.glob("*.png")}
    actual = {p.name for p in alpha_dir.glob("*.png")}
    missing = sorted(expected - actual)
    extra = sorted(actual - expected)
    if missing:
        errors.append(f"missing alpha mask copies: {', '.join(missing)}")
    if extra:
        errors.append(f"unexpected alpha mask copies: {', '.join(extra)}")
    for name in sorted(expected & actual):
        src_path = mask_dir / name
        dst_path = alpha_dir / name
        is_effect_mask = False
        effect_id = ""
        if name.endswith("_mask.png") or name.endswith("_secondary.png"):
            candidate = name.split("_", 1)[0]
            if candidate in effect_colors:
                is_effect_mask = True
                effect_id = candidate
        try:
            with Image.open(src_path) as src, Image.open(dst_path) as dst:
                if dst.format != "PNG" or dst.mode != "RGBA" or dst.size != MASK_SIZE:
                    errors.append(
                        f"{ALPHA_MASK_DIR_REL}/{name} must be a {MASK_SIZE[0]}x{MASK_SIZE[1]} "
                        f"RGBA PNG (format={dst.format}, mode={dst.mode}, size={dst.size})"
                    )
                    continue
                src_px = src.convert("L")
                dst_px = dst.convert("RGBA")
                src_w, src_h = src_px.size
                mid, core = effect_colors.get(effect_id, ((255, 255, 255), (255, 255, 255)))
                for y in range(src_h):
                    for x in range(src_w):
                        lum = src_px.getpixel((x, y))
                        r, g, b, a = dst_px.getpixel((x, y))
                        if lum < IRIS_LUMINANCE_CUTOFF:
                            if (r, g, b, a) != (255, 255, 255, 0):
                                errors.append(
                                    f"{ALPHA_MASK_DIR_REL}/{name} pixel {x},{y} "
                                    "below lum 90 must be (255, 255, 255, 0)"
                                )
                                break
                        elif is_effect_mask:
                            tint = core if lum >= 220 else mid
                            if (r, g, b) != tint or a != IRIS_STREAK_ALPHA:
                                errors.append(
                                    f"{ALPHA_MASK_DIR_REL}/{name} pixel {x},{y} "
                                    "must be pre-tinted mid/core at alpha 0.85"
                                )
                                break
                        else:
                            if (r, g, b) != (255, 255, 255) or a != lum:
                                errors.append(
                                    f"{ALPHA_MASK_DIR_REL}/{name} pixel {x},{y} "
                                    "must stay white RGB with alpha = luminance"
                                )
                                break
                    else:
                        continue
                    break
        except OSError as exc:
            errors.append(f"could not validate alpha mask copy {name}: {exc}")
    return errors


def main() -> int:
    if not EFFECT_DIR.is_dir():
        print(f"FAIL: effect directory not found: {EFFECT_DIR}")
        return 1

    json_files = sorted(EFFECT_DIR.glob("*.json"))
    stems = {p.stem for p in json_files}
    expected = set(EXPECTED_WEIGHTS)

    failures: list[str] = []
    missing = sorted(expected - stems)
    unexpected = sorted(stems - expected)
    if missing:
        failures.append(f"missing effect JSON file(s): {', '.join(missing)}")
    if unexpected:
        failures.append(f"unexpected effect JSON file(s): {', '.join(unexpected)}")
    failures.extend(validate_alpha_mask_copies())

    sound_keys = load_sound_keys()
    passed: list[str] = []
    for path in json_files:
        if path.stem not in expected:
            # Still validate schema so invalid extra files are reported clearly.
            _, errors = validate_effect(path, sound_keys)
            for error in errors:
                failures.append(f"{path.name}: {error}")
            continue
        effect_id, errors = validate_effect(path, sound_keys)
        if errors:
            for error in errors:
                failures.append(f"{path.name}: {error}")
        else:
            passed.append(effect_id)

    if failures:
        print(f"FAIL: {len(failures)} VFX asset validation error(s):")
        for failure in failures:
            print(f"  - {failure}")
        return 1

    print(
        f"PASS: {len(passed)} effect profiles validated "
        f"({', '.join(sorted(passed))}); masks exist as 128x128 L PNGs "
        "with thresholded/pre-tinted RGBA alpha copies."
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())

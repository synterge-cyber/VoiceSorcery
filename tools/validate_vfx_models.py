#!/usr/bin/env python3
"""Offline validator for VoiceSorcery Phase 3 GeckoLib VFX models.

Checks each selected model in the manifest below:

- Geo file exists at the exact spec path, parses as JSON, contains geometry
  bones, and defines the required top-level bones.
- Animation file exists at the exact spec path, parses as JSON, and defines
  exactly `spawn`, `idle`, `trigger` with the expected durations and loop
  behaviour (`idle` loops; `spawn`/`trigger` play once and hold the last pose).
- Animation channels only reference bones present in the geometry.
- Texture exists at the exact spec path, is a readable 128x128 power-of-two
  PNG, is non-empty, and every pixel is strictly neutral grayscale (R == G == B;
  alpha cutouts are allowed).

Usage:
  python3 tools/validate_vfx_models.py --model sigil_rings
  python3 tools/validate_vfx_models.py --all
  python3 tools/validate_vfx_models.py            # same as --all

Exits non-zero if any selected model fails a check. Prints a concise summary.
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/voicesorcery"

TEXTURE_SIZE = (128, 128)
DURATION_TOLERANCE = 0.02

# Manifest for all four Phase 3 models (paths from docs/vfx_spec.md).
MODELS = {
    "sigil_rings": {
        "geo": "geo/spells/sigil_rings.geo.json",
        "animation": "animations/spells/sigil_rings.animation.json",
        "texture": "textures/spells/models/sigil_rings.png",
        "required_bones": ["ring_outer", "ring_middle", "ring_inner", "core"],
        "animations": {
            "spawn": {"duration": 0.35, "loop": False},
            "idle": {"duration": 2.0, "loop": True},
            "trigger": {"duration": 0.40, "loop": False},
        },
    },
    "skyfall_meteor": {
        "geo": "geo/spells/skyfall_meteor.geo.json",
        "animation": "animations/spells/skyfall_meteor.animation.json",
        "texture": "textures/spells/models/skyfall_meteor.png",
        "required_bones": [
            "root", "core", "fins_ring", "fin_0", "fin_1", "fin_2", "fin_3",
            "wake_shards",
        ],
        "top_level": ["root"],
        "required_parents": {
            "core": "root",
            "fins_ring": "root",
            "fin_0": "fins_ring",
            "fin_1": "fins_ring",
            "fin_2": "fins_ring",
            "fin_3": "fins_ring",
            "wake_shards": "root",
        },
        "animations": {
            "spawn": {"duration": 0.30, "loop": False},
            "idle": {"duration": 1.2, "loop": True},
            "trigger": {"duration": 0.35, "loop": False},
        },
    },
    "ward_plate": {
        "geo": "geo/spells/ward_plate.geo.json",
        "animation": "animations/spells/ward_plate.animation.json",
        "texture": "textures/spells/models/ward_plate.png",
        "required_bones": ["plate", "core"],
        "animations": {
            "spawn": {"duration": 0.30, "loop": False},
            "idle": {"duration": 2.0, "loop": True},
            "trigger": {"duration": 0.35, "loop": False},
        },
    },
    "aura_shards": {
        "geo": "geo/spells/aura_shards.geo.json",
        "animation": "animations/spells/aura_shards.animation.json",
        "texture": "textures/spells/models/aura_shards.png",
        "required_bones": ["shard_1", "shard_2", "shard_3", "shard_4"],
        "animations": {
            "spawn": {"duration": 0.40, "loop": False},
            "idle": {"duration": 2.0, "loop": True},
            "trigger": {"duration": 0.35, "loop": False},
        },
    },
}


class CheckFailure(Exception):
    """Raised for a single asset violation."""


def fail(message: str) -> None:
    raise CheckFailure(message)


def load_json(path: Path, label: str):
    if not path.is_file():
        fail(f"{label} missing: {path.relative_to(ROOT)}")
    try:
        with path.open("r", encoding="utf-8") as handle:
            return json.load(handle, parse_constant=lambda value: fail(
                f"{label} contains non-finite JSON constant {value}"
            ))
    except CheckFailure:
        raise
    except Exception as exc:  # noqa: BLE001 - report parse errors concisely
        fail(f"{label} is not valid JSON: {exc}")


def is_number(value) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value)


def validate_geo(
    path: Path,
    required_bones: list[str],
    label: str,
    top_level: list[str] | None = None,
    required_parents: dict[str, str] | None = None,
) -> set[str]:
    data = load_json(path, f"{label} geo")
    if not isinstance(data, dict):
        fail(f"{label} geo root must be an object")
    geometries = data.get("minecraft:geometry")
    if not isinstance(geometries, list) or not geometries:
        fail(f"{label} geo missing non-empty minecraft:geometry list")
    geometry = geometries[0]
    if not isinstance(geometry, dict):
        fail(f"{label} geo first geometry entry must be an object")
    bones = geometry.get("bones")
    if not isinstance(bones, list) or not bones:
        fail(f"{label} geo missing non-empty bones list")

    bone_names: set[str] = set()
    parent_by_bone: dict[str, object] = {}
    cube_count = 0
    for index, bone in enumerate(bones):
        if not isinstance(bone, dict):
            fail(f"{label} geo bone #{index} must be an object")
        name = bone.get("name")
        if not isinstance(name, str) or not name:
            fail(f"{label} geo bone #{index} missing name")
        if name in bone_names:
            fail(f"{label} geo duplicate bone name {name!r}")
        bone_names.add(name)
        parent_by_bone[name] = bone.get("parent")
        cubes = bone.get("cubes", [])
        if cubes is None:
            cubes = []
        if not isinstance(cubes, list):
            fail(f"{label} geo bone {name!r} cubes must be a list")
        cube_count += len(cubes)

    if cube_count == 0:
        fail(f"{label} geo contains no cubes")

    for required in required_bones:
        if required not in bone_names:
            fail(f"{label} geo missing required bone {required!r}")

    if top_level is None:
        top_level = required_bones
    for required in top_level:
        parent = parent_by_bone.get(required)
        if isinstance(parent, str) and parent in bone_names:
            fail(f"{label} geo required bone {required!r} must be top-level (parent={parent!r})")

    for child, expected_parent in (required_parents or {}).items():
        actual = parent_by_bone.get(child)
        if actual != expected_parent:
            fail(
                f"{label} geo bone {child!r} must be parented to {expected_parent!r} "
                f"(got {actual!r})"
            )

    return bone_names


def is_loop_enabled(animation: dict) -> bool:
    loop = animation.get("loop")
    return loop is True or loop == "true" or loop == "loop"


def is_hold_last(animation: dict) -> bool:
    loop = animation.get("loop")
    if loop in ("hold_on_last_frame", "hold"):
        return True
    if animation.get("hold_on_last_frame") is True:
        return True
    return False


def validate_animations(path: Path, specs: dict, bone_names: set[str], label: str) -> str:
    data = load_json(path, f"{label} animation")
    if not isinstance(data, dict):
        fail(f"{label} animation root must be an object")
    animations = data.get("animations")
    if not isinstance(animations, dict):
        fail(f"{label} animation missing animations object")

    expected_names = set(specs.keys())
    actual_names = set(animations.keys())
    if actual_names != expected_names:
        missing = sorted(expected_names - actual_names)
        extra = sorted(actual_names - expected_names)
        parts = []
        if missing:
            parts.append(f"missing {', '.join(missing)}")
        if extra:
            parts.append(f"unexpected {', '.join(extra)}")
        fail(f"{label} animation names must be exactly {sorted(expected_names)} ({'; '.join(parts)})")

    summary = []
    for name, spec in specs.items():
        animation = animations[name]
        if not isinstance(animation, dict):
            fail(f"{label} animation {name!r} must be an object")
        duration = animation.get("animation_length")
        if not is_number(duration) or duration <= 0:
            fail(f"{label} animation {name!r} missing positive numeric animation_length")
        expected_duration = spec["duration"]
        if abs(float(duration) - expected_duration) > DURATION_TOLERANCE:
            fail(
                f"{label} animation {name!r} duration {duration} != expected {expected_duration}"
            )
        if spec["loop"]:
            if not is_loop_enabled(animation):
                fail(f"{label} animation {name!r} must loop")
        else:
            if not is_hold_last(animation):
                fail(f"{label} animation {name!r} must play once and hold last frame")

        bones = animation.get("bones", {})
        if bones is not None and not isinstance(bones, dict):
            fail(f"{label} animation {name!r} bones must be an object")
        for bone_name in (bones or {}).keys():
            if bone_name not in bone_names:
                fail(
                    f"{label} animation {name!r} references unknown bone {bone_name!r}"
                )
        summary.append(f"{name}:{float(duration):.2f}s/{'loop' if spec['loop'] else 'hold'}")
    return ", ".join(summary)


def validate_texture(path: Path, label: str) -> str:
    if not path.is_file():
        fail(f"{label} texture missing: {path.relative_to(ROOT)}")
    if path.stat().st_size == 0:
        fail(f"{label} texture file is empty")
    try:
        with Image.open(path) as image:
            if image.format != "PNG":
                fail(f"{label} texture must be a PNG (got {image.format})")
            if image.size != TEXTURE_SIZE:
                fail(
                    f"{label} texture must be {TEXTURE_SIZE[0]}x{TEXTURE_SIZE[1]}, "
                    f"got {image.size[0]}x{image.size[1]}"
                )
            w, h = image.size
            if w & (w - 1) or h & (h - 1):
                fail(f"{label} texture dimensions must be powers of two, got {w}x{h}")
            rgba = image.convert("RGBA")
            raw = rgba.tobytes()
            bad_pixels = 0
            visible_pixels = 0
            values: set[int] = set()
            first_bad = None
            for offset in range(0, len(raw), 4):
                r, g, b, a = raw[offset], raw[offset + 1], raw[offset + 2], raw[offset + 3]
                if r != g or g != b:
                    bad_pixels += 1
                    if bad_pixels == 1:
                        index = offset // 4
                        first_bad = (index % w, index // w, (r, g, b, a))
                if a > 0:
                    visible_pixels += 1
                    values.add(r)
            if bad_pixels:
                x, y, rgba_bad = first_bad
                fail(
                    f"{label} texture is not strictly grayscale: {bad_pixels} pixel(s) "
                    f"with R!=G or G!=B (first at {x},{y}: {rgba_bad})"
                )
            if visible_pixels == 0:
                fail(f"{label} texture is fully transparent/empty")
            if len(values) < 2:
                fail(f"{label} texture is blank (single flat luminance value)")
    except CheckFailure:
        raise
    except Exception as exc:  # noqa: BLE001
        fail(f"{label} texture is not readable: {exc}")
    return f"{w}x{h} grayscale ({len(values)} levels)"


def validate_model(name: str) -> str:
    spec = MODELS[name]
    geo_path = ASSETS / spec["geo"]
    anim_path = ASSETS / spec["animation"]
    texture_path = ASSETS / spec["texture"]

    bone_names = validate_geo(
        geo_path,
        spec["required_bones"],
        name,
        top_level=spec.get("top_level"),
        required_parents=spec.get("required_parents"),
    )
    anim_summary = validate_animations(anim_path, spec["animations"], bone_names, name)
    texture_summary = validate_texture(texture_path, name)
    return (
        f"{name}: PASS | bones={len(bone_names)} "
        f"required={','.join(spec['required_bones'])} | animations=[{anim_summary}] | "
        f"texture={texture_summary}"
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Validate VoiceSorcery Phase 3 GeckoLib VFX model assets."
    )
    parser.add_argument(
        "--model",
        choices=sorted(MODELS.keys()),
        help="Validate only this model (default: validate all models).",
    )
    parser.add_argument(
        "--all",
        action="store_true",
        help="Validate every model in the manifest (default).",
    )
    args = parser.parse_args(argv)

    if args.model and args.all:
        parser.error("use either --model <name> or --all, not both")

    selected = [args.model] if args.model else list(MODELS.keys())
    failures: list[tuple[str, str]] = []
    passes: list[str] = []

    for name in selected:
        try:
            passes.append(validate_model(name))
        except CheckFailure as exc:
            failures.append((name, str(exc)))

    for line in passes:
        print(line)
    for name, message in failures:
        print(f"{name}: FAIL | {message}", file=sys.stderr)

    print(
        f"Summary: {len(passes)}/{len(selected)} selected model(s) passed, "
        f"{len(failures)} failed."
    )
    return 1 if failures else 0


if __name__ == "__main__":
    raise SystemExit(main())

#!/usr/bin/env python3
"""Import stock gate summaries from a live gate DSet capture.

The client draws a mission, generic or rotating gate card from a server gate summary:
the icon, colorizations, flags, themes and ordered wheels that describe the floors the party
walks.  That object is not shipped, so this converter reads a wire capture of the live gate
DSet plus the deployed level table and writes one `route.yml` per mission under
`content/missions/` and the shared generic/rotating gates to `content/shared/gates.yml`.

A wedge names its level by message key.  The deployed level table maps that key to the
canonical scene id; only the first non-live (`< 900000`) scene per key is used so a route
never depends on a captured 900xxx pack.  An unresolved wedge keeps scene 0 and the route is
reported as unavailable at runtime instead of being guessed.  Multi-wedge and `Random` wheels
keep every captured wedge, length, colorization and kind in order; playability still requires
supported wheel selection and bundled scenes.  The stock tutorial gate (397) and player-owned
generic gates are excluded from the shared file.  A redacted `_tokens` value is stored as 0.

The capture is authoritative for values this converter emits.  Nothing is derived from the
level name, icon or ordering.
"""
import argparse
import json
import math
import pathlib

import yaml

import mission_layout

ROOT = pathlib.Path(__file__).resolve().parents[2]
LIVE_SCENE_FLOOR = 900000
LEVEL_TYPES = {"LEVEL", "TERMINAL", "LOBBY", "SUBTOWN", "CORE", "SPECIAL"}
THEMES = {
    "SLIME", "BEAST", "UNDEAD", "FIEND", "GREMLIN", "CONSTRUCT", "FIRE", "FREEZE",
    "SHOCK", "POISON", "SLEEP", "CURSE", "STUN", "VANILLA", "RANDOM_GOOD", "RANDOM_BAD",
}
CLASS = "com.threerings.projectx.dungeon.data."
NORMAL = "com.threerings.opengl.renderer.config.ColorizationConfig$Normal"
CUSTOM = "com.threerings.opengl.renderer.config.ColorizationConfig$CustomOffsets"
TRIPLET = "com.threerings.opengl.renderer.config.ColorizationConfig$Triplet"
GATE_SUMMARY = CLASS + "GateSummary"
MISSION_GATE = CLASS + "MissionGateSummary"
ROTATING_GATE = CLASS + "RotatingGateSummary"
CONSTANT = CLASS + "GateSummary$Constant"
RANDOM = CLASS + "GateSummary$Random"
LEVEL = CLASS + "GateSummary$Level"
TEST = CLASS + "GateSummary$Test"
MISSION_FIELDS = {
    "@", "_colorizations", "_description", "_destId", "_flags", "_gateId", "_icon", "_name",
    "_ownerKnightId", "_prestigeId", "_priority", "_sourceId", "_tokens", "_wheels",
}
GENERIC_FIELDS = MISSION_FIELDS - {"_prestigeId"}
ROTATING_FIELDS = GENERIC_FIELDS | {"themes"}


class Refused(Exception):
    pass


def fail(where, message):
    raise SystemExit(f"{where}: {message}")


def integer(value, where):
    if isinstance(value, bool) or not isinstance(value, int):
        fail(where, f"expected an integer, got {value!r}")
    return value


def number(value, where):
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
        fail(where, f"expected a finite number, got {value!r}")
    return float(value)


def boolean(value, where):
    if not isinstance(value, bool):
        fail(where, f"expected true or false, got {value!r}")
    return value


def text(value, where):
    if not isinstance(value, str):
        fail(where, f"expected text, got {value!r}")
    return value


def check_fields(summary, expected, where):
    missing = expected - set(summary)
    extra = set(summary) - expected
    if missing or extra:
        fail(where, f"unexpected gate summary fields missing={sorted(missing)} extra={sorted(extra)}")


def tokens_of(summary, where):
    value = summary.get("_tokens")
    if value == "<secret omitted>":
        return 0
    return integer(value, where + " _tokens")


def normalize(value):
    """Flatten KnightWire DSet/array wrappers (`{"[]": n, "v": [...]}` and `{"it": [...]}`)."""
    if isinstance(value, dict):
        if len(value) == 2 and "[]" in value and "v" in value:
            return normalize(value["v"])
        if len(value) == 1 and "it" in value:
            return normalize(value["it"])
        return {key: normalize(item) for key, item in value.items()}
    if isinstance(value, list):
        return [normalize(item) for item in value]
    return value


def load_gate_summaries(path):
    try:
        document = normalize(json.loads(path.read_text(encoding="utf-8")))
    except (OSError, ValueError) as invalid:
        fail(str(path), f"cannot read gate summary JSON: {invalid}")

    def locate(value):
        if isinstance(value, list):
            return value
        if isinstance(value, dict):
            kind = value.get("@")
            if isinstance(kind, str) and kind in (GATE_SUMMARY, MISSION_GATE, ROTATING_GATE):
                return [value]
            for key in ("gates", "_dobj", "msg"):
                if key in value:
                    found = locate(value[key])
                    if found is not None:
                        return found
        return None

    summaries = locate(document)
    if summaries is None:
        fail(str(path), "no gate summary list found")
    for index, summary in enumerate(summaries):
        where = f"{path} gate {index}"
        if not isinstance(summary, dict):
            fail(where, "expected a gate summary object")
        if summary.get("@") not in (GATE_SUMMARY, MISSION_GATE, ROTATING_GATE):
            fail(where, f"unsupported gate class {summary.get('@')!r}")
    return summaries


def level_key(wedge_name, where):
    if not wedge_name or "|" not in wedge_name and not wedge_name.startswith(("m.", "%town:")):
        fail(where, f"unexpected wedge name {wedge_name!r}")
    key = wedge_name.split("|")[-1]
    if key.startswith("%town:"):
        key = key[len("%town:"):]
    elif key.startswith("m."):
        key = key[2:]
    return key


def load_levels(path):
    """internalId and normalized key -> sorted canonical scene candidates."""
    candidates = {}
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if not line.strip() or line.startswith("#"):
            continue
        parts = line.split("\t")
        if parts[0] == "levelId":
            continue
        if len(parts) < 3:
            fail(f"{path}:{number}", "expected levelId, internalId, defaultSceneId")
        internal, scene = parts[1], int(parts[2])
        keys = {internal}
        if internal.startswith("%town:"):
            keys.add(internal[len("%town:"):])
        elif internal.startswith("m."):
            keys.add(internal[2:])
        for key in keys:
            candidates.setdefault(key, set()).add(scene)
    return candidates


def canonical_scene(candidates, key):
    scenes = sorted(scene for scene in candidates.get(key, ()) if scene < LIVE_SCENE_FLOOR)
    return scenes[0] if scenes else 0


def route_missions(missions):
    return {
        name: row for name, row in missions.items()
        if (row.get("requirement") or {}).get("type") in ("gate", "gate_conversation", "conversation")
    }


def load_missions(path):
    document = yaml.safe_load(path.read_text()) or {}
    return document.get("missions") or {}


def colorizations_of(summary, where):
    raw = summary.get("_colorizations")
    if not isinstance(raw, list):
        fail(where, "expected a colorizations list")
    result = []
    for index, entry in enumerate(raw):
        entry_where = f"{where} color {index}"
        if not isinstance(entry, dict):
            fail(entry_where, "expected a colorization object")
        kind = entry.get("@")
        if kind == NORMAL:
            check_fields(entry, {"@", "colorization"}, entry_where)
            result.append(integer(entry["colorization"], entry_where + " colorization"))
        elif kind == CUSTOM:
            check_fields(entry, {"@", "clazz", "offsets"}, entry_where)
            offsets = entry["offsets"]
            if not isinstance(offsets, dict) or offsets.get("@") != TRIPLET:
                fail(entry_where, "custom colorization offsets are not a Triplet")
            check_fields(offsets, {"@", "hue", "saturation", "value"}, entry_where + " offsets")
            result.append({
                "clazz": integer(entry["clazz"], entry_where + " clazz"),
                "hue": number(offsets["hue"], entry_where + " hue"),
                "saturation": number(offsets["saturation"], entry_where + " saturation"),
                "value": number(offsets["value"], entry_where + " value"),
            })
        else:
            fail(entry_where, f"unsupported gate colorization {kind!r}")
    return result


def themes_of(summary, where):
    raw = summary.get("themes")
    if not isinstance(raw, list):
        fail(where, "expected rotating gate themes list")
    result = []
    for index, theme in enumerate(raw):
        if not isinstance(theme, str) or theme not in THEMES:
            fail(f"{where} theme {index}", f"unsupported theme {theme!r}")
        result.append(theme)
    if len(result) > 64:
        fail(where, "too many rotating gate themes")
    return result


def wedge_of(wedge, where, levels):
    kind = wedge.get("@")
    if kind == TEST:
        check_fields(wedge, {"@"}, where)
        return {"type": "TEST"}
    if kind != LEVEL:
        fail(where, f"unsupported wedge {kind!r}")
    check_fields(
        wedge,
        {"@", "_colorizations", "_description", "_icon", "_name", "_restricted", "_type"},
        where,
    )
    level_type = wedge.get("_type")
    if level_type not in LEVEL_TYPES:
        fail(where, f"unexpected level type {level_type!r}")
    name = text(wedge.get("_name"), where + " _name")
    if not name:
        fail(where, "wedge has no level name")
    key = level_key(name, where)
    icon = text(wedge.get("_icon"), where + " _icon")
    description = text(wedge.get("_description"), where + " _description")
    if not icon:
        fail(where, "wedge has no icon")
    colors = colorizations_of(wedge, where)
    row = {
        "scene": canonical_scene(levels, key),
        "level": key,
        "name": name,
        "icon": icon,
    }
    if colors:
        row["colors"] = colors
    row.update({
        "description": description,
        "type": level_type,
        "restricted": boolean(wedge.get("_restricted"), where + " _restricted"),
    })
    return row


def wheel_of(wheel, where, levels):
    kind = wheel.get("@")
    if kind == CONSTANT:
        check_fields(wheel, {"@", "_lengths", "_skip", "_start", "_velocity", "_wedges"}, where)
        lengths = wheel.get("_lengths")
        if not isinstance(lengths, list) or not lengths:
            fail(where, "wheel has no lengths")
        wedges = wheel.get("_wedges")
        if not isinstance(wedges, list) or not wedges:
            fail(where, "wheel has no wedges")
        if len(wedges) != len(lengths):
            fail(where, f"wheel has {len(wedges)} wedges but {len(lengths)} lengths")
        return {
            "skip": integer(wheel.get("_skip"), where + " _skip"),
            "velocity": number(wheel.get("_velocity"), where + " _velocity"),
            "start": integer(wheel.get("_start"), where + " _start"),
            "lengths": [number(value, where + " length") for value in lengths],
            "wedges": [wedge_of(item, f"{where} wedge {index}", levels)
                       for index, item in enumerate(wedges)],
        }
    if kind == RANDOM:
        check_fields(wheel, {"@", "_skip", "_wedges"}, where)
        wedges = wheel.get("_wedges")
        if not isinstance(wedges, list) or not wedges:
            fail(where, "random wheel has no wedges")
        return {
            "kind": "RANDOM",
            "skip": integer(wheel.get("_skip"), where + " _skip"),
            "wedges": [wedge_of(item, f"{where} wedge {index}", levels)
                       for index, item in enumerate(wedges)],
        }
    fail(where, f"unsupported wheel {kind!r}")


def wheels_of(summary, levels, where):
    wheels = summary.get("_wheels")
    if not isinstance(wheels, list) or not wheels:
        fail(where, "gate has no wheels")
    if len(wheels) > 64:
        fail(where, "too many wheels")
    result = [wheel_of(wheel, f"{where} wheel {index}", levels)
              for index, wheel in enumerate(wheels)]
    if sum(len(wheel["wedges"]) for wheel in result) > 64:
        fail(where, "too many wedges")
    return result


def summary_fields(summary, kind, levels, where):
    expected = {MISSION_GATE: MISSION_FIELDS, GATE_SUMMARY: GENERIC_FIELDS, ROTATING_GATE: ROTATING_FIELDS}[kind]
    check_fields(summary, expected, where)
    gate_id = integer(summary.get("_gateId"), where + " _gateId")
    owner = integer(summary.get("_ownerKnightId"), where + " _ownerKnightId")
    if gate_id <= 0:
        fail(where, f"invalid gate id {gate_id}")
    if owner != 0:
        fail(where, f"player-owned gate {gate_id} is not shared content")
    return {
        "gateId": gate_id,
        "name": text(summary.get("_name"), where + " _name"),
        "icon": text(summary.get("_icon"), where + " _icon"),
        "colors": colorizations_of(summary, where),
        "description": text(summary.get("_description"), where + " _description"),
        "sourceId": integer(summary.get("_sourceId"), where + " _sourceId"),
        "destId": integer(summary.get("_destId"), where + " _destId"),
        "priority": integer(summary.get("_priority"), where + " _priority"),
        "tokens": tokens_of(summary, where),
        "ownerKnightId": owner,
        "flags": integer(summary.get("_flags"), where + " _flags"),
        "wheels": wheels_of(summary, levels, where),
    }


def route_of(summary, levels, where):
    result = summary_fields(summary, MISSION_GATE, levels, where)
    prestige = summary.get("_prestigeId")
    if prestige is not None:
        prestige = text(prestige, where + " _prestigeId")
        if not prestige:
            fail(where, "empty prestige id")
    route = {
        "gateId": result["gateId"],
        "icon": result["icon"],
        "colors": result["colors"],
        "description": result["description"],
        "sourceId": result["sourceId"],
        "destId": result["destId"],
        "priority": result["priority"],
        "tokens": result["tokens"],
        "flags": result["flags"],
        "wheels": result["wheels"],
    }
    if result["ownerKnightId"]:
        route["ownerKnightId"] = result["ownerKnightId"]
    if prestige is not None:
        route["prestigeId"] = prestige
    return route


def shared_of(summary, kind, levels, where):
    value = summary_fields(summary, kind, levels, where)
    row = {
        "kind": "ROTATING" if kind == ROTATING_GATE else "GENERIC",
        "gateId": value["gateId"],
        "name": value["name"],
        "icon": value["icon"],
        "colors": value["colors"],
        "description": value["description"],
        "sourceId": value["sourceId"],
        "destId": value["destId"],
        "priority": value["priority"],
        "tokens": value["tokens"],
        "ownerKnightId": value["ownerKnightId"],
        "flags": value["flags"],
        "wheels": value["wheels"],
    }
    if kind == ROTATING_GATE:
        row["themes"] = themes_of(summary, where)
    return row


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--gates", required=True, type=pathlib.Path,
                        help="live gate summary JSON array or ServerObject capture")
    parser.add_argument("--levels", required=True, type=pathlib.Path,
                        help="deployed levels table (levelId, internalId, defaultSceneId)")
    parser.add_argument("--content", type=pathlib.Path, default=ROOT / "content",
                        help="mission catalogue root; layout 2 writes one route.yml per mission")
    parser.add_argument("--missions", type=pathlib.Path,
                        help="flat v1 missions file to read instead of the catalogue root")
    parser.add_argument("--output", type=pathlib.Path,
                        help="flat v1 output file; defaults to the catalogue layout")
    parser.add_argument("--check", action="store_true", help="compare with the checked-in tree instead of writing")
    args = parser.parse_args()

    missions = load_missions(args.missions) if args.missions is not None else route_missions(
        mission_layout.mission_rows(args.content))
    levels = load_levels(args.levels)
    summaries = load_gate_summaries(args.gates)

    mission_summaries = {}
    shared_summaries = {}
    has_shared_evidence = False
    for index, summary in enumerate(summaries):
        kind = summary.get("@")
        where = f"{args.gates} gate {index}"
        gate_id = integer(summary.get("_gateId"), where + " _gateId")
        owner = integer(summary.get("_ownerKnightId"), where + " _ownerKnightId")
        if kind == MISSION_GATE:
            name = summary.get("_name")
            if not isinstance(name, str) or not name.startswith("%mission:m."):
                fail(where, f"unexpected gate name {name!r}")
            mission_id = name[len("%mission:m."):]
            if owner != 0:
                fail(where, f"player-owned mission gate {gate_id} is not shared content")
            if mission_id in mission_summaries:
                fail(where, f"duplicate mission gate summary {mission_id}")
            mission_summaries[mission_id] = summary
        else:
            has_shared_evidence = True
            # Tutorial gate 397 is emitted by TutorialRoute/GateWire; negative or owned
            # generic gates are player-owned and never bundled as shared content.
            if gate_id <= 0 or owner != 0 or (kind == GATE_SUMMARY and gate_id == 397):
                continue
            if gate_id in shared_summaries:
                fail(where, f"duplicate shared gate summary {gate_id}")
            shared_summaries[gate_id] = (kind, summary)

    routes, skipped, unavailable = {}, [], []
    for mission in sorted(missions):
        summary = mission_summaries.get(mission)
        requirement = (missions[mission].get("requirement") or {}).get("type")
        if summary is None:
            if requirement in ("gate", "gate_conversation"):
                skipped.append(mission)
            continue
        if requirement not in ("gate", "gate_conversation", "conversation"):
            fail(f"route {mission}", f"mission requirement {requirement!r} is not a gate or conversation")
        try:
            route = route_of(summary, levels, mission)
        except Refused as refused:
            skipped.append(f"{mission} ({refused})")
            continue
        missing = [
            wedge["level"]
            for wheel in route["wheels"]
            for wedge in wheel["wedges"]
            if "level" in wedge and wedge["scene"] == 0
        ]
        if missing:
            unavailable.append(f"{mission}: {', '.join(missing)}")
        routes[mission] = route

    shared = {
        gate_id: shared_of(summary, kind, levels, f"shared gate {gate_id}")
        for gate_id, (kind, summary) in sorted(shared_summaries.items())
    }

    route_header = "# Imported mission gate route; regenerate with scripts/content/import_mission_routes.py."
    shared_header = "# Imported shared gate summaries; regenerate with scripts/content/import_mission_routes.py."
    if args.output is not None:
        outputs = [(args.output, mission_layout.yaml_text(
            "routes", routes, route_header, sort_keys=True, allow_unicode=True))]
    else:
        outputs = [
            (args.content / "missions" / mission_id / "route.yml",
             mission_layout.yaml_text(
                 "routes", {mission_id: route}, route_header, sort_keys=True, allow_unicode=True))
            for mission_id, route in sorted(routes.items())
        ]
        stale = [path for path in (args.content / "missions").glob("*/route.yml")
                 if path.parent.name not in routes]
        if stale and args.check:
            fail("stale route files: " + ", ".join(str(path) for path in stale))
        for path in stale:
            path.unlink()
        if has_shared_evidence:
            rows = {str(gate_id): row for gate_id, row in shared.items()}
            outputs.append((
                args.content / "shared" / "gates.yml",
                mission_layout.yaml_text(
                    "gates", rows, shared_header, sort_keys=False, allow_unicode=True),
            ))
    if not mission_layout.compare(outputs, args.check):
        mission_layout.write_all(outputs)
    print(f"Wrote {len(routes)} mission routes, {len(shared)} shared gates, "
          f"{len(skipped)} gate missions without a live summary, "
          f"{len(unavailable)} with unresolved floors")
    for line in skipped:
        print("  no live gate:", line)
    for line in unavailable:
        print("  unresolved:", line)


if __name__ == "__main__":
    main()

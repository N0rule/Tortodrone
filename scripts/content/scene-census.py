#!/usr/bin/env python3
"""Size the missing-scene backlog against a preserved scene inventory.

Joins a scene inventory (one JSON object per captured scene, keyed by
``scene_id`` and ``place_class``) to the maps this deployment bundles. It reads
the inventory and ``content/maps/*/*/map.yml`` only: nothing is imported, nothing
is written and no inventory row or rate is copied into the repository.

    python3 scripts/content/scene-census.py /path/to/scenes.jsonl
    python3 scripts/content/scene-census.py /path/to/scenes.jsonl --check

``--check`` fails when a bundled map is absent from the inventory, which means the
inventory is older than the map set and the census has to be refreshed first.
"""

import argparse
import collections
import glob
import json
import sys

import yaml


def bundled_maps(root):
    maps = {}
    for path in glob.glob(f"{root}/*/*/map.yml"):
        with open(path, encoding="utf-8") as row:
            data = yaml.safe_load(row)
        folder = path.split("/")[-2]
        entry = (folder, data["type"])
        previous = maps.setdefault(data["id"], entry)
        if previous != entry:
            raise SystemExit(f"duplicate map id {data['id']}: {previous} and {entry}")
    return maps


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inventory", help="scene inventory, one JSON object per captured scene")
    parser.add_argument("--maps", default="content/maps", help="bundled map root")
    parser.add_argument("--check", action="store_true", help="fail when a bundled map is not inventoried")
    options = parser.parse_args()

    rows = 0
    versions = collections.Counter()
    classes = {}
    with open(options.inventory, encoding="utf-8") as source:
        for line in source:
            if not line.strip():
                continue
            row = json.loads(line)
            rows += 1
            scene = row["scene_id"]
            versions[scene] += 1
            classes.setdefault(scene, set()).add(row.get("place_class") or "unknown")

    bundled = bundled_maps(options.maps)
    uninventoried = sorted(scene for scene in bundled if scene not in versions)
    missing = collections.Counter()
    for scene in versions:
        if scene in bundled:
            continue
        for kind in classes[scene]:
            missing[kind] += 1

    print(f"Inventory: {rows} captured scenes, {len(versions)} distinct scene ids, "
          f"up to {max(versions.values())} versions of one id")
    print(f"Bundled:   {len(bundled)} maps; {len(bundled) - len(uninventoried)} inventoried")
    print(f"Missing:   {len(versions) - len(bundled) + len(uninventoried)} scene ids")
    for kind, count in missing.most_common():
        print(f"  {count:5d}  {kind}")

    if uninventoried:
        print("\nBundled but not inventoried:")
        for scene in uninventoried:
            folder, kind = bundled[scene]
            print(f"  {scene:6d}  {kind}/{folder}")
        if options.check:
            return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())

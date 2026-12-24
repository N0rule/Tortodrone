#!/usr/bin/env python3
"""Pin mission comlinks whose dialogue the materialized client export still supports.

The current client build exports conversations already materialized: response
actions are reduced to their default close, so the explicit jumps are gone.  Most
checked-in comlinks predate that and stay untouched by
`import_mission_comlinks.py`, which reads the older `Derived`/`Original` shape.

Two groups still need graphs here:

* Card dialogues the export keeps whole: `shopping_again` (and any later case) has
  authored nodes, message keys, response keys and interfaces, but no preserved
  jumps.  Its chains are rebuilt from the authored node order.
* Five rank missions whose stock "A" conversation is empty or launches a town
  interaction (`reporting_duty`, `minerals_rock`, `alchemy_beginners`,
  `alchemy_mastery`, `advanced_alchemy`).  The stock client starts those by
  walking to the NPC, so the mission card delivers the matching "B" dialogue
  instead.  `Mission/Base/Simple` numbers its screens `node_1 ... node_(N-1),
  node_end` and closes at the last one; the authored `part 1a` conversation
  follows its own node names and branches once at `part 9a` (a "yes/no" pair that
  both lead to the same closing screen).

These files are pinned: `import_mission_comlinks.py` refuses to write or delete
them, because it cannot reproduce their reconstructed jumps.
"""
import argparse
import pathlib
import sys
import xml.etree.ElementTree as ET

import yaml

import mission_layout

PLAIN_ACTION = "com.threerings.tudey.config.ActionConfig$"
CARD_HEADER = """# Pinned mission comlink from the current client export; regenerate with
# scripts/content/import_pinned_mission_comlinks.py."""
NPC_HEADER = """# Pinned rank NPC comlink; regenerate with scripts/content/import_pinned_mission_comlinks.py.
# Stock starts this mission by walking to the NPC; the mission card delivers the dialogue."""

# `links` lists the destination of each response in order, `None` marks the closing
# response.  Missions without `links` are a plain chain: every node jumps to the
# next one and the last node closes.  `stock_npc` marks the heart-of-haven missions
# whose card serves the NPC "B" dialogue because stock "A" is empty or a town launch.
MISSIONS = {
    "shopping_again": {
        "conversation": "Mission/Rank/Lets Go Shopping Again A",
        "model": "character/npc/crew/model_armorstylist.dat",
        "nodes": ["part 1a", "part 2a"],
    },
    "reporting_duty": {
        "stock_npc": True,
        "conversation": "Mission/Rank/Reporting for Duty B",
        "model": "character/npc/crew/model_feron.dat",
        "nodes": ["node_1", "node_2", "node_3", "node_4", "node_end"],
    },
    "minerals_rock": {
        "stock_npc": True,
        "conversation": "Mission/Rank/Minerals Rock B",
        "model": "character/npc/crew/model_geo.dat",
        "nodes": ["part 1a", "part 2a", "part 3a", "part 4a", "part 5a", "part 6a"],
    },
    "alchemy_beginners": {
        "stock_npc": True,
        "conversation": "Mission/Rank/Alchemy for Beginners B",
        "model": "character/npc/crew/model_bosco.dat",
        "nodes": [
            "part 1a",
            "part 2a",
            "part 3a",
            "part 4a",
            "part 5a",
            "part 6a",
            "part 7a",
            "part 8a",
            "part 9a",
            "part 10a",
            "part 10b",
        ],
        "links": {"part 9a": ["part 10a", "part 10b"], "part 10b": [None]},
    },
    "alchemy_mastery": {
        "stock_npc": True,
        "conversation": "Mission/Rank/Alchemy Mastery B",
        "model": "character/npc/crew/model_bosco.dat",
        "nodes": ["node_1", "node_2", "node_3", "node_end"],
    },
    "advanced_alchemy": {
        "stock_npc": True,
        "conversation": "Mission/Rank/Advanced Alchemy B",
        "model": "character/npc/crew/model_bosco.dat",
        "nodes": ["node_1", "node_2", "node_end"],
    },
}
MUSIC = "Custom/Mission/Comlink"


def fail(where, message):
    raise SystemExit(f"{where}: {message}")


def text_of(element, where):
    if element is None:
        fail(where, "missing element")
    if list(element):
        fail(where, "unexpected nested element")
    return element.text or ""


def model(element, where):
    """Read one native model reference, dropping empty arguments like the stock import."""
    if element is None:
        return None
    if not list(element):
        return None
    name = text_of(element.find("name"), where + ".name")
    arguments = {}
    pending = None
    for child in element.find("arguments") if element.find("arguments") is not None else ():
        if child.tag == "key":
            pending = text_of(child, where + ".key")
        elif child.tag == "value":
            if pending is None:
                fail(where, "argument value without a key")
            value = (child.text or "").strip()
            if value:
                arguments[pending] = value
            pending = None
        else:
            fail(where, f"unexpected model field {child.tag!r}")
    if pending is not None:
        fail(where, f"argument key {pending!r} has no value")
    result = {}
    if arguments:
        result["arguments"] = arguments
    result["name"] = name
    return result


def load_conversations(path):
    root = ET.parse(path).getroot()
    if root.tag != "java":
        fail(str(path), "not an exported client catalogue")
    entries = {}
    for entry in root.findall("object/entry"):
        name = entry.findtext("name") or ""
        if name in entries:
            fail(str(path), f"duplicate conversation {name!r}")
        entries[name] = entry
    return entries


def links(spec):
    """Return node -> response destinations in order, `None` marking a terminal response."""
    order = spec["nodes"]
    if len(set(order)) != len(order):
        fail(spec["conversation"], "duplicate node id in the pinned chain")
    explicit = spec.get("links", {})
    unknown = set(explicit) - set(order)
    if unknown:
        fail(spec["conversation"], "pinned links name unknown nodes: " + ", ".join(sorted(unknown)))
    result = {}
    for index, node in enumerate(order):
        if node in explicit:
            result[node] = list(explicit[node])
        elif index + 1 < len(order):
            result[node] = [order[index + 1]]
        else:
            result[node] = [None]
    return result


def plain_close(action):
    """Return the story actions a closing `Compound` carries, or None for a jump/custom action."""
    if action is None:
        return []
    if action.get("class") != PLAIN_ACTION + "Compound":
        return None
    return [child.get("class", "") for child in action.findall("actions/entry")]


def comlink(mission_id, spec, conversations):
    name = spec["conversation"]
    entry = conversations.get(name)
    if entry is None:
        fail(mission_id, f"missing conversation {name!r}")
    where = name
    # Some authored conversations lost their initial jump in this build; their
    # dialogue starts at the first authored screen either way.
    initial = (entry.findtext("initialAction/node") or "").strip() or spec["nodes"][0]
    if initial != spec["nodes"][0]:
        fail(where, f"initial jump is {initial!r}, pinned chain starts at {spec['nodes'][0]!r}")

    exported = {}
    for node in entry.findall("nodes/entry"):
        node_id = (node.findtext("name") or "").strip()
        message = (node.findtext("message") or "").strip()
        if not message:
            continue
        if node_id in exported:
            fail(where, f"duplicate node {node_id!r}")
        responses = []
        for index, response in enumerate(node.findall("responses/entry")):
            text = (response.findtext("text") or "").strip()
            if not text:
                fail(where, f"{node_id} response {index} has no text key")
            closure = plain_close(response.find("action"))
            if closure is None:
                fail(where, f"{node_id} response {index} carries an unsupported action")
            responses.append((text, closure))
        interface = model(node.find("userInterface"), where + f".{node_id}.userInterface")
        exported[node_id] = (message, responses, interface)

    destinations = links(spec)
    if set(exported) != set(destinations):
        fail(
            where,
            "pinned chain does not match the export: "
            + f"missing {sorted(set(exported) - set(destinations))}, extra {sorted(set(destinations) - set(exported))}"
        )

    nodes = {}
    terminals = 0
    story = []
    for node_id in spec["nodes"]:
        message, responses, interface = exported[node_id]
        targets = destinations[node_id]
        if len(targets) != len(responses):
            fail(where, f"{node_id} has {len(responses)} responses but the chain pins {len(targets)}")
        row = {}
        if interface is not None:
            row["interface"] = interface
        row["message"] = message
        row["responses"] = []
        for (text, closure), target in zip(responses, targets):
            if target is None:
                terminals += 1
                if closure:
                    story.append(f"{node_id}: " + ", ".join(child.rsplit("$", 1)[-1] for child in closure))
                row["responses"].append({"terminal": True, "text": text})
            else:
                if closure:
                    fail(where, f"{node_id} closes but the pinned chain continues to {target!r}")
                if target not in destinations:
                    fail(where, f"{node_id} jumps to missing node {target!r}")
                row["responses"].append({"destination": target, "text": text})
        nodes[node_id] = row
    if terminals != 1:
        fail(where, f"the pinned chain needs exactly one closing response, found {terminals}")
    if story:
        print(
            f"note {mission_id}: stock closing story actions are not comlink actions: " + "; ".join(story),
            file=sys.stderr,
        )

    reachable = {initial}
    pending = [initial]
    while pending:
        for response in nodes[pending.pop()]["responses"]:
            target = response.get("destination")
            if target is not None and target not in reachable:
                reachable.add(target)
                pending.append(target)
    if reachable != set(nodes):
        fail(where, "unreachable nodes: " + ", ".join(sorted(set(nodes) - reachable)))

    return {
        "initial": initial,
        "model": {"name": spec["model"]},
        "music": MUSIC,
        "name": name,
        "nodes": nodes,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--conversations", required=True, type=pathlib.Path)
    parser.add_argument("--content", type=pathlib.Path, default=pathlib.Path("content"),
                        help="mission catalogue root")
    parser.add_argument("--check", action="store_true", help="compare with the checked-in tree instead of writing")
    args = parser.parse_args()

    conversations = load_conversations(args.conversations)
    outputs = []
    for mission_id, spec in MISSIONS.items():
        row = comlink(mission_id, spec, conversations)
        outputs.append(
            (
                args.content / "missions" / mission_id / "comlink.yml",
                mission_layout.yaml_text(
                    "comlinks", {mission_id: row}, NPC_HEADER if spec.get("stock_npc") else CARD_HEADER, sort_keys=False
                ),
            )
        )
    if not mission_layout.compare(outputs, args.check):
        mission_layout.write_all(outputs)
    total = sum(len(row["nodes"]) for _, text in outputs for row in yaml.safe_load(text)["comlinks"].values())
    print(f"Wrote {len(outputs)} pinned comlinks, {total} nodes")


if __name__ == "__main__":
    main()

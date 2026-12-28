"""Compare installed Life Stone loot with the local Interlude distribution, read-only.

Run with python3 tools/enchant_test/check_life_stone_drops.py after installing a
datapack. Pass --game /path/to/game to check a staging installation.
"""

import argparse
from collections import Counter
from decimal import Decimal
from pathlib import Path
from xml.etree import ElementTree


ROOT = Path(__file__).resolve().parents[2]
STOCK = ROOT / "L2J_Mobius/L2J_Mobius_CT_0_Interlude/dist/game"
STONES = range(8723, 8763)  # AbstractRefinePacket: four grades, ten levels each.


def settings(path):
    values = {}
    with path.open(encoding="utf-8-sig") as lines:
        for line in lines:
            key, sep, value = line.partition("#")[0].partition("=")
            if sep:
                values[key.strip()] = value.strip()
    return values


def records(folder, kind, custom):
    files = sorted(folder.glob("*.xml"))
    if custom:
        files += sorted((folder / "custom").rglob("*.xml"))
    for file in files:
        yield from ElementTree.parse(file).findall(kind)


def load(game):
    config = game / "config"
    general = settings(config / "General.ini")
    fake = settings(config / "Custom/FakePlayers.ini")["EnableFakePlayers"].lower() == "true"
    stats = game / "data/stats"
    items = records(stats / "items", "item", general["CustomItemsLoad"].lower() == "true")
    stones = {int(i.attrib["id"]): (i.get("type"), i.get("name"))
              for i in items if int(i.attrib["id"]) in STONES}
    # NpcData replaces the complete drop list when a custom NPC overrides a base one.
    npcs = records(stats / "npcs", "npc", general["CustomNpcData"].lower() == "true")
    drops = {}
    for npc in npcs:
        if not fake and npc.find("fakePlayer") is not None:
            continue
        npc_id = int(npc.attrib["id"])
        drops.pop(npc_id, None)
        for channel in npc.findall("dropLists/*"):
            for group in [channel, *channel.findall("group")]:
                items = group.findall("item")
                if not any(int(i.attrib["id"]) in STONES for i in items):
                    continue
                # Keep competing items as well as the group and item probabilities.
                entries = tuple((int(i.attrib["id"]), int(i.attrib["min"]),
                                 int(i.attrib["max"]), Decimal(i.attrib["chance"])) for i in items)
                chance = None if group is channel else Decimal(group.attrib["chance"])
                drops.setdefault(npc_id, []).append((npc.get("type"), channel.tag, chance, entries))
    return stones, drops


def spawn_sources(game, drops):
    # Scripted bosses and instances need not have a static spawn.
    folder = game / "data/spawns"
    sources = Counter()
    for file in folder.rglob("*.xml"):
        root = ElementTree.parse(file).getroot()
        if root.get("enabled", "").lower() != "true":
            continue
        for npc in root.iter("npc"):
            npc_id = int(npc.attrib["id"])
            if npc_id in drops:
                sources[npc_id, file.relative_to(folder)] += int(npc.get("count", 1))
    return sources


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game", type=Path, default=ROOT / "server/game")
    game = parser.parse_args().game
    expected_items, expected = load(STOCK)
    actual_items, actual = load(game)
    counts = Counter(i for groups in expected.values() for _, _, _, entries in groups
                     for i, *_ in entries if i in STONES)
    if set(counts) != set(STONES) or set(expected_items) != set(STONES):
        raise SystemExit(f"Incomplete Interlude reference at {STOCK}")
    errors = []
    for item in STONES:
        if actual_items.get(item) != expected_items[item]:
            errors.append(f"Missing or changed Life Stone {item}")
    for npc in sorted(expected.keys() | actual.keys()):
        if expected.get(npc) != actual.get(npc):
            change = "extra" if npc not in expected else "missing" if npc not in actual else "changed"
            errors.append(f"NPC {npc}: {change} Life Stone drops")

    areas = spawn_sources(STOCK, expected)
    installed = spawn_sources(game, actual)
    for key in sorted(areas.keys() | installed.keys()):
        if areas[key] != installed[key]:
            errors.append(f"NPC {key[0]} in {key[1]}: expected {areas[key]} spawns, got {installed[key]}")

    rates = settings(game / "config/Rates.ini")
    for dimension in ("Chance", "Amount"):
        key = f"Drop{dimension}Multiplier"
        for override in rates[key + "ByItemId"].split(";"):
            if override.strip() and int(override.partition(",")[0]) in STONES:
                errors.append(f"Life Stone override in {key}ByItemId: {override}")
        print(f"{dimension} multipliers: normal x{rates['Death' + key]}, raid x{rates['Raid' + key]}")
    if errors:
        raise SystemExit("\n".join(errors))
    types = Counter(groups[0][0] for groups in actual.values())
    print(f"Interlude OK: {len(counts)} Life Stones, {sum(counts.values())} drops, "
          f"{len(actual)} NPC templates ({dict(sorted(types.items()))})")
    print(f"Static spawns match for {len({npc for npc, _ in areas})} NPC templates")


if __name__ == "__main__":
    main()

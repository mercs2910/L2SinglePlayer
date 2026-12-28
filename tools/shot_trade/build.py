"""Build and test a candidate overlay. Takes an empty work directory and never installs it."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import xml.etree.ElementTree as ET

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
GAME = ROOT / "server/game/data"
SOURCES = ROOT / "L2J_Mobius/L2J_Mobius_CT_0_Interlude/java/org/l2jmobius/gameserver"
JDK = ROOT / "tools/jdk-27/bin"
LIBS = ROOT / "server/libs"
QUESTS = ("Q00116_BeyondTheHillsOfWinter", "Q00327_RecoverTheFarmland",
          "Q00333_HuntOfTheBlackLion", "Q00343_UnderTheShadowOfTheIvoryTower")


def run(*args, cwd=None):
    subprocess.run(list(map(str, args)), check=True, cwd=cwd)


def copy(src, dest):
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(src, dest)


def apply_twice(script, arg, target):
    cmd = ("pwsh", "-NoProfile", "-File", HERE / script, arg, target)
    run(*cmd)
    before = {f: f.read_bytes() for f in target.rglob("*") if f.is_file()}
    run(*cmd)
    if any(f.read_bytes() != data for f, data in before.items()):
        raise RuntimeError(f"{script} changed data on a second run")


def verify_crafting(supply_file):
    supplies = json.loads(supply_file.read_bytes())["items"]
    crafting = json.loads((GAME / "aibots/kb/crafting.json").read_bytes())
    offered = {recipe for c in crafting["crafters"] if c["npc"] == 50111
               for page in c["pages"] for recipe in page["recipes"]}
    ids = {base + offset for base in (1463, 2510, 3948, 5135, 5141, 5147, 5251, 5257, 5263) for offset in range(5)}
    for recipe in ET.parse(GAME / "Recipes.xml").getroot().findall("item"):
        output = recipe.find("production")
        if output is None or int(output.get("id")) not in ids:
            continue
        product = int(output.get("id"))
        if product <= 3952:
            line = supplies[str(product)]
            if line["price"] <= 0 or line["sellers"]:
                raise RuntimeError(f"invalid supply price or sellers for {product}")
        craft = crafting["recipes"][recipe.get("id")]
        cost = [[int(i.get("id")), int(i.get("count"))] for i in recipe.findall("ingredient")]
        if (int(recipe.get("id")) not in offered or craft["prod"] != product or not cost
                or int(output.get("count")) != craft["cnt"] or sorted(cost) != sorted(craft["ing"])):
            raise RuntimeError(f"incorrect recipe at Supply Crafter for {product}")
        ids.remove(product)
    if ids:
        raise RuntimeError(f"missing shot recipes: {ids}")


def build(work):
    work.mkdir(parents=True, exist_ok=True)
    if any(work.iterdir()):
        raise ValueError("Specify an empty work directory")
    sources, data = work / "source", work / "data"
    for name in ("BuyListData", "MultisellData"):
        rel = f"data/xml/{name}.java"
        copy(SOURCES / rel, sources / rel)
    apply_twice("hooks.ps1", "-GameSources", sources)

    npc = "stats/npcs/22100-22199.xml"
    files = [f"scripts/quests/{q}/{q}.java" for q in QUESTS]
    files += [f"scripts/quests/{QUESTS[0]}/32052-01.htm", npc]
    files += [f"scripts/quests/{QUESTS[1]}/30314-{n}.htm" for n in ("01", "03", "06")]
    shops = ["html/merchant/50100.htm", "multisell/custom/9100401.xml"]
    for rel in files + shops:
        copy(GAME / rel, work / "before/data" / rel)
        copy((ROOT / "src/datapack" if rel in shops else GAME) / rel, data / rel)
    kb = "aibots/kb/supplies.json"
    copy(GAME / kb, work / "before/data" / kb)
    copy(ROOT / "kb/supplies.json", data / kb)
    verify_crafting(data / kb)
    apply_twice("quest_rewards.ps1", "-DataRoot", data)
    spoil = ET.parse(data / npc).find('.//npc[@id="22116"]//spoil')
    for item, count in ((1462, 2), (3031, 289)):
        if spoil is None or spoil.find(f'item[@id="{item}"][@min="{count}"][@max="{count}"][@chance="0.5"]') is None:
            raise RuntimeError(f"incorrect spoil for {item}")

    javac = (JDK / "javac", "-proc:none", "-g", "-encoding", "UTF-8")
    jar = work / "shops.jar"
    run(*javac, "-cp", LIBS / "*", "-d", work / "classes", ROOT / "src/aibots/AiShotTrade.java", *sources.rglob("*.java"))
    run(JDK / "jar", "cfM", jar, "-C", work / "classes", ".")
    cp = os.pathsep.join(map(str, [jar, LIBS / "*"]))
    run(*javac, "-cp", cp, "-d", work / "tests", HERE / "ShotTradeTest.java", *data.rglob("*.java"))
    fixture = work / "fixture"
    for rel in ("stats/items", "xsd", "buylists", "multisell"):
        shutil.copytree(GAME / rel, fixture / "data" / rel)
    for label in ("installed", "candidate"):
        if label == "candidate":
            copy(data / shops[1], fixture / "data" / shops[1])
        print(f"Checking {label} shop data", flush=True)
        run(JDK / "java", "-ea", "-Djava.awt.headless=true", f"-Duser.home={work}",
            "-cp", str(work / "tests") + os.pathsep + cp, "org.l2jmobius.gameserver.aibots.ShotTradeTest", cwd=fixture)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("work", type=Path)
    build(parser.parse_args().work.resolve())

"""Compile combat data from Mobius and this server's datapack overlays. No DB or game process."""

import base64
import gzip
import importlib.util
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from xml.etree import ElementTree as ET

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
GAME = ROOT / "server/game"
DATA = GAME / "data/stats"
OVERLAY = ROOT / "src/datapack/stats"
sys.path.insert(0, str(ROOT / "kb/tools"))
import combined_buffs


def overlay(path):
    # Setup copies these files over the stock data. Read each once, even if
    # the local game has not yet been restarted with the new skill pack.
    source = OVERLAY / path
    installed = DATA / path
    if not installed.exists() or source.read_text() != installed.read_text():
        print(f"Using project overlay ahead of installed data: {path}")
    return ET.parse(source)


def rows(pattern, tag):
    for path in sorted(DATA.glob(pattern)):
        yield from ET.parse(path).iter(tag)


def settings(name):
    return dict(
        re.findall(
            r"^(\w+)\s*=[ \t]*([^\r\n]*)",
            (GAME / "config" / name).read_text(),
            re.MULTILINE,
        )
    )


general = settings("General.ini")


def datapack(folder, tag, option):
    yield from rows(f"{folder}/*.xml", tag)
    if general.get(option, "").lower() == "true":
        yield from rows(f"{folder}/custom/*.xml", tag)


cfg = settings("Player.ini")
limits = {
    k: int(cfg[k])
    for k in (
        "MaximumPlayerLevel",
        "MaxPCritRate",
        "MaxMCritRate",
        "MaxPAtk",
        "MaxMAtk",
        "MaxPAtkSpeed",
        "MaxMAtkSpeed",
        "MaxBuffAmount",
        "MaxDanceAmount",
        "MaxEvasion",
    )
}
# Four concurrent debuffs across the player and the target in the planner.
limits["MaxDebuffAmount"] = 4
for key in (
    "RandomizeAutoAttackDamage",
    "RandomizeMagicalSkillDamage",
    "MagicFailures",
    "CalculateMagicSuccessBySkillMagicLevel",
    "ExpertisePenalty",
):
    limits[key] = cfg[key].lower() == "true"
for key, value in settings("Custom/ClassBalance.ini").items():
    if (key.startswith("Pve") or key == "SkillReuseMultipliers") and value.strip():
        raise ValueError(
            f"Review non-default class modifiers in {key} before rebuilding"
        )

bonus = {
    s.tag: {int(t.get("value")): float(t.get("bonus")) for t in s}
    for s in ET.parse(DATA / "statBonus.xml").getroot()
}
hit = {
    s.tag: int(s.get("val")) for s in ET.parse(DATA / "hitConditionBonus.xml").getroot()
}
skills = {int(s.get("id")): s for s in datapack("skills", "skill", "CustomSkillsLoad")}
additional_trees = []
mass_versions = {}
combined = {s.id: s for s in combined_buffs.skills()}
tanks = {s.id: s for s in combined_buffs.tank_skills()}
for name, tree in (("mass_buffs", "MassBuffs"), ("combined_buffs", "CombinedBuffs")):
    extra = overlay(f"skills/custom/{name}.xml")
    additional_trees.append(overlay(f"players/skillTrees/{tree}.xml"))
    for node in extra.iter("skill"):
        i = int(node.get("id"))
        skills[i] = node
        if i >= combined_buffs.MASS:
            mass_versions[i] = i - combined_buffs.MASS
items = {int(s.get("id")): s for s in datapack("items", "item", "CustomItemsLoad")}
kinds = ["BOW", "DAGGER", "DUAL", "DUALFIST", "BLUNT", "SWORD", "POLE"]
elements = ["fire", "water", "wind", "earth", "holy", "dark"]
attack = {
    "pAtk",
    "pAtkSpd",
    "critRate",
    "critRatePos",
    "critDmg",
    "critDmgPos",
    "critDmgAdd",
    "accCombat",
    "mAtk",
    "mAtkSpd",
    "mCritRate",
    "mCritPower",
    "mReuse",
    "pvePhysDmg",
    "pveBowDmg",
    "pveMagicalDmg",
    "holyPower",
}
defence = {
    "pDef",
    "mDef",
    "rEvas",
    "defCritRate",
    "defCritRateAdd",
    "defCritDamage",
    "defCritDamageAdd",
    "magicSuccRes",
}
defence.update(e + "Res" for e in elements)


# Useful for slot planning, even when the skill does not affect outgoing damage.
utility = defence | {
    "maxHp",
    "maxMp",
    "maxCp",
    "regHp",
    "regMp",
    "runSpd",
    "rShld",
    "sDef",
    "cancel",
    "reflectDam",
    "absorbDam",
    "healEffect",
    "cancelVuln",
    "debuffVuln",
    "physicalMpConsumeRate",
    "magicalMpConsumeRate",
    "pReuse",
    "dReuse",
    "danceMpConsumeRate",
    "damageZoneVuln",
    "weightPenalty",
    "breath",
}


def values(s, text):
    text = text.strip()
    if text.startswith("#"):
        return [float(x) for x in s.findtext(f"table[@name='{text}']").split()]
    return [float(text)]


def by_rank(skill, field, default=None):
    result = values(skill, skill.findtext(field, default))
    count = int(skill.get("levels"))
    if len(result) == 1:
        return result * count
    if len(result) != count:
        raise ValueError(f"Unexpected {field} table for skill {skill.get('id')}")
    return result


def conditions(node):
    if node is None:
        return {}
    result = {}
    for part in node.iter():
        if part.tag in ("using", "game", "player"):
            result.update(part.attrib)
        elif part.tag == "not":
            result["invert"] = True
        elif part is not node and part.tag not in ("value", "and"):
            raise ValueError(ET.tostring(node))
    return result


def mods(s, stats):
    result = []
    for op in s.findall("effects/effect/*"):
        stat = op.get("stat")
        if stat not in stats:
            continue
        assert op.tag in ("add", "sub", "mul", "div", "set"), ET.tostring(op)
        assert "order" not in op.attrib
        val = values(s, op.findtext("value", op.text))
        result.append([stat, op.tag, val, conditions(op)])
    return result


# External buffs have a separate skill tree from the character dealing damage.
support = [
    1242,
    1077,
    1086,
    1068,
    1062,
    1240,
    1388,
    1043,
    1059,
    1085,
    1303,
    274,
    275,
    271,
    269,
    272,
    277,
    273,
    276,
    365,
    349,
    1363,
    1356,
    1357,
    1355,
    1413,
    1414,
    4699,
    4700,
    4703,
    1007,
    1251,
    1253,
    1308,
    1309,
    1390,
    1002,
    1003,
    1004,
    1249,
    1261,
    1364,
    1365,
]
# Include non-damage party buffs, protections, songs and dances.
support += [
    1040,
    1036,
    1204,
    1045,
    1048,
    1268,
    1078,
    1087,
    1035,
    1397,
    1044,
    1243,
    1304,
    1307,
    1311,
    1389,
    1010,
    1259,
    1032,
    1033,
    1073,
    1257,
    1182,
    1189,
    1191,
    1232,
    1238,
    1352,
    1353,
    1354,
    1392,
    1393,
    4702,
    1005,
    1006,
    1008,
    1009,
    1250,
    1252,
    1260,
    1282,
    1284,
    1310,
    1362,
    1391,
    1415,
    1416,
    264,
    265,
    266,
    267,
    268,
    270,
    304,
    305,
    306,
    307,
    308,
    309,
    310,
    311,
    363,
    364,
    366,
]
# Keep the original spells for low-level casters and saved builds. Each caster
# hides only those for which they learned a replacement, as in AiCombined.
support = list(dict.fromkeys([*combined, *support, *mass_versions]))
support += [i for i in tanks if skills[i].findtext("isDebuff") != "true"]
spells = [
    1230,
    1235,
    1239,
    1148,
    1177,
    1178,
    1175,
    1184,
    1220,
    1236,
    1231,
    1264,
    1265,
    1266,
    1267,
    1172,
    1274,
    1275,
    1339,
    1340,
    1341,
    1342,
]
effects = {}
magic = {}


def effect(i, category, changes):
    s = skills[i]
    group = s.findtext("abnormalType", "NONE")
    return {
        "id": i,
        "name": s.get("name"),
        "max": int(s.get("levels")),
        "mods": changes,
        "toggle": s.findtext("operateType") == "T",
        "group": group if group != "NONE" else str(i),
        "category": category,
        "requires": conditions(s.find("conditions")) if category == "self" else {},
    }


def support_details(s):
    details = mods(s, utility)
    for trait in s.findall("effects/effect[@name='DefenceTrait']/*"):
        details.append([trait.tag, "add", values(s, trait.text), {}])
    power = s.findtext("effects/effect[@name='MaxHp']/power")
    if power:
        details.append(["hpPercent", "add", values(s, power), {}])
    return details


def register(i):
    if i in effects or i in magic:
        return True
    s = skills[i]
    if i in spells:
        assert s.find("effects/effect[@name='MagicalDamage']") is not None
        magic[i] = {
            "name": s.get("name"),
            "power": values(s, s.findtext("power")),
            "level": values(s, s.findtext("magicLevel")),
            "element": int(s.findtext("element", "-1")),
            "elementPower": int(s.findtext("elementPower", "0")),
            "cast": int(s.findtext("hitTime")) + int(s.findtext("coolTime", "0")),
            "reuse": int(s.findtext("reuseDelay", "0")),
        }
        return True
    passive = s.findtext("operateType") == "P"
    personal = not passive and i not in support
    if personal and (
        s.findtext("targetType") != "SELF" or s.findtext("isDebuff") == "true"
    ):
        return False
    changes = mods(s, attack)
    if i in support:
        category = "music" if s.findtext("isMagic") == "3" else "support"
    elif changes:
        category = "passive" if passive else "self"
    else:
        return False
    effects[i] = effect(i, category, changes)
    if i in support:
        e = effects[i]
        details = support_details(s)
        if i in combined:
            spec = combined[i]
            assert spec.name == e["name"] and spec.types[0] == e["group"]
            assert len(spec.grades) == e["max"]
            e["pair"] = {
                "types": spec.types,
                "replaces": spec.old,
                "strength": values(s, s.findtext("abnormalLevel")),
                "note": spec.note,
            }
            # The server handles reflection of all incoming damage in Java,
            # separately from Interlude's melee reflect stat.
            if "allDamage" in spec.stats:
                details.append(["allDamage", "add", spec.stats["allDamage"], {}])
        if details:
            e["details"] = details
        if not changes and not details:
            raise ValueError(f"Missing skill description for {i}")
        if i in mass_versions:
            e["massOf"] = mass_versions[i]
        target = s.findtext("targetType")
        if target in ("PARTY", "PARTY_CLAN"):
            e["party"] = True
            # RequestDispel and AiBattleSet.drop use the same three skill flags.
            # A party plan always keeps its music identical across all members.
            if (
                category != "music"
                and s.findtext("canBeDispeled", "true").lower() == "true"
                and s.findtext("stayAfterDeath", "false").lower() == "false"
                and s.findtext("isDebuff", "false").lower() == "false"
            ):
                e["removable"] = True
        elif category == "music":
            raise ValueError(f"Review non-party music skill {i}")
        if target == "PARTY_CLAN":
            e["clan"] = True
        if (
            i in combined
            or i in mass_versions
            or i + combined_buffs.MASS in mass_versions
        ):
            e["duration"] = int(s.findtext("abnormalTime"))
            # MP is paid in two stages, once at cast start and again on completion.
            initial = by_rank(s, "mpInitialConsume", "0")
            e["mp"] = [
                int(a + b) for a, b in zip(initial, by_rank(s, "mpConsume", "0"))
            ]
            if i in combined:
                assert tuple(e["mp"]) == spec.mp and spec.duration == e["duration"]
                e["pair"]["tooltip"] = [
                    combined_buffs.description(spec, n) for n in range(e["max"])
                ]
    return True


for i in support + [4267]:
    if not register(i):
        raise ValueError(f"Missing combat effect {i}")

# Tank auras and the Dark Avenger's offensive skill are learned through the
# same extension. Crusher targets enemies, never a fourth friendly aura.
debuffs = []
for i, spec in tanks.items():
    skill = skills[i]
    if i not in support:
        debuffs.append(i)
        effects[i] = effect(i, "debuff", mods(skill, attack))
        effects[i]["defence"] = mods(skill, defence)
        effects[i]["details"] = support_details(skill)
    e = effects[i]
    assert spec.name == e["name"] and len(spec.grades) == e["max"]
    reuse = by_rank(skill, "reuseDelay")
    assert skill.findtext("staticReuse") == "true" and all(v % 1000 == 0 for v in reuse)
    e["duration"] = int(skill.findtext("abnormalTime"))
    e["tank"] = {
        "job": spec.jobs[0],
        "levels": spec.grades,
        "reuse": [int(v / 1000) for v in reuse],
        "cost": by_rank(skill, "hpConsume" if i in support else "mpConsume"),
        "tooltip": [combined_buffs.description(spec, n) for n in range(e["max"])],
    }
    if i in debuffs:
        e["tank"]["power"] = by_rank(skill, "power")
        assert tuple(e["tank"]["power"]) == combined_buffs.CRUSHER_POWER
    expected_cost = spec.mp if i in debuffs else combined_buffs.TANK_COST
    assert tuple(e["tank"]["cost"]) == expected_cost
    assert e["duration"] == spec.duration and tuple(reuse) == spec.reuse
    for stat in ("manaBurn", "healPerSecond"):
        if stat in spec.stats:
            e["details"].append([stat, "add", spec.stats[stat], {}])
    heal = skill.findtext("effects/effect[@name='HealPercent']/power")
    if heal:
        e["details"].append(["instantHeal", "add", values(skill, heal), {}])

classes = {
    int(c.get("classId")): {"name": c.get("name")}
    for c in rows("players/classList.xml", "class")
}
for root in rows("players/templates/*/*.xml", "list"):
    c = classes[int(root.findtext("classId"))]
    c["base"] = {
        stat: int(root.findtext("staticData/base" + stat))
        for stat in ("STR", "DEX", "WIT", "INT")
    }
class_skills = set()
summons = {}
for tree in rows("players/skillTrees/*/*.xml", "skillTree"):
    c = classes[int(tree.get("classId"))]
    # SkillTreeData uses this parent. The display list disagrees for
    # Bladedancer and Elemental Master (it skips Elemental Summoner).
    c["parent"] = int(tree.get("parentClassId", "-1"))
    c["learn"] = []
    c["gives"] = []
    for t in tree.findall("skill"):
        i = int(t.get("skillId"))
        class_skills.add(i)
        level, rank = int(t.get("getLevel")), int(t.get("skillLevel"))
        if i in support:
            c["gives"].append([level, i, rank])
        elif i in (1331, 1332):  # Summon Feline Queen / Unicorn Seraphim
            npc = skills[i].findtext("effects/effect[@name='Summon']/npcId")
            summons[int(values(skills[i], npc)[rank - 1])] = (c, level)
        elif i == 239 or register(i):
            c["learn"].append([level, i, rank])
for c in classes.values():
    assert "base" in c and "learn" in c, c

# Class extensions live at the root of skillTrees, outside the profession
# folders. Append them without resetting the stock parent or learned skills.
for extension in additional_trees:
    for tree in extension.iter("skillTree"):
        c = classes[int(tree.get("classId"))]
        for t in tree.findall("skill"):
            i = int(t.get("skillId"))
            rank = int(t.get("skillLevel"))
            assert (i in support or i in tanks) and 1 <= rank <= effects[i]["max"], (
                t.attrib
            )
            if i in tanks:
                assert int(t.get("getLevel")) == tanks[i].grades[rank - 1]
            c["gives"].append([int(t.get("getLevel")), i, rank])


# Debuffs are assumed landed. Vortices are available both as direct spells
# and as persistent debuffs, hence this separate pass over the class skills.
for i in sorted(class_skills):
    skill = skills[i]
    if skill.findtext("isDebuff") != "true":
        continue
    outgoing = mods(skill, attack)
    incoming = mods(skill, defence)
    # Block Wind Walk has no direct damage modifier, but also blocks the
    # combined Movement spell. The same lock applies to Block Shield / Combat.
    if outgoing or incoming or skill.findtext("abnormalType") == "SPEED_UP":
        effects[i] = effect(i, "debuff", outgoing)
        effects[i]["defence"] = incoming
        if not outgoing and not incoming:
            effects[i]["details"] = support_details(skill)
        debuffs.append(i)


def client_rgb565(value):
    # Match ue2-assets/src/texture.rs exactly, including the rounding to 8 bits.
    return (
        ((value >> 11 & 31) * 255 + 15) // 31,
        ((value >> 5 & 63) * 255 + 31) // 63,
        ((value & 31) * 255 + 15) // 31,
    )


def build_icon_reader(workspace, folder):
    # Share the client's pinned compiler and downloaded crates, but never its
    # target directory. A simultaneous client rebuild can remove files between
    # cargo finishing the library and rustc linking the icon reader.
    env = os.environ.copy()
    env["CARGO_PROFILE_DEV_DEBUG"] = "0"
    env["CARGO_PROFILE_DEV_INCREMENTAL"] = "false"
    toolchain = ROOT.parent / "tools/rust"
    if (toolchain / "cargo/bin").is_dir():
        env["CARGO_HOME"] = str(toolchain / "cargo")
        env["RUSTUP_HOME"] = str(toolchain / "rustup")
        env["PATH"] = str(toolchain / "cargo/bin") + os.pathsep + env["PATH"]
    opts = {"cwd": workspace, "env": env, "text": True}
    output = subprocess.check_output(
        [
            "cargo",
            "build",
            "--locked",
            "--offline",
            "--target-dir",
            folder / "target",
            "-p",
            "killer-assets",
            "--message-format=json-render-diagnostics",
        ],
        **opts,
    )
    library = next(
        Path(file)
        for item in map(json.loads, output.splitlines())
        if item["reason"] == "compiler-artifact"
        and item["target"]["name"] == "killer_assets"
        for file in item["filenames"]
        if file.endswith(".rlib")
    )
    reader = folder / ("skill_icons.exe" if os.name == "nt" else "skill_icons")
    subprocess.run(
        [
            "rustc",
            "--edition=2024",
            HERE / "skill_icons.rs",
            "-L",
            f"dependency={library.parent / 'deps'}",
            "--extern",
            f"killer_assets={library}",
            "-o",
            reader,
        ],
        check=True,
        **opts,
    )
    return reader


def native_icons(workspace):
    ids = [i for i, e in effects.items() if e["category"] != "passive"]
    with tempfile.TemporaryDirectory(prefix="aden-dps-") as temp:
        folder = Path(temp)
        reader = build_icon_reader(workspace, folder)
        subprocess.run(
            [reader, ROOT / "client", folder],
            input="\n".join(map(str, ids)),
            check=True,
            text=True,
        )
        icons = {
            i: "data:image/png;base64,"
            + base64.b64encode((folder / f"{i}.png").read_bytes()).decode("ascii")
            for i in ids
        }
        for mass, single in mass_versions.items():
            if icons[mass] == icons[single]:
                raise ValueError(f"Missing client mass icon for {mass}")
        return icons


def client_icons():
    native = ROOT.parent / "lineage-rust"
    if (native / "crates/killer-assets/src/combined.rs").exists():
        return native_icons(native)
    print(
        "No native client sources. Using original Interlude icons without custom frames."
    )
    # Same texture reader as the local crystal calculator. The skill icon
    # names in the installed XML were checked against Interlude skillgrp.dat.
    # Load a private copy so the original item converter stays unchanged.
    path = HERE.parents[1] / "kb/tools/gen_item_icons.py"
    spec = importlib.util.spec_from_file_location("dps_icons", path)
    art = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(art)
    art.rgb565 = client_rgb565

    archive = art.utx_load(str(HERE.parents[1] / "client/systextures/Icon.utx"))
    names, textures = art.utx_tables(archive)
    icons = {}
    for i, e in effects.items():
        if e["category"] == "passive":
            continue
        name = skills[i].findtext("icon", "").lower().removeprefix("icon.")
        if name not in textures:
            raise ValueError(f"Missing client icon for {i}: {name}")
        offset, size = textures[name]
        props, pos = art.texture_props(archive, names, offset, offset + size)
        pixels, w, h = art.first_mip(archive, pos, offset + size)
        fmt = props.get("Format", art.FORMAT_DXT1)
        if (w, h, fmt, len(pixels)) != (32, 32, art.FORMAT_DXT1, 512):
            raise ValueError(f"Unexpected client texture format for {name}")
        png = art.png(art.decode(pixels, w, h, fmt))
        icons[i] = "data:image/png;base64," + base64.b64encode(png).decode("ascii")
    return icons


def settings_of(item):
    return {v.get("name"): v.get("val") for v in item.findall("set")}


def equipment_skills(item, path):
    result = []
    for t in item.findall(path):
        i = int(t.get("id"))
        kind = t.get("type", "NORMAL")
        if (
            i in skills
            and kind in ("NORMAL", "ON_ENCHANT_4")
            and skills[i].findtext("operateType") == "P"
            and register(i)
        ):
            result.append([i, int(t.get("level")), 4 if kind == "ON_ENCHANT_4" else 0])
    return result


weapons = {}
for i, item in items.items():
    if item.get("type") != "Weapon":
        continue
    attr = settings_of(item)
    kind = attr.get("weapon_type")
    stats = {s.get("type"): float(s.text) for s in item.findall("stats/stat")}
    if (
        attr.get("for_npc") == "true"
        or kind not in kinds
        or not stats.get("pAtk")
        or not stats.get("pAtkSpd")
        or not stats.get("critRate")
    ):
        continue
    weapons[i] = {
        "id": i,
        "name": item.get("name"),
        "kind": kind,
        "grade": attr.get("crystal_type", "NONE"),
        "two": attr.get("bodypart") == "lrhand",
        "reuse": int(attr.get("reuse_delay", 0)),
        "pa": stats["pAtk"],
        "ma": stats.get("mAtk", 6),
        "speed": stats["pAtkSpd"],
        "acc": stats.get("accCombat", 0),
        "crit": stats["critRate"],
        "rand": stats.get("randomDamage", 0),
        "skills": equipment_skills(item, "skills/skill"),
    }

sets = {}
for s in rows("armorsets/*_grade.xml", "set"):
    chest = items[int(s.find("chest").get("id"))]
    attr = settings_of(chest)
    sets[int(s.get("id"))] = {
        "name": chest.get("name"),
        "grade": attr.get("crystal_type", "NONE"),
        "kind": attr.get("armor_type", "NONE"),
        "skills": equipment_skills(s, "skill"),
        "base": {
            stat: int(s.find(stat.lower()).get("val"))
            for stat in ("STR", "DEX", "INT", "WIT")
            if s.find(stat.lower()) is not None
        },
    }
jewels = {}
for i in (6658, 6660, 6662, 6657, 8191):
    item = items[i]
    jewels[i] = {
        "name": item.get("name"),
        "grade": settings_of(item)["crystal_type"],
        "skills": equipment_skills(item, "skills/skill"),
    }


# Keep normal monsters only. Resolve fixed defensive passives once at build time.
def at(series, level):
    return series[0] if len(series) == 1 else series[level - 1]


def monster(npc):
    lvl = int(npc.get("level"))
    st = npc.find("stats")
    df = st.find("defence")
    mod = (lvl + 89) / 100
    # CreatureTemplate loads these through StatSet.getInt (Number.intValue).
    stats = {
        "pDef": max(1, int(float(df.get("physical")))) * mod,
        "mDef": max(1, int(float(df.get("magical"))))
        * mod
        * bonus["MEN"][int(st.get("men"))],
        "rEvas": 6 * int(st.get("dex")) ** 0.5 + lvl + (lvl - 67 if lvl > 69 else 0),
    }
    res = st.find("attribute/defence")
    if res is not None:
        for e in elements:
            stats[e + "Res"] = int(res.get(e, "0"))
    ops = []
    for t in npc.findall("skillList/skill"):
        s = skills.get(int(t.get("id")))
        if s is None or s.findtext("operateType") != "P":
            continue
        rank = int(t.get("level"))
        for key, op, series, cond in mods(s, defence):
            if not cond:
                ops.append((key, op, at(series, rank)))
        for trait in s.findall("effects/effect[@name='DefenceTrait']/*"):
            if trait.tag in kinds:
                v = at(values(s, trait.text), rank)
                if v < 100:
                    stats[trait.tag] = stats.get(trait.tag, 1) * (1 + v / 100)
    for key, op, val in sorted(ops, key=lambda row: row[1] in ("add", "sub")):
        orig = stats.get(
            key, 1 if key in ("magicSuccRes", "defCritRate", "defCritDamage") else 0
        )
        stats[key] = {"mul": orig * val, "add": orig + val, "sub": orig - val}[op]
    stats["rEvas"] = min(limits["MaxEvasion"], int(stats["rEvas"] + 0.5))
    return dict(
        name=npc.get("name")
        + (" · двійник" if 50200 <= int(npc.get("id")) <= 50209 else ""),
        level=lvl,
        **{k: v for k, v in stats.items() if v or k == "rEvas"},
    )


monsters = {}
for n in datapack("npcs", "npc", "CustomNpcData"):
    npc_id = int(n.get("id"))
    if npc_id in summons:
        # The summon rank and the ranks of its two party buffs are different.
        caster, level = summons[npc_id]
        for t in n.findall("skillList/skill"):
            i = int(t.get("id"))
            if i in support:
                caster["gives"].append([level, i, int(t.get("level"))])
    if (
        n.get("name")
        and n.get("type") == "Monster"
        and n.find("stats/defence") is not None
    ):
        monsters[npc_id] = monster(n)

missing = (set(support) | tanks.keys()) - {
    i for c in classes.values() for _, i, _ in c["gives"]
}
if missing:
    raise ValueError(f"No support class for buffs {sorted(missing)}")
data = {
    "classes": classes,
    "weapons": weapons,
    "sets": sets,
    "jewels": jewels,
    "effects": effects,
    "magic": magic,
    "monsters": monsters,
    "limits": limits,
    "bonus": bonus,
    "hit": hit,
    "support": support,
    "debuffs": debuffs,
    "icons": client_icons(),
}
print(" · ".join(f"{k} {len(v)}" for k, v in data.items()))
# The standalone exporter embeds the data twice (runtime and editable sources).
# Compress the repetitive tables, keeping already compressed PNGs byte-exact
# and the limits available to the TypeScript compiler.
snapshot = {"limits": data.pop("limits"), "icons": data.pop("icons")}
tables = json.dumps(data, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
snapshot["tables"] = base64.b64encode(gzip.compress(tables, mtime=0)).decode("ascii")
(HERE / "src/server.json").write_text(
    json.dumps(snapshot, separators=(",", ":")), encoding="utf-8"
)

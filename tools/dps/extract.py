"""Compile only public combat data from the installed Mobius datapack. No DB or game process."""

import base64
import importlib.util
import json
import re
from pathlib import Path
from xml.etree import ElementTree as ET

HERE = Path(__file__).resolve().parent
GAME = HERE.parents[1] / "server/game"
DATA = GAME / "data/stats"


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
    "damageZoneVuln",
    "weightPenalty",
    "breath",
}


def values(s, text):
    text = text.strip()
    if text.startswith("#"):
        return [float(x) for x in s.findtext(f"table[@name='{text}']").split()]
    return [float(text)]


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
# Include non-damage party buffs, protections, songs and dances. Mass versions
# share their single-target effect and icon and do not take a second slot.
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
    if not changes:
        effects[i]["details"] = support_details(s)
        if not effects[i]["details"]:
            raise ValueError(f"Missing skill description for {i}")
    return True


for i in support + [4267]:
    if not register(i):
        raise ValueError(f"Missing combat effect {i}")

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


# Debuffs are assumed landed. Vortices are available both as direct spells
# and as persistent debuffs, hence this separate pass over the class skills.
debuffs = []
for i in sorted(class_skills):
    skill = skills[i]
    if skill.findtext("isDebuff") != "true":
        continue
    outgoing = mods(skill, attack)
    incoming = mods(skill, defence)
    if outgoing or incoming:
        effects[i] = effect(i, "debuff", outgoing)
        effects[i]["defence"] = incoming
        debuffs.append(i)


def client_rgb565(value):
    # Match ue2-assets/src/texture.rs exactly, including the rounding to 8 bits.
    return (
        ((value >> 11 & 31) * 255 + 15) // 31,
        ((value >> 5 & 63) * 255 + 31) // 63,
        ((value & 31) * 255 + 15) // 31,
    )


def client_icons():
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

missing = set(support) - {i for c in classes.values() for _, i, _ in c["gives"]}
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
(HERE / "src/server.json").write_text(
    json.dumps(data, separators=(",", ":"), ensure_ascii=False)
)

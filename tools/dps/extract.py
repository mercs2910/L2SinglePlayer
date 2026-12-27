"""Compile only public combat data from the installed Mobius datapack. No DB or game process."""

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


# Only effects that can change outgoing damage. Use the character's actual
# class tree for learned skills and keep external support independent of it.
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
    if not changes:
        return False
    group = s.findtext("abnormalType", "NONE")
    effects[i] = {
        "id": i,
        "name": s.get("name"),
        "max": int(s.get("levels")),
        "mods": changes,
        "toggle": s.findtext("operateType") == "T",
        "group": group if group != "NONE" else str(i),
        "category": "passive"
        if passive
        else "self"
        if personal
        else "music"
        if s.findtext("isMagic") == "3"
        else "support",
        "requires": conditions(s.find("conditions")) if personal else {},
    }
    return True


for i in support + [4267]:
    if not register(i):
        raise ValueError(f"Missing combat effect {i}")

classes = {
    int(c.get("classId")): {
        "name": c.get("name"),
        "parent": int(c.get("parentClassId", "-1")),
    }
    for c in rows("players/classList.xml", "class")
}
for root in rows("players/templates/*/*.xml", "list"):
    c = classes[int(root.findtext("classId"))]
    c["base"] = {
        stat: int(root.findtext("staticData/base" + stat))
        for stat in ("STR", "DEX", "WIT", "INT")
    }
for tree in rows("players/skillTrees/*/*.xml", "skillTree"):
    c = classes[int(tree.get("classId"))]
    c["learn"] = []
    for t in tree.findall("skill"):
        i = int(t.get("skillId"))
        if i not in support and (i in (239, 1405) or register(i)):
            c["learn"].append([int(t.get("getLevel")), i, int(t.get("skillLevel"))])
for c in classes.values():
    assert "base" in c and "learn" in c, c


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


monsters = {
    int(n.get("id")): monster(n)
    for n in datapack("npcs", "npc", "CustomNpcData")
    if n.get("name")
    and n.get("type") == "Monster"
    and n.find("stats/defence") is not None
}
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
}
print(" · ".join(f"{k} {len(v)}" for k, v in data.items()))
(HERE / "src/server.json").write_text(
    json.dumps(data, separators=(",", ":"), ensure_ascii=False)
)

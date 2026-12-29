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
    # The new profession trees replace individual stock files, in addition
    # to the root-level trees that extend them. Never read both copies.
    paths = {p.relative_to(DATA) for p in DATA.glob(pattern)}
    overrides = {p.relative_to(OVERLAY) for p in OVERLAY.glob(pattern)}
    for path in sorted(paths | overrides):
        root = overlay(path) if path in overrides else ET.parse(DATA / path)
        yield from root.iter(tag)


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
durations = {}
if cfg.get("EnableModifySkillDuration", "").lower() == "true":
    durations = {
        int(i): int(seconds)
        for i, seconds in re.findall(r"(\d+),(\d+)", cfg["SkillDurationList"])
    }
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
additional_trees = [
    overlay(path.relative_to(OVERLAY))
    for path in sorted((OVERLAY / "players/skillTrees").glob("*.xml"))
]
mass_versions = {
    i: i - combined_buffs.MASS
    for tree in additional_trees
    for row in tree.iter("skill")
    if (i := int(row.get("skillId"))) >= combined_buffs.MASS
}
combined = {s.id: s for s in combined_buffs.skills()}
tanks = {s.id: s for s in combined_buffs.tank_skills()}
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
    "darkPower",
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
    "regCp",
    "physicalSkillPower",
    "pAtkRange",
    "transDamToPlayer",
    "vengeanceMdam",
    "reflectSkillPhysic",
    "reflectSkillMagic",
    "manaCharge",
    "runSpd",
    "rShld",
    "sDef",
    "shieldDefAngle",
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
            for k, v in part.attrib.items():
                if k == "kind" and k in result:
                    # Potential Ability requires BOTH a dagger and light armor.
                    result.setdefault("also", []).append(v)
                else:
                    result[k] = v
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
# Persistent, short and triggered effects that can be supplied by the new
# professions. Only actual learned ranks go into a player's support pool.
support += [
    11061,
    11071,
    11072,
    11106,
    11107,
    11155,
    11156,
    11157,
    341,
    11226,
    11229,
    11230,
    11232,
    11234,
    1410,
    1418,
    11300,
    11301,
    11305,
    11306,
    11307,
    1411,
    11350,
    11351,
    11352,
    11353,
    11354,
    11355,
    11361,
    11362,
    11363,
    1427,
]
# Effects granted by another skill, for manual "while active" comparisons.
# 11112–11118 share one abnormal effect at identical ranks (Counter Rhythm).
triggered_by = {11173: 11172, 11315: 11305, 11359: 11358, 11365: 11364}
self_triggers = {
    11075: 11074,
    11077: 11076,
    11102: 11101,
    11112: 11103,
    11160: 11159,
    11162: 11161,
    11168: 11164,
    11169: 11165,
    11170: 11166,
    11171: 11167,
    11175: 11174,
}
support += list(triggered_by)
# Keep the original spells for low-level casters and saved builds. Each caster
# hides only those for which they learned a replacement, as in AiCombined.
support = list(dict.fromkeys([*combined, *support, *mass_versions]))
support += [i for i in tanks if skills[i].findtext("isDebuff") != "true"]
spells = [
    49,
    11220,
    11221,
    11222,
    11290,
    11296,
    11366,
    11367,
    11368,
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

# AiSmith.separate delegates to the corresponding AiFamily. "Separate" also
# covers the short song/dance (isMagic=0), neither is one of the 12 rhythms.
separate = {
    11071,
    11072,
    *self_triggers,
    *triggered_by,
    11106,
    11107,
    11155,
    11156,
    11157,
    11223,
    11224,
    11226,
    11229,
    11230,
    11232,
    11234,
    11300,
    11301,
    11361,
    1284,
}
# A situational skill is valid in a manual build but is not part of a routine
# rebuff. In particular AiBattleSet deliberately no longer casts 1284.
situational = {
    1284,
    1410,
    1411,
    1418,
    1427,
    341,
    11156,
    11157,
    11163,
    11223,
    11224,
    11226,
    11229,
    11230,
    11232,
    11234,
    11300,
    11301,
    11361,
    11063,
    11083,
    438,
    *triggered_by,
    *self_triggers,
}
knight_casts = {11155, 11156, 11157, 11173, 341, *tanks}
personal = {
    *self_triggers,
    121,
    291,
    318,
    335,
    428,
    438,
    11063,
    11083,
    11151,
    91,
    11074,
    11084,
    11085,
    11086,
    11108,
    11109,
    11158,
    11163,
    11179,
    11180,
    11181,
    11182,
    11223,
    11224,
    350,
    351,
    288,
    322,
    112,
    196,
}


def combat_values(group, array):
    """Values applied by game hooks instead of a Buff stat function."""
    source = (ROOT / f"src/aibots/Ai{group}Data.java").read_text()
    return list(
        map(
            int, re.search(r"\b" + array + r" = \{ ([0-9, ]+) \}", source)[1].split(",")
        )
    )


special = {
    1284: ("allDamage", combat_values("Orcs", "REFLECTED")),
    11361: ("barrier", combat_values("Orcs", "BARRIER")),
    11234: ("vampireAll", combat_values("Healers", "VAMPIRE_PART")),
    11224: ("healPower", combat_values("Healers", "DIVINE_HEAL")),
    11223: ("healPowerPercent", [40]),
    11226: ("damageToMp", [10]),
}


def timing(e, skill):
    i = e["id"]
    times = by_rank(skill, "abnormalTime", "0")
    if i in durations:
        times = [durations[i]]
    if max(times):
        e["duration"] = int(times[-1])
        if len(set(times)) > 1:
            e["durations"] = list(map(int, times))
    delay = by_rank(skill, "reuseDelay", "0")
    if max(delay):
        e["reuse"] = [n / 1000 for n in delay]
    if skill.findtext("itemConsumeId") == "3031":
        e["ore"] = by_rank(skill, "itemConsumeCount", "0")
    initial = by_rank(skill, "mpInitialConsume", "0")
    e["mp"] = [int(a + b) for a, b in zip(initial, by_rank(skill, "mpConsume", "0"))]
    if skill.findtext("hpConsume"):
        e["hp"] = by_rank(skill, "hpConsume")
    if i in separate:
        e["separate"] = True
    if i in situational:
        e["situational"] = True
    if i in knight_casts:
        e["knight"] = True
    if i in triggered_by or i in self_triggers:
        e["trigger"] = triggered_by.get(i) or self_triggers[i]
    if skill.findtext("targetType") == "PARTY_OTHER":
        e["other"] = True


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
            "reuse": by_rank(s, "reuseDelay", "0"),
            "fixed": s.findtext("staticReuse") == "true",
        }
        return True
    passive = s.findtext("operateType") == "P"
    on_servitor = s.findtext("targetType") == "SERVITOR"
    if (
        not passive
        and i not in support
        and not on_servitor
        and (s.findtext("targetType") != "SELF" or s.findtext("isDebuff") == "true")
    ):
        return False
    # AiSpoiler.toss uses the first four ranks of 11068 for heads and
    # the last four for tails. The learned skill and client icon are 11061.
    applied = skills[11068] if i == 11061 else s
    changes = mods(applied, attack)
    if i in support:
        category = "music" if s.findtext("isMagic") == "3" else "support"
    elif changes or i in personal or i in (11152, 11153, 429, 11070, 11110, 232):
        category = "passive" if passive else "self"
    else:
        return False
    effects[i] = effect(i, category, changes)
    if on_servitor:
        effects[i]["servitor"] = True
    if passive and (details := support_details(s)):
        effects[i]["details"] = details
    if not passive:
        e = effects[i]
        timing(e, s)
        details = support_details(applied)
        if i == 11173:
            # Ready to Fight's parent targets PARTY despite the hidden
            # buff using ONE for each party member.
            e["party"] = True
        if i == 11083:
            for stat, name in [
                ("instantCp", "CpHeal"),
                ("cpPerSecond", "CpHealOverTime"),
            ]:
                details.append(
                    [
                        stat,
                        "add",
                        values(s, s.findtext(f"effects/effect[@name='{name}']/power")),
                        {},
                    ]
                )
        if i == 11061:
            e["party"] = True
            e["group"] = applied.findtext("abnormalType")
            e["duration"] = int(applied.findtext("abnormalTime"))
            for op in changes:
                op[2] = op[2][: e["max"]]
            for op in details:
                op[2] = op[2][e["max"] :]
        if i in special:
            stat, numbers = special[i]
            assert len(numbers) in (1, e["max"]), (i, numbers)
            details.append([stat, "add", numbers, {}])
        if i == 11230:
            details.append(
                [
                    "manaPerSecond",
                    "add",
                    values(
                        s, s.findtext("effects/effect[@name='ManaHealOverTime']/power")
                    ),
                    {},
                ]
            )
        if i == 11361:
            # AiOrcs.castTime modifies skillTime itself before calcAtkSpd
            # rounds it. It changes neither casting speed nor skill reuse.
            changes.append(["castTime", "mul", [0.85], {}])
            details.append(["manaBurn", "add", [50], {}])
        if i in (11305, 31305):
            e["counter"] = mods(skills[11315], attack)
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
        if not changes and not details and i not in situational:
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
# Summon skill -> NPC of every rank. The buffers, the siege machines and the
# skills of unfinished summons (AiPet) deal no damage of their own.
servitor_npcs = {}
not_fighters = {13, 299, 301, 448, 1331, 1332, 1333}


def summoned(i):
    npc = skills[i].findtext("effects/effect[@name='Summon']/npcId")
    if npc is None or i in not_fighters:
        return None
    return [int(x) for x in values(skills[i], npc)]


class_trees = list(rows("players/skillTrees/*/*.xml", "skillTree"))
for tree in class_trees:
    c = classes[int(tree.get("classId"))]
    # SkillTreeData uses this parent. The display list disagrees for
    # Bladedancer and Elemental Master (it skips Elemental Summoner).
    c["parent"] = int(tree.get("parentClassId", "-1"))
    c["learn"], c["gives"], c["inflicts"] = [], [], []
for extension in additional_trees:
    # A new grant can otherwise disappear without changing any compiled
    # rows. Review its stacking, activation and slot rules before publishing.
    for grant in extension.iter("skill"):
        i = int(grant.get("skillId"))
        skill = skills[i]
        if (
            skill.findtext("targetType")
            in ("PARTY", "PARTY_CLAN", "PARTY_OTHER", "ONE")
            and skill.find("effects/effect[@name='Buff']") is not None
            and i not in support
        ):
            raise ValueError(f"Review new support grant {i} {skill.get('name')}")
        if (
            skill.find("effects/effect[@name='MagicalDamage']") is not None
            and i not in spells
        ):
            raise ValueError(f"Review new direct spell {i} {skill.get('name')}")
    class_trees.extend(extension.iter("skillTree"))
for tree in class_trees:
    c = classes[int(tree.get("classId"))]
    for t in tree.findall("skill"):
        i = int(t.get("skillId"))
        class_skills.add(i)
        level, rank = int(t.get("getLevel")), int(t.get("skillLevel"))
        for trigger, parent in triggered_by.items():
            if i == parent:
                c["gives"].append([level, trigger, rank])
        for trigger, parent in self_triggers.items():
            if i == parent:
                if not register(trigger):
                    raise ValueError(f"Missing triggered effect {trigger} of {i}")
                # Forge Guardian always builds up to five stacks. Endurance
                # is capped by the passive rank (AiSmith.next/AiKnights.next).
                cap = effects[trigger]["max"] if trigger == 11077 else rank
                assert 1 <= cap <= effects[trigger]["max"]
                c["learn"].append([level, trigger, cap])
        if i in support or i in tanks:
            assert 1 <= rank <= effects[i]["max"], t.attrib
            if i in tanks:
                assert level == tanks[i].grades[rank - 1]
            c["gives"].append([level, i, rank])
        elif i in (1331, 1332):  # Summon Feline Queen / Unicorn Seraphim
            npc = skills[i].findtext("effects/effect[@name='Summon']/npcId")
            summons[int(values(skills[i], npc)[rank - 1])] = (c, level)
        elif npcs := summoned(i):
            servitor_npcs[i] = npcs
            c["learn"].append([level, i, rank])
        elif i == 239 or register(i):
            c["learn"].append([level, i, rank])
for c in classes.values():
    assert "base" in c and "learn" in c, c

# Debuffs are assumed landed. Vortices are available both as direct spells
# and as persistent debuffs, hence this separate pass over the class skills.
for i in sorted(class_skills | {11079, 11184, 11185, 11310, 11311, 11312, 11313}):
    skill = skills[i]
    if skill.findtext("isDebuff") != "true" or i in tanks:
        continue
    outgoing = mods(skill, attack)
    incoming = mods(skill, defence)
    if i == 11235:
        # Stigma modifies the defender's melee weapon traits, including
        # existing monster resistances. It never modifies a bow or a spell.
        for trait in skill.findall("effects/effect[@name='DefenceTrait']/*"):
            incoming.append(
                [trait.tag, "mul", [1 + x / 100 for x in values(skill, trait.text)], {}]
            )
    # Block Wind Walk has no direct damage modifier, but also blocks the
    # combined Movement spell. The same lock applies to Block Shield / Combat.
    if (
        outgoing
        or incoming
        or skill.findtext("abnormalType") == "SPEED_UP"
        or i in (342, 11178, 1367, 11298)
    ):
        effects[i] = effect(i, "debuff", outgoing)
        effects[i]["defence"] = incoming
        effects[i]["details"] = [
            op
            for op in support_details(skill)
            if op[0] not in defence and op[0] not in {*kinds, "FIST", "DUALDAGGER"}
        ]
        if skill.findtext("abnormalTime"):
            timing(effects[i], skill)
        debuffs.append(i)

# Keep target debuffs separate from the buff pool. They are never cast as
# part of the routine rebuff and can also come from outside the party.
for tree in class_trees:
    c = classes[int(tree.get("classId"))]
    for t in tree.findall("skill"):
        i = int(t.get("skillId"))
        if i in debuffs:
            c["inflicts"].append([int(t.get("getLevel")), i, int(t.get("skillLevel"))])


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


def kits():
    # Gear and dyes by level (kb/tools/kb_class_kits.py), under the final profession.
    symbols = {
        int(h.get("dyeId")): h.find("stats").attrib for h in rows("hennaList.xml", "henna")
    }
    result = {}
    source = json.loads((ROOT / "kb/class_gear.json").read_text(encoding="utf-8"))["kits"]
    for job, c in classes.items():
        kit = source.get(str(c["parent"]))
        if not kit:
            continue
        dyes = []
        for d in kit["dyes"]:
            total = {
                stat: min(5, sum(int(symbols[i].get(stat.lower())) for i in d["ids"]))
                for stat in ("STR", "DEX", "CON", "INT", "WIT", "MEN")
            }
            text = " ".join(f"{k}{v:+d}" for k, v in total.items() if v)
            dyes.append([d["from"], {k: total[k] for k in ("STR", "DEX", "INT", "WIT")}, text])
        # 0: a book (Tome of Blood) has no attack type here, the page takes its usual weapon.
        tiers = [
            [t["from"], t["item"] if t["item"] in weapons else 0, t["set"]] for t in kit["tiers"]
        ]
        result[job] = {"tiers": tiers, "dyes": dyes}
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
    if npc.findtext("race") == "UNDEAD":
        stats["undead"] = 1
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


# Shaped as a weapon with its own level and base stats: a servitor hits by the
# same formulas as its owner (Formulas.addFuncsToNewCharacter), without items.
# The server does not read the accuracy and the random spread of the template.
def servitor(npc, keep):
    st = npc.find("stats")
    hits = st.find("attack")
    level = int(npc.get("level"))
    kind = hits.get("type")
    assert kind in kinds and kind != "BOW", npc.attrib
    return {
        "id": int(npc.get("id")),
        "name": npc.get("name"),
        "level": level,
        "keep": keep,
        "base": {s: int(st.get(s.lower())) for s in ("STR", "DEX", "INT", "WIT")},
        "kind": kind,
        "grade": "NONE",
        "two": False,
        "reuse": 0,
        # CreatureTemplate loads these through StatSet.getInt.
        "pa": int(float(hits.get("physical"))),
        "ma": int(float(hits.get("magical"))),
        "speed": int(hits.get("attackSpeed")),
        "acc": 0,
        "crit": int(hits.get("critical")),
        "rand": 5 + int(level**0.5),
        "skills": [
            [i, int(t.get("level")), 0]
            for t in npc.findall("skillList/skill")
            if (i := int(t.get("id"))) in skills
            and skills[i].findtext("operateType") == "P"
            and register(i)
        ],
    }


wanted = {i for npcs in servitor_npcs.values() for i in npcs}
servitor_xml = {}
monsters = {}
for n in datapack("npcs", "npc", "CustomNpcData"):
    npc_id = int(n.get("id"))
    if npc_id in wanted:
        servitor_xml[npc_id] = n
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
    "kits": kits(),
    "jewels": jewels,
    "effects": effects,
    "magic": magic,
    "servitors": {
        i: [
            servitor(
                servitor_xml[npc],
                float(
                    skills[i].findtext("effects/effect[@name='Summon']/expMultiplier", "1")
                ),
            )
            for npc in npcs
        ]
        for i, npcs in servitor_npcs.items()
    },
    "monsters": monsters,
    "limits": limits,
    "bonus": bonus,
    "hit": hit,
    "support": support,
    "debuffs": debuffs,
}
output = HERE / "src/server.json"
if sys.argv[1:] == ["--check"]:
    # Recompute the XML and Java-derived data without building the native
    # texture reader. Client art itself is regenerated on a full build.
    if not output.is_file():
        sys.exit("Немає даних калькулятора. Виконай npm run build.")
    saved = json.loads(output.read_text(encoding="utf-8"))
    previous = json.loads(gzip.decompress(base64.b64decode(saved["tables"])))
    previous["limits"] = saved["limits"]
    current = json.loads(json.dumps(data))
    outdated = [key for key in current if current[key] != previous.get(key)]
    if any(
        str(i) not in saved["icons"]
        for i, e in effects.items()
        if e["category"] != "passive"
    ):
        outdated.append("icons")
    if outdated:
        sys.exit(f"Потрібно оновити {', '.join(outdated)}. Виконай npm run build.")
    html = HERE / "dist/index.html"
    if not html.is_file() or saved["tables"] not in html.read_text(encoding="utf-8"):
        sys.exit("HTML не відповідає даним команди. Виконай npm run build.")
    print("Дані сервера, команди й HTML збігаються.")
    sys.exit(0)
if sys.argv[1:]:
    sys.exit("python3 extract.py [--check]")
data["icons"] = client_icons()
print(" · ".join(f"{k} {len(v)}" for k, v in data.items()))
# Compress the repetitive tables and keep the PNGs byte-exact. Limits are
# also exposed to TypeScript. Including them in the compressed payload lets
# --check catch an old HTML page even when only server limits changed.
snapshot = {"limits": limits, "icons": data.pop("icons")}
tables = json.dumps(data, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
snapshot["tables"] = base64.b64encode(gzip.compress(tables, mtime=0)).decode("ascii")
output.write_text(json.dumps(snapshot, separators=(",", ":")), encoding="utf-8")

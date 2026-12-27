#!/usr/bin/env python3
"""Mass buffs (user 27.12): every single-target buff of a buffer class gets a twin for the whole party at twice the price.

Writes two new files of the datapack overlay, no stock file is touched; run again after a change of a stock buff.
Twin id = MASS + id: AiBattleSet.MASS and killer-assets mass.rs rely on it.
"""
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
STOCK = ROOT / 'L2J_Mobius/L2J_Mobius_CT_0_Interlude/dist/game/data/stats'
OUT = ROOT / 'src/datapack/stats'
MASS = 20000
SALVATION = 1410  # raises the dead: not for a whole party at once
PROPHECIES = (1355, 1356, 1357)  # Lu4: the group ones are Revelations, five times the ore, three times the mana.
RANGE = 1000  # as the chants of a Warcryer
LASTS = 1200  # rule 7 of setup/10_server_rules.ps1 for the buffs of others
# Buffer professions: file -> the class before it when that one is no buffer itself (its buffs count too).
BUFFERS = {'1stClass': {'Cleric': 'HumanMystic', 'ElvenOracle': 'ElvenMystic', 'ShillienOracle': 'DarkMystic', 'OrcShaman': 'OrcMystic'},
           '2ndClass': dict.fromkeys(('Bishop', 'Prophet', 'ElvenElder', 'ShillienElder', 'Overlord', 'Warcryer')),
           '3rdClass': dict.fromkeys(('Cardinal', 'Hierophant', "Eva'sSaint", 'ShillienSaint', 'Dominator', 'Doomcryer'))}


def read(path):
    return re.sub(r'<!--.*?-->', '', path.read_text(encoding='utf-8'), flags=re.S)


def tag(name, body):
    found = re.search(rf'<{name}>([^<]*)</{name}>', body)
    return found[1] if found else ''


def buff(body):
    return (tag('operateType', body) == 'A2' and tag('targetType', body) in ('ONE', 'PARTY_MEMBER')
            and int(first(body, 'abnormalTime')) >= 300 and int(first(body, 'effectPoint')) > 0)


def values(body, name):
    text = tag(name, body)
    if text.startswith('#'):
        text = re.search(rf'<table name="{text}">([^<]*)</table>', body)[1]
    return text.split()


def first(body, name):
    return (values(body, name) or ['0'])[0]


def title(skill, name):
    return name.replace('Prophecy', 'Revelation') if skill in PROPHECIES else f'Mass {name}'


def twin(skill, body):
    levels, name = re.match(r'<skill id="\d+" levels="(\d+)" name="([^"]*)"', body).groups()
    for cost in ('mpConsume', 'mpInitialConsume', 'itemConsumeCount'):
        price = values(body, cost)
        if not price:
            continue
        more = (5 if cost == 'itemConsumeCount' else 3) if skill in PROPHECIES else 2
        double = ' '.join(str(more * int(v)) for v in price)
        text = tag(cost, body)
        if text.startswith('#'):
            body = re.sub(rf'(<table name="{text}">)[^<]*', rf'\g<1>{double}', body)
        else:
            body = body.replace(f'<{cost}>{text}<', f'<{cost}>{double}<')
    # The twin has no enchant routes: their lines and tables go.
    body = re.sub(r'\s*<(enchant\d(?:effects)?)\b.*?</\1>', '', body, flags=re.S)
    body = re.sub(r'\s*<table name="#ench[^<]*</table>', '', body)
    body = re.sub(r'<skill [^>]*>', f'<skill id="{MASS + skill}" levels="{levels}" name="{title(skill, name)}">', body, count=1)
    body = re.sub(r'<targetType>\w+<', '<targetType>PARTY<', body)
    body = re.sub(r'<abnormalTime>\d+<', f'<abnormalTime>{LASTS}<', body)
    body = re.sub(r'\s*<(castRange|effectRange)>[^<]*</\1>', '', body)
    body = body.replace('<abnormalLevel>', f'<affectRange>{RANGE}</affectRange>\n\t\t<abnormalLevel>', 1)
    return re.sub(r'\n\s*\n', '\n', body)


def main():
    skills = {}
    # The groups have remade some of the stock skills; their new ones (11000 and up) bring their own twins.
    own = sorted(p for p in (OUT / 'skills/custom').glob('*.xml') if p.name != 'mass_buffs.xml')
    for path in (*sorted((STOCK / 'skills').glob('*.xml')), *own):
        for found in re.finditer(r'<skill id="(\d+)".*?</skill>', read(path), re.S):
            if path not in own or int(found[1]) < 2000:
                skills[int(found[1])] = found[0]
    rows_of = {}
    for path in sorted((OUT / 'players/skillTrees').glob('*.xml')):
        if path.name != 'MassBuffs.xml':
            for tree in re.finditer(r'<skillTree [^>]*classId="(\d+)".*?</skillTree>', read(path), re.S):
                rows_of[tree[1]] = rows_of.get(tree[1], '') + tree[0]
    used, trees = set(), []
    for tier, files in BUFFERS.items():
        for name, before in files.items():
            laid = OUT / f'players/skillTrees/{tier}/{name}.xml'
            text = read(laid if laid.exists() else STOCK / f'players/skillTrees/{tier}/{name}.xml')
            job = re.search(r'classId="(\d+)"', text)[1]
            text += rows_of.get(job, '')
            if before:
                text = read(STOCK / f'players/skillTrees/StartingClass/{before}.xml') + text
            rows = []
            for row in re.finditer(r'skillId="(\d+)" skillLevel="(\d+)" getLevel="(\d+)"', text):
                skill, level, at = map(int, row.groups())
                if skill != SALVATION and skill in skills and buff(skills[skill]):
                    used.add(skill)
                    called = title(skill, re.search(r'name="([^"]*)"', skills[skill])[1])
                    rows.append(f'\t\t<skill skillName="{called}" skillId="{MASS + skill}" skillLevel="{level}" getLevel="{at}" learnedByNpc="true" />')
            if rows:
                trees.append(f'\t<!-- {name} -->\n\t<skillTree type="classSkillTree" classId="{job}">\n' + '\n'.join(rows) + '\n\t</skillTree>')
    head = '<?xml version="1.0" encoding="UTF-8"?>\n<!-- Made by kb/tools/mass_buffs.py: do not edit by hand. -->\n<list xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:noNamespaceSchemaLocation="'
    for path, xsd, body in ((OUT / 'skills/custom/mass_buffs.xml', '../../../xsd/skills.xsd', '\n'.join('\t' + twin(s, skills[s]) for s in sorted(used))),
                            (OUT / 'players/skillTrees/MassBuffs.xml', '../../../xsd/skillTrees.xsd', '\n'.join(trees))):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f'{head}{xsd}">\n{body}\n</list>\n', encoding='utf-8')
    print(len(used), 'mass buffs:', ', '.join(re.search(r'name="([^"]*)"', skills[s])[1] for s in sorted(used)))


if __name__ == '__main__':
    main()

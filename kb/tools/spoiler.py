#!/usr/bin/env python3
"""The spoiler (54, 55, 117) as a dagger fighter: one source for the server, the bots and the native client. See tools/spoiler/README.md."""
import argparse
import json
import re
from dataclasses import dataclass, field
from pathlib import Path
from xml.etree import ElementTree as ET

from combined_buffs import CLIENT as COMBINED, OUT, ROOT, xml

CLIENT = COMBINED.with_name('spoiler_data.rs')
BEGINNER, SCAVENGER, CLASS = 53, 54, 55  # Fortune Seeker (117) inherits the tree.
COIN, LEAP, HIDE, COUP, LUCKY, POTENTIAL, CRUSHING, TOSS, SWIFT, ARMOR = range(11061, 11071)
DAGGER = 'DAGGER,DUALDAGGER'
# The user's rule: 40 where Lu4 names no level of the first rank.
FIRST = 40
STEPS = (40, 43, 46, 49, 52, 55, 58, 60, 62, 64, 66, 68, 70, 72, 74)
EARLY = (20, 24, 28, 32, 36)
COIN_AT, HIDE_AT, COUP_AT, LUCKY_AT, POTENTIAL_AT = (FIRST, 60, 70, 75), (FIRST, 64, 73), (62, 68, 74), (65, 70, 75), (FIRST, 60, 70)
HEADS = {'pAtk': (5, 6, 7, 8), 'mAtk': (10, 12, 14, 16), 'pAtkSpd': (5, 6, 7, 8), 'mAtkSpd': (5, 6, 7, 8)}
TAILS = {'pDef': (5, 6, 7, 8), 'mDef': (6, 8, 10, 12), 'debuffVuln': (10, 12, 14, 16), 'healEffect': (10, 12, 14, 16)}
SLOWER, AMBUSH = (30, 20, 10), (15, 20, 25)
COUP_POWER, COUP_SPEED, HASTE, HASTE_CHANCE = (15, 20, 25), (6, 9, 12), (7, 11, 15), 10
CRIT_RATE = (15, 20, 25)
LUCKY_POWER, HALF_LETHAL = (3100, 3650, 4200), 5
# Whirlwind (36) at the same levels: its power and its price, one spoiler and one spear hit a crowd equally hard.
CRUSHING_POWER = (521, 620, 732, 857, 995, 1145, 1307, 1420, 1538, 1658, 1782, 1907, 2033, 2158, 2283)
CRUSHING_MP = (43, 45, 49, 54, 56, 61, 65, 68, 69, 72, 74, 77, 79, 81, 83)
# Light Armor Mastery of the Rogue (233) with its own levels; Lu4 adds the smaller chance of a critical hit from ranks 1, 11 and 32.
ARMOR_AT = tuple(at for steps, count in ((EARLY, 2), (STEPS[:7], 3), (STEPS[7:], 2)) for at in steps for _ in range(count))
ARMOR_DEF = (1.3, 2.2, 3.2, 4.2, 5.3, 6.8, 8.4, 10.1, 11.9, 13.7, 15.7, 16.7, 17.8, 18.8, 19.9, 21.1, 22.2, 23.4, 24.5, 25.8, 27, 28.2, 29.5, 30.8,
             32.1, 33.5, 34.8, 36.2, 37.6, 39.1, 40.5, 42, 43.5, 44.9, 46.5, 48, 49.5, 51.1, 52.7, 54.2, 55.8, 57.4, 59.1, 60.7, 62.3, 63.9, 65.6)
ARMOR_EVASION = (4, 4, 6, 6) + (7,) * 43
ARMOR_CRIT = (15,) * 10 + (25,) * 21 + (35,) * 16
OLD_ARMOR = 227  # The mastery of the Warrior: his own one replaces it, both would add up.
STOCK = ROOT / 'L2J_Mobius/L2J_Mobius_CT_0_Interlude/dist/game/data/stats/players/skillTrees'
LABEL = {'pAtk': 'Фіз. атака', 'mAtk': 'Маг. атака', 'pAtkSpd': 'Швидкість атаки', 'mAtkSpd': 'Швидкість магії', 'pDef': 'Фіз. захист',
         'mDef': 'Маг. захист', 'debuffVuln': 'Опір ослабленням', 'healEffect': 'Отримане лікування'}
KNIFE = 'Потрібен кинджал.'


@dataclass(frozen=True)
class Spec:
    id: int
    name: str
    grades: tuple
    mp: tuple
    icon: str          # Two pictures of the installed client, joined by the client along the diagonal.
    donor: int         # Whose animation, sound and type the native client borrows.
    texts: tuple
    server: dict       # Tags of the skill; a tuple of the length of grades becomes a table.
    effects: tuple = ()
    using: tuple = ()  # The weapon the skill cannot be used without.
    distance: int = 0
    names: tuple = field(default=())  # Of the ranks in the client, when they differ.


def buff(stats, wear=()):
    """An effect of percentages, (stat, values, op) each; debuffVuln of a stronger resistance goes down."""
    return 'Buff', {}, tuple(stats), wear


def percent(stats):
    return tuple((s, v, 'sub') if s == 'debuffVuln' else (s, tuple(f'{(100 + x) / 100:g}' for x in v), 'mul') for s, v in stats.items())


def both(first, second, pad):
    """The ranks of heads, then those of tails: one skill, so the two can never work together."""
    return {**{s: (*v, *[pad[s]] * len(v)) for s, v in first.items()}, **{s: (*[pad[s]] * len(v), *v) for s, v in second.items()}}


def skills():
    def say(stats, rank):
        return ', '.join(f'{LABEL[s]} +{v[rank]}%' for s, v in stats.items())

    n = len(COIN_AT)
    yield Spec(COIN, 'Coin Flipping', COIN_AT, (35, 45, 55, 60), 'etc_adena_i00#skill0254', 78,
               tuple(f'Кидає монету одну на всю групу, 5 хв. Орел: {say(HEADS, i)}. Решка: {say(TAILS, i)}. '
                     'Зникає при виході з групи. Фіксоване відновлення 5 хв.' for i in range(n)),
               dict(operateType='A1', targetType='PARTY', affectRange=1000, hitTime=1500, reuseDelay=300000, staticReuse='true', isMagic=0,
                    effectPoint=100))
    table = both(HEADS, TAILS, dict.fromkeys((*HEADS, *TAILS), 0))
    yield Spec(TOSS, 'Coin Flipping', COIN_AT * 2, (0,) * 2 * n, 'etc_adena_i00#skill1068', 78,
               (*(f'{say(HEADS, i)}. Група, 5 хв.' for i in range(n)), *(f'{say(TAILS, i)}. Група, 5 хв.' for i in range(n))),
               dict(operateType='A2', targetType='PARTY', affectRange=1000, abnormalType='DWARF_ATTACK_BUFF', abnormalTime=300,
                    abnormalLevel=(1, 2, 3, 4) * 2, isMagic=0, effectPoint=100),
               (buff(percent(table)),), names=('Coin Flipping: Heads',) * n + ('Coin Flipping: Tails',) * n)
    yield Spec(LEAP, 'Blazing Boost', (FIRST,), (25,), 'skill0004#skill0102', 4,
               ('Стрибок за спину цілі, до якої 200–600 кроків. Сповільнює її на 50% на 1 с. Фіксоване відновлення 5 с.',),
               dict(operateType='A2', targetType='ONE', castRange=600, effectRange=900, hitTime=300, reuseDelay=5000, staticReuse='true',
                    isMagic=0, abnormalTime=1, abnormalLevel=1, isDebuff='true', effectPoint=-100),
               (('TeleportToTarget', {}, (), ()), ('Debuff', {}, (('runSpd', (0.5,), 'mul'),), ())), distance=200)
    yield Spec(HIDE, 'Hide', HIDE_AT, (30, 35, 40), 'skill0221#skill0263', 221,
               tuple(f'Монстри не помічають вас 30 с. Базова швидкість руху −{SLOWER[i]}%. Перший удар після схованки сильніший на {AMBUSH[i]}%. '
                     'Будь-яка дія, крім руху, знімає ефект. Фіксоване відновлення 3 хв.' for i in range(3)),
               dict(operateType='A2', targetType='SELF', abnormalType='HIDE', abnormalTime=30, abnormalLevel=(1, 2, 3), abnormalVisualEffect='STEALTH',
                    removedOnAnyActionExceptMove='true', hitTime=500, reuseDelay=180000, staticReuse='true', isMagic=0, effectPoint=100),
               (('SilentMove', {}, (('runSpd', tuple(f'{(100 - v) / 100:g}' for v in SLOWER), 'mul'),), ()),))
    # The stock trigger draws from 100 numbers and compares with "greater than".
    swift = {'chance': HASTE_CHANCE - 1, 'skillId': SWIFT, 'skillLevel': (1, 2, 3), 'targetType': 'SELF', 'allowWeapons': DAGGER}
    yield Spec(COUP, 'Coup de Grace', COUP_AT, (0,) * 3, 'skill0193#skill0344', 209,
               tuple(f'З кинджалом: сила фіз. криту +{COUP_POWER[i]}%, швидкість руху +{COUP_SPEED[i]}. Звичайний удар з шансом {HASTE_CHANCE}% '
                     f'пришвидшує застосування вмінь на {HASTE[i]}% на 20 с.' for i in range(3)),
               dict(operateType='P', targetType='SELF'),
               (buff((('critDmg', tuple(f'{(100 + v) / 100:g}' for v in COUP_POWER), 'mul'), ('runSpd', COUP_SPEED, 'add')), (DAGGER,)),
                ('TriggerSkillByDamageDealt', swift, (), ()), ('TriggerSkillByDamageDealt', {**swift, 'isCritical': 'true'}, (), ())))
    yield Spec(SWIFT, 'Coup de Grace', COUP_AT, (0,) * 3, 'skill0193#skill0344', 78,
               tuple(f'Застосування вмінь швидше на {v}%, 20 с.' for v in HASTE),
               dict(operateType='A2', targetType='SELF', abnormalType='SUB_TRIGGER_HASTE', abnormalTime=20, abnormalLevel=(1, 2, 3), isMagic=0,
                    effectPoint=100), (buff(()),))
    yield Spec(LUCKY, 'Lucky Blow', LUCKY_AT, (60, 65, 70), 'skill0263#skill0254', 263,
               tuple(f'Смертельний удар кинджалом силою {p} із силою землі. Накладає Spoil, навіть коли сам удар не вдався. '
                     f'З шансом {HALF_LETHAL}% забирає половину HP, крім рейдових босів. {KNIFE}' for p in LUCKY_POWER),
               dict(operateType='A1', targetType='ONE', blowChance=20, castRange=40, effectRange=400, hitTime=1080, coolTime=720, reuseDelay=6000,
                    nextActionAttack='true', power=LUCKY_POWER, element=3, elementPower=20, effectPoint=(-566, -624, -646)),
               (('FatalBlow', {}, (), ()), ('Spoil', {}, (), ()), ('Lethal', {'halfLethal': HALF_LETHAL}, (), ())), (DAGGER,))
    yield Spec(POTENTIAL, 'Potential Ability', POTENTIAL_AT, (0,) * 3, 'skill0137#skill0209', 209,
               tuple(f'Шанс фіз. криту +{v}% з кинджалом у легкій броні.' for v in CRIT_RATE), dict(operateType='P', targetType='SELF'),
               (buff((('critRate', tuple(f'{(100 + v) / 100:g}' for v in CRIT_RATE), 'mul'),), (DAGGER, 'LIGHT')),))
    yield Spec(CRUSHING, 'Crushing Strike', STEPS, CRUSHING_MP, 'skill0260#skill0036', 36,
               tuple(f'Круговий удар дробильною зброєю силою {p} із силою землі по 6–18 ворогах навколо. Базовий шанс криту 15%. '
                     'Ігнорує щит.' for p in CRUSHING_POWER),
               # getAffectLimit draws [0, additional), so 6-13 produces 6..18 inclusive.
               dict(operateType='A1', targetType='AURA', affectLimit='6-13', affectRange=150, baseCritRate=15, hitTime=1067, coolTime=733,
                    ignoreShld='true', overHit='true', power=CRUSHING_POWER, reuseDelay=17000, element=3, elementPower=20, effectPoint=-300),
               (('PhysicalDamage', {}, (), ()),), ('BLUNT',))
    yield Spec(ARMOR, 'Light Armor Mastery', ARMOR_AT, (0,) * 47, 'skill0233#skill0137', 233,
               tuple(f'У легкій броні: фіз. захист +{d}, ухилення +{e}, шанс отримати фізичний крит −{c}%.'
                     for d, e, c in zip(ARMOR_DEF, ARMOR_EVASION, ARMOR_CRIT)), dict(operateType='P', targetType='SELF'),
               (buff((('pDef', ARMOR_DEF, 'add'), ('rEvas', ARMOR_EVASION, 'add'),
                      ('defCritRate', tuple(f'{(100 - c) / 100:g}' for c in ARMOR_CRIT), 'mul')), ('LIGHT',)),))


def borrowed():
    """Stock skills of the Human Fighter, the Rogue and the Treasure Hunter: Lu4 gives the dwarf Mortal Blow from 3 to 38 and Deadly Blow from 40."""
    for job, name, number, known, steps, ranks in (
            (BEGINNER, 'Mortal Blow', 16, 0, (3, 5, 10, 15), (1, 3, 6, 9)), (SCAVENGER, 'Mortal Blow', 16, 9, EARLY, (12, 15, 18, 21, 24)),
            (SCAVENGER, 'Dagger Mastery', 209, 0, EARLY, (1, 2, 4, 6, 8)), (CLASS, 'Dagger Mastery', 209, 8, STEPS, [at - 29 for at in STEPS]),
            (CLASS, 'Deadly Blow', 263, 0, STEPS, [at - 37 for at in STEPS])):
        for at, rank in zip(steps, ranks):
            for level in range(known + 1, rank + 1):
                yield job, at, number, level, name
            known = rank


def without(path, *ids):
    """The stock tree of a profession minus some skills: the overlay can only replace whole files."""
    text = path.read_text(encoding='utf-8')
    for number in ids:
        # A row that asks for a spellbook ends some lines below.
        text, count = re.subn(rf'\n[ \t]*<skill [^>]*skillId="{number}"[^>]*?(?:/>|>.*?</skill>)', '', text, flags=re.S)
        assert count, (path, number)
    return text.rstrip('\n') + '\n'


def using(parent, kinds):
    if len(kinds) > 1:
        parent = ET.SubElement(parent, 'and')
    for kind in kinds:
        ET.SubElement(parent, 'using', kind=kind)


def skill_xml(root, s):
    count = len(s.grades)
    node = ET.SubElement(root, 'skill', id=str(s.id), levels=str(count), name=s.name)

    def value(name, given):
        if not isinstance(given, tuple):
            return str(given)
        assert len(given) == count, (s.name, name)
        if len(set(given)) == 1:
            return str(given[0])
        numbers = ' '.join(map(str, given))
        while (table := node.find(f"table[@name='#{name}']")) is not None and table.text != numbers:
            name += '2'  # The same stat with other numbers, for another kind of armour.
        if table is None:
            ET.SubElement(node, 'table', name='#' + name).text = numbers
        return '#' + name

    tags = {'icon': 'icon.' + s.icon.partition('#')[0], 'magicLevel': value('levels', s.grades), **{k: value(k, v) for k, v in s.server.items()}}
    if any(s.mp):
        tags['mpConsume'] = value('mp', s.mp)
    effects = ET.Element('effects')
    for name, params, stats, wear in s.effects:
        effect = ET.SubElement(effects, 'effect', name=name)
        for key, given in params.items():
            if key == 'ticks':
                effect.set(key, str(given))
            else:
                ET.SubElement(effect, key).text = value(key, given)
        for stat, given, op in stats:
            part = ET.SubElement(effect, op, stat=stat)
            if wear:
                ET.SubElement(part, 'value').text = value(stat, given)
                using(part, wear)
            else:
                part.text = value(stat, given)
    for name, content in tags.items():
        ET.SubElement(node, name).text = content
    if s.using:
        using(ET.SubElement(node, 'conditions', msgId='113', addName='1'), s.using)
    if s.distance:
        ET.SubElement(ET.SubElement(node, 'conditions', msg='Ціль заблизько для стрибка.'), 'target', minDistance=str(s.distance))
    if len(effects):
        node.append(effects)


def java():
    ids = dict(COIN=COIN, LEAP=LEAP, HIDE=HIDE, COUP=COUP, LUCKY=LUCKY, POTENTIAL=POTENTIAL, CRUSHING=CRUSHING, TOSS=TOSS, SWIFT=SWIFT, ARMOR=ARMOR)
    return '\n'.join(['// Generated by kb/tools/spoiler.py', 'package org.l2jmobius.gameserver.aibots;', '', 'final class AiSpoilerData', '{',
                      '\tstatic final int ' + ', '.join(f'{k} = {v}' for k, v in ids.items()) + ';',
                      '\t/** By rank, percent. */',
                      '\tstatic final int[] AMBUSH = { ' + ', '.join(map(str, AMBUSH)) + ' }, HASTE = { ' + ', '.join(map(str, HASTE)) + ' };',
                      '', '\tprivate AiSpoilerData() {}', '}', ''])


def rust(entries, script='spoiler', name='SKILLS'):
    code = [f'// Generated by L2SinglePlayer kb/tools/{script}.py', f'static {name}: &[Definition] = &[']
    for s in entries:
        left, _, right = s.icon.partition('#')
        reach = s.server.get('castRange', s.server.get('affectRange', -1))
        code.append(f'    Definition {{ id: {s.id}, donor: {s.donor}, icons: ("icon.{left}", "icon.{right}"), range: {reach}, '
                    f'cast: {s.server.get("hitTime", 0) / 1000:g}_f32, debuff: {str("isDebuff" in s.server).lower()}, ranks: &[')
        for i, mp in enumerate(s.mp):
            code.append(f'        ({mp}, "{s.names[i] if s.names else s.name}", {json.dumps(s.texts[i], ensure_ascii=False)}),')
        code.append('    ] },')
    return '\n'.join([*code, '];', ''])


def generate(client=None):
    entries = list(skills())
    assert sorted(s.id for s in entries) == list(range(COIN, ARMOR + 1))
    root, trees = ET.Element('list'), ET.Element('list')
    tree = {job: ET.SubElement(trees, 'skillTree', type='classSkillTree', classId=str(job)) for job in (BEGINNER, SCAVENGER, CLASS)}
    rows = list(borrowed())
    for s in entries:
        assert len(s.texts) == len(s.mp) == len(s.grades), s.name
        skill_xml(root, s)
        if s.id not in (TOSS, SWIFT):  # Those two only show the outcome, nobody learns them.
            rows.extend((SCAVENGER if at < FIRST else CLASS, at, s.id, level, s.name) for level, at in enumerate(s.grades, 1))
    for job, at, number, level, name in sorted(rows):
        ET.SubElement(tree[job], 'skill', skillName=name, skillId=str(number), skillLevel=str(level), getLevel=str(at), learnedByNpc='true')
    files = {OUT / 'skills/custom/spoiler.xml': xml(root, 'skills'), OUT / 'players/skillTrees/Spoiler.xml': xml(trees, 'skillTrees'),
             ROOT / 'src/aibots/AiSpoilerData.java': java()}
    files = {path: text.replace('combined_buffs.py', 'spoiler.py') for path, text in files.items()}
    files.update({OUT / 'players/skillTrees' / name: without(STOCK / name, OLD_ARMOR) for name in ('1stClass/Scavenger.xml', '2ndClass/BountyHunter.xml')})
    files[OUT / 'players/skillTrees/3rdClass/FortuneSeeker.xml'] = without(STOCK / '3rdClass/FortuneSeeker.xml', 328, 329)  # Three ranks of knights.py instead.
    if client:
        files[client] = rust(entries)
    return files


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true', help='compare the generated files without writing them')
    parser.add_argument('--client', nargs='?', const=CLIENT, type=Path, help='also write/check the sibling native client')
    args = parser.parse_args()
    for path, content in generate(args.client).items():
        if args.check:
            if not path.exists() or path.read_text(encoding='utf-8') != content:
                raise SystemExit(f'Out of date: {path}')
        else:
            path.parent.mkdir(exist_ok=True)
            path.write_text(content, encoding='utf-8')
        print(path.name, len(content.splitlines()), 'lines')

#!/usr/bin/env python3
"""One source for the server, bot aliases and native client. See tools/combined_buffs/README.md."""
import argparse
import json
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'src/datapack/stats'
CLIENT = ROOT.parent / 'lineage-rust/crates/killer-assets/src/combined_data.rs'
MASS = 20000
BUFF, RHYTHM = 1200, 600
PP, EE, SE, OL, WC = 17, 30, 43, 51, 52
BOTH = (21, 34)
ALL = (PP, EE, SE)
FIRST = {PP: 15, EE: 29, SE: 42}
START = {PP: 10, EE: 25, SE: 38}
MAGIC = tuple(range(20, 71, 5))
LATE = (40, 44, 48, 52, 55, 58, 61, 64, 67, 70)
BASE_MP = (24, 30, 36, 42, 48, 54, 60)
PAIR = (60, 66, 72)
RESISTS = ('darkRes', 'holyRes', 'waterRes', 'windRes', 'fireRes', 'earthRes')
FLAME, EVA, SPIRIT, CRUSHER = 11051, 11052, 11053, 11054
TANK_ICONS = {FLAME: 264, EVA: 1218, SPIRIT: 1268, CRUSHER: 362}
TANK_COST = (650, 850)
CRUSHER_POWER = (2905, 4065)
CRUSHER_CRIT, CRUSHER_CHANCE = 20, 80
LABEL = {
    'pAtk': 'Фіз. атака', 'pDef': 'Фіз. захист', 'mAtk': 'Маг. атака', 'mDef': 'Маг. захист',
    'pAtkSpd': 'Швидкість атаки', 'mAtkSpd': 'Швидкість магії', 'absorbDam': 'Вампіризм у ближньому бою',
    'critRate': 'Шанс фіз. криту', 'critDmg': 'Сила фіз. криту', 'mCritRate': 'Шанс маг. криту',
    'maxHp': 'Макс. HP', 'maxMp': 'Макс. MP', 'rShld': 'Шанс блоку', 'sDef': 'Сила блоку',
    'runSpd': 'Швидкість руху', 'rEvas': 'Ухилення', 'accCombat': 'Точність', 'regHp': 'Відновлення HP',
    'regMp': 'Відновлення MP', 'cancel': 'Переривання магії', 'reflectDam': 'Відбиття ближніх ударів',
    'allDamage': 'Відбиття вхідної шкоди', 'pReuse': 'Час відновлення фіз. умінь',
    'mReuse': 'Час відновлення магії', 'dReuse': 'Час відновлення ритмів',
    'magicalMpConsumeRate': 'MP на магію', 'physicalMpConsumeRate': 'MP на фіз. уміння',
    'danceMpConsumeRate': 'MP на ритми', **dict(zip(RESISTS, ('Темрява', 'Світло', 'Вода', 'Вітер', 'Вогонь', 'Земля'))),
    'healEffect': 'Отримане лікування', 'debuffVuln': 'Опір ослабленням',
    'manaBurn': 'Опір спалюванню мани', 'healPerSecond': 'Відновлення HP щосекунди',
}


@dataclass(frozen=True)
class Spec:
    id: int
    name: str
    icon: int
    target: str
    grades: tuple
    mp: tuple
    stats: dict
    types: tuple
    old: tuple
    jobs: tuple
    note: str = ''
    duration: int = BUFF
    offset: int = 0

    @property
    def bard(self):
        return self.jobs == BOTH

    @property
    def hit(self):
        if self.id in TANK_ICONS:
            return 1800
        return 2500 if self.id in range(11011, 11028) or self.bard else 4000

    @property
    def reuse(self):
        if self.id in TANK_ICONS:
            return (60000, 60000) if self.id == CRUSHER else (300000, 180000)
        if self.types[0] == 'SONG_OF_ELEMENTAL':
            return 180000
        if self.bard:
            return 30000 if self.id == 11042 else 3000
        return 20000 if self.target != 'ONE' and self.id < MASS else 6000

    @property
    def radius(self):
        return {'ONE': 400, 'PARTY': 1000, 'PARTY_CLAN': 900, 'AURA': 200}[self.target]

    def classes(self, at):
        if self.bard or self.target == 'PARTY_CLAN' or at >= 40:
            return self.jobs
        if self.jobs == (WC,):
            return (49,) if at < 20 else (50,)
        # Only the support path unlocks mass casts. Store the lower ranks on the
        # first class so a new Oracle/Cleric can learn them in sequence at 20.
        branch = START if at < 20 and self.target == 'ONE' else FIRST
        return tuple(branch[job] for job in self.jobs)


def combos(number, name, grades, mp, stats, types, old, note, jobs=ALL, orc=True):
    single = 11000 + number
    yield Spec(single, 'Improved ' + name, old[0], 'ONE', grades, mp, stats, types, old, jobs, note)
    yield Spec(single + MASS, 'Mass Improved ' + name, old[0], 'PARTY', grades,
               tuple(2 * v for v in mp), stats, types, tuple(i + MASS for i in old), jobs, note)
    if not orc:
        return
    chant = 11010 + number
    price = tuple(3 * v for v in mp)
    # The old mass Soul Shield was on the Orc Shaman tree. Its successors
    # already cover the entire party, without a separate mass version.
    inherited = (*old, 21010) if number == 1 else old
    chant_name = 'Chant of Blood Awakening' if number == 3 else 'Chant of ' + name
    yield Spec(chant, chant_name, old[0], 'PARTY', grades, price, stats, types, inherited, (WC,), note)
    # The Overlord inherits the early chants. Restart the displayed skill level
    # at 40 but compare the original ranks when two different casters meet.
    start = next(i for i, at in enumerate(grades) if at >= 40)
    clan_name = ('Critical' if number == 4 else name) + " of Pa'agrio"
    yield Spec(11020 + number, clan_name, old[0], 'PARTY_CLAN', grades[start:], price[start:],
               {k: v[start:] for k, v in stats.items()}, types, (*inherited, chant), (OL,), note, offset=start)


def rhythm(number, name, grades, price, stats, types, old, duration=RHYTHM, note=''):
    return Spec(11030 + number, name, old[0] if old else 308, 'PARTY', grades, price, stats, types, old, BOTH, note, duration)


def skills():
    combat = tuple(range(6, 16))
    yield from combos(1, 'Combat', tuple(range(7, 71, 7)), (15, 20, 25, 30, 35, 40, 45, 50, 55, 60),
                      {'pAtk': combat, 'pDef': combat}, ('PD_UP', 'PA_UP'),
                      (1068, 1040, 1007, 1003, 1009, 1005, 1010), 'Might + Shield')
    magic_mp = (25, 30, 35, 40, 45, 50, 55, 60, 65, 70, 80)
    yield from combos(2, 'Magic', MAGIC, magic_mp, {'mAtk': tuple(range(25, 76, 5)), 'mDef': tuple(range(10, 31, 2))},
                      ('MA_UP', 'MD_UP'), (1059, 1036, 1006, 1008, 1365), 'Empower + Magic Barrier')
    yield from combos(3, 'Rampage', (25, 30, 35, 40, 44, 48, 52, 56, 64, 70), magic_mp[1:],
                      {'pAtkSpd': (12, 15, 18, 21, 24, 27, 30, 33, 33, 33), 'absorbDam': (5, 5, 5, 6, 6, 6, 7, 7, 8, 9)},
                      ('ATTACK_TIME_DOWN', 'VAMPIRIC_ATTACK'), (1086, 1268, 1251, 1310), 'Haste + Vampiric Rage', (PP, SE))
    yield from combos(4, 'Critical Attack', MAGIC, magic_mp,
                      {'critRate': tuple(range(10, 31, 2)), 'critDmg': tuple(range(15, 36, 2))},
                      ('CRITICAL_PROB_UP', 'CRITICAL_DMG_UP'), (1077, 1242, 1308, 1253, 1364), 'Focus + Death Whisper')
    pool = (12, 15, 17, 20, 22, 25, 27, 30, 32, 35)
    late_mp = tuple(range(35, 81, 5))
    yield from combos(5, 'Condition', LATE, late_mp, {'maxHp': pool, 'maxMp': pool},
                      ('MAX_HP_UP', 'MAX_MP_UP'), (1045, 1048), 'Blessed Body + Blessed Soul', (PP,))
    yield from combos(6, 'Shield Defence', LATE, late_mp,
                      {'rShld': (5, 7, 10, 12, 15, 18, 21, 24, 27, 30), 'sDef': tuple(range(5, 51, 5))},
                      ('SHIELD_PROB_UP', 'SHIELD_DEFENCE_UP'), (1243, 1304), 'Bless Shield + Advanced Block', (PP, EE), False)
    yield from combos(7, 'Movement', (20, 25, 30, 44, 52), (20, 25, 30, 40, 50),
                      {'runSpd': (20, 26, 33, 33, 33), 'rEvas': (1, 1, 2, 3, 4)}, ('SPEED_UP', 'AVOID_UP'),
                      (1204, 1087, 1282, 1252, 1260), 'Wind Walk + Agility')

    def steps(at):
        return tuple(range(at, at + 25, 4))

    fast = (18, 20, 22, 24, 26, 28, 30)
    yield rhythm(1, 'Rhythm of Power', steps(40), BASE_MP, {'pAtk': tuple(range(6, 13)), 'mAtk': tuple(range(12, 25, 2))},
                 ('DANCE_OF_WARRIOR', 'DANCE_OF_MYSTIC'), (271, 273))
    yield rhythm(2, 'Rhythm of Defense', steps(42), BASE_MP, {'pDef': (15, 16, 18, 20, 21, 23, 25), 'mDef': fast},
                 ('SONG_OF_EARTH', 'SONG_OF_WARDING'), (264, 267))
    yield rhythm(3, 'Rhythm of Critical', steps(44), BASE_MP,
                 {'critRate': tuple(range(40, 101, 10)), 'critDmg': (15, 18, 21, 24, 28, 32, 35)},
                 ('SONG_OF_HUNTER', 'DANCE_OF_FIRE'), (269, 274))
    yield rhythm(4, 'Rhythm of Rage', steps(46), BASE_MP,
                 {'mAtkSpd': fast, 'pAtkSpd': tuple(range(9, 16)), 'cancel': (-25, -27, -30, -32, -35, -37, -40)},
                 ('DANCE_OF_FURY', 'DANCE_OF_CONCENTRATION'), (275, 276))
    yield rhythm(5, 'Rhythm of Body', steps(48), BASE_MP, {'maxHp': fast, 'runSpd': (12, 13, 14, 15, 16, 18, 20)},
                 ('SONG_OF_VITALITY', 'SONG_OF_WIND'), (304, 268))
    yield rhythm(6, 'Rhythm of Benefit', (50, 58, 66), (35, 45, 60),
                 {'accCombat': (2, 3, 4), 'rEvas': (1, 2, 3), 'regHp': (10, 15, 20)},
                 ('DANCE_OF_INSPIRATION', 'SONG_OF_WATER', 'SONG_OF_LIFE'), (272, 265, 266))
    elements = ('SONG_OF_ELEMENTAL', 'SONG_OF_INVOCATION', 'DANCE_OF_LIGHT', 'DANCE_OF_AQUA_GUARD',
                'SONG_OF_STORM_GUARD', 'SONG_OF_FLAME_GUARD', 'DANCE_OF_EARTH_GUARD')
    for n, (name, old) in enumerate((('Divine', (270, 277)), ('Cyclonic', (307, 308)), ('Magmatic', (306, 309)))):
        yield rhythm(7 + n, name + ' Rhythm', PAIR, (40, 50, 60), dict.fromkeys(RESISTS[n*2:n*2+2], (10, 15, 20)), elements, old, 120)
    yield rhythm(10, 'Rhythm of Reflection', (62, 66, 70, 74), (45, 50, 55, 60),
                 {'absorbDam': (3, 4, 5, 6), 'reflectDam': (6, 9, 12, 15), 'allDamage': (2, 3, 4, 5)},
                 ('SONG_OF_VENGEANCE', 'DANCE_OF_VAMPIRE'), (305, 310))
    yield rhythm(11, 'Rhythm of Clarity', (70, 74), (60, 60),
                 {'regMp': (10, 20), 'pReuse': (-10, -20), 'mReuse': (-10, -20), 'physicalMpConsumeRate': (-3, -5),
                  'magicalMpConsumeRate': (-8, -15), 'danceMpConsumeRate': (-3, -5)},
                 ('SONG_OF_RENEWAL', 'SONG_OF_MEDITATION'), (349, 363))
    yield rhythm(12, 'Rhythm of Shadows', (73,), (60,), {'runSpd': (-50,)}, ('DANCE_OF_SHADOW',), (366,), 60,
                 'Приховує групу від монстрів. Відновлення 30 с.')
    yield rhythm(13, 'Rhythm of Dominance', (75,), (60,),
                 {'mCritRate': (100,), 'pReuse': (-10,), 'dReuse': (-10,), 'physicalMpConsumeRate': (-20,), 'danceMpConsumeRate': (-20,)},
                 ('DANCE_OF_SIREN', 'SONG_OF_CHAMPION'), (365, 364))
    yield rhythm(14, 'Rhythm of Resistance', (75,), (60,), dict.fromkeys(RESISTS, (15,)), elements, (), 120)


def tank_skills():
    common = {'runSpd': (10, 15), 'pAtkSpd': (7, 10)}
    weapon = {'critRate': (20, 30), 'critDmg': (10, 15)}
    for number, name, icon, job, stats in (
        (FLAME, 'Flame Icon', 406, 5, {'pDef': (10, 15), 'mDef': (10, 15), **weapon,
                                     'debuffVuln': (20, 30), 'healEffect': (-30, -30)}),
        (EVA, 'Touch of Eva', 341, 20, {'healPerSecond': (20, 30), 'rEvas': (4, 6), 'manaBurn': (30, 40),
                                       'debuffVuln': (20, 30), 'healEffect': (20, 30)}),
        (SPIRIT, 'Spirit of Shillien', 342, 33, {'pAtk': (10, 15), 'mAtk': (20, 30), **weapon,
                                                'absorbDam': (15, 20), 'healEffect': (-30, -30)}),
    ):
        yield Spec(number, name, icon, 'PARTY', (68, 75), (0, 0), {**common, **stats},
                   ('KNIGHT_AURA',), (), (job,), duration=30)
    yield Spec(CRUSHER, 'Insane Crusher', 347, 'AURA', (68, 75), (60, 60),
               {'debuffVuln': (-15, -25), 'healEffect': (-15, -25)}, ('MULTI_DEBUFF_G',), (), (6,), duration=15)


def operation(stat, skill):
    if stat == 'debuffVuln':
        return 'add' if skill.id == CRUSHER else 'sub'
    if stat == 'critRate' and skill.id in TANK_ICONS:
        return 'add'
    if stat in ('absorbDam', 'rEvas', 'accCombat', 'reflectDam', *RESISTS) or (stat == 'runSpd' and skill.id != 11042):
        return 'add'
    if stat == 'cancel':
        return 'sub'
    return 'mul'


def skill_xml(root, skill):
    count = len(skill.grades)
    node = ET.SubElement(root, 'skill', id=str(skill.id), levels=str(count), name=skill.name)

    def value(name, values):
        assert len(values) == count, (skill.name, name)
        if len(set(values)) == 1:
            return str(values[0])
        ET.SubElement(node, 'table', name='#' + name).text = ' '.join(map(str, values))
        return '#' + name

    # Above the stock buffs, but never above a blocking debuff (AiCombined.accept).
    # Element choices may replace each other. Only compare ranks within a choice.
    tank = skill.id in TANK_ICONS
    ranks = [21 if skill.types[0] in ('SONG_OF_ELEMENTAL', 'KNIGHT_AURA') else 21 + skill.offset + i for i in range(count)]
    initial = [0 if skill.bard or tank else price // (10 if skill.id > MASS else 5) * (2 if skill.id > MASS else 1) for price in skill.mp]
    values = {
        'icon': f'icon.skill{skill.icon:04}', 'operateType': 'A2', 'targetType': skill.target,
        'abnormalLevel': value('ranks', ranks), 'abnormalTime': skill.duration, 'abnormalType': skill.types[0],
        'effectPoint': value('points', [lv * 9 + 20 for lv in skill.grades]),
        'hitTime': skill.hit, 'isMagic': 0 if tank else 3 if skill.bard else 1, 'magicLevel': value('levels', skill.grades),
        'mpConsume': value('mp', [cost - pre for cost, pre in zip(skill.mp, initial)]),
        'reuseDelay': value('reuse', skill.reuse) if tank else skill.reuse,
    }
    if any(initial):
        values['mpInitialConsume'] = value('initial', initial)
    if skill.target == 'ONE':
        values.update(castRange=skill.radius, effectRange=900)
    else:
        values.update(affectRange=skill.radius)
    if skill.id == 11042:
        values['abnormalVisualEffect'] = 'STEALTH'
    if tank:
        values['staticReuse'] = 'true'
        if skill.id == CRUSHER:
            # getAffectLimit draws [0, additional), so 6-13 produces 6..18 inclusive.
            values.update(affectLimit='6-13', baseCritRate=CRUSHER_CRIT, basicProperty='CON',
                          effectPoint='-650', ignoreShld='true', isDebuff='true', lvlBonusRate=1,
                          overHit='true', power=value('power', CRUSHER_POWER), activateRate=CRUSHER_CHANCE)
        else:
            values['hpConsume'] = value('hp', TANK_COST)
    effect = ET.Element('effect', name={11042: 'SilentMove', CRUSHER: 'Debuff'}.get(skill.id, 'Buff'))
    for stat, amounts in skill.stats.items():
        if stat in ('allDamage', 'manaBurn', 'healPerSecond'):
            continue
        op = operation(stat, skill)
        numbers = [f'{(100 + v) / 100:g}' if op == 'mul' else abs(v) for v in amounts]
        part = ET.SubElement(effect, op, stat=stat)
        if tank and stat in ('critRate', 'critDmg'):
            ET.SubElement(part, 'value').text = value(stat, numbers)
            ET.SubElement(part, 'using', kind='SWORD,DAGGER' if stat == 'critRate' else 'BLUNT,DUALFIST')
        else:
            part.text = value(stat, numbers)
    effects = ET.Element('effects')
    if skill.id == CRUSHER:
        ET.SubElement(effects, 'effect', name='PhysicalDamage')
    effects.append(effect)
    if skill.id == EVA:
        ET.SubElement(ET.SubElement(effects, 'effect', name='HealPercent'), 'power').text = '50'
        regen = ET.SubElement(effects, 'effect', name='HealOverTime', ticks='1')
        ET.SubElement(regen, 'power').text = value('heal', skill.stats['healPerSecond'])
    for name, content in values.items():
        ET.SubElement(node, name).text = str(content)
    node.append(effects)


def xml(node, schema):
    node.set('xmlns:xsi', 'http://www.w3.org/2001/XMLSchema-instance')
    node.set('xsi:noNamespaceSchemaLocation', f'../../../xsd/{schema}.xsd')
    ET.indent(node, space='\t')
    return ('<?xml version="1.0" encoding="UTF-8"?>\n<!-- Generated by kb/tools/combined_buffs.py -->\n'
            + ET.tostring(node, encoding='unicode') + '\n')


def description(skill, rank):
    target = {'ONE': 'Одна ціль', 'PARTY': 'Група', 'PARTY_CLAN': 'Група та клан', 'AURA': 'Вороги навколо'}[skill.target]
    amounts = []
    for stat, values in skill.stats.items():
        unit = '' if stat in ('accCombat', 'rEvas', 'healPerSecond') or (stat == 'runSpd' and skill.id != 11042) else '%'
        label = LABEL[stat]
        if skill.id in TANK_ICONS and stat == 'critRate':
            label, unit = 'Шанс криту мечем або кинджалом', ''
        if skill.id in TANK_ICONS and stat == 'critDmg':
            label = 'Сила криту дробильною або кастетною зброєю'
        amounts.append(f'{label} {values[rank]:+}{unit}')
    if skill.id == 11044:
        amounts = ['Опір усім шести стихіям +15%']
    duration = f'{skill.duration // 60} хв' if skill.duration >= 120 else f'{skill.duration} с'
    lines = [', '.join(amounts) + '.', f'{target}, {duration}.']
    if skill.id in TANK_ICONS:
        if skill.id == CRUSHER:
            lines.insert(0, f'Круговий удар силою {CRUSHER_POWER[rank]} по 6–18 цілях. Ігнорує щит. '
                         f'Базовий шанс криту {CRUSHER_CRIT}%. Шанс ослаблення залежить від CON цілі.')
        else:
            if skill.id == EVA:
                lines.insert(0, 'Одразу відновлює групі 50% максимального HP.')
            if skill.id == FLAME:
                lines.append('Angelic Icon замінює цей ефект на самому паладині.')
            lines.append('Одночасно діє лише одне з трьох підсилень танків. Потрібна спільна група. Після вступу зачекайте 30 с.')
        lines.append(f'Фіксоване відновлення {skill.reuse[rank] // 60000} хв.')
    if skill.note:
        lines.append(skill.note if skill.bard else f'Поєднує {skill.note}.')
    if skill.types[0] == 'SONG_OF_ELEMENTAL':
        lines.append('Один стихійний ритм на групу. Зникає при виході з групи. Після вступу зачекайте 30 с. Базове відновлення 3 хв.')
    if skill.bard:
        lines.append('Кожен активний ритм множить вартість на 1,5.')
    return ' '.join(lines)


def java_data(entries):
    code = ['// Generated by kb/tools/combined_buffs.py', 'package org.l2jmobius.gameserver.aibots;', '',
            'import static org.l2jmobius.gameserver.mechanics.skill.AbnormalType.*;',
            'import org.l2jmobius.gameserver.mechanics.skill.AbnormalType;', '',
            'record AiCombinedData(int id, String name, AbnormalType[] types, int... replaces)', '{',
            '\tstatic final AiCombinedData[] SKILLS =', '\t{']
    for skill in entries:
        types = ', '.join(skill.types)
        args = ''.join(f', {s}' for s in skill.old)
        code.append(f'\t\tnew AiCombinedData({skill.id}, "{skill.name}", new AbnormalType[] {{ {types} }}{args}),')
    reflected = next(s.stats['allDamage'] for s in entries if 'allDamage' in s.stats)
    mana = next(s.stats['manaBurn'] for s in tank_skills() if s.id == EVA)
    code.extend(['\t};', '\tstatic final int[] REFLECTION = { ' + ', '.join(map(str, reflected)) + ' };',
                 '\tstatic final int[] MANA_RESIST = { ' + ', '.join(map(str, mana)) + ' };', '}', ''])
    return '\n'.join(code)


def client_data(entries):
    # Keep the two repos independently buildable. Both the descriptions and
    # game numbers come from this generator; no client data files are rewritten.
    code = ['// Generated by L2SinglePlayer kb/tools/combined_buffs.py', 'static SKILLS: &[Definition] = &[']
    for s in entries:
        second = s.old[1] % MASS if len(s.old) > 1 else TANK_ICONS.get(s.id, 0)
        code.append(f'    Definition {{ id: {s.id}, base: {s.icon}, second: {second}, name: "{s.name}", '
                    f'range: {s.radius}, cast: {s.hit / 1000:.1f}, ranks: &[')
        for rank, mp in enumerate(s.mp):
            hp = TANK_COST[rank] if s.types == ('KNIGHT_AURA',) else 0
            code.append(f'        ({mp}, {hp}, {json.dumps(description(s, rank), ensure_ascii=False)}),')
        code.append('    ] },')
    return '\n'.join([*code, '];', ''])


def generate(client=None):
    entries = list(skills())
    assert len({s.id for s in entries}) == len(entries) == 40
    xml_skills, xml_tree = ET.Element('list'), ET.Element('list')
    rows = defaultdict(list)
    all_skills = [*entries, *tank_skills()]
    assert len({s.id for s in all_skills}) == 44
    for skill in all_skills:
        skill_xml(xml_skills, skill)
        for level, at in enumerate(skill.grades, 1):
            for job in skill.classes(at):
                rows[job].append((at, skill.id, level, skill.name))
    for job, group in sorted(rows.items()):
        tree = ET.SubElement(xml_tree, 'skillTree', type='classSkillTree', classId=str(job))
        for at, number, level, name in sorted(group):
            ET.SubElement(tree, 'skill', skillName=name, skillId=str(number), skillLevel=str(level),
                          getLevel=str(at), learnedByNpc='true')
    files = {OUT / 'skills/custom/combined_buffs.xml': xml(xml_skills, 'skills'),
             OUT / 'players/skillTrees/CombinedBuffs.xml': xml(xml_tree, 'skillTrees'),
             ROOT / 'src/aibots/AiCombinedData.java': java_data(entries)}
    if client:
        files[client] = client_data(all_skills)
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
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding='utf-8')
        print(path.name, len(content.splitlines()), 'lines')

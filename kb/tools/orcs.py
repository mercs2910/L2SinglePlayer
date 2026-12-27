#!/usr/bin/env python3
"""The Warcryer (52, 116) and the Overlord (51, 115) of Lu4, without their 7 combined buffs (combined_buffs.py). See tools/orcs/README.md."""
import re
from dataclasses import replace
from xml.etree import ElementTree as ET

import family
from family import main, stock_skill
from smith import dealt, trigger, up
from spoiler import Spec, buff, skill_xml

SHAMAN, OVERLORD, WARCRYER = 50, 51, 52  # Dominator (115) and Doomcryer (116) inherit the trees.
FIRST, ORE, SUMMON_CRYSTAL = 40, 3031, 8615
(BERSERK, ELEMENTS, SPIRIT, WAR, EARTH, MOTIVE, CLEARANCE, SACRIFICE, FURY, FURIOUS, IMPACT, PRESERVE, LEGACY, SHIELD, MYSTIC, MYSTICAL, ONSLAUGHT, BLOCKADE,
 CURSE, UNITY, AVENGED, SCORCHED) = IDS = tuple(range(11350, 11372))
NAMES = ('BERSERK ELEMENTS SPIRIT WAR EARTH MOTIVE CLEARANCE SACRIFICE FURY FURIOUS IMPACT PRESERVE LEGACY SHIELD MYSTIC MYSTICAL ONSLAUGHT BLOCKADE '
         'CURSE UNITY AVENGED SCORCHED').split()
# Stock skills that keep their number.
FLAME, WISDOM, RAGE, EAGLE, VISION, REVENGE, WAR_CHANT, EARTH_CHANT, VICTORY, MAGNUS, VICTORIES, EMBLEM, DESPAIR, DISEASE, INVINCIBLE, GATE = (
    1002, 1004, 1261, 1309, 1249, 1284, 1390, 1391, 1363, 1413, 1414, 1415, 1366, 1367, 1427, 1429)
SCOURGE, SUSPENSION, HEAVY = 1247, 1248, 253
STOCK_NAMES = ('REVENGE', 'EARTH_CHANT', 'EMBLEM', 'DESPAIR', 'DISEASE', 'SCOURGE', 'SUSPENSION', 'INVINCIBLE', 'GATE')
LIFE, HEART, HONOR, GLOOM, SEAL_FLAME, FREEZING, AURA_SINK = 1229, 1256, 1305, 1210, 1108, 1244, 1102

FLAME_AT, FLAME_UP, FLAME_MP = (20, 25, 30, 35, 40, 45, 50), (15, 18, 20, 23, 25, 28, 30), (60, 75, 90, 105, 120, 135, 150)
RAGE_AT, RAGE_MP = (44, 44, 44, 48, 52), (90, 105, 120, 135, 150)
R_MATK, R_PATK, R_MDEF, R_PDEF, R_EVASION, R_RUN = (10, 11, 13, 14, 16), (5, 6, 6, 7, 8), (10, 11, 13, 14, 16), (5, 6, 6, 7, 8), (2, 2, 3, 3, 4), (5, 6, 6, 7, 8)
AIM_AT, AIM, EAGLE_MP, VISION_MP = (FIRST, 48, 56), (2, 3, 4), (105, 130, 156), (123, 153, 183)
WAR_AT, WAR_ATK, WAR_DEF, WAR_MP, WAR_ORE = (58, 66, 74), (4, 7, 10), (5, 10, 15), (162, 184, 207), (4, 8, 12)
REVENGE_AT, REFLECTED, REVENGE_S = (56, 64, 70), (10, 15, 20), 20
GREAT_AT = (70, 75)
SPIRIT_MP, SHIELD_MP, GUARD = (108, 144, 180), (126, 168, 210), (5, 10, 15)
EMBLEM_AT, EMBLEM_MP = (62, 73), (210, 245)
FURY_AT, FURY_UP, MYSTIC_ATK, MYSTIC_MP = (FIRST, 56, 68, 74), (15, 20, 25, 30), (8, 10, 12, 15), (6, 8, 10, 12)
CLEAR_AT, CLEAR_MP, CLEAR_S = (45, 62, 74), (45, 52, 60), (20, 16, 12)
IMPACT_AT, IMPACT_HP = (44, 56, 68), (15, 23, 30)
PRESERVE_AT = (44, 48, 52, 56, 60, 64, 68, 72)
BARRIER = (1200, 1750, 2300, 2850, 3400, 3900, 4450, 5000)
PRESERVE_HP = tuple(v // 4 for v in BARRIER)
ONSLAUGHT_AT, BURN, ONSLAUGHT_S = (65, 70, 75), (50, 70, 90), (7, 6, 5)
# Blazing Circle (1171) of the same level: its power, the Curse costs a half more.
ONSLAUGHT_POWER, ONSLAUGHT_MP = (56, 60, 64), (94, 98, 103)
CURSE_AT = (48, 52, 56, 58, 60, 62, 64, 66, 68, 70, 73, 75)
CURSE_POWER = (38, 42, 46, 48, 50, 52, 55, 57, 58, 60, 62, 64)
CURSE_MP = (101, 110, 119, 125, 129, 134, 140, 144, 147, 150, 153, 155)
UNITY_CUT = (10, 15, 20, 25, 30, 35, 40, 50)
FLAMES_AT, FLAMES_S, LOCK_S = (68, 75), (10, 15), 600

PASSIVE = dict(operateType='P', targetType='SELF')
SONG = dict(operateType='A2', targetType='PARTY', affectRange=1000, abnormalTime=1200, hitTime=2500, reuseDelay=20000, isMagic=1, effectPoint=500)
PAAGRIO = dict(SONG, targetType='PARTY_CLAN', affectRange=900)
ONE = dict(SONG, targetType='PARTY_MEMBER', castRange=400, effectRange=900)
del ONE['affectRange']
GREAT = dict(abnormalType='MULTI_BUFF', abnormalTime=1200, abnormalLevel=2, itemConsumeId=ORE)
AROUND = dict(operateType='A2', targetType='AURA', affectRange=200, isMagic=1, isDebuff='true', basicProperty='MEN', lvlBonusRate=1, hitTime=4000, effectPoint=-600)
MANY, SEAL = '6-13', '8-13'  # getAffectLimit draws [0, additional): 6..18 and 8..20 enemies.
FIRE = dict(element=0, elementPower=20)
LONG = '20 хв.'
BOUND = 'Тільки група, зникає при виході з неї.'


def down(values):
    return tuple(f'{(100 - v) / 100:g}' for v in values)


def same(number):
    return f'skill{number:04d}#skill{number:04d}'


def berserk(number, name, base, icon):
    return Spec(number, name, RAGE_AT, RAGE_MP, icon, RAGE,
                tuple(f'Маг. атака +{R_MATK[i]}%, фіз. атака й швидкість атаки та магії +{R_PATK[i]}%, біг +{R_RUN[i]}. Маг. захист −{R_MDEF[i]}%, фіз. захист '
                      f'−{R_PDEF[i]}%, ухилення −{R_EVASION[i]}. {LONG}' for i in range(5)),
                # The scale of Berserker Spirit: only the last rank equals its second one.
                dict(base, abnormalType='BERSERKER', abnormalLevel=(1, 1, 1, 1, 2)),
                (buff((('mAtk', up(R_MATK), 'mul'), ('pAtk', up(R_PATK), 'mul'), ('mDef', down(R_MDEF), 'mul'), ('pDef', down(R_PDEF), 'mul'),
                       ('mAtkSpd', up(R_PATK), 'mul'), ('pAtkSpd', up(R_PATK), 'mul'), ('runSpd', R_RUN, 'add'), ('rEvas', R_EVASION, 'sub'))),))


def victory(number, name, base, icon, mp, ore):
    return Spec(number, name, GREAT_AT, mp, icon, VICTORY,
                tuple(f'Макс. HP +{h}% і стільки ж HP одразу, фіз. захист, маг. атака й захист, сила фіз. криту +{d}%, фіз. атака й сила фіз. умінь +{a}%, '
                      f'швидкість атаки та магії +{s}%, точність +{c}, шанс маг. криту +{m}%, опір ослабленням +{r}%. Біг −10%. 20 хв, відновлення 5 хв. '
                      f'Забирає {o} Spirit Ore.' for h, d, a, s, c, m, r, o in zip((10, 15), (6, 10), (3, 5), (5, 8), (2, 3), ('1', '1,5'), (8, 10), ore)),
                dict(base, **GREAT, itemConsumeCount=ore, reuseDelay=300000),
                (('MaxHp', {'power': (10, 15), 'type': 'PER', 'heal': 'true'}, (), ()),
                 buff((('accCombat', (2, 3), 'add'), ('physicalSkillPower', up((3, 5)), 'mul'), ('pAtk', up((3, 5)), 'mul'), ('pDef', up((6, 10)), 'mul'),
                       ('pAtkSpd', up((5, 8)), 'mul'), ('critDmg', up((6, 10)), 'mul'), ('mAtk', up((6, 10)), 'mul'), ('mDef', up((6, 10)), 'mul'),
                       ('mAtkSpd', up((5, 8)), 'mul'), ('mCritRate', (1, 1.5), 'add'), ('debuffVuln', (8, 10), 'sub'), ('runSpd', ('0.9',) * 2, 'mul')))))


def strength(number, name, base, icon, mp, ore, stat, values, donor):
    label = 'Фіз. атака' if stat == 'pAtk' else 'Фіз. захист'
    return Spec(number, name, WAR_AT, mp, icon, donor, tuple(f'{label} +{v}%. {LONG} Забирає {o} Spirit Ore.' for v, o in zip(values, ore)),
                dict(base, abnormalType='PA_PD_UP', abnormalLevel=(1, 2, 3), itemConsumeId=ORE, itemConsumeCount=ore), (buff(((stat, up(values), 'mul'),)),))


def skills():
    yield berserk(BERSERK, 'Chant of Berserker', SONG, 'skill1062#skill1002')
    yield Spec(ELEMENTS, 'Chant of Elements', (72,), (180,), 'skill1352#skill1007', 1284,
               (f'Захист від вогню, води, вітру й землі +15. {LONG} {BOUND}',), dict(SONG, abnormalType='ELEMENTAL_ARMOR', abnormalLevel=1),
               (buff(tuple((s, (15,), 'add') for s in ('fireRes', 'waterRes', 'windRes', 'earthRes'))),))
    # The slot of the Emblem and Arcane Protection. What else it excludes: AiOrcs.apart.
    yield Spec(SPIRIT, 'Chant of Protection Spirit', WAR_AT, SPIRIT_MP, 'skill1362#skill1009', 1362,
               tuple(f'Захист від сили фіз. криту +{GUARD[i]}%, опір ослабленням +{(10, 15, 20)[i]}%, опір зняттю бафів +{(10, 20, 30)[i]}%. {LONG} {BOUND}'
                     for i in range(3)), dict(SONG, abnormalType='RESIST_DEBUFF_DISPEL', abnormalLevel=(1, 2, 3)),
               (buff((('defCritDamage', down(GUARD), 'mul'), ('debuffVuln', (10, 15, 20), 'sub'), ('cancelVuln', (10, 20, 30), 'sub'))),))
    yield strength(WAR, 'War Motive', ONE, 'skill1390#skill1388', (54, 61, 69), (1, 2, 3), 'pAtk', WAR_ATK, WAR_CHANT)
    yield strength(EARTH, 'Earth Motive', ONE, 'skill1391#skill1389', (54, 61, 69), (1, 2, 3), 'pDef', WAR_DEF, EARTH_CHANT)
    yield victory(MOTIVE, 'Motive of Victory', ONE, 'skill1363#skill1388', (95, 95), (5, 10))
    # The two rituals act in AiOrcs.used: an effect of their own would only be counted twice.
    help_one = dict(operateType='A1', targetType='PARTY_MEMBER', castRange=600, effectRange=1100, isMagic=1, effectPoint=300)
    yield Spec(CLEARANCE, 'Ritual of Clearance', CLEAR_AT, CLEAR_MP, 'skill1409#skill1244', 1409,
               ('Знімає одне ослаблення з члена групи. Відновлення 20 с.',
                *(f'Знімає одне ослаблення з члена групи, кожне наступне з шансом 50%, усього до {n}. Відновлення {s} с.' for n, s in ((2, 16), (3, 12)))),
               dict(help_one, hitTime=1500, reuseDelay=tuple(s * 1000 for s in CLEAR_S)))
    yield Spec(SACRIFICE, 'Ritual of Self-Sacrifice', (45,), (45,), 'skill1409#skill0001', 1409,
               ('Переносить усі ослаблення члена групи на себе. Відновлення 20 с.',), dict(help_one, hitTime=1500, reuseDelay=20000))
    haste = trigger(15, FURIOUS, (1, 2, 3, 4), targetType='PARTY')
    yield Spec(FURY, 'Great Fury', FURY_AT, (0,) * 4, 'skill1251#skill0176', 205,
               tuple(f'Звичайний удар, Freezing Flame і Aura Sink з шансом 15% дають групі +{v}% до швидкості атаки на 10 с.' for v in FURY_UP), PASSIVE,
               (*dealt(haste), *(('TriggerSkillBySkill', {**haste, 'castSkillId': s}, (), ()) for s in (FREEZING, AURA_SINK))))
    short = dict(operateType='A2', targetType='PARTY', affectRange=1000, abnormalTime=10, abnormalLevel=(1, 2, 3, 4), isMagic=0, effectPoint=100)
    yield Spec(FURIOUS, 'Great Fury', FURY_AT, (0,) * 4, 'skill1251#skill0176', 78, tuple(f'Швидкість атаки +{v}%, 10 с.' for v in FURY_UP),
               dict(short, abnormalType='SUB_TRIGGER_CRT_RATE_UP'), (buff((('pAtkSpd', up(FURY_UP), 'mul'),)),))
    yield Spec(PRESERVE, 'Ritual of Preserve', PRESERVE_AT, (40,) * 8, 'skill1244#skill1040', 1040,
               tuple(f'Віддає {PRESERVE_HP[i]} HP і ставить на члена групи бар’єр, що поглинає {BARRIER[i]} шкоди. Застосування вмінь на 15% швидше, опір спаленню '
                     'мани +50%. 15 с, фіксоване відновлення 20 с.' for i in range(8)),
               dict(help_one, operateType='A2', abnormalType='MULTI_BUFF_A', abnormalTime=15, abnormalLevel=tuple(range(1, 9)), hitTime=1000, reuseDelay=20000,
                    staticReuse='true', hpConsume=PRESERVE_HP), (buff(()),))
    yield Spec(LEGACY, "Legacy of Pa'agrio", GREAT_AT, (284,) * 2, 'skill1414#skill1268', VICTORIES,
               tuple(f'Макс. HP +{h}%, шанс фіз. криту +{h}%, фіз. захист, маг. атака й захист, сила маг. криту +{d}%, фіз. атака й сила фіз. умінь +{a}%, '
                     f'швидкість атаки та магії +{s}%, вампіризм +{v}%, опір ослабленням +{r}%. Біг −10%. 20 хв, відновлення 3 хв. Забирає 50 Spirit Ore.'
                     for h, d, a, s, v, r in zip((10, 15), (6, 10), (3, 5), (5, 8), (2, 3), (8, 10))),
               dict(SONG, **GREAT, itemConsumeCount=50, reuseDelay=180000),
               (buff((('maxHp', up((10, 15)), 'mul'), ('physicalSkillPower', up((3, 5)), 'mul'), ('pAtk', up((3, 5)), 'mul'), ('pDef', up((6, 10)), 'mul'),
                      ('pAtkSpd', up((5, 8)), 'mul'), ('critRate', up((10, 15)), 'mul'), ('mAtk', up((6, 10)), 'mul'), ('mDef', up((6, 10)), 'mul'),
                      ('mAtkSpd', up((5, 8)), 'mul'), ('mCritPower', up((6, 10)), 'mul'), ('debuffVuln', (8, 10), 'sub'), ('absorbDam', (2, 3), 'add'),
                      ('runSpd', ('0.9',) * 2, 'mul'))),))
    yield Spec(SHIELD, "Protection Shield of Pa'agrio", WAR_AT, SHIELD_MP, 'skill1250#skill1005', 1250,
               tuple(f'Захист від сили фіз. криту й фіз. захист +{v}%. {LONG} {BOUND} Замінює Chant of Protection Spirit, Counter Critical, Earth Chant і Greater Shield.' for v in GUARD),
               dict(SONG, abnormalType='PROTECTION', abnormalLevel=(1, 2, 3)), (buff((('defCritDamage', down(GUARD), 'mul'), ('pDef', up(GUARD), 'mul'))),))
    flow = trigger(15, MYSTICAL, (1, 2, 3, 4), targetType='PARTY')
    yield Spec(MYSTIC, 'Mystic Fury', FURY_AT, (0,) * 4, 'skill1059#skill0176', 205,
               tuple(f'Серце, Честь, Прокляття й Натиск Пааґріо та печаті Gloom, Flame, Blockade з шансом 15% дають групі маг. атаку +{MYSTIC_ATK[i]}% і вміння та '
                     f'ритми дешевші на {MYSTIC_MP[i]}% MP на 10 с.' for i in range(4)), PASSIVE,
               tuple(('TriggerSkillBySkill', {**flow, 'castSkillId': s}, (), ()) for s in (HEART, HONOR, GLOOM, SEAL_FLAME, ONSLAUGHT, BLOCKADE, CURSE)))
    yield Spec(MYSTICAL, 'Mystic Fury', FURY_AT, (0,) * 4, 'skill1059#skill0176', 78,
               tuple(f'Маг. атака +{MYSTIC_ATK[i]}%, витрата MP −{MYSTIC_MP[i]}%, 10 с.' for i in range(4)), dict(short, abnormalType='MA_MD_UP'),
               (buff((('mAtk', up(MYSTIC_ATK), 'mul'), *((f'{kind}MpConsumeRate', down(MYSTIC_MP), 'mul') for kind in ('physical', 'magical', 'dance')))),))
    yield Spec(ONSLAUGHT, "Onslaught of Pa'agrio", ONSLAUGHT_AT, ONSLAUGHT_MP, 'skill1171#skill1108', 1171,
               tuple(f'Вогонь силою {ONSLAUGHT_POWER[i]} по цілі й ворогах навколо неї, 6–18 цілей. Підпалює їх: {BURN[i]} шкоди за секунду 15 с. '
                     f'Відновлення {ONSLAUGHT_S[i]} с.' for i in range(3)),
               dict(AROUND, **FIRE, targetType='AREA', castRange=600, effectRange=1100, affectLimit=MANY, abnormalType='FIRE_DOT', abnormalTime=15,
                    abnormalLevel=(1, 2, 3), abnormalVisualEffect='DOT_BLEEDING', activateRate=70, power=ONSLAUGHT_POWER, reuseDelay=tuple(s * 1000 for s in ONSLAUGHT_S)),
               (('MagicalDamage', {}, (), ()), ('DamOverTime', {'ticks': 5, 'power': BURN}, (), ())))
    yield Spec(BLOCKADE, 'Seal of Blockade', (72,), (103,), 'skill1108#skill1246', 1108,
               ('Магія силою 62 по 6–18 ворогах навколо. З великим шансом не дає їм бити 5 с. Відновлення 75 с.',),
               dict(AROUND, affectLimit=MANY, abnormalType='NORMAL_ATTACK_BLOCK', abnormalTime=5, abnormalLevel=1, activateRate=80, power=62, reuseDelay=75000),
               (('MagicalDamage', {}, (), ()), ('PhysicalDamageMute', {}, (), ())))
    yield Spec(CURSE, "Curse of Pa'agrio", CURSE_AT, CURSE_MP, 'skill1245#skill1366', 1245,
               tuple(f'Магія силою {p}, що стрибає по 6–18 ворогах. На кожного може лягти випадкове ослаблення з тих, які ви знаєте'
                     + (', разом із Seal of Despair' if i > 7 else '') + (' і Seal of Disease' if i > 9 else '') + '. Відновлення 30 с.'
                     for i, p in enumerate(CURSE_POWER)),
               dict(operateType='A1', targetType='ONE', castRange=600, effectRange=1100, affectRange=400, affectLimit=MANY, isMagic=1, hitTime=4000,
                    reuseDelay=30000, power=CURSE_POWER, effectPoint=-600), (('MagicalDamage', {}, (), ()),))
    yield Spec(UNITY, "Unity of Pa'agrio", (FIRST,), (0,), 'skill1416#skill1305', 205,
               (f'Що більше групи поруч, то дешевші вміння: на {"/".join(map(str, UNITY_CUT))}% MP для 2–9 членів групи. Ритмів не стосується.',), PASSIVE)
    # The two locks only have to be seen and to run out: AiOrcs.used puts them on and asks for them.
    lock = dict(operateType='A2', targetType='SELF', isMagic=0, canBeDispeled='false', effectPoint=1)
    yield Spec(AVENGED, 'Chant of Revenge Block', (56,), (0,), same(REVENGE), 78, ('Chant of Revenge на вас ще не діє. 10 хв.',),
               dict(lock, abnormalType='TIME_CHECK', abnormalTime=LOCK_S, abnormalLevel=1), (buff(()),))
    yield Spec(SCORCHED, 'Flames of Invincibility Block', FLAMES_AT, (0,) * 2, same(INVINCIBLE), 78,
               ('Flames of Invincibility на вас ще не діє, ви самі її теж не застосуєте. 10 хв після кінця захисту.',) * 2,
               dict(lock, abnormalType='LIMIT', abnormalTime=tuple(LOCK_S + s for s in FLAMES_S), abnormalLevel=1), (buff(()),))


def impact():
    return Spec(IMPACT, 'Life Impact', IMPACT_AT, (45, 60, 75), 'skill1229#skill1256', 1218,
                tuple(f'Відновлює {v}% макс. HP члену групи, на якому діє Chant of Life або The Heart of Pa’agrio. Відновлення 15 с.' for v in IMPACT_HP),
                dict(operateType='A1', targetType='PARTY_MEMBER', castRange=600, effectRange=1100, isMagic=1, hitTime=1500, reuseDelay=15000, effectPoint=400),
                (('HealPercent', {'power': IMPACT_HP}, (), ()),))


def enchanted():
    """Their ranks are new, the enchant routes stay stock with the price and the time in proportion."""
    flame = dict(abnormalType='CASTING_TIME_DOWN', abnormalLevel=(1, 1, 1, 2, 2, 2, 3))  # The scale of Acumen: 15, 23, 30%.
    fast = (buff((('mAtkSpd', up(FLAME_UP), 'mul'),)),)
    texts = tuple(f'Швидкість магії +{v}%. {LONG}' for v in FLAME_UP)
    yield Spec(FLAME, 'Flame Chant', FLAME_AT, FLAME_MP, same(FLAME), FLAME, texts, dict(SONG, **flame), fast)
    yield Spec(WISDOM, "The Wisdom of Pa'agrio", FLAME_AT, FLAME_MP, same(WISDOM), WISDOM, texts, dict(PAAGRIO, **flame), fast)
    yield berserk(RAGE, "The Rage of Pa'agrio", PAAGRIO, same(RAGE))
    for number, name, base, mp in ((EAGLE, 'Chant of Eagle', SONG, EAGLE_MP), (VISION, "The Vision of Pa'agrio", PAAGRIO, VISION_MP)):
        yield Spec(number, name, AIM_AT, mp, same(number), number, tuple(f'Точність +{v}. {LONG}' for v in AIM),
                   dict(base, abnormalType='HIT_UP', abnormalLevel=(1, 2, 3)), (buff((('accCombat', AIM, 'add'),)),))
    # What it returns: AiOrcs.reflect, the stock reflection knows only melee hits.
    yield Spec(REVENGE, 'Chant of Revenge', REVENGE_AT, (229, 252, 272), same(REVENGE), REVENGE,
               tuple(f'Повертає нападникам {v}% будь-якої шкоди. Група, {REVENGE_S} с. Фіксоване відновлення 10 хв, на кожного діє не частіше.' for v in REFLECTED),
               dict(SONG, abnormalType='WILL', abnormalLevel=(1, 2, 3), abnormalTime=REVENGE_S, reuseDelay=600000, staticReuse='true'), (buff(()),))


def plain():
    """Stock numbers without enchant routes."""
    yield strength(WAR_CHANT, 'War Chant', SONG, same(WAR_CHANT), WAR_MP, WAR_ORE, 'pAtk', WAR_ATK, WAR_CHANT)
    yield strength(EARTH_CHANT, 'Earth Chant', SONG, same(EARTH_CHANT), WAR_MP, WAR_ORE, 'pDef', WAR_DEF, EARTH_CHANT)
    yield victory(VICTORY, 'Chant of Victory', SONG, same(VICTORY), (284,) * 2, (25, 50))
    magnus = dict(SONG, **{**GREAT, 'abnormalLevel': 1}, itemConsumeCount=50, reuseDelay=300000)
    yield Spec(MAGNUS, "Magnus' Chant", (75,), (287,), same(MAGNUS), MAGNUS,
               ('Макс. MP +20%, маг. атака й захист +15%, швидкість магії +8%, захист від вогню, води, вітру й землі +10, опір ослабленням і зняттю бафів +20%. '
                'Відновлення MP +4 у мантії, +1,5 в іншій броні. 20 хв, відновлення 5 хв. Забирає 50 Spirit Ore.',), magnus,
               (buff((('maxMp', ('1.2',), 'mul'), ('mAtk', ('1.15',), 'mul'), ('mDef', ('1.15',), 'mul'), ('mAtkSpd', ('1.08',), 'mul'),
                      *((s, (10,), 'add') for s in ('fireRes', 'waterRes', 'windRes', 'earthRes')), ('debuffVuln', (20,), 'sub'), ('cancelVuln', (20,), 'sub'))),
                buff((('regMp', (1.5,), 'add'),), ('HEAVY,LIGHT',)), buff((('regMp', (4,), 'add'),), ('MAGIC',))))
    yield Spec(VICTORIES, "Victories of Pa'agrio", (75,), (284,), same(VICTORIES), VICTORIES,
               ('Макс. CP, макс. MP і відновлення CP +20%, шанс фіз. криту +15%, фіз. захист, маг. атака й захист, сила маг. криту +10%, швидкість атаки та магії +8%, '
                'фіз. атака й сила фіз. умінь +5%, опір ослабленням +10%. Біг −10%. Група й клан, 20 хв, відновлення 5 хв. Забирає 50 Spirit Ore.',),
               dict(PAAGRIO, **GREAT, itemConsumeCount=50, reuseDelay=300000),
               (buff((*((s, ('1.2',), 'mul') for s in ('maxCp', 'maxMp', 'regCp')), ('physicalSkillPower', ('1.05',), 'mul'), ('pAtk', ('1.05',), 'mul'),
                      ('pAtkSpd', ('1.08',), 'mul'), ('mAtkSpd', ('1.08',), 'mul'), ('critRate', ('1.15',), 'mul'),
                      *((s, ('1.1',), 'mul') for s in ('pDef', 'mAtk', 'mDef', 'mCritPower')), ('debuffVuln', (10,), 'sub'), ('runSpd', ('0.9',), 'mul'))),))
    yield Spec(EMBLEM, "Pa'agrio's Emblem", EMBLEM_AT, EMBLEM_MP, same(EMBLEM), EMBLEM,
               tuple(f'Опір ослабленням +{d}%, опір зняттю бафів +{c}%. Група й клан, 20 хв.' for d, c in ((12, 20), (20, 30))),
               dict(PAAGRIO, abnormalType='RESIST_DEBUFF_DISPEL', abnormalLevel=(1, 2), abnormalTime=1200, reuseDelay=120000),
               (buff((('debuffVuln', (12, 20), 'sub'), ('cancelVuln', (20, 30), 'sub'))),))
    yield Spec(DESPAIR, 'Seal of Despair', (68, 74), (95, 107), same(DESPAIR), DESPAIR,
               tuple(f'8–20 ворогів навколо: швидкість атаки, шанс і сила фіз. криту, маг. захист −{15 * k}%, швидкість магії й біг −{10 * k}%, фіз. атака −{5 * k}%, '
                     f'точність −{3 * k}. 15 с, відновлення 30 с.' for k in (1, 2)),
               dict(AROUND, affectLimit=SEAL, abnormalType='ULTIMATE_DEBUFF', abnormalTime=15, abnormalLevel=(1, 2), activateRate=40, trait='DEATH', reuseDelay=30000),
               (('Debuff', {}, (('accCombat', (3, 6), 'sub'), ('pAtk', down((5, 10)), 'mul'), ('mAtkSpd', down((10, 20)), 'mul'), ('runSpd', down((10, 20)), 'mul'),
                                *((s, down((15, 30)), 'mul') for s in ('pAtkSpd', 'critRate', 'critDmg', 'mDef'))), ()),))
    yield Spec(DISEASE, 'Seal of Disease', (73,), (105,), same(DISEASE), DISEASE, ('8–20 ворогів навколо отримують удвічі менше лікування. 20 с, відновлення 15 с.',),
               dict(AROUND, affectLimit=SEAL, abnormalType='HEAL_EFFECT_DOWN', abnormalTime=20, abnormalLevel=1, activateRate=40, reuseDelay=15000),
               (('Debuff', {}, (('healEffect', ('0.5',), 'mul'),), ()),))
    yield Spec(INVINCIBLE, 'Flames of Invincibility', FLAMES_AT, (73,) * 2, same(INVINCIBLE), INVINCIBLE,
               tuple(f'Група й клан невразливі {s} с. Потім на того ж персонажа не діє ще 10 хв. Фіксоване відновлення 30 хв.' for s in FLAMES_S),
               dict(PAAGRIO, abnormalType='INVINCIBILITY', abnormalVisualEffect='INVINCIBILITY', abnormalTime=FLAMES_S, abnormalLevel=1, blockedInOlympiad='true',
                    hitTime=5000, itemConsumeId=8876, itemConsumeCount=1, reuseDelay=1800000, staticReuse='true'), (('Invincible', {}, (), ()),))
    yield Spec(GATE, 'Gate Chant', FLAMES_AT, (284,) * 2, same(GATE), GATE,
               tuple(f'Збирає всю групу біля себе, забирає {n} Summoning Crystal. Ви вступаєте в бій і стаєте PvP-ціллю. Перші 5 хв у групі не працює. '
                     f'Фіксоване відновлення {t}.' for n, t in ((8, '4 год'), (4, '30 хв'))),
               dict(operateType='A1', targetType='SELF', isMagic=1, hitTime=(60000, 15000), itemConsumeId=SUMMON_CRYSTAL, itemConsumeCount=(8, 4),
                    reuseDelay=(14400000, 1800000), staticReuse='true', effectPoint=467), (('CallParty', {}, (), ()),))


def node(s, *conditions):
    skill_xml(root := ET.Element('list'), s)
    for condition in conditions:
        root[0].insert(list(root[0]).index(root[0].find('effects')), condition)
    return root[0]


def route(s):
    """The skill with the enchant routes of the stock one: longer (101) and cheaper (141)."""
    made, stock = node(s), stock_skill(s.id)
    old = sum(int(stock.find(f"table[@name='#{t}']").text.split()[-1]) for t in ('mpConsume', 'mpInitialConsume'))
    price, start, times = (next(t for t in stock.iter('table') if t.get('name').lower() == f'#ench{name}')
                           for name in ('2mpconsume', '2mpinitialconsume', '1abnormaltimes'))
    total = [(int(a) + int(b)) * s.mp[-1] / old for a, b in zip(price.text.split(), start.text.split())]
    price.text, start.text = ' '.join(f'{v:.0f}' for v in total), ' '.join(['0'] * len(total))
    times.text = ' '.join(f'{int(v) * s.server["abnormalTime"] / 1200:.0f}' for v in times.text.split())
    for at, table in enumerate(t for t in stock.findall('table') if 'ench' in t.get('name')):
        made.insert(at, table)
    made.extend([part for part in stock if part.tag.startswith('enchant')])
    for key, value in stock.items():
        if key.startswith('enchantGroup'):
            made.set(key, value)
    return made


def seal(number):
    made = stock_skill(number)
    made.find('abnormalTime').text, made.find('affectLimit').text = '30', SEAL
    return made


def heavy():
    made = stock_skill(HEAVY)
    made.find('effects/effect/mul[@stat="mAtkSpd"]/value').text = '1.8'
    part = ET.SubElement(made.find('effects/effect'), 'mul', stat='regMp')
    ET.SubElement(part, 'value').text = '1.2'
    ET.SubElement(part, 'using', kind='HEAVY')
    return made


def table(skill, name):
    return tuple(float(v) for v in skill.find(f"table[@name='#{name}']").text.split())


def told(made):
    """What the client says about the three stock skills with a few numbers changed."""
    number = int(made.get('id'))
    if number == HEAVY:
        texts = tuple(f'У важкій броні: фіз. захист +{v:g}, швидкість магії +80%, швидкість атаки +25%, відновлення MP +20%.' for v in table(made, 'pDef'))
        return Spec(number, made.get('name'), table(made, 'magicLevel'), (0,) * 43, same(number), number, texts, {})
    mp = tuple(int(a + b) for a, b in zip(table(made, 'mpConsume'), table(made, 'mpInitialConsume')))
    text = {SCOURGE: 'не відновлюють HP', SUSPENSION: 'втричі довше чекають на свої вміння'}[number]
    return Spec(number, made.get('name'), mp, mp, same(number), number, (f'8–20 ворогів навколо {text}. 30 с, відновлення 20 с.',) * len(mp),
                dict(affectRange=200, hitTime=4000, isDebuff='true'))


def conditions(s):
    if s.id == GATE:
        return stock_skill(GATE).findall('conditions')
    if s.id == INVINCIBLE:
        return [ET.fromstring(f'<conditions msg="Ще діє Flames of Invincibility Block."><not><player active_effect_id="{SCORCHED}" /></not></conditions>')]
    if s.id == IMPACT:
        return [ET.fromstring('<conditions msg="На цілі має діяти Chant of Life або The Heart of Pa\'agrio."><or>'
                              + ''.join(f'<target active_effect_id="{n}" />' for n in (LIFE, HEART)) + '</or></conditions>')]
    return []


def client(s):
    """Its table holds one cast time for all ranks: the one of the last, the server tells the real one."""
    return replace(s, server={**s.server, 'hitTime': 15000}) if s.id == GATE else s


own, fresh, kept = list(skills()), [*plain(), impact()], list(enchanted())
edited = [seal(SCOURGE), seal(SUSPENSION), heavy()]
hidden = (FURIOUS, MYSTICAL, AVENGED, SCORCHED)
every = {s.id: s for s in (*own, *fresh, *kept)}
assert set(IDS) <= set(every)


def rows(number, levels=None, first=1):
    return [(at, number, rank, every[number].name) for rank, at in enumerate(levels or every[number].grades, first)]


shared = [*rows(IMPACT), *rows(PRESERVE)]
learn = {
    SHAMAN: rows(FLAME, FLAME_AT[:4]),
    WARCRYER: [*rows(FLAME, FLAME_AT[4:], 5), *(row for n in (BERSERK, EAGLE, ELEMENTS, SPIRIT, WAR, EARTH, MOTIVE, VICTORY, MAGNUS, REVENGE, FURY, CLEARANCE,
                                                             SACRIFICE, GATE) for row in rows(n)), *shared],
    OVERLORD: [*rows(WISDOM, (FIRST,) * 5 + (45, 50)), *(row for n in (RAGE, VISION, SHIELD, LEGACY, VICTORIES, EMBLEM, MYSTIC, ONSLAUGHT, BLOCKADE, CURSE, UNITY,
                                                                    DESPAIR, DISEASE, INVINCIBLE) for row in rows(n)), *shared]}
main('orcs', 'AiOrcs', own, learn, ids={**dict(zip(NAMES, IDS)), **{name: globals()[name] for name in STOCK_NAMES}}, hidden=hidden,
     replaced={'1stClass/OrcShaman.xml': (FLAME,), '2ndClass/Warcryer.xml': (FLAME, EAGLE, REVENGE), '2ndClass/Overlord.xml': (WISDOM, RAGE, VISION),
               '3rdClass/Doomcryer.xml': (VICTORY, MAGNUS, GATE, 328, 329), '3rdClass/Dominator.xml': (DESPAIR, DISEASE, VICTORIES, EMBLEM, INVINCIBLE, 328, 329)},
     extra=[*(node(s, *conditions(s)) for s in fresh), *map(route, kept), *edited], shown=[*map(client, fresh), *kept, *map(told, edited)],
     constants='\t/** By rank, percent and points; the last one by the members of the party nearby, from two. */\n\tstatic final int[] '
               + ', '.join(f'{name} = {{ {", ".join(map(str, values))} }}' for name, values in (('REFLECTED', REFLECTED), ('BARRIER', BARRIER), ('UNITY_CUT', UNITY_CUT)))
               + ';')

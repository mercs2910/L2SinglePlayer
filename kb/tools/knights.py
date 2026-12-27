#!/usr/bin/env python3
"""The knights of Lu4: Paladin, Dark Avenger, Temple Knight, Shillien Knight, their first and third professions. See tools/knights/README.md."""
import sys
from xml.etree import ElementTree as ET

from combined_buffs import OUT, xml
from family import main, stock_skill
from smith import stock, trigger, up
from spoiler import CRUSHING_MP, CRUSHING_POWER, STEPS, STOCK, Spec, buff, skill_xml

PALUS = 32
PALADIN, AVENGER, TEMPLE, SHILLIEN = SECOND = 5, 6, 20, 33
THIRD = 90, 91, 99, 106
FIRST = 40
BARDS = 21, 34
COMMON = 16, 17, 30, 43, 51, 52, 55, 57  # The healers, Prophet, the orc shamans, the dwarves: the professions made as on Lu4 so far.
(MASTERY, DEFLECT_MAGIC, WISDOM, HEALTH, STRIKE, AURA, SACRIFICE, FAITH, DEFLECT, IRON, IRON_ON, CHALLENGE, CHALLENGE_ON, ANTI_MAGIC) = range(11150, 11164)
ENDURANCE, ENDURING = range(11164, 11168), range(11168, 11172)  # By profession in the order of SECOND.
(READY, READY_ON, PATIENCE, PATIENCE_ON, WHIRLWIND, SMART, BANE, DARK_ARMOR, DARK_BLADE, FURY, ARCANE, RELIEF, GLOOM, DARK_CLAW, FATAL_CLAW,
 CANCEL_CLAW, NATURE) = range(11172, 11189)
AGGRESSION, HATRED, POWER_STRIKE, HEAVY, ANGELIC = 28, 18, 3, 232, 406
ATTACK, DEFENCE, ARROW, SANCTUARY, PLAGUE, HOLY_AURA, ULTIMATE = 77, 91, 112, 97, 103, 107, 110
GUARD, FORTRESS, LAST_FORTRESS, KNIGHTHOOD, VENGEANCE = 288, 322, 291, 429, 368
LIFE, DEATH, PHYSICAL, MAGICAL, BASH, SLAM = 341, 342, 350, 351, 352, 353
HOLY_STRIKE, TRIBUNAL, JUDGMENT, ARREST, SHACKLE, MASS_SHACKLE = 49, 400, 401, 402, 403, 404
PHANTOM, VIPER, ATTRACTIVE, PANTHER = 33, 278, 449, 283
FORTITUDE, PHOENIX, AEGIS, HOLY_BLADE, HOLY_ARMOR, BANISH = 335, 438, 318, 196, 197, 405

STRIKE_POWER = tuple(round(v * .56) for v in CRUSHING_POWER)  # On the scale of Tribunal.
STRIKE_MP = tuple(round(v * .9) for v in CRUSHING_MP)
LATE = (55, 58, 60, 62, 64, 66, 68, 70, 72, 74)
AURA_AT, FAITH_AT, TOUCH_AT, TOUCH_TIME, MIRROR_AT = (FIRST, 50, 60, 70), (58, 66, 74), (56, 65, 73), (30, 45, 60), (52, 60, 66, 70, 74)
MIRROR, MIRROR_WEAK, MIRROR_MP = (10, 15, 20, 25, 30), (2, 4, 6, 8, 10), (24, 28, 31, 33, 35)
RESIST_AT, RESIST = (FIRST, 65, 73), (10, 15, 20)
ENDURE_AT, STEP, STEP_RES, VAMPIRE = (FIRST, 70, 75), (5, 7, 10), (7, 10, 15), (3, 4, 5)
FURY_AT, FURY_BY, ARCANE_AT, ARCANE_BY = (32, FIRST, 48, 56, 64, 72), (10, 15, 20, 25, 29, 33), (36, 44, 52, 60, 68, 74), (35, 45, 55, 62, 69, 75)
AURA_TIERS, AURA_RATE = ((3, 52), (4, 62), (5, 72)), (8, 12, 13, 14, 15)
MAGIC_CRIT = (10,) * 15 + tuple(round(11 + 9 * i / 36) for i in range(37))
PHYSICAL_CRIT = (15,) * 15 + tuple(round(16 + 9 * i / 36) for i in range(37))
CLAW_AT = (42, 51, 60, 64, 68, 72, 76)
CLAW_POWER = (467, 763, 1136, 1332, 1528, 1726, 1923)  # NPC Strike (4032) between its own levels.
CLAW_MP = (20, 26, 31, 33, 35, 37, 39)
HOUR = 3600
FAST = {'staticReuse': 'true'}

SELF = dict(operateType='A2', targetType='SELF', isMagic=0, effectPoint=100)
PASSIVE = dict(operateType='P', targetType='SELF')
TOGGLE = dict(operateType='T', targetType='SELF', abnormalVisualEffect='NONE')
SHIELD = ('SHIELD',)
HITS = ('PhysicalDamage', {}, (), ())
TWO_MINUTES = 'Повторно на того самого гравця діє не раніше ніж за 2 хв.'
BOUND = 'Зникає, коли хтось із вас виходить із групи.'


def down(values):
    return tuple(f'{(100 - v) / 100:g}' for v in values)


def same(value, times):
    return (value,) * times


def skills():
    yield Spec(MASTERY, 'Skill Mastery', (65,), (0,), 'skill0330#skill0330', 205,
               ('Фіз. уміння іноді не йде на перезарядку або діє вдвічі довше. Шанс залежить від STR.',), PASSIVE, (buff((('skillCritical', (1,), 'set'),)),))
    yield Spec(DEFLECT_MAGIC, 'Deflect Magic', (69,), (0,), 'skill0147#skill0147', 147, ('Шанс відбити атакувальну магію вдвічі більший.',), PASSIVE,
               (buff((('magicSuccRes', (2,), 'mul'),)),))
    yield Spec(WISDOM, 'Wisdom', RESIST_AT, (0,) * 3, 'skill0328#skill0328', 328,
               tuple(f'Опір утриманню, сну й ментальним атакам +{v}%.' for v in RESIST), PASSIVE,
               (('DefenceTrait', dict(HOLD=RESIST, SLEEP=RESIST, DERANGEMENT=RESIST), (), ()),))
    yield Spec(HEALTH, 'Health', RESIST_AT, (0,) * 3, 'skill0329#skill0329', 329, tuple(f'Опір отруті й кровотечі +{v}%.' for v in RESIST), PASSIVE,
               (('DefenceTrait', dict(POISON=RESIST, BLEED=RESIST), (), ()),))
    # Hatred of Aggression at the same level of the character: the strike has to hold what it hits.
    hate = dict(zip(numbers(AGGRESSION, 'magicLevel'), numbers(AGGRESSION, 'effectPoints')))
    yield Spec(STRIKE, 'Shield Strike', STEPS, STRIKE_MP, 'skill0353#skill0003', 92,
               tuple(f'Удар щитом силою {p} по цілі й ворогах за нею, 6–18 цілей. Монстри нападають на вас. Базовий шанс криту 15%. '
                     'Замінює Power Strike. Потрібен щит.' for p in STRIKE_POWER),
               dict(operateType='A1', targetType='FRONT_AREA', affectLimit='6-13', affectRange=150, castRange=40, effectRange=400, baseCritRate=15,
                    hitTime=1300, coolTime=200, reuseDelay=11000, nextActionAttack='true', overHit='true', power=STRIKE_POWER,
                    effectPoint=tuple(hate[at] for at in STEPS)), (HITS, ('GetAgro', {}, (), ())), SHIELD)
    party = dict(operateType='A2', targetType='PARTY', affectRange=1000, isMagic=0, effectPoint=100)
    atk, speed = (3, 4, 5, 6), (2, 3, 4, 5)
    yield Spec(AURA, 'Combat Aura', AURA_AT, (45, 58, 66, 74), 'skill0082#skill0077', 82,
               tuple(f'Група: фіз. і маг. атака +{a}%, сила лікування +{a}%, швидкість атаки й магії +{s}%, 20 хв. {BOUND}' for a, s in zip(atk, speed)),
               dict(party, abnormalTime=1200, abnormalLevel=(1, 2, 3, 4), hitTime=2500, reuseDelay=30000),
               (buff((('pAtk', up(atk), 'mul'), ('mAtk', up(atk), 'mul'), ('healEffect', up(atk), 'mul'), ('pAtkSpd', up(speed), 'mul'),
                      ('mAtkSpd', up(speed), 'mul'))),))
    yield Spec(SACRIFICE, 'Royal Sacrifice', (49,), (35,), 'skill0069#skill0110', 1069,
               (f'Член групи: фіз. і маг. захист +30%, 90% шкоди по ньому отримуєте ви, 15 с. {BOUND}',),
               dict(operateType='A2', targetType='PARTY_OTHER', castRange=600, effectRange=1100, isMagic=0, abnormalTime=15, abnormalLevel=1, hitTime=1000,
                    reuseDelay=60000, effectPoint=100), (buff((('pDef', ('1.3',), 'mul'), ('mDef', ('1.3',), 'mul'), ('transDamToPlayer', (90,), 'add'))),))
    pdef, mdef, share = (900, 1200, 1500), (600, 900, 1200), (30, 40, 50)
    yield Spec(FAITH, 'Shield of Faith', FAITH_AT, (60, 68, 75), 'skill0110#skill0197', 110,
               tuple(f'Група: фіз. захист +{p}, маг. захист +{m}, {s}% шкоди по ній отримуєте ви, 15 с. {BOUND} {TWO_MINUTES} Відновлення 15 хв.'
                     for p, m, s in zip(pdef, mdef, share)),
               dict(party, abnormalTime=15, abnormalLevel=(1, 2, 3), hitTime=1000, reuseDelay=900000),
               (buff((('pDef', pdef, 'add'), ('mDef', mdef, 'add'), ('transDamToPlayer', share, 'add'))),))
    yield Spec(DEFLECT, 'Shield Deflect Magic', (60,), (28,), 'skill0351#skill0147', 351,
               ('З шансом 40% повертає атакувальну магію тому, хто її застосував, поки у вас щит. 20 хв.',),
               dict(SELF, abnormalTime=1200, abnormalLevel=1, hitTime=2000, reuseDelay=120000), (buff((('vengeanceMdam', (40,), 'add'),), SHIELD),), SHIELD)
    yield Spec(IRON, 'Iron Shield', (65,), (0,), 'skill0153#skill0316', 153,
               ('Шкода від 100 з шансом 30% підвищує захист щита на 30% на 10 с. Не частіше разу на 15 с.',), PASSIVE,
               (('TriggerSkillByDamageReceived', {**trigger(30, IRON_ON), 'minDamage': 100, 'targetType': 'SELF'}, (), ()),))
    yield Spec(IRON_ON, 'Iron Shield', (65,), (0,), 'skill0153#skill0316', 78, ('Захист щита +30%, 10 с.',),
               dict(SELF, abnormalTime=10, abnormalLevel=1, reuseDelay=15000, **FAST), (buff((('sDef', ('1.3',), 'mul'),)),))
    yield Spec(CHALLENGE_ON, 'Challenge for Fate', (72,), (0,), 'skill0018#skill0368', 78, ('Фіз. і маг. захист +15%, 15 с.',),
               dict(SELF, abnormalTime=15, abnormalLevel=1), (buff((('pDef', ('1.15',), 'mul'), ('mDef', ('1.15',), 'mul'))),))
    yield Spec(ANTI_MAGIC, 'Anti-Magic Armor', (75,), (35,), 'skill0110#skill0147', 110, ('Маг. захист +150%, 30 с. Відновлення 15 хв.',),
               dict(SELF, abnormalTime=30, abnormalLevel=1, hitTime=1000, reuseDelay=900000), (buff((('mDef', ('2.5',), 'mul'),)),))
    yield from endurance()
    yield Spec(READY, 'Ready to Fight', (FIRST,), (0,), 'skill0028#skill0082', 205,
               ('Ваша Aggression дає всій групі на 8 с: фіз. і маг. захист, отримане лікування й опір ослабленням +5%.',), PASSIVE,
               (('TriggerSkillBySkill', {**trigger(100, READY_ON), 'castSkillId': AGGRESSION, 'targetType': 'PARTY'}, (), ()),))
    yield Spec(READY_ON, 'Ready to Fight', (FIRST,), (0,), 'skill0028#skill0082', 78,
               ('Фіз. і маг. захист, отримане лікування й опір ослабленням +5%, 8 с.',),
               dict(operateType='A2', targetType='ONE', castRange=1000, effectRange=1000, affectRange=1000, isMagic=0, effectPoint=100, abnormalTime=8, abnormalLevel=1),
               (buff((('pDef', ('1.05',), 'mul'), ('mDef', ('1.05',), 'mul'), ('healEffect', ('1.05',), 'mul'), ('debuffVuln', (5,), 'sub'))),))
    yield Spec(PATIENCE, 'Patience', (FIRST,), (0,), 'skill0420#skill0420', 205, ('Отримана шкода з шансом 10% підвищує силу ваших фіз. умінь на 10% на 15 с.',),
               PASSIVE, (('TriggerSkillByDamageReceived', {**trigger(10, PATIENCE_ON), 'targetType': 'SELF'}, (), ()),))
    yield Spec(PATIENCE_ON, 'Patience', (FIRST,), (0,), 'skill0420#skill0420', 78, ('Сила фіз. умінь +10%, 15 с.',),
               dict(SELF, abnormalTime=15, abnormalLevel=1), (buff((('physicalSkillPower', ('1.1',), 'mul'),)),))
    thrown = (946, 1024, 1154, 1246)
    yield Spec(WHIRLWIND, 'Shield Whirlwind', (52, 60, 68, 74), same(58, 4), 'skill0352#skill0036', 92,
               tuple(f'Кидок щита силою {p}. З високим шансом швидкість, швидкість атаки й магії цілі −75% на 2 с. Потрібен щит.' for p in thrown),
               dict(operateType='A2', targetType='ONE', castRange=600, effectRange=1100, isMagic=0, isDebuff='true', abnormalTime=2, abnormalLevel=1, activateRate=80,
                    basicProperty='CON', lvlBonusRate=2, hitTime=1500, reuseDelay=30000, nextActionAttack='true', power=thrown,
                    effectPoint=(-495, -566, -624, -655)),
               (HITS, ('Debuff', {}, tuple((s, same('0.25', 4), 'mul') for s in ('runSpd', 'pAtkSpd', 'mAtkSpd')), ())), SHIELD)
    yield Spec(SMART, 'Summon Smart Cubic', (73,), (69,), 'skill0067#skill0449', 67,
               ('Кубик на 60 хв: у бою знімає з вас по одному ослабленню або лікує вас.',),
               dict(operateType='A1', targetType='SELF', isMagic=1, hitTime=6000, reuseDelay=20000, itemConsumeId=1458, itemConsumeCount=13),
               (('SummonCubic', dict(cubicId=8, cubicLvl=11, cubicDelay=8, cubicDuration=HOUR, cubicMaxCount=HOUR // 8, cubicSkillChance=50), (), ()),))
    yield Spec(RELIEF, 'Smart Cubic Cleanse', (73,), (0,), 'skill0067#skill0449', 1018, ('Знімає одне ослаблення.',),
               dict(operateType='A1', targetType='ONE', isMagic=1, castRange=600, effectRange=1100, effectPoint=100),
               (('DispelByCategory', {'slot': 'debuff', 'rate': 100, 'max': 1}, (), ()),))
    power, mp = numbers(TRIBUNAL, 'power'), numbers(TRIBUNAL, 'mpConsume')
    yield Spec(BANE, "Eva's Bane", LATE, mp, 'skill1235#skill1235', 1235,
               tuple(f'Водяна сфера: фіз. удар силою {p}, отримане ціллю лікування −50% на 15 с. Базовий шанс криту 15%.' for p in power),
               dict(operateType='A2', targetType='ONE', castRange=400, effectRange=900, isMagic=0, isDebuff='true', element=1, elementPower=20, abnormalTime=15,
                    abnormalLevel=1, activateRate=80, basicProperty='MEN', lvlBonusRate=2, baseCritRate=15, overHit='true', hitTime=1300, coolTime=200,
                    reuseDelay=11000, nextActionAttack='true', power=power, effectPoint=numbers(TRIBUNAL, 'effectPoints')),
               (HITS, ('Debuff', {}, (('healEffect', same('0.5', 10), 'mul'),), ())))
    yield Spec(DARK_ARMOR, 'Dark Armor', (FIRST, 46), (7, 9), 'skill0197#skill0070', 197, tuple(f'Опір святості +{v}, поки ввімкнено.' for v in (7, 10)), TOGGLE,
               (buff((('holyRes', (7, 10), 'add'),)),))
    yield Spec(DARK_BLADE, 'Dark Blade', (43,), (8,), 'skill0196#skill0070', 196, ('Зброя б’є темрявою +10, поки ввімкнено.',), dict(TOGGLE, element=5),
               (buff((('darkPower', (10,), 'add'),)),))
    long = dict(SELF, abnormalTime=1200, isMagic=1, hitTime=4000, reuseDelay=6000)
    yield Spec(FURY, "Shillien's Fury", FURY_AT, (14, 18, 22, 26, 30, 34), 'skill1086#skill0070', 1086, tuple(f'Швидкість атаки +{v}%, на себе, 20 хв.' for v in FURY_BY),
               dict(long, abnormalType='ATTACK_TIME_DOWN', abnormalLevel=(1, 1, 1, 1, 1, 2)), (buff((('pAtkSpd', up(FURY_BY), 'mul'),)),))
    yield Spec(ARCANE, "Shillien's Arcane", ARCANE_AT, (16, 20, 24, 28, 32, 35), 'skill1059#skill0070', 1059, tuple(f'Маг. атака +{v}%, на себе, 20 хв.' for v in ARCANE_BY),
               dict(long, abnormalType='MA_UP', abnormalLevel=(1, 1, 1, 1, 2, 3)), (buff((('mAtk', up(ARCANE_BY), 'mul'),)),))
    yield Spec(GLOOM, 'Gloom', (49, 55, 60, 64, 68, 72), (0,) * 6, 'skill1263#skill1263', 1263, same('Маг. захист −23%, 30 с.', 6),
               dict(operateType='A2', targetType='ONE', isMagic=1, isDebuff='true', abnormalType='MD_DOWN', abnormalLevel=3, abnormalTime=30, activateRate=80,
                    basicProperty='MEN', lvlBonusRate=2, effectPoint=numbers(4052, 'effectPoints')), (('Debuff', {}, (('mDef', same('0.77', 6), 'mul'),), ()),))
    yield from claws()


def challenge():
    return Spec(CHALLENGE, 'Challenge for Fate', (72,), (70,), 'skill0018#skill0368', HATRED,
               ('8–20 ворогів навколо, монстри й гравці, нападають на вас 3 с. Ваш фіз. і маг. захист +15% на 15 с. Фіксоване відновлення 45 с.',),
               dict(operateType='A2', targetType='AURA', affectRange=200, affectLimit='8-13', isDebuff='true', isMagic=0, abnormalType='TARGET_LOCK',
                    abnormalTime=3, abnormalLevel=1, hitTime=1200, reuseDelay=45000, effectPoint=-6452, **FAST),
               (('TargetMe', {}, (), ()), ('GetAgro', {'affectPlayers': 'true'}, (), ())))


def endurance():
    icon = 'skill0291#skill0148'
    both = 'на 15 с з шансом 10% від отриманої шкоди. Кожне спрацювання підсилює ефект'
    kinds = ((lambda n, r, v: f'фіз. захист +{n}%, отримане лікування +{n}%, опір вогню й темряві +{r}',
              lambda: (('pDef', up(STEP), 'mul'), ('healEffect', up(STEP), 'mul'), ('fireRes', STEP_RES, 'add'), ('darkRes', STEP_RES, 'add'))),
             (lambda n, r, v: f'фіз. атака +{n}%, шанс фіз. криту +{n}%, сила фіз. криту +{n}%',
              lambda: (('pAtk', up(STEP), 'mul'), ('critRate', up(STEP), 'mul'), ('critDmg', up(STEP), 'mul'))),
             (lambda n, r, v: f'маг. захист +{n}%, шанс фіз. криту +{n}%, опір воді й святості +{r}',
              lambda: (('mDef', up(STEP), 'mul'), ('critRate', up(STEP), 'mul'), ('waterRes', STEP_RES, 'add'), ('holyRes', STEP_RES, 'add'))),
             (lambda n, r, v: f'сила фіз. криту +{n}%, {v}% шкоди стає HP, опір вітру й темряві +{r}',
              lambda: (('critDmg', up(STEP), 'mul'), ('absorbDam', VAMPIRE, 'add'), ('windRes', STEP_RES, 'add'), ('darkRes', STEP_RES, 'add'))))
    for passive, active, (text, stats) in zip(ENDURANCE, ENDURING, kinds):
        words = tuple(text(*row) for row in zip(STEP, STEP_RES, VAMPIRE))
        first = words[0]
        yield Spec(passive, 'Incredible Endurance', ENDURE_AT, (0,) * 3, icon, 205,
                   tuple(f'{first[0].upper()}{first[1:]} {both}{"" if i else " (тут лише перша сходинка)"}, до {i + 1} разів: {word}.' for i, word in enumerate(words)),
                   PASSIVE, (('TriggerSkillByDamageReceived', {**trigger(10, active), 'targetType': 'SELF'}, (), ()),))
        yield Spec(active, 'Incredible Endurance', ENDURE_AT, (0,) * 3, icon, 78, tuple(f'{w[0].upper()}{w[1:]}, 15 с.' for w in words),
                   dict(SELF, abnormalTime=15, abnormalLevel=(1, 2, 3)), (buff(stats()),))


def claws():
    """Of the panther: cast by the companion itself, or with the buttons of the Feline King by a live master."""
    hit = dict(operateType='A2', targetType='ONE', castRange=40, effectRange=400, isMagic=0, element=5, elementPower=20, hitTime=1000, coolTime=400,
               nextActionAttack='true')
    yield Spec(DARK_CLAW, 'Dark Claw', CLAW_AT, CLAW_MP, 'skill0283#skill0070', 4032, tuple(f'Удар темрявою силою {p}, опір цілі темряві −15 на 30 с.' for p in CLAW_POWER),
               dict(hit, isDebuff='true', abnormalTime=30, abnormalLevel=1, activateRate=80, basicProperty='MEN', lvlBonusRate=2, reuseDelay=10000, power=CLAW_POWER,
                    effectPoint=-100), (HITS, ('Debuff', {}, (('darkRes', same(15, 7), 'sub'),), ())))
    blow = tuple(2 * p for p in CLAW_POWER[2:])
    yield Spec(FATAL_CLAW, 'Fatal Claw', CLAW_AT[2:], tuple(2 * v for v in CLAW_MP[2:]), 'skill0283#skill0263', 4032,
               tuple(f'Смертельний удар темрявою силою {p}: може не пройти, може бути подвійним, щит не враховує.' for p in blow),
               dict(hit, operateType='A1', blowChance=50, baseCritRate=15, ignoreShld='true', reuseDelay=15000, power=blow, effectPoint=-200), (('FatalBlow', {}, (), ()),))
    yield Spec(CANCEL_CLAW, 'Cancel', CLAW_AT[4:], (35, 37, 39), 'skill0283#skill1056', 4032, same('Знімає з цілі до одного підсилення.', 3),
               dict(operateType='A1', targetType='ONE', castRange=400, effectRange=900, isMagic=1, hitTime=1500, reuseDelay=60000, effectPoint=-200),
               (('DispelByCategory', {'slot': 'buff', 'rate': 50, 'max': 1}, (), ()),))
    yield Spec(NATURE, 'Animals', (42,), (0,), 'skill4293#skill4293', 4416, ('Шанс фіз. криту +25, швидкість +5, фіз. захист −5%, опір кровотечі −15%.',), PASSIVE,
               (buff((('critRate', (25,), 'add'), ('runSpd', (5,), 'add'), ('pDef', ('0.95',), 'mul'))), ('DefenceTrait', {'BLEED': -15}, (), ())))


def renewed():
    """Stock skills with other ranks, under their own numbers."""
    yield Spec(LIFE, 'Touch of Life', TOUCH_AT, (0,) * 3, 'skill0341#skill0341', LIFE,
               tuple(f'Ви або член групи: одразу 50% HP, ще 50 HP за секунду, отримане лікування +30%, опір ослабленням +30%, скасуванню +60%, {s} с. {BOUND}'
                     for s in TOUCH_TIME),
               dict(operateType='A2', targetType='ONE', abnormalType='TOUCH_OF_LIFE', abnormalLevel=(1, 2, 3), abnormalTime=TOUCH_TIME, castRange=40, effectRange=400,
                    element=4, elementPower=20, hitTime=1800, hpConsume=(875, 1015, 1138), reuseDelay=1200000, effectPoint=(582, 675, 758)),
               (buff((('cancelVuln', same(60, 3), 'sub'), ('debuffVuln', same(30, 3), 'sub'), ('healEffect', same('1.3', 3), 'mul'))),
                ('HealOverTime', {'ticks': 5, 'power': 50}, (), ()), ('HealPercent', {'power': 50}, (), ())))
    yield Spec(DEATH, 'Touch of Death', TOUCH_AT, (0,) * 3, 'skill0342#skill0342', DEATH,
               tuple(f'Знімає з ворога до 3 підсилень і 90% CP. Макс. CP −90%, отримане лікування −30%, опір ослабленням −30%, {s} с. Лише коли у вас менше 75% HP.'
                     for s in TOUCH_TIME),
               dict(operateType='A2', targetType='ONE', abnormalType='TOUCH_OF_DEATH', abnormalLevel=(1, 2, 3), abnormalTime=TOUCH_TIME, activateRate=40,
                    basicProperty='CON', castRange=40, effectRange=400, hitTime=1800, hpConsume=(723, 839, 940), isDebuff='true', lvlBonusRate=1,
                    nextActionAttack='true', reuseDelay=600000, trait='DEATH', effectPoint=(-1124, -1207, -1290)),
               (('Debuff', {}, (('maxCp', same('0.1', 3), 'mul'), ('debuffVuln', same(30, 3), 'add'), ('healEffect', same('0.7', 3), 'mul')), ()),
                ('DispelRandom', {'max': 3, 'skillRate': 'true'}, (), ()), ('CpDamPercent', {'power': 90}, (), ())))
    for number, name, physic, magic in ((PHYSICAL, 'Physical Mirror', MIRROR, MIRROR_WEAK), (MAGICAL, 'Magical Mirror', MIRROR_WEAK, MIRROR)):
        yield Spec(number, name, MIRROR_AT, MIRROR_MP, f'skill{number:04d}#skill{number:04d}', number,
                   tuple(f'Повертає фіз. ослаблення з шансом {p}%, магічне — {m}%. 20 хв. Потрібен щит.' for p, m in zip(physic, magic)),
                   dict(SELF, abnormalType='REFLECT_ABNORMAL', abnormalLevel=(1, 2, 3, 4, 5), abnormalTime=1200, hitTime=2000, reuseDelay=600000),
                   (buff((('reflectSkillPhysic', physic, 'add'), ('reflectSkillMagic', magic, 'add')), SHIELD),), SHIELD)
    close = dict(operateType='A2', targetType='ONE', abnormalType='STUN', abnormalVisualEffect='STUN', abnormalLevel=1, basicProperty='CON', castRange=40,
                 effectRange=400, isDebuff='true', lvlBonusRate=2, nextActionAttack='true', trait='SHOCK', effectPoint=-666)
    stun = (('TargetCancel', {'chance': 100}, (), ()), ('Stun', {}, (), ()), ('DefenceTrait', {'SHOCK': 100}, (), ()))
    yield Spec(BASH, 'Shield Bash', MIRROR_AT, (13, 15, 16, 17, 18), 'skill0352#skill0352', BASH,
               same('Оглушує ціль на 2 с, вона губить свою ціль. Відновлення 7 с. Потрібен щит.', 5),
               dict(close, abnormalTime=2, activateRate=80, hitTime=1000, reuseDelay=7000), stun, SHIELD)
    yield Spec(SLAM, 'Shield Slam', (73,), (35,), 'skill0353#skill0353', SLAM,
               ('Оглушує ціль на 9 с і забороняє їй фіз. уміння, вона губить свою ціль. Відновлення 30 с. Потрібен щит.',),
               dict(close, abnormalTime=9, activateRate=40, hitTime=2000, reuseDelay=30000), (*stun, ('PhysicalMute', {}, (), ())), SHIELD)
    pdef, shield = (25, 50, 100), (3, 6, 12)
    yield Spec(KNIGHTHOOD, 'Knighthood', (64, 72, 78), (0,) * 3, 'skill0429#skill0429', KNIGHTHOOD,
               tuple(f'У важкій броні: фіз. захист +{p}, захист щита +{s}%.' for p, s in zip(pdef, shield)), PASSIVE,
               (buff((('pDef', pdef, 'add'), ('sDef', up(shield), 'mul')), ('HEAVY',)),))


def numbers(skill, name):
    """A table of a stock skill as a tuple."""
    node = stock_skill(skill)
    found = node.find(f"table[@name='#{name}']")
    return tuple(float(v) if '.' in v else int(v) for v in found.text.split())


def fill(node, name, values):
    node.find(f"table[@name='#{name}']").text = ' '.join(map(str, values))


def add(parent, tag, content=None, **attributes):
    child = ET.SubElement(parent, tag, attributes)
    child.text = content
    return child


def before(node, anchor, tag, content):
    """A tag of the skill itself, in front of another one."""
    child = ET.Element(tag)
    child.text = str(content)
    node.insert(list(node).index(node.find(anchor)), child)


def worn(effect, op, stat, value, kind, hp=None):
    part = add(effect, op, stat=stat)
    add(part, 'value', str(value))
    if hp:
        part = add(part, 'and')
    add(part, 'using', kind=kind)
    if hp:
        add(part, 'player', hp=str(hp))


def changed():
    """Stock skills with other numbers: the enchant routes stay."""
    s = {number: stock_skill(number) for number in (
        AGGRESSION, HATRED, ATTACK, DEFENCE, ARROW, SANCTUARY, PLAGUE, HOLY_AURA, MASS_SHACKLE, ULTIMATE, GUARD, FORTRESS, LAST_FORTRESS, HEAVY, VENGEANCE,
        ANGELIC, HOLY_STRIKE, TRIBUNAL, JUDGMENT, ARREST, SHACKLE, PHANTOM, VIPER, ATTRACTIVE, PANTHER, 4053, 4054, 4055)}
    reach = [400] * 12 + [400 + round(200 * i / 37) for i in range(1, 38)]
    fill(s[AGGRESSION], 'castRange', reach)
    fill(s[AGGRESSION], 'effectRange', [v + 500 for v in reach])
    for number in (HATRED, SANCTUARY, PLAGUE, HOLY_AURA, MASS_SHACKLE):
        s[number].find('affectLimit').text = '8-13'
    # Ranks 1 and 2 belong to the elves of other professions as well.
    for number in (ATTACK, DEFENCE):
        node = s[number]
        node.set('levels', '5')
        for table, more in (('abnormalLevels', (2, 2, 3)), ('magicLevel', (52, 62, 72)), ('mpConsume', (18, 22, 25)), ('mpInitialConsume', (5, 6, 7)),
                            ('rate', up(AURA_RATE[2:])), ('effectPoints', (495, 582, 646))):
            fill(node, table, (*node.find(f"table[@name='#{table}']").text.split(), *more))
    fill(s[ARROW], 'trait_bow', (8, 12, 16, 20))
    slow = [*s[ULTIMATE].iter('effect'), *s[VENGEANCE].find('selfEffects')]
    for effect in slow:
        effect.set('name', 'Buff')
        add(effect, 'mul', '0.1', stat='runSpd')
    s[VENGEANCE].find('reuseDelay').text = '900000'
    s[VENGEANCE].find('magicLevel').text = '74'
    add(add(s[VENGEANCE].find('effects'), 'effect', name='GetAgro'), 'affectPlayers', 'true')
    guard = s[GUARD]
    fill(guard, 'pDef', (120, 160, 210, 270))
    fill(guard, 'ench1pDef', [f'{float(v) + 13.5:g}' for v in guard.findtext("table[@name='#ench1pDef']").split()])
    guard.insert(0, table := ET.Element('table', name='#mDef'))
    table.text = '90 120 160 210'
    for scope, mdef, power, pdef in (('effects', '#mDef', '1.2', '#pDef'), ('enchant1effects', '210', '1.2', '#ench1pDef'), ('enchant2effects', '210', '#ench2val', '270')):
        effect = guard.find(f'{scope}/effect')
        effect.find('power').text, effect.find("add[@stat='pDef']").text = power, pdef
        add(effect, 'add', mdef, stat='mDef')
    fill(s[FORTRESS], 'sDef', (420, 450, 480, 510, 540, 570))
    fill(s[FORTRESS], 'ench1sDef', [int(v) + 10 for v in s[FORTRESS].findtext("table[@name='#ench1sDef']").split()])
    s[FORTRESS].find('enchant2effects/effect/add').text = '570'
    last = s[LAST_FORTRESS]
    last.remove(last.find("table[@name='#final']"))
    effect = last.find('effects/effect')
    effect.remove(effect.find('add'))
    # Each line works on top of the ones above it: 5, 8, 12 and 20% in the end.
    for below, so_far, total in ((80, 100, 105), (60, 105, 108), (40, 108, 112), (20, 112, 120)):
        for stat in ('pDef', 'mDef'):
            worn(effect, 'mul', stat, f'{total / so_far:.5f}', 'HEAVY', below)
    heavy = s[HEAVY]
    heavy.insert(0, table := ET.Element('table', name='#critDamage'))
    table.text = ' '.join(down(PHYSICAL_CRIT))
    worn(heavy.find('effects/effect'), 'mul', 'defCritDamage', '#critDamage', 'HEAVY')
    icon = s[ANGELIC]
    icon.find('reuseDelay').text = '300000'
    before(icon, 'reuseDelay', 'staticReuse', 'true')
    effect = icon.find('effects/effect')
    for line in effect.findall("add[@stat='accCombat']") + effect.findall("mul[@stat='pAtkSpd']"):
        effect.remove(line)
    worn(effect, 'add', 'accCombat', 6, 'SWORD,BLUNT')
    worn(effect, 'mul', 'pAtkSpd', '#pAtkSpd', 'SWORD,BLUNT')
    effect.find("add[@stat='critRate']/using").set('kind', 'SWORD')
    effect.find("mul[@stat='critDmg']/using").set('kind', 'BLUNT')
    add(effect, 'sub', '40', stat='debuffVuln')
    holy = s[HOLY_STRIKE]
    for table in ('power', 'ench1Power'):  # 47-87 become 65-120.
        fill(holy, table, [round(v * 1.38) for v in numbers(HOLY_STRIKE, table)])
    holy.find('hitTime').text = '1500'
    before(holy, 'power', 'overHit', 'true')
    for number in (TRIBUNAL, JUDGMENT):
        before(s[number], 'basicProperty', 'baseCritRate', 15)
    for number in (ARREST, SHACKLE, MASS_SHACKLE):
        add(s[number].find('effects'), 'effect', name='GetAgro')
    for number in (PHANTOM, VIPER, ATTRACTIVE):
        effect = s[number].find('effects/effect')
        effect.find('cubicDuration').text, effect.find('cubicMaxCount').text = str(HOUR), str(HOUR // 8)
    viper = s[VIPER].find('effects/effect')
    # Poison as often as before, once in 100 seconds, and Gloom twice as often as Poison.
    viper.find('cubicDelay').text, viper.find('cubicSkillChance').text = '8', '24'
    s[VIPER].insert(0, table := ET.Element('table', name='#cubicLvl'))
    table.text = '11 12 13 14 15 16'
    add(viper, 'cubicLvl', '#cubicLvl')
    for number in (4053, 4054, 4055):
        s[number].find('abnormalTime').text = '30'
    call = s[PANTHER]
    call.remove(call.find("table[@name='#ench1expPenalty']"))
    for multiplier in call.iter('expMultiplier'):
        multiplier.text = '1'
    return s


def extras(changes):
    own = ET.Element('list')
    skill_xml(own, challenge())
    call = add(add(own[0], 'selfEffects'), 'effect', name='CallSkill')
    add(call, 'skillId', str(CHALLENGE_ON))
    add(call, 'skillLevel', '1')
    return [own[0], *changes.values()]


def seen(node, texts, name=None):
    """What the client shows for a stock skill with other numbers."""
    ranks = int(node.get('levels'))

    def tag(key, default):
        content = node.findtext(key) or str(default)
        row = node.findtext(f"table[@name='{content}']").split() if content[0] == '#' else [content] * ranks
        return [int(v) for v in row]

    reach = tag('castRange', -1)[-1] if node.find('castRange') is not None else tag('affectRange', -1)[-1]
    icon = f'skill{int(node.get("id")):04d}'
    return Spec(int(node.get('id')), name or node.get('name'), tuple(tag('magicLevel', 1)),
                tuple(a + b for a, b in zip(tag('mpConsume', 0), tag('mpInitialConsume', 0))), f'{icon}#{icon}', int(node.get('id')), tuple(texts),
                {'castRange': reach, 'hitTime': tag('hitTime', 0)[0], **({'isDebuff': 'true'} if node.find('isDebuff') is not None else {})})


def shown(s):
    yield challenge()
    yield seen(s[ATTACK], [f'Фіз. атака +{v}%, на себе, 20 хв.' for v in AURA_RATE])
    yield seen(s[DEFENCE], [f'Фіз. захист +{v}%, на себе, 20 хв.' for v in AURA_RATE])
    yield seen(s[ARROW], [f'Захист від луків +{v}%, 20 хв.' for v in (8, 12, 16, 20)])
    yield seen(s[ULTIMATE], [f'Фіз. захист +{p}, маг. захист +{m}, опір скасуванню +80%, швидкість −90%, 30 с.' for p, m in ((1800, 1350), (3600, 2700))])
    yield seen(s[VENGEANCE], ['Монстри й гравці навколо нападають на вас. Фіз. захист +5400, маг. захист +4050, опір скасуванню +80%, швидкість −90%, 30 с. '
                             'Відновлення 15 хв. Потрібен щит.'])
    yield seen(s[GUARD], [f'Фіз. захист +{p}, маг. захист +{m}, шанс блоку щитом +50%, поки ввімкнено.' for p, m in ((120, 90), (160, 120), (210, 160), (270, 210))])
    yield seen(s[FORTRESS], [f'Захист щита +{v}, поки ввімкнено.' for v in (420, 450, 480, 510, 540, 570)])
    yield seen(s[LAST_FORTRESS], same('У важкій броні фіз. і маг. захист +5/8/12/20%, коли HP менше 80/60/40/20%.', 11))
    yield seen(s[HEAVY], [f'У важкій броні: фіз. захист +{d}, шкода від фіз. критів −{p}%, від магічних −{m}%.'
                          for d, p, m in zip(numbers(HEAVY, 'pDef'), PHYSICAL_CRIT, MAGIC_CRIT)])
    yield seen(s[ANGELIC], [f'Лише коли HP менше 30%. Фіз. і маг. захист +50%, швидкість +{r}, опір ослабленням +40%, отримане лікування −80%. Меч і дробильна: '
                            f'швидкість атаки +{a}%, точність +6. Меч: крит +{c}. Дробильна: сила криту +{c}%. 60 с. Відновлення 5 хв.'
                            for r, a, c in ((10, 10, 33), (20, 20, 66), (30, 30, 100))])
    yield seen(s[HOLY_STRIKE], [f'Удар святістю силою {v.strip()} по нежиті.' for v in s[HOLY_STRIKE].findtext("table[@name='#power']").split()], 'Divine Strike')
    yield seen(s[TRIBUNAL], [f'Святий удар силою {v}, монстр нападає на вас. Може на 30 с знизити шанс криту цілі. Базовий шанс криту 15%.' for v in numbers(TRIBUNAL, 'power')])
    yield seen(s[JUDGMENT], [f'Темний удар силою {v}, монстр нападає на вас. Може на 30 с знизити силу криту цілі. Базовий шанс криту 15%.' for v in numbers(JUDGMENT, 'power')])
    root = 'Знерухомлює {} на 15 с, монстри нападають на вас.'
    yield seen(s[ARREST], same(root.format('ціль поруч'), 10))
    yield seen(s[SHACKLE], same(root.format('ціль здалеку'), 10))
    yield seen(s[MASS_SHACKLE], same(root.format('8–20 ворогів навколо'), 5))
    yield seen(s[PHANTOM], same('Кубик на 60 хв: знижує цілі фіз. атаку, фіз. захист або швидкість атаки на 30 с.', 8))
    yield seen(s[VIPER], same('Кубик на 60 хв: труїть ціль і знижує їй маг. захист.', 6))
    yield seen(s[ATTRACTIVE], same('Кубик на 60 хв: заважає цілі й провокує її.', 4))
    yield seen(s[PANTHER], [f'Темна пантера, рівень {n}. Не забирає досвід. {kit}' for n, kit in zip((42, 51, 60, 64, 68, 72, 76), (
        *same('Вміє Dark Claw.', 2), *same('Вміє Dark Claw і Fatal Claw.', 2), *same('Вміє Dark Claw, Fatal Claw і Cancel.', 3)))])


def rows(number, name, levels, first=1):
    return [(at, number, rank, name) for rank, at in enumerate(levels, first)]


def moved(path, number, name, start):
    """The rows of a stock tree, the first rank from another level."""
    found = [(int(n.get('getLevel')), number, int(n.get('skillLevel')), name) for n in ET.parse(STOCK / path).getroot().iter('skill') if n.get('skillId') == str(number)]
    return [(start if rank == 1 else at, *rest, rank, title) for at, *rest, rank, title in found]


def learn():
    every = [*rows(MASTERY, 'Skill Mastery', (65,)), *rows(DEFLECT_MAGIC, 'Deflect Magic', (69,)), *rows(WISDOM, 'Wisdom', RESIST_AT), *rows(HEALTH, 'Health', RESIST_AT),
             *rows(STRIKE, 'Shield Strike', STEPS), *rows(AURA, 'Combat Aura', AURA_AT), *rows(SACRIFICE, 'Royal Sacrifice', (49,)),
             *rows(FAITH, 'Shield of Faith', FAITH_AT), *rows(DEFLECT, 'Shield Deflect Magic', (60,)), *rows(IRON, 'Iron Shield', (65,)),
             *rows(CHALLENGE, 'Challenge for Fate', (72,)), *rows(ANTI_MAGIC, 'Anti-Magic Armor', (75,)), *rows(READY, 'Ready to Fight', (FIRST,)),
             *rows(PATIENCE, 'Patience', (FIRST,)), *rows(LAST_FORTRESS, 'Final Fortress', (FIRST,)), *rows(KNIGHTHOOD, 'Knighthood', (64, 72)),
             *rows(FORTITUDE, 'Fortitude', (70,)), *rows(VENGEANCE, 'Vengeance', (74,))]
    light, dark = rows(LIFE, 'Touch of Life', TOUCH_AT), [*rows(DEATH, 'Touch of Death', TOUCH_AT), *rows(DARK_ARMOR, 'Dark Armor', (FIRST, 46)), *rows(DARK_BLADE, 'Dark Blade', (43,))]
    humans = [*rows(PHYSICAL, 'Physical Mirror', MIRROR_AT), *rows(SLAM, 'Shield Slam', (73,))]
    elves = [*rows(MAGICAL, 'Magical Mirror', MIRROR_AT), *rows(BASH, 'Shield Bash', MIRROR_AT), *rows(WHIRLWIND, 'Shield Whirlwind', (52, 60, 68, 74)),
             *rows(SMART, 'Summon Smart Cubic', (73,)), *((at, number, rank, name) for number, name in ((ATTACK, 'Attack Aura'), (DEFENCE, 'Defense Aura'))
                                                         for rank, at in AURA_TIERS)]
    strike = moved('2ndClass/Paladin.xml', HOLY_STRIKE, 'Holy Strike', 42)
    own = {PALADIN: [*light, *humans, *strike, *rows(PHOENIX, 'Soul of the Phoenix', (72,))],
           AVENGER: [*dark, *humans, *rows(AEGIS, 'Aegis Stance', (46,))],
           TEMPLE: [*light, *elves, *strike, *rows(BANE, "Eva's Bane", LATE), *rows(HOLY_BLADE, 'Holy Blade', (43,)), *rows(BANISH, 'Banish Undead', LATE),
                    *moved('2ndClass/TempleKnight.xml', ARREST, 'Arrest', 52)],
           SHILLIEN: [*dark, *elves, *rows(FURY, "Shillien's Fury", FURY_AT[1:], 2), *rows(ARCANE, "Shillien's Arcane", ARCANE_AT[1:], 2),
                      *moved('2ndClass/ShillienKnight.xml', ARREST, 'Arrest', 52)]}
    trees = {job: [*every, *rows(ENDURANCE[i], 'Incredible Endurance', ENDURE_AT), *own[job]] for i, job in enumerate(SECOND)}
    trees[PALUS] = [*rows(FURY, "Shillien's Fury", FURY_AT[:1]), *rows(ARCANE, "Shillien's Arcane", ARCANE_AT[:1])]
    trees.update({job: rows(KNIGHTHOOD, 'Knighthood', (78,), 3) for job in THIRD})
    # Lu4 gives these to more professions than the knights.
    common = [*rows(WISDOM, 'Wisdom', RESIST_AT), *rows(HEALTH, 'Health', RESIST_AT)]
    trees.update({job: common for job in COMMON})
    trees.update({job: [*common, *rows(MASTERY, 'Skill Mastery', (65,)), *rows(DEFLECT_MAGIC, 'Deflect Magic', (69,))] for job in BARDS})
    return trees


def panthers():
    root = ET.Element('list')
    for npc in (*stock('npcs/14700-14799.xml', 'npc', (14799,)), *stock('npcs/14800-14899.xml', 'npc', range(14800, 14836))):
        assert npc.get('name') == 'Dark Panther', npc.get('id')
        rank = min(7, int(npc.get('id')) - 14798)
        # The names under which the core looks for the skill behind a button.
        for name, number, level in (('PhysicalSpecial1', DARK_CLAW, rank), ('PhysicalSpecial2', FATAL_CLAW, rank - 2), ('PhysicalSpecial3', CANCEL_CLAW, rank - 4)):
            if level > 0:
                ET.SubElement(npc.find('parameters'), 'skill', name=name, id=str(number), level=str(level))
                ET.SubElement(npc.find('skillList'), 'skill', id=str(number), level=str(level))
        ET.SubElement(npc.find('skillList'), 'skill', id=str(NATURE), level='1')
        root.append(npc)
    return root


def cubics():
    root = ET.Element('list')
    common = dict(duration=str(HOUR), delay='8', maxCount=str(HOUR // 8), useUp='0')
    # The client has no picture of this cubic: it looks like the Spark Cubic, which knights do not have.
    smart = add(ET.SubElement(root, 'cubic', id='8', level='11', slot='8', power='1822', selectionMode='RANDOM', targetType='MASTER', **common), 'skills')
    add(smart, 'skill', id=str(RELIEF), level='1')
    add(add(add(smart, 'skill', id='4051', level='8'), 'conditions'), 'hp', type='LESSER', percent='95')
    for rank, power in enumerate(numbers(VIPER, 'cubicPower'), 1):
        viper = add(ET.SubElement(root, 'cubic', id='4', level=str(rank + 10), slot='4', power=str(power), selectionMode='WEIGHTED', targetType='TARGET', **common), 'skills')
        add(viper, 'skill', id='4052', level=str(rank), triggerRate='33')
        add(viper, 'skill', id=str(GLOOM), level=str(rank), triggerRate='67')
    return root


if __name__ == '__main__':
    changes = changed()
    fourth = (FORTITUDE, VENGEANCE, KNIGHTHOOD, 328, 329)
    main('knights', 'AiKnights', (*skills(), *renewed()), learn(),
         ids=dict(MASTERY=MASTERY, DEFLECT_MAGIC=DEFLECT_MAGIC, WISDOM=WISDOM, HEALTH=HEALTH, STRIKE=STRIKE, AURA=AURA, SACRIFICE=SACRIFICE, FAITH=FAITH, DEFLECT=DEFLECT,
                  IRON=IRON, IRON_ON=IRON_ON, CHALLENGE=CHALLENGE, CHALLENGE_ON=CHALLENGE_ON, ANTI_MAGIC=ANTI_MAGIC, ENDURANCE=ENDURANCE[0], ENDURING=ENDURING[0],
                  READY=READY, READY_ON=READY_ON, PATIENCE=PATIENCE, PATIENCE_ON=PATIENCE_ON, WHIRLWIND=WHIRLWIND, SMART=SMART, BANE=BANE, DARK_ARMOR=DARK_ARMOR,
                  DARK_BLADE=DARK_BLADE, FURY=FURY, ARCANE=ARCANE, RELIEF=RELIEF, GLOOM=GLOOM, DARK_CLAW=DARK_CLAW, FATAL_CLAW=FATAL_CLAW, CANCEL_CLAW=CANCEL_CLAW,
                  NATURE=NATURE, LIFE=LIFE, HEAVY=HEAVY, ANGELIC=ANGELIC, AGGRESSION=AGGRESSION, VENGEANCE=VENGEANCE),
         hidden=(IRON_ON, CHALLENGE_ON, *ENDURING, READY_ON, PATIENCE_ON, RELIEF, GLOOM, DARK_CLAW, FATAL_CLAW, CANCEL_CLAW, NATURE),
         extra=extras(changes), shown=tuple(shown(changes)),
         constants='\t/** By rank of Heavy Armor Mastery, percent. */\n\tstatic final int[] MAGIC_CRIT = { ' + ', '.join(map(str, MAGIC_CRIT)) + ' };\n'
                   f'\t/** Learning the first one takes the second one away. */\n\tstatic final int[][] INSTEAD = {{ {{ STRIKE, {POWER_STRIKE} }}, {{ WISDOM, 328 }}, {{ HEALTH, 329 }} }};',
         replaced={'2ndClass/Paladin.xml': (LAST_FORTRESS, HOLY_STRIKE), '2ndClass/DarkAvenger.xml': (LAST_FORTRESS,),
                   '2ndClass/TempleKnight.xml': (LAST_FORTRESS, ARREST), '2ndClass/ShillienKnight.xml': (LAST_FORTRESS, ARREST),
                   '3rdClass/PhoenixKnight.xml': (*fourth, SLAM, LIFE, PHYSICAL, PHOENIX), '3rdClass/HellKnight.xml': (*fourth, SLAM, DEATH, PHYSICAL),
                   "3rdClass/Eva'sTemplar.xml": (*fourth, BASH, LIFE, MAGICAL), '3rdClass/ShillienTemplar.xml': (*fourth, BASH, DEATH, MAGICAL)})
    # Two kinds of files main does not know.
    for path, node, schema in ((OUT / 'npcs/custom/Panthers.xml', panthers(), 'npcs'), (OUT / 'cubics/knights.xml', cubics(), 'cubics')):
        content = xml(node, schema).replace('combined_buffs.py', 'knights.py')
        if schema == 'cubics':
            content = content.replace('../../../xsd', '../../xsd')
        if '--check' not in sys.argv:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content, encoding='utf-8')
        elif not path.exists() or path.read_text(encoding='utf-8') != content:
            raise SystemExit(f'Out of date: {path}')
        print(path.name, len(content.splitlines()), 'lines')

#!/usr/bin/env python3
"""The Prophet (17) and the Hierophant (98) of Lu4, without the 7 combined buffs (combined_buffs.py). See tools/prophet/README.md."""
import re
from xml.etree import ElementTree as ET

import family
from smith import ALL_TYPES, dealt, up
from spoiler import CRUSHING_MP, CRUSHING_POWER, STEPS, Spec, buff, skill_xml

PROPHET, CLERIC, SHILLIEN_ELDER, FIRST, ORE, MASS = 17, 15, 43, 40, 3031, 20000
NAMES = ('LIGHT SEAL CRUSH CONFESS SWEEP PULSE VERDICT BURDEN EXCOM ANATHEMA WARD REBUKE BRAND BINDING STEAL COUNTER RESIST EARTH '
         'BRANDED BOUND SLOWED CRACKED CHECKED EXPOSED STOLEN COUNTERED').split()
(LIGHT, SEAL, CRUSH, CONFESS, SWEEP, PULSE, VERDICT, BURDEN, EXCOM, ANATHEMA, WARD, REBUKE, BRAND, BINDING, STEAL, COUNTER, RESIST, EARTH,
 BRANDED, BOUND, SLOWED, CRACKED, CHECKED, EXPOSED, STOLEN, COUNTERED) = range(11290, 11290 + len(NAMES))
HIDDEN = (BRANDED, BOUND, SLOWED, CRACKED, CHECKED, EXPOSED, STOLEN, COUNTERED)
ACUMEN, BERSERKER, HEAVY, ROOT = 1085, 1062, 259, 1201
ELEMENTS, FIRE, WIND, IMMUNITY, TURNING = 1352, 1356, 1357, 1411, 1412

# Might of Heaven, whose place Light of Revelation takes: levels, power and price; Lu4 names the same 39-87.
LIGHT_AT = (FIRST, *range(40, 75, 2))
LIGHT_POWER = (39, 42, 44, 47, 49, 52, 55, 57, 60, 63, 66, 68, 71, 74, 77, 79, 82, 84, 87)
LIGHT_MP = (34, 35, 38, 39, 42, 44, 45, 48, 49, 52, 54, 55, 58, 60, 62, 64, 65, 67, 69)
# Hydro Blast from 48 to 74: Lu4 publishes no power of Final Verdict.
HYDRO_AT, HYDRO = (48, 50, 52, 54, 56, 58, 60, 62, 64, 66, 68, 70, 72, 74), (65, 68, 72, 75, 78, 82, 85, 89, 92, 96, 99, 102, 105, 108)
CONFESS_AT, SWEEP_AT, PULSE_AT = (*STEPS[3:], 75), STEPS[4:], (*STEPS[7:], 75)
BURDEN_AT, ANATHEMA_AT, COUNTER_AT, RESIST_AT, STEAL_AT = (50, 54, 58, 62, 66, 70, 74), (56, 64, 72), (58, 66, 74), (58, 62, 66, 70), (FIRST, 50, 60, 70)
PROPHECY_AT, IMMUNITY_AT = (70, 75), (60, 68, 75)
ACUMEN_AT, BERSERKER_AT = (20, 25, 30, 35, 40, 45, 50), (30, 35, 40, 46, 52)
STOLEN_MP, COUNTER_MP = (50, 60, 70, 80), (36, 48, 60)
CRIT_DEF, CRIT_DMG, COUNTER_S = (5, 10, 15), (15, 25, 35), 15
EARTH_RES, OTHER_RES = (8, 12, 16, 20), (2, 3, 4, 5)
HANDS = ('BLUNT,SWORD,DUAL',)
MELEE = (ALL_TYPES + ',DAGGER,FIST,DUALDAGGER',)
WEAPON = 'Потрібні меч, дробильна зброя або дуали.'
PARTY = 'Лише для своєї групи, зникає, коли виходить хтось із двох.'


def along(at, steps, values):
    """The value of a table at a level between or just above its own."""
    pairs = list(zip(steps, values))
    for (low, a), (high, b) in zip(pairs, pairs[1:]):
        if at <= high or high == steps[-1]:
            return a + (b - a) * (at - low) / (high - low)


def spread(levels, low, high):
    """From the first to the last number of Lu4, in between as the power of Whirlwind grows."""
    curve = [along(at, STEPS, CRUSHING_POWER) for at in levels]
    return tuple(round(low + (high - low) * (v - curve[0]) / (curve[-1] - curve[0])) for v in curve)


def price(levels, steps=LIGHT_AT[1:], values=LIGHT_MP[1:]):
    return tuple(round(along(at, steps, values)) for at in levels)


def even(first, last, count, digits=4):
    return tuple(f'{round(first + (last - first) * i / (count - 1), digits):g}' for i in range(count))


def points(levels):
    return tuple(-8 * at for at in levels)


def prophecy(special):
    """The common half of the prophecies of Lu4; special - what only this one gives."""
    half = {'physicalSkillPower': (3, 5), 'pAtk': (3, 5), 'pDef': (6, 10), 'pAtkSpd': (5, 8), 'mAtk': (6, 10), 'mDef': (6, 10), 'mAtkSpd': (5, 8)}
    return buff((*special, *((stat, up(v), 'mul') for stat, v in half.items()), ('debuffVuln', (8, 10), 'sub'), ('runSpd', ('0.9', '0.9'), 'mul')))


COMMON = ('сила фіз. умінь і фіз. атака +{0}%, фіз. захист, маг. атака й маг. захист +{1}%, швидкість атаки й магії +{2}%, опір ослабленням +{3}%, '
          'швидкість руху −10%')


def common(i):
    return COMMON.format((3, 5)[i], (6, 10)[i], (5, 8)[i], (8, 10)[i])


def prophecies():
    """Fire and Earth of the Prophet and Wind of the Shillien Elder: number, name, own stats, own words."""
    crit, magic = ('critDmg', up((6, 10)), 'mul'), ('mCritRate', (1, 1.5), 'add')
    return (
        (FIRE, 'Fire', (('maxMp', up((12, 20)), 'mul'), ('regHp', up((12, 20)), 'mul'), crit, magic),
         'макс. MP і відновлення HP +{a}%, сила фіз. криту +{b}%, шанс маг. криту +{c}', (12, 20), (6, 10), (1, 1.5)),
        (EARTH, 'Earth', (('maxHp', up((10, 15)), 'mul'), ('accCombat', (2, 3), 'add'), crit, magic),
         'макс. HP +{a}%, точність +{d}, сила фіз. криту +{b}%, шанс маг. криту +{c}', (10, 15), (6, 10), (1, 1.5)),
        (WIND, 'Wind', (('maxHp', up((10, 15)), 'mul'), ('critRate', up((10, 15)), 'mul'), ('mCritPower', up((6, 10)), 'mul'), ('absorbDam', (2, 3), 'add')),
         'макс. HP і шанс фіз. криту +{a}%, сила маг. криту +{b}%, вампіризм +{d}%', (10, 15), (6, 10), (0, 0)))


def revelation(number, name, stats, words, a, b, c, group=False):
    text = tuple(f'{"Уся група: " if group else ""}{words.format(a=a[i], b=b[i], c=c[i], d=(2, 3)[i])}, {common(i)}. 20 хв, бере {(5, 10)[i] * (5 if group else 1)} '
                 'Spirit Ore. Замінює інше пророцтво.' for i in range(2))
    text = tuple(t[0].upper() + t[1:] for t in text)
    where = dict(targetType='PARTY', affectRange=1000) if group else dict(targetType='PARTY_MEMBER', castRange=400, effectRange=900)
    return Spec(MASS + number if group else number, f'{"Revelation" if group else "Prophecy"} of {name}', PROPHECY_AT, (216, 216) if group else (72, 72),
                f'skill{number if number != EARTH else FIRE}#skill{number if number != EARTH else 1223}', number if number != EARTH else FIRE, text,
                dict(operateType='A2', **where, abnormalType='MULTI_BUFF', abnormalLevel=1, abnormalTime=1200, hitTime=4000, isMagic=1,
                     itemConsumeCount=(25, 50) if group else (5, 10), itemConsumeId=ORE, reuseDelay=300000, effectPoint=669),
                (prophecy(stats),))


def counter(group=False):
    many = 3 if group else 1
    where = dict(targetType='PARTY', affectRange=1000) if group else dict(targetType='PARTY_MEMBER', castRange=400, effectRange=900)
    return Spec(MASS + COUNTER if group else COUNTER, 'Mass Counter Critical' if group else 'Counter Critical', COUNTER_AT, tuple(v * many for v in COUNTER_MP),
                'skill1242#skill1354', 1242,
                tuple(f'Захист від фіз. криту +{CRIT_DEF[i]}%. Отримана шкода з шансом 50% додає {CRIT_DMG[i]}% сили криту в ближньому бою на {COUNTER_S} с. '
                      f'20 хв. {PARTY}' for i in range(3)),
                dict(operateType='A2', **where, abnormalType='COUNTER_CRITICAL', abnormalLevel=(1, 2, 3), abnormalTime=1200, hitTime=4000, isMagic=1,
                     reuseDelay=6000, effectPoint=418),
                (buff((('defCritDamage', tuple(f'{(100 - v) / 100:g}' for v in CRIT_DEF), 'mul'),)),
                 ('TriggerSkillByDamageReceived', {'chance': 49, 'skillId': COUNTERED, 'skillLevel': (1, 2, 3), 'targetType': 'SELF'}, (), ())))


def skills():
    magic = dict(isMagic=1, element=4, elementPower=20)
    yield Spec(LIGHT, 'Light of Revelation', LIGHT_AT, LIGHT_MP, 'skill1028#skill1028', 1028,
               tuple(f'Магічний удар світлом силою {p}. Накладає Sacred Brand на ціль із Seal of Judgment.' for p in LIGHT_POWER),
               dict(magic, operateType='A1', targetType='ONE', castRange=700, effectRange=1200, hitTime=2500, reuseDelay=1000, power=LIGHT_POWER,
                    pvePower=LIGHT_POWER, pvpPower=tuple(round(25 + (p - 39) * 30 / 48) for p in LIGHT_POWER), effectPoint=points(LIGHT_AT)),
               (('MagicalDamage', {}, (), ()),))
    curse = dict(operateType='A2', targetType='ONE', isDebuff='true', isMagic=1, abnormalLevel=1)
    yield Spec(SEAL, 'Seal of Judgment', (FIRST,), (28,), 'skill0401#skill1043', 1164,
               ('Мітить ціль на 20 с, спрацьовує завжди. Опір світлу −10. Інші вміння Prophet по такій цілі сильніші. На ціль під Dryad Root ще й '
                'Binding Judgment.',),
               dict(curse, castRange=700, effectRange=1200, abnormalTime=20, hitTime=1500, reuseDelay=5000, effectPoint=-320),
               (('Debuff', {}, (('holyRes', (10,), 'sub'),), ()),))
    strike = dict(operateType='A1', isMagic=0, hitTime=1080, coolTime=720)
    sure = dict(strike, ignoreShld='true', overHit='true', baseCritRate=15)
    power, less = spread(STEPS, 738, 3653), spread(STEPS, 531, 2630)
    yield Spec(CRUSH, 'Crushing Judgment', STEPS, price(STEPS), 'skill0049#skill0401', 49,
               tuple(f'Удар силою {p}, по гравцях {q}. Накладає Sacred Brand на ціль із Seal of Judgment. Ігнорує щит, базовий шанс криту 15%. {WEAPON}'
                     for p, q in zip(power, less)),
               dict(sure, targetType='ONE', castRange=40, effectRange=400, reuseDelay=5000, nextActionAttack='true', power=power, pvePower=power, pvpPower=less,
                    effectPoint=points(STEPS)), (('PhysicalDamage', {}, (), ()),), HANDS)
    power, less = spread(CONFESS_AT, 1380, 3872), spread(CONFESS_AT, 993, 2788)
    yield Spec(CONFESS, "Confessor's Strike", CONFESS_AT, price(CONFESS_AT), 'skill0049#skill1268', 49,
               tuple(f'Удар силою {p}, по гравцях {q}. Ігнорує 12% фіз. захисту й щит, повертає в HP 20% шкоди, а по цілі з Seal of Judgment 35%. '
                     f'Базовий шанс криту 15%. {WEAPON}' for p, q in zip(power, less)),
               dict(sure, targetType='ONE', castRange=40, effectRange=400, reuseDelay=10000, nextActionAttack='true', power=power, pvePower=power, pvpPower=less,
                    effectPoint=points(CONFESS_AT)), (('PhysicalDamage', {}, (), ()),), HANDS)
    power, less = spread(SWEEP_AT, 1407, 3562), spread(SWEEP_AT, 1082, 2740)
    # The width is cut by AiProphet.wave: the stock target knows only a half circle.
    yield Spec(SWEEP, 'Sacred Sweep', SWEEP_AT, price(SWEEP_AT, STEPS, CRUSHING_MP), 'skill0049#skill0320', 320,
               tuple(f'Хвиля вперед на 400, завширшки 150, силою {p}, по гравцях {q}, 6–18 цілей. З монстра під Seal of Judgment мітка переходить на 3 сусідніх, '
                     f'у гравця фіз. захист −10% на 5 с. Ігнорує щит, базовий шанс криту 15%. Фіксоване відновлення 8 с. {WEAPON}' for p, q in zip(power, less)),
               dict(sure, targetType='FRONT_AURA', affectRange=400, affectLimit='6-13', reuseDelay=8000, power=power, pvePower=power, pvpPower=less, effectPoint=points(SWEEP_AT)),
               (('PhysicalDamage', {}, (), ()),), HANDS)
    power = spread(PULSE_AT, 2694, 4000)
    yield Spec(PULSE, 'Sanctuary Pulse', PULSE_AT, price(PULSE_AT, STEPS, CRUSHING_MP), 'skill0036#skill0401', 36,
               tuple(f'Удар силою {p} по 6–18 ворогах у радіусі 200. Швидкість атаки й магії ворогів із Seal of Judgment −8% на 5 с. Фіксоване відновлення 15 с.'
                     for p in power),
               # getAffectLimit draws [0, additional), so 6-13 produces 6..18 inclusive.
               dict(strike, targetType='AURA', affectRange=200, affectLimit='6-13', reuseDelay=15000, power=power, effectPoint=points(PULSE_AT)),
               (('PhysicalDamage', {}, (), ()),))
    power = tuple(round(along(at, HYDRO_AT, HYDRO)) for at in CONFESS_AT)
    yield Spec(VERDICT, 'Final Verdict', CONFESS_AT, price(CONFESS_AT), 'skill1400#skill0401', 1400,
               tuple(f'Магічний удар світлом силою {p}. Ціль, у якої понад 30% HP, отримує на 30% менше. З Seal of Judgment по цілі, у якої менше 30% HP, '
                     'шкода +15%.' for p in power),
               dict(magic, operateType='A1', targetType='ONE', castRange=400, effectRange=900, hitTime=2500, reuseDelay=12000, overHit='true', power=power,
                    effectPoint=points(CONFESS_AT)), (('MagicalDamage', {}, (), ()),))
    yield Spec(REBUKE, "Guardian's Rebuke", (64,), (45,), 'skill1353#skill0401', 1353,
               ('Захищає союзника 5 с: перший, хто вдарить його в ближньому бою, отримує Seal of Judgment і швидкість атаки −23% на 5 с. Якщо Seal на ньому вже був, '
                f'то ще й отримує на 12% більше шкоди. Не на себе. {PARTY} Фіксоване відновлення 30 с.',),
               dict(operateType='A2', targetType='PARTY_OTHER', castRange=400, effectRange=900, abnormalTime=5, hitTime=1000, isMagic=1, reuseDelay=30000,
                    effectPoint=100), (buff(()),))
    yield Spec(WARD, 'Testament Ward', (45,), (40,), 'skill1354#skill0401', 1354,
               (f'30 с ворожі скасування не знімають із союзника бафів, які наклали ви. Не на себе. {PARTY} Фіксоване відновлення 150 с.',),
               dict(operateType='A2', targetType='PARTY_OTHER', castRange=400, effectRange=900, abnormalTime=30, hitTime=1500, isMagic=1, reuseDelay=150000,
                    effectPoint=100), (buff(()),))
    passive = dict(operateType='P', targetType='SELF')
    burn = spread(STEPS, 35, 78)
    yield Spec(BRAND, 'Sacred Brand', STEPS, (0,) * 15, 'skill1043#skill0049', 205,
               tuple(f'Light of Revelation і Crushing Judgment по цілі з Seal of Judgment палять її світлом: {v} HP за секунду, 5 с. Кожен новий удар поновлює '
                     'час, шкода не складається.' for v in burn), passive, (buff(()),))
    yield Spec(BINDING, 'Binding Judgment', (FIRST,), (0,), 'skill1201#skill0401', 205,
               ('Seal of Judgment по цілі під Dryad Root знижує її опір вашим мечу, дробильній зброї й дуалам на 24%, доки тримається Dryad Root.',),
               passive, (buff(()),))
    steal = {'minDamage': 30, 'chance': 11, 'skillId': STOLEN, 'skillLevel': (1, 2, 3, 4), 'targetType': 'SELF'}
    yield Spec(STEAL, 'Steal Mana', STEAL_AT, (0,) * 4, 'skill1398#skill1157', 205,
               tuple(f'Звичайний удар із шансом 12%, а Crushing Judgment, Confessor’s Strike, Sanctuary Pulse і Sacred Sweep із шансом 20% повертають {v} MP. '
                     'Не частіше ніж раз на 3 с, потрібна шкода від 30.' for v in STOLEN_MP), passive, dealt(steal))
    yield counter()
    others = tuple((f'{name}Res', OTHER_RES, 'sub') for name in ('fire', 'water', 'wind'))
    yield Spec(RESIST, 'Resist Earth', RESIST_AT, (30, 33, 36, 39), 'skill1189#skill1223', 1189,
               tuple(f'Опір землі +{EARTH_RES[i]}, вогню, воді й вітру −{OTHER_RES[i]}. 20 хв. Замінює Resist Wind.' for i in range(4)),
               dict(operateType='A2', targetType='ONE', castRange=400, effectRange=900, abnormalType='ARMOR_WIND', abnormalLevel=(1, 2, 3, 4), abnormalTime=1200,
                    hitTime=4000, isMagic=1, reuseDelay=6000, effectPoint=418), (buff((('earthRes', EARTH_RES, 'add'), *others)),))
    fire, earth, _ = prophecies()
    yield revelation(*fire)
    yield revelation(*earth)
    # Stock skills without enchant routes: made anew under their own numbers.
    yield Spec(ELEMENTS, 'Elemental Protection', (72,), (70,), 'skill1352#skill1352', ELEMENTS,
               (f'Опір вогню, воді, вітру й землі +15. 20 хв. {PARTY}',),
               dict(operateType='A2', targetType='ONE', castRange=400, effectRange=900, abnormalType='MD_UP_ATTR', abnormalLevel=3, abnormalTime=1200, hitTime=4000,
                    isMagic=1, reuseDelay=10000, effectPoint=662), (buff(tuple((f'{n}Res', (15,), 'add') for n in ('fire', 'water', 'wind', 'earth'))),))
    yield Spec(IMMUNITY, 'Mystic Immunity', IMMUNITY_AT, (59, 66, 73), 'skill1411#skill1411', IMMUNITY,
               tuple(f'{s} с на ціль не діють нові бафи й ослаблення. {PARTY}' for s in (10, 15, 20)),
               dict(operateType='A2', targetType='PARTY_MEMBER', castRange=400, effectRange=600, abnormalType='ABNORMAL_INVINCIBILITY', abnormalLevel=2,
                    abnormalTime=(10, 15, 20), hitTime=4000, isMagic=1, reuseDelay=150000, effectPoint=243), (buff((('debuffImmunity', (1,) * 3, 'set'),)),))
    yield Spec(TURNING, 'Spell Turning', (69,), (27,), 'skill1412#skill1412', TURNING, ('Перериває будь-яке закляття ворога.',),
               dict(operateType='A1', targetType='ONE', castRange=400, effectRange=800, hitTime=500, isMagic=1, reuseDelay=15000, effectPoint=-1),
               (('SkillTurning', {'chance': 200}, (), ()),))  # The level and the INT of the target are taken off: 100 would fail.
    # What the others set off.
    mark = dict(curse, castRange=900, effectRange=1400, isMagic=0, effectPoint=-1)
    yield Spec(BRANDED, 'Sacred Brand', STEPS, (0,) * 15, 'skill1043#skill0049', 1164, tuple(f'Світло палить: −{v} HP за секунду, 5 с.' for v in burn),
               dict(mark, abnormalTime=5), (('DamOverTime', {'ticks': 1, 'power': burn}, (), ()),))
    yield Spec(BOUND, 'Binding Judgment', (FIRST,), (0,), 'skill1201#skill0401', 1164, ('Шкода від меча, дробильної зброї й дуалів цього Prophet +24%.',),
               dict(mark, abnormalTime=30), (('Debuff', {}, (), ()),))
    for number, name, icon, stats, text in (
            (SLOWED, 'Sanctuary Pulse', 'skill0036#skill0401', (('pAtkSpd', '0.92'), ('mAtkSpd', '0.92')), 'Швидкість атаки й магії −8%, 5 с.'),
            (CRACKED, 'Sacred Sweep', 'skill0049#skill0320', (('pDef', '0.9'),), 'Фіз. захист −10%, 5 с.'),
            (CHECKED, "Guardian's Rebuke", 'skill1353#skill0401', (('pAtkSpd', '0.77'),), 'Швидкість атаки −23%, 5 с.'),
            # Damage is divided by the defence, so 1 / 1.12 of both is exactly 12% more of any.
            (EXPOSED, "Guardian's Rebuke", 'skill1353#skill0401', (('pDef', '0.892857'), ('mDef', '0.892857')), 'Отримана шкода +12%, 5 с.')):
        yield Spec(number, name, (FIRST,), (0,), icon, 1164, (text,), dict(mark, abnormalTime=5), (('Debuff', {}, tuple((s, (v,), 'mul') for s, v in stats), ()),))
    yield Spec(STOLEN, 'Steal Mana', STEAL_AT, (0,) * 4, 'skill1398#skill1157', 1157, tuple(f'Повертає {v} MP.' for v in STOLEN_MP),
               dict(operateType='A1', targetType='SELF', isMagic=0, reuseDelay=3000, effectPoint=1), (('ManaHeal', {'power': STOLEN_MP}, (), ()),))
    yield Spec(COUNTERED, 'Counter Critical', COUNTER_AT, (0,) * 3, 'skill1242#skill1242', 78,
               tuple(f'Сила фіз. криту в ближньому бою +{v}%, {COUNTER_S} с.' for v in CRIT_DMG),
               dict(operateType='A2', targetType='SELF', abnormalType='COUNTER_CRITICAL_TRIGGER', abnormalLevel=(1, 2, 3), abnormalTime=COUNTER_S, isMagic=0,
                    effectPoint=100), (buff((('critDmg', up(CRIT_DMG), 'mul'),), MELEE),))


def made(spec):
    root = ET.Element('list')
    skill_xml(root, spec)
    return root[0]


def when(effect, stat, value, skill):
    """One more percentage, only while its bearer has the effect of that skill."""
    part = ET.SubElement(effect, 'mul', stat=stat)
    ET.SubElement(part, 'value').text = value
    ET.SubElement(part, 'player', active_effect_id=str(skill))


def debuffs():
    """The three whose second half depends on the Seal: a condition Spec cannot hold."""
    curse = dict(operateType='A2', targetType='ONE', isDebuff='true', isMagic=1, abnormalLevel=1)
    burden = Spec(BURDEN, 'Burden of Heresy', BURDEN_AT, price(BURDEN_AT), 'skill1160#skill0401', 1160,
                  ('Швидкість магії −15%, 30 с. Поки на цілі Seal of Judgment, ще й сила магії −10%.',) * 7,
                  dict(curse, castRange=600, effectRange=1100, abnormalTime=30, activateRate=80, basicProperty='MEN', lvlBonusRate=2, hitTime=2500, reuseDelay=5000,
                       effectPoint=points(BURDEN_AT)), (('Debuff', {}, (('mAtkSpd', ('0.85',) * 7, 'mul'),), ()),))
    node = made(burden)
    when(node.find('effects/effect'), 'mAtk', '0.81', SEAL)  # Magic damage follows the root of the attack.
    yield burden, node
    excom = Spec(EXCOM, 'Excommunication', (45,), (38,), 'skill1164#skill0401', 1164,
                 ('Спрацьовує завжди: 6 с будь-яке відновлення HP і CP цілі слабше на 25%, а під Seal of Judgment на 35%. Фіксоване відновлення 18 с.',),
                 dict(curse, castRange=600, effectRange=1100, abnormalTime=6, hitTime=1500, reuseDelay=18000, effectPoint=-360),
                 # The regeneration; heals and potions are cut by AiProphet.recovered.
                 (('Debuff', {}, (('regHp', ('0.75',), 'mul'), ('regCp', ('0.75',), 'mul')), ()),))
    node = made(excom)
    for stat in ('regHp', 'regCp'):
        when(node.find('effects/effect'), stat, '0.866667', SEAL)
    yield excom, node
    anathema = Spec(ANATHEMA, 'Anathema', ANATHEMA_AT, (48, 56, 64), 'skill1358#skill0401', 1358,
                    tuple(f'Лише по цілі з Seal of Judgment, спрацьовує завжди: 6 с вона не отримує жодних бафів. Фіксоване відновлення {s} с.' for s in (60, 45, 30)),
                    dict(curse, castRange=600, effectRange=1100, abnormalTime=6, hitTime=1500, reuseDelay=(60000, 45000, 30000), effectPoint=points(ANATHEMA_AT)),
                    (('Debuff', {}, (), ()),))
    node = made(anathema)
    only = ET.Element('conditions', msg='Потрібна ціль під Seal of Judgment.')
    ET.SubElement(only, 'target', active_effect_id=str(SEAL))
    node.insert(list(node).index(node.find('effects')), only)
    yield anathema, node


def ranks(node, count, tables):
    """More ranks of a stock skill: every table of its ranks gets new numbers, the enchant routes start from the last one as before."""
    own = {t.get('name') for t in node.iter('table') if not t.get('name').startswith('#ench')}
    assert own == {'#' + name for name in tables}, own
    for name, values in tables.items():
        assert len(values) == count, name
        node.find(f"table[@name='#{name}']").text = ' '.join(map(str, values))
    node.set('levels', str(count))
    return node


def stronger():
    """Acumen, Berserker Spirit and Heavy Armor Mastery: more ranks or other numbers, the enchant routes stay. The strength of the first and the last rank too."""
    n, m = len(ACUMEN_AT), len(BERSERKER_AT)
    speed = ('1.15', '1.18', '1.2', '1.23', '1.25', '1.28', '1.3')  # Even between the stock ranks 15, 23 and 30.
    mp = (20, 25, 30, 35, 40, 45, 50)
    # The steps of other sources (chants, potions, the mass twin) are three: a rank counts as the stock one it has reached.
    acumen = ranks(family.stock_skill(ACUMEN), n, dict(
        abnormalLevels=(1, 1, 1, 2, 2, 2, 3), effectPoints=even(204, 457, n, 0), mAtkSpd=speed, mpConsume=[v - v // 5 for v in mp], mpInitialConsume=[v // 5 for v in mp]))
    yield Spec(ACUMEN, 'Acumen', ACUMEN_AT, mp, 'skill1085#skill1085', ACUMEN, tuple(f'Швидкість магії +{round(float(v) * 100 - 100)}%, 20 хв.' for v in speed),
               dict(castRange=400, hitTime=4000)), acumen
    mp = (30, 35, 40, 45, 50)
    table = dict(mAtk=even(1.1, 1.16, m), mAtkSpd=even(1.05, 1.08, m), mDef=even(.9, .84, m), pAtk=even(1.05, 1.08, m), pAtkSpd=even(1.05, 1.08, m),
                 pDef=even(.95, .92, m), rEvas=even(2, 4, m), runSpd=even(5, 8, m))
    fury = ranks(family.stock_skill(BERSERKER), m, dict(
        table, abnormalLevels=(1, 1, 1, 1, 2), effectPoints=even(331, 495, m, 0), magicLevel=BERSERKER_AT, mpConsume=[v - v // 5 for v in mp],
        mpInitialConsume=[v // 5 for v in mp]))
    percent = lambda v: f'{abs(float(v) * 100 - 100):.4g}'
    yield Spec(BERSERKER, 'Berserker Spirit', BERSERKER_AT, mp, 'skill1062#skill1062', BERSERKER,
               tuple(f'Маг. атака +{percent(table["mAtk"][i])}%, фіз. атака, швидкість атаки й магії +{percent(table["pAtk"][i])}%, швидкість руху +{table["runSpd"][i]}. '
                     f'Маг. захист −{percent(table["mDef"][i])}%, фіз. захист −{percent(table["pDef"][i])}%, ухилення −{table["rEvas"][i]}. 20 хв.' for i in range(m)),
               dict(castRange=400, hitTime=4000)), fury
    heavy = family.stock_skill(HEAVY)
    speed, = (v for v in heavy.iter('value') if v.text == '1.68')
    speed.text = '1.9'
    regen = ET.SubElement(heavy.find('effects/effect'), 'mul', stat='regMp')
    ET.SubElement(regen, 'value').text = '1.2'
    ET.SubElement(regen, 'using', kind='HEAVY')
    at, armor = (heavy.find(f"table[@name='#{name}']").text.split() for name in ('magicLevel', 'pDef'))
    yield Spec(HEAVY, 'Heavy Armor Mastery', tuple(at), (0,) * len(at), 'skill0259#skill0259', HEAVY,
               tuple(f'У важкій броні: фіз. захист +{v}, швидкість магії +90%, швидкість атаки +25%, відновлення MP +20%.' for v in armor), {}), heavy


def learned(entries):
    return [(at, s.id, rank, s.name) for s in entries for rank, at in enumerate(s.grades, 1)]


if __name__ == '__main__':
    own, conditional, stock = list(skills()), list(debuffs()), list(stronger())
    masses = [revelation(*prophecies()[1], group=True), counter(group=True)]
    wind = revelation(*prophecies()[2])  # The Shillien Elder learns it: his tree belongs to the healers.
    cleric = [*zip((20, 25, 30, 35), [ACUMEN] * 4, range(1, 5), ['Acumen'] * 4), *zip((30, 35), [BERSERKER] * 2, (1, 2), ['Berserker Spirit'] * 2)]
    family.main('prophet', 'AiProphet', own,
                {PROPHET: learned([*(s for s in own if s.id not in HIDDEN), *(s for s, _ in conditional), *masses, *(s for s, _ in stock if s.id != HEAVY)]),
                 CLERIC: cleric, SHILLIEN_ELDER: learned([wind])},
                ids={**dict(zip(NAMES, range(LIGHT, COUNTERED + 1))), 'ELEMENTS': ELEMENTS, 'IMMUNITY': IMMUNITY, 'ROOT': ROOT, 'MASS': MASS}, hidden=HIDDEN,
                replaced={'1stClass/Cleric.xml': (ACUMEN, BERSERKER), '2ndClass/Prophet.xml': (ACUMEN, BERSERKER), '3rdClass/Hierophant.xml': (ELEMENTS, FIRE, IMMUNITY, TURNING, 328, 329)},
                extra=[*(node for _, node in (*conditional, *stock)), *map(made, (*masses, wind))],
                shown=[*(s for s, _ in (*conditional, *stock)), wind])

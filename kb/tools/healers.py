#!/usr/bin/env python3
"""The Bishop (16, 97), the Elven Elder (30, 105) and the Shillien Elder (43, 112) of Lu4. See tools/healers/README.md."""
import re
from dataclasses import replace
from xml.etree import ElementTree as ET

import family
from bards import down
from family import main, stock_skill
from smith import trigger, up
from spoiler import STEPS, Spec, buff, skill_xml

BISHOP, ELVEN, SHILLIEN, PROPHET, SPELLSINGER = 16, 30, 43, 17, 27
WIND_PROPHECY = 1357  # made and taught by prophet.py
(LIGHT, WAVE, CIRCLET, ENLIGHT, DIVINE, MASS_VITALIZE, REPLENISH, BLESSING, LAPSE, GAIN, INVOCATION, REVELATION, BLOOD, BLOOD_HEAL, VAMPIRE, STIGMA,
 SACRIFICE, MASS_PURIFY, THORN) = range(11220, 11239)
NAMES = ('LIGHT WAVE CIRCLET ENLIGHT DIVINE MASS_VITALIZE REPLENISH BLESSING LAPSE GAIN INVOCATION REVELATION BLOOD BLOOD_HEAL VAMPIRE STIGMA '
         'SACRIFICE MASS_PURIFY THORN').split()
MIGHT_OF_HEAVEN, REST = 1028, 1430
AQUA, WIND, FIRE, HOLY, DARK = 1182, 1189, 1191, 1392, 1393
WILD, PRAYER, BALANCE, DIVINE_WARD, ARCANE_WARD, WATER, CLARITY = 1303, 1307, 1335, 1353, 1354, 1355, 1397
CLEANSE, SALVATION, CELESTIAL, FIELD, MIRACLE, MASS_RECHARGE = 1409, 1410, 1418, 1425, 1426, 1428
ORE, HOLY_WATER, SYMBOL = 3031, 8874, 8876

# What a stock spell on one target costs at these levels (Wind Shackle, Holy Resistance), both parts together. Lu4 names few prices.
MP = {40: 35, 44: 39, 46: 42, 48: 44, 50: 46, 52: 48, 56: 52, 58: 54, 60: 55, 62: 58, 64: 60, 66: 62, 68: 64, 70: 65, 72: 67, 74: 69, 75: 70}
BLESSED_AT, LAPSE_AT, REPLENISH_AT = (60, 70, 75), (40, 50, 60, 70, 75), (46, 52, 58, 64, 70)
GAIN_AT, GAIN_MP, WILD_AT, WILD_MP = (52, 64, 74), (25, 50, 85), (52, 64, 75), (38, 48, 55)
DIVINE_AT, D_HEAL, D_DEF, D_RES = (58, 66, 74), (350, 500, 750), (15, 25, 35), (30, 40, 50)
LAPSE_REUSE, BLESSED_MANA = (20, 18, 16, 14, 12), (40, 70, 100)
INVOCATION_AT, INVOCATION_MP = (56, 60, 64, 68, 72), (15, 18, 20, 23, 25)
WAVE_AT, CIRCLET_AT = STEPS[4:], (65, 67, 69, 71, 73, 75)
WATER_AT = (70, 75)
BLOOD_AT, BLOOD_POWER = (40, 46, 52, 58, 64, 70, 74), (240, 280, 320, 360, 400, 440, 480)
VAMPIRE_AT, V_PART = (60, 70, 75), (20, 35, 50)
STIGMA_AT, STIGMA_WEAK = (40, 44, 48, 52, 58, 64, 70, 74), (12, 16, 20, 24, 28, 32, 36, 40)
STIGMA_RANGE = (600, 645, 690, 735, 775, 815, 855, 900)
SACRIFICE_AT, SACRIFICE_HP, SACRIFICE_MP = (56, 66, 75), (650, 975, 1300), (260, 390, 520)
THORN_AT, THORN_SLOW, THORN_HP, THORN_MP = (68, 74), (10, 15), (70, 100), (25, 35)
CLEANSE_AT, CLEANSE_MP, CLEANSE_REUSE = (52, 65, 75), (58, 66, 74), (12, 10, 8)
RECHARGE_AT, RECHARGE_MP, RECHARGE_CAST = (62, 68, 74), (420, 580, 750), (7, 6, 5)
CLARITY_AT, CLARITY_MP = (44, 52, 58, 64, 70), (40, 48, 56, 64, 72)
C_PHYS, C_MAGIC, C_RHYTHM = (20, 25, 30, 35, 40), (4, 7, 10, 12, 15), (10, 15, 20, 25, 30)
ARCANE_AT, A_DEBUFF, A_CANCEL = (62, 73), (12, 20), (20, 30)
PRAYER_AT, PRAYER_UP = (62, 68, 74), (8, 10, 12)
RESIST, OTHERS = (8, 12, 16, 20), (2, 3, 4, 5)
LATE_AT = (58, 62, 68, 74)
# A Surrender of rank 4 and up has to break the strongest resistance, so the last two ranks share a level.
RESIST_LEVEL = (1, 2, 3, 3)
ELEMENTS = {FIRE: ('Resist Fire', 'fireRes', 'вогню'), AQUA: ('Resist Aqua', 'waterRes', 'води'), WIND: ('Resist Wind', 'windRes', 'вітру')}
FOUR = ('fireRes', 'waterRes', 'windRes', 'earthRes')
RESIST_COST = {FIRE: ((22, 28, 31, 38), (5, 7, 8, 10)), AQUA: ((18, 28, 31, 38), (5, 7, 8, 10)), WIND: ((24, 28, 31, 38), (6, 7, 8, 10))}
POISONS = 'POISON,9;BLEEDING,9'
MELEE = 'SWORD BLUNT DAGGER POLE FIST DUAL DUALFIST DUALDAGGER'.split()

ONE = dict(operateType='A2', targetType='ONE', castRange=400, effectRange=900, hitTime=4000, isMagic=1, effectPoint=100)
GROUP = dict(operateType='A2', targetType='PARTY', affectRange=1000, hitTime=4000, isMagic=1, effectPoint=100)
SELF = dict(operateType='A2', targetType='SELF', hitTime=1500, isMagic=1, effectPoint=100)
LEAVES = 'Після вступу до групи недоступне 30 с.'
RATES = ('physicalMpConsumeRate', 'magicalMpConsumeRate', 'danceMpConsumeRate')


def cost(levels, times=1):
    return tuple(MP[at] * times for at in levels)


def spread(first, last, count):
    return tuple(round(first + (last - first) * i / (count - 1)) for i in range(count))


def light():
    old = stock_skill(MIGHT_OF_HEAVEN)

    def table(name):
        return tuple(int(v) for v in old.findtext(f"table[@name='#{name}']").split())

    at, power, points = table('magicLevel'), tuple(int(v) for v in old.findtext("table[@name='#power']").split()), table('effectPoints')
    players = tuple(round(v * 55 / 87) for v in power)
    price = tuple(a + b for a, b in zip(table('mpConsume'), table('mpInitialConsume')))
    return Spec(LIGHT, 'Light of Revelation', at, price, 'skill1028#skill1028', MIGHT_OF_HEAVEN,
                tuple(f'Удар святою магією силою {m} по монстру і {p} по гравцю. Дальність 700.' for m, p in zip(power, players)),
                dict(operateType='A1', targetType='ONE', castRange=700, effectRange=1200, hitTime=2500, reuseDelay=1000, isMagic=1, element=4, elementPower=20,
                     power=power, pvePower=power, pvpPower=players, effectPoint=points), (('MagicalDamage', {}, (), ()),)), at


def water(rank):
    more, few, tough, fast = (3, 5)[rank], (3, 5)[rank], (6, 10)[rank], (5, 8)[rank]
    return (f'Відновлення MP +{(12, 20)[rank]}%, витрата MP −{few}%, сила фіз. вмінь і фіз. атака +{more}%, фіз. захист, маг. атака й маг. захист +{tough}%, '
            f'швидкість атаки й магії +{fast}%, маг. крит +{(1, 1.5)[rank]:g}, опір ослабленням +{(8, 10)[rank]}%, швидкість руху −10%. 20 хв.')


WATER_STATS = buff((('regMp', up((12, 20)), 'mul'), *((s, down((3, 5)), 'mul') for s in RATES), ('physicalSkillPower', up((3, 5)), 'mul'),
                    ('pAtk', up((3, 5)), 'mul'), *((s, up((6, 10)), 'mul') for s in ('pDef', 'mAtk', 'mDef')), ('pAtkSpd', up((5, 8)), 'mul'),
                    ('mAtkSpd', up((5, 8)), 'mul'), ('mCritRate', (1, 1.5), 'add'), ('debuffVuln', (8, 10), 'sub'), ('runSpd', down((10, 10)), 'mul')))


def skills():
    yield light()[0]
    for number, name, at, price, ore, reuse, share, where, more, icon in (
            (WAVE, 'Wave of Atonement', WAVE_AT, (159, 239), 3, 10, 5, 'перед вами (500 × 200)', dict(targetType='FRONT_AURA', affectRange=500), 'skill1028#skill1027'),
            (CIRCLET, 'Circlet of Atonement', CIRCLET_AT, (211, 242), 5, 30, 10, 'навколо (250)', dict(targetType='AURA', affectRange=250), 'skill1028#skill1402')):
        n = len(at)
        power, heal = spread(48, 76, n), spread(350, 530, n)
        yield Spec(number, name, at, spread(*price, n), icon, 1177 if number == WAVE else 1402,
                   tuple(f'Світло {where}: група лікується на {share}% максимуму HP і ще {h}, 6–18 ворогів отримують удар святою магією силою {p}. '
                         f'{ore} Spirit Ore.' for h, p in zip(heal, power)),
                   dict(more, operateType='A1', hitTime=2500, reuseDelay=reuse * 1000, isMagic=1, element=4, elementPower=20, power=power, itemConsumeId=ORE,
                        itemConsumeCount=ore, effectPoint=-300), (('MagicalDamage', {}, (), ()),))
    yield Spec(ENLIGHT, 'Enlightenment', (75,), cost((75,)), 'skill1085#skill1217', 1085,
               ('Маг. атака +10%, швидкість магії +30%, сила лікування +40%, шанс маг. криту +50%, витрата MP на магію −90%. 20 с. Фіксоване відновлення 10 хв.',),
               dict(SELF, abnormalTime=20, abnormalLevel=1, reuseDelay=600000, staticReuse='true'),
               (buff((('mAtk', ('1.1',), 'mul'), ('mAtkSpd', ('1.3',), 'mul'), ('mCritRate', ('1.5',), 'mul'), ('magicalMpConsumeRate', ('0.1',), 'mul'))),))
    yield Spec(DIVINE, 'Divine Power', DIVINE_AT, cost(DIVINE_AT), 'skill1218#skill1040', 1311,
               tuple(f'Ваше лікування +{D_HEAL[i]} HP, фіз. і маг. захист +{D_DEF[i]}%, опір ослабленням і скасуванню +{D_RES[i]}%, витрата MP на магію −50%. '
                     '15 с. Відновлення 15 хв.' for i in range(3)), dict(SELF, abnormalTime=15, abnormalLevel=(1, 2, 3), reuseDelay=900000),
               (buff((('pDef', up(D_DEF), 'mul'), ('mDef', up(D_DEF), 'mul'), ('debuffVuln', D_RES, 'sub'), ('cancelVuln', D_RES, 'sub'),
                      ('magicalMpConsumeRate', ('0.5',) * 3, 'mul'))),))
    yield Spec(MASS_VITALIZE, 'Mass Vitalize', (73,), (193,), 'skill1020#skill1219', 1219,
               ('Лікує групу силою 796, знімає отруту й кровотечу, решту ослаблень скорочує на 15% часу, що лишився.',),
               dict(GROUP, operateType='A1', hitTime=7000, reuseDelay=9000, effectPoint=936),
               (('Heal', {'power': 796}, (), ()), ('DispelBySlot', {'dispel': POISONS}, (), ())))
    seconds = (6, 7, 8, 9, 10)
    yield Spec(REPLENISH, "Eva's Replenishment", REPLENISH_AT, cost(REPLENISH_AT, 2), 'skill1013#skill1177', 1307,
               tuple(f'Група {s} с повертає в MP 10% шкоди, завданої монстрам і босам магією по одній цілі. Фіксоване відновлення 5 хв.' for s in seconds),
               dict(GROUP, hitTime=1500, abnormalTime=seconds, abnormalLevel=(1, 2, 3, 4, 5), reuseDelay=300000, staticReuse='true'), (buff(()),))
    yield Spec(BLESSING, 'Blessing of Eva', BLESSED_AT, cost(BLESSED_AT), 'skill1073#skill1013', 1258,
               tuple(f'Член групи: 100% HP, {BLESSED_MANA[i]}% MP, знімає до {i + 1} ослаблень, кожне з шансом 80%. Відновлення 20 хв. {LEAVES}' for i in range(3)),
               dict(ONE, operateType='A1', targetType='PARTY_MEMBER', castRange=600, effectRange=1100, reuseDelay=1200000, effectPoint=560),
               (('HealPercent', {'power': 100}, (), ()), ('ManaHealPercent', {'power': BLESSED_MANA}, (), ()),
                ('DispelByCategory', {'slot': 'debuff', 'rate': 79, 'max': (1, 2, 3)}, (), ())))
    yield Spec(LAPSE, 'Time Lapse', LAPSE_AT, cost(LAPSE_AT), 'skill1018#skill1204', 1018,
               tuple(f'Скорочує час, що лишився ослабленням цілі, на 50%. Відновлення {s} с.' for s in LAPSE_REUSE),
               dict(ONE, operateType='A1', castRange=600, effectRange=1100, hitTime=2500, reuseDelay=tuple(s * 1000 for s in LAPSE_REUSE)))
    yield Spec(GAIN, 'Mana Gain', GAIN_AT, cost(GAIN_AT), 'skill1013#skill1085', 1059,
               tuple(f'Кожен Recharge повертає цілі на {v} MP більше. 60 с. Відновлення 2 хв.' for v in GAIN_MP),
               dict(ONE, hitTime=2500, abnormalType='RECHARGE_UP', abnormalTime=60, abnormalLevel=(1, 2, 3), reuseDelay=120000),
               (buff((('manaCharge', GAIN_MP, 'add'),)),))
    yield Spec(INVOCATION, 'Battle Invocation', INVOCATION_AT, cost(INVOCATION_AT, 2), 'skill1430#skill1013', REST,
               tuple(f'Група відновлює {v} MP за секунду, 15 с. Зникає при виході з групи. Фіксоване відновлення 5 хв, спільне з Invocation. {LEAVES}'
                     for v in INVOCATION_MP),
               dict(GROUP, hitTime=2000, abnormalTime=15, abnormalLevel=(1, 2, 3, 4, 5), reuseDelay=300000, staticReuse='true'),
               (('ManaHealOverTime', {'ticks': 1, 'power': INVOCATION_MP}, (), ()),))
    extra = tuple(p // 2 for p in BLOOD_POWER)
    yield Spec(BLOOD, 'Blessed Blood', BLOOD_AT, cost(BLOOD_AT), 'skill1268#skill1217', 1268,
               tuple(f'Одразу лікує члена групи силою {p}. Потім 15 с удар на 60 HP і більше з шансом 60% лікує його ще силою {e}, не частіше разу на 3 с. '
                     'Фіксоване відновлення 20 с.' for p, e in zip(BLOOD_POWER, extra)),
               dict(ONE, targetType='PARTY_MEMBER', castRange=600, effectRange=1100, hitTime=2000, abnormalType='BLESS_THE_BLOOD', abnormalTime=15,
                    abnormalLevel=tuple(range(1, 8)), reuseDelay=20000, staticReuse='true'),
               (('Heal', {'power': BLOOD_POWER}, (), ()),
                ('TriggerSkillByDamageReceived', trigger(60, BLOOD_HEAL, tuple(range(1, 8)), minDamage=60, targetType='SELF'), (), ())))
    yield Spec(BLOOD_HEAL, 'Blessed Blood', BLOOD_AT, (0,) * 7, 'skill1268#skill1217', 1015, tuple(f'Лікує силою {e}.' for e in extra),
               dict(operateType='A1', targetType='SELF', isMagic=1, reuseDelay=3000, staticReuse='true', effectPoint=100), (('Heal', {'power': extra}, (), ()),))
    yield Spec(VAMPIRE, 'Lord of Vampire', VAMPIRE_AT, cost(VAMPIRE_AT), 'skill1268#skill1234', 1268,
               tuple(f'Член групи повертає в HP {v}% будь-якої завданої шкоди. 15 с. Відновлення 3 хв.' for v in V_PART),
               dict(ONE, targetType='PARTY_MEMBER', hitTime=2500, abnormalType='VAMPIRIC_ATTACK_SPECIAL', abnormalTime=15, abnormalLevel=(1, 2, 3),
                    reuseDelay=180000), (buff(()),))
    yield Spec(SACRIFICE, 'Shillien Sacrifice', SACRIFICE_AT, (0,) * 3, 'skill1157#skill1013', 1157,
               tuple(f'Віддаєте {h} HP і отримуєте {m} MP. Фіксоване відновлення 2 хв.' for h, m in zip(SACRIFICE_HP, SACRIFICE_MP)),
               dict(SELF, operateType='A1', hitTime=2000, hpConsume=SACRIFICE_HP, reuseDelay=120000, staticReuse='true'),
               (('ManaHeal', {'power': SACRIFICE_MP}, (), ()),))
    yield Spec(MASS_PURIFY, 'Mass Purify', (73,), (110,), 'skill1018#skill1027', 1018,
               ('Знімає з групи параліч, скам’яніння, отруту й кровотечу, решту ослаблень скорочує на 15% часу, що лишився.',),
               dict(GROUP, operateType='A1', reuseDelay=9000), (('DispelBySlot', {'dispel': POISONS + ';PARALYZE,1;TURN_STONE,2'}, (), ()),))
    yield Spec(THORN, 'Thorn Root', THORN_AT, cost(THORN_AT, 2), 'skill1201#skill1168', 1201,
               tuple(f'Може скувати на місці 8–20 ворогів навколо (200) на 10 с: швидкість атаки й магії −{THORN_SLOW[i]}%, щосекунди −{THORN_HP[i]} HP '
                     f'і −{THORN_MP[i]} MP. Відновлення 30 с.' for i in range(2)),
               dict(operateType='A2', targetType='AURA', affectRange=200, hitTime=2500, reuseDelay=30000, isMagic=1, isDebuff='true', activateRate=80,
                    basicProperty='MEN', lvlBonusRate=2, trait='HOLD', abnormalType='ROOT_MAGICALLY', abnormalVisualEffect='ROOT', abnormalTime=10,
                    abnormalLevel=1, effectPoint=(-624, -655)),
               (('Root', {}, (), ()), ('DefenceTrait', {'HOLD': 100}, (), ()), ('DamOverTime', {'ticks': 5, 'power': THORN_HP}, (), ()),
                ('ManaDamOverTime', {'ticks': 5, 'power': THORN_MP}, (), ()),
                ('Debuff', {}, (('pAtkSpd', down(THORN_SLOW), 'mul'), ('mAtkSpd', down(THORN_SLOW), 'mul')), ())))


def changed():
    """Stock skills under their own numbers. None of them has enchant routes; those that have are in enchanted()."""
    symbol = dict(itemConsumeId=SYMBOL, itemConsumeCount=1, blockedInOlympiad='true')
    for number, name, stat, icon, whom in ((HOLY, 'Holy Resistance', 'holyRes', 1392, 'світла'), (DARK, 'Unholy Resistance', 'darkRes', 1393, 'темряви')):
        yield Spec(number, name, LATE_AT, cost(LATE_AT), f'skill{icon}#skill{icon}', number,
                   tuple(f'Опір магії {whom} +{v}%. 20 хв. Не діє разом з опором {"темряви" if number == HOLY else "світла"}.' for v in RESIST),
                   dict(ONE, abnormalType='ARMOR_HOLY', abnormalTime=1200, abnormalLevel=RESIST_LEVEL, reuseDelay=10000,
                        effectPoint=(566, 597, 635, 655)), (buff(((stat, RESIST, 'add'),)),))
    yield Spec(BALANCE, 'Balance Life', (70,), (123,), 'skill1335#skill1335', BALANCE, ('Ділить HP порівну між усіма членами групи. Відновлення 30 с.',),
               dict(GROUP, operateType='A1', affectRange=750, hitTime=5000, reuseDelay=30000, effectPoint=398), (('RebalanceHP', {}, (), ()),))
    yield Spec(DIVINE_WARD, 'Divine Protection', (72,), (70,), 'skill1353#skill1353', DIVINE_WARD,
               (f'Член групи: опір світлу й темряві +15%. 20 хв. Зникає при виході з групи. {LEAVES}',),
               dict(ONE, abnormalType='RESIST_HOLY_UNHOLY', abnormalTime=1200, abnormalLevel=3, reuseDelay=10000, effectPoint=666),
               (buff((('darkRes', (15,), 'add'), ('holyRes', (15,), 'add'))),))
    yield Spec(ARCANE_WARD, 'Arcane Protection', ARCANE_AT, (58, 70), 'skill1354#skill1354', ARCANE_WARD,
               tuple(f'Опір ослабленням +{d}%, опір скасуванню +{c}%. 20 хв.' for d, c in zip(A_DEBUFF, A_CANCEL)),
               dict(ONE, abnormalType='RESIST_DEBUFF_DISPEL', abnormalTime=1200, abnormalLevel=(2, 3), reuseDelay=10000, effectPoint=(582, 662)),
               (buff((('cancelVuln', A_CANCEL, 'sub'), ('debuffVuln', A_DEBUFF, 'sub'))),))
    yield Spec(WATER, 'Prophecy of Water', WATER_AT, (72, 72), 'skill1355#skill1355', WATER,
               tuple(f'Член групи: {water(i)} {(5, 10)[i]} Spirit Ore.' for i in range(2)),
               dict(ONE, targetType='PARTY_MEMBER', effectRange=600, abnormalType='MULTI_BUFF', abnormalTime=1200, abnormalLevel=(1, 2), reuseDelay=300000,
                    itemConsumeId=ORE, itemConsumeCount=(5, 10), effectPoint=669), (WATER_STATS,))
    yield Spec(CLARITY, 'Clarity', CLARITY_AT, CLARITY_MP, 'skill1397#skill1397', CLARITY,
               tuple(f'Витрата MP: фіз. вміння −{C_PHYS[i]}%, магія −{C_MAGIC[i]}%, ритми −{C_RHYTHM[i]}%. 20 хв. {i + 1} Spirit Ore.' for i in range(5)),
               dict(ONE, castRange=600, effectRange=1100, abnormalType='CHEAP_MAGIC', abnormalTime=1200, abnormalLevel=(1, 2, 3, 4, 5), reuseDelay=6000,
                    itemConsumeId=ORE, itemConsumeCount=(1, 2, 3, 4, 5), effectPoint=(418, 495, 566, 611, 646)),
               (buff((('physicalMpConsumeRate', down(C_PHYS), 'mul'), ('magicalMpConsumeRate', down(C_MAGIC), 'mul'), ('danceMpConsumeRate', down(C_RHYTHM), 'mul'))),))
    yield Spec(CLEANSE, 'Cleanse', CLEANSE_AT, CLEANSE_MP, 'skill1409#skill1409', CLEANSE,
               tuple(f'Знімає всі ослаблення з цілі. Відновлення {s} с. 1 Holy Water.' for s in CLEANSE_REUSE),
               dict(ONE, operateType='A1', castRange=600, reuseDelay=tuple(s * 1000 for s in CLEANSE_REUSE), itemConsumeId=HOLY_WATER, itemConsumeCount=1,
                    effectPoint=455), (('DispelByCategory', {'slot': 'debuff', 'rate': 100, 'max': 30}, (), ()),))
    yield Spec(SALVATION, 'Salvation', (68,), (87,), 'skill1410#skill1410', SALVATION,
               ('Година: хто загине, встане з усіма ефектами й повними HP, MP і CP. Знімає Noblesse Blessing і не дає накласти його знову. '
                'Фіксоване відновлення 60 хв. 2 Holy Water.',),
               dict(ONE, abnormalType='RESURRECTION_SPECIAL', abnormalTime=3600, abnormalLevel=2, reuseDelay=3600000, staticReuse='true',
                    itemConsumeId=HOLY_WATER, itemConsumeCount=2),
               (('DispelBySlot', {'dispel': 'PRESERVE_ABNORMAL,-1'}, (), ()), ('BlockAbnormalSlot', {'slot': 'PRESERVE_ABNORMAL'}, (), ()),
                ('ResurrectionSpecial', {'power': 100}, (), ())))
    yield Spec(CELESTIAL, 'Celestial Shield', (64,), (60,), 'skill1418#skill1418', CELESTIAL,
               ('Ціль невразлива 10 с. Будь-яка її дія, крім руху, знімає ефект. Фіксоване відновлення 10 хв.',),
               dict(ONE, abnormalType='INVINCIBILITY', abnormalVisualEffect='INVINCIBILITY', abnormalTime=10, abnormalLevel=1,
                    removedOnAnyActionExceptMove='true', reuseDelay=600000, staticReuse='true', effectPoint=243),
               (('Invincible', {}, (), ()), buff((('debuffImmunity', (1,), 'set'), ('cancelVuln', (100,), 'sub')))))
    yield Spec(FIELD, 'Purification Field', (72,), (140,), 'skill1425#skill1425', FIELD,
               (f'Знімає всі ослаблення з групи. Відновлення 20 хв. 1 Magic Symbol. {LEAVES}',),
               dict(GROUP, **symbol, operateType='A1', hitTime=5000, reuseDelay=1200000), (('DispelByCategory', {'slot': 'debuff', 'rate': 100, 'max': 30}, (), ()),))
    yield Spec(MIRACLE, 'Miracle', (62,), (72,), 'skill1426#skill1426', MIRACLE,
               (f'Повністю відновлює HP групи. Відновлення 20 хв. 1 Magic Symbol. {LEAVES}',),
               dict(GROUP, **symbol, operateType='A1', hitTime=5000, reuseDelay=1200000), (('HealPercent', {'power': 100}, (), ()),))
    yield Spec(MASS_RECHARGE, 'Mass Recharge', RECHARGE_AT, (73,) * 3, 'skill1428#skill1428', MASS_RECHARGE,
               tuple(f'Повертає кожному члену групи {v} MP. Від 6 рівнів вище за ранг — менше. Відновлення 30 хв. 1 Magic Symbol. {LEAVES}' for v in RECHARGE_MP),
               dict(GROUP, **symbol, operateType='A1', hitTime=tuple(s * 1000 for s in RECHARGE_CAST), reuseDelay=1800000),
               (('ManaHealByLevel', {'power': RECHARGE_MP}, (), ()),))


def stigma():
    old = stock_skill(1206)
    points = dict(zip(old.findtext("table[@name='#magicLevel']").split(), old.findtext("table[@name='#effectPoints']").split()))
    yield Spec(STIGMA, 'Stigma of Shilien', STIGMA_AT, cost(STIGMA_AT), 'skill1206#skill1164', 1206,
               tuple(f'Може знизити опір цілі зброї ближнього бою на {v}%. 30 с. Дальність {r}.' for v, r in zip(STIGMA_WEAK, STIGMA_RANGE)),
               dict(operateType='A2', targetType='ONE', castRange=STIGMA_RANGE, effectRange=tuple(r + 500 for r in STIGMA_RANGE), hitTime=1500, reuseDelay=3000,
                    isMagic=1, isDebuff='true', activateRate=80, basicProperty='MEN', lvlBonusRate=2, abnormalType='STIGMA_OF_SILEN', abnormalTime=30,
                    abnormalLevel=tuple(range(1, 9)), effectPoint=tuple(int(points[str(at)]) for at in STIGMA_AT)),
               (('DefenceTrait', {kind: tuple(-v for v in STIGMA_WEAK) for kind in MELEE}, (), ()),))


def enchanted():
    """Stock skills whose enchant routes stay: (the client's text, the server's node)."""
    def tables(node, **new):
        for name, numbers in new.items():
            node.find(f"table[@name='#{name}']").text = ' '.join(map(str, numbers))

    def cheaper(node, spend, initial):
        """The route Cost starts from the price of the last rank."""
        for name, last, old in (('mpConsume', spend[-1], node.findtext("table[@name='#mpConsume']")),
                                ('mpInitialConsume', initial[-1], node.findtext("table[@name='#mpInitialConsume']"))):
            route = next(t for t in node.iter('table') if t.get('name').lower() == f'#ench2{name}'.lower())
            route.text = ' '.join(str(round(int(v) * last / int(old.split()[-1]))) for v in route.text.split())
        tables(node, mpConsume=spend, mpInitialConsume=initial)

    def shown(number, name, at, spend, initial, texts, **more):
        return Spec(number, name, at, tuple(a + b for a, b in zip(spend, initial)), f'skill{number}#skill{number}', number, texts, more)

    for number, (name, own, whom) in ELEMENTS.items():
        node = stock_skill(number)
        spend, initial = RESIST_COST[number]
        cheaper(node, spend, initial)
        points = node.findtext("table[@name='#effectPoints']").split()
        tables(node, abnormalLevels=RESIST_LEVEL, vuln=RESIST, effectPoints=(*points, 495))
        level = node.find('magicLevel')
        if level is not None and level.text.startswith('#'):
            table = node.find(f"table[@name='{level.text}']")
            table.text += ' 52'
        if number == AQUA:
            # One slot with Resist Fire, as Resist Earth of the Prophet has one with Resist Wind.
            node.find('abnormalType').text = 'ARMOR_FIRE'
        node.set('levels', '4')
        less = ET.Element('table', name='#others')
        less.text = ' '.join(map(str, OTHERS))
        node.insert(0, less)
        for part, mine, rest in (('effects', '#vuln', '#others'), ('enchant1effects', str(RESIST[-1]), str(OTHERS[-1]))):
            effect = node.find(f'{part}/effect')
            effect.find('add').text = mine
            for stat in FOUR:
                if stat != own:
                    ET.SubElement(effect, 'sub', stat=stat).text = rest
        foe = {FIRE: 'води', AQUA: 'вогню', WIND: 'землі'}[number]
        yield shown(number, name, (40,) * 4, spend, initial,
                    tuple(f'Опір магії {whom} +{v}%, іншим трьом стихіям −{o}%. 20 хв. Не діє разом з опором {foe}.' for v, o in zip(RESIST, OTHERS)),
                    castRange=400, hitTime=4000), node
    node = stock_skill(WILD)
    cheaper(node, WILD_MP, (10, 12, 14))
    tables(node, abnormalLevels=(1, 2, 3), effectPoints=(495, 597, 655), magicLevel=WILD_AT, mCritRate=(1, 2, 3))
    node.set('levels', '3')
    for part in node.iter('mul'):
        part.tag = 'add'
    yield shown(WILD, 'Wild Magic', WILD_AT, WILD_MP, (10, 12, 14), tuple(f'Шанс маг. криту +{v}%. 20 хв.' for v in (1, 2, 3)), castRange=400, hitTime=4000), node
    node = stock_skill(PRAYER)
    spend, initial = (183, 201, 218), (46, 50, 54)
    cheaper(node, spend, initial)
    tables(node, magicLevel=PRAYER_AT)
    yield shown(PRAYER, 'Prayer', PRAYER_AT, spend, initial, tuple(f'Отримане групою лікування +{v}%. 20 хв.' for v in PRAYER_UP), affectRange=1000, hitTime=4000), node


def learn():
    def rows(number, name, levels, first=1):
        return [(at, number, rank, name) for rank, at in enumerate(levels, first)]

    every = [*rows(LIGHT, 'Light of Revelation', tuple(max(40, at) for at in light()[1])), *rows(WAVE, 'Wave of Atonement', WAVE_AT), *rows(ENLIGHT, 'Enlightenment', (75,))]
    ring, ward = rows(CIRCLET, 'Circlet of Atonement', CIRCLET_AT), rows(DIVINE_WARD, 'Divine Protection', (72,))
    elders = [*rows(GAIN, 'Mana Gain', GAIN_AT), *rows(WILD, 'Wild Magic', WILD_AT), *rows(INVOCATION, 'Battle Invocation', INVOCATION_AT),
              *rows(MASS_RECHARGE, 'Mass Recharge', RECHARGE_AT), *rows(ARCANE_WARD, 'Arcane Protection', ARCANE_AT)]
    return {BISHOP: [*every, *ring, *ward, *rows(DIVINE, 'Divine Power', DIVINE_AT), *rows(BALANCE, 'Balance Life', (70,)), *rows(PRAYER, 'Prayer', PRAYER_AT),
                     *rows(CLEANSE, 'Cleanse', CLEANSE_AT), *rows(SALVATION, 'Salvation', (68,)), *rows(MIRACLE, 'Miracle', (62,)),
                     *rows(FIELD, 'Purification Field', (72,))],
            ELVEN: [*every, *ring, *ward, *elders, *rows(CLARITY, 'Clarity', CLARITY_AT), *rows(MASS_VITALIZE, 'Mass Vitalize', (73,)),
                    *rows(REPLENISH, "Eva's Replenishment", REPLENISH_AT), *rows(BLESSING, 'Blessing of Eva', BLESSED_AT), *rows(LAPSE, 'Time Lapse', LAPSE_AT),
                    *rows(WATER, 'Prophecy of Water', WATER_AT),
                    *rows(AQUA, 'Resist Aqua', (58, 62, 66, 70)), *rows(DARK, 'Unholy Resistance', LATE_AT)],
            SHILLIEN: [*every, *elders, *rows(CLARITY, 'Clarity', CLARITY_AT[:3]), *rows(BLOOD, 'Blessed Blood', BLOOD_AT), *rows(VAMPIRE, 'Lord of Vampire', VAMPIRE_AT),
                       *rows(STIGMA, 'Stigma of Shilien', STIGMA_AT), *rows(SACRIFICE, 'Shillien Sacrifice', SACRIFICE_AT), *rows(MASS_PURIFY, 'Mass Purify', (73,)),
                       *rows(THORN, 'Thorn Root', THORN_AT), *rows(WIND, 'Resist Wind', (52,), 4), *rows(HOLY, 'Holy Resistance', LATE_AT)],
            # The other professions with these resistances: the fourth rank only.
            PROPHET: [*rows(FIRE, 'Resist Fire', (52,), 4), *rows(AQUA, 'Resist Aqua', (70,), 4), *rows(WIND, 'Resist Wind', (70,), 4),
                      *rows(HOLY, 'Holy Resistance', (75,), 4), *rows(DARK, 'Unholy Resistance', (75,), 4)],
            SPELLSINGER: rows(AQUA, 'Resist Aqua', (52,), 4)}


def flat(s):
    """shortcut: the client's table holds one range and one cast time a skill, so it shows the longest; until Definition has them by rank."""
    return replace(s, server={k: max(v) if k in ('castRange', 'hitTime') and isinstance(v, tuple) else v for k, v in s.server.items()})


def nodes(specs):
    root = ET.Element('list')
    for s in specs:
        skill_xml(root, s)
    return list(root)


def constants():
    def row(name, values):
        return f'{name} = {{ {", ".join(map(str, values))} }}'

    return ('\t/** By rank. */\n\tstatic final int[] ' + ', '.join((row('DIVINE_HEAL', D_HEAL), row('WAVE_HEAL', spread(350, 530, len(WAVE_AT))),
                                                                    row('CIRCLET_HEAL', spread(350, 530, len(CIRCLET_AT))), row('VAMPIRE_PART', V_PART))) + ';')


if __name__ == '__main__':
    old, kept = [*changed(), *stigma()], list(enchanted())
    main('healers', 'AiHealers', skills(), learn(),
         ids={**dict(zip(NAMES, range(LIGHT, THORN + 1))), **{k: globals()[k] for k in ('REST BALANCE DIVINE_WARD CLEANSE SALVATION CELESTIAL FIELD MIRACLE '
                                                                                        'MASS_RECHARGE').split()},
              'REVELATION': 20000 + WATER},  # made by mass_buffs.py
         hidden=(BLOOD_HEAL,), extra=[*nodes(old), *(node for _, node in kept)], shown=[*map(flat, old), *(s for s, _ in kept)], constants=constants(),
         replaced={'2ndClass/Bishop.xml': (MIGHT_OF_HEAVEN, PRAYER), '2ndClass/ElvenElder.xml': (MIGHT_OF_HEAVEN, DARK, CLARITY, WILD),
                   '2ndClass/ShillienElder.xml': (HOLY, WILD),
                   '3rdClass/Cardinal.xml': (BALANCE, DIVINE_WARD, CLEANSE, SALVATION, FIELD, MIRACLE, 328, 329),
                   "3rdClass/Eva'sSaint.xml": (DIVINE_WARD, ARCANE_WARD, WATER, MASS_RECHARGE, 328, 329), '3rdClass/ShillienSaint.xml': (ARCANE_WARD, MASS_RECHARGE, WIND_PROPHECY, 328, 329)})

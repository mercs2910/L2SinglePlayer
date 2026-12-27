#!/usr/bin/env python3
"""The Swordsinger (21, 100) and the Bladedancer (34, 107) of Lu4, without their 14 rhythms (combined_buffs.py). See tools/bards/README.md."""
from xml.etree import ElementTree as ET

from family import main, stock_skill
from smith import dealt, trigger, up
from spoiler import CRUSHING_POWER, STEPS, Spec, buff, skill_xml

SINGER, MUSE, DANCER, SPECTRAL = 21, 100, 34, 107
FIRST = 40
(DEADLY, ASSAULT, RUSH, COUNTER, QUIET, CASTING, PURIFY, BERSERK, WHISPER, MOTION, LIGHT, STONED) = range(11100, 11112)
# Counter Rhythm: every way to set it off has its own reuse, so each is a skill of its own.
CALM = range(11112, 11119)
C_HIT, C_TAUNT, C_ASSAULT, C_DEADLY, C_ARREST, C_FIRST, C_SECOND = CALM
AGGRESSION, ARREST, POWER_STRIKE = 28, 402, 3
SWORD, PSYCHO, POISON, DEMONIC, INNER, SILENCE, MEDUSA = 98, 407, 84, 408, 428, 437, 367
WAYS = {C_TAUNT: (AGGRESSION,), C_ASSAULT: (ASSAULT,), C_DEADLY: (DEADLY,), C_ARREST: (ARREST,), C_FIRST: (SWORD, POISON), C_SECOND: (PSYCHO, DEMONIC)}

DEADLY_AT = (*STEPS, 76)
DEADLY_POWER = tuple(int(v * 1.6 + 1e-6) for v in (*CRUSHING_POWER, 2406))
DEADLY_MP = (35, 38, 42, 47, 49, 54, 58, 61, 62, 65, 67, 70, 72, 73, 75, 77)
COUNTER_AT, COUNTER_MP = (FIRST, 50, 60, 70), (40, 50, 60, 70)
CASTING_AT, CASTING_FAST, CASTING_REUSE = (FIRST, 48, 55, 61, 66, 70), (10, 11, 12, 13, 14, 15), (10, 12, 14, 16, 18, 20)
MASS_AT = (60, 68, 75)
B_ATK, B_MATK, B_TIME = (8, 10, 12), (16, 20, 24), (30, 45, 60)
OWN_AT, OWN_MP = (FIRST, 48, 56, 64, 72), (19, 22, 25, 28, 31)
W_ATK, W_CRIT, W_SPEED = (2, 4, 6, 8, 10), (2, 3, 4, 5, 7), (2, 3, 4, 5, 7)
M_DEF, M_MDEF, M_RES, M_EVASION = (3, 7, 11, 15, 20), (2, 5, 8, 11, 15), (2, 4, 6, 8, 10), (1, 2, 3, 4, 5)
# Light Armor Mastery of the Gladiator (227) at the same levels; the evasion goes on to the +8 of Lu4.
LIGHT_DEF = (24, 27.9, 32.1, 36.5, 41.2, 46.1, 51.3, 54.8, 58.4, 62.1, 65.8, 69.7, 73.5, 77.4, 81.3)
LIGHT_EVASION = (6,) * 5 + (7,) * 5 + (8,) * 5
AREA_AT, AREA_MP = (55, 60, 64, 68, 72), (36, 42, 48, 54, 60)
WIDE_AT, WIDE_MP = STEPS[5:], (83, 88, 92, 95, 98, 101, 105, 108, 111, 113)
SWORD_POWER = tuple(int(CRUSHING_POWER[STEPS.index(at)] * .6) for at in AREA_AT)
POISON_POWER, POISON_DOT = (825, 1023, 1194, 1373, 1554), (70, 78, 84, 90, 96)
POISON_SLOW, POISON_HEAL = (7, 9, 11, 13, 15), (10, 12, 14, 16, 18)
PSYCHO_POWER = tuple(int(v * .6) for v in CRUSHING_POWER[5:])
DEMONIC_POWER = tuple(round(v * 825 / 1145) for v in CRUSHING_POWER[5:])  # On the scale of Poison Blade Dance.
WEAKER = (10, 10, 10, 15, 15, 20, 20, 25, 25, 30)
INNER_AT, INNER_MP = (64, 72, 78), (5, 10, 15)
HANDS = ('SWORD,BLUNT,DAGGER,POLE,DUAL,DUALDAGGER',)
DUALS = ('DUAL',)
RHYTHMS = ('SONG_OF_EARTH SONG_OF_HUNTER SONG_OF_VITALITY SONG_OF_ELEMENTAL SONG_OF_VENGEANCE SONG_OF_RENEWAL SONG_OF_CHAMPION SONG_OF_FLAME_GUARD '
           'SONG_OF_INVOCATION SONG_OF_LIFE SONG_OF_MEDITATION SONG_OF_STORM_GUARD SONG_OF_WARDING SONG_OF_WATER SONG_OF_WIND DANCE_OF_WARRIOR DANCE_OF_FURY '
           'DANCE_OF_INSPIRATION DANCE_OF_SHADOW DANCE_OF_SIREN DANCE_OF_AQUA_GUARD DANCE_OF_CONCENTRATION DANCE_OF_EARTH_GUARD DANCE_OF_FIRE DANCE_OF_LIGHT '
           'DANCE_OF_MYSTIC DANCE_OF_PROTECTION DANCE_OF_VAMPIRE').split()

SELF = dict(operateType='A2', targetType='SELF', isMagic=0, effectPoint=100)
PASSIVE = dict(operateType='P', targetType='SELF')
LONG = dict(SELF, abnormalTime=1200, abnormalLevel=(1, 2, 3, 4, 5), hitTime=1500, reuseDelay=120000)


def down(values):
    return tuple(f'{(100 - v) / 100:g}' for v in values)


def skills():
    yield Spec(DEADLY, 'Deadly Strike', DEADLY_AT, DEADLY_MP, 'skill0003#skill0245', 245,
               tuple(f'Удар силою {p} по цілі й ворогах перед вами, 6–18 цілей. Базовий шанс криту 15%. Не працює з луком і кастетами. '
                     'Замінює Power Strike.' for p in DEADLY_POWER),
               dict(operateType='A1', targetType='FRONT_AREA', affectLimit='6-13', affectRange=80, castRange=40, effectRange=400, fanRange='0,0,80,150',
                    baseCritRate=15, hitTime=1080, coolTime=720, reuseDelay=5000, nextActionAttack='true', overHit='true', power=DEADLY_POWER,
                    effectPoint=-300), (('PhysicalDamage', {}, (), ()),), HANDS)
    yield Spec(RUSH, 'Assault', (FIRST,), (0,), 'skill0004#skill0028', 78, ('Швидкість +25, 3 с.',),
               dict(SELF, abnormalType='MIRAGE_TRAP', abnormalTime=3, abnormalLevel=1), (buff((('runSpd', (25,), 'add'),)),))
    calm = {'skillLevel': (1, 2, 3, 4), 'targetType': 'SELF'}

    def set_off(chance, skill, **more):
        return {**trigger(chance, skill), **calm, **more}

    yield Spec(COUNTER, 'Counter Rhythm', COUNTER_AT, (0,) * 4, 'skill0428#skill0330', 205,
               tuple(f'Витрата MP на вміння й ритми −{v}% на 10 с. Спрацьовує з шансом 5% від звичайного удару і 25% від Aggression, Assault, Deadly Strike, '
                     'Arrest, симфоній і танців з клинками. Кожен спосіб — не частіше разу на 15 с.' for v in COUNTER_MP), PASSIVE,
               (*dealt(set_off(5, C_HIT)),
                *(('TriggerSkillBySkill', set_off(25, number, castSkillId=strike), (), ()) for number, strikes in WAYS.items() for strike in strikes)))
    for number in CALM:
        yield Spec(number, 'Counter Rhythm', COUNTER_AT, (0,) * 4, 'skill0428#skill0330', 78,
                   tuple(f'Витрата MP на вміння й ритми −{v}%, 10 с.' for v in COUNTER_MP),
                   dict(SELF, abnormalType='SKILL_IGNORE', abnormalTime=10, abnormalLevel=(1, 2, 3, 4), reuseDelay=15000, staticReuse='true'),
                   (buff(tuple((s, down(COUNTER_MP), 'mul') for s in ('physicalMpConsumeRate', 'magicalMpConsumeRate', 'danceMpConsumeRate'))),))
    yield Spec(QUIET, 'Enjoy the Silence', (FIRST,), (0,), 'skill0437#skill0428', 78, ('Знімає з вас усі ритми, пісні й танці.',),
               dict(operateType='A1', targetType='SELF', isMagic=0, hitTime=500, reuseDelay=2000, effectPoint=100),
               (('DispelBySlot', {'dispel': ';'.join(f'{t},-1' for t in RHYTHMS)}, (), ()),))
    yield Spec(CASTING, 'Expert Casting', CASTING_AT, (0,) * 6, 'skill0228#skill0228', 205,
               tuple(f'Швидкість магії +{f}%, відновлення маг. умінь −{r}%.' for f, r in zip(CASTING_FAST, CASTING_REUSE)), PASSIVE,
               (buff((('mAtkSpd', up(CASTING_FAST), 'mul'), ('mReuse', down(CASTING_REUSE), 'mul'))),))
    party = dict(operateType='A2', targetType='PARTY', affectRange=1000, isMagic=0, hitTime=2500, reuseDelay=240000, abnormalLevel=(1, 2, 3), effectPoint=100)
    again = 'На того самого гравця діє не частіше разу на 2 хв. Відновлення 4 хв.'
    yield Spec(PURIFY, 'Song of Purification', MASS_AT, (60,) * 3, 'skill0437#skill1018', 78,
               tuple(f'Знімає з кожного члена групи до {i} ослаблень, кожне з шансом 80%. Потім 30 с опір ослабленням +20%, отримане лікування +30%. {again}'
                     for i in (1, 2, 3)), dict(party, abnormalType='SONG_OF_PURIFICATION', abnormalTime=30),
               (('DispelByCategory', {'slot': 'debuff', 'rate': 79, 'max': (1, 2, 3)}, (), ()),
                buff((('debuffVuln', (20,) * 3, 'sub'), ('healEffect', ('1.3',) * 3, 'mul')))))
    yield Spec(BERSERK, 'Dance of Berserker', MASS_AT, (60,) * 3, 'skill0271#skill0176', 78,
               tuple(f'Група: фіз. атака +{B_ATK[i]}%, маг. атака +{B_MATK[i]}%, швидкість атаки й магії +8%, швидкість +8, але фіз. захист −5%, '
                     f'маг. захист −10%, ухилення −4. {B_TIME[i]} с. {again}' for i in range(3)), dict(party, abnormalType='DANCE_OF_BERSERKER', abnormalTime=B_TIME),
               (buff((('pAtk', up(B_ATK), 'mul'), ('mAtk', up(B_MATK), 'mul'), ('pAtkSpd', ('1.08',) * 3, 'mul'), ('mAtkSpd', ('1.08',) * 3, 'mul'),
                      ('runSpd', (8,) * 3, 'add'), ('pDef', ('0.95',) * 3, 'mul'), ('mDef', ('0.9',) * 3, 'mul'), ('rEvas', (4,) * 3, 'sub'))),))
    yield Spec(WHISPER, 'Battle Whisper', OWN_AT, OWN_MP, 'skill0269#skill0078', 78,
               tuple(f'Фіз. атака +{W_ATK[i]}%, сила фіз. криту +{W_CRIT[i]}%, швидкість атаки +{W_SPEED[i]}%. На себе, 20 хв.' for i in range(5)),
               dict(LONG, abnormalType='SONG_BATTLE_WHISPER'),
               (buff((('pAtk', up(W_ATK), 'mul'), ('critDmg', up(W_CRIT), 'mul'), ('pAtkSpd', up(W_SPEED), 'mul'))),))
    yield Spec(MOTION, 'Defense Motion', OWN_AT, OWN_MP, 'skill0275#skill0110', 78,
               tuple(f'Фіз. захист +{M_DEF[i]}%, маг. захист +{M_MDEF[i]}%, опір ослабленням +{M_RES[i]}%, ухилення +{M_EVASION[i]}. На себе, 20 хв.'
                     for i in range(5)), dict(LONG, abnormalType='DANCE_DEFENCE_MOTION1'),
               (buff((('pDef', up(M_DEF), 'mul'), ('mDef', up(M_MDEF), 'mul'), ('debuffVuln', M_RES, 'sub'), ('rEvas', M_EVASION, 'add'))),))
    yield Spec(LIGHT, 'Light Armor Mastery', STEPS, (0,) * 15, 'skill0227#skill0227', 227,
               tuple(f'У легкій броні: фіз. захист +{d:g}, ухилення +{e}, шанс 1% ухилитися від фіз. вміння.' for d, e in zip(LIGHT_DEF, LIGHT_EVASION)), PASSIVE,
               (buff((('pDef', LIGHT_DEF, 'add'), ('rEvas', LIGHT_EVASION, 'add'), ('pSkillEvas', (1,) * 15, 'add')), ('LIGHT',)),))
    yield Spec(STONED, 'Medusa Resist', (72,), (0,), 'skill0367#skill0110', 78, ('Опір скам’янінню +60%, 30 с.',),
               dict(operateType='A2', targetType='ONE', castRange=900, effectRange=1100, abnormalType='DD_RESIST', abnormalTime=30, abnormalLevel=1, isMagic=0,
                    effectPoint=100), (('DefenceTrait', {'TURN_STONE': 60}, (), ()),))


def changed():
    """Stock skills under their own numbers, and the leap: nodes() finishes them."""
    yield Spec(ASSAULT, 'Assault', (FIRST,), (25,), 'skill0004#skill0028', 4,
               ('Ривок до цілі, до якої 200–400 кроків. Сповільнює її на 50% на 1 с, ваша швидкість +25 на 3 с. Фіксоване відновлення 5 с.',),
               dict(operateType='A2', targetType='ONE', castRange=400, effectRange=700, hitTime=300, reuseDelay=5000, staticReuse='true', isMagic=0,
                    abnormalTime=1, abnormalLevel=1, isDebuff='true', effectPoint=-100),
               (('TeleportToTarget', {}, (), ()), ('CallSkill', {'skillId': RUSH, 'skillLevel': 1}, (), ()), ('Debuff', {}, (('runSpd', (0.5,), 'mul'),), ())),
               distance=200)
    area = dict(operateType='A2', targetType='AURA', affectLimit='6-13', isDebuff='true', lvlBonusRate=1, reuseDelay=12000, ignoreShld='true', baseCritRate=15)
    hits = ('PhysicalDamage', {}, (), ())
    ends = 'Ігнорує щит і 12% фіз. захисту, базовий шанс криту 15%.'
    yield Spec(SWORD, 'Sword Symphony', AREA_AT, AREA_MP, 'skill0098#skill0098', SWORD,
               tuple(f'Удар силою {p} по 6–18 ворогах навколо, може налякати їх на 2 с. {ends}' for p in SWORD_POWER),
               dict(area, affectRange=200, power=SWORD_POWER, hitTime=2000, activateRate=50, basicProperty='MEN', trait='DERANGEMENT', abnormalType='TURN_FLEE',
                    abnormalLevel=1, abnormalTime=2, abnormalVisualEffect='TURN_FLEE', effectPoint=(-395, -427, -450, -470, -487)), (hits, ('Fear', {}, (), ())))
    yield Spec(PSYCHO, 'Psycho Symphony', WIDE_AT, WIDE_MP, 'skill0407#skill0407', PSYCHO,
               tuple(f'Удар силою {p} по 6–18 ворогах навколо. Може на 30 с знизити їм швидкість на 10%, швидкість атаки й магії на {w}%. {ends}'
                     for p, w in zip(PSYCHO_POWER, WEAKER)),
               dict(area, affectRange=200, power=PSYCHO_POWER, hitTime=3000, activateRate=40, basicProperty='MEN', abnormalType='ALL_SPEED_DOWN',
                    abnormalLevel=(1, 1, 1, 2, 2, 3, 3, 4, 4, 5), abnormalTime=30, effectPoint=-669),
               (hits, ('Debuff', {}, (('runSpd', ('0.9',) * 10, 'mul'), ('pAtkSpd', down(WEAKER), 'mul'), ('mAtkSpd', down(WEAKER), 'mul')), ())))
    yield Spec(DEMONIC, 'Demonic Blade Dance', WIDE_AT, WIDE_MP, 'skill0408#skill0408', DEMONIC,
               tuple(f'Удар силою {p} по 6–18 ворогах навколо. Може на 30 с знизити їм фіз. і маг. атаку на {w}%. {ends} Потрібні парні мечі.'
                     for p, w in zip(DEMONIC_POWER, WEAKER)),
               dict(area, affectRange=200, power=DEMONIC_POWER, hitTime=int(stock_skill(DEMONIC).findtext('hitTime')), activateRate=40, basicProperty='MEN',
                    abnormalType='ALL_ATTACK_DOWN', abnormalLevel=(1, 1, 1, 2, 2, 3, 3, 4, 4, 5), abnormalTime=30, effectPoint=-669),
               (hits, ('Debuff', {}, (('pAtk', down(WEAKER), 'mul'), ('mAtk', down(WEAKER), 'mul')), ())), DUALS)
    yield Spec(POISON, 'Poison Blade Dance', AREA_AT, AREA_MP, 'skill0084#skill0084', POISON,
               tuple(f'Удар силою {POISON_POWER[i]} по 6–18 ворогах навколо. Може отруїти на 20 с: {POISON_DOT[i]} HP за секунду, швидкість −{POISON_SLOW[i]}%, '
                     f'отримане лікування −{POISON_HEAL[i]}%. {ends} Потрібні парні мечі.' for i in range(5)),
               dict(area, affectRange=200, power=POISON_POWER, hitTime=1833, coolTime=167, activateRate=45, basicProperty='CON', trait='POISON',
                    abnormalType='POISON', abnormalVisualEffect='DOT_POISON', abnormalLevel=(6, 7, 8, 8, 8), abnormalTime=20,
                    effectPoint=(-523, -566, -595, -620, -646)),
               (hits, ('DamOverTime', {'ticks': 5, 'power': POISON_DOT}, (), ()),
                ('Debuff', {}, (('runSpd', down(POISON_SLOW), 'mul'), ('healEffect', down(POISON_HEAL), 'mul')), ())), DUALS)
    yield Spec(INNER, 'Inner Rhythm', INNER_AT, (0,) * 3, 'skill0428#skill0428', INNER, tuple(f'Витрата MP на ритми −{v}%.' for v in INNER_MP), PASSIVE,
               (buff((('danceMpConsumeRate', down(INNER_MP), 'mul'),)),))
    rest = dict(operateType='A2', targetType='AURA', affectLimit='8-13', affectRange=150, isDebuff='true', lvlBonusRate=1, reuseDelay=30000, abnormalLevel=1,
                basicProperty='MEN', magicLevel=73)
    yield Spec(SILENCE, 'Rhythm of Silence', (72,), (54,), 'skill0437#skill0437', SILENCE,
               ('Забороняє всі вміння 8–20 ворогам навколо на 15 с. Відновлення 30 с.',),
               dict(rest, activateRate=35, abnormalType='SILENCE_ALL', abnormalVisualEffect='SILENCE', abnormalTime=15, trait='DERANGEMENT', hitTime=2500, coolTime=167,
                    effectPoint=-523), (('Mute', {}, (), ()), ('PhysicalMute', {}, (), ())))
    yield Spec(MEDUSA, 'Rhythm of Medusa', (72,), (53,), 'skill0367#skill0367', MEDUSA,
               ('Перетворює на камінь 8–20 ворогів навколо на 10 с. Хто простояв каменем увесь час, 30 с має опір скам’янінню +60%. Потрібні парні мечі. '
                'Відновлення 30 с.',),
               dict(rest, activateRate=50, abnormalType='TURN_STONE', abnormalVisualEffect='FLESH_STONE', abnormalTime=10, trait='TURN_STONE', element=3,
                    elementPower=20, hitTime=2000, effectPoint=-666), (('Petrification', {}, (), ()),), DUALS)


def nodes(specs):
    root = ET.Element('list')
    for s in specs:
        skill_xml(root, s)
    dance, = (n for n in root if n.get('id') == str(POISON))
    enchant_poison(dance)
    # A called skill lands on whoever the effect works on: among the effects on the bard himself the haste is his.
    leap, = (n for n in root if n.get('id') == str(ASSAULT))
    call = leap.find("effects/effect[@name='CallSkill']")
    leap.find('effects').remove(call)
    ET.SubElement(leap, 'selfEffects').append(call)
    return list(root)


def enchant_poison(node):
    """The stock routes: Chance adds to the chance of the skill, Cost takes one MP a step. They start from the new numbers of the last rank."""
    old = stock_skill(POISON)
    for key in ('enchantGroup1', 'enchantGroup2'):
        node.set(key, old.get(key))
    steps = len(old.findtext("table[@name='#ench1ActivateRates']").split())
    rates = old.findtext("table[@name='#ench1ActivateRates']").split()
    tables = {'#ench1ActivateRates': [int(v) + 10 for v in rates], '#enchMagicLvl': old.findtext("table[@name='#enchMagicLvl']").split(),
              '#ench2MpConsume': [AREA_MP[-1] - i for i in range(steps)]}
    for i, (name, numbers) in enumerate(tables.items()):
        table = ET.Element('table', name=name)
        table.text = ' '.join(map(str, numbers))
        node.insert(i, table)
    at = list(node).index(node.find('conditions'))
    for route, tag, name in ((1, 'activateRate', '#ench1ActivateRates'), (1, 'magicLevel', '#enchMagicLvl'), (2, 'magicLevel', '#enchMagicLvl'),
                             (2, 'mpConsume', '#ench2MpConsume')):
        line = ET.Element(f'enchant{route}', name=tag)
        line.text = name
        node.insert(at, line)
        at += 1


def learn():
    def rows(number, name, levels, first=1):
        return [(at, number, rank, name) for rank, at in enumerate(levels, first)]

    both = [*rows(DEADLY, 'Deadly Strike', STEPS), *rows(ASSAULT, 'Assault', (FIRST,)), *rows(COUNTER, 'Counter Rhythm', COUNTER_AT),
            *rows(QUIET, 'Enjoy the Silence', (FIRST,)), *rows(CASTING, 'Expert Casting', CASTING_AT), *rows(LIGHT, 'Light Armor Mastery', STEPS),
            *rows(INNER, 'Inner Rhythm', INNER_AT[:2])]
    last = [*rows(DEADLY, 'Deadly Strike', (76,), 16), *rows(INNER, 'Inner Rhythm', INNER_AT[2:], 3)]
    return {SINGER: [*both, *rows(PURIFY, 'Song of Purification', MASS_AT), *rows(WHISPER, 'Battle Whisper', OWN_AT), *rows(SILENCE, 'Rhythm of Silence', (72,))],
            DANCER: [*both, *rows(BERSERK, 'Dance of Berserker', MASS_AT), *rows(MOTION, 'Defense Motion', OWN_AT), *rows(MEDUSA, 'Rhythm of Medusa', (72,)),
                     *rows(POISON, 'Poison Blade Dance', AREA_AT)], MUSE: last, SPECTRAL: last}


if __name__ == '__main__':
    old = list(changed())
    main('bards', 'AiBards', skills(), learn(),
         ids=dict(DEADLY=DEADLY, ASSAULT=ASSAULT, RUSH=RUSH, COUNTER=COUNTER, QUIET=QUIET, CASTING=CASTING, PURIFY=PURIFY, BERSERK=BERSERK, WHISPER=WHISPER,
                  MOTION=MOTION, LIGHT=LIGHT, STONED=STONED, CALM=CALM[0], CALM_LAST=CALM[-1], SWORD=SWORD, PSYCHO=PSYCHO, POISON=POISON, DEMONIC=DEMONIC,
                  INNER=INNER, SILENCE=SILENCE, MEDUSA=MEDUSA, POWER_STRIKE=POWER_STRIKE),
         hidden=(RUSH, STONED, *CALM), extra=nodes(old), shown=old,
         replaced={'2ndClass/Bladedancer.xml': (POISON,), '3rdClass/Swordmuse.xml': (INNER, SILENCE, 328, 329), '3rdClass/SpectralDancer.xml': (INNER, MEDUSA, 328, 329)})

#!/usr/bin/env python3
"""The smith (57, 118) of Lu4: one source for the server, the bots and the native client. See tools/smith/README.md."""
import argparse
from pathlib import Path
from xml.etree import ElementTree as ET

from combined_buffs import OUT, ROOT, xml
from spoiler import CLIENT as SPOILER, CRUSHING, CRUSHING_POWER, LEAP, STEPS, STOCK, Spec, buff, rust, skill_xml, without

CLIENT = SPOILER.with_name('smith_data.rs')
CLASS, MASTER = 57, 118
(WEAPON, ARMOR, STUN, SPIRIT, FORCE, FORGE, HEAT, EXPOSE, EXPOSED, CRUSH, QUAKE, WRATH, BRAVE, PARRY, RIPOSTE, SECRET, COMBAT, CANNON, NATURE, REPAIR,
 PLATES, MIGHT) = IDS = tuple(range(11071, 11093))
NAMES = ('WEAPON ARMOR STUN SPIRIT FORCE FORGE HEAT EXPOSE EXPOSED CRUSH QUAKE WRATH BRAVE PARRY RIPOSTE SECRET COMBAT CANNON NATURE REPAIR PLATES '
         'MIGHT').split()
HIDDEN = (STUN, FORCE, HEAT, EXPOSED, CANNON, NATURE)  # Effects and skills of the golem, nobody learns them.
GOLEM, ORE, HAMMER = 25, 3031, 260
REPLACED = {'2ndClass/Warsmith.xml': (320,), '3rdClass/Maestro.xml': (339, 340, 347, 362, 430, 440, 328, 329)}  # 328 and 329 come from knights.py, three ranks.
FIRST = 40

HARDENED_AT, HARDENED_MP = (FIRST, 55, 62, 70), (45, 58, 66, 74)
W_ATK, W_STUN, W_CRIT, W_RANGE = (5, 6, 8, 10), (6, 8, 10, 12), (10, 12, 15, 18), (50, 65, 80, 100)
A_HEAVY, A_LIGHT, A_EVASION, A_MANA = (8, 10, 12, 15), (5, 6, 8, 10), (2, 3, 4, 5), (2, 2.4, 2.8, 3.2)
STUN_S = 3
FORGE_AT, FORGE_ATK, FORGE_CRIT, HEATS = (62, 68, 74), (5, 10, 15), (15, 30, 50), (7, 9, 11, 13, 15)
QUAKE_AT, QUAKE_S = (68, 70, 72, 74), (11, 10, 9, 8)
# Whirlwind of the same level x 1.6, on the way to the stock Earthquake of 78 (4040).
QUAKE_POWER = tuple(round(CRUSHING_POWER[STEPS.index(at)] * 1.6 / 10) * 10 for at in QUAKE_AT)
WRATH_AT, WRATH_CP = (62, 64, 66, 68, 70, 72, 74), (12, 15, 18, 21, 24, 27, 30)
COMBAT_AT, COMBAT_ATK, COMBAT_CP = (64, 72, 78), (25, 50, 100), (3, 4, 5)
PLATES_AT, PLATES_DEF, PLATES_HP = (FIRST, 52, 64), (3, 4, 5), (6, 8, 10)
MIGHT_AT, MIGHT_ATK, MIGHT_SPEED = (43, 55, 67), (3, 4, 5), (3, 5, 7)
CANNON_AT = (10, 20, 30, 40, 50, 60, 70, 75, 80, 85, 90, 95)
CANNON_POWER = (46, 105, 219, 417, 722, 1136, 1626, 1876, 2112, 2320, 2487, 2617)
CANNON_MP = (13, 20, 28, 38, 50, 61, 71, 76, 80, 83, 84, 85)
GOLEM_AT, GOLEM_MP = (28, 36, 43, 49, 55, 60, 64, 68, 72), (49, 62, 75, 88, 100, 110, 119, 126, 133)
CALL_ORE, KEEP_ORE = 20, 10
PAIR_FROM = 14667  # The golem of rank 5; every later and every enchanted one hits two monsters as well.
GOLEMS = range(14663, 14702)

HAMMERS = ('BLUNT',)
ALL_TYPES = 'SWORD,BLUNT,POLE,DUAL,DUALFIST'
SHARP = 'SWORD,DAGGER,POLE,DUAL,FIST,DUALFIST,DUALDAGGER'
SHOCK = dict(abnormalType='STUN', abnormalVisualEffect='STUN', basicProperty='CON', lvlBonusRate=1, trait='SHOCK', isDebuff='true')
LONG = dict(operateType='A2', abnormalTime=1200, isMagic=0, effectPoint=100)


def up(values):
    return tuple(f'{(100 + v) / 100:g}' for v in values)


def trigger(chance, skill, level=1, **more):
    """The stock triggers draw from 100 numbers and compare with "greater than"."""
    return {'chance': chance - 1 if isinstance(chance, int) else tuple(c - 1 for c in chance), 'skillId': skill, 'skillLevel': level, **more}


def dealt(params):
    """An ordinary hit, plain or critical: the stock effect listens to one kind only."""
    return tuple(('TriggerSkillByDamageDealt', {**params, **kind}, (), ()) for kind in ({}, {'isCritical': 'true'}))


def skills():
    party = dict(LONG, targetType='PARTY', affectRange=1000, abnormalType='DWARF_DEFENCE_BUFF', abnormalLevel=(1, 2, 3, 4), hitTime=2500, reuseDelay=30000)
    ends = 'Група, 20 хв, не займає місця серед бафів, зникає при виході з групи.'
    yield Spec(WEAPON, 'Mass Hardened Weapon', HARDENED_AT, HARDENED_MP, 'skill0205#skill0172', 78,
               tuple(f'Фіз. атака +{W_ATK[i]}%. Дробильна зброя: шанс {W_STUN[i]}% оглушити звичайним ударом на {STUN_S} с. Меч, спис, кинджал, кастети: '
                     f'шанс фіз. криту +{W_CRIT[i]}%. Лук: дальність +{W_RANGE[i]}. Замінює Mass Hardened Armor. {ends}' for i in range(4)), party,
               (buff((('pAtk', up(W_ATK), 'mul'),)), buff((('critRate', up(W_CRIT), 'mul'),), (SHARP,)), buff((('pAtkRange', W_RANGE, 'add'),), ('BOW',)),
                *dealt(trigger(W_STUN, STUN, (1, 2, 3, 4), targetType='ONE', allowWeapons='BLUNT'))))
    yield Spec(ARMOR, 'Mass Hardened Armor', HARDENED_AT, HARDENED_MP, 'skill0231#skill0172', 78,
               tuple(f'Важка броня: фіз. захист +{A_HEAVY[i]}%. Легка: фіз. захист +{A_LIGHT[i]}%, ухилення +{A_EVASION[i]}. Мантія: фіз. захист '
                     f'+{A_LIGHT[i]}%, відновлення MP +{A_MANA[i]:g}. Замінює Mass Hardened Weapon. {ends}' for i in range(4)), party,
               (buff((('pDef', up(A_HEAVY), 'mul'),), ('HEAVY',)), buff((('pDef', up(A_LIGHT), 'mul'), ('rEvas', A_EVASION, 'add')), ('LIGHT',)),
                buff((('pDef', up(A_LIGHT), 'mul'), ('regMp', A_MANA, 'add')), ('MAGIC',))))
    # 99 and not 100: a sure effect would not ask for the resistance. The common limit of 25% would count the chance of the trigger twice.
    yield Spec(STUN, 'Hardened Weapon', HARDENED_AT, (0,) * 4, 'skill0205#skill0100', 3016, (f'Оглушення на {STUN_S} с.',) * 4,
               dict(SHOCK, operateType='A2', targetType='ONE', castRange=900, effectRange=1100, abnormalLevel=1, abnormalTime=STUN_S, activateRate=99, maxChance=90,
                    isMagic=0, effectPoint=-100), (('Stun', {}, (), ()),))
    yield Spec(SPIRIT, 'Mechanist Spirit', (70,), (55,), 'skill0025#skill0205', 78,
               ('Швидкість атаки +10% з дробильною зброєю. Crushing Strike, Hammer Crush і Armor Crush з шансом 15% додають 25% до сили фіз. умінь на 5 с. '
                '20 хв, відновлення 150 с.',),
               dict(LONG, targetType='SELF', abnormalType='FORCE_OF_DESTRUCTION', abnormalLevel=1, hitTime=1500, reuseDelay=150000),
               (buff((('pAtkSpd', ('1.1',), 'mul'),), HAMMERS),
                *(('TriggerSkillBySkill', trigger(15, FORCE, castSkillId=strike, targetType='SELF'), (), ()) for strike in (CRUSHING, HAMMER, CRUSH))))
    yield Spec(FORCE, 'Mechanist Spirit: Power', (70,), (0,), 'skill0025#skill0205', 78, ('Сила фіз. умінь +25%, 5 с.',),
               dict(operateType='A2', targetType='SELF', abnormalType='SUB_TRIGGER_SPIRIT', abnormalTime=5, abnormalLevel=1, isMagic=0, effectPoint=100),
               (buff((('physicalSkillPower', ('1.25',), 'mul'),)),))
    yield Spec(FORGE, 'Forge Guardian', FORGE_AT, (0,) * 3, 'skill0205#skill0330', 205,
               tuple(f'З дробильною зброєю: фіз. атака +{FORGE_ATK[i]}%, шанс фіз. криту +{FORGE_CRIT[i]}. Звичайний удар з шансом 10% підіймає силу фіз. '
                     f'криту на 10 с: +{"/".join(map(str, HEATS))}%, до 5 разів.' for i in range(3)), dict(operateType='P', targetType='SELF'),
               (buff((('pAtk', up(FORGE_ATK), 'mul'), ('critRate', FORGE_CRIT, 'add')), HAMMERS),
                *dealt(trigger(10, HEAT, targetType='SELF', allowWeapons='BLUNT'))))
    yield Spec(HEAT, 'Forge Guardian', (62,) * 5, (0,) * 5, 'skill0205#skill0330', 78, tuple(f'Сила фіз. криту +{v}%, 10 с.' for v in HEATS),
               dict(operateType='A2', targetType='SELF', abnormalType='T_CRT_DMG_UP', abnormalTime=10, abnormalLevel=(1, 2, 3, 4, 5), isMagic=0,
                    effectPoint=100), (buff((('critDmg', up(HEATS), 'mul'),)),))
    yield Spec(EXPOSE, 'Expose Weak Point', (52,), (0,), 'skill0211#skill0362', 205,
               ('Коли вас б’ють, з шансом 10% знижує фіз. захист нападника на 20% і підвищує шанс крита по ньому на 30%, 10 с.',),
               dict(operateType='P', targetType='SELF'), (('TriggerSkillByDamageReceived', trigger(10, EXPOSED, targetType='ONE'), (), ()),))
    yield Spec(EXPOSED, 'Expose Weak Point', (52,), (0,), 'skill0211#skill0362', 3016, ('Фіз. захист −20%, шанс отримати крит +30%, 10 с.',),
               dict(operateType='A2', targetType='ONE', castRange=900, effectRange=1100, abnormalType='EXPOSE_WEAK_POINT', abnormalLevel=1, abnormalTime=10,
                    activateRate=99, maxChance=90, basicProperty='CON', lvlBonusRate=1, isDebuff='true', isMagic=0, effectPoint=-100),
               (('Debuff', {}, (('pDef', ('0.8',), 'mul'), ('defCritRate', ('1.3',), 'mul')), ()),))
    # Strikes. As getAffectLimit draws [0, additional), 6-13 gives 6..18.
    wide = dict(affectLimit='6-13', affectRange=150, overHit='true', ignoreShld='true')
    yield Spec(CRUSH, 'Armor Crush', (75,), (48,), 'skill0362#skill0362', 362,
               ('Удар силою 2565 по цілі й групі навколо неї, 6–18 ворогів. Оглушує на 5 с, на цей час фіз. і маг. захист −30%. Може зняти ціль, базовий шанс '
                'криту 20%. Забирає 180 HP. Потрібна дробильна зброя або меч.',),
               dict(SHOCK, **wide, operateType='A2', targetType='AREA', castRange=40, effectRange=400, abnormalLevel=2, abnormalTime=5, activateRate=40,
                    baseCritRate=20, hitTime=2000, reuseDelay=8000, power=2565, hpConsume=180, nextActionAttack='true', effectPoint=-507),
               (('TargetCancel', {'chance': 60}, (), ()), ('PhysicalDamage', {}, (), ()), ('Stun', {}, (('pDef', ('0.7',), 'mul'), ('mDef', ('0.7',), 'mul')), ())),
               ('BLUNT,SWORD',))
    yield Spec(QUAKE, 'Earthquake', QUAKE_AT, (75, 78, 80, 83), 'skill0347#skill0347', 347,
               tuple(f'Круговий удар списом силою {QUAKE_POWER[i]} по 6–18 ворогах навколо. Може зняти ціль, базовий шанс криту 15%. Забирає 120 HP. '
                     f'Відновлення {QUAKE_S[i]} с.' for i in range(4)),
               dict(wide, operateType='A1', targetType='AURA', baseCritRate=15, hitTime=1800, reuseDelay=tuple(s * 1000 for s in QUAKE_S), power=QUAKE_POWER,
                    hpConsume=120, elementPower=20, effectPoint=-333), (('TargetCancel', {'chance': 60}, (), ()), ('PhysicalDamage', {}, (), ())), ('POLE',))
    yield Spec(WRATH, 'Wrath', WRATH_AT, (69, 72, 74, 77, 79, 81, 83), 'skill0320#skill0320', 320,
               tuple(f'Забирає {v}% CP у ворогів попереду. Потрібен спис. Відновлення 30 с.' for v in WRATH_CP),
               dict(operateType='A1', targetType='FRONT_AREA', affectLimit='5-12', affectRange=80, castRange=40, effectRange=400, fanRange='0,0,80,150',
                    hitTime=1080, coolTime=720, reuseDelay=30000, effectPoint=-320), (('CpDamPercent', {'power': WRATH_CP}, (), ()),), ('POLE',))
    # Own power.
    yield Spec(BRAVE, 'Braveheart', (68,), (57,), 'skill0440#skill0440', 440, ('Одразу відновлює 1000 CP, потім 66 CP за секунду 15 с. Відновлення 150 с.',),
               dict(operateType='A2', targetType='SELF', abnormalTime=15, abnormalLevel=1, hitTime=1500, reuseDelay=150000, effectPoint=100),
               (('CpHeal', {'power': 1000}, (), ()), ('CpHealOverTime', {'ticks': 3, 'power': 66}, (), ())))
    slow = (('runSpd', ('0.95',), 'mul'), ('pAtkSpd', ('0.9',), 'mul'), ('accCombat', (3,), 'sub'))
    for number, name, stock, mp, power, stats, text in (
            (PARRY, 'Parry Stance', 339, 36, 1, (('pDef', ('1.15',), 'mul'), ('mDef', ('1.15',), 'mul')), 'Фіз. і маг. захист +15%'),
            (RIPOSTE, 'Riposte Stance', 340, 35, 0.6, tuple((s, (20,), 'add') for s in ('reflectDam', 'reflectSkillPhysic', 'reflectSkillMagic')),
             'Відбиває 20% шкоди ближнього бою і з шансом 20% ослаблення')):
        yield Spec(number, name, (70,), (mp,), f'skill0{stock}#skill0{stock}', stock,
                   (f'{text}. Швидкість руху −5%, швидкість атаки −10%, точність −3. Постійно витрачає MP.',),
                   dict(operateType='T', targetType='SELF', abnormalVisualEffect='NONE'), (('MpConsumePerLevel', {'ticks': 5, 'power': power}, (*stats, *slow), ()),))
    yield Spec(SECRET, 'Final Secret', (75,), (60,), 'skill0430#skill0301', 78,
               ('Сила фіз. умінь +30%, шкода звичайних ударів по гравцях +15%. 30 с, відновлення 150 с.',),
               dict(operateType='A2', targetType='SELF', abnormalType='FINAL_SECRET', abnormalTime=30, abnormalLevel=1, hitTime=1000, reuseDelay=150000, isMagic=0,
                    effectPoint=100), (buff((('physicalSkillPower', ('1.3',), 'mul'), ('pvpPhysDmg', ('1.15',), 'mul'))),))
    yield Spec(COMBAT, 'Master of Combat', COMBAT_AT, (0,) * 3, 'skill0430#skill0430', 430,
               tuple(f'Фіз. атака +{COMBAT_ATK[i]} з мечем, дробильною, списом, дуалами й кастетами. Макс. CP +{COMBAT_CP[i]}%.' for i in range(3)),
               dict(operateType='P', targetType='SELF'), (buff((('pAtk', COMBAT_ATK, 'add'),), (ALL_TYPES,)), buff((('maxCp', up(COMBAT_CP), 'mul'),))))
    # The golem.
    yield Spec(CANNON, 'Mech Cannon', CANNON_AT, CANNON_MP, 'skill4068#skill4068', 4068,
               tuple(f'Постріл голема силою {p}. Ігнорує щит, базовий шанс криту 15%, крит удвічі сильніший.' for p in CANNON_POWER),
               dict(operateType='A1', targetType='ONE', castRange=600, effectRange=1100, hitTime=1000, coolTime=800, reuseDelay=6000, baseCritRate=15,
                    ignoreShld='true', power=CANNON_POWER, effectPoint=-100), (('PhysicalDamage', {}, (), ()),))
    yield Spec(NATURE, 'Magic Creatures', (1,), (0,), 'skill4291#skill4291', 205, ('Природа механізму.',), dict(operateType='P', targetType='SELF'),
               (buff((('pDef', ('1.05',), 'mul'), ('maxHp', ('1.03',), 'mul'), ('defCritDamage', ('0.9',), 'mul'), ('runSpd', (5,), 'sub'))),
                ('DefenceTrait', {'BLEED': 20, 'BOW': 10, 'BLUNT': -10}, (), ())))
    yield Spec(REPAIR, 'Repair Golem', (FIRST,), (24,), 'skill0025#skill0172', 1127, ('Відновлює голему 8% HP на відстані до 900.',),
               dict(operateType='A1', targetType='SERVITOR', castRange=900, effectRange=1400, hitTime=2000, reuseDelay=5000, isMagic=0, effectPoint=100),
               (('HealPercent', {'power': 8}, (), ()),))
    care = dict(LONG, targetType='SERVITOR', castRange=900, effectRange=1400, abnormalLevel=(1, 2, 3), hitTime=2500, reuseDelay=6000)
    yield Spec(PLATES, 'Golem Reinforcement', PLATES_AT, (28, 35, 42), 'skill0025#skill0231', 1140,
               tuple(f'Голем: фіз. захист +{PLATES_DEF[i]}%, макс. HP +{PLATES_HP[i]}%. 20 хв, діє разом з іншими бафами.' for i in range(3)),
               dict(care, abnormalType='IRON_SHIELD'), (buff((('pDef', up(PLATES_DEF), 'mul'), ('maxHp', up(PLATES_HP), 'mul'))),))
    yield Spec(MIGHT, 'Strengthen Golem', MIGHT_AT, (28, 35, 42), 'skill0025#skill0211', 1146,
               tuple(f'Голем: фіз. атака +{MIGHT_ATK[i]}%, швидкість атаки +{MIGHT_SPEED[i]}%. 20 хв, діє разом з іншими бафами.' for i in range(3)),
               dict(care, abnormalType='WEAPON_MASTERY'), (buff((('pAtk', up(MIGHT_ATK), 'mul'), ('pAtkSpd', up(MIGHT_SPEED), 'mul'))),))


def summon():
    """Only what the client shows: the skill keeps its number, so the button and the enchant routes stay."""
    return Spec(GOLEM, 'Summon Mechanic Golem', GOLEM_AT, GOLEM_MP, 'skill0025#skill0025', GOLEM,
                tuple(f'Викликає механічного голема з гарматою. Забирає {CALL_ORE} Spirit Ore і ще {KEEP_ORE} кожні 4 хв. Досвіду не забирає.'
                      + (' Б’є двох ворогів одразу.' if rank >= 4 else '') for rank in range(9)), dict(hitTime=15000))


def stock(path, tag, wanted):
    found = [node for node in ET.parse(STOCK.parents[1] / path).getroot().iter(tag) if int(node.get('id')) in wanted]
    for node in found:  # Its own indentation would stay in the middle of ours.
        for part in node.iter():
            part.text, part.tail = (part.text or '').strip() or None, None
    return found


def golem_skill():
    skill, = stock('skills/00000-00099.xml', 'skill', (GOLEM,))
    for name, value in (('itemConsumeCount', CALL_ORE), ('itemConsumeCountOT', KEEP_ORE), ('itemConsumeId', ORE)):
        skill.find(f"table[@name='#{name}']").text = ' '.join([str(value)] * 9)
    skill.remove(skill.find("table[@name='#ench1expPenalty']"))
    for effect in skill.iter('effect'):
        effect.find('expMultiplier').text = '1'
    enchanted = skill.find('enchant1effects/effect')
    enchanted.find('consumeItemId').text, enchanted.find('consumeItemCount').text = str(ORE), str(KEEP_ORE)
    return skill


def golems():
    root = ET.Element('list')
    for npc in (*stock('npcs/14600-14699.xml', 'npc', GOLEMS), *stock('npcs/14700-14799.xml', 'npc', GOLEMS)):
        number = int(npc.get('id'))
        assert npc.get('name') == 'Mechanic Golem', number
        for shot in (npc.find("parameters/skill[@name='DDMagic']"), npc.find("skillList/skill[@id='4068']")):
            level = max(8, int(shot.get('level'))) if number >= 14671 else int(shot.get('level'))
            shot.set('id', str(CANNON))
            shot.set('level', str(level))
        ET.SubElement(npc.find('skillList'), 'skill', id=str(NATURE), level='1')
        if number >= PAIR_FROM:
            # The core hits several monsters only with a pole. AiSmith keeps it to two and sets the reach.
            npc.find('stats/attack').set('type', 'POLE')
        root.append(npc)
    assert len(root) == len(GOLEMS)
    return root


def shared():
    """Skills of the server the smith learns too: the leap and the round strike of the spoiler, Battle Cry of Lu4 is the stock Battle Roar."""
    yield FIRST, LEAP, 1, 'Blazing Boost'
    for level, at in enumerate(STEPS, 1):
        yield at, CRUSHING, level, 'Crushing Strike'
    for level, at in enumerate((FIRST, FIRST, 49, 58, 64, 70), 1):
        yield at, 121, level, 'Battle Roar'


def java():
    return '\n'.join(['// Generated by kb/tools/smith.py', 'package org.l2jmobius.gameserver.aibots;', '', 'final class AiSmithData', '{',
                      '\tstatic final int ' + ', '.join(f'{k} = {v}' for k, v in zip(NAMES, IDS)) + ';',
                      f'\tstatic final int HEATS = {len(HEATS)}, PAIR_FROM = {PAIR_FROM}, LAST_GOLEM = {GOLEMS[-1]};',
                      '', '\tprivate AiSmithData() {}', '}', ''])


def generate(client=None):
    entries = list(skills())
    assert tuple(s.id for s in entries) == IDS
    root, trees = ET.Element('list'), ET.Element('list')
    tree = {job: ET.SubElement(trees, 'skillTree', type='classSkillTree', classId=str(job)) for job in (CLASS, MASTER)}
    rows = list(shared())
    for s in entries:
        assert len(s.texts) == len(s.mp) == len(s.grades), s.name
        skill_xml(root, s)
        if s.id not in HIDDEN:
            rows.extend((at, s.id, level, s.name) for level, at in enumerate(s.grades, 1))
    root.append(golem_skill())
    for at, number, level, name in sorted(rows):
        ET.SubElement(tree[MASTER if at > 75 else CLASS], 'skill', skillName=name, skillId=str(number), skillLevel=str(level), getLevel=str(at), learnedByNpc='true')
    files = {OUT / 'skills/custom/smith.xml': xml(root, 'skills'), OUT / 'players/skillTrees/Smith.xml': xml(trees, 'skillTrees'),
             OUT / 'npcs/custom/Golems.xml': xml(golems(), 'npcs'), ROOT / 'src/aibots/AiSmithData.java': java()}
    files = {path: text.replace('combined_buffs.py', 'smith.py') for path, text in files.items()}
    files.update({OUT / 'players/skillTrees' / name: without(STOCK / name, *ids) for name, ids in REPLACED.items()})
    if client:
        files[client] = rust([s for s in entries if s.id != NATURE] + [summon()], 'smith', 'SMITH')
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

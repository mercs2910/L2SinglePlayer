#!/usr/bin/env python3
"""Compile the real server sources, run offline tests and optionally install the verified combat update."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess as sp
import re
import tempfile
from zipfile import ZipFile

from families import FAMILIES, foreign
from navigation import verify as verify_navigation

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
JDK = ROOT / 'tools/jdk-27/bin'
LIB = ROOT / 'server/libs'
JAR = LIB / 'GameServer.jar'
PACKAGE = Path('org/l2jmobius/gameserver')
VENDOR = ROOT / 'L2J_Mobius/L2J_Mobius_CT_0_Interlude/java' / PACKAGE
CORE = ('mechanics/skill/Skill.java', 'taskmanagers/AutoUseTaskManager.java', 'entity/actor/Creature.java',
        'ai/CreatureAI.java', 'taskmanagers/CreatureFollowTaskManager.java', 'taskmanagers/AutoPlayTaskManager.java',
        'network/serverpackets/CharInfo.java', 'entity/actor/holders/creature/EffectList.java')
MODIFIED = {'AiBot', 'AiBotManager', 'AiBuffs', 'AiCombat', 'AiCrew', 'AiCrewDesk', 'AiCrewFight', 'AiCrewLife', 'AiCrewPack', 'AiHunt', 'AiNames', 'AiPetBuffs', 'AiReflex', 'AiTacticsFight', 'AiTacticsKite', 'AiTacticsOdds', 'AiTacticsPlan'}


CORE = tuple(dict.fromkeys((*CORE, 'entity/actor/holders/creature/EffectList.java', 'entity/actor/Player.java',
                            'entity/actor/stat/CreatureStat.java', 'entity/groups/Party.java', 'network/serverpackets/ShortcutInit.java',
                            'mechanics/stats/functions/FuncTemplate.java', 'mechanics/stats/Formulas.java')))
MODIFIED.update(('AiBuffs', 'AiCombined', 'AiCombinedData', 'AiRhythms', 'AiPartyEffects', 'AiPartyPets', 'AiTanks',
                 'AiCrewTactics', 'AiMana', 'AiSpoiler', 'AiSpoilerData', 'AiBrain', 'AiSmith', 'AiSmithData', 'AiPet', 'AiFamily'))
MODIFIED.update(('AiCompanion', 'AiCrewGear', 'AiCrewGearDesk', 'AiCrewOrders', 'AiCrewTransfer', 'AiStoreBox', 'AiWorth'))
MODIFIED.update(('AiHuntPick', 'AiPull', 'AiAgentRun', 'AiPath'))
# The artisan desk also uses AiBot, AiHunt and AiStoreBox, already checked above.
MODIFIED.update(('AiArtisanDesk', 'AiArtisans', 'AiSpoilTrip', 'AiArtisanLog', 'AiAfterRes', 'AiNotices', 'AiLoot',
                 'AiStore', 'AiArtisanMission', 'AiArtisanRoute', 'AiStoreAuto', 'AiStoreHunt'))
# A group that hooks one more file of the core names it in tools/<group>/core.txt.
CORE = tuple(dict.fromkeys((*CORE, *(line for name in FAMILIES if (HERE.parent / name / 'core.txt').exists()
                                     for line in (HERE.parent / name / 'core.txt').read_text().split()))))


def compile_java(destination, sources, cp=None):
    sp.run([JDK / 'javac', '-g', '-proc:none', '-encoding', 'UTF-8', '-cp', cp or str(LIB / '*'),
            '-d', destination, *sources], check=True)
    return {p.relative_to(destination).as_posix(): p.read_bytes() for p in destination.rglob('*.class')}


def bot_sources(work, family):
    paths = [p for p in sorted((ROOT / 'src/aibots').glob('*.java')) if not foreign(family, p)]
    if not family:
        return paths
    alone = work / 'AiFamily.java'
    text, n = re.subn(r'ALL = List\.of\(.*\);', f'ALL = List.of(new {FAMILIES[family][0]}());', (ROOT / 'src/aibots/AiFamily.java').read_text())
    assert n == 1
    alone.write_text(text)
    return [p for p in paths if p.name != alone.name] + [alone]


def combat_sources(folder, *, before=None, family=None):
    paths = []
    for name in CORE:
        source = VENDOR / name
        target = folder / name
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(source, target)
        paths.append(target)
    apply = ['pwsh', '-NoProfile', '-File', HERE / 'hooks.ps1', '-GameSources', folder,
             '-ArtisanPlayer', 'H36' if before and before != 'Navigation' else 'H41']
    if before:
        apply.append(f'-Before{before}')
    if family:
        apply += ['-Family', family]
    sp.run(apply, check=True)
    first = [p.read_bytes() for p in paths]
    sp.run(apply, check=True)
    if first != [p.read_bytes() for p in paths]:
        raise RuntimeError('Core hooks are not idempotent')
    return paths


def offline(work, runtime):
    cp = os.pathsep.join((str(runtime), str(LIB / '*')))
    classes = work / 'checks'
    compile_java(classes, [HERE / name for name in ('BattleTest.java', 'JevProbe.java', 'CombatArena.java', 'CombatChecks.java')], cp)
    game = work / 'test'
    game.mkdir()
    (game / '.test-only').touch()
    sp.run([JDK / 'java', '-ea', '-Djava.awt.headless=true', f'-Duser.home={game}', '-cp',
            str(classes) + os.pathsep + cp, 'org.l2jmobius.gameserver.aibots.BattleTest'],
           cwd=game, env={'L2_LOCAL_ONLY': '1', 'PATH': os.environ['PATH']}, check=True)
    verify_navigation(runtime)


def build(work, family=None):
    original = compile_java(work / 'original', [VENDOR / name for name in CORE])
    # The installed jar may stop at any earlier generation of the hooks.
    earlier = [original, *(compile_java(work / f'previous-{name}', combat_sources(work / f'before-{name}', before=name))
                           for name in ('CombinedBuffs', 'Spoiler', 'Smith', 'Families', 'PartyPets', 'PartyPotions', 'Navigation'))]
    sources = combat_sources(work / 'engine', family=family)
    rebuilt = compile_java(work / 'classes', [*bot_sources(work, family), *sources])
    with ZipFile(JAR) as installed:
        existing = set(installed.namelist())
        updates = {}
        for name, binary in rebuilt.items():
            data = installed.read(name) if name in existing else None
            if data == binary:
                continue
            actor = Path(name).stem.partition('$')[0]
            if name in original:
                if all(data != classes.get(name) for classes in earlier):
                    raise RuntimeError(f'Core does not match installed sources: {name}')
            elif '/aibots/' not in name or (actor not in MODIFIED and not actor.startswith(('AiBattle', *(java for java, _ in FAMILIES.values())))):
                raise RuntimeError(f'Unexpected unrelated change: {name}')
            updates[name] = binary
        stale = [name for name in existing if name.endswith('.class') and name.startswith(f'{PACKAGE.as_posix()}/aibots/')
                 and name not in rebuilt]
        if stale:
            raise RuntimeError(f'Extra installed bot classes: {stale[:5]}')
        print(f'Checked {len(rebuilt)} classes, {len(updates)} to update', flush=True)
        if not updates:
            offline(work, JAR)
            return None
        for name, data in updates.items():
            dest = work / 'patch' / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(data)
        candidate = work / JAR.name
        shutil.copy2(JAR, candidate)
        sp.run([JDK / 'jar', '--update', '--file', candidate, '-C', work / 'patch', '.'], check=True)
        with ZipFile(candidate) as result:
            if result.testzip():
                raise RuntimeError('Damaged server jar')
            entries = {p for p in result.namelist() if not p.endswith('/')}
            if entries != {p for p in existing.union(updates) if not p.endswith('/')}:
                raise RuntimeError('Unexpected server files')
            for name in entries:
                expected = updates[name] if name in updates else installed.read(name)
                if result.read(name) != expected:
                    raise RuntimeError(f'Verification failed: {name}')
    offline(work, candidate)
    return candidate


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    output = parser.add_mutually_exclusive_group()
    output.add_argument('--candidate', type=Path, help='save a trial server jar outside the live classpath')
    output.add_argument('--install', action='store_true', help='back up and atomically replace GameServer.jar')
    parser.add_argument('--family', choices=FAMILIES, help='build this group of professions without the others')
    args = parser.parse_args()
    if args.family and args.install:
        parser.error('only all groups together can be installed')
    original = digest(JAR)
    with tempfile.TemporaryDirectory(dir=LIB if args.install else None, prefix='combat-') as tmp:
        candidate = build(Path(tmp), args.family)
        if digest(JAR) != original:
            raise RuntimeError('Installed server changed during the build')
        if args.candidate:
            path = args.candidate.resolve()
            if path.is_relative_to(LIB.resolve()) or path.exists():
                raise RuntimeError('Choose a new candidate path outside server/libs')
            shutil.copy2(candidate or JAR, path)
            print(path, digest(path))
        if args.install and candidate:
            backup = Path(tempfile.mkdtemp(dir=LIB, prefix='backup_combat_')) / JAR.name
            shutil.copy2(JAR, backup)
            if digest(backup) != original or digest(JAR) != original:
                raise RuntimeError('Installed server changed during backup')
            new = digest(candidate)
            os.replace(candidate, JAR)
            if digest(JAR) != new:
                raise RuntimeError('Installed jar differs from candidate')
            print('Installed', new, 'backup', backup)
        elif not candidate:
            print('Already installed')


if __name__ == '__main__':
    main()

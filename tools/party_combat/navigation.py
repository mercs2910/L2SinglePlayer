"""Exercise combat movement on the installed Cruma and Elven Ruins maps without starting a server."""
import argparse
import os
from pathlib import Path
import runpy
import shutil
import subprocess as sp
import tempfile
from xml.etree import ElementTree

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
JDK = ROOT / 'tools/jdk-27/bin'
GAME = ROOT / 'server/game'
LIB = ROOT / 'server/libs'
TEST = 'org.l2jmobius.gameserver.aibots.CombatNavigationTest'
GATE = """<?xml version="1.0" encoding="UTF-8"?>
<list xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:noNamespaceSchemaLocation="xsd/Doors.xsd">
    <door id="20210001" name="Test Gate" open_method="1" height="300" baseHpMax="10000"
        basePDef="644" baseMDef="518" pos="11900,116900,-12080" node1="11896,115900" node2="11904,115900"
        node3="11904,117900" node4="11896,117900" nodeZ="-12100" />
</list>
"""


def verify(runtime, overlays=()):
    cp = os.pathsep.join(str(p.resolve()) for p in (*overlays, runtime, LIB / '*'))
    with tempfile.TemporaryDirectory(prefix='combat-navigation-') as temp:
        work = Path(temp)
        (work / '.navigation-test').touch()
        for name in ('config/GeoEngine.ini', 'config/Threads.ini', 'config/Player.ini', 'config/Custom/AutoPlay.ini',
                     'config/Custom/AdenElites.ini', 'config/Custom/ClassBalance.ini', 'data/stats/statBonus.xml',
                     'data/stats/hitConditionBonus.xml', 'data/FenceData.xml', 'data/geodata/20_21.l2j', 'data/geodata/21_25.l2j',
                     *(f'data/zones/{zone}.xml' for zone in ('custom_town', 'water', 'custom_water', 'peace', 'gm_room'))):
            (work / name).parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(GAME / name, work / name)
        for folder in ('data/xsd', 'data/stats/players', 'data/stats/items', 'data/stats/skills'):
            shutil.copytree(GAME / folder, work / folder)
        (work / 'data/Doors.xml').write_text(GATE, encoding='utf-8')
        spawns = ElementTree.parse(GAME / 'data/spawns/Others/21_25.xml')
        centres = [' '.join(n.attrib[axis] for axis in ('x', 'y', 'z'))
                   for n in spawns.iter('npc') if n.get('id') == '20117']
        (work / 'dre-vanul.txt').write_text('\n'.join(centres), encoding='utf-8')
        # The same isolated object-id allocator as the crew tests. No login, saved characters or DB configuration.
        stub = work / 'IdManager.java'
        stub.write_text(runpy.run_path(str(HERE.parent / 'crew_test/run_orders.py'))['IDS'], encoding='utf-8')
        handlers = GAME / 'data/scripts/handlers'
        sources = (stub, handlers / 'EffectMasterHandler.java', *sorted((handlers / 'skill/effects').glob('*.java')),
                   handlers / 'actions/click/NpcClick.java', handlers / 'skill/targets/One.java', HERE / 'CombatNavigationTest.java')
        sp.run([JDK / 'javac', '-proc:none', '-nowarn', '-encoding', 'UTF-8', '-cp', cp, '-d', work, *sources],
               check=True, cwd=work)
        result = sp.run([JDK / 'java', '-ea', '-Xmx1200m', '-Djava.awt.headless=true', f'-Duser.home={work}',
                         '-cp', str(work) + os.pathsep + cp, TEST], cwd=work, capture_output=True, text=True, timeout=100,
                        env={'L2_LOCAL_ONLY': '1', 'PATH': os.environ['PATH']})
        print(result.stdout, end='', flush=True)
        if result.returncode or 'Exception in thread' in result.stderr or 'Problem updating position' in result.stderr:
            print(result.stderr[-3500:])
            raise RuntimeError('Combat navigation test failed')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path, default=LIB / 'GameServer.jar')
    parser.add_argument('--overlay', type=Path, action='append', default=[])
    args = parser.parse_args()
    verify(args.jar, args.overlay)

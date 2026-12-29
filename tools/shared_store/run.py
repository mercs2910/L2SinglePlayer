"""Shared stock integration checks in two fresh JVMs sharing one private MariaDB."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

base = Path(__file__).resolve().parent
sys.dont_write_bytecode = True
arena_dir = base.parent / 'party_combat'
sys.path.insert(0, str(arena_dir))
import arena

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--classpath', action='append', type=Path, default=[], help='candidate server jar or class folder, before installed libraries')
mode = parser.add_mutually_exclusive_group()
mode.add_argument('--transfers', action='store_true', help='test captain and crew handovers across two isolated JVMs')
mode.add_argument('--fixture', action='store_true', help='test the isolated database and fixtures, without calling any shared stock code')
parser.add_argument('--samples', type=Path, help='optional directory for captured LVCrew JSON packets')
options = parser.parse_args()
for path in options.classpath:
    if not path.is_file() and not path.is_dir():
        parser.error(f'{path} missing')
samples = options.samples.resolve() if options.samples else ''
if samples and not options.fixture:
    samples.mkdir(parents=True, exist_ok=True)
args = argparse.Namespace(contracts=False, classpath=options.classpath, source_buffs=False,
                          spoiler=None, smith=False, family=None, combined=False, parallel=False,
                          jev=False, strict=False, timeout=180, scenario=['seed'], logs=None)
arena.HERE = base
class IsolatedRunner:
    """Keep arena.py's database alive for a second, clean Java process."""
    def __getattr__(self, name):
        return getattr(subprocess, name)

    def run(self, cmd, **kwargs):
        if cmd[0] == arena.JDK / 'javac':
            cmd = [cmd[0], '-J-Djava.io.tmpdir=' + str(work), *cmd[1:]]
            if options.transfers:
                cmd += [base / 'QuickTransferChecks.java']
            elif not options.fixture:
                cmd += [base / name for name in (
                    'RecipeCounterChecks.java', 'RecipeQuestChecks.java', 'DinnQuestChecks.java', 'RecipeSourceChecks.java',
                    'ForgeCatalogChecks.java', 'ForgeTravelChecks.java', 'ForgeOrderChecks.java',
                    'StoreChecks.java', 'ShotMarketChecks.java', 'SpoilTripChecks.java', 'ArtisanBookChecks.java',
                    'NoticeChecks.java', 'DropNoticeChecks.java', 'TuitionChecks.java',
                    'FateChecks.java', 'GuildsmanChecks.java', 'MaestroChecks.java', 'ProsperityChecks.java', 'TrialSummonsChecks.java', 'ChallengerChecks.java',
                    'ArtisanRouteChecks.java', 'ArtisanRecipeChecks.java', 'ArtisanOrderChecks.java', 'ArtisanQuestChecks.java', 'ArtisanGearChecks.java',
                )]
        if cmd[0] != arena.JDK / 'java':
            return subprocess.run(cmd, **kwargs)
        game = kwargs['cwd']
        assert game == work / 'game' and (game / '.combat-arena').is_file()
        assert (game / 'data/aibots/active.txt').read_text() == ''
        cfg = (game / 'config/Database.ini').read_text()
        assert re.search(r'^URL = jdbc:mysql://127\.0\.0\.1:\d+/arena\?', cfg, re.M)
        assert kwargs['env']['L2_LOCAL_ONLY'] == '1' and kwargs['env']['HOME'] == str(work)
        cmd = [cmd[0], f'-Djava.io.tmpdir={work}', f'-Dprobe.samples={samples}', f'-Dprobe.transfers={str(options.transfers).lower()}', f'-Dprobe.fixture={str(options.fixture).lower()}', *cmd[1:]]
        for phase in ('seed', 'restore'):
            print(f'PROBE {phase} isolated JVM', flush=True)
            result = subprocess.run([*cmd[:-1], phase], **kwargs)
            if result.returncode:
                return result
        print('PROBE PASSED both JVMs', flush=True)
        return result

arena.sp = IsolatedRunner()
with tempfile.TemporaryDirectory(prefix='lab-', dir=base) as directory:
    work = Path(directory)
    os.environ['TMPDIR'] = str(work)
    sys.exit(arena.run(args, work))

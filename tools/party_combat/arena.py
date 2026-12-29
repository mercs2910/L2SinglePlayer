#!/usr/bin/env python3
"""Exercise the actual Interlude server on a throwaway database, never the player's world."""
import argparse
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess as sp
import sys
import tempfile
import time

from families import FAMILIES, foreign

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SERVER = ROOT / 'server'
JDK = ROOT / 'tools/jdk-27/bin'
SPOILER = {'checks': 'SpoilerChecks', 'fight': 'SpoilerArena'}


def free_port():
    with socket.socket() as probe:
        probe.bind(('127.0.0.1', 0))
        return probe.getsockname()[1]


def configure(path, **settings):
    body = path.read_text(encoding='utf-8-sig')
    for key, value in settings.items():
        body, n = re.subn(rf'(?im)^{re.escape(key)}[ \t]*=.*$', f'{key} = {value}', body)
        if n != 1:
            raise RuntimeError(f'{path}: expected exactly one {key}, found {n}')
    path.write_text(body, encoding='utf-8')


def prepare(game, db_port, password):
    source = SERVER / 'game'
    (game / 'log').mkdir(parents=True)
    (game / 'saves').mkdir()
    for name in ('log.cfg', 'console.cfg'):
        shutil.copyfile(source / name, game / name)
    shutil.copytree(source / 'config', game / 'config', ignore=shutil.ignore_patterns('hexid.txt', 'Database.ini'))
    # Build the fixture's private connection from scratch. Never copy the installed database credentials.
    (game / 'config/Database.ini').write_text(
        f'URL = jdbc:mysql://127.0.0.1:{db_port}/arena?useUnicode=true&characterEncoding=utf-8&allowPublicKeyRetrieval=true&useSSL=false&connectTimeout=3000\n'
        f'Login = arena\nPassword = {password}\nBackupDatabase = False\n', encoding='utf-8')
    configure(game / 'config/Server.ini', LoginHost='127.0.0.1', LoginPort=free_port(),
              GameserverPort=free_port(), GameserverHostname='127.0.0.1')
    bots = game / 'data/aibots'
    bots.mkdir(parents=True)
    for item in (source / 'data').iterdir():
        if item.name == 'aibots':
            continue
        if sys.platform == 'darwin':
            # APFS clones are private on write.
            sp.run(['cp', '-cR', item, game / 'data' / item.name], check=True)
        elif item.is_dir():
            shutil.copytree(item, game / 'data' / item.name)
        else:
            shutil.copyfile(item, game / 'data' / item.name)
    # Hold the pull composition constant while retaining maps, movement and combat AI.
    for zone in ('Others/20_21', 'Aden/TowerOfInsolence', 'Giran/AntharasLair'):
        path = game / f'data/spawns/{zone}.xml'
        original = path.read_text()
        new = original.replace('<list enabled="true"', '<list enabled="false"', 1)
        assert original != new
        path.write_text(new)
    shutil.copytree(source / 'data/aibots/kb', bots / 'kb')
    for name in ('life.ini', 'debug.ini'):
        shutil.copyfile(source / 'data/aibots' / name, bots / name)
    configure(bots / 'life.ini', MapPort=0, CloudEnabled='False', LifeUrl='',
              ChatUrl=f'http://127.0.0.1:{free_port()}')
    (bots / 'agent.ini').write_text('WebSearch = False\nMaxLookups = 0\n')
    (bots / 'active.txt').write_text('')
    (game / '.combat-arena').write_text('isolated\n')


def run(args, work):
    datadir = work / 'db'
    sock = work / 'mysql.sock'
    port = free_port()
    password = secrets.token_hex(16)
    game = work / 'game'
    sql = ['mariadb', '--no-defaults', '--protocol=socket', f'--socket={sock}']
    sp.run(['mariadb-install-db', '--no-defaults', f'--datadir={datadir}', f'--tmpdir={work}',
            '--auth-root-authentication-method=socket', '--skip-test-db'], stdout=sp.DEVNULL, check=True)
    with (work / 'mysql.log').open('wb') as log:
        db = sp.Popen(['mariadbd', '--no-defaults', f'--datadir={datadir}', f'--socket={sock}',
                       f'--pid-file={work}/mysql.pid', '--bind-address=127.0.0.1', f'--port={port}',
                       '--skip-name-resolve', '--innodb-buffer-pool-size=64M'], stdout=log, stderr=log)
    try:
        for _ in range(100):
            if db.poll() is not None:
                raise RuntimeError((work / 'mysql.log').read_text()[-1000:])
            if sock.exists() and sp.run(sql + ['-e', 'SELECT 1'], stdout=sp.DEVNULL, stderr=sp.DEVNULL).returncode == 0:
                break
            time.sleep(.1)
        else:
            raise RuntimeError('Private MariaDB startup failed')
        schema = f"""CREATE DATABASE arena CHARACTER SET utf8mb4;
        CREATE USER 'arena'@'127.0.0.1' IDENTIFIED BY '{password}';
        GRANT ALL ON arena.* TO 'arena'@'127.0.0.1'; USE arena;\n""".encode()
        tables = sorted((SERVER / 'db_installer/sql/game').glob('*.sql'))
        assert len(tables) > 80
        sp.run(sql, input=schema + b'\n'.join(p.read_bytes() for p in tables), check=True)
        prepare(game, port, password)
        if args.source_buffs:
            stats = ROOT / 'src/datapack/stats'
            for source in stats.rglob('*.xml'):
                if foreign(args.family, source):
                    continue
                dest = game / 'data/stats' / source.relative_to(stats)
                dest.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(source, dest)
            for name in ('class_combat.json', 'class_gear.json', 'class_tactics.json'):
                shutil.copyfile(ROOT / 'kb' / name, game / 'data/aibots/kb' / name)
        jars = [str(Path(path).resolve()) for path in args.classpath]
        jars.append(str(SERVER / 'libs/*'))
        classpath = os.pathsep.join(jars)
        checks = [HERE / 'CombatChecks.java'] if args.contracts else []
        if args.combined or args.smith or args.family or args.spoiler == 'checks':
            checks.extend(sorted((HERE.parent / 'combined_buffs').glob('*Checks.java')))
        if args.spoiler:
            checks.append(HERE.parent / 'spoiler' / f'{SPOILER[args.spoiler]}.java')
        if args.family:
            checks.append(HERE.parent / 'spoiler/SpoilerChecks.java')
            checks.extend(sorted((HERE.parent / args.family).glob('*Checks.java')))
        if args.smith:
            checks.extend((HERE.parent / 'spoiler/SpoilerChecks.java', HERE.parent / 'smith/SmithChecks.java'))
        sp.run([JDK / 'javac', '-g', '-proc:none', '-encoding', 'UTF-8', '-cp', classpath,
                '-d', work / 'classes', HERE / 'CombatArena.java', *checks], check=True)
        env = {k: v for k, v in os.environ.items() if k in ('PATH', 'USER', 'LANG', 'TMPDIR', 'LC_ALL')}
        env.update(HOME=str(work), L2_LOCAL_ONLY='1')
        extra = ['-Dtest.contracts=true'] if args.contracts else []
        if args.jev:
            config = Path.home() / '.config/echoes-of-aden'
            if not (config / 'jev.key').is_file():
                raise RuntimeError('A game credential is required for --jev')
            # Reuse the real daily spend ledger. No copied credentials or player data in the lab.
            (work / '.config').mkdir()
            (work / '.config/echoes-of-aden').symlink_to(config, target_is_directory=True)
            del env['L2_LOCAL_ONLY']
            extra = ['-Dl2.jev.callsPerHour=5', '-Dtest.jev=true']
        if args.parallel:
            extra.append('-Dtest.parallel=true')
        if args.strict:
            extra.append('-Dtest.strict=true')
        result = sp.run([JDK / 'java', *extra, '-Xms512m', '-Xmx3g', '-Djava.awt.headless=true',
                         '-Dfile.encoding=UTF-8', '-Djava.util.logging.manager=org.l2jmobius.log.ServerLogManager',
                         '-Dorg.slf4j.simpleLogger.log.com.zaxxer.hikari=warn', f'-Duser.home={work}',
                         f'-Dl2.mac.home={work}', f'-Dl2.mac.claude={work}/disabled', f'-Dl2.mac.codex={work}/disabled',
                         '-cp', str(work / 'classes') + os.pathsep + classpath,
                         'org.l2jmobius.gameserver.aibots.' + ('CombinedChecks' if args.combined else 'SmithChecks' if args.smith else FAMILIES[args.family][0][2:] + 'Checks' if args.family else SPOILER.get(args.spoiler, 'CombatArena')),
                         *args.scenario],
                        cwd=game, env=env, timeout=args.timeout)
        if args.logs:
            shutil.copytree(game / 'log', Path(args.logs).resolve(), dirs_exist_ok=True)
        return result.returncode
    finally:
        if db.poll() is None:
            db.terminate()
            try:
                db.wait(timeout=10)
            except sp.TimeoutExpired:
                db.kill()
                db.wait()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--classpath', action='append', default=[], help='override jar or directory, first wins')
    parser.add_argument('--logs')
    parser.add_argument('--strict', action='store_true', help='require a clear, no deaths, shared control cap and 90 percent focus')
    parser.add_argument('--source-buffs', action='store_true', help='test new buff XML and combat profiles in the disposable copy before installation')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--combined', action='store_true', help='check skill books, shortcuts, buffs, rhythms and tanks with real characters')
    mode.add_argument('--spoiler', choices=SPOILER, help='check the skills of the spoiler, or measure one in a party of nine at 61 and 78')
    mode.add_argument('--smith', action='store_true', help='check the skills of the smith and his golem')
    mode.add_argument('--family', choices=FAMILIES, help='check the own skills of one group of professions, without the others')
    mode.add_argument('--parallel', action='store_true', help='three real parties simultaneously in the same world')
    mode.add_argument('--contracts', action='store_true', help='check callbacks, crew handover and a real summon on Cruma 1')
    mode.add_argument('--jev', action='store_true', help='opt in to up to five paid decisions for synthetic fights')
    parser.add_argument('--timeout', type=int, default=900)
    parser.add_argument('room', nargs='?', default='all', choices=('all', 'high', 'Cruma', 'ToI', 'LoA'))
    parser.add_argument('party', nargs='?', default='full', choices=(
        'full', 'fullb', 'fullbudget', 'fullsplit', 'fullmagic', 'fullmagicb', 'field', 'crew', 'crewb',
        'crewmagic', 'crewmagicb', 'crewrescue', 'solo', 'mixed', 'tank', 'magic'))
    parser.add_argument('rounds', nargs='?', type=int, default=1)
    options = parser.parse_args()
    if options.rounds < 1 or options.timeout < 1:
        parser.error('rounds and timeout must be positive')
    options.scenario = ['Cruma', 'crew'] if options.contracts else [options.room, options.party, str(options.rounds)]
    with tempfile.TemporaryDirectory(prefix='l2p-', dir='/tmp') as directory:
        sys.exit(run(options, Path(directory)))

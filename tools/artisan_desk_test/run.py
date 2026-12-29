"""Run the artisan desk across a server restart against a temporary MariaDB."""
import argparse
import os
from pathlib import Path
import subprocess
import sys
import tempfile

HERE = Path(__file__).resolve().parent
SHARED = HERE.parent / "shared_store"
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE.parent / "party_combat"))
import arena


class Runner:
    """Reuse the shared store's existing mock client, world, packet and restart fixture."""

    def __init__(self, work, legacy, samples):
        self.work = work
        self.legacy = legacy
        self.samples = samples

    def __getattr__(self, name):
        return getattr(subprocess, name)

    def run(self, cmd, **kwargs):
        if cmd[0] == arena.JDK / "javac":
            cmd = [cmd[0], "-J-Djava.io.tmpdir=" + str(self.work), *cmd[1:],
                   HERE / "ArtisanDeskChecks.java", *sorted(SHARED.glob("*Checks.java"))]
        if cmd[0] != arena.JDK / "java":
            return subprocess.run(cmd, **kwargs)
        game = kwargs["cwd"]
        assert game == self.work / "game" and (game / ".combat-arena").is_file()
        assert (game / "data/aibots/active.txt").read_text() == ""
        assert kwargs["env"]["L2_LOCAL_ONLY"] == "1" and kwargs["env"]["HOME"] == str(self.work)
        cmd = [cmd[0], f"-Djava.io.tmpdir={self.work}", f"-Dprobe.samples={self.samples}", *cmd[1:-1]]
        phases = ("legacy", "upgrade", "restore") if self.legacy else ("seed", "restore")
        for phase in phases:
            print(f"ARTISANS {phase} in a fresh JVM", flush=True)
            launch = [cmd[0], f"-Dprobe.{phase}=true", *cmd[1:], "seed" if phase in ("legacy", "seed") else "restore"]
            if phase == "legacy":
                cp = launch.index("-cp") + 1
                launch[cp] = os.pathsep.join([str(self.work / "classes"), str(self.legacy), str(arena.SERVER / "libs/*")])
            result = subprocess.run(launch, **kwargs)
            if result.returncode:
                return result
        print(f"ARTISAN DESK PASSED {len(phases)} JVMs", flush=True)
        return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("work", type=Path, help="short path for the private database socket")
    parser.add_argument("--classpath", type=Path, action="append", default=[], help="candidate jar(s), first wins")
    parser.add_argument("--upgrade-from", type=Path, help="seed with a previous GameServer.jar before the candidate")
    parser.add_argument("--samples", type=Path, help="directory for example LVCrew responses")
    options = parser.parse_args()
    for path in options.classpath:
        if not path.is_file() and not path.is_dir():
            parser.error(f"Missing candidate: {path}")
    if options.upgrade_from and not options.upgrade_from.is_file():
        parser.error(f"Missing previous server: {options.upgrade_from}")
    samples = options.samples.resolve() if options.samples else ""
    if samples:
        samples.mkdir(parents=True, exist_ok=True)
    parent = options.work.resolve()
    parent.mkdir(parents=True, exist_ok=True)
    args = argparse.Namespace(contracts=False, classpath=options.classpath, source_buffs=False,
                              spoiler=None, smith=False, family=None, combined=False, parallel=False,
                              jev=False, strict=False, timeout=180, scenario=["seed"], logs=None)
    with tempfile.TemporaryDirectory(prefix="a-", dir=parent) as tmp:
        work = Path(tmp)
        if len(os.fsencode(work / "mysql.sock")) > 100:
            parser.error("Choose a shorter work path for the MariaDB socket")
        os.environ["TMPDIR"] = str(work)
        # Use a temporary fixture copy and save the post-upgrade state for one additional restart.
        source = (SHARED / "CombatArena.java").read_text(encoding="utf-8")
        selector = 'Boolean.getBoolean("probe.transfers")?"QuickTransferChecks":"StoreChecks"'
        save = "if(!restore){\n            for(var p:List.of(captain,smith,archer,member,outsider))"
        if source.count(selector) != 1 or source.count(save) != 1:
            raise RuntimeError("Update the isolated suite selector for the current shared-store fixture")
        source = source.replace(save, save.replace("!restore", '!restore || Boolean.getBoolean("probe.upgrade")'))
        (work / "CombatArena.java").write_text(source.replace(selector, '"ArtisanDeskChecks"'), encoding="utf-8")
        arena.HERE = work
        arena.sp = Runner(work, options.upgrade_from and options.upgrade_from.resolve(), samples)
        return arena.run(args, work)


if __name__ == "__main__":
    sys.exit(main())

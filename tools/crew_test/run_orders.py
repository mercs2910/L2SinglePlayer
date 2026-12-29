"""Run the order handlers in a temporary world without a server, database or live saves."""
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
JDK = ROOT / "tools/jdk-27/bin"
LIB = ROOT / "server/libs/*"
PACKAGE = "org.l2jmobius.gameserver.aibots."
# The ordinary IdManager allocates NPC object ids via the database.
IDS = """package org.l2jmobius.gameserver.managers;
public class IdManager {
    private static final IdManager INSTANCE = new IdManager();
    private int next = 100000000;
    public static IdManager getInstance() { return INSTANCE; }
    public int getNextId() { return next++; }
}
"""


def main():
    with TemporaryDirectory(prefix="crew-orders-") as directory:
        work = Path(directory)
        (work / "isolated-crew-orders").touch()
        stats = work / "data/stats"
        source = ROOT / "server/game/data/stats"
        shutil.copytree(source / "players", stats / "players")
        shutil.copyfile(source / "statBonus.xml", stats / "statBonus.xml")
        stub = work / "IdManager.java"
        stub.write_text(IDS, encoding="utf-8")
        sources = sorted((ROOT / "src/aibots").glob("*.java"))
        tests = ("CrewOrdersTest", "CrewOrdersWorldTest")
        subprocess.run([JDK / "javac", "-proc:none", "-encoding", "UTF-8", "-cp", LIB, "-d", work,
                        *sources, *(HERE / f"{name}.java" for name in tests)], cwd=work, check=True)
        subprocess.run([JDK / "javac", "-proc:none", "-d", work, stub], cwd=work, check=True)
        for name in tests:
            result = subprocess.run([JDK / "java", "-ea", "-cp", f"{work}{os.pathsep}{LIB}", PACKAGE + name],
                                    cwd=work, capture_output=True, text=True, timeout=50)
            if result.returncode:
                print(result.stderr[-5000:])
                result.check_returncode()
            print(result.stdout, end="")


if __name__ == "__main__":
    main()

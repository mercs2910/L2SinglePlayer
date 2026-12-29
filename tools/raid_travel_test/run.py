"""Exercise the raid landing search against installed geodata without a server or database."""
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
JDK = ROOT / "tools/jdk-27/bin"
LIBS = ROOT / "server/libs/*"
GAME = ROOT / "server/game"
SPAWNS = ROOT / "L2J_Mobius/L2J_Mobius_CT_0_Interlude/dist/db_installer/sql/game/raidboss_spawnlist.sql"


def main():
    with TemporaryDirectory(prefix="raid-travel-") as tmp:
        work = Path(tmp)
        (work / "config").mkdir()
        shutil.copyfile(GAME / "config/GeoEngine.ini", work / "config/GeoEngine.ini")
        subprocess.run(
            [JDK / "javac", "-proc:none", "-encoding", "UTF-8", "-cp", LIBS, "-d", work,
             ROOT / "src/aibots/AiGoals.java", ROOT / "src/aibots/AiPanel.java", ROOT / "src/aibots/AiRaidTravel.java", HERE / "RaidTravelTest.java"],
            cwd=work, check=True,
        )
        subprocess.run(
            [JDK / "java", "-Xmx2g", "-ea", "-cp", f"{work}{os.pathsep}{LIBS}",
             "org.l2jmobius.gameserver.aibots.RaidTravelTest", GAME / "data/geodata", SPAWNS],
            cwd=work, check=True, timeout=90,
        )


if __name__ == "__main__":
    main()

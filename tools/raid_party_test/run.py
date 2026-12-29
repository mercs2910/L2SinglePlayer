"""Run the raid trip with real actors and terrain in a disposable world, no database."""
import os
from pathlib import Path
import runpy
import shutil
import subprocess
from tempfile import TemporaryDirectory


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
GAME = ROOT / "server/game"
JDK = ROOT / "tools/jdk-27/bin"
LIBS = ROOT / "server/libs/*"
CREW = ROOT / "tools/crew_test"
# No connection pool, production configuration, database reads or writes in this process.
DB = """package org.l2jmobius.commons.database;
public class DatabaseFactory {
    public static java.sql.Connection getConnection() throws java.sql.SQLException {
        throw new java.sql.SQLException("No database in the raid travel fixture");
    }
}
"""


def main():
    with TemporaryDirectory(prefix="raid-party-") as folder:
        work = Path(folder)
        (work / "isolated-raid-party").touch()
        stats = work / "data/stats"
        shutil.copytree(GAME / "data/stats/players", stats / "players")
        shutil.copyfile(GAME / "data/stats/statBonus.xml", stats / "statBonus.xml")
        (work / "data/geodata").mkdir()
        shutil.copyfile(GAME / "data/geodata/18_22.l2j", work / "data/geodata/18_22.l2j")
        (work / "data/zones").mkdir()
        (work / "data/zones/test.xml").write_text("""<list enabled="true">
          <zone name="closed" type="NoSummonFriendZone" id="123" shape="Cuboid" minZ="-3600" maxZ="-2000">
            <node X="-58000" Y="143000" /><node X="-57500" Y="143500" />
          </zone></list>""")
        (work / "config").mkdir()
        shutil.copyfile(GAME / "config/GeoEngine.ini", work / "config/GeoEngine.ini")
        (work / "IdManager.java").write_text(runpy.run_path(CREW / "run_orders.py")["IDS"])
        (work / "DatabaseFactory.java").write_text(DB)
        compile_java = [JDK / "javac", "-proc:none", "-encoding", "UTF-8", "-cp", LIBS, "-d", work]
        subprocess.run([*compile_java, CREW / "CrewOrdersWorldTest.java", ROOT / "src/aibots/AiGoals.java", ROOT / "src/aibots/AiPanel.java",
                        ROOT / "src/aibots/AiRaidTravel.java", HERE / "RaidPartyTest.java"], cwd=work, check=True)
        subprocess.run([*compile_java, "IdManager.java", "DatabaseFactory.java"], cwd=work, check=True)
        result = subprocess.run([JDK / "java", "-ea", "-cp", f"{work}{os.pathsep}{LIBS}",
                                 "org.l2jmobius.gameserver.aibots.RaidPartyTest"],
                                cwd=work, capture_output=True, text=True, timeout=45)
        if result.returncode:
            print(result.stderr[-4500:])
            result.check_returncode()
        print(result.stdout, end="")


if __name__ == "__main__":
    main()

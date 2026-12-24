"""Exercise installed GameServer classes in an isolated JVM without accounts, a world or a database."""
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse
import shutil
import subprocess
import xml.etree.ElementTree as ET

from elites import ELITE, HERE, PATHS, PREPARE, QUERY, patch
from install import JDK, LIB

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--packets", type=Path, help="Export NPC_INFO and ledger packets for the Rust client render test")
options = parser.parse_args()

sources = tuple(path.read_text() for path in PATHS)
assert patch(*sources) == sources, "Run elites.py first"
assert ELITE.read_text() == (HERE / ELITE.name).read_text()
actor, spawn, data, stat, status, packet, cmd, template = sources
assert template.count("AdenElite.chanceMultiplier(") == 3
assert spawn.index("setChampion(true)") < spawn.index(PREPARE) < spawn.index("npc.setCurrentHpMp(") < spawn.index("npc.spawnMe(")
assert data.index("markAdenWorldSpawn()") < data.index("return spawnDat;")
assert actor.index("super.doDie(killer)") < actor.index("_adenElite.credit(player)")
assert actor.index("drop = _adenElite.loot(drop)") < actor.index("player.doAutoLoot(this, drop);", actor.index("drop = _adenElite.loot(drop)"))
assert cmd.count(QUERY) == 1 and "AdenElite.of(_npc).title(_title)" in packet

# Substitute only the database-backed object ID allocator. Creature, Monster, NpcStat,
# AttackableStatus, XP sharing and the elite rules come from the installed jar.
allocator = """
package org.l2jmobius.gameserver.managers;
public class IdManager {
    private static final IdManager MANAGER = new IdManager();
    private int next = 100000000;
    public static IdManager getInstance() { return MANAGER; }
    public int getNextId() { return next++; }
}
"""
# Exercise the same credit and reply code with in-memory variables, without
# constructing a database-backed Player. The packet writer below is the real one.
ledger = '''
package org.l2jmobius.gameserver.entity.actor;
import java.nio.file.*;
import org.l2jmobius.commons.network.buffer.WriteBuffer;
import org.l2jmobius.commons.network.pool.ResourcePool;
import org.l2jmobius.gameserver.network.serverpackets.CreatureSay;
import org.l2jmobius.gameserver.util.StatSet;
class CheckLedger {
    boolean online = true, allowed = true;
    final StatSet vars = new StatSet();
    CreatureSay reply;
    CheckLedger getClient() { return online ? this : null; }
    CheckLedger getFloodProtectors() { return this; }
    boolean canUseServerBypass() { return allowed; }
    StatSet getVariables() { return vars; }
    void sendPacket(CreatureSay packet) { reply = packet; }
    void query(String _command) {
        final var player = this;
''' + QUERY + '''
    }
    public static void main(String[] args) throws Exception {
        var first = new CheckLedger();
        var second = new CheckLedger();
        first.online = false;
        AdenElite.GUARDIAN.credit(first);
        first.online = true;
        AdenElite.NONE.credit(first);
        AdenElite.GUARDIAN.credit(null);
        for (int i = 0; i < 17; i++) AdenElite.GUARDIAN.credit(first);
        for (int i = 0; i < 9; i++) AdenElite.BERSERKER.credit(first);
        for (int i = 0; i < 5; i++) AdenElite.PHOENIX.credit(first);
        AdenElite.ASH.credit(first);
        assert AdenElite.ledger(first).equals("4 12 85 17 9 6");
        assert AdenElite.ledger(second).equals("4 12 85 0 0 0");
        first.allowed = false;
        first.query("lv_elites");
        assert first.reply == null;
        first.allowed = true;
        first.query("lv_elites 9");
        assert first.reply == null;
        first.query("lv_elites");
        final WriteBuffer out = new WriteBuffer(new ResourcePool(), CreatureSay.class);
        first.reply.writeImpl(null, out);
        out.mark();
        Files.write(Path.of("ledger.say"), out.toByteArray());
        out.releaseResources();
        System.out.println("Character-specific elite credit, bypass validation and ledger packet OK");
    }
}
'''
with TemporaryDirectory() as temp:
    work = Path(temp)
    # Neutral attributes keep the template's 500 HP exact for boundary hits.
    stats = work / "data/stats/statBonus.xml"
    stats.parent.mkdir(parents=True)
    stats.write_text("<list>" + "".join(f'<{name}><stat value="0" bonus="1"/></{name}>'
                     for name in ("STR", "INT", "CON", "MEN", "DEX", "WIT")) + "</list>")
    # Verify the sample odds against Interlude and load just the tested items.
    tables = LIB.parent / "game/data/stats"
    drake = ET.parse(tables / "npcs/20100-20199.xml").find("./npc[@id='20137']/dropLists")
    assert drake.find("./drop/group[@chance='15.4889']/item[@id='1864']").get("chance") == "53.8017"
    assert drake.find("./spoil/item[@id='2961']").get("chance") == "8.6853"
    items = ET.Element("list")
    for item_id in (57, 1864, 2961):
        low = item_id // 100 * 100
        source = ET.parse(tables / "items" / f"{low:05}-{low + 99:05}.xml")
        items.append(source.find(f"./item[@id='{item_id}']"))
    (stats.parent / "items").mkdir()
    ET.ElementTree(items).write(stats.parent / "items/elite.xml", encoding="utf-8")
    stub = work / "IdManager.java"
    stub.write_text(allocator)
    config = work / "config/Custom/AdenElites.ini"
    config.parent.mkdir(parents=True)
    subprocess.run([JDK / "javac", "-proc:none", "-cp", str(LIB / "*"), "-d", work, stub,
                    HERE / "CheckElites.java"], check=True, cwd=work)
    for frequency in (100, 0, 4):
        config.write_text(f"Frequency = {frequency}\nMinLevel = 12\nMaxLevel = 85\n")
        subprocess.run([JDK / "java", "-ea", "-cp", f"{work}:{LIB}/*", "CheckElites", str(frequency)],
                       check=True, cwd=work, timeout=30)
    ledger_test = work / ELITE.name
    ledger_test.write_text(ELITE.read_text().replace("Player player", "CheckLedger player"))
    driver = work / "CheckLedger.java"
    driver.write_text(ledger)
    subprocess.run([JDK / "javac", "-proc:none", "-cp", str(LIB / "*"), "-d", work, ledger_test, driver],
                   check=True, cwd=work)
    subprocess.run([JDK / "java", "-ea", "-cp", f"{work}:{LIB}/*",
                    "org.l2jmobius.gameserver.entity.actor.CheckLedger"], check=True, cwd=work, timeout=30)
    if options.packets:
        options.packets.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(work / "ledger.say", options.packets / "ledger.say")
        for kind in ("GUARDIAN", "BERSERKER", "PHOENIX", "ASH"):
            shutil.copyfile(work / f"{kind}.npc", options.packets / f"{kind}.npc")

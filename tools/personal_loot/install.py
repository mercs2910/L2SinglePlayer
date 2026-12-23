"""Install personal auto-loot into the local Interlude build. Run again after a core update."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[2]
LIB = ROOT / "server/libs"
JAR = LIB / "GameServer.jar"
JDK = ROOT / "tools/jdk-27/bin"
PKG = Path("org/l2jmobius/gameserver")
SRC = ROOT / "L2J_Mobius/L2J_Mobius_CT_0_Interlude/java" / PKG
ACTOR = Path("entity/actor/Attackable.java")
COMMAND = Path("network/clientpackets/RequestBypassToServer.java")


def change(source, old, new):
    if new in source:
        return source
    if source.count(old) != 1:
        raise RuntimeError("Unexpected Interlude source, inspect " + old)
    return source.replace(old, new)


def patch(actor, command):
    # Only the player branch receives the override. Keep the actual owner,
    # party distribution, instant herbs, sweep list and forced drops unchanged.
    actor = change(actor, "CursedWeaponsManager.getInstance().checkDrop(this, player);", """CursedWeaponsManager.getInstance().checkDrop(this, player);

        final var lootParty = player.getParty();
        final Player lootLeader = lootParty == null ? null : lootParty.getLeader();
        final boolean personalLoot = player.getVariables().getBoolean("LineageVAutoLoot", false)
            || ((lootLeader != null) && (lootLeader != player) && lootLeader.getVariables().getBoolean("LineageVAutoLoot", false));""")
    old = "(!item.hasExImmediateEffect() && ((!_isRaid && PlayerConfig.AUTO_LOOT) || (_isRaid && PlayerConfig.AUTO_LOOT_RAIDS))) || (item.hasExImmediateEffect() && PlayerConfig.AUTO_LOOT_HERBS)"
    actor = change(actor, old, old.replace("((!_isRaid", "(personalLoot || (!_isRaid"))
    command = change(command, "boolean requiresBypassValidation = true;", """// Only these three exact personal commands have no NPC HTML origin.
        if ("lv_autoloot on".equals(_command) || "lv_autoloot off".equals(_command) || "lv_autoloot status".equals(_command))
        {
            if (!getClient().getFloodProtectors().canUseServerBypass())
            {
                return;
            }
            final var vars = player.getVariables();
            if (!"lv_autoloot status".equals(_command))
            {
                vars.set("LineageVAutoLoot", "lv_autoloot on".equals(_command));
            }
            final boolean enabled = vars.getBoolean("LineageVAutoLoot", false);
            player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
                org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "Автолут", enabled ? "Увімкнено" : "Вимкнено"));
            return;
        }

        boolean requiresBypassValidation = true;""")
    return actor, command


def build(folder, sources):
    subprocess.run([JDK / "javac", "-proc:none", "-g", "-encoding", "UTF-8", "-cp", str(LIB / "*"),
                    "-d", folder, *sources], check=True)
    return {p.relative_to(folder).as_posix(): p.read_bytes() for p in folder.rglob("*.class")}


def install(paths=(SRC / ACTOR, SRC / COMMAND), transform=patch):
    original = JAR.read_bytes()
    with tempfile.TemporaryDirectory(dir=LIB, prefix="loot-") as work:
        stage = Path(work)
        before = build(stage / "original", paths)
        with zipfile.ZipFile(JAR) as archive:
            for name, binary in before.items():
                if archive.read(name) != binary:
                    raise RuntimeError("Different installed version of " + name)
        patched = transform(*(path.read_text() for path in paths))
        if all(text == path.read_text() for path, text in zip(paths, patched)):
            print("Already installed")
            return
        sources = []
        for path, text in zip(paths, patched):
            src = stage / path.name
            newline = "\r\n" if b"\r\n" in path.read_bytes() else "\n"
            src.write_bytes(text.replace("\n", newline).encode())
            sources.append(src)
        after = build(stage / "classes", sources)
        if before.keys() != after.keys():
            raise RuntimeError("Unexpected generated classes")
        candidate = stage / JAR.name
        shutil.copy2(JAR, candidate)
        subprocess.run([JDK / "jar", "--update", "--file", candidate, "-C", stage / "classes", "."], check=True)
        with zipfile.ZipFile(candidate) as archive:
            if archive.testzip() or any(archive.read(k) != v for k,v in after.items()):
                raise RuntimeError("Archive verification failed")
        if JAR.read_bytes() != original:
            raise RuntimeError("Server changed during build")
        backup = Path(tempfile.mkdtemp(dir=LIB, prefix="backup_personal_loot_"))
        shutil.copy2(JAR, backup / JAR.name)
        for path, src in zip(paths, sources):
            shutil.copy2(path, backup / path.name)
            shutil.copyfile(src, path)
        os.replace(candidate, JAR)
        print("Installed. Backup:", backup)


if __name__ == "__main__":
    install()

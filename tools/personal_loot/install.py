"""Install personal auto-loot into the local Interlude build. Run again after a core update."""
from pathlib import Path
import os
import re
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
PLAYER = ACTOR.with_name("Player.java")
PARTY = Path("entity/groups/Party.java")
RULE = PARTY.with_name("PartyDistributionType.java")


def change(source, old, new):
    if new in source:
        return source
    if source.count(old) != 1:
        raise RuntimeError("Unexpected Interlude source, inspect " + old)
    return source.replace(old, new)


def patch(actor, command, player, party, rule):
    # Only the player branch receives the override. Keep the actual owner,
    # party distribution, sweep list and forced drops unchanged.
    actor = change(actor, "CursedWeaponsManager.getInstance().checkDrop(this, player);", """CursedWeaponsManager.getInstance().checkDrop(this, player);

        final var lootParty = player.getParty();
        final Player lootLeader = lootParty == null ? null : lootParty.getLeader();
        final boolean personalLoot = player.getVariables().getBoolean("LineageVAutoLoot", false)
            || ((lootLeader != null) && (lootLeader != player) && lootLeader.getVariables().getBoolean("LineageVAutoLoot", false));""")
    line = "lootLeader.getVariables().getBoolean(\"LineageVAutoLoot\", false));"
    actor = change(actor, line, line + """
        final boolean personalHerbs = player.getVariables().getBoolean("LineageVAutoHerbs", false)
            || ((lootLeader != null) && (lootLeader != player) && lootLeader.getVariables().getBoolean("LineageVAutoHerbs", false));""")
    # Before the next change: its text has to hold this one too, to stay repeatable.
    actor = change(actor, "(item.hasExImmediateEffect() && PlayerConfig.AUTO_LOOT_HERBS)", "(item.hasExImmediateEffect() && (personalHerbs || PlayerConfig.AUTO_LOOT_HERBS))")
    old = "(!item.hasExImmediateEffect() && ((!_isRaid && PlayerConfig.AUTO_LOOT) || (_isRaid && PlayerConfig.AUTO_LOOT_RAIDS))) || (item.hasExImmediateEffect() && (personalHerbs || PlayerConfig.AUTO_LOOT_HERBS))"
    actor = change(actor, old, old.replace("((!_isRaid", "(personalLoot || (!_isRaid"))
    # An earlier version of this block is replaced, not kept beside the new one.
    command = re.sub(r"// Only these (?:\w+ )?exact personal commands.*?(?=boolean requiresBypassValidation = true;)", "", command, flags=re.S)
    command = change(command, "boolean requiresBypassValidation = true;", """// Only these exact personal commands have no NPC HTML origin. The digit: the loot rule chosen in the client.
        if (_command.matches("lv_autoloot (status|(herbs )?(on|off))( [0-5])?"))
        {
            if (!getClient().getFloodProtectors().canUseServerBypass())
            {
                return;
            }
            final var vars = player.getVariables();
            if (!_command.startsWith("lv_autoloot status"))
            {
                vars.set(_command.contains(" herbs ") ? "LineageVAutoHerbs" : "LineageVAutoLoot", _command.contains(" on"));
                vars.saveNow(); // The store of a logout waits a minute: a stopped server loses it.
            }
            if (Character.isDigit(_command.charAt(_command.length() - 1)))
            {
                final var rule = org.l2jmobius.gameserver.entity.groups.PartyDistributionType.findById(_command.charAt(_command.length() - 1) - '0');
                player.setPartyDistributionType(rule);
                final var party = player.getParty();
                if ((party != null) && party.isLeader(player) && (party.getDistributionType() != rule))
                {
                    party.setDistributionType(rule);
                    party.broadcastToPartyMembersNewLeader(); // The party window shows the rule.
                }
            }
            final String state = "предмети " + (vars.getBoolean("LineageVAutoLoot", false) ? "увімкнено" : "вимкнено")
                + ", герби " + (vars.getBoolean("LineageVAutoHerbs", false) ? "увімкнено" : "вимкнено");
            player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
                org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "Автолут", state));
            return;
        }

        boolean requiresBypassValidation = true;""")
    player = change(player, """		if (isInParty() && !ItemData.getInstance().getTemplate(itemId).hasExImmediateEffect())
		{
			_party.distributeItem(this, itemId, itemCount, false, target);
		}
""", """		if (isInParty() && ItemData.getInstance().getTemplate(itemId).hasExImmediateEffect())
		{
			// Owner request 26.12: a herb works on everybody of the party near the monster.
			for (Player member : _party.getMembers())
			{
				if (!member.isDead() && ((member == this) || (target.calculateDistance3D(member) <= PlayerConfig.ALT_PARTY_RANGE)))
				{
					member.addItem(ItemProcessType.LOOT, itemId, itemCount, target, true);
				}
			}
		}
		else if (isInParty())
		{
			// The core names the leader for a monster beaten together; the finder is whoever hurt it most.
			Player finder = this;
			long most = 0;
			for (Player member : _party.getMembers())
			{
				final long damage = target.getAggroList().values().stream().filter(info -> info.getAttacker().asPlayer() == member).mapToLong(info -> info.getDamage()).sum();
				if ((damage > most) && (target.calculateDistance3D(member) <= PlayerConfig.ALT_PARTY_RANGE) && member.getInventory().validateCapacityByItemId(itemId))
				{
					finder = member;
					most = damage;
				}
			}
			_party.distributeItem(finder, itemId, itemCount, false, target);
		}
""")
    getter = """	public PartyDistributionType getDistributionType()
	{
		return _distributionType;
	}
"""
    party = change(party, getter, getter + """\t
	public void setDistributionType(PartyDistributionType type)
	{
		_distributionType = type;
	}
""")
    # Owner request 26.12: a sixth rule, everything (adena and spoil too) to the leader.
    rule = change(rule, "	BY_TURN_INCLUDING_SPOIL(4, 800);", "	BY_TURN_INCLUDING_SPOIL(4, 800),\n	LEADER(5, 487);")
    last = """			case BY_TURN_INCLUDING_SPOIL:
			{
				looter = getCheckedNextLooter(itemId, target);
				break;
			}
"""
    party = change(party, last, last + """			case LEADER:
			{
				looter = getLeader().getInventory().validateCapacityByItemId(itemId) ? getLeader() : null;
				break;
			}
""")
    share = "		// List to collect party members eligible to receive adena.\n"
    party = change(party, share, """		if ((_distributionType == PartyDistributionType.LEADER) && (adena > 0))
		{
			getLeader().addAdena(ItemProcessType.LOOT, adena, player, true);
			return;
		}
\t\t
""" + share)
    return actor, command, player, party, rule


def build(folder, sources):
    subprocess.run([JDK / "javac", "-proc:none", "-g", "-encoding", "UTF-8", "-cp", str(LIB / "*"),
                    "-d", folder, *sources], check=True)
    return {p.relative_to(folder).as_posix(): p.read_bytes() for p in folder.rglob("*.class")}


def install(paths=(SRC / ACTOR, SRC / COMMAND, SRC / PLAYER, SRC / PARTY, SRC / RULE), transform=patch, *, additions=()):
    """Compile and verify the original classes before replacing them.

    additions lists (new Java path under SRC, managed source text). Only those
    exact top-level classes may be added to a fresh installation.
    """
    paths = tuple(paths)
    targets = paths + tuple(path for path, _ in additions)
    existing = [path for path in targets if path.exists()]
    new_classes = {(PKG / path.relative_to(SRC)).with_suffix(".class").as_posix()
                   for path, _ in additions if not path.exists()}
    original = JAR.read_bytes()
    with tempfile.TemporaryDirectory(dir=LIB, prefix="loot-") as work:
        stage = Path(work)
        before = build(stage / "original", existing)
        with zipfile.ZipFile(JAR) as archive:
            if new_classes.intersection(archive.namelist()):
                raise RuntimeError("Installed class without matching source")
            for name, binary in before.items():
                if archive.read(name) != binary:
                    raise RuntimeError("Different installed version of " + name)
        patched = tuple(transform(*(path.read_text() for path in paths))) + tuple(text for _, text in additions)
        if len(patched) != len(targets):
            raise RuntimeError("Patch did not return one source for every target")
        if not new_classes and all(text == path.read_text() for path, text in zip(targets, patched)):
            print("Already installed")
            return
        sources = []
        for path, text in zip(targets, patched):
            src = stage / path.name
            newline = "\r\n" if path.exists() and b"\r\n" in path.read_bytes() else "\n"
            src.write_bytes(text.replace("\n", newline).encode())
            sources.append(src)
        after = build(stage / "classes", sources)
        if before.keys() | new_classes != after.keys():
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
        for path, src in zip(targets, sources):
            if path.exists():
                shutil.copy2(path, backup / path.name)
            shutil.copyfile(src, path)
        os.replace(candidate, JAR)
        print("Installed. Backup:", backup)


if __name__ == "__main__":
    install()

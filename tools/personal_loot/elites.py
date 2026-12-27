"""Install the Echoes of Aden elite encounters. No database migrations or service restarts."""
from pathlib import Path

from install import ACTOR, COMMAND, LIB, SRC, change, install

HERE = Path(__file__).resolve().parent
CONFIG = LIB.parent / "game/config/Custom/AdenElites.ini"
ELITE = SRC / "entity/actor/AdenElite.java"
PATHS = (SRC / ACTOR, SRC / "entity/spawns/Spawn.java", SRC / "data/xml/SpawnData.java",
         SRC / "entity/actor/stat/NpcStat.java", SRC / "entity/actor/status/AttackableStatus.java",
         SRC / "network/serverpackets/AbstractNpcInfo.java", SRC / COMMAND,
         SRC / "entity/actor/templates/NpcTemplate.java")

LIFE = """
    private volatile AdenElite _adenElite = AdenElite.NONE;

    public AdenElite adenElite()
    {
        return _adenElite;
    }

    public void prepareAdenLife(boolean worldSpawn)
    {
        final AdenElite before = _adenElite;
        _adenElite = worldSpawn ? AdenElite.roll(this) : AdenElite.NONE;
        if ((before != AdenElite.NONE) || (_adenElite != AdenElite.NONE))
        {
            initCharStatusUpdateValues();
        }
    }

    public void spendAdenRebirth()
    {
        _adenElite = AdenElite.ASH;
    }
"""

STATS = """
    @Override
    public int getMaxHp()
    {
        return AdenElite.of(getActiveChar()).maxHp(super.getMaxHp());
    }

    @Override
    public double getPAtk(Creature target)
    {
        return super.getPAtk(target) * AdenElite.of(getActiveChar()).attack(getActiveChar());
    }

    @Override
    public double getMAtk(Creature target, Skill skill)
    {
        return super.getMAtk(target, skill) * AdenElite.of(getActiveChar()).attack(getActiveChar());
    }

    @Override
    public double getPDef(Creature target)
    {
        return super.getPDef(target) * AdenElite.of(getActiveChar()).defence(getActiveChar());
    }

    @Override
    public double getMDef(Creature target, Skill skill)
    {
        return super.getMDef(target, skill) * AdenElite.of(getActiveChar()).defence(getActiveChar());
    }
"""

REBIRTH = """
    @Override
    public boolean setCurrentHp(double next, boolean broadcastPacket)
    {
        final Attackable mob = getActiveChar();
        if (AdenElite.of(mob) != AdenElite.PHOENIX)
        {
            return super.setCurrentHp(next, broadcastPacket);
        }

        final boolean spent;
        final boolean changed;
        // Use the same lock as CreatureStatus. Never revive a dead mob, never spend twice.
        synchronized (this)
        {
            final int max = mob.getMaxHp();
            spent = !mob.isDead() && mob.adenElite().rekindle(getCurrentHp(), next, max);
            if (spent)
            {
                mob.spendAdenRebirth();
                next += max * 0.25;
            }
            changed = super.setCurrentHp(next, false);
        }
        if (spent)
        {
            mob.broadcastInfo();
        }
        if (broadcastPacket && changed)
        {
            mob.broadcastStatusUpdate();
        }
        return changed;
    }
"""

QUERY = """
        if ("lv_elites".equals(_command))
        {
            if (getClient().getFloodProtectors().canUseServerBypass())
            {
                player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
                    org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "LVElites",
                    org.l2jmobius.gameserver.entity.actor.AdenElite.ledger(player)));
            }
            return;
        }
"""

WORLD_SPAWN = """
    // Explicit datapack provenance. Scripted summons and bounty leaders never opt in.
    private boolean _adenWorldSpawn;

    public void markAdenWorldSpawn()
    {
        _adenWorldSpawn = true;
    }
"""
PREPARE = """
        if (npc.isAttackable())
        {
            npc.asAttackable().prepareAdenLife(_adenWorldSpawn && _doRespawn && (_respawnMinDelay > 0));
        }
"""


def patch(actor, spawn, data, stat, status, packet, cmd, template):
    def after(source, marker, code):
        return change(source, marker, marker + code)

    actor = after(actor, "private boolean _champion = false;", LIFE)
    # During respawn the reused monster still holds its death coordinates.
    # spawnMe sends the new position and aura together once the monster is visible.
    actor = change(actor, "setTeam(champ ? Team.RED : Team.NONE);",
                   "setTeam(champ ? Team.RED : Team.NONE, isSpawned());")
    actor = after(actor, "_champion = champ;", """
        if (champ && (_adenElite != AdenElite.NONE))
        {
            prepareAdenLife(false);
            setCurrentHp(Math.min(getCurrentHp(), getMaxHp()));
        }""")
    actor = after(actor, "// Delayed notification.\n\t\tif (killer != null)\n\t\t{\n\t\t\tfinal Player player = killer.asPlayer();",
                  "\n            _adenElite.credit(player);")
    xp = "return new double[]\n\t\t{\n\t\t\txp,\n\t\t\tsp\n\t\t};"
    actor = change(actor, xp, "return new double[] { xp * _adenElite.reward(), sp * _adenElite.reward() };")
    actor = after(actor, "\n\t\t\tfor (ItemHolder drop : deathItems)\n\t\t\t{", "\n                drop = _adenElite.loot(drop);")

    # Resolve the native champion first, then roll the elite before both the HP reset
    # and the first packet. A reused NPC cannot carry a spent ability to a new life.
    spawn = after(spawn, "private boolean _doRespawn = true;", WORLD_SPAWN)
    if PREPARE not in spawn:
        start = spawn.index("\t\tif (npc.isAttackable())\n\t\t{\n\t\t\tnpc.asAttackable().setChampion(false);")
        end = spawn.index("\t\treturn npc;", start)
        champion = spawn[start:end]
        assert "setChampion(true);" in champion and "spawnMe(" not in champion
        spawn = spawn[:start] + spawn[end:]
        spawn = after(spawn, "npc.stopAllEffects();", "\n\n" + champion.rstrip() + "\n" + PREPARE)
    data = after(data, "final Spawn spawnDat = new Spawn(spawnInfo.getInt(\"npcTemplateid\"));",
                 "\n        spawnDat.markAdenWorldSpawn();")

    npc = "import org.l2jmobius.gameserver.entity.actor.Npc;"
    elite = "import org.l2jmobius.gameserver.entity.actor.AdenElite;"
    stat = after(stat, npc, "\n" + elite + """
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.mechanics.skill.Skill;""")
    stat = after(stat, "public class NpcStat extends CreatureStat\n{", STATS)
    status = after(status, "import org.l2jmobius.gameserver.entity.actor.Attackable;", "\n" + elite)
    status = after(status, "public class AttackableStatus extends NpcStatus\n{", REBIRTH)
    title = "buffer.writeString(_title);\n\t\t\tbuffer.writeInt(0); // Title color 0=client default"
    packet = change(packet, title, title.replace("(_title)", "(org.l2jmobius.gameserver.entity.actor.AdenElite.of(_npc).title(_title))"))
    marker = "\t\tfor (String possibleNonHtmlCommand : _possibleNonHtmlCommands)"
    cmd = change(cmd, marker, QUERY + marker)
    # Keep group membership, native caps, level penalties, player modifiers and
    # stack sizes intact. Boost before the special 1x group handling so a group
    # with a base rate of 1 uses the same independent rolls as other custom rates.
    template = after(template, "import org.l2jmobius.gameserver.entity.actor.Creature;", "\n" + elite)
    group = "// only use total chance on x1, custom rates break this logic because total chance is more than 100%"
    template = change(template, group,
                      "rateChance *= AdenElite.chanceMultiplier(victim, itemId);\n\t\t\t\t\t" + group)
    for action in ("drop", "be rewarded"):
        roll = f"// calculate if item will {action}\n\t\t\t\tif ((Rnd.nextDouble() * 100) < (dropItem.getChance() * rateChance))"
        template = change(template, roll,
                          "rateChance *= AdenElite.chanceMultiplier(victim, dropItem.getItemId());\n\t\t\t\t" + roll)
    return actor, spawn, data, stat, status, packet, cmd, template


if __name__ == "__main__":
    install(PATHS, patch, additions=((ELITE, (HERE / ELITE.name).read_text()),))
    if not CONFIG.exists():
        with CONFIG.open("xb") as output:
            output.write((HERE / CONFIG.name).read_bytes())

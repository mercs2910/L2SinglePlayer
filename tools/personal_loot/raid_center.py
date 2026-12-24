"""Install after aden_book.py. No changes to drop eligibility, quantity or ownership."""
from install import ACTOR, COMMAND, SRC, change, install
from aden_book import QUERY as GUIDE

PLAYER = ACTOR.with_name("Player.java")
PATHS = (SRC / COMMAND, SRC / ACTOR, SRC / PLAYER)
QUERY = """
        if ("lv_raids".equals(_command))
        {
            if (!getClient().getFloodProtectors().canUseServerBypass())
            {
                return;
            }
            final var raids = org.l2jmobius.gameserver.managers.RaidBossSpawnManager.getInstance();
            final var grand = org.l2jmobius.gameserver.managers.GrandBossManager.getInstance();
            final var ids = new java.util.TreeSet<Integer>(raids.getSpawns().keySet());
            ids.addAll(raids.getBosses().keySet());
            ids.addAll(java.util.List.of(25512,29001,29006,29014,29019,29020,29022,29028,29045,29046,29047,29066,29067,29068));
            final var page = new StringBuilder("start");
            for (int id : ids)
            {
                final var spawn = raids.getSpawns().get(id);
                final var boss = raids.getBosses().get(id);
                final var epic = grand.getBoss(id);
                final var stats = grand.getStatSet(id);
                final long due = stats == null ? 0 : stats.getLong("respawn_time", 0L) - System.currentTimeMillis();
                long state = raids.adenRemainingSeconds(id);
                int x = spawn == null ? 0 : spawn.getX();
                int y = spawn == null ? 0 : spawn.getY();
                if ((boss != null) && boss.isSpawned() && !boss.isDead())
                {
                    state = -1;
                    x = boss.getX();
                    y = boss.getY();
                }
                else if ((epic != null) && epic.isSpawned() && !epic.isDead())
                {
                    state = -1;
                    x = epic.getX();
                    y = epic.getY();
                }
                else if (state < 0)
                {
                    state = due > 0 ? (due + 999) / 1000 : -2;
                }
                page.append(' ').append(id).append(':').append(state).append(':').append(x).append(':').append(y);
                if (page.length() >= 360)
                {
                    player.adenRaidMessage(page.toString());
                    page.setLength(0);
                    page.append("more");
                }
            }
            player.adenRaidMessage(page.append(" end").toString());
            return;
        }"""

HELPERS = """
    // A ground drop retains its encounter until the first pickup or disposal.
    static final java.util.Map<org.l2jmobius.gameserver.entity.item.instance.Item, String> ADEN_DROPS =
        java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public void adenRaidMessage(String text)
    {
        if (getClient() != null)
        {
            sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
                org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "LVRaid", text));
        }
    }

    java.util.Map<Player, Integer> adenBefore(int id)
    {
        final var counts = new java.util.HashMap<Player, Integer>();
        final var party = getParty();
        for (Player member : party == null ? java.util.List.of(this) : party.getMembers())
        {
            if (member.getClient() != null)
            {
                counts.put(member, member.getInventory().getInventoryItemCount(id, -1));
            }
        }
        return counts;
    }

    static void adenAfter(String fight, int id, java.util.Map<Player, Integer> before)
    {
        for (var entry : before.entrySet())
        {
            final Player member = entry.getKey();
            final long gain = (long) member.getInventory().getInventoryItemCount(id, -1) - entry.getValue();
            if (gain > 0)
            {
                member.adenRaidMessage("got " + fight + " " + id + " " + gain);
            }
        }
    }
"""
START = """
        if (_isRaid && !_isRaidMinion && (damage > 0) && !isDead())
        {
            final long now = System.currentTimeMillis();
            if ((adenFirstHit == 0) || (getCurrentHp() >= getMaxHp()) || ((now - adenLastHit) > 120000))
            {
                adenFirstHit = now;
            }
            adenLastHit = now;
        }
"""
WIN = """
        String adenFight = null;
        if (_isRaid && !_isRaidMinion)
        {
            final long now = System.currentTimeMillis();
            adenFight = getId() + " " + now;
            final long duration = (adenFirstHit == 0) ? -1L : Math.max(1L, (now - adenFirstHit + 999) / 1000);
            final var party = player.getParty();
            for (Player member : party == null ? java.util.List.of(player) : party.getMembers())
            {
                if ((member == player) || (calculateDistance3D(member) < PlayerConfig.ALT_PARTY_RANGE))
                {
                    member.adenRaidMessage("win " + adenFight + " " + duration + " " +
                        new java.text.SimpleDateFormat("dd.MM HH:mm").format(new java.util.Date(now)));
                }
            }
        }
"""
AUTO = """final var adenCounts = adenFight == null ? null : player.adenBefore(drop.getId());
                    player.doAutoLoot(this, drop);
                    if (adenCounts != null)
                    {
                        Player.adenAfter(adenFight, drop.getId(), adenCounts);
                    }"""
GROUND = """final Item adenGround = dropItem(player, drop);
                    if ((adenFight != null) && (adenGround != null))
                    {
                        Player.ADEN_DROPS.put(adenGround, adenFight);
                    }"""

def patch(cmd, actor, player):
    # Keep the workshop installer contiguous when present.
    from workshop import QUERY as store
    anchor = store.rstrip() if store.rstrip() in cmd else GUIDE.rstrip()
    cmd = change(cmd, anchor, anchor + "\n" + QUERY)
    def after(s, marker, code):
        return change(s, marker, marker + code)
    actor = after(actor, "private boolean _isRaid = false;", "\n    private volatile long adenFirstHit, adenLastHit;")
    actor = after(actor, "\n\t\t_spawnTime = System.currentTimeMillis();", "\n        adenFirstHit = adenLastHit = 0;")
    actor = after(actor, "public void addDamage(Creature attacker, int damage, Skill skill)\n\t{", START)
    anchor = "final Collection<ItemHolder> deathItems = npcTemplate.calculateDrops(DropType.DROP, this, player);"
    actor = change(actor, anchor, WIN + "        " + anchor)
    actor = change(actor, "player.doAutoLoot(this, drop);", AUTO)
    actor = change(actor, "dropItem(player, drop); // Drop the item on the ground.", GROUND)
    player = after(player, "public class Player extends Playable\n{", HELPERS)
    marker = "// Auto use herbs - pick up."
    player = change(player, marker, """final String adenFight = ADEN_DROPS.remove(target);
        final int adenItem = target.getId();
        final var adenCounts = adenFight == null ? null : adenBefore(adenItem);
        """ + marker)
    marker = "\n\t}\n\t\n\t@Override\n\tpublic void doAttack(Creature target)"
    player = change(player, marker, """
        if (adenCounts != null)
        {
            adenAfter(adenFight, adenItem, adenCounts);
        }""" + marker)
    return cmd, actor, player

if __name__ == "__main__":
    install(PATHS, patch)

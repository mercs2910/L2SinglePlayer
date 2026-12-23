"""Install the optional Aden guide extension for the local Interlude server."""
from install import SRC, ACTOR, COMMAND, change, install

RAIDS = SRC / "managers/RaidBossSpawnManager.java"
KILL = """
            // Count only a credited final blow (including the player's own summon).
            if (isMonster() && (player != null) && (player.getClient() != null))
            {
                final var counters = player.getVariables();
                final String key = "AdenKills" + getId();
                synchronized (counters)
                {
                    counters.set(key, counters.getLong(key, 0L) + 1L);
                }
            }
"""
TIME = """
    // Query the existing schedule, including encounters restored after a restart.
    public long adenRemainingSeconds(int bossId)
    {
        final var task = _schedules.get(bossId);
        return ((task == null) || task.isCancelled()) ? -1L :
            Math.max(0L, task.getDelay(java.util.concurrent.TimeUnit.SECONDS));
    }

"""
QUERY = """
        // A read-only field guide query with one strictly numeric template ID.
        if (_command.matches("lv_book [0-9]{5}"))
        {
            if (!getClient().getFloodProtectors().canUseServerBypass())
            {
                return;
            }
            final int npcId = Integer.parseInt(_command.substring(8));
            final var raids = org.l2jmobius.gameserver.managers.RaidBossSpawnManager.getInstance();
            final long kills = player.getVariables().getLong("AdenKills" + npcId, 0L);
            final String response = npcId + " " + kills + " " + raids.getRaidBossStatusId(npcId).name()
                + " " + raids.adenRemainingSeconds(npcId);
            player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
                org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "LVBook", response));
            return;
        }

"""

def patch(actor, command, manager):
    death = "if ((player != null) && EventDispatcher.getInstance().hasListener(EventType.ON_ATTACKABLE_KILL, this))"
    guard = "boolean requiresBypassValidation = true;"
    # Keep the auto-loot patch and this extension independently repeatable.
    command = command.replace(QUERY + "        " + guard, guard)
    schedules = "public Map<Integer, StatSet> getStoredInfo()"
    return (change(actor, death, KILL + "            " + death),
            change(command, guard, guard + QUERY.rstrip()),
            change(manager, schedules, TIME + "    " + schedules))

if __name__ == "__main__":
    install((SRC / ACTOR, SRC / COMMAND, RAIDS), patch)

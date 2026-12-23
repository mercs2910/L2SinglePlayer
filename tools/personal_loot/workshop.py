"""Expose an owner's personal warehouse counts to the read-only workshop planner."""
from install import SRC, COMMAND, change, install

QUERY = """
        if (_command.equals("lv_workshop"))
        {
            if (!getClient().getFloodProtectors().canUseServerBypass())
            {
                return;
            }
            // Only the caller's private warehouse. Never change the active NPC or container.
            final var counts = new java.util.TreeMap<Integer, Long>();
            for (var stored : player.getWarehouse().getItems())
            {
                if (stored.getCount() > 0)
                {
                    counts.merge(stored.getId(), (long) stored.getCount(), Long::sum);
                }
            }
            final var page = new StringBuilder("start");
            for (var line : counts.entrySet())
            {
                page.append(' ').append(line.getKey()).append(':').append(line.getValue());
                if (page.length() > 320)
                {
                    player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
                        org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "LVStore", page.toString()));
                    page.setLength(0);
                    page.append("more");
                }
            }
            player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
                org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "LVStore", page.append(" end").toString()));
            return;
        }

"""

TRANSFERS = tuple((SRC / COMMAND).with_name("SendWareHouse" + name + "List.java") for name in ("Deposit", "WithDraw"))
UPDATE = "player.sendInventoryUpdate(playerIU);"
NOTIFY = UPDATE + """
        player.sendPacket(new org.l2jmobius.gameserver.network.serverpackets.CreatureSay(null,
            org.l2jmobius.gameserver.network.enums.ChatType.GENERAL, "LVStore", "changed"));"""

def patch(command, *transfers):
    # Append after the guide query so both existing installers remain idempotent.
    from aden_book import QUERY as guide
    return (change(command, guide.rstrip(), guide.rstrip() + "\n" + QUERY.rstrip()), *(change(src, UPDATE, NOTIFY) for src in transfers))

if __name__ == "__main__":
    install((SRC / COMMAND, *TRANSFERS), patch)

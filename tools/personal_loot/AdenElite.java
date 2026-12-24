package org.l2jmobius.gameserver.entity.actor;

import org.l2jmobius.commons.util.ConfigReader;
import org.l2jmobius.commons.util.Rnd;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.entity.item.holders.ItemHolder;

/** One roll for one life. No shared template, loot table or champion flag is mutated. */
public enum AdenElite
{
    NONE("", ""),
    GUARDIAN("Еліта · Вартовий", "AdenEliteGuardian"),
    BERSERKER("Еліта · Берсерк", "AdenEliteBerserker"),
    PHOENIX("Еліта · Фенікс", "AdenElitePhoenix"),
    ASH("Еліта · Фенікс · Попіл", "AdenElitePhoenix");

    private static final AdenElite[] TYPES = { GUARDIAN, BERSERKER, PHOENIX };
    private static final int FREQUENCY;
    private static final int MIN_LEVEL;
    private static final int MAX_LEVEL;
    static
    {
        final ConfigReader config = new ConfigReader("./config/Custom/AdenElites.ini");
        FREQUENCY = Math.max(0, Math.min(100, config.getInt("Frequency", 4)));
        MIN_LEVEL = Math.max(1, Math.min(127, config.getInt("MinLevel", 12)));
        MAX_LEVEL = Math.max(MIN_LEVEL, Math.min(127, config.getInt("MaxLevel", 85)));
    }

    private final String title;
    private final String counter;

    AdenElite(String title, String counter)
    {
        this.title = title;
        this.counter = counter;
    }

    public static AdenElite of(Npc npc)
    {
        // Npc calls getMaxHp during construction, before the subclass fields are set.
        if (npc instanceof Attackable mob)
        {
            final AdenElite kind = mob.adenElite();
            return kind == null ? NONE : kind;
        }
        return NONE;
    }

    public static AdenElite roll(Attackable mob)
    {
        if ((FREQUENCY == 0) || !mob.isMonster() || !mob.getTemplate().isType("Monster")
            || (mob.getLevel() < MIN_LEVEL) || (mob.getLevel() > MAX_LEVEL)
            || (mob.getInstanceId() != 0) || mob.isRaid() || mob.isRaidMinion() || mob.isMinion()
            || mob.isQuestMonster() || mob.isFakePlayer() || mob.isChampion() || mob.getTemplate().isUndying()
            || mob.getTemplate().isUnique() || !mob.getTemplate().isAttackable() || !mob.getTemplate().isTargetable()
            || (mob.getTemplate().getExp() <= 0) || NpcData.getMasterMonsterIDs().contains(mob.getId()))
        {
            return NONE;
        }
        return Rnd.get(100) < FREQUENCY ? TYPES[Rnd.get(TYPES.length)] : NONE;
    }

    public String title(String ordinary)
    {
        return this == NONE ? ordinary : title;
    }

    public int maxHp(int base)
    {
        return this == NONE ? base : (int) Math.min(Integer.MAX_VALUE, 2L * base);
    }

    public double attack(Npc npc)
    {
        return ((this == BERSERKER) && (npc.getCurrentHp() <= 0.40 * npc.getMaxHp())) ? 1.4 : 1;
    }

    public double defence(Npc npc)
    {
        return ((this == GUARDIAN) && (npc.getCurrentHp() > 0.60 * npc.getMaxHp())) ? 1.5 : 1;
    }

    /** Called with the status lock held. A killing blow bypasses rebirth. */
    public boolean rekindle(double current, double next, int max)
    {
        return (this == PHOENIX) && (current > max * 0.30) && (next <= max * 0.30) && (next >= 0.5);
    }

    public int reward()
    {
        return this == NONE ? 1 : 3;
    }

    /** Apply once to the server's chance rate, before the normal percentage roll.
     * Adena already has a separate stack bonus. Never change a shared DropHolder. */
    public static double chanceMultiplier(Creature victim, int itemId)
    {
        return (itemId != 57) && (victim instanceof Attackable mob) && (of(mob) != NONE) ? 2.5 : 1;
    }

    public ItemHolder loot(ItemHolder item)
    {
        // Apply after the server has rolled and rated this particular stack.
        return ((this != NONE) && (item.getId() == 57) && (item.getCount() > 0))
            ? new ItemHolder(57, (int) Math.min(Integer.MAX_VALUE, 3L * item.getCount())) : item;
    }

    public void credit(Player player)
    {
        if ((this != NONE) && (player != null) && (player.getClient() != null))
        {
            final var vars = player.getVariables();
            synchronized (vars)
            {
                vars.set(counter, vars.getLong(counter, 0L) + 1L);
            }
        }
    }

    public static String ledger(Player player)
    {
        final var vars = player.getVariables();
        synchronized (vars)
        {
            return FREQUENCY + " " + MIN_LEVEL + " " + MAX_LEVEL + " " + vars.getLong(GUARDIAN.counter, 0L)
                + " " + vars.getLong(BERSERKER.counter, 0L) + " " + vars.getLong(PHOENIX.counter, 0L);
        }
    }
}

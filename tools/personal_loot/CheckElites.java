import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.l2jmobius.commons.network.buffer.WriteBuffer;
import org.l2jmobius.commons.network.pool.ResourcePool;
import org.l2jmobius.gameserver.config.PlayerConfig;
import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.config.custom.ChampionMonstersConfig;
import org.l2jmobius.gameserver.entity.actor.*;
import org.l2jmobius.gameserver.entity.actor.enums.creature.Team;
import org.l2jmobius.gameserver.entity.actor.enums.npc.DropType;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropGroupHolder;
import org.l2jmobius.gameserver.entity.actor.holders.npc.DropHolder;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.actor.status.AttackableStatus;
import org.l2jmobius.gameserver.entity.actor.templates.NpcTemplate;
import org.l2jmobius.gameserver.entity.item.holders.ItemHolder;
import org.l2jmobius.gameserver.network.serverpackets.AbstractNpcInfo;
import org.l2jmobius.gameserver.util.StatSet;
import static org.l2jmobius.gameserver.entity.actor.AdenElite.*;

class CheckElites
{
    static StatSet template(int level)
    {
        var s = new StatSet();
        s.set("id", 20137);
        s.set("name", "Drake");
        s.set("level", level);
        s.set("type", "Monster");
        s.set("exp", 120);
        s.set("baseHpMax", 500);
        s.set("collisionRadius", 30);
        s.set("collisionHeight", 100);
        for (String key : new String[]{"basePAtk","baseMAtk","basePDef","baseMDef"})
            s.set(key, 60);
        return s;
    }

    static class Mob extends Monster
    {
        int titles;
        int deaths;
        boolean minion;
        int instance;
        static NpcTemplate npc(StatSet spec)
        {
            var npc = new NpcTemplate(spec);
            npc.setSkills(null);
            return npc;
        }
        Mob(StatSet spec) { super(npc(spec)); }
        @Override public void initCharStatus()
        {
            setStatus(new AttackableStatus(this) {
                @Override public void startHpMpRegeneration() {} // No game loop or clock.
            });
        }
        @Override public void broadcastStatusUpdate() {}
        @Override public void broadcastInfo() { titles++; }
        @Override public boolean doDie(Creature killer) { deaths++; setDead(true); return true; }
        @Override public boolean isMinion() { return minion; }
        @Override public int getInstanceId() { return instance; }
        @Override public long getExpReward(int level) { return 120; }
        @Override public int getSpReward(int level) { return 60; }

        void life(boolean world)
        {
            setDead(false);
            prepareAdenLife(world);
            setCurrentHp(getMaxHp());
        }
        void start(AdenElite kind)
        {
            for (int i = 0; i < 1000; i++)
            {
                life(true);
                if (adenElite() == kind) return;
            }
            throw new AssertionError(kind);
        }
        void hit(int amount) { getStatus().reduceHp(amount, null, false, true, false); }
        void packet(String title) throws Exception
        {
            setDecayed(false);
            final var observer = new Attackable(npc(template(40)));
            final var info = new AbstractNpcInfo.NpcInfo(this, observer);
            final var out = new WriteBuffer(new ResourcePool(), info.getClass());
            info.writeImpl(null, out);
            out.mark();
            byte[] bytes = out.toByteArray();
            out.releaseResources();
            check(bytes[9] == 1); // attackable, after opcode, object id and template id
            // This test NPC has an empty, client-supplied name.
            int offset = 1 + 18 * 4 + 4 * 8 + 3 * 4 + 5 + 2;
            check(new String(bytes, offset, (title.length() + 1) * 2, StandardCharsets.UTF_16LE).equals(title + "\0"));
            Files.write(Path.of(adenElite().name() + ".npc"), bytes);
        }
        double[] xp(int level, long damage) throws Exception
        {
            var method = Attackable.class.getDeclaredMethod("calculateExpAndSp", int.class, long.class, long.class);
            method.setAccessible(true);
            return (double[])method.invoke(this, level, damage, 1000L);
        }
    }

    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void close(double a, double b)
    {
        if (Math.abs(a-b) > 0.0001 || !Double.isFinite(a)) throw new AssertionError(a+" != "+b);
    }

    static void odds(Mob mob, DropType type, int id, double expected)
    {
        int hits = 0;
        final int trials = 100000;
        for (int i = 0; i < trials; i++)
        {
            var items = mob.getTemplate().calculateDrops(type, mob, mob);
            if ((items != null) && !items.isEmpty())
            {
                check(items.size() == 1 && items.get(0).getId() == id && items.get(0).getCount() == 1);
                hits++;
            }
        }
        double percent = hits * 100.0 / trials;
        System.out.printf("%s %s %d: %.3f%% (expected %.4f%%)%n", mob.adenElite(), type, id, percent, expected);
        check(expected == 0 || expected == 100 ? percent == expected : Math.abs(percent - expected) < 1.2);
    }

    static void checkLoot()
    {
        RatesConfig.RATE_DEATH_DROP_CHANCE_MULTIPLIER = RatesConfig.RATE_SPOIL_DROP_CHANCE_MULTIPLIER = 3;
        RatesConfig.RATE_DEATH_DROP_AMOUNT_MULTIPLIER = RatesConfig.RATE_SPOIL_DROP_AMOUNT_MULTIPLIER = 1;
        RatesConfig.RATE_DROP_AMOUNT_BY_ID = Map.of(57, 1f);
        RatesConfig.RATE_DROP_CHANCE_BY_ID = Map.of(57, 1f);
        RatesConfig.DROP_MAX_OCCURRENCES_NORMAL = 2;
        RatesConfig.DROP_ADENA_MIN_LEVEL_DIFFERENCE = RatesConfig.DROP_ITEM_MIN_LEVEL_DIFFERENCE = 5;
        RatesConfig.DROP_ADENA_MAX_LEVEL_DIFFERENCE = RatesConfig.DROP_ITEM_MAX_LEVEL_DIFFERENCE = 10;
        var mob = new Mob(template(57));
        var npc = mob.getTemplate();
        var group = new DropGroupHolder(15.4889);
        group.addDrop(new DropHolder(DropType.DROP, 1864, 1, 1, 53.8017));
        npc.setDropGroups(List.of(group));
        npc.addSpoil(new DropHolder(DropType.SPOIL, 2961, 1, 1, 8.6853));
        for (var kind : new AdenElite[]{NONE, GUARDIAN, BERSERKER, PHOENIX, ASH, NONE})
        {
            if (kind == NONE) mob.life(false);
            else if (kind == ASH) mob.spendAdenRebirth();
            else mob.start(kind);
            double bonus = kind == NONE ? 1 : 2.5;
            close(AdenElite.chanceMultiplier(mob, 1864), bonus);
            close(AdenElite.chanceMultiplier(mob, 57), 1);
            odds(mob, DropType.DROP, 1864, 15.4889 * 53.8017 / 100 * 3 * bonus);
            odds(mob, DropType.SPOIL, 2961, 8.6853 * 3 * bonus);
        }
        npc.removeDropGroups();
        mob.start(PHOENIX);
        npc.addDrop(new DropHolder(DropType.DROP, 57, 1, 1, 70));
        odds(mob, DropType.DROP, 57, 70);
        npc.removeDrops();
        npc.addDrop(new DropHolder(DropType.DROP, 1864, 1, 1, 10));
        odds(mob, DropType.DROP, 1864, 75);
        RatesConfig.RATE_DROP_CHANCE_BY_ID = Map.of(1864, 2f);
        odds(mob, DropType.DROP, 1864, 50);
        RatesConfig.RATE_DROP_CHANCE_BY_ID = Map.of(1864, 0f);
        odds(mob, DropType.DROP, 1864, 0);
        RatesConfig.RATE_DROP_CHANCE_BY_ID = Map.of(1864, 5f);
        odds(mob, DropType.DROP, 1864, 100);
    }

    static void checkRespawnAura()
    {
        var mob = new Mob(template(40));
        boolean previous = ChampionMonstersConfig.SHOW_CHAMPION_AURA;
        try
        {
            ChampionMonstersConfig.SHOW_CHAMPION_AURA = true;
            // The reused monster still has its death coordinates until spawnMe.
            mob.setSpawned(false);
            mob.setDecayed(false);
            mob.setChampion(false);
            check(mob.titles == 0 && mob.getTeam() == Team.NONE);
            mob.setChampion(true);
            check(mob.titles == 0 && mob.getTeam() == Team.RED);
            mob.setSpawned(true);
            mob.setChampion(false);
            check(mob.titles == 1 && mob.getTeam() == Team.NONE);
            mob.setChampion(true);
            check(mob.titles == 2 && mob.getTeam() == Team.RED);
        }
        finally
        {
            ChampionMonstersConfig.SHOW_CHAMPION_AURA = previous;
        }
    }

    public static void main(String[] args) throws Exception
    {
        PlayerConfig.MAX_PATK = PlayerConfig.MAX_MATK = 100000;
        RatesConfig.MONSTER_EXP_MAX_LEVEL_DIFFERENCE = 11;
        var mob = new Mob(template(40));
        int freq = Integer.parseInt(args[0]);
        if (freq != 100)
        {
            int[] count = new int[5];
            for (int i = 0; i < 100000; i++)
                count[roll(mob).ordinal()]++;
            check(freq == 0 ? count[0] == 100000 : Math.abs(count[0]-96000) < 500);
            if (freq == 4) for (int i=1; i<=3; i++) check(Math.abs(count[i]-1333) < 250);
            check(count[4] == 0);
            System.out.println("Frequency "+freq+"% per 100000 lives: "+Arrays.toString(count));
            return;
        }

        checkRespawnAura();
        for (int level : new int[]{11,12,85,86})
            check((roll(new Mob(template(level))) != NONE) == (level == 12 || level == 85));
        for (Object[] flag : new Object[][]{{"type","RaidBoss"},{"title","Quest Monster"},{"exp",0},
            {"undying",true},{"unique",true},{"attackable",false},{"targetable",false}})
        {
            var s = template(40);
            s.set((String)flag[0], flag[1]);
            check(roll(new Mob(s)) == NONE);
        }
        mob.setIsRaid(true); check(roll(mob) == NONE); mob.setIsRaid(false);
        mob.setIsRaidMinion(true); check(roll(mob) == NONE); mob.setIsRaidMinion(false);
        mob.instance = 1; check(roll(mob) == NONE); mob.instance = 0;
        mob.minion = true; check(roll(mob) == NONE); mob.minion = false;
        mob.life(false);
        check(mob.adenElite() == NONE && mob.getMaxHp() == 500 && mob.getCurrentHp() == 500);
        check(Arrays.equals(mob.xp(40,1000), new double[]{120,60}));
        double patk = mob.getStat().getPAtk(null), matk = mob.getStat().getMAtk(null,null);
        double pdef = mob.getStat().getPDef(null), mdef = mob.getStat().getMDef(null,null);
        check(Math.min(Math.min(patk,matk),Math.min(pdef,mdef)) > 0);
        mob.start(GUARDIAN);
        mob.packet("Еліта · Вартовий");
        check(mob.getCurrentHp() == 1000 && mob.getMaxHp() == 1000);
        close(mob.getStat().getPDef(null), pdef * 1.5);
        close(mob.getStat().getMDef(null,null), mdef * 1.5);
        mob.hit(400);
        close(mob.getStat().getPDef(null), pdef);
        close(mob.getStat().getMDef(null,null), mdef);
        mob.start(BERSERKER);
        mob.packet("Еліта · Берсерк");
        close(mob.getStat().getPAtk(null), patk);
        close(mob.getStat().getMAtk(null,null), matk);
        mob.hit(600);
        close(mob.getStat().getPAtk(null), patk * 1.4);
        close(mob.getStat().getMAtk(null,null), matk * 1.4);
        mob.start(PHOENIX);
        mob.packet("Еліта · Фенікс");
        mob.hit(699);
        check(mob.adenElite() == PHOENIX && mob.getCurrentHp() == 301);
        mob.hit(1);
        check(mob.adenElite() == ASH && mob.getCurrentHp() == 550 && mob.titles == 1);
        mob.packet("Еліта · Фенікс · Попіл");
        mob.hit(300);
        check(mob.getCurrentHp() == 250 && mob.titles == 1);
        check(Arrays.equals(mob.xp(40,1000), new double[]{360,180}));
        check(Arrays.equals(mob.xp(40,500), new double[]{180,90}));
        check(Arrays.equals(mob.xp(60,1000), new double[]{0,0}));
        mob.start(PHOENIX);
        mob.hit(1000);
        check(mob.deaths == 1 && mob.titles == 1 && mob.isDead());
        mob.life(false);
        check(mob.adenElite() == NONE && mob.getMaxHp() == 500);
        mob.start(PHOENIX);
        mob.setChampion(true);
        check(mob.adenElite() == NONE && mob.getCurrentHp() == 500 && roll(mob) == NONE);
        var adena = new ItemHolder(57,210);
        var other = new ItemHolder(1835,210);
        check(NONE.loot(adena) == adena && ASH.loot(other) == other);
        check(ASH.loot(adena).getCount() == 630 && adena.getCount() == 210);
        check(GUARDIAN.loot(new ItemHolder(57,1000000000)).getCount() == Integer.MAX_VALUE);
        check(PHOENIX.maxHp(Integer.MAX_VALUE) == Integer.MAX_VALUE);
        checkLoot();
        System.out.println("Installed elite combat, rewards, exclusions, respawn & champion isolation OK");
    }
}

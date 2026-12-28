package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Map;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.mechanics.variables.PlayerVariables;

/** Personal shot errands must not cost the workers their original party or grant free resources. */
final class ArtisanQuestChecks {
    private static final String COUNTER=PlayerVariables.NEWBIE_SHOTS_RECEIVED;

    private static int planned(Player p,int level) {
        p.getStat().setLevel((byte)level);
        var plan=AiQuest.artisanShotPlan(p);
        return plan==null ? 0 : plan.id();
    }

    static void verify(Map<Integer,AiBot> workers) {
        for(var entry:workers.entrySet()){
            var bot=entry.getValue();
            var p=bot.getPlayer();
            int job=entry.getKey();
            int level=p.getLevel();
            int first=switch(job){case 55,57 -> 293; case 17 -> 257; default -> 265;};
            int next=switch(job){case 55,57 -> 108; case 17 -> 104; default -> 106;};
            check(p.isNewbie() && p.getVariables().getInt(COUNTER,0)==0,"new worker has both newbie grants");
            int before=qty(p,5789)+qty(p,5790);
            try {
                check(planned(p,5)==0 && planned(p,6)==first && planned(p,10)==first,"race-specific first quest "+job);
                p.getVariables().set(COUNTER,1);
                check(planned(p,9)==0 && planned(p,10)==next,"second quest only after the first grant "+job);
                p.getVariables().set(COUNTER,2);
                check(planned(p,10)==0 && planned(p,20)==0,"no repeat grant or conflict with class change");
            } finally {
                p.getVariables().remove(COUNTER);
                p.getStat().setLevel((byte)level);
            }
            check(qty(p,5789)+qty(p,5790)==before,"planning is not a handout");
        }
        var spoiler=workers.get(55);
        var sp=spoiler.getPlayer();
        int oldLevel=sp.getLevel();
        var dwarf=workers.get(57);
        var p=dwarf.getPlayer();
        int level=p.getLevel();
        long now=System.currentTimeMillis();
        var quest=dwarf.getQuest();
        try {
            sp.getStat().setLevel((byte)10);
            check(!spoiler.getQuest().canLeaveForSecondGrant(sp,now),"spoiler covers the early recipe window");
            sp.getStat().setLevel((byte)12);
            check(spoiler.getQuest().canLeaveForSecondGrant(sp,now),"a present smith can cover the older spoiler");
            p.getStat().setLevel((byte)6);
            check(quest.artisanShots(p,now) && dwarf.getGroup().artisanAway(now),"quest protects a solo trip from immediate rejoin");
            check(!spoiler.getQuest().canLeaveForSecondGrant(sp,now),"the dwarves never leave together on the second errand");
            check(quest.panelText().contains("#293") && quest.forced()==0,"natural Q293, no GM override");
            long late=now+9*60_000L;
            check(!quest.artisanShots(p,late) && !quest.artisanShotsAway(late) && quest.panelText().isEmpty(),"timeout releases the worker");
            check(!quest.artisanShots(p,late+1000),"no immediate second departure after timeout");
        } finally {
            p.getStat().setLevel((byte)level);
            sp.getStat().setLevel((byte)oldLevel);
        }
        pass("five race-specific shot quest pairs, correct order, no duplicate rewards and bounded time away");
    }
}

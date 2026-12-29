package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Map;
import java.util.Set;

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

    private static void scavenger() {
        var plan=AiQuestPlan.get(417);
        check(plan!=null && plan.min()==19 && plan.marks().contains(1642),"Ring of Raven quest");
        var change=AiQuestPlan.changes().stream().filter(c->c.from()==53 && c.to()==54).findFirst().orElseThrow();
        check(change.complete() && AiQuest.proofStart(change,53)==19,"Scavenger proof at level 19");
        var route=Map.of(1647,30525,1648,30517,1649,30538,1650,30519,1651,30519,1652,30519);
        for(var parcel:route.entrySet()){
            int npc=AiQuest.deliveryNpc(id->id==parcel.getKey());
            check(npc==parcel.getValue() && AiQuest.npcXyz(plan,npc)!=null,"Mion route "+parcel);
        }
        check(AiQuest.deliveryNpc(id->false)==0,"no invented delivery");
        check(plan.step(5).mobs().equals(Set.of(20777,27058)) && plan.step(5).spots().length>0,"hunter and honey bears");
        check(plan.step(7).mobs().equals(Set.of(20403,20508)) && plan.step(7).spots().length>0,"tarantulas");
        for(int cond:new int[]{4,6,8})check(plan.step(cond).npc()==30556,"Toma on "+cond);
        String link="<a action=\"bypass Script "+plan.script()+" ";
        String far=link+"30556-05b.htm\">Far</a>";
        String near=link+"30556-06b.htm\">Near</a>";
        check("30556-06b.htm".equals(AiQuest.pickLink(far+near,plan,Set.of())) && plan.step(12).npc()==31958,"Toma offers Yasheni");
        check("30556-05b.htm".equals(AiQuest.pickLink(far,plan,Set.of())),"never invent an absent link");
        pass("Q417 reads Mion parcels, hunts the right monsters and chooses the nearby Yasheni link");
    }

    static void verify(Map<Integer,AiBot> workers) {
        scavenger();
        var pick=new AiPkDropWeigh.Pick("dwarf",true,0,0,0,1_800_000L,0,0,new int[0]);
        check(!pick.waiting(20000,1000),"first retrieval allowed");
        pick.approach(2000,1000);
        check(!pick.waiting(250,1100) && pick.waiting(20000,1100) && !pick.waiting(20000,601000),
            "after a retreat pick up locally or wait before paying again");
        var tooth=AiQuestPlan.get(418).step(1);
        check(AiQuestWork.useful(tooth.mobs(),tooth.items(),id->id==1636?10:1,Map.of()).equals(Set.of(20390)),
            "after reconnect only the missing leader tooth matters");
        check(AiQuestWork.useful(tooth.mobs(),tooth.items(),id->id==1637?2:0,Map.of()).equals(Set.of(20389)),
            "two leader teeth in the bag leave only ordinary ratmen");
        var mine=AiQuest.apprenticeSpots(418,Set.of(20389,20390));
        var nest=AiQuest.apprenticeSpots(106,Set.of(27070));
        check(mine.length>=2 && java.util.Arrays.stream(mine).allMatch(x->x[2]<-1000 && x[2]>-2100),"Boogle Ratmen on the entrance floor");
        check(nest.length>0 && java.util.Arrays.stream(nest).allMatch(x->x[0]>=-47060),"eastern Spider Nest");
        pass("Apprentice hunts and return trips respect mine floors, danger and teleport costs");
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
        // HP may cross the rest threshold before the core finishes the sitting animation.
        p.setSitting(true);
        p.setSittingProgress(true);
        try {
            check(dwarf.getHunt().standingUp(p),"do not walk or abandon the route during the sit animation");
        } finally {
            p.setSittingProgress(false);
            p.setSitting(false);
        }
        check(!dwarf.getHunt().standingUp(p),"movement resumes after standing");
        try {
            sp.getStat().setLevel((byte)19);
            check(spoiler.getQuest().proofPick(sp)==AiQuestPlan.get(417),"apprentice starts the Scavenger proof");
            sp.getStat().setLevel((byte)20);
            check(spoiler.getQuest().professionActive() && spoiler.getGroup().artisanAway(now+60_000),
                "captain cannot recall a worker en route to the village master");
            sp.getStat().setLevel((byte)10);
            check(!spoiler.getQuest().professionActive(),"ordinary low-level party worker");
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
            spoiler.getQuest().onClassChanged();
        }
        pass("five race-specific shot quest pairs, correct order, no duplicate rewards and bounded time away");
    }
}

package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.managers.ScriptManager;

/** Real quest dialog, party kill credit and store transfer in the disposable GameServer arena. */
final class RecipeQuestChecks {
    private static final int BOW=7580, TORCH=7264;
    private record Home(int level,int x,int y,int z) {}

    private static void beside(Player p,Npc npc){
        p.stopMove(null);
        p.setXYZ(npc.getX()+20,npc.getY(),npc.getZ());
    }

    // Position only the start of the last leg. Let the live quest driver close the distance.
    private static void walk(AiBot b,Player p,Npc npc) throws Exception {
        int tx=npc.getX(),ty=npc.getY(),tz=npc.getZ();
        for(int i=0;i<32;i++){
            double dx=Math.cos(i*Math.PI/16),dy=Math.sin(i*Math.PI/16);
            int x=tx+(int)(340*dx),y=ty+(int)(340*dy),z=AiMove.groundZ(x,y,tz);
            int sx=tx+(int)(100*dx),sy=ty+(int)(100*dy);
            if(Math.abs(z-tz)>75 || !"direct".equals(AiMove.reach(x,y,z,sx,sy,AiMove.groundZ(sx,sy,tz),npc.getInstanceId())))continue;
            b.getMove().reset();p.stopMove(null);p.setXYZ(x,y,z);
            int start=(int)p.calculateDistance3D(npc);
            long until=System.currentTimeMillis()+10000;
            while(p.calculateDistance3D(npc)>150 && System.currentTimeMillis()<until){
                b.getQuest().tick();
                Thread.sleep(140);
                b.getMove().pump(p);
            }
            int end=(int)p.calculateDistance3D(npc);
            System.out.println("PROBE recipe walk "+npc.getName()+" from "+start+" to "+end);
            check(start>300 && end<=150,"actual approach to "+npc.getName()+" "+end+" "+b.getMove().mapState().why());
            return;
        }
        throw new AssertionError("no walkable approach for "+npc.getId());
    }

    static void verify(Player captain,Map<Integer,AiBot> workers) throws Exception {
        var saved=new HashMap<Player,Home>();
        var previous=AiStoreHunt.items(captain);
        var group=workers.get(55).getPlayer().getParty();
        var first=group.getLeader();
        var box=AiStoreBox.of(id(captain));
        check(group.getMemberCount()==5 && box.getInventoryItemCount(BOW,-1)==0,"fresh five-person recipe fixture");
        for(var b:workers.values()){
            var p=b.getPlayer();
            saved.put(p,new Home(p.getLevel(),p.getX(),p.getY(),p.getZ()));
            check(qty(p,TORCH)==0 && qty(p,BOW)==0 && p.getQuestState(AiRecipeCounter.SCRIPT)==null,
                "no prior Gather the Flames state on "+p.getName());
        }
        try {
            AiStoreHunt.update(captain,Map.of(BOW,1),AiStoreLedger.ALL);
            check(AiRecipeQuest.choose(captain,first)==null,"no level-42 excursion to Forge of the Gods");
            for(var p:saved.keySet()){
                p.getStat().setLevel((byte)78);
                p.fullRestore();
            }
            AiStoreHunt.update(captain,Map.of(7581,1),AiStoreLedger.ALL);
            check(AiRecipeQuest.choose(captain,first)==null,"never substitute a quest's 60% scroll for an explicit 100% requirement");
            AiStoreHunt.update(captain,Map.of(BOW,1),AiStoreLedger.MATERIALS);
            check(AiRecipeQuest.choose(captain,first)==null,"materials-only mode does not request scrolls");
            AiStoreHunt.update(captain,Map.of(BOW,1),AiStoreLedger.ALL);
            AiArtisans.sync(captain);
            var leader=workers.values().stream().filter(b->b.getPlayer().getParty().isLeader(b.getPlayer())).findFirst().orElseThrow();
            var lead=leader.getPlayer();
            var order=AiRecipeQuest.choose(captain,lead);
            check(order!=null && order.quest()==617 && order.scroll()==BOW && order.need()==1200,"targeted Draconic Bow quest "+order);
            var alternate=AiRecipeQuest.choose(captain,lead,q->q!=617);
            check(alternate!=null && alternate.quest()==619 && alternate.need()==1000 && alternate.scroll()==BOW,
                "real random alternative when Gather the Flames is unavailable");
            check(lead.getParty().getMemberCount()==5,"five artisans remain together for a recipe");
            // Earlier inventory checks deliberately pin a peace flag. Simulate leaving town without
            // disturbing the other tests' nested zone state.
            int peace=0;
            while(lead.isInsideZone(ZoneId.PEACE)){
                lead.setInsideZone(ZoneId.PEACE,false);
                peace++;
            }
            // Rooney spawns at random among aggressive monsters. This fixture drives the quest
            // and movement manually with combat ticks paused. Avoid unrelated attacks that
            // correctly suspend the quest dialog until the worker has fought back.
            boolean hidden=lead.isInvisible();
            try {
                lead.setInvisible(true);
                quest(captain,leader,workers);
            } finally {
                lead.setInvisible(hidden);
                for(int i=0;i<peace;i++)lead.setInsideZone(ZoneId.PEACE,true);
            }
        } finally {
            AiStoreHunt.update(captain,previous);
            for(var b:workers.values()){
                var p=b.getPlayer();
                var old=saved.get(p);
                var state=p.getQuestState(AiRecipeCounter.SCRIPT);
                if(state!=null)state.exitQuest(true,false);
                b.getMove().reset();
                p.stopMove(null);
                p.setXYZ(old.x(),old.y(),old.z());
                p.getStat().setLevel((byte)old.level());
                p.fullRestore();
            }
            AiArtisans.sync(captain);
        }
        check(first.isInParty() && first.getParty().getMemberCount()==5,"worker party after the recipe trip");
        pass("Q617 Vulcan start, group torch credit, Rooney selected Draconic Bow once at 1200 and artisan deposited a real scroll");
    }

    private static void quest(Player captain,AiBot leader,Map<Integer,AiBot> workers) throws Exception {
        var p=leader.getPlayer();
        var journal=leader.getQuest();
        var script=ScriptManager.getInstance().getScript(AiRecipeCounter.SCRIPT);
        var vulcan=World.getNpc(31539);
        var rooney=AiRecipeCounter.find(p);
        check(script!=null && vulcan!=null && rooney!=null,"live quest and both smiths");
        walk(leader,p,vulcan);
        for(int i=0;i<3 && !p.hasQuestState(AiRecipeCounter.SCRIPT);i++)journal.tick();
        var state=p.getQuestState(AiRecipeCounter.SCRIPT);
        check(state!=null && state.isStarted() && journal.recipeScroll()==BOW && journal.isPartyQuest(),
            "leader accepts Gather the Flames at Vulcan "+journal.panelText());
        check(workers.values().stream().filter(b->b.getQuest().recipeScroll()==BOW).count()==1,"one recipient of party quest items");
        // The arena seeds the first 1199. The last torch must come from the original onKill script.
        give(p,TORCH,1199);
        journal.tick();
        check(qty(p,TORCH)==1199 && qty(p,BOW)==0 && state.isStarted(),
            "Vulcan must not trade 1000 torches for a random recipe");
        var mob=World.getNpc(21376);
        check(mob!=null && leader.getHunt().lowLevelKillContext(mob.getId()).contains("questTarget=true"),
            "leader targets real Forge of the Gods mobs "+journal.panelText());
        var ally=workers.get(34).getPlayer();
        var target=ally.getTarget();
        try {
            beside(p,mob);
            beside(ally,mob);
            ally.setTarget(mob);
            for(int i=0;i<100 && qty(p,TORCH)==1199;i++)script.onKill(mob,ally,false);
        } finally {
            ally.setTarget(target);
        }
        int torches=qty(p,TORCH);
        check(torches>=1200 && qty(ally,TORCH)==0,"assistant kill credited the sole quest holder");
        // Move the fixture back to Vulcan, never onto Rooney until the distance check has run.
        beside(p,vulcan);
        check(!AiRecipeCounter.inRange(p,rooney),"Vulcan is not in Rooney's interaction range");
        journal.tick();
        check(qty(p,TORCH)==torches && qty(p,BOW)==0,"no remote exchange and no random fallback");
        beside(p,rooney);
        AiStoreHunt.update(captain,Map.of(BOW,1),AiStoreLedger.OFF);
        journal.tick();
        check(journal.recipeScroll()==0 && state.isStarted() && qty(p,TORCH)==torches && qty(p,BOW)==0,
            "cancelling at the counter keeps every torch and the accepted quest");
        AiStoreHunt.update(captain,Map.of(BOW,1),AiStoreLedger.ALL);
        journal.orderRecipe(captain,p,System.currentTimeMillis()+61000L);
        walk(leader,p,rooney);
        // The movement pump can cross the interaction radius before the core finishes a cast or movement.
        // Run the normal quest loop until the exchange completes, without teleporting or forcing an interaction.
        long deadline=System.currentTimeMillis()+6000;
        do {
            journal.tick();
            if(qty(p,TORCH)!=torches || qty(p,BOW)!=0)break;
            Thread.sleep(140);
            leader.getMove().pump(p);
        } while(System.currentTimeMillis()<deadline);
        check(qty(p,TORCH)==torches-1200 && qty(p,BOW)==1,"real selected recipe received "+journal.panelText()
            +" inRange="+AiRecipeCounter.inRange(p,rooney)+" casting="+p.isCastingNow()+" distance="+p.calculateDistance3D(rooney)
            +" dead="+p.isDead()+" attacked="+leader.isUnderAttack()+" combat="+p.isInCombat());
        check(AiRecipeQuest.cargo(p)==BOW && AiRecipeQuest.choose(captain,p)==null && AiRecipeQuest.choose(captain,ally)==null,
            "a scroll awaiting delivery prevents a second trip");
        check(AiSocial.sellToNpc(p,p.getInventory().getItemByItemId(BOW),null)==0 && !AiMarket.surplusOf(leader).containsKey(BOW),
            "the actual reward is not a merchant or market lot");
        var box=AiStoreBox.of(id(captain));
        AiStoreAuto.clanTick(leader,p);
        check(qty(p,BOW)==1 && box.getInventoryItemCount(BOW,-1)==0,"no field deposit at Rooney");
        beside(p,World.getNpc(30300));
        p.setInsideZone(ZoneId.PEACE,true);
        try {
            AiStoreAuto.clanTick(leader,p);
            check(qty(p,BOW)==0 && box.getInventoryItemCount(BOW,-1)==1 && AiRecipeQuest.cargo(p)==0,
                "reward deposited at the owner's store");
            AiStoreHunt.update(captain,Map.of());
            AiArtisans.sync(captain);
            journal.tick();
            check(journal.recipeScroll()==0 && qty(p,TORCH)==torches-1200 && box.getInventoryItemCount(BOW,-1)==1,
                "demand cleared, no extra exchange");
            var stored=box.getItemByItemId(BOW);
            check(box.give(captain,List.of(captain),stored.getObjectId(),1),"real scroll can be withdrawn");
            captain.destroyItemByItemId(ItemProcessType.DESTROY,BOW,1,null,false);
        } finally {
            p.setInsideZone(ZoneId.PEACE,false);
            AiStoreAuto.clanTick(leader,p);
        }
    }
}

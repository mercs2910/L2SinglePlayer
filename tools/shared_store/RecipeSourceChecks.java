package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashSet;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.managers.ScriptManager;
import org.l2jmobius.gameserver.mechanics.script.Quest;

/** Secondary recipe sources. Disposable characters, actual scripts and links, no manual quest state changes. */
final class RecipeSourceChecks {
    static void verify(Player captain,Map<Integer,AiBot> workers) {
        var old=AiStoreHunt.items(captain);
        var leader=workers.values().stream().filter(b->b.getPlayer().isInParty() && b.getPlayer().getParty().isLeader(b.getPlayer())).findFirst().orElseThrow();
        var p=leader.getPlayer();
        int x=p.getX(),y=p.getY(),z=p.getZ(),level=p.getLevel();
        try {
            var products=AiStoreWorkshop.products();
            AiForgeOrder.select(products,Map.of(),null);
            int mapped=0;
            for(int scroll:RecipeData.getInstance().getAllItemIds()){
                if(!AiRecipeQuest.source(scroll))continue;
                var r=RecipeData.getInstance().getRecipeByItemId(scroll);
                var f=products.get(r.getItemId());
                check(f!=null && f.recipe()==r && AiForgeOrder.required(f) && f.bill().cost().get(scroll)==1,
                    "real quest variant in the workshop "+scroll);
                mapped++;
            }
            check(mapped==42,"all quest scrolls mapped "+mapped);
            check(!AiRecipeQuest.source(7581) && !AiRecipeQuest.source(57),"no quest for the admin scroll or currency");
            trial(captain,647,4963,46);
            trial(captain,358,6329,63);
            trial(captain,621,6847,68);
            trial(captain,622,6849,68);
            trial(captain,623,6851,71);
            trial(captain,619,6883,74);
            // The same script pages and hand-ins must also work through the artisan's own quest driver.
            run(captain,leader,647,4963,46);
            run(captain,leader,358,6329,63);
            run(captain,leader,621,6847,68);
            run(captain,leader,622,6849,68);
            run(captain,leader,623,6851,71);
            run(captain,leader,619,6883,74);
            run(captain,leader,642,8702,75);
            pass("42 quest scrolls reach the workshop, artisan driver handles seven additional quest paths");
        } finally {
            p.stopMove(null);
            p.setXYZ(x,y,z);
            p.getStat().setLevel((byte)level);
            p.fullRestore();
            AiStoreHunt.update(captain,old);
        }
        pass("real scripts for Q647, Q358, Q621/622, Q623 and Q619 with earned conditions and random outcomes");
    }

    private static void run(Player captain,AiBot leader,int id,int scroll,int level) {
        var p=leader.getPlayer();
        var plan=AiQuestPlan.get(id);
        var script=ScriptManager.getInstance().getScript(plan.script());
        var journal=new AiQuest(leader);
        p.getStat().setLevel((byte)level);
        p.fullRestore();
        AiStoreHunt.update(captain,Map.of(scroll,1),AiStoreLedger.ALL);
        at(p,plan.startNpc());
        if(id==622 || id==623 || id==619){
            // A previously accepted alternative must win over starting another quest.
            talk(p,script,plan,plan.startNpc());
        }
        journal.orderRecipe(captain,p,System.currentTimeMillis());
        check(journal.recipeScroll()==scroll,"artisan assignment for "+id+" got "+journal.recipeScroll());
        journal.tick();
        var state=p.getQuestState(plan.script());
        check(state!=null && state.isStarted(),"artisan started "+id+" "+journal.panelText());
        if(id==621 || id==622){
            for(int cond=1;cond<=7;cond++){
                if(!state.isCond(cond))continue;
                at(p,plan.step(cond).npc());
                journal.tick();
            }
        } else {
            if(id==642){
                give(p,8774,150);give(p,8775,1);
            } else {
                for(var item:plan.step(1).items()){
                    var mob=at(p,item.sources().stream().filter(n->World.getNpc(n)!=null).findFirst().orElseThrow());
                    int n=AiData.getCraftQuest(id).need();
                    give(p,item.id(),n-1);
                    for(int i=0;i<200 && qty(p,item.id())<n;i++)script.onKill(mob,p,false);
                    check(qty(p,item.id())>=n,"artisan picked up final ingredient "+item.id());
                }
            }
            at(p,plan.startNpc());
            journal.tick();
        }
        journal.tick();
        check(journal.recipeScroll()==0,"artisan finished "+id+" "+journal.panelText());
        int result=AiRecipeQuest.cargo(p);
        check(result>0 || id==621 || id==622 || id==623,"recorded quest reward for "+id);
        if(result>0){
            check(id!=642 || result==scroll,"Dinn's chosen reward");
            check(!AiMarket.surplusOf(leader).containsKey(result),"no merchant sale of reward "+result);
            at(p,30300);
            p.setInsideZone(ZoneId.PEACE,true);
            try {
                AiStoreAuto.pack(captain,leader,p);
                check(AiRecipeQuest.cargo(p)==0 && qty(p,result)==0,"artisan deposited reward from "+id+" item "+result);
                var box=AiStoreBox.of(id(captain));
                check(box.give(captain,java.util.List.of(captain),box.getItemByItemId(result).getObjectId(),1),"withdraw awarded scroll");
                captain.destroyItemByItemId(ItemProcessType.DESTROY,result,1,null,false);
            } finally {
                p.setInsideZone(ZoneId.PEACE,false);
            }
        }
        var pending=p.getQuestState(plan.script());
        if(pending!=null)pending.exitQuest(true,false);
    }

    private static Npc at(Player p,int id){
        var npc=World.getNpc(id);
        check(npc!=null && npc.isSpawned(),"spawned quest source "+id);
        p.setXYZ(npc.getX()+20,npc.getY(),npc.getZ());
        return npc;
    }

    private static void talk(Player p,Quest q,AiQuestPlan.Plan plan,int id){
        var npc=at(p,id);
        p.setLastQuestNpcObject(npc.getObjectId());
        String page=q.onTalk(npc,p); // Q358 itself awards the scroll during this call.
        var seen=new HashSet<String>();
        while(page!=null && page.endsWith(".htm")){
            var text=q.getHtm(p,page);
            check(text!=null,"quest dialog "+page);
            String event=AiQuest.pickLink(text,plan,seen);
            if(event==null)return;
            check(seen.add(event) && seen.size()<8 && !event.equals("31538-10.htm"),"valid recipe dialog "+event);
            page=q.onEvent(event,npc,p);
        }
    }

    private static void trial(Player captain,int id,int scroll,int level){
        var p=player("QSource"+id,55,false);
        p.setSpawned(true);
        var plan=AiQuestPlan.get(id);
        Quest q=ScriptManager.getInstance().getScript(plan.script());
        check(q!=null && AiRecipeQuest.source(scroll),"registered quest source "+scroll);
        AiStoreHunt.update(captain,Map.of(scroll,1),AiStoreLedger.ALL);
        if(id==647 || id==358 || id==621 || id==619){
            p.getStat().setLevel((byte)(level-1));
            check(AiRecipeQuest.choose(captain,p)==null,"minimum quest level "+id);
        }
        p.getStat().setLevel((byte)level);
        if(id==621){
            check(AiRecipeQuest.choose(captain,p).quest()==621,"prefer the first delivery before hunting");
            check(AiRecipeQuest.choose(captain,p,n->n!=621).quest()==622,"alternative delivery when the first route is unavailable");
        }
        talk(p,q,plan,plan.startNpc());
        var state=p.getQuestState(plan.script());
        check(state!=null && state.isCond(1),"start on a real NPC page "+id);
        var current=AiRecipeQuest.choose(captain,p);
        check(current!=null && current.quest()==id && current.scroll()==scroll,"resume active source "+id+" got "+current);
        if(id==621 || id==622){
            for(int cond=1;cond<=7;cond++){
                check(state.isCond(cond),"delivery "+id+" visit "+cond);
                talk(p,q,plan,plan.step(cond).npc());
            }
            check(qty(p,1062)+qty(p,6847)+qty(p,6849)+qty(p,6851)==1,"one delivery reward "+id);
            return;
        }
        var source=AiData.getCraftQuest(id);
        int required=source.need();
        check(current.need()==required,"quantity from server data "+id);
        // Seed all but the last unit. A real script kill must unlock the exchange.
        for(var need:plan.step(1).items()){
            give(p,need.id(),required-1);
            int monster=need.sources().stream().filter(n->World.getNpc(n)!=null).findFirst().orElseThrow();
            var mob=at(p,monster);
            for(int i=0;i<200 && qty(p,need.id())<required;i++)q.onKill(mob,p,false);
            check(qty(p,need.id())>=required,"earned quest item "+need.id());
        }
        int left=id==619?qty(p,7254)-required:0;
        talk(p,q,plan,plan.startNpc());
        int recipes=source.options().stream().filter(o->o.item()>0).mapToInt(o->qty(p,o.item())).sum();
        check(recipes==1 || (id==623 && recipes==0 && p.getAdena()>0),"one valid random result "+id);
        for(var need:plan.step(1).items())check(qty(p,need.id())==left,"paid in quest items "+need.id());
        if(id==619)check(state.isStarted(),"traded, did not quit the repeatable relic quest");
    }
}

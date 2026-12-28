package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Set;

import org.l2jmobius.gameserver.config.RatesConfig;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.managers.ScriptManager;

final class DinnQuestChecks {
    static void verify(Player ignored) {
        var p=player("DinnScout",55,false);
        p.getStat().setLevel((byte)78);
        p.setSpawned(true);
        var npc=World.getNpc(32105);
        var quest=ScriptManager.getInstance().getScript(AiDinnQuest.SCRIPT);
        check(quest!=null && npc!=null,"Dinn and his quest");
        p.setXYZ(npc.getX()+25,npc.getY(),npc.getZ());
        int scroll=8702;
        var response=quest.onTalk(npc,p);
        for(var next:new String[]{"32105-02.htm","32105-03.htm","32105-04.htm"}){
            var link=AiDinnQuest.link(p,npc,quest.getHtm(p,response),scroll);
            check(next.equals(link),"accept Dinn through "+next+" got "+link);
            response=quest.onEvent(link,npc,p);
        }
        check(p.getQuestState(AiDinnQuest.SCRIPT).isStarted(),"Dinn started");
        var original=AiQuestPlan.get(642).step(1);
        var hunt=AiDinnQuest.hunt(p,original);
        check(hunt.items().size()==2 && hunt.mobs().containsAll(Set.of(18344,22196)),"both hunting targets");
        give(p,8774,151);
        var eggs=AiDinnQuest.hunt(p,original);
        check(eggs.mobs().equals(Set.of(18344)) && eggs.spots().length>0 && eggs.items().size()==1,"only Ancient Eggs left");
        var page=quest.getHtm(p,quest.onTalk(npc,p));
        check(!AiDinnQuest.ready(p) && AiDinnQuest.link(p,npc,page,scroll)==null,"never sell tissue in place of a recipe");
        give(p,8775,1);
        check(AiDinnQuest.ready(p),"Dinn has both requirements");
        p.setXYZ(npc.getX()+25,npc.getY(),npc.getZ()+2000);
        check(AiDinnQuest.link(p,npc,page,scroll)==null,"no remote trade");
        p.setXYZ(npc.getX()+25,npc.getY(),npc.getZ());
        var link=AiDinnQuest.link(p,npc,page,scroll);
        check("32105-08.htm".equals(link),"request processing");
        var choices=quest.getHtm(p,quest.onEvent(link,npc,p));
        for(int i=0;i<=10;i++){
            check(("event_"+i).equals(AiDinnQuest.link(p,npc,choices,8690+i*2)),"listed Dinn reward "+i);
        }
        check(AiDinnQuest.link(p,npc,choices,8703)==null && AiDinnQuest.link(p,npc,choices.replace("event_6","event_11"),scroll)==null,
            "ignore unlisted recipes and altered pages");
        int adena=p.getAdena();
        quest.onEvent(AiDinnQuest.link(p,npc,choices,scroll),npc,p);
        check(qty(p,scroll)==1 && qty(p,8774)==1 && qty(p,8775)==0 && p.getAdena()==adena+(int)(44000*RatesConfig.RATE_QUEST_REWARD_ADENA),"real Dinn reward and exact costs");
        check(AiDinnQuest.link(p,npc,choices,scroll)==null,"cannot spend twice");
        give(p,8775,1);
        var tissue=AiDinnQuest.hunt(p,original);
        check(!tissue.mobs().contains(18344) && tissue.mobs().contains(22196) && tissue.spots().length>0,"a spare egg leaves only dinosaurs");
        pass("Dinn accepts egg and 150 tissues for chosen recipe, keeps surplus, rejects cash and remote hand-in");
    }
}

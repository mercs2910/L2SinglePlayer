package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Set;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.managers.ScriptManager;

final class RecipeCounterChecks {
    static void verify(Player p){
        var quest=ScriptManager.getInstance().getScript(AiRecipeCounter.SCRIPT);
        check(quest!=null,"Gather the Flames script is loaded");
        var page=quest.getHtm(p,AiRecipeCounter.PAGE);
        var allowed=Set.of(6881,6883,6885,6887,6891,6893,6895,6897,6899,7580);
        check(page!=null && AiQuest.links(quest,p,page).size()==allowed.size(),"real Rooney choice page");
        for(int recipe:allowed){
            check(AiRecipeCounter.offers(recipe) && Integer.toString(recipe).equals(AiRecipeCounter.link(page,recipe)),
                "listed recipe "+recipe);
        }
        for(int other:new int[]{-1,0,57,6889,7581}){
            check(!AiRecipeCounter.offers(other) && AiRecipeCounter.link(page,other)==null
                && AiRecipeCounter.link(page.replace("7580",Integer.toString(other)),other)==null,"unlisted reward "+other);
        }
        check(AiRecipeCounter.link(null,7580)==null && AiRecipeCounter.link(quest.getHtm(p,"31539-04.htm"),7580)==null
            && AiRecipeCounter.link(quest.getHtm(p,"32049-02.htm"),7580)==null
            && AiRecipeCounter.link(page.replace("7580","6881"),7580)==null
            && AiRecipeCounter.link(page.replace("GatherTheFlames","SomethingElse"),7580)==null,
            "no click on Vulcan, insufficient flames, missing link or foreign script");
        Npc npc=AiRecipeCounter.find(p);
        check(npc!=null && npc==World.getNpc(32049) && AiRecipeCounter.find(p)==npc,"current wandering Rooney");
        int x=p.getX(),y=p.getY(),z=p.getZ();
        try {
            p.setXYZ(npc.getX(),npc.getY(),npc.getZ()+Npc.INTERACTION_DISTANCE+10);
            check(!AiRecipeCounter.inRange(p,npc),"same room on another floor is out of range");
            p.setXYZ(npc.getX()+20,npc.getY(),npc.getZ());
            check(AiRecipeCounter.inRange(p,npc) && !AiRecipeCounter.inRange(p,null)
                && !AiRecipeCounter.inRange(p,World.getNpc(31539)),"current real counter in interaction range");
        } finally {
            p.setXYZ(x,y,z);
        }
        pass("live Rooney counter, ten exact recipes, blocked foreign pages, arbitrary events and out-of-range exchanges");
    }
}

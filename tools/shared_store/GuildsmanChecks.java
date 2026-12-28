package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.data.xml.RecipeData;

/** Q216 can resume at every material threshold without a saved in-memory itinerary. */
final class GuildsmanChecks {
    private static AiQuestPlan.Step next(int cond,int level,boolean artisan,Map<Integer,Integer> bag) {
        var q=AiQuestPlan.get(216);
        var asked=new HashSet<>(Set.of(30103,30210,30283,30298,30688,AiTraders.counterNpc()));
        var step=AiGuildsmanQuest.step(q,q.step(cond),asked,level,artisan,id->bag.getOrDefault(id,0));
        if ("talk".equals(step.kind()) && cond>=5) {
            check(step.xyz()!=null && step.xyz().length>=3 && !asked.contains(step.npc()),"return visit "+step);
        }
        return step;
    }

    private static void hunt(AiQuestPlan.Step step,int item,int amount,Set<Integer> mobs) {
        check("hunt".equals(step.kind()) && step.items().size()==1 && step.items().get(0).id()==item
            && step.items().get(0).count()==amount && step.mobs().equals(mobs) && step.spots().length>0,"Q216 hunt "+item);
        for (int[] spot:step.spots()) {
            check(mobs.stream().anyMatch(id->Arrays.stream(AiKb.spawnsOf(id)).anyMatch(p->Arrays.equals(spot,p))),
                "actual Q216 spawn "+item+" "+Arrays.toString(spot));
        }
    }

    static void verify() {
        var q=AiQuestPlan.get(216);
        check(q!=null && q.min()==35 && q.classes().equals(Set.of(54,56)) && q.marks().contains(3119),"Guildsman eligibility");
        var bag=new HashMap<Integer,Integer>();
        check(next(1,35,false,bag).npc()==30283 && next(2,35,false,bag).npc()==30103
            && next(4,35,false,bag).npc()==30283,"Altran and Valkon");
        var berry=next(3,35,false,bag);
        check(berry.items().get(0).id()==3121 && berry.mobs().equals(Set.of(20154,20155,20156)),"Mandragora Berry");
        bag.put(3123,1);
        bag.put(3124,1);
        check(next(5,35,false,bag).npc()==30210,"Norman letter");
        bag.remove(3123);
        bag.put(3126,1);
        check(next(5,35,false,bag).npc()==30688,"Duning receipt");
        bag.remove(3126);
        bag.put(3127,1);
        bag.put(3128,29);
        hunt(next(5,35,false,bag),3128,30,Set.of(20267,20268,20269,20270,20271));
        bag.put(3128,30);
        check(next(5,35,false,bag).npc()==30688,"Duning releases keys before Norman");
        bag.remove(3127);
        check(next(5,35,false,bag).npc()==30210,"Norman takes keys");
        bag.remove(3128);
        bag.put(3129,1);
        var sources=Map.of(3130,Set.of(20200,20201),3131,Set.of(20083),3132,Set.of(20202),3133,Set.of(20168));
        for(int id:sources.keySet())bag.put(id,70);
        for(var entry:sources.entrySet()) {
            bag.put(entry.getKey(),69);
            hunt(next(5,35,false,bag),entry.getKey(),70,entry.getValue());
            bag.put(entry.getKey(),70);
        }
        check(next(5,35,false,bag).npc()==30210,"all four materials to Norman");
        bag.clear();
        bag.put(3134,7);
        bag.put(3124,1);
        check("level".equals(next(5,35,true,bag).kind()) && next(5,36,true,bag).npc()==30298,"Pinter requires level 36");
        bag.remove(3124);
        bag.put(3135,1);
        bag.put(3136,60);
        bag.put(3137,1);
        var ants=next(5,36,true,bag);
        hunt(ants,3136,70,Set.of(20079,20080));
        check(Arrays.stream(ants.spots()).allMatch(p->p[2]>-4500),"ants above the tunnels");
        bag.put(3137,2);
        hunt(next(5,36,false,bag),3136,70,Set.of(20079,20080));
        check("talk".equals(next(5,36,true,bag).kind()),"Artisan can finish two amber batches at Pinter");
        bag.put(3136,70);
        check("talk".equals(next(5,36,false,bag).kind()),"Scavenger delivers all beads");
        var recipes=RecipeData.getInstance();
        var ring=AiStoreWorkshop.bill(recipes.getRecipeByItemId(3024)).times(7);
        check(ring.cost().equals(Map.of(3138,7,3134,7,1458,70)) && ring.gain().equals(Map.of(3139,7)) && ring.mp()==700,
            "seven real Journeyman Rings");
        var amber=AiStoreWorkshop.bill(recipes.getRecipeByItemId(3025));
        check(amber.cost().equals(Map.of(3137,1)) && amber.gain().equals(Map.of(3136,5)) && amber.mp()==100,"Amber Bead recipe");
        for(int made=0;made<=7;made++) {
            int left=7-made;
            bag.clear();
            bag.put(3139,made);
            bag.put(3134,left);
            bag.put(3138,left);
            if(left>0) {
                bag.put(1458,left*10-1);
                check(next(6,36,false,bag).npc()==AiTraders.counterNpc(),"obtain only missing crystals after ring "+made);
            }
            bag.put(1458,left*10);
            check(next(6,36,false,bag).npc()==30103,"craft at Valkon, turn in only seven rings");
        }
        pass("Q216 Norman and Duning errands, Pinter level, surface ants, dwarf recipes and partial rings");
    }
}

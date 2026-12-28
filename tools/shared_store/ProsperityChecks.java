package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.data.xml.RecipeData;

/** Q221. Reconstruct the next action from the journal and inventory at each hand-in. */
final class ProsperityChecks {
    private static AiQuestPlan.Step next(int cond, Map<Integer,Integer> bag) {
        var plan=AiQuestPlan.get(221);
        var asked=new HashSet<Integer>();
        if(cond==1) {
            for(int[] npc:plan.npcs()) asked.add(npc[0]);
            asked.add(30556); // Toma's coordinates come from the live spawn.
        }
        var step=AiProsperityQuest.step(plan,plan.step(cond),asked,id->bag.getOrDefault(id,0),()->bag.getOrDefault(1867,0),37);
        if("talk".equals(step.kind())) {
            check(!asked.contains(step.npc()) && (step.npc()==30556 || (step.xyz()!=null && step.xyz().length>=3)),
                "Q221 return visit to "+step.title());
        }
        return step;
    }

    private static void talk(Map<Integer,Integer> bag, int npc) {
        var step=next(1,bag);
        check("talk".equals(step.kind()) && step.npc()==npc,"Q221 expected "+npc+" with "+bag+", got "+step.title());
    }

    private static void hunt(AiQuestPlan.Step step, int item, int amount, Set<Integer> mobs) {
        check("hunt".equals(step.kind()) && step.items().size()==1 && step.items().get(0).id()==item
            && step.items().get(0).count()==amount && step.mobs().equals(mobs) && step.spots().length>0,
            "Q221 hunt for "+item+" x"+amount);
    }

    private static void reserves() {
        check(AiGuildsmanQuest.ringCrystals(5,0)==0,"the ring craft is not active yet");
        for(int made=0;made<=7;made++) {
            int crystals=AiGuildsmanQuest.ringCrystals(6,made);
            check(crystals==10*(7-made),"Q216 private D crystals after ring "+made);
        }
        check(AiProsperityQuest.reserve(1,1867,id->0)==100,"Q221 keep hides on the way to Maryse");
        for(int proof:new int[]{3254,3259,3241}) {
            check(AiProsperityQuest.reserve(1,1867,id->id==proof?1:0)==0,"release hides after payment "+proof);
        }
        for(int cond=1;cond<=9;cond++) {
            int needed=AiProsperityQuest.reserve(cond,1458,id->0);
            check(needed==((cond>=4 && cond<=8)?10:0),"Q221 private D crystals on step "+cond);
        }
        check(AiProsperityQuest.reserve(8,1458,id->id==3030?1:0)==0,"release crystals after the craft");
        var sell=new HashMap<>(Map.of(1867,102,1458,29,1864,5));
        AiMarket.keepForProofs(sell,id->id==1458?AiGuildsmanQuest.ringCrystals(6,4):AiProsperityQuest.reserve(1,id,item->0));
        check(sell.equals(Map.of(1867,2,1864,5)),"only spare hides and unrelated materials can be sold or pooled");
        sell.put(1458,10);
        AiMarket.keepForProofs(sell,id->AiProsperityQuest.reserve(8,id,item->0));
        check(!sell.containsKey(1458) && sell.get(1867)==2,"an exact key batch stays private");
    }

    private static void tower() {
        var q=AiQuestPlan.get(221);
        var asked=new HashSet<>(Set.of(30483,30484));
        for(int cond: new int[]{5,8}) {
            var box=q.step(cond);
            var entrance=AiProsperityQuest.towerRoute(box,10580,118027,-3672,asked);
            check(entrance.npc()==30483 && entrance.xyz()[2]>-5000 && !asked.contains(30483),"Mozella from Nikola");
            check(AiProsperityQuest.towerRoute(box,15443,119719,-3600,asked).npc()==30483,"no box from the marsh above it");
            check(AiProsperityQuest.towerRoute(box,17776,113968,-11671,asked).npc()==30622,"stay on the first floor");
            var back=q.step(cond+1);
            var exit=AiProsperityQuest.towerRoute(back,15443,119719,-12086,asked);
            check(exit.npc()==30484 && exit.xyz()[2]<-10500 && !asked.contains(30484),"exit via Ponti");
            check(AiProsperityQuest.towerRoute(back,17253,114232,-3440,asked)==back,"continue after exit");
        }
        var ants=next(7,Map.of());
        check(AiProsperityQuest.towerRoute(ants,17253,114232,-3440,asked)==ants,"marsh hunt stays outside");
    }

    static void verify() {
        reserves();
        tower();
        var q=AiQuestPlan.get(221);
        check(q!=null && q.min()==37 && q.classes().equals(Set.of(54,56)) && q.marks().contains(3238),"Q221 dwarf proof");
        var bag=new HashMap<Integer,Integer>();
        bag.put(3239,1);
        talk(bag,30466);
        bag.put(3264,1);
        bag.put(3265,19);
        hunt(next(1,bag),3265,20,Set.of(20154,20155,20156,20223));
        bag.put(3265,20);
        // A restarted artisan already has 20 petals and four moss. The journal alone
        // has no ant locations, so a resume must use the loaded NPC data.
        bag.put(3266,4);
        var moss=next(1,bag);
        hunt(moss,3266,10,Set.of(20228));
        var antSpawns=AiKb.spawnsOf(20228);
        check(AiKb.isReady() && moss.spots().length>1 && java.util.Arrays.stream(moss.spots()).allMatch(
            point->java.util.Arrays.stream(antSpawns).anyMatch(spawn->java.util.Arrays.equals(point,spawn))),
            "Q221 resumes at Giant Crimson Ant spawns with four moss after a restart");
        bag.put(3266,10);
        talk(bag,30466);
        bag.keySet().removeAll(Set.of(3264,3265,3266));
        bag.put(3267,1);
        talk(bag,30620);
        bag.remove(3267);
        bag.put(3243,1);
        talk(bag,30597);
        bag.put(3242,1);
        talk(bag,30005);
        bag.put(3428,1);
        talk(bag,30368);
        bag.remove(3428);
        bag.put(3244,1);
        talk(bag,30531);
        bag.put(3246,1);
        int[] debtors={30517,30519,30555,30554,30556};
        int[] payments={3252,3253,3263,3257,3256};
        for(int i=0;i<5;i++) bag.put(3247+i,1);
        for(int i=0;i<5;i++) {
            talk(bag,30532+i);
            bag.remove(3247+i);
            talk(bag,debtors[i]);
            bag.put(payments[i],1);
            if(i==1) {
                talk(bag,30553);
                bag.put(3255,1);
                bag.put(1867,99);
                var hides=next(1,bag);
                hunt(hides,1867,100,Set.of(22025));
                check(hides.spots().length>=2 && java.util.Arrays.stream(hides.spots()).allMatch(p->p[0]>=119800 && p[0]<=121000 && p[1]>=-145000),
                    "stay out of the bandit captains and their packs");
                bag.put(1867,100);
                // Listed hides cannot complete a hunt. Conversely, stock in the private warehouse counts.
                var listed=AiProsperityQuest.step(q,q.step(1),new HashSet<>(),id->bag.getOrDefault(id,0),()->95,43);
                hunt(listed,1867,105,Set.of(20604));
                check(listed.spots().length>=2 && java.util.Arrays.stream(listed.spots()).allMatch(p->p[0]<111000 && p[1]>87000),
                    "higher-level dwarves have a Lakin camp away from captains and their minions");
                bag.put(1867,60);
                var stored=AiProsperityQuest.step(q,q.step(1),new HashSet<>(),id->bag.getOrDefault(id,0),()->100,43);
                check(stored.npc()==30553 && "talk".equals(stored.kind()),"use the last 40 from personal storage");
                bag.put(1867,100);
                talk(bag,30553);
                bag.keySet().removeAll(Set.of(3255,1867));
                bag.put(3254,1);
            }
            talk(bag,30532+i);
            bag.remove(payments[i]);
            bag.remove(3254);
            bag.put(3258+i,1);
        }
        talk(bag,30531);
        check(next(2,Map.of(3241,1,3242,1,3243,1,3244,1)).npc()==30104 && next(3,Map.of(3268,1)).npc()==30104,
            "four proofs and the level 38 follow-up go to Parman");
        check(next(4,Map.of(1458,9)).npc()==AiTraders.counterNpc() && next(4,Map.of(1458,10)).npc()==30621,
            "buy the missing D crystals before leaving Giran");
        check(next(5,Map.of(3270,1)).npc()==30622 && next(6,Map.of(3271,1)).npc()==30621,"imprint to Nikola");
        var recipe=RecipeData.getInstance().getRecipeByItemId(3023);
        var bill=AiStoreWorkshop.bill(recipe);
        check(recipe.getId()==314 && recipe.getLevel()==1 && bill.cost().equals(Map.of(3273,20,3274,10,3275,10,1458,10))
            && bill.gain().equals(Map.of(3030,1)) && bill.mp()==100,"real Key of Titan bill");
        bag.clear();
        bag.putAll(bill.cost());
        bag.put(3023,1);
        bag.put(3272,1);
        var camps=Map.of(3273,Set.of(20157,20230,20232,20234),3274,Set.of(20231),3275,Set.of(20233));
        for(var e:camps.entrySet()) {
            int amount=bill.cost().get(e.getKey());
            bag.put(e.getKey(),amount-1);
            hunt(next(7,bag),e.getKey(),amount,e.getValue());
            bag.put(e.getKey(),amount);
        }
        check(next(8,bag).npc()==30622,"craft at the box");
        bag.remove(1458);
        check(!"hunt".equals(next(7,bag).kind()) && next(8,bag).npc()==AiTraders.counterNpc(),"never hunt D crystals");
        check(next(8,Map.of(3030,1)).npc()==30622 && next(9,Map.of(3245,1)).npc()==30104,"key is not crafted twice");
        pass("Q216 and Q221 surplus reserves, four proofs, five collections, two Maryse visits, Titan Key recipe, both tower visits and marsh hunts");
    }
}

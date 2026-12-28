package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.check;
import static org.l2jmobius.gameserver.aibots.CombatArena.pass;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Q231 has just two journal steps even when the artisan returns after a restart. */
final class MaestroChecks {
    private final AiQuestPlan.Plan plan=AiQuestPlan.get(231);
    private final Set<Integer> asked=new HashSet<>();
    private final Map<Integer,Integer> bag=new HashMap<>();
    private int balanki;

    private AiQuestPlan.Step next(){
        return AiMaestroQuest.step(plan,plan.step(1),asked,balanki,id->bag.getOrDefault(id,0));
    }

    private void visit(int npc){
        asked.add(npc);
        var step=next();
        check(step.kind().equals("talk") && step.npc()==npc && !asked.contains(npc),"Q231 visit "+npc+" with "+bag);
        check(npc==30556 || step.xyz()!=null,"Q231 fixed coordinates for "+npc);
    }

    private void path(){
        check(plan!=null && plan.min()==39 && plan.marks().contains(2867),"Mark of Maestro");
        visit(30536);
        bag.put(2871,1);
        visit(30556);
        String link="<a action=\"bypass Script "+plan.script()+" ";
        String deadEnd=link+"30556-05.htm\">Press the button.</a>";
        String working=link+"30556-04.htm\">Do not press the button</a>";
        check("30556-04.htm".equals(AiQuest.pickLink(deadEnd+working,plan,Set.of())),"the second page opens the real teleport");
        check("30556-05.htm".equals(AiQuest.pickLink(deadEnd,plan,Set.of())),"do not invent a missing link");
        check("TELEPORT".equals(AiQuest.pickLink("<a action=\"bypass -h Script "+plan.script()+" TELEPORT\">Press the button.</a>",plan,Set.of())),"Toma's test button");
        bag.remove(2871);
        bag.put(2916,1);
        visit(30556);
        bag.remove(2916);
        bag.put(2872,5);
        visit(30536);
        bag.remove(2872);
        bag.put(2866,1);

        visit(30533);
        balanki=1;
        visit(30671);
        bag.put(2869,1);
        var eye=next();
        check(eye.kind().equals("hunt") && eye.mobs().equals(Set.of(27133)) && eye.spots().length>0
            && eye.items().getFirst().id()==2870,"hunt the Evil Eye Lord only after obtaining the portrait");
        bag.put(2870,1);
        visit(30671);
        bag.remove(2869);
        bag.remove(2870);
        bag.put(2868,1);
        balanki=2;
        visit(30533);
        bag.remove(2868);
        bag.put(2864,1);
        balanki=3;

        visit(30535);
        bag.put(2873,1);
        visit(30673);
        bag.remove(2873);
        bag.put(2875,1);
        var antidote=next();
        check(antidote.kind().equals("hunt") && antidote.mobs().equals(Set.of(20225,20229,20233))
            && antidote.spots().length>0 && antidote.items().size()==3,"three sources of Lorain's antidote");
        bag.put(2876,10);
        bag.put(2877,9);
        bag.put(2878,10);
        check(next().mobs().equals(Set.of(20233)),"a single missing web needs only Marsh Spiders");
        bag.put(2877,10);
        visit(30673);
        bag.clear();
        bag.putAll(Map.of(2864,1,2866,1,2874,1));
        visit(30535);
        check(plan.step(2).npc()==30531,"the three recommendations go to Lockirin");
    }

    static void verify(){
        new MaestroChecks().path();
        pass("Q231 follows Arin, Balanki and Filaur through Toma's teleport, Croto's necklace and Lorain's antidote");
    }
}

package org.l2jmobius.gameserver.aibots;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Q219. The same journal condition covers two jobs and three hand-ins. */
final class FateChecks {
    private static AiQuestPlan.Step next(Map<Integer,Integer> bag, Set<Integer> asked) {
        var plan = AiQuestPlan.get(219);
        return AiFateQuest.step(plan, plan.step(17), asked, id -> bag.getOrDefault(id, 0));
    }

    private static void talk(Map<Integer,Integer> bag, Set<Integer> asked, int npc) {
        var step = next(bag, asked);
        if (step.cond() != 17 || !"talk".equals(step.kind()) || step.npc() != npc
                || step.xyz() == null || step.xyz().length < 3 || asked.contains(npc)) {
            throw new AssertionError("Q219 cannot talk to " + npc + " with " + bag);
        }
        asked.add(npc);
    }

    private static void hunt(Map<Integer,Integer> bag, int item, int amount, int mob) {
        var step = next(bag, new HashSet<>());
        if (step.cond() != 17 || !"hunt".equals(step.kind()) || step.items().size() != 1
                || step.items().getFirst().id() != item || step.items().getFirst().count() != amount
                || !step.mobs().equals(Set.of(mob)) || step.spots().length == 0) {
            throw new AssertionError("Q219 should hunt " + mob + " for item " + item + " with " + bag);
        }
    }

    static void verify() {
        var asked = new HashSet<>(Set.of(30419));
        talk(Map.of(), asked, 31845);
        hunt(Map.of(3193, 1), 3196, 10, 20270);
        // After a reconnect, nine of any one kind still requires its own camp.
        var skulls = Map.of(3194, 20554, 3195, 20600, 3196, 20270, 3197, 20582);
        var bag = new HashMap<>(Map.of(3193, 1, 3194, 10, 3195, 10, 3196, 10, 3197, 10));
        skulls.forEach((item, mob) -> {
            bag.put(item, 9);
            hunt(bag, item, 10, mob);
            bag.put(item, 10);
        });
        talk(bag, asked, 31845);
        talk(Map.of(3198, 1), asked, 31850);
        hunt(Map.of(3198, 1, 3199, 1), 3200, 1, 27079);
        talk(Map.of(3198, 1, 3199, 1, 3200, 1), asked, 31850);
        talk(Map.of(3198, 1, 3201, 1), asked, 30419);
        // Either NPC may have been visited first by the player.
        hunt(Map.of(3199, 1), 3200, 1, 27079);
        talk(Map.of(3201, 1), new HashSet<>(), 31845);
        System.out.println("PROBE PASS Q219 four skull camps, Black Willow leaf, both exchanges and Arkenia");
    }
}

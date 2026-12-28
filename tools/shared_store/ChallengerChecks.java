package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.check;
import static org.l2jmobius.gameserver.aibots.CombatArena.pass;

/** Q211 route decisions must use altitude, including after a restart inside the mine. */
final class ChallengerChecks {
    static void verify() {
        check(AiChallengerQuest.mineStage(115120,-178112,-907)==-1,"ordinary travel before Wirphy's teleport");
        check(AiChallengerQuest.mineStage(171946,-173352,3445)==0,"Mithril Mines arrival");
        int upper=AiChallengerQuest.mineStage(176742,-173543,3178);
        int lower=AiChallengerQuest.mineStage(176742,-173543,-2830);
        check(upper>0 && lower>upper,"overlapping mine floors are not interchangeable");
        // 19:13:14.147. Threat avoidance takes the player back past the previous fork.
        int fork=AiChallengerQuest.mineStage(185928,-174472,-3824);
        int detour=AiChallengerQuest.mineStage(186520,-173800,-3872);
        int[] forward=AiChallengerQuest.mineWaypoint(fork,fork);
        check(fork>detour && forward!=null && forward[0]==186648 && forward[1]==-177992,"lower mine fork");
        check(AiChallengerQuest.mineWaypoint(detour,fork)==forward,"do not reverse a detour at the previous fork");
        check(AiChallengerQuest.mineWaypoint(-1,fork)==null,"leave ordinary travel in charge in town");
        check(AiChallengerQuest.mineWaypoint(0,fork)==AiChallengerQuest.mineWaypoint(0,0),"restart at the entrance after town");
        var expected=AiQuestPlan.get(211).step(9);
        check(expected.mobs().contains(27114),"Succubus Queen in the installed journal");
        int[] boss=expected.spots()[0];
        int last=AiChallengerQuest.mineStage(boss[0],boss[1],boss[2]);
        check(last>lower && AiChallengerQuest.mineWaypoint(last,last)==null,"stop at the Queen");
        int[] here={171946,-173352,3445};
        for(int i=0;i<last;i++){
            int[] dest=AiChallengerQuest.mineWaypoint(i,i);
            check(dest!=null && AiChallengerQuest.mineStage(dest[0],dest[1],dest[2])==i+1,"advance at mine turn "+i);
            check(Math.hypot(dest[0]-here[0],dest[1]-here[1])<AiMove.GEO_GOAL,"local geodata search at turn "+i);
            check(dest[0]!=175066 || dest[1]!=-176468 || dest[2]!=2598,"no intermediate floating mine node");
            here=dest;
        }
        pass("Q211 Mithril Mines route resumes on the correct floor and ends at the Succubus Queen");
    }
}

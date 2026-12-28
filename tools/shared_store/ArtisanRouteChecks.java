package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Map;
import java.util.Set;

/** Installed Interlude data, real level penalties and both careers before the class change. */
final class ArtisanRouteChecks {
    static void verify(Map<Integer,AiBot> workers) {
        check(AiArtisans.catchUp(11,16,true) && !AiArtisans.catchUp(13,16,true),"apprentice catches up before retrying a high-level camp");
        check(!AiArtisans.catchUp(21,26,false) && AiArtisans.catchUp(21,31,false),"ordinary band after promotion");
        check(AiArtisanRoute.keepPlan(true,65000,false,true,18,19),"another member joining must not reverse the trip");
        check(!AiArtisanRoute.keepPlan(true,65000,false,true,18,17),"reconsider a camp when the party gets weaker");
        check(!AiArtisanRoute.keepPlan(true,240000,false,true,18,18),"eventually recheck the route");
        check(!AiArtisanRoute.keepPlan(false,65000,false,true,18,18),"retry an empty route after 30 seconds");
        check(!AiArtisanRoute.earnFirst(false,10,100) && AiArtisanRoute.earnFirst(false,15,100),
            "early recipe hunt first, then earn the next fare");
        check(AiArtisanRoute.earnFirst(true,15,1400) && !AiArtisanRoute.earnFirst(true,15,2500),"fund return trip before leaving camp");
        check(AiArtisanRoute.recoveryLevel(15,17,100,7,3)==9 && AiArtisanRoute.recoveryLevel(15,16,4000,0,0)==16,
            "death spiral lowers hunting level only while necessary");
        check(AiArtisanRoute.recoveryCamp(AiData.getZone(71),19,true)
            && !AiArtisanRoute.recoveryCamp(AiData.getZone(115),19,true),"safe solo recovery on real starter camps");
        var missing=Set.of(2135,2136,2137,2138,1814,1804,3032);
        var hemp=AiArtisanRoute.select(missing,10,13,true,z->true);
        check(hemp!=null && hemp.zone().id()==33 && hemp.mobs().contains(20326),"Goblin Scout for the first expiring scroll");
        check(hemp.zone().spots().length>0 && java.util.Arrays.stream(hemp.zone().spots()).allMatch(s ->
            java.util.Arrays.stream(AiKb.spawnsOf(20326)).anyMatch(g->g[0]==s[0] && g[1]==s[1] && g[2]==s[2])),"walk to actual scout spawns, not the nearest toad");
        var drops=AiArtisanRoute.select(missing,8,10,false,z->true);
        check(drops!=null && !drops.mobs().contains(20326) && AiData.getFarmMobs(2135).stream()
            .anyMatch(m->m.zoneId()==drops.zone().id() && !m.spoil()),"non-spoiler needs a real drop");
        var steel=AiArtisanRoute.select(Set.of(2137,2138),10,12,true,z->true);
        check(steel!=null && steel.zone().id()==31 && steel.mobs().containsAll(Set.of(20307,20447)),"steel and bone powder together");
        var alternative=AiArtisanRoute.select(missing,10,13,true,z->z.id()!=33);
        check(alternative!=null && alternative.zone().id()!=33,"unreachable camp skipped");
        check(AiArtisanRoute.select(missing,10,13,true,z->false)==null,"no forced unreachable zone");
        check(AiArtisanRoute.select(Set.of(2135,2137),19,22,true,z->true)==null,"outgrown sources dropped");
        check(AiArtisanRoute.select(Set.of(1804,3032),10,13,true,z->true)==null,"D shots cannot lead an apprentice to dangerous monsters");
        var shots=AiArtisanRoute.select(Set.of(1804,3032),21,23,true,z->AiData.dungeonOf(z.id())==null);
        check(shots!=null && shots.mobs().stream().anyMatch(id->AiData.getFarmMobs(3032).stream()
            .anyMatch(m->m.npcId()==id) || AiData.getFarmMobs(1804).stream().anyMatch(m->m.npcId()==id)),"available D shot recipe zone");
        var scout=workers.get(55).getPlayer();
        var smith=workers.get(57).getPlayer();
        var mate=workers.get(17).getPlayer();
        check(!AiSpoiler.is(scout),"no spoil priority before the skills");
        for(var dwarf:java.util.List.of(scout,smith)) {
            for(int skill:new int[]{254,42})dwarf.addSkill(org.l2jmobius.gameserver.data.xml.SkillData.getInstance().getSkill(skill,1),false);
        }
        try {
            check(AiSpoiler.shares(scout,mate) && !AiSpoiler.shares(smith,mate) && AiSpoiler.reserve(scout)>0,
                "only the intended apprentice covers party targets");
        } finally {
            for(var dwarf:java.util.List.of(scout,smith))for(int skill:new int[]{254,42})dwarf.removeSkill(dwarf.getKnownSkill(skill),false);
        }
        pass("early resource and ammunition routes, real source deadlines, availability, bounds, apprentice spoil");
    }
}

package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Map;
import java.util.Set;

/** Installed Interlude data, real level penalties and both careers before the class change. */
final class ArtisanRouteChecks {
    static void verify(Map<Integer,AiBot> workers) {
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

package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.Map;
import java.util.Set;

/** Installed Interlude data, real level penalties and both careers before the class change. */
final class ArtisanRouteChecks {
    static void ammoRoute() {
        check(AiQuest.materialReserve(20000,52390)==18000 && AiQuest.materialReserve(90000,52390)==54490
            && AiQuest.materialReserve(100000,0)==0,"partly funded proof keeps money for crystals, the return fare and supplies");
        check(AiArtisanRoute.select(Set.of(3953),27,27,true,z->z.id()==283 || z.id()==284)==null,
            "recovering workers avoid the stronger guards even when the supplier itself is in range");
        int cap=AiArtisanRoute.recipeCap(27,22,false,false);
        check(cap==23 && AiArtisanRoute.recipeCap(27,22,true,true)==22,"equipment and recent deaths limit the collector's route");
        check(AiArtisanRoute.recipeCap(27,22,true,false)==25 && AiArtisanRoute.recipeCap(22,22,true,false)==22,"prepared collector still respects the party cap");
        check(AiArtisanRoute.recipeCap(13,10,false,true)==13 && AiArtisanRoute.recipeCap(46,41,false,true)==46,"other grades keep their routes");
        var blessed=AiArtisanRoute.select(Set.of(3953),24,cap,true,z->AiData.dungeonOf(z.id())==null);
        check(blessed==null || blessed.mobs().stream().allMatch(Set.of(20353,20060,20204)::contains),
            "only safe outdoor sources of Blessed Spiritshot D or ordinary hunting at level 22");
        check(AiArtisanRoute.select(Set.of(3953),24,cap,true,z->z.id()==283 || z.id()==284)==null,
            "both overlapping Orc Barracks camps are unsafe for a level 22 collector");
        var later=AiArtisanRoute.select(Set.of(3953),27,AiArtisanRoute.recipeCap(30,27,true,false),true,z->z.id()==283 || z.id()==284);
        check(later!=null && later.mobs().contains(20498),"Turek Supplier becomes a valid source at level 27");
    }

    private static void recovery(int level,int dp,int cash,int wh,int bag,int expected) {
        var worn=new long[12];
        java.util.Arrays.fill(worn,9_000_000_000L);
        var id=AiBrain.recoveryFor(level);
        var s=new AiBrain.Snapshot(level,AiBrain.profile(java.util.List.of(32,31,0)),cash,Map.of(id,bag,1463,1),
            Map.of(57,wh),worn,1,false,0,0,0,false,0,4100,dp,0);
        var trip=AiBrain.planTrip(s,40,AiSupply.Rates.NONE,false,true);
        check(trip.supplies().getOrDefault(id,0)==expected && trip.supplyFromBank()==wh,
            "recovery before a full shot order while keeping the road reserve "+trip.reason());
        if (dp==0) check(trip.equals(AiBrain.planTrip(s,40,AiSupply.Rates.NONE,false)),"ordinary budget without a penalty");
    }

    static void verify(Map<Integer,AiBot> workers) {
        check(!AiArtisanRoute.canPayClass(1_000_359,1_000_000) && AiArtisanRoute.canPayClass(1_004_100,1_000_000),
            "a self-funded second transfer leaves enough for the return trip");
        recovery(21,15,19767,0,0,3);
        recovery(21,1,8900,0,0,1);
        recovery(21,1,8899,0,0,0);
        recovery(21,1,8900,0,1,0);
        recovery(21,0,19767,0,0,0);
        recovery(21,1,4200,4700,0,1);
        recovery(21,15,76100,0,2,13);
        recovery(19,1,6100,0,0,1);
        check(AiArtisans.recoveryTop(31,21)==30 && AiArtisans.recoveryTop(30,30)==30,
            "leave the stronger senior to hunt solo instead of excluding the injured worker");
        check(AiArtisans.escortTop(30,16,20,18,java.util.List.of(28,27,30))==27
            && AiArtisans.escortTop(29,16,20,29,java.util.List.of(28))==29,
            "two badly injured workers at 16 and 18 need a real escort, including a recovering smith");
        check(AiArtisans.escortTop(30,11,20,27,java.util.List.of())==20
            && AiArtisans.escortTop(30,11,15,27,java.util.List.of(30))==20,
            "a second injured member cannot pull level 11 trainees to level 22 camps without a helper");
        check(AiArtisans.escortTop(58,37,20,0,java.util.List.of(58,51,49))==49
            && AiArtisans.escortTop(58,37,20,0,java.util.List.of(58,51))==51,
            "clerics 37 and 40 between trials hunt with the level 49 bard or the nearest available dwarf");
        check(AiArtisans.escortTop(58,37,20,0,java.util.List.of(58))==46
            && AiArtisans.escortTop(58,37,12,0,java.util.List.of(49))==49,
            "respect the configured inclusive XP cutoff, do not invite a 58 to carry a 37");
        check(AiArtisans.leadRank(1,true)<AiArtisans.leadRank(9,false)
            && AiArtisans.leadRank(9,false)<AiArtisans.leadRank(15,false)
            && AiArtisans.leadRank(0,false)<AiArtisans.leadRank(0,true),"use the fittest available fighter to lead");
        check(AiArtisans.catchUp(11,16,true) && !AiArtisans.catchUp(13,16,true),"apprentice catches up before retrying a high-level camp");
        check(!AiArtisans.catchUp(21,26,false) && AiArtisans.catchUp(21,31,false),"ordinary band after promotion");
        check(AiArtisanRoute.keepPlan(true,65000,false,true,18,19),"another member joining must not reverse the trip");
        check(!AiArtisanRoute.keepPlan(true,65000,false,true,18,17),"reconsider a camp when the party gets weaker");
        check(!AiArtisanRoute.keepPlan(true,240000,false,true,18,18),"eventually recheck the route");
        check(!AiArtisanRoute.keepPlan(false,65000,false,true,18,18),"retry an empty route after 30 seconds");
        check(!AiArtisanRoute.earnFirst(false,10,100) && AiArtisanRoute.earnFirst(false,15,100),
            "early recipe hunt first, then earn the next fare");
        check(AiArtisanRoute.earnFirst(true,15,1400) && !AiArtisanRoute.earnFirst(true,15,2500),"fund return trip before leaving camp");
        check(AiArtisanRoute.needsEscort(1,15,458) && !AiArtisanRoute.needsEscort(1,1,458)
            && !AiArtisanRoute.needsEscort(1,3,10000) && !AiArtisanRoute.needsEscort(2,6,800),"stay with the party when too weak to earn the fare alone");
        check(AiArtisanRoute.recoverLocally(false,1,226,true) && AiArtisanRoute.recoverLocally(true,1,2200,true)
            && !AiArtisanRoute.recoverLocally(true,1,3500,true) && !AiArtisanRoute.recoverLocally(false,1,5,false)
            && !AiArtisanRoute.recoverLocally(false,0,0,true),"earn the return fare locally without breaking up a nearby party");
        check(AiArtisanRoute.needsRest(1,15,0.58) && !AiArtisanRoute.needsRest(1,15,0.80)
            && !AiArtisanRoute.needsRest(1,2,0.58) && !AiArtisanRoute.needsRest(2,15,0.58),
            "wounded apprentices recover before starting a fresh pull");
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
        ammoRoute();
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

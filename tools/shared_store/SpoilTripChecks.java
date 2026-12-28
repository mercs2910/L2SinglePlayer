package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;
import static org.l2jmobius.gameserver.aibots.StoreChecks.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** Exercise the captain's actual desk commands, physical parties and permanent roster in the private arena. */
final class SpoilTripChecks {
    @SuppressWarnings("unchecked")
    private static Map<String,Object> outing(Map<String,Object> desk,boolean active,int dd) {
        var panel=(Map<String,Object>)desk.get("artisans");
        check(panel!=null && panel.get("outing") instanceof Map<?,?>,"missing outing controls "+desk.get("note"));
        var trip=(Map<String,Object>)panel.get("outing");
        check(Boolean.valueOf(active).equals(trip.get("active")) && field(trip,"dd")==dd,
            "expected outing active="+active+" dd="+dd+" got "+trip+" "+desk.get("note"));
        check(AiSpoilTrip.active(captain)==active,"desk and server disagree on outing");
        return trip;
    }

    private static void party(Player leader,List<AiBot> bots) {
        var group=leader.getParty();
        check(group!=null && group.isLeader(leader) && group.getMemberCount()==bots.size()+1,
            "party of "+leader.getName()+" expected "+(bots.size()+1)+" members");
        for(var bot:bots)check(bot.getPlayer().getParty()==group && group.containsPlayer(bot.getPlayer()),
            "missing from "+leader.getName()+"'s party: "+bot.getName());
    }

    private static void target(List<AiBot> workers) {
        var previous=captain.getTarget();
        var mob=new Monster(NpcData.getInstance().getTemplate(20001));
        mob.disableCoreAI(true);
        mob.spawnMe(captain.getX()+60,captain.getY(),captain.getZ());
        try {
            mob.setInvul(false);
            mob.setCurrentHp(mob.getMaxHp());
            captain.setTarget(mob);
            check(captain.getTarget()==mob,"captain selected the test monster");
            for(var bot:workers) {
                check(AiAssist.monster(bot.getPlayer(),captain)==mob,"artisan assists on a monster "+bot.getName());
                check(!AiAssist.on(bot.getName(),captain.getName()),"no general PvP assist "+bot.getName());
            }
            var player=workers.getFirst().getPlayer();
            captain.setTarget(player);
            check(captain.getTarget()==player && AiAssist.monster(workers.getLast().getPlayer(),captain)==null,
                "a player target is never an outing monster");
        } finally {
            captain.setTarget(previous);
            mob.deleteMe();
        }
    }

    private static void traveling(List<AiBot> crew,List<AiBot> workers,int dd) {
        AiArtisans.sync(captain); // An ordinary maintenance pass must leave this party intact.
        outing(view(captain),true,dd);
        check(AiCrew.crew(captain).equals(crew) && AiArtisans.members(captain).equals(workers),
            "outing must preserve both permanent rosters");
        var joined=new ArrayList<>(workers);
        for(var bot:workers) {
            check(AiSpoilTrip.traveling(bot) && AiSpoilTrip.follows(bot,captain) && !AiCompanion.serving(bot),
                "independent artisan follows captain "+bot.getName());
            check(bot.getGoals().getMode()==AiGoals.Mode.ASSIST && captain.getName().equalsIgnoreCase(bot.getGoals().getModePlayer()),
                "artisan follows the right leader "+bot.getName());
        }
        for(var bot:crew) {
            boolean coming=id(bot.getPlayer())==dd;
            check(AiCompanion.serving(bot) && AiSpoilTrip.held(bot)!=coming,"temporary duty "+bot.getName());
            if(coming)joined.add(bot);
            else check(!bot.getPlayer().isInParty() && bot.getGoals().getMode()==AiGoals.Mode.STAY,
                "unselected companion waits outside the party "+bot.getName());
        }
        party(captain,joined);
        target(workers);
    }

    private static void back(List<AiBot> crew) {
        outing(act(captain,"spoil -1"),false,0);
        AiArtisans.sync(captain);
        check(AiCrew.crew(captain).equals(crew),"permanent roster restored");
        party(captain,crew);
        for(var bot:crew)check(!AiSpoilTrip.held(bot) && bot.getGoals().getMode()==AiGoals.Mode.ASSIST,
            "companion follows again "+bot.getName());
    }

    private static void inTown(List<AiBot> crew,List<AiBot> workers,Runnable scenario) {
        check(!captain.isInParty() && crew.stream().noneMatch(b->b.getPlayer().isInParty()),"isolated captain fixture");
        var added=new ArrayList<Player>();
        added.add(captain);
        crew.forEach(b->added.add(b.getPlayer()));
        workers.forEach(b->added.add(b.getPlayer()));
        added.removeIf(p->p.isInsideZone(ZoneId.PEACE));
        added.forEach(p->p.setInsideZone(ZoneId.PEACE,true));
        try {
            AiCrew.gather(captain);
            party(captain,crew);
            scenario.run();
        } finally {
            crew.forEach(b->AiSocial.leaveParty(b.getPlayer()));
            added.forEach(p->p.setInsideZone(ZoneId.PEACE,false));
        }
        check(!captain.isInParty(),"captain fixture back to solo");
    }

    static void verify() throws Exception {
        var crew=AiCrew.crew(captain);
        var workers=AiArtisans.members(captain);
        check(workers.size()==5,"full artisan party before outing");
        var xp=workers.stream().map(b->b.getPlayer().getExp()).toList();
        inTown(crew,workers,()->{
            var controls=outing(view(captain),false,0);
            var bow=row(controls,"choices",0,id(archer));
            check(list(controls,"choices").size()==1 && bow!=null && !bow.get(1).toString().isBlank()
                && num(bow.get(2))==archer.getLevel(),"only the captain's archer is eligible "+controls);
            act(member,"spoil 0");
            check(!AiSpoilTrip.active(captain) && !AiSpoilTrip.active(member),"clan member cannot start captain's outing");
            for(var invalid:List.of(outsider,smith,workers.getFirst().getPlayer())) {
                outing(act(captain,"spoil "+id(invalid)),false,0);
                party(captain,crew);
            }
            check(AiSocial.acceptPartyInvite(outsider,captain)==null,"add an unrelated party member");
            try {
                outing(act(captain,"spoil 0"),false,0);
                check(outsider.getParty()==captain.getParty(),"refusal keeps outsider in the party");
            } finally {
                AiSocial.leaveParty(outsider);
            }
            party(captain,crew);
            int dd=id(archer);
            outing(act(captain,"spoil "+dd),true,dd);
            sample(captain,"artisans-outing");
            act(member,"spoil -1");
            captain.setInsideZone(ZoneId.PEACE,false);
            try {outing(act(captain,"spoil -1"),true,dd);}
            finally {captain.setInsideZone(ZoneId.PEACE,true);}
            outing(act(captain,"artisans 0"),true,dd);
            AiCrew.gather(captain);
            traveling(crew,workers,dd);
            back(crew);
            check(AiArtisans.members(captain).equals(workers) && field(AiArtisans.describe(captain),"mode")==2,
                "same five workers resume full mode");
            var lead=workers.getFirst().getPlayer();
            party(lead,workers.subList(1,workers.size()));
            for(var bot:workers)check(!AiSpoilTrip.traveling(bot) && !AiAssist.on(bot.getName(),captain.getName())
                && bot.getGroup().isManaged(),"independent artisan again "+bot.getName());
            check(workers.stream().map(b->b.getPlayer().getExp()).toList().equals(xp),"no level matching during outing");
            outing(act(captain,"spoil 0"),true,0);
            AiSocial.leaveParty(workers.getFirst().getPlayer());
            check(!AiSpoilTrip.follows(workers.getFirst(),captain),"disbanded worker stops taking targets immediately");
            AiArtisans.sync(captain);
            outing(view(captain),false,0);
            check(crew.stream().noneMatch(AiSpoilTrip::held) && workers.stream().noneMatch(AiSpoilTrip::traveling),
                "interrupted outing releases assignments");
            party(captain,crew);
            party(lead,workers.subList(1,workers.size()));
        });
        pass("captain and one eligible DD hunt with all five artisans, outsiders denied, manual disband and normal return restore both parties");
    }

    static void fromRest() throws Exception {
        var crew=AiCrew.crew(captain);
        check(AiArtisans.members(captain).isEmpty(),"paused workers before outing");
        inTown(crew,List.of(),()->{
            outing(act(captain,"spoil 0"),true,0);
            var workers=AiArtisans.members(captain);
            check(workers.size()==5,"all five artisans join from rest");
            for(var bot:workers) {
                int job=bot.getCareer().targetClass();
                check(id(bot.getPlayer())==saved("artisan."+job) && bot.getPlayer().getLevel()==saved("artisan.level."+job),
                    "original identity and level after restart "+job);
            }
            traveling(crew,workers,0);
            back(crew);
            check(field(AiArtisans.describe(captain),"mode")==0 && AiArtisans.members(captain).isEmpty()
                && workers.stream().noneMatch(AiSpoilTrip::traveling),"back to rest after the outing");
        });
        pass("paused artisans join the captain without a DD, retain progress and return to rest");
    }
}

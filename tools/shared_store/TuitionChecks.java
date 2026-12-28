package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** The two wallets and the actual class change in the private game arena. */
final class TuitionChecks {
    private static void denied(Player who,AiBot bot,int job,int amount,String why) {
        var p=bot.getPlayer();
        var before=p.getPlayerClass();
        int owner=who.getAdena(),personal=p.getAdena();
        String result=AiTuition.pay(who,bot,job,amount);
        check(result!=null && !result.isBlank() && before==p.getPlayerClass() && owner==who.getAdena()
            && personal==p.getAdena(),"tuition denied without side effects: "+why);
    }

    static void verify(Player captain,AiBot artisan) throws Exception {
        var p=artisan.getPlayer();
        check(AiTuition.need(artisan)==0,"already at second profession at 42");
        p.setPlayerClass(54);
        p.setBaseClass(54);
        p.fullRestore();
        int price=AiBrain.professionFee(1);
        check(artisan.getQuest().nextChange().complete() && AiTuition.need(artisan)==0,"class quest first");
        p.getStat().setLevel((byte)45);
        check(p.reduceAdena(ItemProcessType.FEE,p.getAdena(),null,false),"fixture empties worker purse");
        give(p,57,137);
        int quote=AiTuition.need(artisan);
        check(quote==price-137 && quote>1,"exact worker shortfall after quest grace: "+quote);
        var other=player("TuitionOwner",9,false);
        other.setInsideZone(ZoneId.PEACE,true);
        give(other,57,quote);
        denied(other,artisan,54,quote,"different owner");
        int original=captain.getAdena();
        give(captain,57,quote);
        captain.setInsideZone(ZoneId.PEACE,true);
        try {
            denied(captain,artisan,55,quote,"stale class");
            denied(captain,artisan,54,0,"zero amount");
            denied(captain,artisan,54,quote-1,"forged amount");
            captain.startTrade(other);
            try {denied(captain,artisan,54,quote,"active trade");}
            finally {captain.cancelActiveTrade();}
            AiArtisans.change(captain,0);
            try {
                check(AiTuition.need(artisan)==0,"paused worker");
                denied(captain,artisan,54,quote,"paused worker");
            } finally {AiArtisans.change(captain,1);}
            give(p,57,1);
            denied(captain,artisan,54,quote,"earned adena after request");
            int fresh=AiTuition.need(artisan);
            check(fresh==quote-1,"new shortfall");
            var gate=new CyclicBarrier(2);
            Callable<String> click=()->{
                gate.await(10,TimeUnit.SECONDS);
                return AiTuition.pay(captain,artisan,54,fresh);
            };
            try(var pool=Executors.newFixedThreadPool(2)){
                var a=pool.submit(click);var b=pool.submit(click);
                var x=a.get(10,TimeUnit.SECONDS);var y=b.get(10,TimeUnit.SECONDS);
                check((x==null) != (y==null),"one real transfer, two approvals "+x+" / "+y);
            }
            check(p.getPlayerClass().getId()==55 && p.getBaseClass()==55 && p.getAdena()==0
                && captain.getAdena()==original+1 && AiTuition.need(artisan)==0,"one full worker fee, no gift");
            denied(captain,artisan,54,fresh,"replay");
            check(captain.reduceAdena(ItemProcessType.FEE,1,null,false),"restore captain fixture");
        } finally {captain.setInsideZone(ZoneId.PEACE,false);}
        pass("worker tuition respects job, quest, actual funds, pause, peace and trade; concurrent approvals pay exactly once");

        var dwarf=player("Tilda",55,false);
        var bot=registerBot(dwarf);
        dwarf.setInsideZone(ZoneId.PEACE,true);
        AiCompanionState.take(dwarf.getName(),other.getName(),any->true);
        try {
            int fee=AiCrewProf.fee(dwarf);
            check(fee>other.getAdena() && AiTuition.need(bot)==fee,"crew third profession price");
            denied(other,bot,55,fee,"insufficient funds");
            give(other,57,fee-other.getAdena());
            other.setInsideZone(ZoneId.PEACE,false);
            try {denied(other,bot,55,fee,"outside town");}
            finally {other.setInsideZone(ZoneId.PEACE,true);}
            var jobs=AiCrewLife.book(other.getName()).profs;
            jobs.put(dwarf.getName(),55);
            try {denied(other,bot,55,fee,"sent on class quest");}
            finally {jobs.remove(dwarf.getName());}
            // Stop the full-stack debit at the inventory lock. The companion leaves between
            // authorization and payment. A new adena stack proves the refund really happened.
            var wallet=other.getInventory().getAdenaInstance();
            var paying=new FutureTask<>(()->AiTuition.pay(other,bot,55,fee));
            synchronized(wallet){
                var thread=Thread.ofPlatform().start(paying);
                long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                while(thread.getState()!=Thread.State.BLOCKED && !paying.isDone() && System.nanoTime()<until)Thread.sleep(1);
                check(thread.getState()==Thread.State.BLOCKED,"withdrawal reached the inventory lock");
                AiCompanionState.release(dwarf.getName());
            }
            check(paying.get(10,TimeUnit.SECONDS)!=null && other.getAdena()==fee && dwarf.getAdena()==0
                && wallet!=other.getInventory().getAdenaInstance() && dwarf.getPlayerClass().getId()==55,
                "refunded a real debit when the companion left");
            denied(other,bot,55,fee,"released companion");
            AiCompanionState.take(dwarf.getName(),other.getName(),any->true);
            String result=AiTuition.pay(other,bot,55,fee);
            check(result==null && dwarf.getPlayerClass().level()==3 && dwarf.getAdena()==0
                && other.getAdena()==0 && AiTuition.need(bot)==0,"fully sponsored third profession "+result);
        } finally {AiCompanionState.release(dwarf.getName());}
        pass("standing crew sponsorship charges the player rate, refunds a real debit on departure and honors class quests");
        inbox(other,captain);
    }

    private static List<Map<String,Object>> requests(Player owner) {
        return StoreChecks.rows(AiNotices.handle(owner,"view"),"rows").stream()
            .filter(row->"request".equals(row.get("kind")) && Boolean.TRUE.equals(row.get("pending"))).toList();
    }

    private static int quote(Player owner,int amount) {
        var pending=requests(owner);
        check(pending.size()==1 && StoreChecks.field(pending.getFirst(),"amount")==amount
            && !pending.getFirst().get("who").toString().isBlank(),"one named request for "+amount+": "+pending);
        return StoreChecks.field(pending.getFirst(),"id");
    }

    private static void inbox(Player owner,Player outsider) throws Exception {
        var healer=player("Stepan",16,false);
        var bow=player("Robin",9,false);
        healer.setInsideZone(ZoneId.PEACE,true);
        bow.setInsideZone(ZoneId.PEACE,true);
        registerBot(healer);
        registerBot(bow);
        AiCompanionState.take(healer.getName(),owner.getName(),any->true);
        try {
            long now=System.currentTimeMillis();
            int fee=AiCrewProf.fee(healer);
            give(owner,57,fee);
            int before=owner.getAdena();
            AiNotices.tick(owner,now);
            int request=quote(owner,fee);
            for(int i=0;i<70;++i)AiNotices.event(owner,"info","Подія "+i,0);
            var full=StoreChecks.rows(AiNotices.handle(owner,"view"),"rows");
            check(full.size()==60 && quote(owner,fee)==request && "Подія 69".equals(full.getFirst().get("text"))
                && full.stream().noneMatch(r->"Подія 0".equals(r.get("text"))),"history limit retains decisions and newest entries");
            int foreign=outsider.getAdena();
            AiNotices.handle(outsider,"yes "+request);
            check(outsider.getAdena()==foreign && quote(owner,fee)==request,"another captain cannot act");
            give(healer,57,73);
            AiNotices.handle(owner,"yes "+request);
            AiNotices.tick(owner,now+30_000);
            int replacement=quote(owner,fee-73);
            check(replacement!=request && owner.getAdena()==before && healer.getAdena()==73
                && healer.getPlayerClass().getId()==16,"changed shortfall requires a new decision");
            AiNotices.handle(owner,"yes "+replacement);
            AiNotices.handle(owner,"yes "+replacement);
            check(requests(owner).isEmpty() && owner.getAdena()==before-fee+73 && healer.getAdena()==0
                && healer.getPlayerClass().level()==3,"single payment via inbox");
            AiCompanionState.take(bow.getName(),owner.getName(),any->true);
            AiNotices.tick(owner,now+60_000);
            int decline=quote(owner,AiCrewProf.fee(bow));
            AiNotices.handle(owner,"no "+decline);
            AiNotices.handle(owner,"yes "+decline);
            AiNotices.tick(owner,now+90_000);
            check(requests(owner).isEmpty() && owner.getAdena()==before-fee+73 && bow.getPlayerClass().getId()==9,
                "decline blocks replay and suppresses another request");
        } finally {
            AiCompanionState.release(healer.getName());
            AiCompanionState.release(bow.getName());
        }
        pass("tuition inbox re-quotes changed funds, secures owner decisions, prevents replay and suppresses declined requests");
    }
}

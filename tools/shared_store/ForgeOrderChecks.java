package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;
import static org.l2jmobius.gameserver.aibots.StoreChecks.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** Captain's real desk, persistent approvals and Pushkin's live counter, in the disposable GameServer arena. */
final class ForgeOrderChecks {
    private static final int DRACONIC=7575, HOLDER=5554, MAESTRO=4045, FEE=901680;

    private enum Trial { REFUSE, CANCEL, PARTIAL, SURE, RISK }

    static void verify() throws Exception {
        var previous=captain;
        try {
            // Separate ledgers keep the normal cooldown after a refusal intact.
            order(Trial.REFUSE,7581);
            order(Trial.CANCEL,7580);
            order(Trial.PARTIAL,7580);
            order(Trial.SURE,7581);
            order(Trial.RISK,7580);
            expansion();
        } finally {
            captain=previous;
        }
    }

    // Replay each data recipe one batch at a time, starting with exactly the quoted raw inputs.
    // This exercises shared dependencies (e.g. Coarse Bone Powder in Meteor Shower) and partial MP batches.
    private static void expansion() throws Exception {
        captain=player("ChainBoss",5,false);
        var maker=player("ChainSmith",57,false);
        companion(maker);
        maker.getStat().setLevel((byte)78);
        maker.addSkill(SkillData.getInstance().getSkill(172,9),false);
        maker.fullRestore();
        var products=AiStoreWorkshop.products();
        for(var sub:products.values()){
            var r=sub.recipe();
            if(!sub.gear() && !sub.shots() && r.isDwarvenRecipe() && !maker.hasRecipeList(r.getId())){
                maker.registerDwarvenRecipeList(r,true);
            }
        }
        var data=RecipeData.getInstance();
        var seen=new java.util.HashSet<Integer>();
        int total=0,steps=0;
        for(int scroll:data.getAllItemIds()){
            var r=data.getRecipeByItemId(scroll);
            if(java.util.Arrays.stream(r.getRecipes()).noneMatch(x->AiStoreWorkshop.npcPart(x.getItemId())))continue;
            var f=AiStoreWorkshop.forgeFormula(r);
            check(f!=null,"no full forge formula "+scroll);
            int product=r.getItemId();
            seen.add(product);
            total++;
            var goal=new AiStoreGoals.Goal(1,captain,product);
            var order=AiForgeOrder.reserve(goal,f,products,new HashMap<>(),maker);
            var stock=new HashMap<>(order.cost);
            int count=0;
            while(order!=null){
                check(++count<=1500,"too many stages for "+scroll);
                var fresh=AiForgeOrder.reserve(goal,f,products,new HashMap<>(stock),maker);
                check(fresh.missing.isEmpty() && fresh.matches(order.job(1,maker)),"changed cost after step "+count+" of "+scroll);
                var step=fresh.step(maker);
                for(var e:step.bill().cost().entrySet()){
                    check(stock.merge(e.getKey(),-e.getValue(),Integer::sum)>=0,"missing ingredient "+e+" for scroll "+scroll);
                }
                step.bill().gain().forEach((id,n)->stock.merge(id,n,Integer::sum));
                order=step.after();
            }
            check(stock.get(product)==1,"final product "+product);
            steps+=count;
        }
        check(total==108 && seen.size()==81,"Interlude forge recipe coverage");
        pass("full recipe expansion, "+total+" formulas, "+seen.size()+" items, "+steps+" stages");
    }

    private static void supply(AiStoreBox box,int type,int n){
        check(box.put(captain,give(captain,type,n).getObjectId(),n),"forge stock "+type+" x"+n);
    }

    private static Map<Integer,Integer> stockOf(AiStoreBox box){
        var out=new HashMap<Integer,Integer>();
        for(var item:box.getItems())out.merge(item.getId(),item.getCount(),Math::addExact);
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String,Object> target(Map<String,Object> desk,Player bow){
        var goals=rows((Map<String,Object>)desk.get("plan"),"rows");
        return goals.stream().filter(g->field(g,"tier")==1 && field(g,"item")==DRACONIC && bow.getName().equals(g.get("who")))
            .findFirst().orElseThrow(()->new AssertionError("missing Draconic Bow goal for "+bow.getName()+" "+goals));
    }

    private static int quote(Map<String,Object> desk,Player maker,Player bow,Map<Integer,Integer> bill,int rate){
        var goal=target(desk,bow);
        int key=field(goal,"job");
        var jobs=rows(desk,"jobs").stream().filter(j->field(j,"id")==key).toList();
        check(key>0 && jobs.size()==1 && Boolean.TRUE.equals(goal.get("ready")),"one linked forge order "+goal+" "+desk.get("jobs"));
        var job=jobs.getFirst();
        var craft=recipe(job);
        check(field(job,"n")==1 && field(craft,"id")==AiStoreWork.FORGE && field(craft,"smith")==id(maker)
            && !"".equals(craft.getOrDefault("action","")) && "".equals(job.get("issue")),"single forge service "+job);
        String warning=(job.get("reason")+" "+craft.get("action")).toLowerCase(java.util.Locale.ROOT);
        check(warning.contains(bow.getName().toLowerCase(java.util.Locale.ROOT)),"named recipient "+job);
        if(rate==60)check(warning.contains("60%") && (warning.contains("втрат") || warning.contains("витрач") || warning.contains("згор") || warning.contains("спал")),
            "explicit risk of material loss before consent "+job);
        for(var detail:List.of(goal,craft)){
            var costs=new HashMap<Integer,Integer>();
            for(var line:list(detail,"cost")){
                var c=(List<?>)line;
                costs.merge(num(c.get(0)),num(c.get(1)),Math::addExact);
            }
            check(costs.equals(bill),"plan and approval include NPC fee and precursor materials "+costs+" expected "+bill);
        }
        check(field(craft,"mp")==225+(bill.containsKey(1887)?60:0),"full MP cost for one attempt "+craft);
        return key;
    }

    private static void order(Trial trial,int scroll) throws Exception {
        String name=trial.name();
        captain=player("Chief"+name,5,false);
        var maker=player("Smith"+name,57,false);
        var bow=player("Arrow"+name,9,false);
        companion(maker);
        companion(bow);
        for(var p:List.of(captain,maker,bow)){
            p.getStat().setLevel((byte)78);
            p.setInsideZone(ZoneId.PEACE,true);
        }
        maker.setSpawned(true);
        maker.addSkill(SkillData.getInstance().getSkill(172,9),false);
        maker.fullRestore();
        var data=RecipeData.getInstance();
        maker.registerDwarvenRecipeList(data.getRecipeByItemId(4122),true);
        var formula=data.getRecipeByItemId(scroll);
        int rate=scroll==7581?100:60, holders=rate==100?8:4;
        check(maker.getDwarvenCraft()==9 && AiForgeTrip.assigned(captain,maker) && AiCrew.crew(captain).size()==2
            && formula.getItemId()==DRACONIC && formula.getSuccessRate()==rate && !maker.hasRecipeList(formula.getId()),"S-grade arena crew "+name);
        var npc=World.getNpc(30300);
        check(npc!=null && npc.isSpawned(),"live Pushkin");
        maker.setXYZ(npc.getX()+3000,npc.getY(),npc.getZ());
        var box=AiStoreBox.of(id(captain));
        if(trial==Trial.RISK){
            var empty=target(view(captain),bow);
            var route=AiRecipeQuest.choose(captain,maker);
            check(row(empty,"gather",0,scroll)!=null && route!=null && route.scroll()==scroll && route.quest()==617,
                "a real empty store generates the bow recipe order without a manual quest "+route);
        }
        var bill=new HashMap<Integer,Integer>();
        for(var part:formula.getRecipes())bill.merge(part.getItemId(),part.getQuantity(),Math::addExact);
        check(bill.remove(HOLDER)==holders && bill.get(scroll)==1,"Interlude Draconic ingredients "+bill);
        // Derive the expectation independently of AiForge and the planner.
        int buy=trial==Trial.PARTIAL?holders-1:holders;
        if(buy<holders)bill.put(HOLDER,holders-buy);
        bill.put(MAESTRO,2*buy);
        bill.put(4039,10*buy);
        bill.put(1868,20*buy);
        bill.put(57,FEE*buy);
        if(trial==Trial.SURE){
            bill.put(MAESTRO,2*holders-1);
            for(int type:new int[]{1887,4040,4041})bill.put(type,10); // one learned Maestro Holder, recipe 4122
        }
        // Even a failed 60% roll leaves enough stock for another attempt. Consent is for exactly one.
        int sets=trial==Trial.RISK?2:1;
        bill.forEach((type,n)->supply(box,type,type==57?n-1:n*sets));
        var shortGoal=target(view(captain),bow);
        var missing=row(shortGoal,"gather",0,57);
        check(missing!=null && num(missing.get(1))==1 && field(shortGoal,"job")==0,"one adena short, no premature approval "+shortGoal);
        supply(box,57,1+(sets-1)*bill.get(57));
        var before=stockOf(box);
        var desk=view(captain);
        int job=quote(desk,maker,bow,bill,rate);
        if(trial==Trial.RISK)check(!AiStoreHunt.items(captain).containsKey(scroll),"stocked recipe clears its hunt order");
        sample(captain,"forge-"+rate);
        if(trial==Trial.REFUSE){
            // Keep enough materials for the cheaper variant. The old 100% consent must not authorize a 60% roll.
            var stale=command(desk,"improve "+job+" 1");
            check(box.give(captain,List.of(captain),box.getItemByItemId(scroll).getObjectId(),1),"withdraw quoted scroll");
            supply(box,7580,1);
            var swapped=stockOf(box);
            desk=call(captain,stale);
            check(!pending(desk,job) && new AiStoreLedger(id(captain)).forge==0 && stockOf(box).equals(swapped),"60% scroll cannot inherit 100% consent");
            check(box.give(captain,List.of(captain),box.getItemByItemId(7580).getObjectId(),1),"remove substitute scroll");
            check(box.put(captain,captain.getInventory().getItemByItemId(scroll).getObjectId(),1),"restore quoted scroll");
            job=quote(view(captain),maker,bow,bill,rate);
        }
        act(captain,"yes "+job+" 1");
        act(captain,"improve "+job+" 2");
        maker.setXYZ(npc.getX()+25,npc.getY(),npc.getZ());
        AiStore.atForge(captain,maker,job,npc);
        check(pending(job) && new AiStoreLedger(id(captain)).forge==0 && stockOf(box).equals(before),"only explicit single forge consent is valid");
        maker.setXYZ(npc.getX()+3000,npc.getY(),npc.getZ());
        var approve=command(view(captain),"improve "+job+" 1");
        if(trial!=Trial.REFUSE){
            call(captain,approve);
            call(captain,approve);
            AiStore.atForge(captain,maker,job,npc);
            check(new AiStoreLedger(id(captain)).forge==job && stockOf(box).equals(before),"one durable approval, no remote spending");
        }
        if(trial==Trial.REFUSE || trial==Trial.CANCEL){
            act(captain,"no "+job);
            call(captain,approve);
            maker.setXYZ(npc.getX()+25,npc.getY(),npc.getZ());
            AiStore.atForge(captain,maker,job,npc);
            check(!pending(job) && new AiStoreLedger(id(captain)).forge==0 && stockOf(box).equals(before),"closed forge order cannot run "+name);
            pass("forge "+name+" preserved all resources, stale clicks and arrivals ignored");
            return;
        }
        maker.setXYZ(npc.getX()+25,npc.getY(),npc.getZ());
        if(trial==Trial.SURE){
            maker.setCurrentMp(1);
            check(!AiStore.atForge(captain,maker,job,npc) && stockOf(box).equals(before),"wait for MP before making the precursor");
            maker.fullRestore();
            check(!AiStore.atForge(captain,maker,job,npc) && box.getInventoryItemCount(MAESTRO,-1)==2*holders
                && box.getInventoryItemCount(57,-1)==bill.get(57),"one Maestro Holder made before paying Pushkin");
        }
        maker.fullRestore();
        check(!AiStore.atForge(captain,maker,job,npc),"NPC exchange precedes the bow attempt");
        stored(HOLDER,holders);
        stored(57,(sets-1)*bill.get(57));
        check(box.getInventoryItemCount(scroll,-1)==sets && new AiStoreLedger(id(captain)).forge==job,"scroll intact until the last step");
        maker.fullRestore();
        if(trial==Trial.PARTIAL){
            act(captain,"no "+job);
            AiStore.atForge(captain,maker,job,npc);
            AiStore.tick(captain,System.currentTimeMillis()+31000);
            var retained=new HashMap<>(bill);
            for(int spent:new int[]{57,MAESTRO,4039,1868})retained.remove(spent);
            retained.put(HOLDER,holders);
            check(stockOf(box).equals(retained) && new AiStoreLedger(id(captain)).forge==0,"cancel after the exchange "+stockOf(box));
            pass("one stored holder reduced the fee to three, cancellation retained all four and the scroll");
            return;
        }
        boolean done=AiStore.atForge(captain,maker,job,npc);
        var ledger=new AiStoreLedger(id(captain));
        check(done && ledger.forge==0 && !ledger.jobs.containsKey(job),"forge completed once "+ledger.log);
        var after=stockOf(box);
        boolean failed=ledger.log.stream().anyMatch(line->line.contains("Невдача") && line.contains("матеріали витрачено"));
        check(!failed || rate==60,"guaranteed bow cannot fail "+ledger.log);
        var expected=new HashMap<Integer,Integer>();
        if(sets==2)expected.putAll(bill);
        if(!failed)expected.put(DRACONIC,1);
        check(after.equals(expected) && qty(bow,DRACONIC)==0 && qty(maker,DRACONIC)==0,"single paid attempt "+after+" expected "+expected+" "+ledger.log);
        call(captain,approve);
        AiStore.atForge(captain,maker,job,npc);
        check(stockOf(box).equals(after) && new AiStoreLedger(id(captain)).forge==0,"no automatic retry or second charge");
        stored(57,expected.getOrDefault(57,0));
        stored(scroll,sets-1);
        stored(DRACONIC,failed?0:1);
        var grants=rows(view(captain),"jobs").stream().filter(j->j.containsKey("item") && num(list(j,"item").get(1))==DRACONIC).toList();
        if(failed)check(grants.isEmpty(),"no grant after lost materials "+grants);
        else {
            check(grants.size()==1 && bow.getName().equals(grants.getFirst().get("who")),"one grant for the intended archer "+grants);
            var grant=command(view(captain),"yes "+field(grants.getFirst(),"id")+" 1");
            call(captain,grant);
            call(captain,grant);
            check(qty(bow,DRACONIC)==1 && box.getInventoryItemCount(DRACONIC,-1)==0,"issued exactly one bow to the archer");
        }
        pass("Draconic Bow "+rate+"%, Pushkin ×"+holders+" for "+bill.get(57)+" adena, "+
            (failed?"failed once without issuance or retry":"issued once after separate consent"));
    }
}

package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** The second captain's actual five workers in the disposable arena. */
final class ArtisanRecipeChecks {
    private static boolean learned(Player p,int scroll) throws Exception {
        var r=RecipeData.getInstance().getRecipeByItemId(scroll);
        try(var con=DatabaseFactory.getConnection();
            var stmt=con.prepareStatement("SELECT COUNT(*) FROM character_recipebook WHERE charId=? AND id=? AND classIndex=? AND type=1")){
            stmt.setInt(1,id(p));stmt.setInt(2,r.getId());stmt.setInt(3,p.getClassIndex());
            try(var rows=stmt.executeQuery()){
                check(rows.next() && rows.getInt(1)==(p.hasRecipeList(r.getId())?1:0),"one persistent registration per active book "+scroll);
            }
        }
        return p.hasRecipeList(r.getId());
    }

    static void early(Map<Integer,AiBot> workers) throws Exception {
        var party=List.copyOf(workers.values());
        var smith=workers.get(57);
        var p=smith.getPlayer();
        var donor=workers.get(34);
        var bard=donor.getPlayer();
        var first=AiArtisanRecipes.goals(smith,party);
        check(first.size()==40 && first.keySet().containsAll(Set.of(1814,2135,2136,2137,2138,2143,5472,1804,3032,3957))
            && !first.containsKey(1788) && !first.containsKey(5474),"material and ammunition scrolls with real farm sources "+first);
        var steel=bard.addItem(ItemProcessType.SWEEP,2137,2,null,false);
        var later=give(bard,2143,1);
        give(bard,1788,1);
        AiArtisanRecipes.collect(smith,party);
        check(!p.hasDwarvenCraft() && qty(bard,2137)==2 && !learned(p,2137),"novice cannot consume scrolls");
        var pending=AiArtisanRecipes.goals(smith,party);
        check(!pending.containsKey(2137) && !pending.containsKey(2143) && pending.containsKey(2138),"avoid hunting scrolls already in a worker bag");
        check(AiArtisanRecipes.keep(donor,2143) && AiShotMarket.keepScroll(bard,2143) && !AiArtisanRecipes.keep(donor,1788),"keep early materials, not NG weapons");
        var bag=AiSocial.sortBag(bard,AiSocial.profile(bard),Set.of());
        check(bag.get(AiBrain.Use.KEEP).containsAll(List.of(steel,later)),"early scrolls kept out of the merchant and warehouse");
        check(AiSocial.sellToNpc(bard,steel,null)==0 && qty(bard,2137)==2,"stale vendor plan must not destroy the unread stack");
        int level=p.getLevel();
        p.getStat().setLevel((byte)5);
        var craft=SkillData.getInstance().getSkill(172,1);
        p.addSkill(craft,false);
        try {
            var miner=workers.get(55);
            AiArtisanRecipes.collect(miner,party);
            check(qty(bard,2137)==2 && !learned(miner.getPlayer(),2137),"only the designated smith collects");
            AiArtisanRecipes.collect(smith,party);
            AiArtisanRecipes.collect(smith,party);
            check(learned(p,2137) && qty(bard,2137)==1 && qty(p,2137)==0 && !AiArtisanRecipes.keep(donor,2137),"one steel scroll consumed before profession");
            check(!learned(p,2143) && qty(bard,2143)==1 && qty(bard,1788)==1,"higher rank waits and NG gear stays untouched");
        } finally {
            // Restore the fresh character for the quest and first recipe notification tests.
            if(p.hasRecipeList(30))p.unregisterRecipeList(30);
            p.removeSkill(craft,false);
            p.getStat().setLevel((byte)level);
        }
        pass("40 farmable recipes. Early steel learned once at level five, next-rank scroll protected even in the bard's bag");
    }

    // Isolated fixture with scrolls, money, ingredients and a trained smith. This tests the transactions, not drop rates.
    static void collection(Map<Integer,AiBot> workers) throws Exception {
        var smith=workers.get(57);
        var p=smith.getPlayer();
        var finder=workers.get(55).getPlayer();
        var data=RecipeData.getInstance();
        var previous=Set.copyOf(p.getDwarvenRecipeBook());
        var oldSkill=p.getKnownSkill(172);
        var master=SkillData.getInstance().getSkill(172,8);
        int level=p.getLevel(),cash=p.getAdena();
        boolean town=p.isInsideZone(ZoneId.PEACE);
        var targets=Set.of(1814,1817,1825,2135,2136,2137,2138,2139,2140,2141,2142,2143,2144,2145,2146,2147,
            2148,2149,4122,4123,4124,4125,5231,5472,5473,1804,1805,1806,1807,1808,3032,3033,3034,3035,3036,
            3953,3954,3955,3956,3957);
        try {
            var metal=give(finder,5231,2);
            check(AiSocial.sellToNpc(finder,metal,null)==0 && qty(finder,5231)==2,"Harorin's two Metal Hardener scrolls survive sale");
            if(!town)p.setInsideZone(ZoneId.PEACE,true);
            int missed=AiArtisanRecipes.orders(smith,p).keySet().iterator().next();
            int balance=outsider.getAdena();
            give(p,57,AiBuffs.walletFor(level)+300000);
            give(outsider,missed,2);
            var line=new AiBazaar.Line(missed,2,0,0,0);
            line.unitAdena=100;
            var offer=AiBazaar.post(outsider,AiBazaar.Kind.SELL,true,List.of(line),0,List.of(),null);
            check(offer.ok(),"recipe offer "+offer.text());
            int before=p.getAdena();
            check(AiShotMarket.scroll(missed),"prioritize missing ammunition");
            var spare=give(finder,missed,1);
            check(!AiShotMarket.learn(smith,p,data.getRecipeByItemId(missed)),"shot market sees a teammate's scroll");
            AiArtisanRecipes.study(smith,p,true);
            check(!learned(p,missed) && p.getAdena()==before,"no duplicate before reunion");
            finder.destroyItem(ItemProcessType.DESTROY,spare,null,false);
            AiArtisanRecipes.study(smith,p,true);
            AiArtisanRecipes.study(smith,p,true);
            check(learned(p,missed) && p.getAdena()==before-100 && outsider.getAdena()==balance+100,"one directly purchased and studied scroll");
            check(AiBazaar.remove(outsider,offer.lotId()).ok(),"release spare scroll");
            outsider.reduceAdena(ItemProcessType.FEE,100,null,false);
            outsider.destroyItemByItemId(ItemProcessType.DESTROY,missed,1,null,false);
            p.getStat().setLevel((byte)78);
            p.addSkill(master,false);
            check(p.getDwarvenCraft()>=8,"test smith trained for S");
            AiArtisanRecipes.collect(smith,List.copyOf(workers.values()));
            check(learned(p,5231) && qty(finder,5231)==1,"one protected copy handed over, one spare");
            finder.destroyItemByItemId(ItemProcessType.DESTROY,5231,1,null,false);
            var goals=AiArtisanRecipes.goals(smith,List.copyOf(workers.values()));
            check(!AiArtisanRecipes.orders(smith,p).containsKey(1808),"S hunting window still open");
            for(int id:targets)if(!learned(p,id)){
                check(goals.containsKey(id),"missing recipe not targeted #"+id);
                give(p,id,1);
            }
            int paid=p.getAdena();
            AiArtisanRecipes.study(smith,p,false);
            AiArtisanRecipes.study(smith,p,true);
            for(int id:targets)check(learned(p,id) && qty(p,id)==0,"single persistent recipe #"+id);
            check(AiArtisanRecipes.goals(smith,List.copyOf(workers.values())).isEmpty()
                && AiArtisanRecipes.orders(smith,p).isEmpty() && p.getAdena()==paid,"no phantom targets or purchases after completion");
            pass("all 40 real scrolls consumed once and persisted (25 materials, 15 shots). Protected Metal Hardener and paid for one missing copy");

            // Interlude: deliver ingredients to a real town blacksmith. No custom crafter and no learned scroll.
            var pushkin=World.getNpc(30300);
            check(pushkin!=null,"Giran blacksmith present");
            int x=p.getX(),y=p.getY(),z=p.getZ();
            give(p,57,3000000);
            try {
                p.setXYZ(pushkin.getX()+30,pushkin.getY(),pushkin.getZ());
                var fees=Map.of(5551,242760,5552,392700,5553,541824,5554,901680);
                for(var row:fees.entrySet()){
                    int product=row.getKey(),scroll=product-77;
                    check(!learned(p,scroll) && AiData.getFarmMobs(scroll).isEmpty(),"town blacksmith material #"+product);
                    var entry=AiMultisell.open(p,pushkin,1004,false).stream().filter(e->AiMultisell.product(e)==product).findFirst().orElseThrow();
                    int cost=AiMultisell.needs(entry,57),start=p.getAdena(),old=qty(p,product);
                    check(cost>=row.getValue() && AiMultisell.choose(p,pushkin,entry)==null && start==p.getAdena(),"no free exchange #"+product);
                    var spent=new HashMap<Integer,Integer>();
                    for(var part:entry.getIngredients())if(part.getItemId()!=57){
                        spent.put(part.getItemId(),qty(p,part.getItemId()));
                        give(p,part.getItemId(),part.getItemCount());
                    }
                    check(spent.size()==3 && AiMultisell.choose(p,pushkin,entry)!=null && start-p.getAdena()==cost && qty(p,product)==old+1
                        && spent.entrySet().stream().allMatch(e->qty(p,e.getKey())==e.getValue()) && !learned(p,scroll),"paid NPC exchange #"+product);
                    System.out.println("PROBE Pushkin 1004 product #"+product+" actual fee "+cost+" adena");
                    p.destroyItemByItemId(ItemProcessType.DESTROY,product,1,null,false);
                }
            } finally {p.setMultiSell(null);p.setXYZ(x,y,z);}
            pass("Pushkin supplied all four NPC materials for ingredients and adena, no scrolls or Mr. Cat");
        } finally {
            for(var recipe:List.copyOf(p.getDwarvenRecipeBook()))if(!previous.contains(recipe))p.unregisterRecipeList(recipe.getId());
            p.removeSkill(master,false);
            p.getStat().setLevel((byte)level);
            if(oldSkill!=null)p.addSkill(oldSkill,false);
            if(!town)p.setInsideZone(ZoneId.PEACE,false);
            if(p.getAdena()>cash)p.reduceAdena(ItemProcessType.FEE,p.getAdena()-cash,null,false);
            if(p.getAdena()<cash)give(p,57,cash-p.getAdena());
        }
    }

    private static void golemBudget(AiBot smith) {
        var p=smith.getPlayer();
        int cash=p.getAdena(),level=p.getLevel();
        p.setPlayerClass(56);
        p.setBaseClass(56);
        p.getStat().setLevel((byte)28);
        p.fullRestore();
        try {
            if(cash>0)check(p.reduceAdena(ItemProcessType.FEE,cash,null,false),"set test purse");
            give(p,57,3863);
            check(AiManor.workerAllowance(smith,p)==0 && AiManor.pick(smith,p)==null,"no seeds or manor trip below the travel reserve");
            give(p,57,1283);
            var golem=p.getKnownSkill(25);
            check(golem!=null && golem.getItemConsumeId()==3031 && golem.getItemConsumeCount()==20,"real golem summoning cost");
            check(AiShotMarket.spendingMoney(smith,p)<=1046 && AiShotMarket.planSupply(smith,p,1463,504)==null,
                "low purse cannot spend the return and healing reserve on another batch");
            var stock=AiPet.stock(p);
            check(stock.containsKey(3031) && !stock.containsKey(6645),"summoning ore comes before unusable Beast Soulshots");
            var buy=new HashMap<>(Map.of(3031,180,6645,509));
            AiShotMarket.limitSupplies(smith,p,1463,null,buy);
            check(buy.isEmpty() && smith.getSupply().rates().unsold().contains(3031),"an unaffordable summon should not trigger repeated trips");
            give(p,3031,20);
            check(AiPet.stock(p).containsKey(6645),"the golem can use its shots after the summoning ore arrives");
            give(p,57,28000);
            int seeds=AiManor.workerAllowance(smith,p);
            check(seeds>0 && seeds==AiShotMarket.spendingMoney(smith,p)/4,"manor uses only a quarter of unreserved money");
            int floor=p.getAdena()-seeds;
            check(p.reduceAdena(ItemProcessType.BUY,seeds,null,false) && AiManorTown.seedMoney(p,floor)==0,
                "after one market purchase no second allowance for the castle or another seed");
            give(p,57,seeds);
            give(p,1463,156);
            buy=new HashMap<>(Map.of(1463,504,6645,509,3031,180));
            AiShotMarket.limitSupplies(smith,p,1463,null,buy);
            check(!buy.containsKey(1463) && AiShotMarket.planSupply(smith,p,1463,504)==null,"skip another trip's batch while a complete one remains");
            check(buy.entrySet().stream().mapToLong(e->(long)e.getValue()*AiSupply.price(e.getKey())).sum()<=AiShotMarket.allowance(smith,p),
                "pet consumables within the shared shot budget");
        } finally {
            for(int id:List.of(1463,3031))if(qty(p,id)>0)p.destroyItemByItemId(ItemProcessType.DESTROY,id,qty(p,id),null,false);
            if(p.getAdena()>0)p.reduceAdena(ItemProcessType.FEE,p.getAdena(),null,false);
            if(cash>0)give(p,57,cash);
            p.setPlayerClass(57);
            p.setBaseClass(57);
            p.getStat().setLevel((byte)level);
            p.fullRestore();
        }
        pass("worker protects travel and healing funds from seeds, an unavailable golem and an already supplied D weapon");
    }

    static void verify(Map<Integer,AiBot> workers) throws Exception {
        var party=List.copyOf(workers.values());
        var smith=workers.get(57);
        var p=smith.getPlayer();
        var bard=workers.get(34).getPlayer();
        var miner=workers.get(55).getPlayer();
        check(qty(miner,1804)==1 && qty(bard,2143)==1,"saved scrolls reached the next profession");
        var hemp=give(bard,2135,1);
        var line=new AiBazaar.Line(2135,1,0,0,0);
        line.unitAdena=1000;
        var sale=AiBazaar.post(bard,AiBazaar.Kind.SELL,true,List.of(line),0,List.of(),null);
        check(sale.ok(),"recipe sale "+sale.text());
        try {
            AiArtisanRecipes.collect(smith,party);
            check(!learned(p,2135) && qty(bard,2135)==1 && AiArtisanRecipes.goals(smith,party).containsKey(2135),"listed scroll unavailable");
            check(learned(p,2143) && learned(p,1804) && qty(miner,1804)==0 && qty(bard,2143)==0,"rank and shot scrolls learned by assigned smith");
        } finally {check(AiBazaar.remove(bard,sale.lotId()).ok(),"remove test lot");}
        var recipe=RecipeData.getInstance().getRecipeByItemId(2135);
        check(!AiShotMarket.learn(smith,p,recipe) && qty(bard,2135)==1,"shot market never buys a resource scroll");
        int x=bard.getX(),y=bard.getY(),z=bard.getZ();
        bard.setXYZ(x+6000,y,z);
        try {
            AiArtisanRecipes.collect(smith,party);
            check(!learned(p,2135) && hemp.getOwnerId()==id(bard),"no distant transfer");
        } finally {bard.setXYZ(x,y,z);}
        AiArtisanRecipes.collect(smith,party);
        check(learned(p,2135) && qty(bard,2135)==0 && !AiArtisanRecipes.goals(smith,party).containsKey(2135),"learn after release and reunion");
        pass("saved scrolls learned after promotion, no distant or listed transfer and no market purchase");
        var recipients=List.of(miner,bard);
        var casters=List.of(workers.get(17).getPlayer(),workers.get(43).getPlayer());
        var oldHands=new HashMap<Player,Item>();
        boolean town=p.isInsideZone(ZoneId.PEACE);
        if(!town)p.setInsideZone(ZoneId.PEACE,true);
        for(var worker:party.stream().map(AiBot::getPlayer).toList()) {
            oldHands.put(worker,worker.getActiveWeaponInstance());
            worker.getInventory().equipItem(give(worker,casters.contains(worker)?7825:158,1));
            check(AiSocial.weaponGrade(worker)==1 && qty(worker,1463)==0,"empty D weapon "+worker.getName());
        }
        try {
            golemBudget(smith);
            give(p,3032,1);
            check(AiShotMarket.learn(smith,p,RecipeData.getInstance().getRecipeByItemId(3032)),"learn plain spiritshot");
            p.fullRestore();
            give(p,1458,3);give(p,1785,6);give(p,3031,3);
            var batch=AiShotMarket.planSupply(smith,p,1463,312);
            check(batch!=null && batch.spirit()==2510 && batch.parts().isEmpty(),"the support batch and physical shots share crystal stock "+batch);
            check(AiShotMarket.finishSupply(smith,p,batch)==312 && qty(p,2510)==100 && qty(p,1458)==0,"two physical batches and one caster batch");
            bard.setXYZ(x+6000,y,z);
            // An active cast correctly blocks handover. Test one distribution with the casters ready.
            long readyBy=System.currentTimeMillis()+6000;
            while(casters.stream().anyMatch(mage -> !AiCrewSmith.ready(mage)) && System.currentTimeMillis()<readyBy)Thread.sleep(100);
            check(casters.stream().allMatch(AiCrewSmith::ready),"both supports ready for the supply transfer");
            AiArtisanRecipes.collect(smith,party);
            check(qty(bard,1463)==0 && qty(p,1463)==156 && qty(miner,1463)>0 && qty(miner,1463)<=156,"one D batch for nearby miner");
            for(var mage:casters)check(qty(mage,1463)==0 && qty(mage,2510)>0 && qty(mage,2510)<=50 && mage.getAutoSoulShot().contains(2510),
                "only plain spiritshots enabled on caster with no blessed shots "+mage.getName()
                +" physical="+qty(mage,1463)+" plain="+qty(mage,2510)+" blessed="+qty(mage,3947)
                +" auto="+mage.getAutoSoulShot()+" mage="+AiSocial.profile(mage).mage()
                +" ready="+AiCrewSmith.ready(mage)+" distance="+mage.calculateDistance3D(p));
            check(qty(p,2510)==0 && qty(miner,2510)==0,"caster batch split between two supports");
            bard.setXYZ(x,y,z);
            AiArtisanRecipes.collect(smith,party);
            check(qty(p,1463)==78 && qty(bard,1463)>0 && qty(bard,1463)<=78,"split last batch on reunion and keep own share");
            for(var actor:recipients)check(actor.getAutoSoulShot().contains(1463),"auto-use after handoff "+actor.getName());
            AiArtisanRecipes.collect(smith,party);
            check(qty(p,1463)==78,"no repeated sharing into stocked bags");
        } finally {
            bard.setXYZ(x,y,z);
            if(!town)p.setInsideZone(ZoneId.PEACE,false);
            for(var worker:oldHands.keySet()){
                var weapon=worker.getActiveWeaponInstance();
                worker.getInventory().unEquipItemInSlot(weapon.getLocationSlot());
                worker.destroyItem(ItemProcessType.DESTROY,weapon,null,false);
                if(oldHands.get(worker)!=null)worker.getInventory().equipItem(oldHands.get(worker));
                for(int id:List.of(1463,2510))if(qty(worker,id)>0)worker.destroyItemByItemId(ItemProcessType.DESTROY,id,qty(worker,id),null,false);
                AiBot.refreshSupplies(worker);
            }
        }
        pass("physical and caster D batches shared only with empty matching weapons nearby, auto-use activated and smith share kept");
    }
}

package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.data.xml.SkillData;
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

package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.List;
import java.util.Set;

import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** Real market transfers, recipe registration and persistence in the private two-JVM arena. */
final class ShotMarketChecks {
    private static final int D=1463, CRYSTAL=1458, ORE=1785, SCROLL=1804;

    private static AiBazaar.Lot sale(Player p,int item,int n,int unit) {
        var line=new AiBazaar.Line(item,n,0,0,0);
        line.unitAdena=unit;
        var result=AiBazaar.post(p,AiBazaar.Kind.SELL,true,List.of(line),0,List.of(),null);
        check(result.ok(),"post "+item+" x"+n+" "+result.text());
        return AiBazaar.get(result.lotId());
    }

    private static void catalog() {
        var book=AiShotMarket.formulas();
        check(book.size()==15,"15 original shot recipes, got "+book.keySet());
        for(int base:new int[]{1462,2509,3947})for(int grade=1;grade<=5;grade++) {
            int item=base+grade;
            var f=book.get(item);
            check(f!=null && f.recipe().getItemId()==item,"missing recipe for "+item);
            var r=f.recipe();
            check(AiShotMarket.scroll(r.getRecipeId()) && !AiMarket.toMerchant(7,r.getRecipeId(),Set.of()),"preserve scroll "+r.getRecipeId());
            long cost=AiShotMarket.cost(f.bill());
            int max=AiShotMarket.maxUnit(item);
            check(cost>0 && f.bill().mp()>0 && f.bill().cost().size()==2,"real inputs "+item);
            for(double greed:new double[]{0,0.5,1})for(boolean shortage:List.of(false,true)) {
                int ask=AiShotMarket.ask(cost,r.getCount(),greed,0,shortage);
                int bid=AiShotMarket.ask(cost,r.getCount(),greed,1,shortage);
                check(ask<=max && ask>=bid && (long)bid*r.getCount()>cost,"profitable price floor "+item);
            }
        }
        for(int id:new int[]{1835,2509,3947,5135,57,1804})check(AiShotMarket.maxUnit(id)==0,"unrelated or NG item "+id);
        pass("15 D-S recipes use positive replacement costs, finite margins and live ingredients. NG and compressed packs stay out");
    }

    private static AiBazaar.Lot produce(Player p,int n) throws Exception {
        var bot=registerBot(p);
        p.setInsideZone(ZoneId.PEACE,true);
        give(p,SCROLL,1);give(p,ORE,3*n);give(p,CRYSTAL,n);
        p.fullRestore();
        double mp=p.getCurrentMp();
        AiShotMarket.tick(bot,p);
        int made=qty(p,D);
        check(made==156*n && qty(p,CRYSTAL)==0 && qty(p,ORE)==0,"actual batches "+p.getName()+" made "+made);
        check(qty(p,SCROLL)==0 && p.hasRecipeList(20) && p.getCurrentMp()<=mp-40*n+1,"recipe and mana "+p.getCurrentMp());
        check(AiShotMarket.lots(p)==1 && AiShotMarket.unlisted(p,D)==0,"all stock listed once");
        AiShotMarket.tick(bot,p);
        check(AiShotMarket.lots(p)==1 && qty(p,D)==made,"competing ticks cannot double-produce");
        return AiBazaar.lotsOf(id(p)).stream().filter(l->l.lines.stream().anyMatch(x->x.itemId==D)).findFirst().orElseThrow();
    }

    private static void personalSupply() throws Exception {
        var p=player("SupplyForge",56,false);
        var bot=registerBot(p);
        p.getStat().setLevel((byte)22);
        p.addSkill(SkillData.getInstance().getSkill(172,2),false);
        p.getInventory().equipItem(give(p,158,1));
        p.setInsideZone(ZoneId.PEACE,true);
        p.fullRestore();
        give(p,57,24000);
        check(AiSocial.weaponGrade(p)==1 && bot.getBazaar().budget(p)==0,"first profession, no speculative market funds");
        check(AiShotMarket.planSupply(bot,p,D,1350)==null,"no personal craft without a recipe");
        give(p,SCROLL,1);
        check(AiShotMarket.learn(bot,p,RecipeData.getInstance().getRecipeByItemId(SCROLL)),"artisan learns the D scroll");
        var order=AiShotMarket.planSupply(bot,p,D,1350);
        check(order!=null && order.count()>=156 && order.count()%156==0,"realistic low-level shopping plan "+order);
        int batches=order.count()/156;
        check(order.parts().equals(java.util.Map.of(CRYSTAL,batches,ORE,3*batches)),"only crystals and ore go to merchants "+order);
        give(p,ORE,3*batches);
        int money=p.getAdena();
        check(AiShotMarket.finishSupply(bot,p,order)==0 && qty(p,ORE)==3*batches,"no fake crystals on an incomplete trip");
        give(p,CRYSTAL,batches);
        var stocked=AiShotMarket.planSupply(bot,p,D,1350);
        check(stocked!=null && stocked.parts().isEmpty(),"no repurchase of held materials");
        double mp=p.getCurrentMp();
        check(AiShotMarket.finishSupply(bot,p,order)==order.count() && qty(p,D)==order.count(),"known recipe crafted personally");
        check(qty(p,ORE)==0 && qty(p,CRYSTAL)==0 && p.getCurrentMp()<=mp-40*batches+1,"personal inputs and MP charged");
        check(p.getAdena()==money && AiShotMarket.lots(p)==0 && AiShotMarket.finishSupply(bot,p,order)==0,"no NPC fee, double craft or sale of own supply");
        pass("level 22 smith uses learned D recipe and real materials despite having no speculative market budget");
    }

    static void seed() throws Exception {
        catalog();
        personalSupply();
        var first=player("MarketAnvil",57,false);
        var second=player("MarketForge",57,false);
        var buyer=player("MarketBuyer",9,false);
        var seller=player("MarketTrader",5,false);
        registerBot(buyer);
        give(buyer,57,100000);
        check(AiShotMarket.buy(buyer,D,2000,buyer.getAdena())==0,"empty market gives no free shots");
        var a=produce(first,2);
        int ceiling=AiShotMarket.maxUnit(D);
        check(AiBazaar.reprice(first,a.id,ceiling).ok(),"first quote");
        var b=produce(second,3);
        int price=(int)b.lines.getFirst().unitAdena;
        check(price>0 && price<ceiling,"second artisan undercuts first "+price+"/"+ceiling);
        check(!AiBazaar.takeExact(buyer,b.id,0,D,469,price).ok(),"no clamping a stale order");
        check(!AiBazaar.takeExact(buyer,b.id,0,D,1,price+1).ok(),"no repriced order");
        check(!AiBazaar.takeExact(buyer,b.id,0,D+1,1,price).ok(),"no line substitution");
        check(AiShotMarket.buy(buyer,D,10,price-1)==0,"insufficient budget");
        int coins=buyer.getAdena(),firstCoins=first.getAdena(),secondCoins=second.getAdena();
        check(AiShotMarket.buy(buyer,D,50,10L*price)==10,"partial buy, bounded by wallet");
        check(qty(buyer,D)==10 && qty(first,D)==312 && qty(second,D)==458,"cheapest available bot wins");
        check(buyer.getAdena()==coins-10*price && second.getAdena()==secondCoins+10*price && first.getAdena()==firstCoins,"adenas conserved");
        pass("two competing smiths. Cheapest sold 10 D at "+price+", other asks "+ceiling+". Stale, substituted and unaffordable orders rejected");

        give(seller,D,13);
        var cheap=sale(seller,D,13,1);
        int earned=seller.getAdena();
        check(AiShotMarket.buy(buyer,D,13,buyer.getAdena())==13 && AiBazaar.get(cheap.id)==null,"player sells out first");
        check(qty(seller,D)==0 && qty(buyer,D)==23 && seller.getAdena()==earned+13 && buyer.getAdena()==coins-10*price-13,"player sale balanced");
        var reader=player("MarketReader",57,false);
        var bot=registerBot(reader);
        reader.setInsideZone(ZoneId.PEACE,true);
        give(reader,57,500000);
        var recipe=RecipeData.getInstance().getRecipeByItemId(SCROLL);
        give(seller,SCROLL,1);
        var scroll=sale(seller,SCROLL,1,500);
        check(!AiShotMarket.learn(bot,reader,recipe) && reader.getAdena()==500000 && qty(seller,SCROLL)==1,"preserve travel and buff funds");
        give(reader,57,4500000);
        int cash=reader.getAdena(),sellerCash=seller.getAdena();
        check(AiShotMarket.learn(bot,reader,recipe) && AiShotMarket.learn(bot,reader,recipe),"learn from sale once");
        check(reader.getAdena()==cash-500 && seller.getAdena()==sellerCash+500 && AiBazaar.get(scroll.id)==null,"scroll payment transferred once");
        check(qty(reader,SCROLL)==0 && qty(seller,SCROLL)==0,"one physical scroll consumed");
        check(first.destroyItemByItemId(ItemProcessType.CRAFT,D,312,null,false),"deplete first listing");
        check(AiShotMarket.lots(first)==0 && !AiBazaar.takeExact(buyer,a.id,0,D,1,ceiling).ok(),"no unbacked sale");
        check(buyer.getAdena()==coins-10*price-13 && qty(buyer,D)==23,"missing stock cannot debit buyer");
        save("shotPrice",price);save("shotLot",b.id);save("shotSellerAdena",second.getAdena());
        second.store(true);reader.store(true);
        pass("player won cheapest offer, sold scroll exactly once. Empty seller no longer visible and deal refused");
    }

    static void restore() throws Exception {
        var second=player("MarketForge",57,true);
        var reader=player("MarketReader",57,true);
        registerBot(second);registerBot(reader);
        var r=RecipeData.getInstance().getRecipeByItemId(SCROLL);
        check(AiShotMarket.known(second,r) && AiShotMarket.known(reader,r),"found and purchased recipe books survived restart");
        check(qty(second,SCROLL)==0 && qty(reader,SCROLL)==0 && qty(second,D)==458 && second.getAdena()==saved("shotSellerAdena"),"no duplicated scroll or stock");
        var lot=AiBazaar.get(saved("shotLot"));
        check(lot!=null && lot.ownerId==id(second) && AiShotMarket.lots(second)==1,"restored owner and listing");
        check(AiBazaar.available(lot)[0]==458 && lot.lines.getFirst().unitAdena==saved("shotPrice"),"restored price and quantity");
        pass("cold restart kept both learned recipes, the exact 458 remaining shots, the lot and its proceeds");
    }
}

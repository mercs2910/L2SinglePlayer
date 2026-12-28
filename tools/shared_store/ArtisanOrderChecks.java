package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;

/** Real market and worker inventories, inside the disposable arena. */
final class ArtisanOrderChecks {
    private static List<AiBazaar.Lot> autonomous(Player p) {
        return AiBazaar.lotsOf(id(p)).stream().filter(l -> l.artisanRecipe).toList();
    }

    private static void restoreCash(Player p,int before) {
        int extra=p.getAdena()-before;
        if(extra>0)check(p.reduceAdena(ItemProcessType.FEE,extra,null,false),"restore adena");
        if(extra<0)give(p,57,-extra);
    }

    static void verify(Map<Integer,AiBot> workers) throws Exception {
        var bot=workers.get(57);
        var p=bot.getPlayer();
        var donor=workers.get(34).getPlayer();
        var seller=outsider;
        var need=List.copyOf(AiArtisanRecipes.orders(bot,p).keySet());
        check(need.size()>=2 && autonomous(p).isEmpty(),"at least two missed recipes and no existing requests");
        int regular=need.get(0), scroll=need.get(1), oldMoney=p.getAdena(), sellerMoney=seller.getAdena();
        int sellerItems=qty(seller,scroll), oldItems=qty(p,scroll), donorItems=qty(donor,scroll);
        int ordinary=0;
        try {
            // Market money excludes the full buff wallet (420,000 adena at Lv 42) and the road.
            give(p,57,AiBuffs.walletFor(p.getLevel())+200000);
            check(AiShotMarket.budget(bot,p)>=150,"fixture needs 150 spendable adena after all reserves");
            var line=new AiBazaar.Line(regular,2,0,0,0);
            line.unitAdena=77;
            var existing=AiBazaar.post(p,AiBazaar.Kind.BUY,true,List.of(line),0,List.of(),null);
            check(existing.ok(),"ordinary buy order: "+existing.text());
            ordinary=existing.lotId();
            AiFarmAsk.marketTick(bot,p,null,99,i->100);
            check(autonomous(p).isEmpty(),"cannot use money outside the given budget");
            AiFarmAsk.marketTick(bot,p,null,150,i->100);
            var lots=autonomous(p);
            check(lots.size()==1 && lots.get(0).lines.get(0).itemId==scroll && lots.get(0).lines.get(0).count==1,
                "no ordinary wish, skip already requested scroll, order one within combined budget");
            var lot=lots.get(0);
            var saved=AiData.parseJson(Files.readString(Path.of("data","aibots","market.json")));
            check(AiData.getList(saved,"lots").stream().anyMatch(l -> AiData.getInt(l,"id")==lot.id && AiData.getBoolean(l,"artisanRecipe",false)),
                "saved autonomous order provenance");
            var field=AiFarmAsk.class.getDeclaredField("BOOK");
            field.setAccessible(true);
            var book=(AiFarmAsk.Book)field.get(null);
            var ask=book.byLot(lot.id);
            check(ask!=null && ask.item==scroll,"paid request registered in the executor book");
            book.remove(ask); // A restart loses only the in-memory work assignment.
            AiFarmAsk.marketTick(bot,p,new AiBrain.Wish(Map.of(),List.of()),150,i->100);
            check(autonomous(p).size()==1 && book.byLot(lot.id)!=null,"re-attach the stored lot without duplication");
            check(!AiBazaar.reprice(p,lot.id,AiShotMarket.budget(bot,p)+1).ok(),"a haggle cannot spend the travel reserve");
            give(seller,scroll,1);
            give(donor,scroll,1);
            int before=p.getAdena();
            check(!AiBazaar.take(seller,lot.id,new int[]{1}).ok() && p.getAdena()==before && qty(seller,scroll)==sellerItems+1,
                "a crew drop before payment stops a duplicate purchase");
            AiFarmAsk.marketTick(bot,p,null,0,i->100);
            check(AiBazaar.get(lot.id)==null && book.byLot(lot.id)==null && AiBazaar.get(ordinary)!=null && line.unitAdena==77 && line.count==2,
                "remove only the completed autonomous request");
            check(donor.destroyItemByItemId(ItemProcessType.DESTROY,scroll,1,null,false),"remove simulated crew drop");
            AiFarmAsk.marketTick(bot,p,null,150,i->100);
            int delivery=autonomous(p).get(0).id;
            var trade=AiBazaar.take(seller,delivery,new int[]{1});
            check(trade.ok(),"real scroll delivery: "+trade.text());
            AiFarmAsk.onFilled(delivery,seller.getName(),new int[]{1});
            check(qty(p,scroll)==oldItems+1 && qty(seller,scroll)==sellerItems && p.getAdena()==before-100 && seller.getAdena()==sellerMoney+100
                && book.byLot(delivery)==null && !AiArtisanRecipes.orders(bot,p).containsKey(scroll),"one real scroll and one payment");
        } finally {
            AiFarmAsk.marketTick(bot,p,null,0,i->100);
            if(ordinary>0)AiBazaar.remove(p,ordinary);
            for(var entry:Map.of(seller,sellerItems,p,oldItems,donor,donorItems).entrySet()){
                int extra=qty(entry.getKey(),scroll)-entry.getValue();
                if(extra>0)entry.getKey().destroyItemByItemId(ItemProcessType.DESTROY,scroll,extra,null,false);
            }
            restoreCash(p,oldMoney);
            restoreCash(seller,sellerMoney);
        }
        pass("smith reuses paid recipe orders, protects ordinary lots and reserves, accepts only one real delivery");
    }
}

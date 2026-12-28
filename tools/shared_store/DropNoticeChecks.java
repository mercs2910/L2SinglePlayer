package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.check;
import static org.l2jmobius.gameserver.aibots.CombatArena.pass;
import static org.l2jmobius.gameserver.aibots.CombatArena.qty;
import static org.l2jmobius.gameserver.aibots.StoreChecks.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.managers.ItemManager;

/** Actual delivery and recipe paths. The checks never call a notification hook directly. */
final class DropNoticeChecks {
    private static AiData.Recipe recipe(int chance) {
        return new AiData.Recipe(0,SHOT,5,"Arena shots",0,chance,0,new int[][]{{ORE,1}},List.of("Ore"),0);
    }

    private static List<Map<String,Object>> recent(Player captain,int after) {
        var ids=Set.of(BOW,RING,BOOTS,ORE,SHOT);
        return rows(AiNotices.handle(captain,"view"),"rows").stream()
            .filter(r->field(r,"id")>after && ids.contains(field(r,"item"))).toList();
    }

    private static void once(List<Map<String,Object>> events,String who,String kind,int item,String text) {
        check(events.stream().filter(r->who.equals(r.get("who")) && kind.equals(r.get("kind"))
            && field(r,"item")==item && text.equals(r.get("text"))).count()==1,"one "+kind+" for "+who+" item "+item+" "+events);
    }

    private static void restore(Player p,int type,int before) {
        int extra=qty(p,type)-before;
        if(extra>0)p.destroyItemByItemId(ItemProcessType.DESTROY,type,extra,null,false);
        check(qty(p,type)==before,"restore original stack "+type);
    }

    static void verify(Player captain,AiBot artisan) {
        var worker=artisan.getPlayer();
        var gear=new LinkedHashMap<Item,Player>();
        int ore=qty(captain,ORE), shots=qty(captain,SHOT);
        int after=rows(AiNotices.handle(captain,"view"),"rows").stream().mapToInt(r->field(r,"id")).max().orElse(0);
        try {
            gear.put(captain.addItem(ItemProcessType.BUY,BOW,1,null,false),captain);
            gear.put(captain.addItem(ItemProcessType.REWARD,RING,1,null,false),captain);
            // A CRAFT inventory operation alone can also be a refund, not a completed recipe.
            gear.put(captain.addItem(ItemProcessType.CRAFT,BOOTS,1,null,false),captain);
            captain.addItem(ItemProcessType.LOOT,ORE,2,null,false);
            var failed=AiSocial.craft(captain,recipe(0),null);
            check(gear.size()==3 && !gear.containsKey(null) && failed.performed() && !failed.success()
                && qty(captain,ORE)==ore+1 && qty(captain,SHOT)==shots,"failed recipe consumes one ore only");
            check(recent(captain,after).isEmpty(),"no gear notices for purchases, rewards, refunds, materials or failed craft");

            // The distributed ground item takes the object overload. Auto-loot and sweep take the ID overload.
            var drop=ItemManager.createItem(ItemProcessType.LOOT,BOW,1,captain);
            gear.put(drop,captain);
            captain.addItem(ItemProcessType.LOOT,drop,null,false);
            gear.put(worker.addItem(ItemProcessType.SWEEP,RING,1,null,false),worker);
            var pickup=ItemManager.createItem(ItemProcessType.PICKUP,BOOTS,1,captain);
            gear.put(pickup,captain);
            captain.addItem(ItemProcessType.PICKUP,pickup,null,false);
            check(gear.size()==6 && !gear.containsKey(null),"real gear objects");
            gear.forEach((item,p)->check(p.getInventory().getItemByObjectId(item.getObjectId())==item,"retained gear "+item));
            check(AiSocial.craft(captain,recipe(100),null).success() && qty(captain,SHOT)==shots+5
                && qty(captain,ORE)==ore,"one five-shot batch delivered");
            AiNotices.tick(captain,System.currentTimeMillis()+5000);
            var events=recent(captain,after);
            check(events.size()==4,"three drops and one product, no duplicates "+events);
            once(events,captain.getName(),"loot",BOW,"Здобуто спорядження");
            once(events,AiCompanion.title(worker.getName()),"loot",RING,"Здобуто спорядження");
            once(events,captain.getName(),"loot",BOOTS,"Здобуто спорядження");
            once(events,captain.getName(),"craft",SHOT,"Виготовлено ×5");
        } finally {
            gear.forEach((item,p)->{
                if(item!=null && p.getInventory().getItemByObjectId(item.getObjectId())==item)
                    p.destroyItem(ItemProcessType.DESTROY,item,null,false);
            });
            restore(captain,SHOT,shots);
            restore(captain,ORE,ore);
        }
        pass("actual loot, pickup, artisan sweep and one completed batch reach the captain, unsuccessful actions stay silent");
    }
}

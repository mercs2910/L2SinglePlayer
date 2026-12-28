package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashMap;
import java.util.List;

import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** The second arena party, before its scripted jump to the second class. */
final class ArtisanGearChecks {
    private static long gain(Player p,Item item) {
        return AiWorth.gain(p,AiSocial.profile(p),AiData.getGear(item.getId()),item,false);
    }

    private static void held(Player p,Item item,String why) {
        check(item.getOwnerId()==id(p) && p.getInventory().getItemByObjectId(item.getObjectId())==item,why);
    }

    private static void award(List<AiBot> party,Player donor,Item item) {
        long best=party.stream().mapToLong(b->gain(b.getPlayer(),item)).max().orElseThrow();
        check(best>=AiWorth.REAL && best>gain(donor,item),"real upgrade for a different class "+item);
        var eligible=party.stream().map(AiBot::getPlayer).filter(p->gain(p,item)==best).toList();
        AiArtisanGear.share(party);
        var wearer=eligible.stream().filter(p->item.getOwnerId()==id(p)).findFirst()
            .orElseThrow(()->new AssertionError("not with the strongest recipient, item "+item.getId()+" owner "+item.getOwnerId()+" expected "+eligible));
        held(wearer,item,"exact item moved");
        check(item.isEquipped() && wearer.getActiveWeaponInstance()==item && donor.getInventory().getItemByObjectId(item.getObjectId())==null,
            "wearer equipped the actual weapon "+item);
        AiArtisanGear.share(party);
        held(wearer,item,"never transfer an equipped piece");
        check(party.stream().mapToInt(b->qty(b.getPlayer(),item.getId())).sum()==1,"no copy after retry");
    }

    static void verify(Player captain,List<AiBot> party) throws Exception {
        var levels=new HashMap<Player,Integer>();
        var hands=new HashMap<Player,Item>();
        for(var b:party) {
            var p=b.getPlayer();
            levels.put(p,p.getLevel());
            hands.put(p,p.getActiveWeaponInstance());
            p.getStat().setLevel((byte)10);
        }
        var mage=party.stream().filter(b->b.getCareer().targetClass()==17).findFirst().orElseThrow();
        var donor=mage.getPlayer();
        boolean town=donor.isInsideZone(ZoneId.PEACE);
        if(!town)donor.setInsideZone(ZoneId.PEACE,true);
        int x=donor.getX(), y=donor.getY(), z=donor.getZ();
        try {
            var club=donor.addItem(ItemProcessType.SWEEP,2501,1,null,false);
            check(AiArtisanGear.needed(party,donor,club),"level 10 workers need Bone Club");
            AiStoreAuto.pack(captain,mage,donor);
            held(donor,club,"useful gear survives an automatic deposit");
            donor.setXYZ(x+5000,y,z);
            try {
                AiArtisanGear.share(party);
                held(donor,club,"no remote handoff");
            } finally { donor.setXYZ(x,y,z); }

            var line=new AiBazaar.Line(club.getId(),1,0,club.getObjectId(),0);
            line.unitAdena=120000;
            var sale=AiBazaar.post(donor,AiBazaar.Kind.SELL,true,List.of(line),0,List.of(),null);
            check(sale.ok(),"market listing "+sale.text());
            try {
                AiArtisanGear.share(party);
                held(donor,club,"listed gear stays available to the buyer");
            } finally { check(AiBazaar.remove(donor,sale.lotId()).ok(),"remove test lot"); }
            donor.startTrade(captain);
            try {
                AiArtisanGear.share(party);
                held(donor,club,"no gear transfer during a trade");
            } finally { donor.cancelActiveTrade(); }
            award(party,donor,club);
            pass("level 10 sweep, closest eligible party, largest actual gain, real weapon equipped once. Market, trade and auto-deposit protections");

            var d=donor.addItem(ItemProcessType.LOOT,158,1,null,false);
            AiArtisanGear.share(party);
            held(donor,d,"D weapon waits until level 20");
            for(var b:party)b.getPlayer().getStat().setLevel((byte)20);
            d.setEnchantLevel(3);
            AiArtisanGear.share(party);
            held(donor,d,"enchanted gear protected");
            d.setEnchantLevel(0);
            award(party,donor,d);
            var issued=give(donor,169,1);
            var ledger=new AiStoreLedger(id(captain));
            ledger.issued(donor,issued,1);
            ledger.save();
            AiArtisanGear.share(party);
            held(donor,issued,"an explicit grant stays with its recipient");
            pass("level 20 D weapon goes to the largest upgrade, grade, enchant and exact captain grant respected");
        } finally {
            if(!town)donor.setInsideZone(ZoneId.PEACE,false);
            for(var b:party) {
                var p=b.getPlayer();
                for(int type:new int[]{2501,158,169}) {
                    var item=p.getInventory().getItemByItemId(type);
                    if(item==null)continue;
                    if(item.isEquipped())p.getInventory().unEquipItemInSlot(item.getLocationSlot());
                    p.destroyItem(ItemProcessType.DESTROY,item,null,false);
                }
                p.getStat().setLevel(levels.get(p).byteValue());
                if(hands.get(p)!=null && !hands.get(p).isEquipped())p.getInventory().equipItem(hands.get(p));
            }
            var ledger=new AiStoreLedger(id(captain));
            ledger.reconcile(donor);
            ledger.save();
        }
    }
}

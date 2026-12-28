package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;

/** Real town counter and dynamically quoted fee, without spending or handing out any materials. */
final class ForgeCatalogChecks {
    static void verify(Player smith) {
        var npc=World.getNpc(30300);
        var prices=AiForge.prices();
        check(npc!=null && AiForge.nearbySmiths().contains(npc.getId()) && !AiForge.nearbySmiths().contains(31756),
            "Pushkin is a live counter, Mr. Cat is not");
        check(prices.keySet().equals(Set.of(5551,5552,5553,5554)),"exact NPC-only products "+prices);
        var parts=Map.of(5551,1,5552,1,5553,1,5554,4);
        var total=AiForge.total(parts);
        check(total.get(4045)==8 && total.get(4039)==40 && total.get(1868)==80,"four holders for Draconic Bow");
        check(AiForge.total(Map.of(5554,Integer.MAX_VALUE)).isEmpty() && AiForge.total(Map.of(5554,0)).isEmpty()
            && AiForge.total(Map.of(5554,1,5477,1)).isEmpty(),"reject overflow, empty and unknown orders");
        int x=smith.getX(),y=smith.getY(),z=smith.getZ(),cash=smith.getAdena();
        var previous=smith.getMultiSell();
        try {
            smith.setXYZ(npc.getX()+25,npc.getY(),npc.getZ());
            var open=AiMultisell.open(smith,npc,1004,false);
            int fee=0;
            for(var line:parts.entrySet()) {
                var entry=open.stream().filter(e->AiMultisell.product(e)==line.getKey()).findFirst().orElseThrow();
                fee+=line.getValue()*AiMultisell.needs(entry,57);
            }
            var current=smith.getMultiSell();
            check(fee>0 && total.get(57)==fee && AiForge.verify(smith,npc,parts,total),"fresh quote for mixed forge order "+total);
            var changed=new HashMap<>(total);
            changed.put(57,fee-1);
            check(!AiForge.verify(smith,npc,parts,changed),"no higher price than approved");
            changed.put(57,fee+1);
            check(!AiForge.verify(smith,npc,parts,changed),"no stale overpayment");
            changed.put(57,fee);
            changed.remove(4045);
            check(!AiForge.verify(smith,npc,parts,changed) && !AiForge.verify(smith,null,parts,total),"no missing inputs or absent NPC");
            smith.setXYZ(npc.getX()+3000,npc.getY(),npc.getZ());
            check(!AiForge.verify(smith,npc,parts,total) && smith.getMultiSell()==current && smith.getAdena()==cash,
                "stale open exchange from a distance cannot authorize a forge job, verification never pays");
        } finally {
            smith.setMultiSell(previous);
            smith.setXYZ(x,y,z);
        }
        pass("live Pushkin quote covers four materials, rejects incomplete, remote, stale and overflowing orders");
    }
}

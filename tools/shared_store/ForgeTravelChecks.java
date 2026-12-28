package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Npc;
import org.l2jmobius.gameserver.entity.actor.Player;

/** Start outside talking range. Only the game movement engine may close the remaining distance. */
final class ForgeTravelChecks {
    private record Entrance(Npc npc,int x,int y,int z) {}

    private static Entrance approach(Player p,Npc forge){
        var counters=AiSocial.findNpcs(p,1_000_000,n -> AiForge.nearbySmiths().contains(n.getId()) && n.calculateDistance2D(forge)<1000,20);
        for(var npc:counters){
            int tx=npc.getX(),ty=npc.getY(),tz=npc.getZ();
            for(int margin:new int[]{85,60,40}){
                for(int i=0;i<32;i++){
                    int distance=Npc.INTERACTION_DISTANCE+margin;
                    double dx=Math.cos(i*Math.PI/16),dy=Math.sin(i*Math.PI/16);
                    int x=tx+(int)(distance*dx),y=ty+(int)(distance*dy);
                    if(counters.stream().anyMatch(n->n!=npc && Math.hypot(n.getX()-x,n.getY()-y)<distance+2))continue;
                    int z=AiMove.groundZ(x,y,tz);
                    if(Math.abs(z-tz)>80)continue;
                    // At a counter the NPC's cell can be blocked. Walk to talking distance in front of it.
                    int stop=Npc.INTERACTION_DISTANCE-50;
                    int sx=tx+(int)(stop*dx),sy=ty+(int)(stop*dy);
                    String path=AiMove.reach(x,y,z,sx,sy,AiMove.groundZ(sx,sy,tz),npc.getInstanceId());
                    if("direct".equals(path) || "no geodata".equals(path))return new Entrance(npc,x,y,z);
                }
            }
        }
        throw new AssertionError("walkable entry to Giran forge, counters="+counters.size());
    }

    static void verify(Player owner,AiBot bot) throws Exception {
        var p=bot.getPlayer();
        var forge=World.getNpc(30300);
        check(forge!=null && AiForge.nearbySmiths().contains(forge.getId()),"real Giran forge");
        check(AiForgeTrip.assigned(owner,p) && !AiForgeTrip.assigned(outsider,p),"only the assigned worker can visit for its owner");
        int x=p.getX(),y=p.getY(),z=p.getZ(),funds=p.getAdena();
        var party=p.getParty();
        var start=approach(p,forge);
        var npc=start.npc();
        int staleJob=Integer.MAX_VALUE;
        try {
            p.stopMove(null);
            bot.getMove().reset();
            p.setXYZ(start.x(),start.y(),start.z());
            System.out.println("PROBE forge walk from "+start+" radius "+Npc.INTERACTION_DISTANCE);
            check(!p.isInsideRadius3D(npc,Npc.INTERACTION_DISTANCE),"start outside the smith's interaction distance");
            AiForgeTrip.request(owner,p,staleJob);
            AiForgeTrip.cancel(id(owner));
            check(!AiForgeTrip.tick(bot,p) && p.getParty()==party,"withdrawal before departure keeps the party");
            AiForgeTrip.request(owner,p,staleJob);
            check(AiForgeTrip.tick(bot,p) && AiForgeTrip.traveling(bot,System.currentTimeMillis()) && !p.isInParty(),
                "smith leaves to work while the other artisans keep their party");
            AiForgeTrip.request(owner,p,staleJob);
            long deadline=System.currentTimeMillis()+8_000;
            while(!p.isInsideRadius3D(npc,Npc.INTERACTION_DISTANCE) && System.currentTimeMillis()<deadline){
                Thread.sleep(150);
                bot.getMove().pump(p);
            }
            check(p.isInsideRadius3D(npc,Npc.INTERACTION_DISTANCE) && ((p.getX()!=start.x()) || (p.getY()!=start.y())),
                "walk to NPC #"+npc.getId()+" distance "+p.calculateDistance3D(npc)+" movement "+bot.getMove().mapState().why());
            AiForgeTrip.tick(bot,p);
            check(!AiForgeTrip.traveling(bot,System.currentTimeMillis()) && p.getAdena()==funds,"an expired job cannot spend or keep the smith at the counter");
        } finally {
            AiForgeTrip.cancel(id(owner));
            bot.getMove().reset();
            p.stopMove(null);
            p.setXYZ(x,y,z);
            AiArtisans.sync(owner);
        }
        check(p.isInParty() && bot.getGroup().isManaged() && p.getParty().getMemberCount()==5,"artisan returns to the active workshop party");
        pass("real walk into blacksmith interaction range, cancellation, expired job and return to the five artisans");
    }
}

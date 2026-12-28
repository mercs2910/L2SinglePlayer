package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.data.xml.SkillData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;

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
    }
}

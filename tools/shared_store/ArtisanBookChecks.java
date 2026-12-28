package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;

import java.util.HashSet;
import java.util.List;

import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.item.recipe.RecipeList;

/** Only used by the disposable shared-store arena. */
final class ArtisanBookChecks {
    private static String name;
    private static List<?> expected;

    private static List<Integer> row(RecipeList recipe) {
        return List.of(recipe.getItemId(),recipe.getLevel(),recipe.getSuccessRate(),recipe.getCount());
    }

    static void verify(Player owner,AiBot artisanSmith) throws Exception {
        Player p=artisanSmith.getPlayer();
        int smithId=id(p);
        name=p.getName();
        var data=RecipeData.getInstance();
        var shots=data.getRecipeByItemId(1806);
        var common=data.getRecipeByItemId(6928);
        var chance=data.getRecipeByItemId(5008);
        check(shots.getLevel()>p.getDwarvenCraft() && chance.getSuccessRate()==60,"real higher-level and 60% recipes");
        p.registerDwarvenRecipeList(shots,true);
        p.registerDwarvenRecipeList(chance,true);
        p.registerCommonRecipeList(common,true);
        // This scroll exists only in the bag. There is also a separate book on an inactive subclass.
        give(p,3009,1);
        try(var conn=DatabaseFactory.getConnection()){
            check("arena".equals(conn.getCatalog()),"isolated recipe-book database");
            try(var ps=conn.prepareStatement("INSERT INTO character_recipebook (charId,id,classIndex,type) VALUES (?,?,1,1)")){
                ps.setInt(1,smithId);
                ps.setInt(2,data.getRecipeByItemId(1805).getId());
                ps.executeUpdate();
            }
        }
        var books=AiArtisanBooks.show(owner,smithId);
        check(books.size()==1 && name.equals(books.getFirst().get("name")) && Boolean.TRUE.equals(books.getFirst().get("active")),"one assigned smith "+books);
        expected=(List<?>)books.getFirst().get("recipes");
        check(expected.containsAll(List.of(row(shots),row(chance),row(common))) && new HashSet<>(expected).size()==expected.size(),"known recipes of either book, no duplicates "+books);
        check(!expected.contains(row(data.getRecipeByItemId(3009))) && !expected.contains(row(data.getRecipeByItemId(1805))),"no bag scrolls or inactive subclass");
        check(AiArtisanBooks.show(outsider,smithId).isEmpty(),"live artisan belongs only to the assigned captain");
        check(AiArtisanBooks.show(owner,saved("artisan.57")).isEmpty(),"cannot request first captain's smith");
        check(AiArtisanBooks.show(smith,smithId).stream().map(b->b.get("name")).toList().equals(List.of(smith.getName())),"a captain smith sees only their own book");
        check(AiCompanion.owner(smith.getName())==null,"main fixture smith unassigned during artisan check");
        AiCompanionState.take(smith.getName(),owner.getName(),any->true);
        try {
            var both=AiArtisanBooks.show(owner,smithId);
            check(both.size()==2 && both.stream().anyMatch(b->smith.getName().equals(b.get("name")) && ((List<?>)b.get("recipes")).contains(row(data.getRecipeByItemId(1805)))),"both main and artisan smiths "+both);
        } finally {
            AiCompanionState.release(smith.getName());
        }
        pass("learned common, dwarven, higher-level and chance recipes for artisan, captain and crew smiths. No scrolls, other owners or duplicate entries");
    }

    static void offline(Player owner,int smithId) throws Exception {
        var books=AiArtisanBooks.show(owner,smithId);
        check(books.size()==1 && name.equals(books.getFirst().get("name")) && Boolean.FALSE.equals(books.getFirst().get("active"))
            && expected.equals(books.getFirst().get("recipes")),"resting smith keeps the same learned recipes after logout "+books);
        check(AiArtisanBooks.show(outsider,smithId).isEmpty(),"resting artisan belongs only to the assigned captain");
        pass("resting smith's saved book matches active recipes and excludes the inactive subclass");
    }
}

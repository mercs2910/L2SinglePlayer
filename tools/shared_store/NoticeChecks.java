package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;
import static org.l2jmobius.gameserver.aibots.StoreChecks.field;
import static org.l2jmobius.gameserver.aibots.StoreChecks.rows;

import java.util.HashSet;
import java.util.Map;
import java.util.function.Predicate;

import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.actor.Player;

/** Exercise the same LVCrew packets a player receives, across both disposable arena processes. */
final class NoticeChecks {
    private static final int IRON=1869;
    private static final String LOOT="Спойлер приніс на склад залізну руду.";
    private static final String CRAFT="Коваль виготовив заряди душі C.";
    private static final String QUIET="Загін ремісників повернувся до міста.";
    private static long now;

    private static void tick(Player owner) {
        now=Math.max(now,System.currentTimeMillis())+5000;
        AiNotices.tick(owner,now);
    }

    @SuppressWarnings("unchecked")
    private static Map<String,Object> call(Player owner,String command) {
        var client=(CombatArena)owner.getClient();
        client.response=null;
        AiCrewDesk.click(owner,"notices "+command);
        check(client.response!=null,"no LVCrew reply for notices "+command);
        var root=(Map<String,Object>)AiData.parseJson(client.response);
        var panel=(Map<String,Object>)root.get("notices");
        check(panel!=null && Boolean.TRUE.equals(panel.get("reply")) && panel.get("rows") instanceof java.util.List<?>
            && panel.get("muted") instanceof Boolean && panel.get("note") instanceof String,"notice reply "+command+" "+root);
        var ids=new HashSet<Integer>();
        for(var row:rows(panel,"rows")) {
            int id=field(row,"id");
            long at=((Number)row.get("at")).longValue();
            check(id>0 && ids.add(id) && Math.abs(at-System.currentTimeMillis()/1000)<3600
                && row.get("kind") instanceof String && row.get("who") instanceof String && row.get("text") instanceof String
                && row.get("item") instanceof Number && row.get("amount") instanceof Number
                && row.get("read") instanceof Boolean && row.get("pending") instanceof Boolean,"invalid notice "+row);
        }
        return panel;
    }

    private static Map<String,Object> one(Map<String,Object> panel,Predicate<Map<String,Object>> match,String label) {
        var found=rows(panel,"rows").stream().filter(match).toList();
        check(found.size()==1,"expected one "+label+" in "+panel);
        return found.getFirst();
    }

    private static int event(Map<String,Object> panel,String kind,String text,int item,boolean read) {
        var row=one(panel,r->text.equals(r.get("text")),text);
        check(kind.equals(row.get("kind")) && field(row,"item")==item && Boolean.valueOf(read).equals(row.get("read"))
            && Boolean.FALSE.equals(row.get("pending")),"notice content and read status "+row);
        return field(row,"id");
    }

    private static void history(Map<String,Object> panel) {
        check(Boolean.TRUE.equals(panel.get("muted")),"owner mute preference");
        check(event(panel,"loot",LOOT,IRON,true)==saved("notice.loot")
            && event(panel,"craft",CRAFT,StoreChecks.SHOT,true)==saved("notice.craft")
            && event(panel,"info",QUIET,0,false)==saved("notice.quiet"),"stable history and read boundary");
    }

    static void start() {
        AiNotices.event(captain,"loot",LOOT,IRON);
        AiNotices.event(captain,"craft",CRAFT,StoreChecks.SHOT);
        tick(captain);
        var first=call(captain,"view");
        save("notice.loot",event(first,"loot",LOOT,IRON,false));
        save("notice.craft",event(first,"craft",CRAFT,StoreChecks.SHOT,false));
        check(Boolean.TRUE.equals(call(captain,"mute 1").get("muted")),"mute enabled");
        AiNotices.event(captain,"info",QUIET,0);
        tick(captain);
        var muted=call(captain,"view");
        save("notice.quiet",event(muted,"info",QUIET,0,false));
        for(Player other:new Player[]{member,outsider}) {
            var foreign=call(other,"read "+saved("notice.quiet"));
            check(Boolean.FALSE.equals(foreign.get("muted")) && rows(foreign,"rows").stream()
                .noneMatch(r->LOOT.equals(r.get("text")) || CRAFT.equals(r.get("text")) || QUIET.equals(r.get("text"))),
                "separate history for "+other.getName());
        }
        event(call(captain,"view"),"info",QUIET,0,false);
        history(call(captain,"read "+saved("notice.craft")));
        tick(captain);
        history(call(captain,"view"));
        pass("notices delivered once, mute keeps history, read through an ID excludes newer events and other owners");
    }

    static void resume() {
        history(call(captain,"view"));
        check(Boolean.FALSE.equals(call(captain,"mute 0").get("muted")),"unmute after restart");
        event(call(captain,"view"),"info",QUIET,0,false);
        pass("notice IDs, read boundary, unread history and mute persisted across a cold restart");
    }

    private static int progressId(Map<String,Object> panel,String name,String kind) {
        return field(one(panel,r->name.equals(r.get("who")) && kind.equals(r.get("kind")),name+" "+kind),"id");
    }

    // The caller ticks once before the fixture advances this party from level 1 to level 42.
    static void progress(Player owner,AiBot smith) {
        var p=smith.getPlayer();
        var name=AiCompanion.title(p.getName());
        var recipe=RecipeData.getInstance().getRecipeByItemId(1804);
        check(p.getLevel()==42 && !p.hasRecipeList(recipe.getId()),"new artisan before recipe notice");
        tick(owner);
        var advanced=call(owner,"view");
        int level=progressId(advanced,name,"level"), job=progressId(advanced,name,"class");
        check(rows(advanced,"rows").stream().noneMatch(r->name.equals(r.get("who")) && "recipe".equals(r.get("kind"))),
            "no learned recipe before registration");
        p.registerDwarvenRecipeList(recipe,true);
        try {
            tick(owner);
            var learned=call(owner,"view");
            int notice=progressId(learned,name,"recipe");
            check(one(learned,r->field(r,"id")==notice,"learned recipe").get("item") instanceof Number item
                && item.intValue()==recipe.getItemId(),"recipe points to its product");
            StoreChecks.sample(owner,"notices");
            tick(owner);
            var again=call(owner,"view");
            check(progressId(again,name,"level")==level && progressId(again,name,"class")==job
                && progressId(again,name,"recipe")==notice,"unchanged progress cannot repeat on another tick");
            check(rows(call(outsider,"view"),"rows").stream().noneMatch(r->name.equals(r.get("who"))),"private artisan progress");
        } finally {
            p.unregisterRecipeList(recipe.getId());
        }
        pass("artisan level, profession and learned product reported once to the right owner");
    }
}

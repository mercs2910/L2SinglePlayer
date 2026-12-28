package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;
import java.util.*;
import java.util.regex.*;
import java.util.concurrent.*;
import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.data.xml.RecipeData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.clan.Clan;
import org.l2jmobius.gameserver.entity.zone.ZoneId;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.itemcontainer.Inventory;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.handler.CommunityBoardHandler;

@SuppressWarnings("unchecked")
final class StoreChecks {
    static final int ORE=1785, SHOT=1464, CRYSTAL=1459, BOW=283, RING=883, HEAL=1539, BOOTS=64;
    static final Pattern TOKEN=Pattern.compile("\"token\"\\s*:\\s*(-?\\d+)");
    static int num(Object o){return ((Number)o).intValue();}
    static int field(Map<String,Object> m,String key){return num(m.get(key));}
    static List<?> list(Map<String,Object> m,String key){return (List<?>)m.getOrDefault(key,List.of());}
    static List<Map<String,Object>> rows(Map<String,Object> m,String key){return (List<Map<String,Object>>)list(m,key);}
    static List<?> row(Map<String,Object> m,String key,int index,int value){
        return list(m,key).stream().map(e->(List<?>)e).filter(e->num(e.get(index))==value).findFirst().orElse(null);
    }
    static List<?> item(Map<String,Object> m,int type){return row(m,"items",1,type);}
    static List<?> object(Map<String,Object> m,int oid){return row(m,"items",0,oid);}
    static int held(Map<String,Object> m,int type){var item=item(m,type);return item==null?0:num(item.get(2));}
    static int stock(int type){return held(view(captain),type);}
    static int oid(int type){return num(item(view(captain),type).get(0));}
    static Map<String,Object> call(Player who,String command){
        var c=(CombatArena)who.getClient();c.response=null;
        var handler=CommunityBoardHandler.getInstance().getHandler("_bbscrew");
        if(handler!=null)check(handler.onCommand("_bbscrew desk store "+command,who),"desk bypass");
        else AiCrew.click(who,"desk store "+command);
        check(c.response!=null,"no LVCrew packet for "+command);
        var root=(Map<String,Object>)AiData.parseJson(c.response);
        var m=(Map<String,Object>)root.get("store");
        check(m!=null,"store key absent "+root.keySet());
        // AiData parses floating point numbers. Keep the actual decimal token from the wire.
        Matcher matcher=TOKEN.matcher(c.response);
        if(matcher.find())m.put("token",matcher.group(1));
        if(!command.endsWith(" view"))System.out.println("PROBE cmd "+who.getName()+" "+command.substring(command.indexOf(' ',command.indexOf(' ')+1)+1)+" -> "+m.get("note"));
        return m;
    }
    static void sample(Player p,String name){
        if(System.getProperty("probe.samples","").isEmpty())return;
        try {
            var response=((CombatArena)p.getClient()).response;
            java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("probe.samples"),name+".json"),response+"\n");
        } catch(Exception e){throw new AssertionError(e);}
    }
    static Map<String,Object> open(Player who,int from,int filter,int page,int craftPage){
        return call(who,id(captain)+" 0 "+from+" "+filter+" "+page+" "+craftPage+" view");
    }
    static Map<String,Object> view(Player who){return open(who,0,0,0,0);}
    static String command(Map<String,Object> m,String action){
        return field(m,"owner")+" "+m.get("token")+" "+field(m,"source")+" "+field(m,"filter")+" "+field(m,"page")+" "+field(m,"craftPage")+" "+action;
    }
    static Map<String,Object> act(Player who,String action){return call(who,command(view(who),action));}
    static String putCmd(Player actor,Player from,Item it,int n){
        return command(open(actor,id(from),0,0,0),"put "+it.getObjectId()+" "+n);
    }
    static void put(Player actor,Player from,Item it,int n){
        int type=it.getId(), before=stock(type), beforeFrom=qty(from,type);
        String cmd=putCmd(actor,from,it,n);
        var answer=call(actor,cmd);
        check(qty(from,type)==beforeFrom-n && stock(type)==before+n,"put "+type+" x"+n+" "+answer.get("note"));
    }
    static Item add(int type,int n){
        Item item=give(captain,type,n);put(captain,captain,item,n);return item;
    }
    static int ask(Player who,int type,int n,String reason){
        int obj=oid(type);
        var answer=act(who,"ask "+obj+" "+n+" "+reason);
        var j=rows(answer,"jobs").stream().filter(job->reason.equals(job.get("reason"))).findFirst().orElseThrow(()->new AssertionError("ask "+answer));
        check(field(j,"n")==n && num(list(j,"item").get(0))==obj,"job terms");
        return field(j,"id");
    }
    static boolean pending(Map<String,Object> m,int job){return rows(m,"jobs").stream().anyMatch(j->field(j,"id")==job);}
    static boolean pending(int job){return pending(view(captain),job);}
    static int sql(String query) throws Exception {
        try(var db=DatabaseFactory.getConnection();var st=db.createStatement();var rs=st.executeQuery(query)){
            check(rs.next(),"query "+query);return rs.getInt(1);
        }
    }
    static void stored(int type,int n) throws Exception {
        String where=" FROM items WHERE owner_id="+id(captain)+" AND item_id="+type+" AND loc='SHAREDWH'";
        int count=sql("SELECT COALESCE(SUM(count),0)"+where);
        check(count==n && stock(type)==n && sql("SELECT COUNT(*)"+where)==(n==0?0:1),"unique SQL stack "+type+" expected "+n+" got "+count+" (wire "+stock(type)+")");
    }
    static void transfers() throws Exception {
        var first=call(captain,"0 0 0 0 0 0 view");
        sample(captain,"empty");
        check(field(first,"owner")==id(captain) && field(first,"people")==3 && Boolean.FALSE.equals(first.get("clan")),"personal scope "+first);
        check(list(first,"bags").size()==3 && num(row(first,"targets",0,-1).get(2))==3 && num(row(first,"targets",0,-2).get(2))==1,"pack selection "+first);
        check(first.get("token")!=null,"wire token");
        var gear=captain.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LFINGER);
        call(captain,putCmd(captain,captain,gear,1));
        check(gear.isEquipped() && stock(895)==0,"equipped item protected");
        Item weapon=give(captain,BOW,1);weapon.setEnchantLevel(8);weapon.updateDatabase(true);
        save("weapon",weapon.getObjectId());
        put(captain,captain,weapon,1);
        var w=object(view(captain),saved("weapon"));
        check(num(w.get(3))==8 && num(w.get(5))==3,"enchanted protected "+w);
        act(captain,"mark "+saved("weapon"));
        check(num(object(view(captain),saved("weapon")).get(5))==3,"mark rejected for +8");
        check(held(open(captain,0,2,0,0),BOW)==1 && held(open(captain,0,1,0,0),BOW)==0,"equipment filter");
        Item ore=give(captain,ORE,1000);
        for(int n:new int[]{0,-1,1001,Integer.MAX_VALUE}){
            call(captain,putCmd(captain,captain,ore,n));
            check(qty(captain,ORE)==1000 && stock(ORE)==0,"invalid deposit "+n);
        }
        ddl("CREATE TRIGGER probe_deposit BEFORE INSERT ON items FOR EACH ROW IF NEW.loc='SHAREDWH' AND NEW.item_id=1785 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='PROBE EXPECTED TEST FAILURE: deposit'; END IF");
        try{
            System.out.println("PROBE begin intentional stock insert failure, expect one SQL exception");
            call(captain,putCmd(captain,captain,ore,600));
        }finally{ddl("DROP TRIGGER probe_deposit");}
        stored(ORE,0);
        check(qty(captain,ORE)==1000 && sql("SELECT SUM(count) FROM items WHERE item_id=1785 AND loc='INVENTORY'")==1000,"deposit rollback");
        pass("intentional SQL failure rolled back split deposit in memory and database");
        String split=putCmd(captain,captain,ore,600);
        call(captain,split);
        check(qty(captain,ORE)==400 && stock(ORE)==600,"split");
        String replay=putCmd(captain,captain,ore,100);
        call(captain,replay);call(captain,replay);
        check(qty(captain,ORE)==300 && stock(ORE)==700,"repeat put must commit once");
        put(captain,smith,give(smith,ORE,100),80);
        check(qty(smith,ORE)==20,"pack bag source");
        stored(ORE,780);
        pass("pack scope, equipped rejection, +8 protection, filter, invalid counts, split, replay, bot bag and stack merge");
        int oreId=oid(ORE);save("ore",oreId);
        var denied=view(member);check(held(denied,ORE)==0 && list(denied,"log").isEmpty(),"outsider information leak");
        clan();
        var shared=view(member);
        check(Boolean.TRUE.equals(shared.get("clan")) && num(item(shared,ORE).get(0))==oreId && field(shared,"people")==4,"same stock after clan "+shared);
        check(list(shared,"bags").size()==1 && list(shared,"targets").isEmpty() && list(shared,"stores").size()==2,"clan controls");
        put(member,member,give(member,ORE,120),120);
        stored(ORE,900);
        view(captain);sample(captain,"stock");
        int own=qty(captain,ORE);
        String ctrl=command(view(member),"put "+ore.getObjectId()+" 1").replaceFirst(" 0 0 0 0 put "," "+id(captain)+" 0 0 0 put ");
        call(member,ctrl);check(qty(captain,ORE)==own,"member cannot steal deposit from captain");
        act(member,"take "+oreId+" 20 "+id(member));
        act(captain,"take "+oreId+" 20 "+id(outsider));
        act(captain,"take "+oreId+" 301 -1");
        act(captain,"take "+oreId+" "+Integer.MAX_VALUE+" -1");
        check(stock(ORE)==900 && qty(member,ORE)==0 && qty(outsider,ORE)==0,"unauthorized take or partial group transfer");
        ddl("CREATE TRIGGER probe_group BEFORE INSERT ON items FOR EACH ROW IF NEW.loc='INVENTORY' AND NEW.item_id=1785 AND NEW.owner_id="+id(archer)+" THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='PROBE EXPECTED TEST FAILURE: group'; END IF");
        try{
            System.out.println("PROBE begin intentional last recipient failure, expect one SQL exception");
            act(captain,"take "+oreId+" 10 -1");
        }finally{ddl("DROP TRIGGER probe_group");}
        stored(ORE,900);
        check(qty(captain,ORE)==300 && qty(smith,ORE)==20 && qty(archer,ORE)==0,"group rollback in bags");
        check(sql("SELECT SUM(count) FROM items WHERE item_id=1785 AND loc='INVENTORY'")==320,"group rollback in database");
        pass("intentional failure on last recipient rolled back entire group");
        act(captain,"take "+oreId+" 10 -1");
        check(qty(captain,ORE)==310 && qty(smith,ORE)==30 && qty(archer,ORE)==10 && qty(member,ORE)==0,"pack only");
        act(captain,"take "+oreId+" 20 -2");
        check(qty(captain,ORE)==310 && qty(smith,ORE)==30 && qty(archer,ORE)==30,"archer only");
        stored(ORE,850);
        pass("same stack after clan expansion, deposit rights, denied withdrawal, all-or-nothing group validation, whole pack and archers");
        int job=ask(member,ORE,30,"Руда для запасу");
        sample(member,"member");
        act(member,"yes "+job+" 30");act(captain,"yes "+job+" 31");
        check(pending(job) && stock(ORE)==850 && qty(member,ORE)==0,"approval must be by owner and within quantity");
        String approve=command(view(captain),"yes "+job+" 15");
        call(captain,approve);call(captain,approve);
        act(captain,"yes "+job+" 15");
        check(!pending(job) && qty(member,ORE)==15 && stock(ORE)==835,"one partial approval, no replay");
        int no=ask(member,ORE,5,"Відмова");
        act(captain,"no "+no);act(captain,"yes "+no+" 5");
        int cancel=ask(member,ORE,8,"Скасовую");
        act(member,"no "+cancel);
        check(!pending(no) && !pending(cancel) && stock(ORE)==835 && qty(member,ORE)==15,"rejection and cancellation are final");
        captain.getClan().addClanMember(outsider);
        int left=ask(outsider,ORE,4,"Колишній член");
        check(!pending(view(member),left),"other clan requests are private");
        String stale=command(view(outsider),"ask "+oreId+" 1 Чужий");
        captain.getClan().removeClanMember(id(outsider),0);
        call(outsider,stale);act(captain,"yes "+left+" 4");
        check(stock(ORE)==835 && qty(outsider,ORE)==0 && held(view(outsider),ORE)==0,"removed member");
        pass("owner-only consent, excess refused, partial grant, duplicate replies, denial, own cancel, privacy and clan departure");
        var money=give(captain,57,100000);
        put(captain,captain,money,60000);
        check(captain.getAdena()==40000 && field(view(captain),"adena")==60000,"partial adena");
        put(captain,captain,money,40000);
        check(captain.getAdena()==0 && field(view(member),"adena")==100000,"full adena");
        int coins=oid(57);
        act(captain,"take "+coins+" 10000 "+id(member));
        act(captain,"take "+coins+" 2500 "+id(member));
        act(captain,"take "+coins+" 5000 "+id(captain));
        check(captain.getAdena()==5000 && member.getAdena()==12500 && field(view(member),"adena")==82500,"new and merged adena stacks");
        stored(57,82500);
        pass("100000 adena deposited in two steps, fresh and merged recipients, 82500 remain");
        var indexMap=view(captain);
        var products=list(indexMap,"craftIndex");
        check(!products.isEmpty() && Math.ceilDiv(products.size(),6)==field(indexMap,"craftPages"),"craft index length");
        for(int product:new int[]{SHOT,BOOTS,HEAL}){
            int i=0;
            while(i<products.size() && num(products.get(i))!=product)i++;
            check(i<products.size(),"missing product "+product);
            var result=open(captain,0,0,0,i/6);
            var selected=rows(result,"recipes").get(i%6);
            check(num(((List<?>)list(selected,"gain").getFirst()).getFirst())==product,"recipe search result "+product);
        }
        pass("recipe search jumps to actual shots, boots and potion rows among "+products.size()+" entries");
    }
    static Map<String,Object> recipe(Map<String,Object> row){return (Map<String,Object>)row.getOrDefault("craft",Map.of());}
    static void dismissCrafts(){
        for(var job:rows(view(captain),"jobs"))if(job.containsKey("craft"))act(captain,"no "+field(job,"id"));
    }
    static Map<String,Object> findRecipe(Player who,int recipe,int scrap){
        for(int page=0;page<200;page++){
            var m=open(who,0,0,0,page);
            for(var r:rows(m,"recipes")){
                if(field(r,"id")==recipe && field(r,"breakId")==scrap){
                    check("".equals(r.get("issue")),"unavailable "+r);
                    check(field(r,"smith")==id(smith),"expected smith "+r);
                    return m;
                }
            }
            if(field(m,"craftPages")<=page+1)break;
        }
        throw new AssertionError("missing recipe "+recipe+" for "+scrap);
    }
    static int order(Player who,int recipe,int n,int scrap,int mp){
        dismissCrafts();
        var m=findRecipe(who,recipe,scrap);
        String cmd=command(m,"order "+recipe+" "+n+" "+scrap+" "+id(smith));
        var answer=call(who,cmd);
        for(var job:rows(answer,"jobs")){
            var craft=recipe(job);
            if(!craft.isEmpty() && field(craft,"id")==recipe && field(craft,"breakId")==scrap){
                check(field(job,"n")==n && field(craft,"mp")==mp && field(craft,"smith")==id(smith),"workshop totals "+job);
                System.out.println("PROBE workshop "+job);
                return field(job,"id");
            }
        }
        throw new AssertionError("failed order "+cmd+" "+answer.get("note")+" "+answer.get("jobs"));
    }
    static void ddl(String statement) throws Exception{
        try(var db=DatabaseFactory.getConnection();var st=db.createStatement()){st.executeUpdate(statement);}
    }
    static void crafting() throws Exception {
        var ring=add(RING,1);int obj=ring.getObjectId();
        check(num(object(view(captain),obj).get(5))==1,"eligible Aquastone Ring");
        act(member,"mark "+obj);
        check(num(object(view(captain),obj).get(5))==1,"member cannot mark");
        act(captain,"order -21 1 "+obj+" "+id(smith));
        check(rows(view(captain),"jobs").stream().noneMatch(j->j.containsKey("craft")&&field(recipe(j),"breakId")==obj),"unmarked ring cannot be ordered");
        act(captain,"mark "+obj);
        check(num(object(view(captain),obj).get(5))==2,"mark Aquastone Ring");
        int job=order(member,-21,1,obj,700);
        view(captain);sample(captain,"break");
        act(captain,"yes "+job+" 1");
        act(member,"break "+job+" 1");
        check(pending(job) && stock(ORE)==835 && stock(SHOT)==0 && stock(RING)==1,"must use owner confirmation for disassembly");
        smith.setCurrentMp(5);
        act(captain,"break "+job+" 1");
        check(pending(job) && stock(ORE)==835 && stock(RING)==1,"no mana");
        smith.fullRestore();
        var before=smith.getCurrentMp();
        String confirmed=command(view(captain),"break "+job+" 1");
        call(captain,confirmed);
        check(!pending(job) && before-smith.getCurrentMp()==700,"charged MP once "+before+" -> "+smith.getCurrentMp());
        call(captain,confirmed);
        stored(ORE,685);stored(SHOT,4760);stored(CRYSTAL,31);stored(RING,0);
        check(object(view(captain),obj)==null,"consumed ring still present");
        pass("member craft, unmarked/unauthorized/ordinary yes/low MP denied, explicit break, 1 ring and 150 ore -> 4760 shots + 31 crystals, 700 MP");
        job=order(captain,21,2,0,140);
        act(captain,"yes "+job+" 1");
        check(pending(job) && stock(SHOT)==4760,"no partial crafts");
        before=smith.getCurrentMp();
        act(captain,"yes "+job+" 2");
        check(!pending(job) && before-smith.getCurrentMp()==140,"two batches charged");
        stored(ORE,655);stored(SHOT,5712);stored(CRYSTAL,29);
        pass("two additional batches merged into the original Soulshot C stack");
        add(2956,10);add(1894,16);add(1885,2);add(2131,6);
        job=order(member,300,1,0,156);
        before=smith.getCurrentMp();
        ddl("CREATE TRIGGER probe_rollback BEFORE INSERT ON items FOR EACH ROW IF NEW.loc='SHAREDWH' AND NEW.item_id=64 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='PROBE EXPECTED TEST FAILURE: boots'; END IF");
        try{
            System.out.println("PROBE begin intentional item-output failure, expect one SQL exception");
            act(captain,"yes "+job+" 1");
        }finally{ddl("DROP TRIGGER probe_rollback");}
        check(Math.abs(before-smith.getCurrentMp())<20,"rollback restores MP");
        stored(BOOTS,0);stored(2956,10);stored(1894,16);stored(1885,2);stored(2131,6);stored(CRYSTAL,29);
        pass("intentional SQL failure rolled back all five ingredients, no output, MP restored");
        if(!pending(job))job=order(member,300,1,0,156);
        act(captain,"yes "+job+" 1");
        stored(BOOTS,1);stored(2956,0);stored(1894,0);stored(1885,0);stored(2131,0);stored(CRYSTAL,13);
        save("boots",oid(BOOTS));
        pass("controlled retry created exactly one pair of Composite Boots");
        smith.fullRestore();
        add(6908,30);add(6911,30);
        job=order(captain,688,10,0,1500);
        int ingredient=oid(6908);
        act(captain,"take "+ingredient+" 3 "+id(captain));
        act(captain,"yes "+job+" 10");
        check(pending(job) && stock(6908)==27 && stock(6911)==30 && stock(HEAL)==0 && qty(captain,6908)==3,"ingredient not available, no partial craft");
        put(captain,captain,captain.getInventory().getItemByItemId(6908),3);
        before=smith.getCurrentMp();
        act(captain,"yes "+job+" 10");
        check(!pending(job) && before-smith.getCurrentMp()==1500,"potion MP");
        stored(HEAL,10);stored(6908,0);stored(6911,0);
        pass("stale ingredients denied until replenished, 30 oil + 30 scales -> 10 Greater Healing Potions, 1500 MP");
    }
    private static final int IRON=1869, COAL=1870, OLD_RING=880, SHARP_RING=881, LIFE_STONE=8743;
    private static void autoMode(int mode){
        var reply=act(captain,"auto "+mode);
        check(field(reply,"auto")==mode,"owner mode "+mode+" "+reply.get("note"));
    }

    // Give the real trip planner a craft target without starting an AI loop in the test world.
    private static void plan(AiBot bot,AiBrain.Wish wish) throws Exception {
        var trip=AiGoals.class.getDeclaredField("_trip");
        var desired=AiTrip.class.getDeclaredField("_wish");
        trip.setAccessible(true);
        desired.setAccessible(true);
        desired.set(trip.get(bot.getGoals()),wish);
    }

    private static void automaticPack() throws Exception {
        var bot=AiBotManager.getInstance().getBot(archer.getName());
        check(bot.getGoals()!=null && bot.getPlayer()==archer,"bound companion with inventory and goals");
        check(field(view(captain),"auto")==2,"default includes surplus gear");
        check(!act(member,"auto 0").containsKey("auto") && field(view(captain),"auto")==2,"member cannot view or edit the owner policy");
        var stale=command(view(captain),"auto 0");
        act(captain,"auto 3");
        call(captain,stale);
        check(field(view(captain),"auto")==2,"invalid and stale modes ignored");

        var spare=give(archer,OLD_RING,1);
        save("spare",spare.getObjectId());
        var sharp=give(archer,SHARP_RING,1);
        sharp.setEnchantLevel(8);sharp.updateDatabase(true);
        save("sharp",sharp.getObjectId());
        var worn=archer.getInventory().getPaperdollItem(Inventory.PAPERDOLL_LFINGER);
        var iron=give(archer,IRON,17);give(archer,COAL,6);give(archer,SHOT,40);
        give(archer,1061,5);give(archer,57,150);give(archer,LIFE_STONE,1);
        var wish=bot.getGoals().getWish();
        plan(bot,new AiBrain.Wish(Map.of(),List.of(),0,0,Set.of(COAL),Map.of(),Map.of(),Map.of(IRON,5)));
        check(!archer.isInsideZone(ZoneId.PEACE),"start outside town");
        AiStoreAuto.pack(captain,bot,archer);
        check(qty(archer,IRON)==17 && stock(IRON)==0 && stock(OLD_RING)==0,"no collection in the field");

        archer.setInsideZone(ZoneId.PEACE,true);
        autoMode(0);
        AiStoreAuto.pack(captain,bot,archer);
        check(qty(archer,IRON)==17 && qty(archer,OLD_RING)==1,"disabled policy");
        autoMode(1);
        AiStoreAuto.pack(member,bot,archer);
        check(qty(archer,IRON)==17,"another captain cannot collect a companion's bag");
        archer.startTrade(member);
        try{
            check(archer.isProcessingTransaction() && member.isProcessingTransaction(),"trade active");
            AiStoreAuto.pack(captain,bot,archer);
            check(qty(archer,IRON)==17 && stock(IRON)==0,"no deposit during trade");
        }finally{archer.cancelActiveTrade();}
        var beforeFailure=list(view(captain),"log");
        ddl("CREATE TRIGGER probe_auto BEFORE INSERT ON items FOR EACH ROW IF NEW.loc='SHAREDWH' AND NEW.item_id="+IRON+" THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='PROBE EXPECTED TEST FAILURE: automatic deposit'; END IF");
        try{
            System.out.println("PROBE begin intentional automatic deposit failure, expect one SQL exception");
            var blocked=AiStoreAuto.pack(captain,bot,archer);
            check(blocked.contains(iron.getObjectId()),"failed deposit cannot be sold in this visit");
        }finally{ddl("DROP TRIGGER probe_auto");}
        check(list(view(captain),"log").equals(beforeFailure),"no success entry on rollback");
        stored(IRON,0);
        check(qty(archer,IRON)==17 && sql("SELECT count FROM items WHERE loc='INVENTORY' AND object_id="+iron.getObjectId())==17,"failure keeps the full original stack");

        AiStoreAuto.pack(captain,bot,archer);
        stored(IRON,12);stored(COAL,0);stored(OLD_RING,0);
        check(qty(archer,IRON)==5 && qty(archer,COAL)==6 && qty(archer,OLD_RING)==1,"craft reserves and gear kept in resources mode");
        var log=list(view(captain),"log");
        var line=log.getFirst().toString();
        check(line.contains(archer.getName()) && line.contains("авто"),"journal identifies automatic contribution and companion");
        AiStoreAuto.pack(captain,bot,archer);
        check(list(view(captain),"log").equals(log),"no duplicate contributions on repeated check");
        autoMode(2);
        AiStoreAuto.pack(captain,bot,archer);
        stored(OLD_RING,1);stored(IRON,12);
        check(object(view(captain),saved("spare"))!=null && qty(archer,OLD_RING)==0,"surplus gear keeps object ID");
        check(worn.isEquipped() && sharp.getEnchantLevel()==8 && qty(archer,SHARP_RING)==1,"equipped and enchanted items stay with bot");
        check(qty(archer,SHOT)==40 && qty(archer,1061)==5 && qty(archer,LIFE_STONE)==1 && archer.getAdena()==150,"supplies, life stone and money stay with bot");

        act(captain,"take "+oid(IRON)+" 3 "+id(archer));
        act(captain,"take "+saved("spare")+" 1 "+id(archer));
        AiStoreAuto.pack(captain,bot,archer);
        stored(IRON,9);stored(OLD_RING,0);
        check(qty(archer,IRON)==8 && qty(archer,OLD_RING)==1,"owner-issued resources and gear stay in addition to the craft reserve");
        archer.setInsideZone(ZoneId.PEACE,false);
        plan(bot,wish);
        autoMode(1);
        pass("town only, authorized policy changes, active trade blocked, failed deposit reserved for retry, craft reserves, optional gear and no immediate returns");
    }

    private static void automaticClan() throws Exception {
        var clan=captain.getClan();
        var bot=registerBot(outsider);
        int material=1871;
        give(outsider,material,9);
        outsider.setInsideZone(ZoneId.PEACE,true);
        AiStoreAuto.clan(bot,outsider);
        check(qty(outsider,material)==9,"unrelated bot is outside the store");
        clan.addClanMember(outsider);
        outsider.setPledgeType(Clan.SUBUNIT_ACADEMY);
        AiStoreAuto.clan(bot,outsider);
        check(qty(outsider,material)==9,"academy member exempt");
        outsider.setPledgeType(0);
        AiCompanionState.take(outsider.getName(),member.getName(),any -> true);
        check(AiCompanion.serving(bot),"guest serves another captain");
        AiStoreAuto.clan(bot,outsider);
        check(qty(outsider,material)==9,"other captain's companion protected");
        AiCompanionState.release(outsider.getName());
        AiClanLife.slowTick(bot,outsider);
        stored(material,9);
        check(qty(outsider,material)==0,"clan maintenance contributed to human leader");
        give(outsider,material,2);
        AiClanLife.slowTick(bot,outsider);
        check(qty(outsider,material)==2,"clan maintenance respects the interval between checks");
        clan.setNewLeader(clan.getClanMember(id(member)));
        AiStoreAuto.clan(bot,outsider);
        stored(material,9);
        check(held(call(member,"0 0 0 0 0 0 view"),material)==2,"future contributions follow current leader only");
        clan.setNewLeader(clan.getClanMember(id(captain)));
        pass("clan affiliation, academy exemption, outside captain protection, human leadership and redirected deposits");
    }

    private static void townTick() throws Exception {
        autoMode(2);
        var ammo=new HashMap<Integer,Integer>();
        int have=qty(archer,SHOT);
        AiCrewSmith.reserve(ammo,smith,archer,SHOT,have);
        check(ammo.isEmpty(),"nothing reserved for a full quiver");
        AiCrewSmith.reserve(ammo,smith,archer,SHOT,have+600);
        check(ammo.equals(Map.of(CRYSTAL,2,ORE,30)),"reserve two batches of 476 C shots "+ammo);
        pass("smith reserves exactly the ingredients needed for the next ammunition refill");
        // The old trip is over. Only the three issued to the archer are reserved now.
        archer.setInsideZone(ZoneId.PEACE,true);
        give(archer,IRON,2);
        AiStoreAuto.pack(captain,AiBotManager.getInstance().getBot(archer.getName()),archer);
        stored(IRON,16);stored(OLD_RING,0);
        check(qty(archer,IRON)==3 && archer.getInventory().getItemByObjectId(saved("spare"))!=null,"issued quantity and ring survive restart, new loot returns");
        archer.setInsideZone(ZoneId.PEACE,false);
        int material=1873, oldRing=879;
        var spare=give(smith,oldRing,1);
        give(smith,material,4);
        smith.setInsideZone(ZoneId.PEACE,true);
        give(smith,IRON,4);
        var box=AiStoreBox.of(id(captain));
        // Temporary occupancy only: no database writes, world registrations or game IDs for filler slots.
        var filler=new ArrayList<Item>();
        for(int i=box.getSize();i<AiStoreBox.CAPACITY;i++)filler.add(new Item(-i-1,RING));
        long now=System.currentTimeMillis();
        try{
            box.getItems().addAll(filler);
            check(!box.validateCapacity(1),"all shared slots occupied");
            AiCrewGear.tick(captain,now);
            check(qty(smith,material)==4 && smith.getInventory().getItemByObjectId(spare.getObjectId())==spare,"no sale or crystallization when the store is full");
        }finally{box.getItems().removeAll(filler);}
        stored(material,0);stored(oldRing,0);stored(IRON,20);
        check(qty(smith,IRON)==0,"merging into an existing stack still works at full capacity");
        pass("full store refused new slots without selling the items, but accepted a merge");
        AiCrewGear.tick(captain,now+31_000L);
        stored(material,4);stored(oldRing,1);
        check(qty(smith,material)==0 && object(view(captain),spare.getObjectId())!=null,"town tick precedes selling and crystallizing");
        pass("crew maintenance collected a material and an intact surplus ring before the local smith could break it");
    }

    private static Map<String,Object> smithPlan(Map<String,Object> desk){
        check(desk.get("plan") instanceof Map<?,?>,"the owner can inspect the smith's plan "+desk.keySet());
        return (Map<String,Object>)desk.get("plan");
    }
    private static Map<String,Object> bow(Map<String,Object> desk){
        var goals=rows(smithPlan(desk),"rows");
        check(!goals.isEmpty() && field(goals.getFirst(),"tier")==1 && archer.getName().equals(goals.getFirst().get("who")),"archer first "+goals);
        var row=goals.getFirst();
        check("BOW".equals(AiData.getGear(field(row,"item")).kind()),"bow target "+row);
        return row;
    }
    private static AiStoreWorkshop.Bill billFor(int product){
        var data=RecipeData.getInstance();
        for(int scroll:data.getAllItemIds()){
            var recipe=data.getRecipeByItemId(scroll);
            if(recipe!=null && recipe.getItemId()==product && recipe.getSuccessRate()==100 && recipe.getLevel()<=smith.getDwarvenCraft()){
                var bill=AiStoreWorkshop.bill(recipe);
                if(bill!=null)return bill;
            }
        }
        throw new AssertionError("no guaranteed recipe for "+product);
    }
    // Exercise the normal stock transaction without opening the desk: the next proposal must be the smith's.
    private static void supply(int type,int target){
        var box=AiStoreBox.of(id(captain));
        int n=target-box.getInventoryItemCount(type,-1);
        if(n>0)check(box.put(captain,give(captain,type,n).getObjectId(),n),"stock ingredient "+type+" x"+n);
    }
    private static int proposal(Map<String,Object> desk,int step){
        var row=bow(desk);
        int key=field(row,"job");
        check(key>0 && field(row,"step")==step,"linked smith proposal for "+step+" "+row);
        var matches=rows(desk,"jobs").stream().filter(j->field(j,"id")==key && j.containsKey("craft")).toList();
        check(matches.size()==1 && smith.getName().equals(matches.getFirst().get("who")),"one matching job from the smith "+matches);
        var craft=recipe(matches.getFirst());
        check(field(craft,"smith")==id(smith) && field(craft,"breakId")==0 && field(craft,"id")>0
            && row(craft,"gain",0,step)!=null && "".equals(craft.get("issue")),"wrong bill "+craft);
        return key;
    }
    private static void smithPlanning() throws Exception {
        dismissCrafts();
        captain.getStat().setLevel((byte)46);
        archer.getStat().setLevel((byte)46);
        smith.fullRestore();
        var desk=view(captain);
        sample(captain,"plan-short");
        var plan=smithPlan(desk);
        check(smith.getName().equals(plan.get("by")) && !view(member).containsKey("plan"),"captain-only smith proposals");
        var goals=rows(plan,"rows");
        var tiers=goals.stream().map(g->field(g,"tier")).toList();
        check(tiers.equals(tiers.stream().sorted().toList()) && tiers.stream().distinct().filter(t->t<=5).toList().equals(List.of(1,2,3,4,5)),"weapon, DD set, support set, support weapon and jewelry "+tiers);
        check(goals.stream().anyMatch(g->field(g,"tier")==2 && archer.getName().equals(g.get("who")))
            && goals.stream().anyMatch(g->field(g,"tier")==3 && captain.getName().equals(g.get("who")))
            && goals.stream().anyMatch(g->field(g,"tier")==4 && captain.getName().equals(g.get("who"))),"Hawkeye and Paladin "+goals);
        var target=bow(desk);
        int product=field(target,"item"),braid=1889;
        var bill=billFor(product);
        check(AiData.getGear(product).grade()==2 && bill.cost().containsKey(braid) && !Boolean.TRUE.equals(target.get("ready")),"C-grade bow and missing materials "+target);
        for(var e:bill.cost().entrySet()){
            var line=row(target,"cost",0,e.getKey());
            check(line!=null && num(line.get(1))==e.getValue(),"exact recipe amounts "+e+" "+target);
        }
        pass("captain sees the smith's equipment priorities and exact bill for "+AiData.getGear(product).name());

        int chest=goals.stream().filter(g->field(g,"tier")==2 && archer.getName().equals(g.get("who")))
            .mapToInt(g->field(g,"item")).filter(i->"chest".equals(AiData.getGear(i).slot())).findFirst().orElseThrow();
        var lower=billFor(chest);
        int shaft=bill.cost().keySet().iterator().next(),fragment=lower.cost().keySet().iterator().next();
        var privateRanks=AiStoreHunt.items(member); // A former leader may have a personal plan.
        autoMode(0);
        check(AiStoreHunt.items(captain).isEmpty(),"manual gathering clears automatic priorities");
        autoMode(2);
        var ranks=AiStoreHunt.items(captain);
        check(ranks.containsKey(shaft) && ranks.containsKey(fragment) && ranks.get(shaft)<ranks.get(fragment)
            && !privateRanks.containsKey(shaft) && AiStoreHunt.items(member).equals(privateRanks),"party-only hunt priorities "+shaft+" before "+fragment+" "+ranks);
        // With one free slot, offer both unique parts in reverse order. Only the bow shaft may enter.
        give(smith,fragment,1);give(smith,shaft,1);
        var box=AiStoreBox.of(id(captain));
        var filler=new ArrayList<Item>();
        for(int i=box.getSize();i<AiStoreBox.CAPACITY-1;i++)filler.add(new Item(-i-1,RING));
        try{
            box.getItems().addAll(filler);
            AiStoreAuto.pack(captain,AiBotManager.getInstance().getBot(smith.getName()),smith);
        }finally{box.getItems().removeAll(filler);}
        stored(shaft,1);stored(fragment,0);
        check(qty(smith,fragment)==1 && qty(smith,shaft)==0,"last available slot belongs to the bow");
        pass("party gathering ranks the bow over the DD set and fills the last slot with the bow shaft");

        // Make every direct part available except a single braid. Raw ingredients allow exactly one batch.
        bill.cost().forEach((id,n)->supply(id,id==braid?n-1:n));
        // The DD chest is also physically craftable, but its shared crystals must stay with the bow.
        lower.cost().forEach((id,n)->{if(!bill.cost().containsKey(id))supply(id,n);});
        check(lower.cost().containsKey(CRYSTAL) && lower.cost().entrySet().stream().allMatch(e->box.getInventoryItemCount(e.getKey(),-1)>=e.getValue()),"competing project is physically affordable");
        var sub=billFor(braid);
        sub.cost().forEach(StoreChecks::supply);
        long now=System.currentTimeMillis()+31_000L;
        var before=smith.getCurrentMp();
        var client=(CombatArena)captain.getClient();
        client.whispers.clear();
        AiStore.tick(captain,now);
        check(!client.whispers.isEmpty() && client.whispers.getFirst().startsWith(smith.getName()+"\0"),"captain received the smith's private proposal");
        var notice=client.whispers.getFirst();
        AiStore.tick(captain,now+=121_000L);
        check(Collections.frequency(client.whispers,notice)==1,"do not repeat the same message, even after two minutes");
        pass("smith whispered once to the captain while the desk was closed");
        check(!AiStoreHunt.items(captain).containsKey(shaft),"no hunt priority for a fully supplied unique bow part");
        var ledger=new AiStoreLedger(id(captain));
        check(ledger.jobs.values().stream().anyMatch(j->j.who()==id(smith) && j.recipe()>0 && j.smith()==id(smith)
            && RecipeData.getInstance().getRecipeList(j.recipe()).getItemId()==braid),"background proposal recorded before any desk view");
        desk=view(captain);sample(captain,"plan-step");
        int first=proposal(desk,braid);
        check(rows(desk,"jobs").stream().noneMatch(j->row(recipe(j),"gain",0,chest)!=null),"do not spend the bow reserve on the DD set");
        for(var e:sub.cost().entrySet())stored(e.getKey(),e.getValue());
        stored(braid,bill.cost().get(braid)-1);stored(product,0);
        check(smith.getCurrentMp()==before,"proposal is free");
        act(captain,"yes "+first+" 1");
        stored(braid,bill.cost().get(braid));stored(product,0);
        check(!pending(first),"intermediate step closes independently");
        pass("smith proposed a missing ingredient in the background, approval produced only that ingredient");

        AiStore.tick(captain,now+=31_000L);
        desk=view(captain);sample(captain,"plan-ready");
        int main=proposal(desk,product);
        check(client.whispers.stream().anyMatch(msg->msg.startsWith(smith.getName()+"\0") && !msg.equals(notice) && msg.contains(AiData.getGear(product).name())),"notify a new proposal after cooldown");
        check(Boolean.TRUE.equals(bow(desk).get("ready")),"goal marked ready "+bow(desk));
        var assigned=new HashMap<Integer,Integer>();
        for(var goal:rows(smithPlan(desk),"rows"))for(var cost:list(goal,"cost")){
            var triple=(List<?>)cost;
            assigned.merge(num(triple.get(0)),num(triple.get(2)),Integer::sum);
        }
        for(var e:bill.cost().entrySet()){
            stored(e.getKey(),e.getValue());
            check(e.getValue().equals(assigned.get(e.getKey())) && num(row(bow(desk),"cost",0,e.getKey()).get(2))==e.getValue(),"no double assignment to lower tiers "+e);
        }
        act(member,"yes "+main+" 1");
        check(pending(main) && stock(product)==0,"member cannot approve the captain's bow");
        var accepted=command(view(captain),"yes "+main+" 1");
        call(captain,accepted);call(captain,accepted);
        stored(product,1);
        for(int type:bill.cost().keySet())stored(type,0);
        AiStore.tick(captain,now+=31_000L);
        desk=view(captain);sample(captain,"plan-crafted");
        check(Boolean.TRUE.equals(bow(desk).get("owned")),"ready equipment identified before issuance");
        check(!pending(desk,main) && rows(desk,"jobs").stream().noneMatch(j->row(recipe(j),"gain",0,product)!=null),"no duplicate craft after approval");
        int made=oid(product),delivery=field(bow(desk),"job");
        check(delivery>0 && qty(archer,product)==0 && rows(desk,"jobs").stream().anyMatch(j->field(j,"id")==delivery
            && archer.getName().equals(j.get("who")) && num(list(j,"item").getFirst())==made),"separate delivery request for the intended archer and exact crafted item");
        act(captain,"yes "+delivery+" 1");
        check(archer.getInventory().getItemByObjectId(made)!=null && qty(archer,product)==1 && stock(product)==0
            && rows(smithPlan(view(captain)),"rows").stream().noneMatch(g->field(g,"tier")==1),"bow in the archer's bag satisfies her need");
        pass("one consent crafted one bow, lower tiers could not claim the same ingredients, delivery closed the need");

        archer.getStat().setLevel((byte)52);
        int upgrade=field(bow(view(captain)),"item");
        check(AiData.getGear(upgrade).grade()==3,"new level unlocks a B-grade bow");
        var next=billFor(upgrade);
        next.cost().forEach(StoreChecks::supply);
        AiStore.tick(captain,now+=31_000L);
        int rejected=proposal(view(captain),upgrade);
        act(captain,"no "+rejected);
        AiStore.tick(captain,now+31_000L);
        desk=view(captain);sample(captain,"plan-refused");
        check(!pending(desk,rejected) && rows(desk,"jobs").stream().noneMatch(j->row(recipe(j),"gain",0,upgrade)!=null),"rejection cools down the same suggestion");
        stored(upgrade,0);
        for(var e:next.cost().entrySet())stored(e.getKey(),e.getValue());
        pass("level change replanned the weapon and rejecting it preserved stock without another immediate proposal");

        archer.getStat().setLevel((byte)61);
        int high=field(bow(view(captain)),"item");
        check(AiData.getGear(high).grade()==4,"A-grade target after another level change");
        var last=billFor(high);
        last.cost().forEach(StoreChecks::supply);
        smith.fullRestore();
        AiStore.tick(captain,now+62_000L);
        desk=view(captain);
        int stale=proposal(desk,high);
        String click=command(desk,"yes "+stale+" 1");
        // The archer loots the same bow after the owner opens the request, but before approval.
        give(archer,high,1);
        before=smith.getCurrentMp();
        desk=call(captain,click);
        check(!pending(desk,stale) && held(desk,high)==0 && smith.getCurrentMp()==before,"ignore outdated approval after an independent upgrade");
        for(var entry:last.cost().entrySet())stored(entry.getKey(),Math.max(entry.getValue(),next.cost().getOrDefault(entry.getKey(),0)));
        pass("a bow acquired while the quote was open cancelled the stale proposal without spending materials or MP");

        // Keep gathering useful even when the only smith is away. Neither bow remains in the party.
        for(int bow:new int[]{product,high}){
            var item=archer.getInventory().getItemByItemId(bow);
            check(archer.transferItem(ItemProcessType.TRANSFER,item.getObjectId(),1,member.getInventory(),member)!=null,"transfer test bow "+bow);
        }
        archer.getStat().setLevel((byte)46);
        AiCompanionState.release(smith.getName());
        check(AiCrew.crew(captain).size()==1 && !AiCompanion.serving(smith.getName()),"smith left the party");
        AiStore.tick(captain,now+93_000L);
        desk=view(captain);sample(captain,"plan-away");
        var without=bow(desk);
        check(field(without,"item")==product && !list(without,"cost").isEmpty() && field(without,"job")==0
            && AiStoreHunt.items(captain).containsKey(shaft),"continue collecting the missing bow part without a smith "+without);
        bill.cost().forEach(StoreChecks::supply);
        AiStore.tick(captain,now+124_000L);
        desk=view(captain);sample(captain,"plan-away-ready");
        check(field(bow(desk),"job")==0 && rows(desk,"jobs").stream().noneMatch(j->j.containsKey("craft")) && held(desk,product)==0,
            "full materials alone cannot craft without a smith");
        pass("smith departure kept the gathering plan but prevented a workshop proposal even with a full bill");

        // The preferred Eminence Bow is one shaft short. Its affordable C-grade alternative is still an upgrade.
        act(captain,"take "+oid(shaft)+" 1 "+id(captain));
        billFor(BOW).cost().forEach(StoreChecks::supply);
        AiCompanionState.take(smith.getName(),captain.getName(),any->true);
        check(AiCompanion.serving(smith.getName()),"smith has returned");
        AiStore.tick(captain,now+155_000L);
        desk=view(captain);sample(captain,"plan-alternative");
        check(field(bow(desk),"item")==BOW && proposal(desk,BOW)>0,"ready same-grade alternative");
        check(stock(BOW)==0 && stock(product)==0,"alternative awaits approval");
        pass("smith selected the feasible Akat Long Bow instead of waiting for an unavailable Eminence Bow");
    }

    private static Player recruit(String name,int job) throws Exception {
        var p=player(name,job,false);
        p.getStat().setLevel((byte)46);
        companion(p);
        return p;
    }
    private static List<Map<String,Object>> targets(Map<String,Object> desk,Player who,int tier){
        return rows(smithPlan(desk),"rows").stream().filter(r->field(r,"tier")==tier && who.getName().equals(r.get("who"))).toList();
    }
    private static int weaponFor(Map<String,Object> desk,Player who,String... kinds){
        var goals=targets(desk,who,1);
        check(goals.size()==1,"one weapon for "+who.getName()+" "+goals);
        int item=field(goals.getFirst(),"item");
        var gear=AiData.getGear(item);
        check(gear.grade()==2 && List.of(kinds).contains(gear.kind()),"class weapon for "+who.getName()+" "+gear);
        return item;
    }
    private static void mixedParty() throws Exception {
        var desk=view(captain);
        int order=proposal(desk,BOW);
        String approval=command(desk,"yes "+order+" 1");
        var before=smith.getCurrentMp();
        var box=AiStoreBox.of(id(captain));
        var bowCost=new HashMap<Integer,Integer>();
        for(int id:billFor(BOW).cost().keySet())bowCost.put(id,box.getInventoryItemCount(id,-1));
        AiCompanionState.release(archer.getName());
        var mage=recruit("VaultMage",12);
        give(mage,886,1); // One Ring of Seal. The second finger is still empty for C-grade purposes.
        desk=call(captain,approval);
        sample(captain,"plan-mage");
        check(!pending(desk,order) && box.getInventoryItemCount(BOW,-1)==0 && smith.getCurrentMp()==before,"stale bow after a party change");
        bowCost.forEach((id,n)->check(box.getInventoryItemCount(id,-1)==n,"no spend on a former member "+id));
        check(rows(smithPlan(desk),"rows").stream().noneMatch(g->archer.getName().equals(g.get("who"))),"former archer still in plan");
        int staff=weaponFor(desk,mage,"MAGIC");
        var jewels=targets(desk,mage,5).stream().map(g->AiData.getGear(field(g,"item")).slot()).sorted().toList();
        check(jewels.equals(List.of("ear","ear","finger","neck")),"one ring in the bag leaves four jewelry slots "+jewels);
        check(!targets(desk,smith,5).isEmpty() && !targets(desk,captain,5).isEmpty(),"jewelry covers support classes and the captain");
        give(mage,855,1);give(mage,855,1);give(mage,886,1);give(mage,119,1);
        check(targets(view(captain),mage,5).isEmpty(),"two earrings and two rings count as four physical pieces");
        pass("changing from Hawkeye to Sorcerer retired the bow offer without spending, jewelry tracks both paired slots");

        billFor(staff).cost().forEach(StoreChecks::supply);
        smith.fullRestore();
        desk=view(captain);
        int mageOrder=field(targets(desk,mage,1).getFirst(),"job");
        check(mageOrder>0 && pending(desk,mageOrder),"mage can request her own weapon "+targets(desk,mage,1));
        AiCompanionState.release(mage.getName());
        var dagger=recruit("VaultRogue",8);
        var destroyer=recruit("VaultOrc",46);
        var gladiator=recruit("VaultDual",2);
        supply(2582,1); // Katana*Katana is exchanged at a blacksmith, not a normal crafting recipe.
        desk=view(captain);sample(captain,"plan-melee");
        check(!pending(desk,mageOrder) && targets(desk,mage,1).isEmpty(),"no mage order after replacing the caster");
        weaponFor(desk,dagger,"DAGGER");
        weaponFor(desk,destroyer,"SWORD2H","BLUNT2H");
        check(weaponFor(desk,gladiator,"DUAL")==2582 && Boolean.TRUE.equals(targets(desk,gladiator,1).getFirst().get("owned")),"issue the existing pair of duals");
        pass("melee party planned a dagger, a two-handed weapon and a real pair of duals");

        AiCompanionState.take(archer.getName(),captain.getName(),any->true);
        AiCompanionState.take(mage.getName(),captain.getName(),any->true);
        var bishop=recruit("VaultBishop",16);
        var tyrant=recruit("VaultFist",48);
        check(AiCrew.crew(captain).size()==8,"full mixed party");
        desk=view(captain);sample(captain,"plan-mixed");
        var goals=rows(smithPlan(desk),"rows");
        check(!goals.isEmpty() && !targets(desk,bishop,3).isEmpty() && !targets(desk,bishop,4).isEmpty(),"full-party support rows");
        weaponFor(desk,archer,"BOW");weaponFor(desk,mage,"MAGIC");weaponFor(desk,tyrant,"FIST");
        weaponFor(desk,dagger,"DAGGER");weaponFor(desk,destroyer,"SWORD2H","BLUNT2H");weaponFor(desk,gladiator,"DUAL");
        check(goals.stream().filter(g->field(g,"tier")==1).count()==6,"six individual DD targets");
        check(goals.stream().map(g->g.get("key")).distinct().count()==goals.size(),"independent keys for paired and repeated items");
        int index=goals.size()-1;
        var last=goals.get(index);
        if(Boolean.TRUE.equals(last.get("deferred"))){
            var detail=call(captain,id(captain)+" 0 0 0 0 0 view "+index);
            sample(captain,"plan-detail");
            var target=rows(smithPlan(detail),"rows").get(index);
            check(last.get("key").equals(target.get("key")) && !Boolean.TRUE.equals(target.get("deferred"))
                && target.containsKey("cost") && target.containsKey("state"),"request exact final target "+target);
        }
        pass("full party kept "+goals.size()+" goals with six different DD weapons in bounded LVCrew packets");
    }

    private static Map<String,Object> focus(Player who,String action,String name){
        var goals=rows(smithPlan(view(captain)),"rows");
        for(int i=0;i<goals.size();i++){
            var g=goals.get(i);
            if(field(g,"tier")!=6 || !who.getName().equals(g.get("who")))continue;
            var detail=call(captain,id(captain)+" 0 0 0 0 0 view "+i);
            var target=rows(smithPlan(detail),"rows").get(i);
            if(target.get("state").toString().startsWith(action) && field(target,"job")>0){
                sample(captain,name);
                return detail;
            }
        }
        throw new AssertionError("missing "+action+" for "+who.getName()+" "+targets(view(captain),who,6));
    }
    private static int improvement(Map<String,Object> desk,Player who,String action,Map<Integer,Integer> expected){
        var jobs=rows(desk,"jobs").stream().filter(j->recipe(j).getOrDefault("action","").toString().startsWith(action)).toList();
        check(jobs.size()==1,"one ready "+action+" offer for "+who.getName()+": "+desk.get("jobs")+" "+targets(desk,who,6));
        var job=jobs.getFirst();
        int key=field(job,"id");
        check(job.get("reason").toString().contains(who.getName()) && "".equals(job.getOrDefault("issue","")) && "".equals(recipe(job).get("issue"))
            && targets(desk,who,action.startsWith("Обмін")?1:6).stream().anyMatch(r->r.containsKey("job") && field(r,"job")==key),"recipient and linked improvement "+job);
        var price=new HashMap<Integer,Integer>();
        for(var c:list(recipe(job),"cost")){
            var line=(List<?>)c;
            price.put(num(line.get(0)),num(line.get(1)));
        }
        check(price.equals(expected),"upgrade quote for "+action+" "+price+" expected "+expected);
        return key;
    }
    private static void upgrades() throws Exception {
        // A different captain with a fresh ledger to isolate materials from the full-party recipe test.
        captain=player("VaultForge",5,false);
        captain.getStat().setLevel((byte)46);
        for(var p:List.of(smith,archer)){
            AiCompanionState.release(p.getName());
            AiCompanionState.take(p.getName(),captain.getName(),any->true);
        }
        for(var p:List.of(captain,archer,smith))p.setInsideZone(ZoneId.PEACE,true);
        var bag=archer.getInventory();
        var bow=give(archer,286,1);
        bow.setEnchantLevel(1);bag.equipItem(bow);bow.updateDatabase(true);
        var sa=AiCraft.chooseSa(AiSocial.profile(archer),286);
        check(sa!=null && bow.isEquipped(),"Eminence Bow with an eligible SA");
        var price=Map.of(57,sa.adena(),sa.gem(),sa.gems(),sa.crystal(),1);
        // The earlier equipment tiers can reserve some gems. No other full recipe is available.
        int gems=20_000;
        supply(sa.gem(),gems);supply(57,sa.adena());supply(sa.crystal(),1);
        var desk=focus(archer,"SA","plan-sa");
        int first=improvement(desk,archer,"SA",price);
        act(captain,"yes "+first+" 1");
        check(pending(first) && bow.isEquipped(),"ordinary approval cannot modify gear");
        var click=command(view(captain),"improve "+first+" 1");
        bag.unEquipItemInSlot(Inventory.PAPERDOLL_RHAND);
        desk=call(captain,click);
        check(!pending(desk,first) && qty(archer,sa.product())==0 && !bow.isEquipped(),"stale offer cannot change an unequipped weapon");
        stored(sa.crystal(),1);stored(sa.gem(),gems);stored(57,sa.adena());
        bag.equipItem(bow);bow.updateDatabase(true);
        int retry=improvement(focus(archer,"SA","plan-sa"),archer,"SA",price);
        ddl("CREATE TRIGGER probe_upgrade BEFORE INSERT ON items FOR EACH ROW IF NEW.owner_id="+id(archer)+" AND NEW.item_id="+sa.product()+" THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='PROBE EXPECTED TEST FAILURE: upgrade'; END IF");
        try{
            System.out.println("PROBE begin intentional SA insert failure, expect one SQL exception");
            act(captain,"improve "+retry+" 1");
        }finally{ddl("DROP TRIGGER probe_upgrade");}
        check(pending(retry) && bow.isEquipped() && qty(archer,sa.product())==0 && bow.getEnchantLevel()==1,"failed SA preserves approval and weapon");
        check(sql("SELECT COUNT(*) FROM items WHERE object_id="+bow.getObjectId()+" AND item_id=286 AND enchant_level=1 AND loc='PAPERDOLL'")==1,"old equipped item persisted");
        stored(sa.crystal(),1);stored(sa.gem(),gems);stored(57,sa.adena());
        pass("unequipping invalidated a stale SA, failed SA exchange rolled back the weapon, crystal, gemstones and adena");

        click=command(view(captain),"improve "+retry+" 1");
        call(captain,click);call(captain,click);
        var improved=bag.getPaperdollItem(Inventory.PAPERDOLL_RHAND);
        check(!pending(retry) && improved!=null && improved.getId()==sa.product() && improved.getEnchantLevel()==1
            && qty(archer,286)==0 && qty(archer,sa.product())==1 && !improved.isAugmented(),"one equipped +1 SA bow");
        stored(sa.crystal(),0);stored(sa.gem(),gems-sa.gems());stored(57,0);
        pass("one separate SA confirmation preserved +1, replaced the equipped bow and paid the exact fee once");

        supply(951,3);
        for(int target=2;target<=3;target++){
            desk=focus(archer,"Заточка","plan-enchant-"+target);
            int order=improvement(desk,archer,"Заточка",Map.of(951,1));
            click=command(desk,"improve "+order+" 1");
            call(captain,click);call(captain,click);
            check(!pending(order) && improved.isEquipped() && improved.getEnchantLevel()==target,"exactly one enchantment per approval");
            stored(951,4-target);
        }
        check(rows(view(captain),"jobs").stream().noneMatch(j->row(recipe(j),"cost",0,951)!=null),"no risky +4");
        pass("two safe enchantments took the same SA bow from +1 to +3 and left the extra scroll untouched");

        supply(2130,20);supply(8723,1);supply(8753,1);supply(8762,1);
        desk=focus(archer,"Аугментація","plan-augment");
        int order=improvement(desk,archer,"Аугментація",Map.of(2130,20,8753,1));
        click=command(desk,"improve "+order+" 1");
        call(captain,click);call(captain,click);
        check(!pending(order) && improved.isEquipped() && improved.isAugmented() && improved.getEnchantLevel()==3 && improved.getId()==sa.product(),"augment kept the equipped +3 SA weapon");
        check(sql("SELECT COUNT(*) FROM items i JOIN item_attributes a ON a.itemId=i.object_id WHERE i.object_id="+improved.getObjectId()
            +" AND i.owner_id="+id(archer)+" AND i.item_id="+sa.product()+" AND i.enchant_level=3 AND i.loc='PAPERDOLL' AND a.augAttributes="+improved.getAugmentation().getAugmentationId())==1,"equipped +3 SA and LS persisted together");
        stored(951,1);stored(2130,0);stored(8753,0);stored(8723,1);stored(8762,1);
        supply(2130,20);
        desk=view(captain);sample(captain,"plan-finished");
        check(rows(desk,"jobs").stream().noneMatch(j->row(recipe(j),"cost",0,8723)!=null),"do not replace an existing augmentation");
        pass("augmentation used a top level 46 stone, retained the level 76 and normal stones and never offered a reroll");
    }

    private static void duals() throws Exception {
        captain=player("VaultSwords",2,false);
        captain.getStat().setLevel((byte)46);
        AiCompanionState.release(smith.getName());
        AiCompanionState.take(smith.getName(),captain.getName(),any->true);
        captain.setInsideZone(ZoneId.PEACE,true);
        var box=AiStoreBox.of(id(captain));
        var sharp=give(captain,74,1);
        sharp.setEnchantLevel(1);sharp.updateDatabase(true);
        check(box.put(captain,sharp.getObjectId(),1),"stash enchanted katana");
        var one=give(captain,74,1);
        check(box.put(captain,one.getObjectId(),1),"first plain katana");
        supply(1458,954);supply(57,620100);
        var desk=view(captain);
        check(rows(desk,"jobs").stream().noneMatch(j->"Обмін на дуали".equals(recipe(j).get("action"))),"never use the enchanted katana");
        // One blade is missing. The first plain blade must not block a recipe for the second.
        billFor(74).cost().forEach(StoreChecks::supply);
        smith.fullRestore();
        desk=view(captain);
        var step=targets(desk,captain,1).getFirst();
        check(field(step,"item")==2582 && field(step,"step")==74 && field(step,"job")>0,"make the second Katana first "+step);
        sample(captain,"plan-blade");
        act(captain,"yes "+field(step,"job")+" 1");
        var two=box.getItems().stream().filter(i->i.getId()==74 && i!=one && i!=sharp).findFirst().orElseThrow();
        check(two.getEnchantLevel()==0 && box.getItemByObjectId(one.getObjectId())==one && box.getInventoryItemCount(2582,-1)==0,"second plain katana");
        pass("one blade crafted for the pair without consuming the first or authorizing the exchange");
        desk=view(captain);sample(captain,"plan-duals");
        check(weaponFor(desk,captain,"DUAL")==2582,"Katana*Katana chosen for the Gladiator");
        int job=improvement(desk,captain,"Обмін на дуали",Map.of(74,2,1458,954,57,620100));
        act(captain,"yes "+job+" 1");
        check(pending(job) && box.getInventoryItemCount(2582,-1)==0,"dual exchange needs its own consent");
        var stale=command(view(captain),"improve "+job+" 1");
        check(box.give(captain,List.of(captain),two.getObjectId(),1),"take one of the quoted Katanas");
        var replacement=give(captain,74,1);
        check(box.put(captain,replacement.getObjectId(),1),"replace one Katana with a different instance");
        desk=call(captain,stale);
        check(!pending(desk,job) && box.getInventoryItemCount(2582,-1)==0 && box.getInventoryItemCount(74,-1)==3,
            "old receipt cannot consume even an identical replacement");
        job=improvement(desk,captain,"Обмін на дуали",Map.of(74,2,1458,954,57,620100));
        String approved=command(desk,"improve "+job+" 1");
        call(captain,approved);call(captain,approved);
        stored(1458,0);stored(57,0);stored(2582,1);stored(74,1);
        check(box.getItemByObjectId(sharp.getObjectId())==sharp && box.getItemByObjectId(one.getObjectId())==null
            && box.getItemByObjectId(replacement.getObjectId())==null && qty(captain,2582)==0,"one exchange consumed only the two plain swords");
        pass("approved dual exchange used two distinct +0 Katanas, exact adena and crystals, preserved +1 and left the pair in storage");
    }

    private static void armorAndScrolls() throws Exception {
        var bag=captain.getInventory();
        for(int id:new int[]{356,886}){
            var piece=give(captain,id,1);
            bag.equipItem(piece);
            supply(952,1);
            var desk=focus(captain,"Заточка","plan-enchant-"+id);
            int job=improvement(desk,captain,"Заточка",Map.of(952,1));
            call(captain,command(desk,"improve "+job+" 1"));
            check(piece.isEquipped() && piece.getEnchantLevel()==1 && !pending(job),"enchant equipped captain item "+id);
            stored(952,0);
            bag.unEquipItemInSlot(piece.getLocationSlot());
        }
        pass("separate armor scroll approvals improved the captain's Full Plate Armor and Ring of Seal");

        var bot=AiBotManager.getInstance().getBot(smith.getName());
        var helm=give(captain,47,1);
        bag.equipItem(helm);
        var own=give(smith,47,1);
        smith.getInventory().equipItem(own);
        give(smith,956,1);give(smith,955,1);
        autoMode(2);
        check(AiStoreHunt.items(captain).containsKey(956) && !AiStoreHunt.items(captain).containsKey(955),"only a D armor scroll is needed");
        AiStoreAuto.pack(captain,bot,smith);
        check(qty(smith,956)==1 && stock(956)==0,"scroll used by own equipment stays with the smith");
        smith.getInventory().unEquipItemInSlot(own.getLocationSlot());
        autoMode(1);
        AiStoreAuto.pack(captain,bot,smith);
        check(qty(smith,956)==1 && stock(956)==0,"resources-only policy protects even surplus scrolls");
        autoMode(2);
        AiStoreAuto.pack(captain,bot,smith);
        check(qty(smith,955)==1 && qty(smith,956)==0 && stock(955)==0 && stock(956)==1,"only the planned surplus scroll was deposited");
        check(helm.getEnchantLevel()==0,"deposit is not approval");
        act(captain,"take "+oid(956)+" 1 "+id(smith));
        AiStoreAuto.pack(captain,bot,smith);
        check(qty(smith,956)==1 && stock(956)==0,"owner-issued scroll is not returned to stock");
        pass("automatic gathering deposited only a needed spare D scroll, respecting policy, the bot's own equipment and the captain's grants");
    }

    private static Map<String,Object> artisans(Map<String,Object> desk){
        check(desk.get("artisans") instanceof Map<?,?>,"missing artisan controls "+desk.keySet());
        return (Map<String,Object>)desk.get("artisans");
    }
    private static Map<Integer,AiBot> artisanParty(int mode,Set<Integer> jobs,String capture){
        AiArtisans.sync(captain);
        var panel=artisans(view(captain));
        if(capture!=null)sample(captain,capture);
        check(field(panel,"mode")==mode,"artisan mode "+panel);
        var active=new HashSet<String>();
        for(var row:rows(panel,"rows")){
            if(!Boolean.TRUE.equals(row.get("active")))continue;
            String name=(String)row.get("name");
            check(active.add(name) && !row.get("role").toString().isBlank(),"unique artisan "+row);
            var bot=AiBotManager.getInstance().getBot(name);
            check(bot!=null && bot.isSpawned(),"named artisan is in the world "+name);
            check(field(row,"calling")==bot.getCareer().targetClass(),"career icon matches active profession path "+name);
            var p=bot.getPlayer();
            check(p==World.getPlayer(id(p)) && p.isSpawned() && p.getLevel()==field(row,"level"),"live artisan "+row);
            check(!AiCompanion.serving(bot) && !AiCrew.crew(captain).contains(bot),"outside captain's combat roster "+name);
        }
        var group=new HashMap<Integer,AiBot>();
        var access=new AiStoreAccess(captain,id(captain));
        for(var bot:AiArtisans.members(captain)){
            int job=bot.getCareer().targetClass();
            var p=bot.getPlayer();
            check(active.remove(bot.getName()) && group.put(job,bot)==null && AiArtisans.owner(bot)==captain,"duplicate, hidden or unowned artisan "+bot.getName());
            check(p.getPlayerClass().getId()==AiCareer.baseOf(job),"starting class for "+job);
            if(job==17 || job==43 || job==34)check(p.getAppearance().isFemale(),"female support "+job);
            check(!access.targets(-1).contains(p) && !access.pack.containsKey(id(p)),"artisans excluded from whole pack grants");
            if(job==57)check(access.workers().contains(p) && access.belongs(id(p)),"auxiliary smith in owner's workshop");
        }
        check(active.isEmpty() && group.keySet().equals(jobs),"expected active careers "+jobs+" got "+group.keySet()+" panel "+panel);
        if(!group.isEmpty()){
            var party=group.values().iterator().next().getPlayer().getParty();
            check(party!=null && party.getMemberCount()==jobs.size(),"independent party size "+jobs.size());
            for(var bot:group.values())check(bot.getPlayer().getParty()==party && bot.getGroup().isManaged(),"managed party "+bot.getName());
        }
        return group;
    }
    private static final Set<Integer> ALL_TRADES=Set.of(55,57,17,43,34);
    private static void startArtisans() throws Exception {
        var crew=AiCrew.crew(captain);
        check(field(artisans(view(captain)),"mode")==1,"default artisan policy");
        check(!view(member).containsKey("artisans"),"clan member cannot see the captain's controls");
        act(member,"artisans 0");
        act(captain,"artisans 3");
        check(field(AiArtisans.describe(captain),"mode")==1,"member and invalid mode denied");
        act(captain,"artisans 2");
        var group=artisanParty(2,ALL_TRADES,"artisans");
        for(var worker:group.values()){
            var zone=worker.getHunt().currentZone();
            check(zone==null || zone.id()!=-1,"meeting in town must not pin an artisan to a manual hunting spot");
        }
        SpoilTripChecks.verify();
        var startup=java.nio.file.Files.readAllLines(java.nio.file.Path.of("data/aibots/active.txt"));
        for(var entry:group.entrySet()){
            var p=entry.getValue().getPlayer();
            check(!startup.contains(p.getName()),"worker cannot respawn before its captain "+p.getName());
            check(p.getLevel()==1,"artisan starts at level one independently of captain "+p.getName());
            save("artisan."+entry.getKey(),id(p));
            props.setProperty("artisan.name."+entry.getKey(),p.getName());
        }
        check(!captain.isInParty() && AiCrew.crew(captain).equals(crew),"original crew unchanged");
        // Award one shared victory through the server's ordinary XP split.
        var party=group.get(55).getPlayer().getParty();
        long before=captain.getExp();
        party.distributeXpAndSp(1000,50,party.getMembers(),1,10,new Monster(NpcData.getInstance().getTemplate(20001)));
        for(var entry:group.entrySet()){
            var p=entry.getValue().getPlayer();
            check(p.getLevel()>1 && p.getLevel()<captain.getLevel(),"party XP "+p.getName());
            save("artisan.level."+entry.getKey(),p.getLevel());
        }
        check(captain.getExp()==before,"artisan XP isolated from the captain");
        DropNoticeChecks.verify(captain,group.get(55));
        NoticeChecks.start();
        act(captain,"artisans 0");
        check(AiArtisans.members(captain).isEmpty() && group.values().stream().allMatch(b->AiArtisans.owner(b)==null),
            "owner pause revokes workshop and automatic deposit access before the next AI tick");
        artisanParty(0,Set.of(),"artisans-pause");
        var access=new AiStoreAccess(captain,id(captain));
        for(int job:ALL_TRADES)check(!access.belongs(saved("artisan."+job)),"paused artisan removed from workshop");
        pass("five independent level-one bots including a bard, two female supports, real party XP split, owner-only mode, pause and workshop access");
    }
    private static void resumeArtisans() throws Exception {
        NoticeChecks.resume();
        var crew=AiCrew.crew(captain);
        artisanParty(0,Set.of(),null);
        SpoilTripChecks.fromRest();
        act(captain,"artisans 1");
        var noSmith=artisanParty(1,Set.of(55,17,43,34),"artisans-auto");
        var runner=noSmith.get(17);
        AiSocial.leaveParty(runner.getPlayer());
        artisanParty(1,Set.of(55,17,43,34),null);
        var away=AiGroup.class.getDeclaredField("_awayUntil");
        away.setAccessible(true);
        away.setLong(runner.getGroup(),System.currentTimeMillis()+60000);
        AiArtisans.sync(captain);
        check(!runner.getPlayer().isInParty() && noSmith.get(55).getPlayer().isInParty(),"an artisan on a supply trip is free to travel alone");
        var solo = runner.getPlayer();
        var colleague = noSmith.get(43).getPlayer();
        AiSocial.leaveParty(colleague);
        check(!colleague.isInParty() && !solo.isInParty(), "both workers are on separate errands");
        check(AiRival.sameSide(solo, colleague) && AiRival.sameSide(colleague, solo)
            && AiCombat.own(solo, colleague) && AiCombat.own(colleague, solo),
            "workers of the same captain share a camp and never target each other during solo errands");
        check(!AiRival.sameSide(solo, outsider) && !AiCombat.own(solo, outsider)
            && !AiRival.sameSide(captain, outsider) && !AiCombat.own(captain, outsider),
            "a missing workshop owner does not make strangers allies");
        away.setLong(runner.getGroup(),0L);
        artisanParty(1,Set.of(55,17,43,34),null);
        pass("artisan can run a solo errand and rejoin the same independent party");
        var miner=recruit("VaultMiner",55);
        artisanParty(1,Set.of(),null);
        AiCompanionState.release(smith.getName());
        artisanParty(1,Set.of(57,17,43,34),null);
        AiCompanionState.release(miner.getName());
        var all=artisanParty(1,ALL_TRADES,null);
        for(var entry:all.entrySet()){
            int job=entry.getKey();
            var p=entry.getValue().getPlayer();
            check(id(p)==saved("artisan."+job) && p.getName().equals(props.getProperty("artisan.name."+job))
                && p.getLevel()==saved("artisan.level."+job),"same artisan and progress after restart "+job);
        }
        AiCompanionState.release(archer.getName());
        artisanParty(1,Set.of(),null);
        var first=captain;
        captain=member;
        AiCompanionState.take(archer.getName(),captain.getName(),any->true);
        var second=artisanParty(1,ALL_TRADES,null);
        // The scripted fixtures below drive these five workers one tick at a time. As in CombatArena,
        // do not let a background shopping trip race the quest driver while it waits for actual movement.
        for(String field:List.of("_seekTask","_pumpTask")){
            var timer=AiBot.class.getDeclaredField(field);
            timer.setAccessible(true);
            for(var bot:second.values())((java.util.concurrent.Future<?>)timer.get(bot)).cancel(false);
        }
        var names=new HashSet<String>();
        for(int job:ALL_TRADES)names.add(props.getProperty("artisan.name."+job));
        for(var bot:second.values())check(!names.contains(bot.getName()),"unique artisans per captain "+bot.getName());
        ArtisanRouteChecks.verify(second);
        ArtisanRecipeChecks.early(second);
        var digger=second.get(55);
        var p=digger.getPlayer();
        p.setInsideZone(ZoneId.PEACE,true);
        give(p,IRON,7);
        give(p,1804,1);
        AiStoreAuto.pack(captain,digger,p);
        check(qty(p,IRON)==0 && stock(IRON)==7 && qty(p,1804)==1,"surplus to the right store, shot scroll retained");
        AiNotices.tick(captain,System.currentTimeMillis());
        ArtisanQuestChecks.verify(second);
        GuildsmanChecks.verify();
        ProsperityChecks.verify();
        FateChecks.verify();
        MaestroChecks.verify();
        TrialSummonsChecks.verify();
        ChallengerChecks.verify();
        check(AiQuest.requiredLevel(211, 8) == 36 && AiQuest.requiredLevel(215, 12) == 36
            && AiQuest.requiredLevel(217, 11) == 38 && AiQuest.requiredLevel(219, 14) == 38
            && AiQuest.requiredLevel(221, 3) == 38 && AiQuest.requiredLevel(215, 2) == 0, "intermediate quest levels");
        check(AiHunt.requiredSpell(27099) == 1031 && AiHunt.requiredSpell(27131) == 1177
            && AiHunt.requiredSpell(27130) == 0, "only two Reformer encounters restrict attacks");
        check(AiBattleSkills.closeGuard(42,13,62,true) && !AiBattleSkills.closeGuard(42,13,62,false)
            && !AiBattleSkills.closeGuard(42,13,180,true) && !AiBattleSkills.closeGuard(42,35,62,true),
            "only a nearby low-level attacker interrupts the journey");
        pass("second class trials, summons, level gates and spells");
        check(AiPilgrimQuest.landing(-53001,191425,-3576) && !AiPilgrimQuest.landing(-53001,191425,-4808)
            && !AiPilgrimQuest.landing(-60816,182384,-4821), "wait for help on the temple landing only");
        ArtisanGearChecks.verify(captain,List.copyOf(second.values()));
        // Exercise the same kill-credit rule as both the battle director and autoplay.
        var pilgrim=second.get(17);
        var priest=pilgrim.getPlayer();
        var escort=second.get(55).getPlayer();
        var group=priest.getParty();
        var originalLeader=group.getLeader();
        var active=AiQuest.class.getDeclaredField("_active");
        var cond=AiQuest.class.getDeclaredField("_cond");
        active.setAccessible(true);
        cond.setAccessible(true);
        var journal=pilgrim.getQuest();
        var originalPlan=active.get(journal);
        int originalCond=cond.getInt(journal);
        priest.getStat().setLevel((byte)37);
        priest.setPlayerClass(15);
        AiSocial.setLeader(group,priest);
        active.set(journal,AiQuestPlan.get(215));
        cond.setInt(journal,3);
        check(AiPilgrimQuest.letPilgrimFinish(escort,27116) && !AiPilgrimQuest.letPilgrimFinish(priest,27116)
            && !AiPilgrimQuest.letPilgrimFinish(escort,20228), "protect only the pilgrim's Lava Salamander");
        cond.setInt(journal,4);
        check(!AiPilgrimQuest.letPilgrimFinish(escort,27116),"normal combat after receiving the Essence");
        active.set(journal,originalPlan);
        cond.setInt(journal,originalCond);
        AiSocial.setLeader(group,originalLeader);
        pass("temple escort, personal quest kill and normal combat after the drop");
        // Advance only the second fixture to exercise AI spell selection after the class change.
        for(var entry:second.entrySet()){
            var worker=entry.getValue().getPlayer();
            worker.getStat().setLevel((byte)42);
            worker.setPlayerClass(entry.getKey());
            worker.setBaseClass(entry.getKey());
            worker.giveAvailableSkills(false,true,true);
            worker.fullRestore();
        }
        for(int job:new int[]{17,43}){
            var support=second.get(job);
            var actor=support.getPlayer();
            check(support.getGroup().supportOnly() && support.getGroup().buffsParty(),"supports at second profession "+job);
            var cast=AiBuffs.nextPartyBuff(actor,false);
            check(cast!=null,"support picks party buff "+job);
            check(actor.getParty().getMembers().contains(cast.target()),"target in artisan party");
            cast.skill().applyEffects(actor,cast.target());
            check(cast.target().isAffectedBySkill(cast.skill().getId()) && !captain.isAffectedBySkill(cast.skill().getId()),"support effect in own party "+job);
        }
        pass("both support classes choose a party buff and the effect applies within their own party at level 42");
        var bard=second.get(34);
        var dancer=bard.getPlayer();
        check(AiBuffs.isDancer(dancer) && bard.getGroup().buffsParty(),"artisan bard participates in party buffs");
        var rhythm=AiBuffs.nextPartyBuff(dancer,false);
        check(rhythm!=null && rhythm.target()==dancer && rhythm.skill().getId()==AiRhythms.POWER,"bard chooses physical power at level 42");
        var targets=rhythm.skill().getTargetList(dancer,false,dancer);
        for(var job:ALL_TRADES){
            var ally=second.get(job).getPlayer();
            check(targets.contains(ally),"rhythm includes artisan "+job);
            rhythm.skill().applyEffects(dancer,ally);
            check(ally.isAffectedBySkill(AiRhythms.POWER),"artisan received rhythm "+job);
        }
        check(!targets.contains(captain) && !captain.isAffectedBySkill(AiRhythms.POWER),"no rhythm outside artisan party");
        pass("independent level-42 bard picked Power and reached both dwarves and both supports");
        NoticeChecks.progress(captain,second.get(57));
        ArtisanRecipeChecks.verify(second);
        ArtisanOrderChecks.verify(second);
        ArtisanRecipeChecks.collection(second);
        ForgeCatalogChecks.verify(second.get(57).getPlayer());
        ForgeTravelChecks.verify(captain,second.get(57));
        RecipeCounterChecks.verify(second.get(57).getPlayer());
        RecipeQuestChecks.verify(captain,second);
        DinnQuestChecks.verify(captain);
        RecipeSourceChecks.verify(captain,second);
        ArtisanBookChecks.verify(captain,second.get(57));
        int restedSmith=id(second.get(57).getPlayer());
        TuitionChecks.verify(captain,second.get(55));
        captain.setOnlineStatus(false,false);
        AiArtisans.departures();
        ArtisanBookChecks.offline(captain,restedSmith);
        check(AiArtisans.members(captain).isEmpty() && second.values().stream().noneMatch(AiBot::isSpawned),"workers leave on owner logout");
        captain.setOnlineStatus(true,false);
        act(captain,"artisans 0");
        artisanParty(0,Set.of(),null);
        AiCompanionState.release(archer.getName());
        captain=first;
        for(var bot:crew)AiCompanionState.take(bot.getName(),captain.getName(),any->true);
        act(captain,"artisans 0");
        artisanParty(0,Set.of(),null);
        check(AiCrew.crew(captain).equals(crew),"original combat roster restored");
        pass("cold restart retained names, IDs and progression. Auto adjusts to either, both or no dwarves, repairs a broken party and closes with the pack. Separate captain has separate workers");
    }

    private static void shotShops(){
        var clan=member.getClan();
        check(AiClanCore.payIn(member,clan,20)==20,"fund the clan contribution for shop tests");
        long bag=member.getAdena(), bank=AiClanCore.treasury(clan);
        for(int base:new int[]{1462,2509,3947})for(int grade=1;grade<=5;grade++){
            int type=base+grade, before=qty(member,type);
            check(!AiSocial.buyFromNpc(member,type,2,3,null)
                && !AiSocial.buyFromNpc(member,type,2,0,null)
                && !AiSocial.buyFromNpc(member,type,2,3,null,clan,4),"graded shot sold by NPC "+type);
            check(qty(member,type)==before && member.getAdena()==bag && AiClanCore.treasury(clan)==bank,"no cost on refusal "+type);
        }
        for(int type:new int[]{1835,2509,3947}){
            int before=qty(member,type);
            check(AiSocial.buyFromNpc(member,type,2,3,null) && AiSocial.buyFromNpc(member,type,2,3,null,clan,4)
                && qty(member,type)==before+4,"NG remains available "+type);
        }
        check(member.getAdena()==bag-24 && AiClanCore.treasury(clan)==bank-12,"only NG purchases charged");
        pass("NPC refused all 15 graded shot types, even free or clan-funded. All 3 NG types remain purchasable");
    }
    private static void shotTrade() throws Exception {
        shotShops();
        captain=player("VaultTrade",5,false);
        var dealer=player("VaultDealer",57,false);
        companion(dealer);
        var bot=AiBotManager.getInstance().getBot(dealer.getName());
        dealer.setInsideZone(ZoneId.PEACE,true);
        int shots=1463, crystal=1458, scroll=1804;
        var recipe=RecipeData.getInstance().getRecipeByItemId(scroll);
        var box=AiStoreBox.of(id(captain));
        var access=new AiStoreAccess(captain,id(captain));
        check(box.put(captain,give(captain,ORE,3).getObjectId(),3)
            && box.put(captain,give(captain,crystal,1).getObjectId(),1),"workshop ingredients");
        give(dealer,ORE,3);give(dealer,crystal,1);
        check(!dealer.hasRecipeList(recipe.getId()) && dealer.getDwarvenCraft()>=recipe.getLevel(),"skilled, missing recipe");
        check(!AiStoreWorkshop.execute(box,access.workers(),Set.of(),recipe.getId(),1,0,id(dealer),0)
            && AiCrewSmith.make(captain,dealer,dealer,captain,shots,1,0)==0,"no crew or workshop craft without learned recipe");
        check(qty(dealer,ORE)==3 && qty(dealer,crystal)==1 && qty(captain,shots)==0 && stock(shots)==0,"no charge before learning");
        var miner=recruit("VaultDigger",55);
        give(miner,scroll,2);
        AiCrewSmith.collect(bot,AiCrew.crew(captain));
        AiCrewSmith.collect(bot,AiCrew.crew(captain));
        check(dealer.hasRecipeList(recipe.getId()) && qty(miner,scroll)==1 && qty(dealer,scroll)==0,"one physical scroll transferred and learned once");
        dealer.setCurrentMp(1);
        check(AiCrewSmith.make(captain,dealer,dealer,captain,shots,1,0)==0 && qty(dealer,ORE)==3 && qty(dealer,crystal)==1,"insufficient MP preserves ingredients");
        dealer.fullRestore();
        var before=dealer.getCurrentMp();
        check(AiStoreWorkshop.execute(box,access.workers(),Set.of(),recipe.getId(),1,0,id(dealer),0)
            && stock(shots)==156 && stock(ORE)==0 && stock(crystal)==0,"workshop made exactly one batch");
        check(AiCrewSmith.make(captain,dealer,dealer,captain,shots,1,0)==156 && qty(captain,shots)==156
            && qty(dealer,ORE)==0 && qty(dealer,crystal)==0 && dealer.getCurrentMp()==before-80,"crew and workshop charged 40 MP each");
        give(dealer,57,100000);give(dealer,ORE,3);
        check(AiCrewSmith.make(captain,dealer,dealer,captain,shots,157,100000)==0 && qty(dealer,ORE)==3
            && dealer.getAdena()==100000 && qty(captain,shots)==156,"no crystal fabricated even when the smith can pay");
        pass("real scroll required and consumed for Soulshot D. Both workshop and crew spent 3 ore + 1 crystal apiece for 156 shots");
    }

    static void saveForRestart() throws Exception {
        int pending=ask(member,ORE,5,"Перевірка після перезапуску");save("pending",pending);
        int ring=add(RING,1).getObjectId();
        act(captain,"mark "+ring);
        check(num(object(view(captain),ring).get(5))==2,"mark to restore");
        save("ring",ring);
        var desk=view(captain);
        check(pending(desk,pending) && !list(desk,"log").isEmpty(),"request and log live");
        sample(captain,"mixed");
        props.setProperty("log",list(desk,"log").getFirst().toString());
        props.setProperty("replay",command(desk,"yes "+pending+" 5"));
        check(sql("SELECT COUNT(*) FROM ai_shared_store WHERE owner_id="+id(captain)+" AND state LIKE '%Перевірка після перезапуску%'")==1,"ledger");
        check(sql("SELECT COUNT(*) FROM items WHERE loc='SHAREDWH' AND owner_id="+id(captain)+" AND object_id="+saved("weapon")+" AND enchant_level=8")==1,"+8 SQL object");
        check(sql("SELECT COUNT(*) FROM items WHERE loc='CLANWH'")==0,"isolated from clan warehouse");
        pass("pending approval, journal, scrap mark, untouched NPC clan stock and SQL item identity before restart");
    }
    static void seed() throws Exception {
        System.out.println("PROBE server source "+AiCrewDesk.class.getProtectionDomain().getCodeSource().getLocation());
        transfers();crafting();automaticPack();startArtisans();saveForRestart();
        ShotMarketChecks.seed();
    }
    static void restore() throws Exception {
        String replay=props.getProperty("replay");
        var m=call(captain,replay);
        check(field(m,"auto")==1 && held(m,IRON)==9 && qty(archer,IRON)==8,"policy and contributed stock survived restart");
        check(archer.getInventory().getItemByObjectId(saved("sharp")).getEnchantLevel()==8,"untouched +8 ring survived restart");
        check(pending(m,saved("pending")) && qty(member,ORE)==15,"pre-restart token invalid");
        check(list(m,"log").contains(props.getProperty("log")),"journal after restart "+m.get("log"));
        check(num(object(m,saved("weapon")).get(3))==8 && num(object(m,saved("ring")).get(5))==2,"equipment and scrap permission survived restart");
        check(object(m,saved("boots"))!=null && object(m,saved("ore"))!=null,"crafted boots and ore object IDs");
        stored(ORE,655);stored(SHOT,5712);stored(CRYSTAL,13);stored(HEAL,10);stored(BOOTS,1);stored(57,82500);
        check(captain.getAdena()==5000 && member.getAdena()==12500 && field(m,"adena")==82500,"restored adena");
        check(qty(captain,ORE)==310 && qty(smith,ORE)==30 && qty(archer,ORE)==30,"all destination bags");
        check(pending(view(member),saved("pending")),"member request after restart");
        String grant=command(view(captain),"yes "+saved("pending")+" 5");
        call(captain,grant);call(captain,grant);
        stored(ORE,650);
        check(qty(member,ORE)==20 && !pending(saved("pending")),"approve after restart once");
        act(captain,"take "+saved("weapon")+" 1 "+id(captain));
        Item restored=captain.getInventory().getItemByObjectId(saved("weapon"));
        check(restored!=null && restored.getEnchantLevel()==8 && stock(BOW)==0,"withdraw original +8 after restart");
        put(captain,captain,restored,1);
        act(captain,"take "+saved("weapon")+" 1 "+id(member));
        check(member.getInventory().getItemByObjectId(saved("weapon")).getEnchantLevel()==8 && stock(BOW)==0,"deliver original +8 after restart");
        pass("cold restart: permission, journal, IDs, stock, bags, blocked token, pending request approved once, +8 delivered intact");
        var hp=rows(view(captain),"jobs").stream().filter(j->j.containsKey("item") && num(list(j,"item").get(1))==HEAL).findFirst().orElseThrow(()->new AssertionError("missing companion potion request "+view(captain).get("jobs")));
        check(qty(smith,HEAL)==0 && qty(archer,HEAL)==0 && stock(HEAL)==10,"no automatic withdrawal");
        int wanted=field(hp,"n");act(captain,"yes "+field(hp,"id")+" 1");
        check(wanted>0 && qty(smith,HEAL)+qty(archer,HEAL)==1 && stock(HEAL)==9,"bot only receives approved amount");
        pass("companion requested "+wanted+" potions, 1 authorized, 9 retained");
        check(held(view(captain),ORE)==650,"scope baseline");
        var clan=captain.getClan();
        int outstanding=ask(member,ORE,3,"До зміни лідера");
        var oldMember=command(view(member),"ask "+saved("ore")+" 4 Після зміни");
        var oldOwner=command(view(captain),"yes "+outstanding+" 3");
        clan.setNewLeader(clan.getClanMember(id(member)));
        check(!captain.isClanLeader() && member.isClanLeader(),"new clan leader");
        check(held(call(member,oldMember),ORE)==0,"old token revoked on transfer of leadership");
        var privateBox=call(captain,oldOwner);
        check(!pending(privateBox,outstanding) && qty(member,ORE)==20,"former clan request pruned");
        check(!Boolean.TRUE.equals(privateBox.get("clan")) && field(privateBox,"people")==3 && held(privateBox,ORE)==650,"retained personal store and pack");
        check(held(view(member),ORE)==0 && list(view(member),"log").isEmpty(),"new clan leader cannot see previous store");
        var newBox=call(member,"0 0 0 0 0 0 view");
        check(field(newBox,"owner")==id(member) && Boolean.TRUE.equals(newBox.get("clan")) && held(newBox,ORE)==0,"different stock for new leader");
        check(sql("SELECT COUNT(*) FROM items WHERE loc='SHAREDWH' AND owner_id="+id(member))==0,"no copy on leadership change");
        clan.setNewLeader(clan.getClanMember(id(captain)));
        check(held(view(member),ORE)==650 && !pending(view(member),outstanding),"access restored, no resurrection of old jobs");
        pass("loss of leadership closed clan access and obsolete requests, pack stock stayed private and re-opened on leadership restoration");
        // Direct calls in distinct threads avoid sharing a synthetic client's output buffer.
        int raced=ask(member,ORE,2,"Одночасне підтвердження");
        String simultaneous=command(view(captain),"yes "+raced+" 2");
        var gate=new CyclicBarrier(2);
        Callable<Object> click=()->{
            gate.await(10,TimeUnit.SECONDS);
            return AiStore.handle(captain,simultaneous);
        };
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(click);var b=pool.submit(click);
            a.get(10,TimeUnit.SECONDS);b.get(10,TimeUnit.SECONDS);
        }
        check(qty(member,ORE)==22 && !pending(raced),"two concurrent approvals must commit once");
        stored(ORE,648);
        pass("two simultaneous confirmations delivered exactly one grant");
        resumeArtisans();
        automaticClan();
        townTick();
        smithPlanning();
        mixedParty();
        upgrades();
        armorAndScrolls();
        duals();
        shotTrade();
        ShotMarketChecks.restore();
        ForgeOrderChecks.verify();
    }
}

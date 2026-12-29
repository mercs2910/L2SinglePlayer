package org.l2jmobius.gameserver.aibots;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import org.l2jmobius.commons.network.buffer.WriteBuffer;
import org.l2jmobius.commons.network.pool.ResourcePool;
import org.l2jmobius.gameserver.network.serverpackets.CreatureSay;
import java.util.*;
import java.lang.reflect.InvocationTargetException;
import org.l2jmobius.commons.database.DatabaseFactory;
import org.l2jmobius.commons.network.Connection;
import org.l2jmobius.gameserver.GameServer;
import org.l2jmobius.gameserver.data.sql.*;
import org.l2jmobius.gameserver.data.xml.*;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.appearance.PlayerAppearance;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.network.GameClient;
import org.l2jmobius.gameserver.network.enums.ChatType;
import org.l2jmobius.gameserver.network.serverpackets.ServerPacket;

public final class CombatArena extends GameClient {
    CombatArena(){
        super(new Connection<GameClient>(null,null,null,null) {
            @Override public boolean isOpen(){return true;}
            @Override public String getRemoteAddress(){return "127.0.0.1";}
        });
    }
    final ResourcePool pool = new ResourcePool();
    String response;
    final List<String> whispers = new java.util.concurrent.CopyOnWriteArrayList<>();
    static int maxPacket;
    @Override public void sendPacket(ServerPacket packet) {
        if(!(packet instanceof CreatureSay say))return;
        WriteBuffer wr=new WriteBuffer(pool,packet.getClass());
        try{
            say.writeImpl(this,wr); wr.mark();
            byte[] raw=wr.toByteArray();
            if(raw.length<=9)return;
            String wire=new String(raw,9,raw.length-9,StandardCharsets.UTF_16LE);
            if(raw[5]==ChatType.WHISPER.getClientId())whispers.add(wire);
            if(!wire.startsWith("LVCrew\0"))return;
            check(wire.endsWith("\0"),"unterminated LVCrew");
            check(raw.length+2<=65535,"oversized LVCrew packet "+raw.length);
            maxPacket=Math.max(maxPacket,raw.length);
            response=wire.substring(7,wire.length()-1);
        } finally {wr.releaseResources();}
    }
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static void pass(String msg){System.out.println("PROBE PASS "+msg);}
    static final Properties props = new Properties();
    static final Path state = Path.of(".stock-checks");
    static Player captain, smith, archer, member, outsider;
    static int id(Player p){return p.getObjectId();}
    static Item give(Player p, int item, int n){
        var added = p.getInventory().addItem(ItemProcessType.REWARD,item,n,p,null);
        check(added!=null,"item "+item);
        added.updateDatabase(true);
        return added;
    }
    static int qty(Player p, int item){
        return p.getInventory().getItems().stream().filter(i -> i.getId()==item).mapToInt(i -> i.getCount()).sum();
    }
    static int saved(String key){return Integer.parseInt(props.getProperty(key));}
    static void save(String key,int value){props.setProperty(key,Integer.toString(value));}
    static Player player(String name,int job,boolean restore){
        Player p=restore ? Player.load(saved(name)) : Player.create(PlayerTemplateData.getInstance().getTemplate(job),name.toLowerCase(),name,new PlayerAppearance((byte)0,(byte)0,(byte)0,false));
        check(p!=null && name.equals(p.getName()),"player "+name);
        save(name,id(p));
        var c=new CombatArena(); c.setAccountName(name.toLowerCase()); p.setClient(c); c.setPlayer(p);
        p.setLang("en"); // Login normally sets this before player market notifications.
        CharInfoTable.getInstance().addName(p);
        if(World.getPlayer(id(p))==null) World.addObject(p);
        p.setOnlineStatus(true,false);
        // EnterWorld wires the reloaded clan record to this online player.
        if(restore && p.getClan()!=null) p.getClan().getClanMember(id(p)).setPlayer(p);
        if(!restore){
            p.getStat().setLevel((byte)76);
            for(int i=0;i<2;i++)p.getInventory().equipItem(give(p,895,1));
            if(job==57){
                for(int[] skill : new int[][]{{172,8},{1320,8},{248,5}}){
                    var s=SkillData.getInstance().getSkill(skill[0],skill[1]);
                    check(s!=null,"skill "+Arrays.toString(skill));p.addSkill(s,true);
                }
                for(int recipe : new int[]{1805,6928,3009}){
                    var r=RecipeData.getInstance().getRecipeByItemId(recipe);
                    check(r!=null,"recipe "+recipe);
                    if(recipe==6928) p.registerCommonRecipeList(r,true); else p.registerDwarvenRecipeList(r,true);
                }
            }
        }
        p.fullRestore();
        return p;
    }
    @SuppressWarnings("unchecked")
    static AiBot registerBot(Player p) throws Exception {
        // Test identity only. No spawn(), AI tasks, world actions or live roster.
        var bot=new AiBot(p.getName());
        var field=AiBot.class.getDeclaredField("_player"); field.setAccessible(true); field.set(bot,p);
        var rosterField=AiBotManager.class.getDeclaredField("_bots"); rosterField.setAccessible(true);
        var roster=(Map<String,AiBot>)rosterField.get(AiBotManager.getInstance());
        roster.put(p.getName().toLowerCase(Locale.ROOT),bot);
        return bot;
    }
    static void companion(Player p) throws Exception {
        var bot=registerBot(p);
        AiCompanionState.take(p.getName(),captain.getName(),any -> true);
        check(AiCompanion.serving(bot),"crew registration "+p.getName());
    }
    static void clan(){
        var clan=ClanTable.getInstance().createClan(captain,"VaultClan");
        check(clan!=null,"create clan");
        clan.addClanMember(member);
        check(captain.isClanLeader() && captain.getClan()==member.getClan(),"join clan");
    }
    static void probe(boolean restore) throws Exception {
        try(var conn=DatabaseFactory.getConnection()){check("arena".equals(conn.getCatalog()),"test database");}
        if(restore)try(var in=Files.newInputStream(state)){props.load(in);}
        captain=player("VaultLead",5,restore); smith=player("VaultSmith",57,restore); archer=player("VaultBow",9,restore);
        member=player("VaultMember",6,restore); outsider=player("VaultOther",8,restore);
        companion(smith); companion(archer);
        check(AiCrew.crew(captain).size()==2,"two pack members");
        check(smith.hasRecipeList(21) && smith.hasRecipeList(300),"smith recipes");
        check(smith.getDwarvenCraft()>=5 && smith.getCommonCraft()>=5 && smith.getSkillLevel(248)>=2,"smith skills");
        check(smith.getCurrentMp()>=700,"smith MP "+smith.getCurrentMp());
        pass("crew, independent member and outsider. Smith MP "+smith.getCurrentMp()+", known recipes "+smith.getDwarvenRecipeBook().size()+"+"+smith.getCommonRecipeBook().size());
        if(restore)check(captain.isClanLeader() && captain.getClan()==member.getClan(),"saved clan");
        if(Boolean.getBoolean("probe.fixture")){
            AiCrew.click(member,"desk packs");
            check(AiData.get(AiData.parseJson(((CombatArena)member.getClient()).response),"packs")!=null,"wire control");
            pass("LVCrew serialization "+maxPacket+" bytes");
            if(!restore){
                clan();
                var weapon=give(captain,283,1);
                weapon.setEnchantLevel(8); weapon.updateDatabase(true);save("weapon",weapon.getObjectId());
                give(member,1785,100);
            }else{
                check(captain.getInventory().getItemByObjectId(saved("weapon")).getEnchantLevel()==8,"weapon");
                check(qty(member,1785)==100,"ore");
                pass("fixture reload clan, +8 weapon and stack");
            }
        } else {
            String suite=Boolean.getBoolean("probe.transfers")?"QuickTransferChecks":"StoreChecks";
            var checks=Class.forName("org.l2jmobius.gameserver.aibots."+suite);
            checks.getDeclaredMethod(restore?"restore":"seed").invoke(null);
            pass("LVCrew serialization, largest packet "+maxPacket+" bytes");
        }
        if(!restore){
            for(var p:List.of(captain,smith,archer,member,outsider)) p.store(true);
            // Actual worker spawns cause the manager to persist all online bots. Exclude the
            // two synthetic crew members, whose human test accounts reload in probe() above.
            var active=Path.of("data/aibots/active.txt");
            var startup=Files.readAllLines(active);
            startup.removeAll(List.of(smith.getName(),archer.getName()));
            Files.write(active,startup);
            try(var out=Files.newOutputStream(state)){props.store(out,"isolated identities");}
        }
    }
    public static void main(String[] args){
        try{
            check(Files.isRegularFile(Path.of(".combat-arena")) && "1".equals(System.getenv("L2_LOCAL_ONLY")),"isolated arena only");
            new GameServer();
            probe(args[0].equals("restore"));
            Runtime.getRuntime().halt(0);
        }catch(Throwable t){if(t instanceof InvocationTargetException)t=t.getCause();t.printStackTrace();Runtime.getRuntime().halt(2);}
    }
}

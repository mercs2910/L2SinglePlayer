"""Run installed server fragments without opening the live game database."""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from raid_center import PATHS, patch, QUERY, HELPERS, WIN, START, GROUND, AUTO
from install import JDK

sources = tuple(p.read_text() for p in PATHS)
assert patch(*sources)==sources
for fragment in [WIN,START,GROUND,AUTO]:
    assert sources[1].count(fragment)==1
assert QUERY in sources[0] and HELPERS in sources[2]
query = QUERY.replace("org.l2jmobius.gameserver.managers.RaidBossSpawnManager.getInstance()", "this").replace(
    "org.l2jmobius.gameserver.managers.GrandBossManager.getInstance()", "this")
helpers = HELPERS.replace("org.l2jmobius.gameserver.entity.item.instance.Item","Item").replace(
    "org.l2jmobius.gameserver.network.serverpackets.CreatureSay","Say").replace(
    "org.l2jmobius.gameserver.network.enums.ChatType.GENERAL","0")
code = """
import java.util.*;
class Player {
    record Say(Object obj, int kind, String name, String text){}
    record Party(List<Player> getMembers){}
    record Item(int getId){}
    record Boss(int getX,int getY,boolean isSpawned,boolean isDead){}
    static class PlayerConfig {static final int ALT_PARTY_RANGE=1500;}
    final Map<Integer,Boss> spawns=new HashMap<>(), bosses=new HashMap<>();
    final ArrayList<String> log=new ArrayList<>();
    Party party;
    long adenFirstHit,adenLastHit;
    int count;
    boolean _isRaid=true,_isRaidMinion,allowed=true;
    int getId(){return 25001;}
    boolean isDead(){return false;}
    int getCurrentHp(){return 500;}
    int getMaxHp(){return 1000;}
    int calculateDistance3D(Player m){return 100;}
    Player getClient(){return this;}
    Player getFloodProtectors(){return this;}
    boolean canUseServerBypass(){return allowed;}
    Player getInventory(){return this;}
    Player getStatSet(int i){return null;}
    long getLong(String key,long fallback){return fallback;}
    Map<Integer,Boss> getSpawns(){return spawns;}
    Map<Integer,Boss> getBosses(){return bosses;}
    Boss getBoss(int id){return null;}
    long adenRemainingSeconds(int id){return id==25002?321:-1;}
    int getInventoryItemCount(int id,int enchant){return count;}
    Party getParty(){return party;}
    void sendPacket(Say msg){assert msg.name().equals("LVRaid");log.add(msg.text());}
""" + helpers + """
    void query(String _command){var player=this;
""" + query + """
    }
    void hit(int damage){
""" + START + """
    }
    void victory(){var player=this;
""" + WIN + """
    }
    public static void main(String[] args){
        var a=new Player();var b=new Player();
        a.party=new Party(List.of(a,b));
        for(int i=25001;i<=25200;i++)a.spawns.put(i,new Boss(10,20,false,false));
        a.bosses.put(25001,new Boss(-100,70,true,false));
        a.allowed=false;a.query("lv_raids");assert a.log.isEmpty();
        a.allowed=true;a.query("lv_raids 1");assert a.log.isEmpty();
        a.query("lv_raids");
        assert a.log.size()>1 && a.log.getFirst().startsWith("start 25001:-1:-100:70 25002:321:10:20 25003:-2:10:20");
        assert a.log.getLast().endsWith(" end");
        a.log.clear();a.hit(1);a.adenFirstHit-=3000;a.victory();
        assert a.log.size()==1 && a.log.equals(b.log);
        assert a.log.getFirst().startsWith("win 25001 ");
        var before=a.adenBefore(57);b.count+=35;
        adenAfter("25001 123",57,before);
        assert a.log.size()==1 && b.log.getLast().equals("got 25001 123 57 35");
        a._isRaidMinion=true;a.victory();assert a.log.size()==1;
    }
}
"""
with TemporaryDirectory() as folder:
    path=Path(folder,"Player.java")
    path.write_text(code)
    subprocess.run([JDK/"java","-ea",path],check=True)
print("Raid snapshot, party encounter and personal loot checks OK")

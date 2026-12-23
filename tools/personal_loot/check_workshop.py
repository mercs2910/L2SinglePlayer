"""Verify installed warehouse hooks without opening an NPC or modifying player data."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
from install import JDK, SRC, COMMAND
from workshop import QUERY, TRANSFERS, NOTIFY, patch

sources = tuple(p.read_text() for p in (SRC / COMMAND, *TRANSFERS))
assert patch(*sources) == sources
assert all(s.count(NOTIFY)==1 for s in sources[1:])
query = QUERY.replace("org.l2jmobius.gameserver.network.serverpackets.CreatureSay", "Reply").replace(
    "org.l2jmobius.gameserver.network.enums.ChatType.GENERAL", "0")
code = """
import java.util.*;
class Check {
    record Reply(Object obj, int type, String sender, String data) {}
    record Stack(int getId,int getCount) {}
    final List<Stack> items=new ArrayList<>();
    final List<String> pages=new ArrayList<>();
    boolean allowed=true;
    Check getClient(){return this;}
    Check getFloodProtectors(){return this;}
    boolean canUseServerBypass(){return allowed;}
    Check getWarehouse(){return this;}
    List<Stack> getItems(){return items;}
    void sendPacket(Reply r){assert r.sender.equals("LVStore");pages.add(r.data);}
    void query(String _command){
        var player=this;
""" + query + """
    }
    public static void main(String[] args){
        var a=new Check();
        var b=new Check();
        a.items.add(new Stack(1880,4)); a.items.add(new Stack(1880,6));
        a.query("lv_workshop 42"); assert a.pages.isEmpty();
        a.allowed=false; a.query("lv_workshop"); assert a.pages.isEmpty();
        a.allowed=true; a.query("lv_workshop"); assert a.pages.equals(List.of("start 1880:10 end"));
        b.query("lv_workshop"); assert b.pages.equals(List.of("start end"));
        a.pages.clear();
        for(int i=1;i<=160;i++)a.items.add(new Stack(i,99999));
        a.query("lv_workshop");
        assert a.pages.size()>1 && a.pages.getFirst().startsWith("start ") && a.pages.getLast().endsWith(" end");
        String data=String.join(" ",a.pages).replace("more ","");
        assert data.split(" ").length==163;
    }
}
"""
with TemporaryDirectory() as folder:
    source=Path(folder,"Check.java")
    source.write_text(code)
    subprocess.run([JDK / "java","-ea",source],check=True)
print("Workshop warehouse hooks OK")

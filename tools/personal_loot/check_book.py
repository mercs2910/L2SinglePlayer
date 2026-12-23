"""Run the installed book hooks against deterministic stand-ins, without a running world."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
from aden_book import ACTOR, COMMAND, RAIDS, SRC, KILL, QUERY, TIME, patch
from install import JDK

original = tuple(p.read_text() for p in [SRC / ACTOR, SRC / COMMAND, RAIDS])
assert original == patch(*original)
assert all(fragment.strip() in source for fragment, source in zip((KILL, QUERY, TIME), original))

# Retain the actual guard, ID parsing, status, timer and counter code.
query = (QUERY.replace("org.l2jmobius.gameserver.managers.RaidBossSpawnManager.getInstance()", "this")
              .replace("org.l2jmobius.gameserver.network.serverpackets.CreatureSay", "Reply")
              .replace("org.l2jmobius.gameserver.network.enums.ChatType.GENERAL", "0"))
test = """
import java.util.*;
import java.util.concurrent.*;
class Check {
    record Reply(Object obj, int type, String sender, String data) {}
    enum Status {ALIVE, DEAD, UNDEFINED}
    final Map<Integer, ScheduledFuture<?>> _schedules = new HashMap<>();
    final Map<String, Long> vars = new HashMap<>();
    boolean allowed = true;
    Reply msg;
    int getId() {return 25001;}
    Check getVariables() {return this;}
    Check getClient() {return this;}
    Check getFloodProtectors() {return this;}
    boolean canUseServerBypass() {return allowed;}
    long getLong(String k,long d) {return vars.getOrDefault(k,d);}
    void set(String k,long v) {vars.put(k,v);}
    void sendPacket(Reply m) {msg=m;}
    boolean isMonster() {return true;}
    Status getRaidBossStatusId(int id) {return _schedules.containsKey(id)?Status.DEAD:Status.ALIVE;}
    void kill(Check player) {""" + KILL + """
    }
""" + TIME + """
    void query(String _command) {
        Check player = this;
        msg=null;
""" + query + """
    }
    static void verify(boolean ok){if (!ok) throw new AssertionError();}
    public static void main(String[] args) {
        var a = new Check();
        var b = new Check();
        a.kill(a); a.kill(a); a.kill(null);
        a.query("lv_book 25001");
        verify(a.msg.sender.equals("LVBook") && a.msg.data.equals("25001 2 ALIVE -1"));
        b.query("lv_book 25001");
        verify(b.msg.data.equals("25001 0 ALIVE -1"));
        for(String text : List.of("lv_book 123","lv_book -1234","lv_book 25001 99","lv_book 250012")) {
            a.query(text); verify(a.msg==null);
        }
        a.allowed=false; a.query("lv_book 25001"); verify(a.msg==null);
        a.allowed=true;
        try(var scheduler=Executors.newSingleThreadScheduledExecutor()){
            var task=scheduler.schedule(()->{},60,TimeUnit.SECONDS);
            try {
                a._schedules.put(25001,task);
                a.query("lv_book 25001");
                verify(a.msg.data.startsWith("25001 2 DEAD ") && a.adenRemainingSeconds(25001)>0);
            } finally {task.cancel(false);}
            verify(a.adenRemainingSeconds(25001)==-1);
        }
    }
}
"""
with TemporaryDirectory() as folder:
    source=Path(folder, "Check.java")
    source.write_text(test)
    subprocess.run([JDK / "java", source], check=True)
print("Aden book hooks OK")

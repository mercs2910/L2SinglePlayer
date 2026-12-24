"""Exercise the installed loot decision without creating a player in the game database."""
import subprocess
from tempfile import TemporaryDirectory
from pathlib import Path
from install import SRC, ACTOR, COMMAND, JDK, patch

actor, command = (SRC / ACTOR).read_text(), (SRC / COMMAND).read_text()
assert patch(actor, command) == (actor, command), "Run install.py before checking"
start = actor.index("final var lootParty")
prelude = actor[start:actor.index("if (isSpoiled())", start)]
start = actor.index("if (PlayerConfig.AUTO_LOOT_ITEM_IDS", start)
decision = actor[start:actor.index("// Broadcast message if RaidBoss", start)]
test = """
class Check {
    record Party(Player getLeader) {}
    record Item(boolean hasExImmediateEffect) { int getId() { return 57; } }
    record Player(boolean enabled, Party getParty) {
        Player getVariables() {return this;}
        boolean getBoolean(String key, boolean fallback) {
            if (!key.equals("LineageVAutoLoot")) throw new AssertionError();
            return enabled;
        }
        static final java.util.Map<Item,String> ADEN_DROPS = new java.util.HashMap<>();
        Object adenBefore(int id){return this;}
        static void adenAfter(String fight,int id,Object before){}
        void doAutoLoot(Check source, Item drop) {source.received++;}
    }
    static class PlayerConfig {
        static final java.util.Set<Integer> AUTO_LOOT_ITEM_IDS = java.util.Set.of();
        static boolean AUTO_LOOT, AUTO_LOOT_RAIDS, AUTO_LOOT_HERBS;
    }
    int received, ground;
    boolean isFlying() { return false; }
    Item dropItem(Player player, Item drop) {ground++;return drop;}
    void check(Player player, boolean _isRaid, boolean herb, boolean expected) {
        received = ground = 0;
        String adenFight = _isRaid ? "test" : null;
        Item drop = new Item(herb);
        Item item = new Item(herb);
""" + prelude + decision + """
        if (received + ground != 1 || (received == 1) != expected) throw new AssertionError(player);
    }
    public static void main(String[] args) {
        var check = new Check();
        var solo = new Player(true, null);
        var off = new Player(false, null);
        var member = new Player(false, new Party(solo));
        for (boolean raid : new boolean[]{false,true}) {
            check.check(solo,raid,false,true);
            check.check(off,raid,false,false);
            check.check(member,raid,false,true);
            check.check(solo,raid,true,false);
        }
        PlayerConfig.AUTO_LOOT = true;
        check.check(off,false,false,true);
        check.check(off,true,false,false);
        PlayerConfig.AUTO_LOOT_HERBS = true;
        check.check(off,false,true,true);
    }
}
"""
with TemporaryDirectory() as tmp:
    path = Path(tmp, "Check.java")
    path.write_text(test)
    subprocess.run([JDK / "java", path], check=True)
print("11 loot routing checks passed")

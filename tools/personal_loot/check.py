"""Exercise the installed loot decision without creating a player in the game database."""
import subprocess
from tempfile import TemporaryDirectory
from pathlib import Path
from install import SRC, ACTOR, COMMAND, PLAYER, PARTY, RULE, JDK, patch

sources = tuple((SRC / path).read_text() for path in (ACTOR, COMMAND, PLAYER, PARTY, RULE))
assert patch(*sources) == sources, "Run install.py before checking"
actor, command, player, party, rule = sources
start = actor.index("final var lootParty")
prelude = actor[start:actor.index("if (isSpoiled())", start)]
start = actor.index("if (PlayerConfig.AUTO_LOOT_ITEM_IDS", start)
decision = actor[start:actor.index("// Broadcast message if RaidBoss", start)]
start = player.index("public void doAutoLoot(Attackable target, int itemId, int itemCount)")
give = player[start:player.index("/**", start)]
test = """
class Check {
    record Party(Player getLeader) {}
    record Item(boolean hasExImmediateEffect) { int getId() { return 57; } }
    record Player(boolean enabled, boolean herbs, Party getParty) {
        Player getVariables() {return this;}
        boolean getBoolean(String key, boolean fallback) {
            return switch (key) {
                case "LineageVAutoLoot" -> enabled;
                case "LineageVAutoHerbs" -> herbs;
                default -> throw new AssertionError(key);
            };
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
        var solo = new Player(true, false, null);
        var off = new Player(false, false, null);
        var herbs = new Player(false, true, null);
        var herbMember = new Player(false, false, new Party(herbs));
        var member = new Player(false, false, new Party(solo));
        for (boolean raid : new boolean[]{false,true}) {
            check.check(solo,raid,false,true);
            check.check(off,raid,false,false);
            check.check(member,raid,false,true);
            check.check(solo,raid,true,false);
            check.check(member,raid,true,false);
            check.check(herbs,raid,true,true);
            check.check(herbs,raid,false,false);
            check.check(herbMember,raid,true,true);
        }
        PlayerConfig.AUTO_LOOT = true;
        check.check(off,false,false,true);
        check.check(off,true,false,false);
        PlayerConfig.AUTO_LOOT_HERBS = true;
        check.check(off,false,true,true);
    }
}
"""
# Who receives: the real Player.doAutoLoot against a party of four (the leader first).
share = """
import java.util.*;
class Share {
    enum ItemProcessType { LOOT }
    static class PlayerConfig { static int ALT_PARTY_RANGE = 1500; }
    static class Inventory { static int ADENA_ID = 57; boolean full; boolean validateCapacityByItemId(int id) {return !full;} }
    record ItemData(boolean hasExImmediateEffect) {
        static ItemData getInstance() {return null;}
        static ItemData getTemplate(int id) {return new ItemData(id == 8600);}
    }
    record AggroInfo(Player getAttacker, long getDamage) {}
    static class Attackable {
        Map<Object, AggroInfo> hits = new HashMap<>();
        Map<Object, AggroInfo> getAggroList() {return hits;}
        double calculateDistance3D(Player p) {return p.distance;}
        void hit(Player p, long damage) {hits.put(new Object(), new AggroInfo(p, damage));}
    }
    static class Party {
        List<Player> members = new ArrayList<>(); Player finder;
        List<Player> getMembers() {return members;}
        void distributeItem(Player p, int id, int n, boolean spoil, Attackable t) {finder = p;}
    }
    static class Player {
        Party _party; double distance; boolean dead; int got; Inventory bag = new Inventory();
        Player asPlayer() {return this;}
        boolean isInParty() {return _party != null;}
        boolean isDead() {return dead;}
        Inventory getInventory() {return bag;}
        void addAdena(ItemProcessType t, int n, Attackable a, boolean m) {got += n;}
        void addItem(ItemProcessType t, int id, int n, Attackable a, boolean m) {got += n;}
""" + give + """
    }
    static void is(boolean ok) {if (!ok) throw new AssertionError();}
    public static void main(String[] args) {
        var party = new Party();
        for (int i = 0; i < 4; i++) {var p = new Player(); p._party = party; party.members.add(p);}
        Player leader = party.members.get(0), far = party.members.get(1), dead = party.members.get(2), archer = party.members.get(3);
        far.distance = 2000; dead.dead = true;
        var mob = new Attackable();
        leader.doAutoLoot(mob, 8600, 1);
        is(leader.got == 1 && far.got == 0 && dead.got == 0 && archer.got == 1);
        leader.doAutoLoot(mob, 1, 1);
        is(party.finder == leader); // Nobody's damage is known.
        mob.hit(leader, 50); mob.hit(far, 900); mob.hit(archer, 30); mob.hit(archer, 30); // His own and his summon's.
        leader.doAutoLoot(mob, 1, 1);
        is(party.finder == archer);
        archer.bag.full = true;
        leader.doAutoLoot(mob, 1, 1);
        is(party.finder == leader);
        var solo = new Player();
        solo.doAutoLoot(mob, 8600, 1); solo.doAutoLoot(mob, 57, 5); solo.doAutoLoot(mob, 1, 1);
        is(solo.got == 7);
    }
}
"""
# The rule "everything to the leader": the real methods of Party.
def method(source, head):
    start = source.index(head)
    return source[start:source.index("\n\t}\n", start) + 4]
leader = """
import java.util.*;
import java.util.Map.Entry;
class Leader {
""" + rule[rule.index("public enum"):].replace("public enum", "enum") + """
    enum ItemProcessType { LOOT }
    static class PlayerConfig { static int ALT_PARTY_RANGE = 1500; }
    static class Rnd { static int get(int n) {return 0;} }
    static class LocationUtil { static boolean checkIfInRange(int range, Creature a, Player b, boolean z) {return true;} }
    static class Creature {}
    static class Inventory { boolean full; boolean validateCapacityByItemId(int id) {return !full;} }
    static class Player extends Creature {
        Inventory bag = new Inventory(); int adena;
        Inventory getInventory() {return bag;}
        void addAdena(ItemProcessType t, int n, Player from, boolean m) {adena += n;}
    }
    PartyDistributionType _distributionType = PartyDistributionType.LEADER;
    List<Player> _members = List.of(new Player(), new Player());
    Player getLeader() {return _members.get(0);}
    Player getCheckedRandomMember(int id, Creature t) {throw new AssertionError();}
    Player getCheckedNextLooter(int id, Creature t) {throw new AssertionError();}
""" + method(party, "private Player getActualLooter(") + method(party, "public void distributeAdena(") + """
    static void is(boolean ok) {if (!ok) throw new AssertionError();}
    public static void main(String[] args) {
        var party = new Leader();
        Player leader = party._members.get(0), killer = party._members.get(1);
        is(PartyDistributionType.findById(5) == PartyDistributionType.LEADER);
        is(party.getActualLooter(killer, 1, false, killer) == leader && party.getActualLooter(killer, 1, true, killer) == leader);
        party.distributeAdena(killer, 101, killer);
        is(leader.adena == 101 && killer.adena == 0);
        leader.bag.full = true;
        is(party.getActualLooter(killer, 1, false, killer) == killer);
        party._distributionType = PartyDistributionType.FINDERS_KEEPERS;
        party.distributeAdena(killer, 100, killer);
        is(leader.adena == 151 && killer.adena == 50 && party.getActualLooter(killer, 1, false, killer) == killer);
    }
}
"""
with TemporaryDirectory() as tmp:
    for name, text in (("Check", test), ("Share", share), ("Leader", leader)):
        path = Path(tmp, name + ".java")
        path.write_text(text)
        subprocess.run([JDK / "java", path], check=True)
print("Loot routing and sharing checks passed")

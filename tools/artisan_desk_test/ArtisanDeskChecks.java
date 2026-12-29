package org.l2jmobius.gameserver.aibots;

import static org.l2jmobius.gameserver.aibots.CombatArena.*;
import static org.l2jmobius.gameserver.aibots.StoreChecks.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.l2jmobius.gameserver.data.xml.NpcData;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.enums.ItemProcessType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

/** Actual worker characters, desk packets and captain outings in the disposable arena. */
final class ArtisanDeskChecks
{
    private static final boolean BASELINE = Boolean.getBoolean("probe.legacy");
    private static final int IRON = 1869;
    private static final List<Integer> JOBS = List.of(55, 57, 17, 43, 34, 55, 5, 16, 55);

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> map, String key)
    {
        check(map.get(key) instanceof Map<?, ?>, key + " absent " + map.keySet() + " " + map.get("note"));
        return (Map<String, Object>) map.get(key);
    }

    private static Map<String, Object> packet()
    {
        var result = call(captain, "0 0 0 0 0 0 desk 0");
        check(Boolean.TRUE.equals(result.get("desk")) && field(result, "owner") == id(captain)
            && result.get("token") != null && !result.containsKey("bags"), "dedicated workshop reply " + result.keySet());
        return result;
    }

    private static Map<String, Object> desk()
    {
        var result = BASELINE ? view(captain) : packet();
        return child(result, "artisans");
    }

    private static void issue(String action)
    {
        if (BASELINE) act(captain, action);
        else
        {
            var reply = call(captain, "0 " + packet().get("token") + " 0 0 0 0 desk " + action);
            check(Boolean.TRUE.equals(reply.get("desk")) && reply.containsKey("artisans"), "workshop action " + action + " " + reply.get("note"));
        }
        sync();
    }

    private static void sync()
    {
        AiArtisans.sync(captain);
        // As in StoreChecks, drive worker steps explicitly so a random shopping run never races the fixture.
        try
        {
            for (String name : List.of("_seekTask", "_pumpTask"))
            {
                var timer = AiBot.class.getDeclaredField(name);
                timer.setAccessible(true);
                for (var bot : AiArtisans.members(captain))
                {
                    var task = (java.util.concurrent.Future<?>) timer.get(bot);
                    if (task != null) task.cancel(false);
                }
            }
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("Cannot isolate the worker timers", e);
        }
    }

    private static void checkRow(Map<String, Object> row, int slot)
    {
        check(field(row, "slot") == slot && field(row, "calling") == JOBS.get(slot - 1), "worker slot " + row);
        check(row.get("enabled").equals(row.get("active")) && !row.get("state").toString().isEmpty(), "worker state " + row);
        boolean active = Boolean.TRUE.equals(row.get("active"));
        for (String key : List.of("hp", "mp", "exp"))
        {
            int value = field(row, key);
            check(active ? value >= 0 && value <= 100 : value == -1, "worker " + key + " " + row);
        }
        check(!active || !row.get("zone").toString().isBlank(), "worker location " + row);
    }

    private static List<AiBot> party(int expected, int mode)
    {
        sync();
        var snapshot = desk();
        check(field(snapshot, "mode") == mode, "mode " + mode + " expected: " + snapshot);
        var bots = AiArtisans.members(captain);
        var seen = new HashSet<String>();
        int slot = 0;
        for (var row : rows(snapshot, "rows"))
        {
            if (!BASELINE) checkRow(row, ++slot);
            if (Boolean.TRUE.equals(row.get("active")))
            {
                check(seen.add((String) row.get("name")), "duplicate active slot");
            }
        }
        if (!BASELINE) check(slot == field(snapshot, "size"), "visible slots " + slot);
        check(seen.size() == expected && bots.size() == expected, "expected " + expected + " workers: " + snapshot);
        var access = new AiStoreAccess(captain, id(captain));
        for (var bot : bots)
        {
            var p = bot.getPlayer();
            check(seen.remove(bot.getName()) && World.getPlayer(id(p)) == p && p.isSpawned(), "spawned " + bot.getName());
            check(AiArtisans.owner(bot) == captain && !AiCompanion.serving(bot), "worker ownership " + bot.getName());
            check(!access.targets(-1).contains(p) && !access.pack.containsKey(id(p)), "worker outside main pack");
            if (expected > 1)
            {
                var group = p.getParty();
                check(group != null && group == bots.getFirst().getPlayer().getParty() && group.getMemberCount() == expected,
                    "party size " + expected + " for " + bot.getName() + " actual " + (group == null ? 0 : group.getMemberCount()));
                check(bot.getGroup().isManaged() && !group.containsPlayer(captain), "independent managed party");
            }
            else
            {
                check(!p.isInParty(), "one worker must not retain a phantom party");
            }
        }
        return bots;
    }

    private static void identities(List<AiBot> bots)
    {
        var ids = new HashSet<Integer>();
        for (int i = 0; i < bots.size(); ++i)
        {
            int oid = id(bots.get(i).getPlayer());
            String key = "artisan.slot." + (i + 1);
            check(ids.add(oid), "duplicate worker ID " + oid);
            if (!props.containsKey(key))
            {
                save(key, oid);
            }
            check(saved(key) == oid, "slot identity changed " + key);
        }
    }

    static void seed() throws Exception
    {
        clan();
        check(field(desk(), "mode") == 1, "default mode is automatic");
        issue("artisans 2");
        var first = party(5, 2);
        identities(first);
        SpoilTripChecks.verify();
        pass("five original workers and existing captain outing");
        if (!BASELINE)
        {
            expanded();
        }
        else
        {
            issue("artisans 0");
            party(0, 0);
        }
    }

    static void restore() throws Exception
    {
        if (Boolean.getBoolean("probe.upgrade"))
        {
            party(0, 0);
            issue("artisans 2");
            identities(party(5, 2));
            SpoilTripChecks.verify();
            pass("original five and their IDs restored from the previous server");
            expanded();
        }
        else
        {
            restored();
        }
    }

    private static void manual()
    {
        issue("artisans 1");
        party(4, 1);
        check(AiArtisans.smith(captain) == null, "automatic mode skips the existing smith");
        var book = AiCrewLife.book(captain.getName());
        var previous = book.people;
        try
        {
            book.people = List.of("Tilda", "Durin");
            party(0, 1);
            issue("artslot 2 1");
            var solo = party(1, 3);
            check(id(solo.getFirst().getPlayer()) == saved("artisan.slot.2"), "enable only the independent smith");
            issue("artisans 2");
            identities(party(5, 2));
            issue("artisans 0");
            party(0, 0);
            for (int n = 6; n <= 9; ++n)
            {
                issue("artsize " + n);
                party(0, 0);
                check(field(desk(), "size") == n, "resize during rest");
                issue("artisans 2");
                identities(party(n, 2));
                if (n < 9) issue("artisans 0");
            }
            sample(captain, "artisans-nine");
            issue("artslot 9 0");
            identities(party(8, 3));
            issue("artsize 5");
            identities(party(5, 3));
            issue("artsize 9");
            identities(party(8, 3));
            issue("artslot 9 1");
            identities(party(9, 2));
        }
        finally
        {
            book.people = previous;
        }
        pass("automatic coverage, one manual worker, 5 through 9 independently, resize and reserve preserve IDs");
    }

    private static void guards()
    {
        var store = view(captain);
        var token = packet().get("token");
        var answer = call(captain, command(store, "auto 0"));
        check(field(answer, "auto") == 0, "opening the artisan desk must keep the warehouse ticket valid");
        call(captain, "0 " + token + " 0 0 0 0 desk artsize 8");
        identities(party(8, 2));
        issue("artsize 9");
        pass("parallel warehouse confirmation and workshop ticket remain valid, automatic deposits disabled");
        for (var invalid : List.of("artsize 4", "artsize 10", "artslot 0 0", "artslot 10 0",
            "artslot 1 2", "artisans 3", "artgoal 57 1 0", "artgoal 1869 -7 1"))
        {
            call(captain, "0 " + packet().get("token") + " 0 0 0 0 desk " + invalid);
        }
        var old = packet().get("token");
        packet();
        call(captain, "0 " + old + " 0 0 0 0 desk artsize 5");
        for (var other : List.of(member, outsider))
        {
            var denied = call(other, id(captain) + " 0 0 0 0 0 desk 0");
            check(!denied.containsKey("artisans") && !denied.containsKey("token"), "private captain's desk");
            call(other, id(captain) + " " + view(other).getOrDefault("token", "0") + " 0 0 0 0 desk artsize 5");
            call(other, id(captain) + " " + packet().get("token") + " 0 0 0 0 desk artslot 1 0");
        }
        identities(party(9, 2));
        check(field(child(desk(), "mission"), "item") == 0, "invalid mission was not accepted");
        pass("invalid size, selection and goal, stale ticket and foreign users cannot change the workshop");
    }

    private static void soloCaptain()
    {
        var crew = AiCrew.crew(captain);
        var book = AiCrewLife.book(captain.getName());
        var previous = book.people;
        try
        {
            for (var bot : crew) AiCompanionState.take(bot.getName(), member.getName(), any -> true);
            book.people = List.of();
            check(AiCrew.crew(captain).isEmpty(), "captain has no other followers");
            issue("artisans 1");
            party(0, 1);
            issue("artisans 0");
            issue("artslot 8 1");
            var healer = party(1, 3).getFirst().getPlayer();
            check(id(healer) == saved("artisan.slot.8"), "only the healer");
            sample(captain, "artisans-one");
            issue("artslot 7 1");
            var pair = party(2, 3);
            check(id(pair.getFirst().getPlayer()) == saved("artisan.slot.7") && healer.getParty().isLeader(pair.getFirst().getPlayer()),
                "tank leads the healer");
            issue("artslot 7 0");
            check(party(1, 3).getFirst().getPlayer() == healer, "healer resumes solo work when leader leaves");
            issue("artslot 8 0");
            party(0, 0);
            issue("artisans 2");
            identities(party(9, 2));
            check(AiCrew.crew(captain).isEmpty(), "worker party never fills main crew slots");
        }
        finally
        {
            book.people = previous;
            for (var bot : crew) AiCompanionState.take(bot.getName(), captain.getName(), any -> true);
        }
        check(AiCrew.crew(captain).equals(crew), "same original crew");
        pass("without a main roster: healer solo, tank leads pair, healer solo again, all nine on demand");
    }

    private static void trip(int guest)
    {
        var crew = AiCrew.crew(captain);
        var inTown = new ArrayList<Player>();
        inTown.add(captain);
        crew.forEach(b -> inTown.add(b.getPlayer()));
        AiArtisans.members(captain).forEach(b -> inTown.add(b.getPlayer()));
        inTown.removeIf(p -> p.isInsideZone(ZoneId.PEACE));
        inTown.forEach(p -> p.setInsideZone(ZoneId.PEACE, true));
        try
        {
            AiCrew.gather(captain);
            issue("spoil " + guest);
            var group = captain.getParty();
            var workers = AiArtisans.members(captain);
            check(AiSpoilTrip.active(captain) && group != null && group.isLeader(captain) && group.getMemberCount() == 9,
                "outing party of nine, guest " + guest);
            check(group.containsPlayer(archer) == (guest != 0) && !group.containsPlayer(smith), "outing guest");
            check(workers.size() == (guest == 0 ? 8 : 7) && workers.stream().allMatch(b -> b.getPlayer().getParty() == group),
                "capacity includes the captain and optional fighter");
            identities(workers);
            var snapshot = desk();
            check(Boolean.TRUE.equals(child(snapshot, "outing").get("active")), "outing on desk");
            sample(captain, "artisans-nine-trip" + (guest == 0 ? "" : "-guest"));
            issue("artsize 5");
            issue("artslot 1 0");
            check(AiSpoilTrip.active(captain) && group.getMemberCount() == 9 && field(desk(), "size") == 9, "trip locks roster");
            issue("spoil -1");
            check(!AiSpoilTrip.active(captain) && AiCrew.crew(captain).equals(crew)
                && captain.getParty().getMemberCount() == crew.size() + 1
                && crew.stream().allMatch(b -> captain.getParty().containsPlayer(b.getPlayer())), "main party restored");
            identities(party(9, 2));
        }
        finally
        {
            crew.forEach(b -> AiSocial.leaveParty(b.getPlayer()));
            inTown.forEach(p -> p.setInsideZone(ZoneId.PEACE, false));
        }
        pass("nine-person captain outing " + (guest == 0 ? "without" : "with") + " a guest, both groups restored");
    }

    private static void counters(int amount, int stored)
    {
        var stats = child(desk(), "stats");
        var iron = row(stats, "items", 0, IRON);
        check(iron != null && num(iron.get(1)) == amount && num(iron.get(2)) == stored, "iron collected and stored " + stats);
        var bags = row(stats, "bags", 0, IRON);
        int held = AiArtisans.members(captain).stream().mapToInt(b -> qty(b.getPlayer(), IRON)).sum();
        check(bags != null && num(bags.get(1)) == held, "carried iron " + held + " " + bags);
        check(field(stats, "kills") == 1 && field(stats, "adena") == 415 && field(stats, "seconds") >= 0
            && !list(stats, "events").isEmpty(), "activity counters " + stats);
    }

    private static void missionTick()
    {
        for (var bot : AiArtisans.members(captain))
        {
            var p = bot.getPlayer();
            if (!p.isInsideZone(ZoneId.PEACE)) p.setInsideZone(ZoneId.PEACE, true);
            AiArtisanMission.tick(bot, p);
        }
        AiArtisans.sync(captain);
    }

    private static void harvest() throws Exception
    {
        for (int item : List.of(IRON, 1870, 1872))
        {
            var target = AiArtisanRoute.order(item, 10, 12, true, z -> AiData.dungeonOf(z.id()) == null);
            check(target != null && !target.mobs().isEmpty(), "low-level route for " + item);
            pass("level 10 route for " + item + " via " + target.zone().name() + " monsters " + target.mobs());
        }
        var workers = party(9, 2);
        var p = workers.getFirst().getPlayer();
        long now = System.currentTimeMillis();
        AiNotices.tick(captain, now);
        AiNotices.tick(captain, now + 2500);
        check(field(child(desk(), "stats"), "seconds") >= 2, "active clock");
        issue("artgoal 1869 20 0");
        var goal = child(desk(), "mission");
        check(field(goal, "item") == IRON && field(goal, "quota") == 20 && !list(goal, "options").isEmpty(), "goal " + goal);
        int held = qty(p, IRON);
        p.addItem(ItemProcessType.QUEST, IRON, 2, null, false);
        p.addItem(ItemProcessType.TRANSFER, IRON, 3, null, false);
        p.addItem(ItemProcessType.SWEEP, IRON, 8, null, false);
        p.addAdena(ItemProcessType.LOOT, 415, null, false);
        var monster = new Monster(NpcData.getInstance().getTemplate(20001));
        AiLoot.killed(monster, captain);
        AiLoot.killed(monster, p);
        counters(8, 0);
        check(field(child(desk(), "mission"), "count") == 8 && qty(p, IRON) == held + 13, "only actual harvest counts");
        sample(captain, "artisans-nine-progress");
        p.addItem(ItemProcessType.SWEEP, IRON, 12, null, false);
        AiArtisans.sync(captain);
        counters(20, 0);
        var finished = child(desk(), "mission");
        check(Boolean.TRUE.equals(finished.get("done")) && field(finished, "count") == 20, "finished mission " + finished);
        sample(captain, "artisans-nine-complete");
        issue("artdeposit 1");
        check(Boolean.TRUE.equals(child(desk(), "mission").get("returning")), "delivery queued");
        issue("artgoal 0 0 0");
        if (!p.isInsideZone(ZoneId.PEACE)) p.setInsideZone(ZoneId.PEACE, true);
        // Replay the final step of a delivery that was waiting on the store while the captain cancelled.
        AiStoreAuto.deliver(captain, workers.getFirst(), p);
        check(stock(IRON) == 0 && qty(p, IRON) == held + 25, "cancelled delivery cannot move iron");
        counters(20, 0);
        pass("cancelled warehouse trip rejects a late delivery");
        issue("artdeposit 1");
        missionTick();
        int deposited = stock(IRON);
        check(deposited > 0 && deposited + qty(p, IRON) == held + 25, "worker to warehouse transfer " + deposited);
        stored(IRON, deposited);
        counters(20, deposited);
        save("iron", deposited);
        issue("artgoal 0 0 0");
        check(field(child(desk(), "mission"), "item") == 0, "cancel mission");
        pass("real SWEEP deltas, quest and transfer exclusion, monster, adena, mission, SQL deposit, cancel");
    }

    private static void expanded() throws Exception
    {
        manual();
        guards();
        soloCaptain();
        trip(0);
        trip(id(archer));
        harvest();
        issue("artslot 9 0");
        identities(party(8, 3));
        issue("artgoal 1869 40 1");
        sample(captain, "artisans-manual");
        captain.setOnlineStatus(false, false);
        AiArtisans.departures();
        AiNotices.departures();
        captain.setOnlineStatus(true, false);
        for (int slot = 1; slot <= 9; ++slot) check(World.getPlayer(saved("artisan.slot." + slot)) == null, "logout " + slot);
        pass("captain logout releases all independent workers");
    }

    private static void restored() throws Exception
    {
        identities(party(8, 3));
        var goal = child(desk(), "mission");
        check(field(goal, "item") == IRON && field(goal, "quota") == 40 && field(goal, "count") == 0
            && Boolean.TRUE.equals(goal.get("stop")), "persisted goal " + goal);
        counters(20, saved("iron"));
        stored(IRON, saved("iron"));
        issue("artisans 2");
        var bots = party(9, 2);
        identities(bots);
        pass("manual selection, nine IDs, counters, mission and storage restored in second JVM");
        bots.getFirst().getPlayer().addItem(ItemProcessType.SWEEP, IRON, 40, null, false);
        AiArtisans.sync(captain);
        missionTick();
        var snapshot = desk();
        var finished = child(snapshot, "mission");
        check(Boolean.TRUE.equals(finished.get("done")) && Boolean.FALSE.equals(finished.get("returning"))
            && field(finished, "count") == 40, "automatic stop on quota " + finished);
        check(rows(snapshot, "rows").stream().allMatch(r -> "Чекає в місті".equals(r.get("state"))), "all workers wait in town");
        sample(captain, "artisans-stopped");
        stored(IRON, saved("iron") + 40);
        counters(60, saved("iron") + 40);
        act(captain, "take " + oid(IRON) + " 1 " + id(captain));
        stored(IRON, saved("iron") + 39);
        counters(60, saved("iron") + 40);
        issue("artgoal 0 0 0");
        identities(party(9, 2));
        pass("goal completion, stop in town after warehouse visit, cancel to resume");
    }
}
